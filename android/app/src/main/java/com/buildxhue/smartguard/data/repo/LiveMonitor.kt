package com.buildxhue.smartguard.data.repo

import android.content.Context
import com.buildxhue.smartguard.core.alarm.AlertEngine
import com.buildxhue.smartguard.core.alarm.DeviceStatus
import com.buildxhue.smartguard.core.alarm.DeviceStatusEvaluator
import com.buildxhue.smartguard.core.alarm.LinkPhase
import com.buildxhue.smartguard.core.alarm.MuteCommandState
import com.buildxhue.smartguard.core.alarm.MuteCommandTracker
import com.buildxhue.smartguard.core.alarm.MuteEligibility
import com.buildxhue.smartguard.core.alarm.MuteRequest
import com.buildxhue.smartguard.core.link.SequenceOutcome
import com.buildxhue.smartguard.core.link.SequenceTracker
import com.buildxhue.smartguard.core.link.StalenessPolicy
import com.buildxhue.smartguard.core.protocol.DataSource
import com.buildxhue.smartguard.core.protocol.ParseResult
import com.buildxhue.smartguard.core.protocol.TelemetryPacket
import com.buildxhue.smartguard.core.remote.CommandType
import com.buildxhue.smartguard.core.remote.Heartbeat
import com.buildxhue.smartguard.core.remote.RemoteCommand
import com.buildxhue.smartguard.data.ble.BlePhase
import com.buildxhue.smartguard.data.ble.SmartGuardBleClient
import com.buildxhue.smartguard.data.cloud.CloudRepository
import com.buildxhue.smartguard.data.cloud.DeviceSummary
import com.buildxhue.smartguard.data.demo.DemoSource
import com.buildxhue.smartguard.data.local.LocalPhase
import com.buildxhue.smartguard.data.local.LocalWifiClient
import com.buildxhue.smartguard.data.prefs.SettingsRepository
import com.buildxhue.smartguard.notify.Notifier
import com.buildxhue.smartguard.service.MonitoringService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

enum class LiveMode { NONE, CLOUD, BLE, LOCAL, DEMO }

data class LinkStats(val received: Long = 0, val missed: Long = 0, val duplicates: Long = 0, val parseErrors: Long = 0, val lossPercent: Double = 0.0, val restarts: Int = 0)

data class LiveState(
    val mode: LiveMode = LiveMode.NONE,
    val deviceId: String? = null,
    val deviceName: String? = null,
    val packet: TelemetryPacket? = null,
    /** Phone-clock time of the last accepted sample. */
    val receivedAtMs: Long? = null,
    val link: LinkPhase = LinkPhase.IDLE,
    val status: DeviceStatus = DeviceStatusEvaluator.evaluate(LinkPhase.IDLE, null, null, 0),
    val stats: LinkStats = LinkStats(),
    val cloud: DeviceSummary? = null,
    val mute: MuteCommandState = MuteCommandState.Idle,
    val error: String? = null,
)

/**
 * Single source of truth for "what is the selected device doing right now", whichever transport is used.
 * NORMAL is only ever shown when the evaluator says so (fresh data, link up, severity 0, warmed up, sensors valid).
 */
class LiveMonitor(
    private val context: Context,
    private val scope: CoroutineScope,
    val ble: SmartGuardBleClient,
    val local: LocalWifiClient,
    val demo: DemoSource,
    val cloud: CloudRepository,
    private val history: HistoryRepository,
    private val notifier: Notifier,
    private val settings: SettingsRepository,
) {
    private val _state = MutableStateFlow(LiveState())
    val state: StateFlow<LiveState> = _state.asStateFlow()

    private var sourceJob: Job? = null
    private var linkJob: Job? = null
    private val seq = SequenceTracker()
    private var alerts = AlertEngine()
    private var mute = MuteCommandTracker()
    private var parseErrors = 0L

    init {
        scope.launch {  // ticker: freshness, connection-lost detection, mute confirmation timeout
            while (isActive) {
                delay(500)
                tick()
            }
        }
    }

    private fun policy(): StalenessPolicy = when (_state.value.mode) {
        LiveMode.CLOUD -> StalenessPolicy(staleAfterMs = Heartbeat.limitMs(_state.value.cloud?.intervalS), lostAfterMs = Heartbeat.limitMs(_state.value.cloud?.intervalS) + 30_000)
        LiveMode.LOCAL -> StalenessPolicy(staleAfterMs = 5_000, lostAfterMs = 12_000)
        else -> StalenessPolicy()
    }

    private suspend fun tick() {
        val s = _state.value
        if (s.mode == LiveMode.NONE) return
        val now = System.currentTimeMillis()
        val status = DeviceStatusEvaluator.evaluate(s.link, s.packet, s.receivedAtMs, now, policy())
        mute.onTick(now)
        _state.update { it.copy(status = status, mute = mute.state) }
        if (s.mode != LiveMode.CLOUD && s.receivedAtMs != null && (s.link != LinkPhase.CONNECTED || policy().isLost(s.receivedAtMs, now))) {
            val source = s.packet?.source ?: DataSource.BLE
            alerts.onLinkLost(now, source).forEach { d ->
                history.recordEvent(s.deviceId ?: "unknown", d.event)
                if (d.notify) notifier.notifyLocal(s.deviceId ?: "unknown", s.deviceName ?: "", d.event)
            }
        }
    }

    private fun resetSession(mode: LiveMode, deviceId: String?, name: String?) {
        sourceJob?.cancel(); linkJob?.cancel()
        seq.reset(); alerts = AlertEngine(); mute = MuteCommandTracker(if (mode == LiveMode.CLOUD) 25_000 else 4_000); parseErrors = 0
        _state.value = LiveState(mode = mode, deviceId = deviceId, deviceName = name, link = if (mode == LiveMode.NONE) LinkPhase.IDLE else LinkPhase.CONNECTING)
    }

    /** Stops local transports (keeps nothing running). */
    fun stop() {
        val m = _state.value.mode
        if (m == LiveMode.BLE) ble.disconnect()
        if (m == LiveMode.LOCAL) local.disconnect()
        if (m == LiveMode.DEMO) demo.stop()
        alerts.onUserDisconnect()
        resetSession(LiveMode.NONE, null, null)
        MonitoringService.stop(context)
    }

    // ------------------------------------------------------------------ cloud
    fun watchCloud(deviceId: String) {
        if (_state.value.mode == LiveMode.CLOUD && _state.value.deviceId == deviceId) return
        stopTransportsFor(LiveMode.CLOUD)
        resetSession(LiveMode.CLOUD, deviceId, null)
        sourceJob = scope.launch {
            cloud.device(deviceId).collectLatest { d ->
                if (d == null) { _state.update { it.copy(link = LinkPhase.IDLE, error = "no_access", cloud = null) }; return@collectLatest }
                val online = d.isOnline(cloud.serverNow())
                val receivedAt = d.latestServerTs?.let { it - cloud.serverOffsetMs.value }
                val p = d.latest
                if (p != null) mute.onTelemetry(p, System.currentTimeMillis())
                _state.update {
                    it.copy(deviceName = d.name, cloud = d, packet = p, receivedAtMs = receivedAt,
                        link = if (online) LinkPhase.CONNECTED else LinkPhase.IDLE, error = d.latestParseError)
                }
                tick()
            }
        }
    }

    // ------------------------------------------------------------------ BLE
    fun connectBle(address: String, name: String?, deviceId: String? = null) {
        stopTransportsFor(LiveMode.BLE)
        resetSession(LiveMode.BLE, deviceId ?: "ble:$address", name ?: address)
        scope.launch { ble.autoReconnect = settings.settings.first().autoReconnect }
        ble.connect(address, name)
        linkJob = scope.launch {
            ble.state.collect { b ->
                val link = when (b.phase) {
                    BlePhase.CONNECTED, BlePhase.PAIRING -> LinkPhase.CONNECTED
                    BlePhase.CONNECTING, BlePhase.DISCOVERING, BlePhase.SUBSCRIBING -> if (_state.value.receivedAtMs == null) LinkPhase.CONNECTING else LinkPhase.RECONNECTING
                    BlePhase.RECONNECT_WAIT -> LinkPhase.RECONNECTING
                    BlePhase.IDLE, BlePhase.FAILED -> LinkPhase.IDLE
                }
                _state.update { it.copy(link = link, error = b.error, deviceId = b.deviceId ?: it.deviceId) }
                if (b.phase == BlePhase.CONNECTED && settings.settings.first().backgroundBleMonitoring) MonitoringService.start(context)
            }
        }
        sourceJob = scope.launch { ble.telemetry.collect { e -> onSample(e.result, e.atMs) } }
    }

    // ------------------------------------------------------------------ local Wi-Fi (device AP)
    fun connectLocal(apPassword: String?, deviceId: String?, name: String?) {
        stopTransportsFor(LiveMode.LOCAL)
        resetSession(LiveMode.LOCAL, deviceId ?: "local", name ?: "BuildX-SmartGuard")
        local.connect(apPassword)
        linkJob = scope.launch {
            local.state.collect { l ->
                val link = when (l.phase) {
                    LocalPhase.CONNECTED -> LinkPhase.CONNECTED
                    LocalPhase.JOINING -> LinkPhase.CONNECTING
                    LocalPhase.IDLE, LocalPhase.FAILED -> LinkPhase.IDLE
                }
                _state.update { it.copy(link = link, error = l.error) }
            }
        }
        sourceJob = scope.launch { local.telemetry.collect { (r, at) -> onSample(r, at) } }
    }

    // ------------------------------------------------------------------ demo
    fun startDemo() {
        stopTransportsFor(LiveMode.DEMO)
        resetSession(LiveMode.DEMO, "demo", "Demo device")
        demo.start()
        _state.update { it.copy(link = LinkPhase.CONNECTED) }
        sourceJob = scope.launch { demo.telemetry.collect { (r, at) -> onSample(r, at) } }
    }

    private fun stopTransportsFor(next: LiveMode) {
        val m = _state.value.mode
        if (m == LiveMode.BLE && next != LiveMode.BLE) ble.disconnect()
        if (m == LiveMode.LOCAL && next != LiveMode.LOCAL) local.disconnect()
        if (m == LiveMode.DEMO && next != LiveMode.DEMO) demo.stop()
        if (m == LiveMode.BLE) MonitoringService.stop(context)
    }

    // ------------------------------------------------------------------ samples from BLE / local / demo
    private suspend fun onSample(r: ParseResult, atMs: Long) {
        val s = _state.value
        val deviceId = s.deviceId ?: "unknown"
        when (r) {
            is ParseResult.Failure -> { parseErrors++; _state.update { it.copy(stats = it.stats.copy(parseErrors = parseErrors)) }; return }
            is ParseResult.Success -> {
                val p = r.packet
                val sq = p.sequence
                if (sq != null && p.source != DataSource.WIFI) {
                    when (seq.onPacket(sq, p.uptimeSeconds)) {
                        SequenceOutcome.DUPLICATE -> { updateStats(); return }   // a frozen sequence must not refresh freshness
                        SequenceOutcome.DEVICE_RESTART -> alerts.onDeviceRestart(atMs, p.source).forEach { history.recordEvent(deviceId, it.event) }
                        else -> Unit
                    }
                }
                mute.onTelemetry(p, atMs)
                _state.update { it.copy(packet = p, receivedAtMs = atMs, mute = mute.state) }
                updateStats()
                for (d in alerts.onTelemetry(p, atMs)) {
                    history.recordEvent(deviceId, d.event)
                    if (d.notify) notifier.notifyLocal(deviceId, s.deviceName ?: deviceId, d.event)
                }
                history.record(deviceId, p, atMs)
                tick()
            }
        }
    }

    private fun updateStats() {
        _state.update { it.copy(stats = LinkStats(seq.received, seq.missed, seq.duplicates, parseErrors, seq.lossPercent, seq.restarts)) }
    }

    // ------------------------------------------------------------------ mute (confirmed by telemetry, never by the write alone)
    fun muteEligibility(request: MuteRequest): MuteEligibility = mute.eligibility(request, _state.value.status, _state.value.packet)

    suspend fun requestMute(request: MuteRequest) {
        val s = _state.value
        if (mute.eligibility(request, s.status, s.packet) != MuteEligibility.ALLOWED) return
        val now = System.currentTimeMillis()
        mute.onSendStarted(request, now)
        _state.update { it.copy(mute = mute.state) }
        val ok = when (s.mode) {
            LiveMode.BLE -> ble.writeLegacyMute(request == MuteRequest.MUTE)
            LiveMode.LOCAL -> local.toggleMute()
            LiveMode.DEMO -> if (request == MuteRequest.MUTE) demo.mute() else { demo.unmute(); true }
            LiveMode.CLOUD -> runCatching {
                val id = s.deviceId ?: error("no device")
                cloud.sendCommand(RemoteCommand.create(id, if (request == MuteRequest.MUTE) CommandType.MUTE else CommandType.UNMUTE, cloud.serverNow()))
            }.isSuccess
            LiveMode.NONE -> false
        }
        mute.onWriteResult(ok, System.currentTimeMillis(), if (ok) null else "write_failed")
        _state.update { it.copy(mute = mute.state) }
    }

    fun clearMuteState() { mute.clear(); _state.update { it.copy(mute = mute.state) } }

    /** Approximate end of the current firmware mute window (firmware is authoritative). */
    fun mutedSinceMs(): Long? = mute.mutedSinceMs
}
