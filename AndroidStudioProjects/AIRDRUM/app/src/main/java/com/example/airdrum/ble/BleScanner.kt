package com.example.airdrum.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.os.ParcelUuid
import com.example.airdrum.model.BleConstants
import com.example.airdrum.model.ScannedBleDevice
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.ConcurrentHashMap

class BleScanner(context: Context) {

    private val bluetoothManager =
        context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
    private val bluetoothAdapter: BluetoothAdapter?
        get() = bluetoothManager?.adapter

    private val foundMap = ConcurrentHashMap<String, ScannedBleDevice>()

    private val _devices = MutableStateFlow<List<ScannedBleDevice>>(emptyList())
    val devices: StateFlow<List<ScannedBleDevice>> = _devices.asStateFlow()

    private val _isScanning = MutableStateFlow(false)
    val isScanning: StateFlow<Boolean> = _isScanning.asStateFlow()

    private var showAllDevices: Boolean = false

    private val scanCallback = object : ScanCallback() {
        @SuppressLint("MissingPermission")
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            val device = result.device ?: return
            val address = device.address ?: return
            val name = result.scanRecord?.deviceName ?: device.name ?: "未知设备"
            val serviceUuids = result.scanRecord?.serviceUuids.orEmpty()
            val hasMidi = serviceUuids.contains(ParcelUuid(BleConstants.MIDI_SERVICE_UUID))

            val likelyStick = hasMidi ||
                name.contains("drum", ignoreCase = true) ||
                name.contains("midi", ignoreCase = true) ||
                name.contains("esp", ignoreCase = true)

            if (!showAllDevices && !likelyStick) return

            foundMap[address] = ScannedBleDevice(
                name = name,
                address = address,
                rssi = result.rssi,
                hasMidiService = hasMidi
            )
            publishSorted()
        }

        override fun onScanFailed(errorCode: Int) {
            _isScanning.value = false
        }
    }

    private fun publishSorted() {
        _devices.value = foundMap.values.sortedWith(
            compareByDescending<ScannedBleDevice> { it.hasMidiService }
                .thenByDescending { it.rssi }
        )
    }

    @SuppressLint("MissingPermission")
    fun startScan(includeAll: Boolean = false): Boolean {
        val adapter = bluetoothAdapter
        if (adapter == null || !adapter.isEnabled) return false
        val scanner = adapter.bluetoothLeScanner ?: return false

        stopScan()
        showAllDevices = includeAll
        foundMap.clear()
        _devices.value = emptyList()

        val settings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
            .build()

        scanner.startScan(null, settings, scanCallback)
        _isScanning.value = true
        return true
    }

    @SuppressLint("MissingPermission")
    fun stopScan() {
        if (!_isScanning.value) return
        bluetoothAdapter?.bluetoothLeScanner?.stopScan(scanCallback)
        _isScanning.value = false
    }
}
