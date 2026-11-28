package com.buildxhue.smartguard.data.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import androidx.core.content.ContextCompat
import com.buildxhue.smartguard.core.link.DisconnectCause
import com.buildxhue.smartguard.core.link.ReconnectBackoff
import com.buildxhue.smartguard.core.link.ReconnectPolicy
import com.buildxhue.smartguard.core.protocol.BleProtocol
import com.buildxhue.smartguard.core.protocol.DataSource
import com.buildxhue.smartguard.core.protocol.ParseResult
import com.buildxhue.smartguard.core.protocol.TelemetryParser
import com.buildxhue.smartguard.core.protocol.toHex
import com.buildxhue.smartguard.core.remote.Framing
import com.buildxhue.smartguard.core.remote.RemoteCommand
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.util.UUID

enum class BlePhase { IDLE, CONNECTING, DISCOVERING, SUBSCRIBING, CONNECTED, PAIRING, RECONNECT_WAIT, FAILED }

data class BleState(
    val phase: BlePhase = BlePhase.IDLE,
    val address: String? = null,
    val name: String? = null,
    val rssi: Int? = null,
    val mtu: Int = 23,
    val bonded: Boolean = false,
    val authenticated: Boolean = false,
    val deviceId: String? = null,
    val firmware: String? = null,
    val protocol: Int? = null,
    val reconnectAttempt: Int = 0,
    val nextRetryAtMs: Long? = null,
    val lastGattStatus: Int? = null,
    val error: String? = null,
    val connectedSinceMs: Long? = null,
)

/** Decoded 8-byte connection status characteristic. */
data class DeviceLinkStatus(
    val wifiState: Int, val rssi: Int, val cloudState: Int, val apActive: Boolean, val timeSynced: Boolean,
    val cloudProvisioned: Boolean, val bleAuthenticated: Boolean, val dhtFault: Boolean, val smokeSuspect: Boolean,
) {
    val wifiConnected get() = wifiState == 2
    val cloudOnline get() = cloudState == 6

    companion object {
        fun parse(b: ByteArray?): DeviceLinkStatus? {
            if (b == null || b.size < 8) return null
            return DeviceLinkStatus(b[0].toInt(), b[1].toInt(), b[2].toInt(), b[3].toInt() != 0, b[4].toInt() != 0,
                b[5].toInt() != 0, b[6].toInt() != 0, (b[7].toInt() and 1) != 0, (b[7].toInt() and 2) != 0)
        }
    }
}

data class TelemetryEvent(val result: ParseResult, val atMs: Long, val hex: String)

data class PacketLog(val atMs: Long, val direction: String, val text: String)

data class ClaimInfo(val deviceId: String, val claimCode: String, val apPass: String?, val cloudProvisioned: Boolean, val claimRegistered: Boolean, val firmware: String?)

/**
 * Real BLE GATT client for one BuildX Smart Guard device.
 * - Serialised GATT operation queue with timeouts.
 * - Initial telemetry read + CCCD notification subscription.
 * - Automatic reconnection with exponential backoff (when enabled).
 * - LE Secure Connections pairing for authenticated characteristics (passkey shown on the device TFT).
 */
@SuppressLint("MissingPermission")
class SmartGuardBleClient(private val context: Context, private val scope: CoroutineScope) {

    private val _state = MutableStateFlow(BleState())
    val state: StateFlow<BleState> = _state.asStateFlow()
    private val _telemetry = MutableSharedFlow<TelemetryEvent>(extraBufferCapacity = 32)
    val telemetry: SharedFlow<TelemetryEvent> = _telemetry.asSharedFlow()
    private val _linkStatus = MutableStateFlow<DeviceLinkStatus?>(null)
    val linkStatus: StateFlow<DeviceLinkStatus?> = _linkStatus.asStateFlow()
    /** Complete JSON messages from the ack and Wi-Fi provisioning characteristics. */
    private val _messages = MutableSharedFlow<Pair<UUID, JsonObject>>(extraBufferCapacity = 16)
    val messages: SharedFlow<Pair<UUID, JsonObject>> = _messages.asSharedFlow()
    private val _log = MutableStateFlow<List<PacketLog>>(emptyList())
    val log: StateFlow<List<PacketLog>> = _log.asStateFlow()

    var autoReconnect: Boolean = true

    private val SERVICE = UUID.fromString(BleProtocol.SERVICE_UUID)
    private val TELEMETRY = UUID.fromString(BleProtocol.TELEMETRY_CHAR_UUID)
    private val COMMAND = UUID.fromString(BleProtocol.COMMAND_CHAR_UUID)
    private val DEV_INFO = UUID.fromString(BleProtocol.DEVICE_INFO_CHAR_UUID)
    private val CONFIG_READ = UUID.fromString(BleProtocol.CONFIG_READ_CHAR_UUID)
    val CONFIG_WRITE: UUID = UUID.fromString(BleProtocol.CONFIG_WRITE_CHAR_UUID)
    val ACK: UUID = UUID.fromString(BleProtocol.ACK_CHAR_UUID)
    val WIFI_PROV: UUID = UUID.fromString(BleProtocol.WIFI_PROV_CHAR_UUID)
    private val CONN_STATUS = UUID.fromString(BleProtocol.CONN_STATUS_CHAR_UUID)
    private val CCCD = UUID.fromString(BleProtocol.CCCD_UUID)

    private val manager = context.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager
    private var gatt: BluetoothGatt? = null
    private val opMutex = Mutex()
    private var connectWait: CompletableDeferred<Int>? = null
    private var servicesWait: CompletableDeferred<Int>? = null
    private var descriptorWait: CompletableDeferred<Int>? = null
    private var readWait: CompletableDeferred<Pair<Int, ByteArray?>>? = null
    private var writeWait: CompletableDeferred<Int>? = null
    private var mtuWait: CompletableDeferred<Int>? = null
    private var userClosing = false
    private var sessionJob: Job? = null
    private var rssiJob: Job? = null
    private val backoff = ReconnectBackoff()
    private val ackAssembler = Framing.Reassembler()
    private val provAssembler = Framing.Reassembler()
    private var msgId = 0
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    private fun log(dir: String, text: String) {
        _log.update { (listOf(PacketLog(System.currentTimeMillis(), dir, text)) + it).take(200) }
    }

    // ------------------------------------------------------------------ public API

    fun connect(address: String, name: String?) {
        userClosing = false
        backoff.reset()
        sessionJob?.cancel()
        _state.value = BleState(phase = BlePhase.CONNECTING, address = address, name = name)
        sessionJob = scope.launch { runSession(address) }
    }

    fun disconnect() {
        userClosing = true
        sessionJob?.cancel()
        rssiJob?.cancel()
        closeGatt()
        _linkStatus.value = null
        _state.value = BleState()
        log("SYS", "disconnected by user")
    }

    /** Legacy one-byte warning mute / unmute (works without pairing; firmware enforces warning-level only). */
    suspend fun writeLegacyMute(mute: Boolean): Boolean {
        val ok = writeCharacteristic(COMMAND, byteArrayOf(if (mute) BleProtocol.CMD_MUTE_WARNING else BleProtocol.CMD_UNMUTE))
        log("TX", "command ${if (mute) "0x01 mute" else "0x00 unmute"} -> ${if (ok) "written" else "FAILED"}")
        return ok
    }

    /**
     * Ensures an encrypted, MITM-authenticated, bonded link. Android shows its pairing dialog; the user types
     * the 6-digit code shown on the device display. Returns true when bonded.
     */
    suspend fun ensurePaired(timeoutMs: Long = 90_000): Boolean {
        val g = gatt ?: return false
        val device = g.device
        if (device.bondState == BluetoothDevice.BOND_BONDED) {
            _state.update { it.copy(bonded = true) }
            return subscribeAuthenticated()
        }
        _state.update { it.copy(phase = BlePhase.PAIRING) }
        val result = CompletableDeferred<Boolean>()
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                val d: BluetoothDevice? = if (Build.VERSION.SDK_INT >= 33) i.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
                else @Suppress("DEPRECATION") i.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
                if (d?.address != device.address) return
                when (i.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE, BluetoothDevice.ERROR)) {
                    BluetoothDevice.BOND_BONDED -> result.complete(true)
                    BluetoothDevice.BOND_NONE -> result.complete(false)
                }
            }
        }
        ContextCompat.registerReceiver(context, receiver, IntentFilter(BluetoothDevice.ACTION_BOND_STATE_CHANGED), ContextCompat.RECEIVER_EXPORTED)
        try {
            log("SYS", "pairing requested — enter the code shown on the device display")
            if (!device.createBond()) {
                // Some stacks start pairing only when an authenticated attribute is accessed.
                readCharacteristic(CONFIG_READ)
            }
            val ok = withTimeoutOrNull(timeoutMs) { result.await() } ?: false
            _state.update { it.copy(phase = BlePhase.CONNECTED, bonded = ok) }
            log("SYS", if (ok) "paired (bonded)" else "pairing failed or cancelled")
            return ok && subscribeAuthenticated()
        } finally {
            runCatching { context.unregisterReceiver(receiver) }
        }
    }

    private suspend fun subscribeAuthenticated(): Boolean {
        val a = enableNotify(ACK)
        val p = enableNotify(WIFI_PROV)
        val ok = a && p
        _state.update { it.copy(authenticated = ok) }
        return ok
    }

    /** Sends a framed JSON message to an authenticated characteristic. */
    suspend fun writeFramed(uuid: UUID, message: JsonObject): Boolean {
        val bytes = message.toString().toByteArray()
        val chunks = Framing.encode(bytes, (++msgId) and 0xFF, _state.value.mtu - 3)
        for (c in chunks) if (!writeCharacteristic(uuid, c)) return false
        log("TX", "${uuid.toString().substring(4, 8)} ${bytes.size} B in ${chunks.size} chunk(s)")
        return true
    }

    suspend fun sendCommand(cmd: RemoteCommand): Boolean = writeFramed(CONFIG_WRITE, cmd.toJson())

    suspend fun requestClaimInfo(timeoutMs: Long = 8_000): ClaimInfo? {
        if (!writeFramed(WIFI_PROV, buildJsonObject { put("op", "claim_info") })) return null
        val msg = withTimeoutOrNull(timeoutMs) {
            messages.filter { it.first == WIFI_PROV && it.second.str("op") == "claim_info" }.first().second
        } ?: return null
        val id = msg.str("deviceId") ?: return null
        val code = msg.str("claimCode") ?: return null
        _state.update { it.copy(deviceId = id) }
        return ClaimInfo(id, code, msg.str("apPass"), msg.str("cloudProvisioned") == "true", msg.str("claimRegistered") == "true", msg.str("fw"))
    }

    suspend fun scanWifi(timeoutMs: Long = 15_000): List<Triple<String, Int, Boolean>>? {
        if (!writeFramed(WIFI_PROV, buildJsonObject { put("op", "scan") })) return null
        val msg = withTimeoutOrNull(timeoutMs) {
            messages.filter { it.first == WIFI_PROV && it.second.str("op") == "scan" }.first().second
        } ?: return null
        val arr = msg["networks"] as? kotlinx.serialization.json.JsonArray ?: return emptyList()
        return arr.mapNotNull { e ->
            val o = e as? JsonObject ?: return@mapNotNull null
            val ssid = o.str("ssid") ?: return@mapNotNull null
            if (ssid.isBlank()) null else Triple(ssid, o.str("rssi")?.toIntOrNull() ?: -100, o.str("secure") == "true")
        }.distinctBy { it.first }
    }

    /** Sends Wi-Fi credentials over the authenticated, encrypted link and waits for the join result. */
    suspend fun provisionWifi(ssid: String, password: String, timeoutMs: Long = 30_000): String {
        val msg = buildJsonObject { put("op", "set"); put("ssid", ssid); put("pass", password) }
        if (!writeFramed(WIFI_PROV, msg)) return "write_failed"
        val res = withTimeoutOrNull(timeoutMs) {
            messages.filter { it.first == WIFI_PROV && it.second.str("op") == "status" && it.second.str("state") != "connecting" }.first().second
        } ?: return "timeout"
        return res.str("state") ?: "unknown"
    }

    suspend fun readConfig(): Map<String, Long>? {
        val bytes = readCharacteristic(CONFIG_READ) ?: return null
        val o = runCatching { json.parseToJsonElement(String(bytes)) as JsonObject }.getOrNull() ?: return null
        return o.mapNotNull { (k, v) -> (v as? JsonPrimitive)?.content?.toLongOrNull()?.let { k to it } }.toMap()
    }

    // ------------------------------------------------------------------ session

    private suspend fun runSession(address: String) {
        while (scope.isActive && !userClosing) {
            val cause = connectOnce(address)
            if (cause == null) {
                // Connected: wait until the link drops.
                val dropped = CompletableDeferred<DisconnectCause>()
                linkDropped = dropped
                val c = dropped.await()
                if (userClosing) return
                if (!ReconnectPolicy.shouldReconnect(c, autoReconnect)) { _state.update { it.copy(phase = BlePhase.FAILED) }; return }
            } else {
                if (userClosing) return
                if (!ReconnectPolicy.shouldReconnect(cause, autoReconnect)) {
                    _state.update { it.copy(phase = BlePhase.FAILED, error = it.error ?: cause.name) }
                    return
                }
            }
            val wait = backoff.nextDelayMs()
            _state.update { it.copy(phase = BlePhase.RECONNECT_WAIT, reconnectAttempt = backoff.attempt, nextRetryAtMs = System.currentTimeMillis() + wait) }
            log("SYS", "reconnecting in ${wait / 1000}s (attempt ${backoff.attempt})")
            delay(wait)
        }
    }

    @Volatile private var linkDropped: CompletableDeferred<DisconnectCause>? = null

    /** Returns null when connected and ready, otherwise the failure cause. */
    private suspend fun connectOnce(address: String): DisconnectCause? {
        if (!BlePermissions.hasConnect(context)) { fail("Bluetooth permission missing"); return DisconnectCause.PERMISSION_MISSING }
        val adapter = manager.adapter
        if (adapter == null || !adapter.isEnabled) { fail("Bluetooth is off"); return DisconnectCause.BLUETOOTH_OFF }
        closeGatt()
        _state.update { it.copy(phase = BlePhase.CONNECTING, error = null) }
        val device = adapter.getRemoteDevice(address)
        val cw = CompletableDeferred<Int>(); connectWait = cw
        gatt = device.connectGatt(context, false, callback, BluetoothDevice.TRANSPORT_LE)
        val st = withTimeoutOrNull(15_000) { cw.await() }
        if (st == null || st != BluetoothGatt.GATT_SUCCESS) {
            fail(if (st == null) "Connection timeout" else "Connection failed (GATT $st)", st)
            closeGatt(); return DisconnectCause.CONNECT_FAILED
        }
        val g = gatt ?: return DisconnectCause.CONNECT_FAILED

        // MTU (firmware supports 247) — larger frames for config and provisioning messages.
        val mw = CompletableDeferred<Int>(); mtuWait = mw
        if (g.requestMtu(247)) withTimeoutOrNull(5_000) { mw.await() }?.let { m -> _state.update { it.copy(mtu = m) } }

        _state.update { it.copy(phase = BlePhase.DISCOVERING) }
        val sw = CompletableDeferred<Int>(); servicesWait = sw
        if (!g.discoverServices() || withTimeoutOrNull(10_000) { sw.await() } != BluetoothGatt.GATT_SUCCESS) {
            fail("Service discovery failed"); closeGatt(); return DisconnectCause.CONNECT_FAILED
        }
        if (g.getService(SERVICE)?.getCharacteristic(TELEMETRY) == null) {
            fail("BuildX Smart Guard service not found on this device"); closeGatt(); return DisconnectCause.SERVICE_NOT_FOUND
        }

        _state.update { it.copy(phase = BlePhase.SUBSCRIBING, bonded = device.bondState == BluetoothDevice.BOND_BONDED) }
        if (!enableNotify(TELEMETRY)) { fail("Could not subscribe to telemetry"); closeGatt(); return DisconnectCause.CONNECT_FAILED }
        enableNotify(CONN_STATUS)
        readCharacteristic(TELEMETRY)?.let { handleTelemetry(it) }   // initial read
        readCharacteristic(CONN_STATUS)?.let { _linkStatus.value = DeviceLinkStatus.parse(it) }
        readCharacteristic(DEV_INFO)?.let { parseDeviceInfo(it) }

        backoff.reset()
        _state.update { it.copy(phase = BlePhase.CONNECTED, reconnectAttempt = 0, nextRetryAtMs = null, connectedSinceMs = System.currentTimeMillis()) }
        log("SYS", "connected, MTU ${_state.value.mtu}")
        if (_state.value.bonded) scope.launch { subscribeAuthenticated() }
        startRssi()
        return null
    }

    private fun parseDeviceInfo(b: ByteArray) {
        val o = runCatching { json.parseToJsonElement(String(b)) as JsonObject }.getOrNull() ?: return
        _state.update { it.copy(deviceId = o.str("id"), firmware = o.str("fw"), protocol = o.str("proto")?.toIntOrNull()) }
    }

    private fun startRssi() {
        rssiJob?.cancel()
        rssiJob = scope.launch {
            while (isActive && _state.value.phase == BlePhase.CONNECTED) {
                opMutex.withLock { gatt?.readRemoteRssi() }
                delay(5_000)
            }
        }
    }

    private fun fail(msg: String, status: Int? = null) {
        log("ERR", msg)
        _state.update { it.copy(error = msg, lastGattStatus = status ?: it.lastGattStatus) }
    }

    private fun closeGatt() {
        val g = gatt ?: return
        gatt = null
        runCatching { g.disconnect() }
        runCatching { g.close() }
    }

    // ------------------------------------------------------------------ GATT operations (serialised)

    private fun characteristic(uuid: UUID): BluetoothGattCharacteristic? = gatt?.getService(SERVICE)?.getCharacteristic(uuid)

    @Suppress("DEPRECATION")
    private suspend fun enableNotify(uuid: UUID): Boolean = opMutex.withLock {
        val g = gatt ?: return@withLock false
        val ch = characteristic(uuid) ?: return@withLock false
        if (!g.setCharacteristicNotification(ch, true)) return@withLock false
        val d = ch.getDescriptor(CCCD) ?: return@withLock false
        val w = CompletableDeferred<Int>(); descriptorWait = w
        val started = if (Build.VERSION.SDK_INT >= 33) {
            g.writeDescriptor(d, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE) == BluetoothStatusCodes.SUCCESS
        } else {
            d.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
            g.writeDescriptor(d)
        }
        started && withTimeoutOrNull(5_000) { w.await() } == BluetoothGatt.GATT_SUCCESS
    }

    private suspend fun readCharacteristic(uuid: UUID): ByteArray? = opMutex.withLock {
        val g = gatt ?: return@withLock null
        val ch = characteristic(uuid) ?: return@withLock null
        val w = CompletableDeferred<Pair<Int, ByteArray?>>(); readWait = w
        if (!g.readCharacteristic(ch)) return@withLock null
        val r = withTimeoutOrNull(8_000) { w.await() } ?: return@withLock null
        if (r.first == BluetoothGatt.GATT_SUCCESS) r.second else null
    }

    @Suppress("DEPRECATION")
    private suspend fun writeCharacteristic(uuid: UUID, value: ByteArray): Boolean = opMutex.withLock {
        val g = gatt ?: return@withLock false
        val ch = characteristic(uuid) ?: return@withLock false
        val w = CompletableDeferred<Int>(); writeWait = w
        val started = if (Build.VERSION.SDK_INT >= 33) {
            g.writeCharacteristic(ch, value, BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT) == BluetoothStatusCodes.SUCCESS
        } else {
            ch.writeType = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
            ch.value = value
            g.writeCharacteristic(ch)
        }
        started && withTimeoutOrNull(5_000) { w.await() } == BluetoothGatt.GATT_SUCCESS
    }

    // ------------------------------------------------------------------ callbacks

    private fun handleTelemetry(value: ByteArray) {
        val r = TelemetryParser.parse(value, DataSource.BLE)
        val hex = value.toHex()
        if (r is ParseResult.Failure) log("ERR", "telemetry rejected: ${r.error} (${r.detail}) [$hex]")
        else log("RX", hex)
        _telemetry.tryEmit(TelemetryEvent(r, System.currentTimeMillis(), hex))
    }

    private fun handleNotify(uuid: UUID, value: ByteArray) {
        when (uuid) {
            TELEMETRY -> handleTelemetry(value)
            CONN_STATUS -> _linkStatus.value = DeviceLinkStatus.parse(value)
            ACK, WIFI_PROV -> {
                val asm = if (uuid == ACK) ackAssembler else provAssembler
                val full = asm.feed(value) ?: return
                val o = runCatching { json.parseToJsonElement(String(full)) as JsonObject }.getOrNull() ?: return
                // Never log Wi-Fi passwords or claim codes.
                log("RX", "${if (uuid == ACK) "ack" else "prov"} ${o.str("op") ?: o.str("status") ?: ""}")
                _messages.tryEmit(uuid to o)
            }
        }
    }

    private val callback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            _state.update { it.copy(lastGattStatus = status) }
            if (newState == BluetoothProfile.STATE_CONNECTED && status == BluetoothGatt.GATT_SUCCESS) {
                connectWait?.complete(status)
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                val pending = connectWait
                if (pending != null && pending.isActive) { pending.complete(if (status == 0) 133 else status); return }
                rssiJob?.cancel()
                runCatching { g.close() }
                if (gatt === g) gatt = null
                if (!userClosing) {
                    log("ERR", "link lost (GATT $status)")
                    _state.update { it.copy(phase = BlePhase.RECONNECT_WAIT, authenticated = false) }
                    linkDropped?.complete(DisconnectCause.LINK_LOST)
                }
            }
        }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) { servicesWait?.complete(status) }
        override fun onMtuChanged(g: BluetoothGatt, mtu: Int, status: Int) { mtuWait?.complete(mtu) }
        override fun onDescriptorWrite(g: BluetoothGatt, d: BluetoothGattDescriptor, status: Int) { descriptorWait?.complete(status) }
        override fun onCharacteristicWrite(g: BluetoothGatt, c: BluetoothGattCharacteristic, status: Int) { writeWait?.complete(status) }
        override fun onReadRemoteRssi(g: BluetoothGatt, rssi: Int, status: Int) {
            if (status == BluetoothGatt.GATT_SUCCESS) _state.update { it.copy(rssi = rssi) }
        }

        // API 33+
        override fun onCharacteristicRead(g: BluetoothGatt, c: BluetoothGattCharacteristic, value: ByteArray, status: Int) {
            readWait?.complete(status to value)
        }
        @Deprecated("Deprecated in Java")
        @Suppress("DEPRECATION")
        override fun onCharacteristicRead(g: BluetoothGatt, c: BluetoothGattCharacteristic, status: Int) {
            if (Build.VERSION.SDK_INT < 33) readWait?.complete(status to c.value)
        }
        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic, value: ByteArray) {
            handleNotify(c.uuid, value)
        }
        @Deprecated("Deprecated in Java")
        @Suppress("DEPRECATION")
        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic) {
            if (Build.VERSION.SDK_INT < 33) handleNotify(c.uuid, c.value ?: return)
        }
    }
}

internal fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.content
