package com.buildxhue.smartguard.data.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.ParcelUuid
import com.buildxhue.smartguard.core.protocol.BleProtocol
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class ScannedDevice(
    val address: String,
    val name: String?,
    val rssi: Int,
    val lastSeenMs: Long,
    val isSmartGuard: Boolean,
)

enum class ScanError { BLUETOOTH_OFF, PERMISSION_MISSING, LOCATION_OFF, SCAN_FAILED, TOO_FREQUENT, UNSUPPORTED }

class BleScanner(private val context: Context) {
    private val _devices = MutableStateFlow<List<ScannedDevice>>(emptyList())
    val devices: StateFlow<List<ScannedDevice>> = _devices.asStateFlow()
    private val _scanning = MutableStateFlow(false)
    val scanning: StateFlow<Boolean> = _scanning.asStateFlow()
    private val _error = MutableStateFlow<ScanError?>(null)
    val error: StateFlow<ScanError?> = _error.asStateFlow()

    private val handler = Handler(Looper.getMainLooper())
    private val found = LinkedHashMap<String, ScannedDevice>()
    private val serviceUuid = ParcelUuid.fromString(BleProtocol.SERVICE_UUID)
    private val startTimes = ArrayDeque<Long>()

    private val callback = object : ScanCallback() {
        @SuppressLint("MissingPermission")
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            val name = result.scanRecord?.deviceName ?: runCatching { result.device.name }.getOrNull()
            val adv = result.scanRecord?.serviceUuids?.contains(serviceUuid) == true
            val sg = adv || name == BleProtocol.DEVICE_NAME
            val d = ScannedDevice(result.device.address, name, result.rssi, System.currentTimeMillis(), sg)
            synchronized(found) {
                found[d.address] = d
                _devices.value = found.values.sortedWith(compareByDescending<ScannedDevice> { it.isSmartGuard }.thenByDescending { it.rssi })
            }
        }

        override fun onBatchScanResults(results: MutableList<ScanResult>) { results.forEach { onScanResult(0, it) } }

        override fun onScanFailed(errorCode: Int) {
            _scanning.value = false
            _error.value = ScanError.SCAN_FAILED
        }
    }

    @SuppressLint("MissingPermission")
    fun start(durationMs: Long = 15_000) {
        _error.value = null
        if (!BlePermissions.bluetoothSupported(context)) { _error.value = ScanError.UNSUPPORTED; return }
        if (!BlePermissions.hasAll(context)) { _error.value = ScanError.PERMISSION_MISSING; return }
        if (!BlePermissions.bluetoothEnabled(context)) { _error.value = ScanError.BLUETOOTH_OFF; return }
        if (!BlePermissions.locationServicesOkForScan(context)) { _error.value = ScanError.LOCATION_OFF; return }
        // Android silently drops scans started more than 5 times in 30 s.
        val now = System.currentTimeMillis()
        while (startTimes.isNotEmpty() && now - startTimes.first() > 30_000) startTimes.removeFirst()
        if (startTimes.size >= 5) { _error.value = ScanError.TOO_FREQUENT; return }
        startTimes.addLast(now)

        val scanner = (context.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager).adapter.bluetoothLeScanner
            ?: run { _error.value = ScanError.BLUETOOTH_OFF; return }
        stop()
        synchronized(found) { found.clear(); _devices.value = emptyList() }
        val settings = ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build()
        // No hardware filter: some phones drop name/UUID filtered results; we filter in software.
        scanner.startScan(null, settings, callback)
        _scanning.value = true
        handler.postDelayed({ stop() }, durationMs)
    }

    @SuppressLint("MissingPermission")
    fun stop() {
        handler.removeCallbacksAndMessages(null)
        if (!_scanning.value) return
        runCatching {
            (context.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager).adapter.bluetoothLeScanner?.stopScan(callback)
        }
        _scanning.value = false
    }
}
