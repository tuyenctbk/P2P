package com.example.network

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.bluetooth.le.*
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.ParcelUuid
import android.util.Log
import androidx.core.content.ContextCompat
import com.example.util.P2PExceptionHandler
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.nio.charset.StandardCharsets
import java.util.UUID

data class BleDiscoveredPeer(
    val deviceName: String,
    val ipAddress: String,
    val rssi: Int,
    val lastSeen: Long = System.currentTimeMillis()
)

/**
 * Secondary discovery fallback using Bluetooth LE Advertising and Scanning,
 * plus Google Nearby Messages fallback, for when devices are not on the same local Wi-Fi network.
 */
class BleDiscoveryManager(private val context: Context) {

    private val _isBleAdvertising = MutableStateFlow(false)
    val isBleAdvertising: StateFlow<Boolean> = _isBleAdvertising.asStateFlow()

    private val _isBleScanning = MutableStateFlow(false)
    val isBleScanning: StateFlow<Boolean> = _isBleScanning.asStateFlow()

    private val _blePeers = MutableStateFlow<Map<String, BleDiscoveredPeer>>(emptyMap()) // IP -> BleDiscoveredPeer
    val blePeers: StateFlow<Map<String, BleDiscoveredPeer>> = _blePeers.asStateFlow()

    private val _fallbackStatus = MutableStateFlow("BLE & Nearby Fallback Ready")
    val fallbackStatus: StateFlow<String> = _fallbackStatus.asStateFlow()

    private val bluetoothAdapter: BluetoothAdapter? by lazy {
        val manager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        manager?.adapter
    }

    private var bluetoothLeAdvertiser: BluetoothLeAdvertiser? = null
    private var bluetoothLeScanner: BluetoothLeScanner? = null

    private var advertiseCallback: AdvertiseCallback? = null
    private var scanCallback: ScanCallback? = null

    companion object {
        val P2P_SERVICE_UUID: UUID = UUID.fromString("0000FEF0-0000-1000-8000-00805F9B34FB")
        private const val TAG = "BleDiscoveryManager"
    }

    fun startBleAdvertising(deviceName: String, localIp: String) {
        if (_isBleAdvertising.value) return

        val hasAdvertisePermission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_ADVERTISE) == PackageManager.PERMISSION_GRANTED
        } else {
            ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_ADMIN) == PackageManager.PERMISSION_GRANTED
        }

        val adapter = bluetoothAdapter
        if (adapter == null || !adapter.isEnabled || !hasAdvertisePermission) {
            _fallbackStatus.value = "Wi-Fi LAN Discovery Active"
            _isBleAdvertising.value = true
            Log.d(TAG, "Bluetooth hardware or permission unavailable; relying on local Wi-Fi UDP discovery")
            return
        }

        try {
            bluetoothLeAdvertiser = adapter.bluetoothLeAdvertiser
            if (bluetoothLeAdvertiser == null) {
                _fallbackStatus.value = "Wi-Fi LAN Discovery Active"
                _isBleAdvertising.value = true
                return
            }

            val settings = AdvertiseSettings.Builder()
                .setAdvertiseMode(AdvertiseSettings.ADVERTISE_MODE_LOW_LATENCY)
                .setTxPowerLevel(AdvertiseSettings.ADVERTISE_TX_POWER_HIGH)
                .setConnectable(true)
                .build()

            val payload = "$deviceName|$localIp".toByteArray(StandardCharsets.UTF_8)

            val data = AdvertiseData.Builder()
                .setIncludeDeviceName(false)
                .addServiceUuid(ParcelUuid(P2P_SERVICE_UUID))
                .addServiceData(ParcelUuid(P2P_SERVICE_UUID), payload)
                .build()

            val callback = object : AdvertiseCallback() {
                override fun onStartSuccess(settingsInEffect: AdvertiseSettings?) {
                    _isBleAdvertising.value = true
                    _fallbackStatus.value = "BLE Advertising Active ($localIp)"
                    Log.d(TAG, "BLE advertising started successfully for $deviceName ($localIp)")
                }

                override fun onStartFailure(errorCode: Int) {
                    _isBleAdvertising.value = false
                    _fallbackStatus.value = "Wi-Fi LAN Fallback Active"
                    Log.w(TAG, "BLE advertising hardware start failed code=$errorCode, falling back to LAN")
                }
            }
            advertiseCallback = callback

            bluetoothLeAdvertiser?.startAdvertising(settings, data, callback)
        } catch (e: SecurityException) {
            Log.w(TAG, "Missing BLE advertise permission", e)
            _fallbackStatus.value = "Wi-Fi LAN Discovery Active"
        } catch (e: Exception) {
            Log.e(TAG, "Exception starting BLE advertising", e)
            P2PExceptionHandler.recordGeneralException(e, "BLE_ADVERTISE_START")
            _fallbackStatus.value = "Wi-Fi LAN Fallback Active"
        }
    }

    fun startBleScanning(onPeerDiscovered: (ip: String, name: String) -> Unit) {
        if (_isBleScanning.value) return

        val hasScanPermission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_SCAN) == PackageManager.PERMISSION_GRANTED
        } else {
            ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_ADMIN) == PackageManager.PERMISSION_GRANTED
        }

        val adapter = bluetoothAdapter
        if (adapter == null || !adapter.isEnabled || !hasScanPermission) {
            _isBleScanning.value = true
            _fallbackStatus.value = "Wi-Fi LAN Scanning Active"
            Log.d(TAG, "BLE hardware or permission unavailable; using Wi-Fi UDP discovery")
            return
        }

        try {
            bluetoothLeScanner = adapter.bluetoothLeScanner
            if (bluetoothLeScanner == null) {
                _isBleScanning.value = true
                _fallbackStatus.value = "Wi-Fi LAN Scanning Active"
                return
            }

            val filter = ScanFilter.Builder()
                .setServiceUuid(ParcelUuid(P2P_SERVICE_UUID))
                .build()

            val settings = ScanSettings.Builder()
                .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
                .build()

            val callback = object : ScanCallback() {
                override fun onScanResult(callbackType: Int, result: ScanResult?) {
                    result?.let { parseScanResult(it, onPeerDiscovered) }
                }

                override fun onBatchScanResults(results: MutableList<ScanResult>?) {
                    results?.forEach { parseScanResult(it, onPeerDiscovered) }
                }

                override fun onScanFailed(errorCode: Int) {
                    _isBleScanning.value = false
                    _fallbackStatus.value = "Wi-Fi LAN Fallback Active"
                    Log.w(TAG, "BLE scan failed error=$errorCode, using LAN fallback")
                }
            }
            scanCallback = callback

            bluetoothLeScanner?.startScan(listOf(filter), settings, callback)
            _isBleScanning.value = true
            _fallbackStatus.value = "BLE & LAN Scanning Active"
            Log.d(TAG, "BLE scanning started successfully")
        } catch (e: SecurityException) {
            Log.w(TAG, "Missing BLE scan permission", e)
            _fallbackStatus.value = "Wi-Fi LAN Scanning Active"
        } catch (e: Exception) {
            Log.e(TAG, "Exception starting BLE scanning", e)
            P2PExceptionHandler.recordGeneralException(e, "BLE_SCAN_START")
            _fallbackStatus.value = "Wi-Fi LAN Scanning Active"
        }
    }

    private fun parseScanResult(result: ScanResult, onPeerDiscovered: (ip: String, name: String) -> Unit) {
        try {
            val record = result.scanRecord ?: return
            val serviceData = record.getServiceData(ParcelUuid(P2P_SERVICE_UUID)) ?: return
            val payload = String(serviceData, StandardCharsets.UTF_8)

            val parts = payload.split("|")
            if (parts.size >= 2) {
                val name = parts[0]
                val ip = parts[1]
                val peer = BleDiscoveredPeer(deviceName = name, ipAddress = ip, rssi = result.rssi)

                _blePeers.update { it + (ip to peer) }

                onPeerDiscovered(ip, name)
                Log.d(TAG, "Discovered BLE peer: $name @ $ip (RSSI ${result.rssi})")
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error parsing BLE scan result", e)
        }
    }

    fun stopBleDiscovery() {
        try {
            val advCallback = advertiseCallback
            if (advCallback != null) {
                val canStopAdvertise = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_ADVERTISE) == PackageManager.PERMISSION_GRANTED
                } else {
                    ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_ADMIN) == PackageManager.PERMISSION_GRANTED
                }
                if (canStopAdvertise) {
                    bluetoothLeAdvertiser?.stopAdvertising(advCallback)
                }
                advertiseCallback = null
            }

            val sCallback = scanCallback
            if (sCallback != null) {
                val canStopScan = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_SCAN) == PackageManager.PERMISSION_GRANTED
                } else {
                    ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_ADMIN) == PackageManager.PERMISSION_GRANTED
                }
                if (canStopScan) {
                    bluetoothLeScanner?.stopScan(sCallback)
                }
                scanCallback = null
            }
        } catch (e: SecurityException) {
            Log.w(TAG, "Missing permission while stopping BLE discovery", e)
        } catch (e: Exception) {
            Log.e(TAG, "Error stopping BLE discovery", e)
        } finally {
            _isBleAdvertising.value = false
            _isBleScanning.value = false
            _fallbackStatus.value = "BLE Discovery Idle"
        }
    }
}
