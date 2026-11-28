package com.buildxhue.smartguard.data.local

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiNetworkSpecifier
import android.os.Build
import com.buildxhue.smartguard.core.protocol.DataSource
import com.buildxhue.smartguard.core.protocol.ParseResult
import com.buildxhue.smartguard.core.protocol.WifiProtocol
import com.buildxhue.smartguard.core.wifi.WifiJsonParser
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.net.HttpURLConnection
import java.net.URL
import kotlin.coroutines.resume

enum class LocalPhase { IDLE, JOINING, CONNECTED, FAILED }

data class LocalState(val phase: LocalPhase = LocalPhase.IDLE, val error: String? = null, val consecutiveFailures: Int = 0)

/**
 * Offline local mode: talks to the device's own access point (192.168.4.1) over plain HTTP.
 * The AP has no internet, so every request is bound to that specific Wi-Fi Network object —
 * otherwise Android may route it over mobile data.
 */
class LocalWifiClient(private val context: Context, private val scope: CoroutineScope) {
    private val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    val state = MutableStateFlow(LocalState())
    private val _telemetry = MutableSharedFlow<Pair<ParseResult, Long>>(extraBufferCapacity = 8)
    val telemetry: SharedFlow<Pair<ParseResult, Long>> = _telemetry
    private var network: Network? = null
    private var callback: ConnectivityManager.NetworkCallback? = null
    private var pollJob: Job? = null

    fun connect(apPassword: String?) {
        disconnect()
        state.value = LocalState(LocalPhase.JOINING)
        pollJob = scope.launch {
            val net = findExistingDeviceNetwork() ?: requestDeviceNetwork(apPassword)
            if (net == null) {
                state.value = LocalState(LocalPhase.FAILED, "Could not join ${WifiProtocol.SSID}. " +
                    if (Build.VERSION.SDK_INT < 29) "Connect to it in Android Wi-Fi settings first." else "Check the password shown on the device display.")
                return@launch
            }
            network = net
            state.value = LocalState(LocalPhase.CONNECTED)
            var failures = 0
            while (isActive) {
                val body = runCatching { http(net, "GET", WifiProtocol.PATH_API) }.getOrNull()
                if (body == null) {
                    failures++
                    state.value = state.value.copy(consecutiveFailures = failures, error = "No response from device")
                    if (failures >= 5) state.value = state.value.copy(phase = LocalPhase.FAILED)
                } else {
                    if (failures > 0) state.value = LocalState(LocalPhase.CONNECTED)
                    failures = 0
                    _telemetry.tryEmit(WifiJsonParser.parse(body, DataSource.WIFI) to System.currentTimeMillis())
                }
                delay(1_000)
            }
        }
    }

    /** POST /mute toggles the permitted warning-level mute. Confirmation comes from the next /api sample. */
    suspend fun toggleMute(): Boolean {
        val n = network ?: return false
        return runCatching { http(n, "POST", WifiProtocol.PATH_MUTE) != null }.getOrDefault(false)
    }

    fun disconnect() {
        pollJob?.cancel(); pollJob = null
        callback?.let { runCatching { cm.unregisterNetworkCallback(it) } }
        callback = null; network = null
        state.value = LocalState()
    }

    /** The user may already be joined to the device AP (e.g. manually on Android 8/9). */
    private suspend fun findExistingDeviceNetwork(): Network? = withContext(Dispatchers.IO) {
        @Suppress("DEPRECATION")
        cm.allNetworks.firstOrNull { n ->
            cm.getNetworkCapabilities(n)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true &&
                runCatching { http(n, "GET", WifiProtocol.PATH_API, timeoutMs = 1500)?.contains("\"severity\"") == true }.getOrDefault(false)
        }
    }

    /** Android 10+: app-scoped connection via WifiNetworkSpecifier (system dialog, no internet expected). */
    private suspend fun requestDeviceNetwork(password: String?): Network? {
        if (Build.VERSION.SDK_INT < 29) return null
        val spec = WifiNetworkSpecifier.Builder().setSsid(WifiProtocol.SSID).apply {
            if (!password.isNullOrBlank()) setWpa2Passphrase(password)
        }.build()
        val req = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .setNetworkSpecifier(spec)
            .build()
        return withTimeoutOrNull(45_000) {
            suspendCancellableCoroutine { cont ->
                val cb = object : ConnectivityManager.NetworkCallback() {
                    override fun onAvailable(n: Network) { if (cont.isActive) cont.resume(n) }
                    override fun onUnavailable() { if (cont.isActive) cont.resume(null) }
                }
                callback = cb
                cm.requestNetwork(req, cb)
            }
        }
    }

    private fun http(net: Network, method: String, path: String, timeoutMs: Int = 2500): String? {
        val c = net.openConnection(URL(WifiProtocol.BASE_URL + path)) as HttpURLConnection
        return try {
            c.requestMethod = method
            c.connectTimeout = timeoutMs; c.readTimeout = timeoutMs
            c.useCaches = false
            if (method == "POST") { c.doOutput = true; c.outputStream.use { it.write(ByteArray(0)) } }
            val code = c.responseCode
            if (code in 200..299 || code == 409) c.inputStream.bufferedReader().use { it.readText() } else null
        } finally { c.disconnect() }
    }
}
