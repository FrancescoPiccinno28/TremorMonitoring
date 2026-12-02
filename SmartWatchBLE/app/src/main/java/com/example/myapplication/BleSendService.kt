package com.example.blejsonsender

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.bluetooth.*
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.bluetooth.le.BluetoothLeScanner
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.SensorManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.ParcelUuid
import android.os.PowerManager
import android.util.Log
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationCompat
import com.example.myapplication.SensorDataCollector
import org.json.JSONObject
import java.time.Instant
import java.util.UUID

class BleSendService : Service() {
    companion object {
        private const val TAG = "BleSendService"
        private const val SERVICE_UUID = "12345678-1234-5678-1234-56789abcdef0"
        private const val CHAR_UUID = "12345678-1234-5678-1234-56789abcdef1"
        private const val CHANNEL_ID = "ble_send_channel"
        private const val NOTIF_ID = 1
        private const val BATCH_SIZE = 400
        private const val SCAN_TIMEOUT_MS = 30000L
    }

    private var batchId = 0
    private var samplesSentInBatch = 0

    private lateinit var scanner: BluetoothLeScanner
    private var scanCallback: ScanCallback? = null
    private var bluetoothGatt: BluetoothGatt? = null
    private var characteristic: BluetoothGattCharacteristic? = null
    private lateinit var sensorCollector: SensorDataCollector
    private lateinit var handler: Handler
    private lateinit var wakeLock: PowerManager.WakeLock
    private val prefs by lazy { getSharedPreferences(TAG, Context.MODE_PRIVATE) }

    override fun onCreate() {
        super.onCreate()
        handler = Handler(Looper.getMainLooper())
        createNotificationChannel()
        startForeground(NOTIF_ID, buildNotification("BLE Sender Running"))

        // Acquire partial WakeLock
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "$TAG:WakeLock")
        wakeLock.acquire()

        // Restore progress
        batchId = prefs.getInt("batchId", 0)
        samplesSentInBatch = prefs.getInt("samplesSent", 0)

        // Init sensors
        sensorCollector = SensorDataCollector(this)
        sensorCollector.start()

        // Init BLE
        val btManager = getSystemService(BLUETOOTH_SERVICE) as BluetoothManager
        val adapter = btManager.adapter
        if (!adapter.isEnabled) {
            stopSelf()
            return
        }
        scanner = adapter.bluetoothLeScanner
        startScanAndConnect()
    }

    @SuppressLint("MissingPermission")
    private fun startScanAndConnect() {
        scanCallback?.let { scanner.stopScan(it) }
        handler.removeCallbacksAndMessages(null)

        val filter = ScanFilter.Builder()
                .setServiceUuid(ParcelUuid(UUID.fromString(SERVICE_UUID)))
                .build()
        val settings = ScanSettings.Builder()
                .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
                .build()

        scanCallback = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                scanner.stopScan(this)
                connectDevice(result.device)
            }

            override fun onScanFailed(errorCode: Int) {
                Log.e(TAG, "Scan failed: $errorCode")
                retryScanLater()
            }
        }
        scanner.startScan(listOf(filter), settings, scanCallback)
        handler.postDelayed({ scanner.stopScan(scanCallback); retryScanLater() }, SCAN_TIMEOUT_MS)
    }

    @SuppressLint("MissingPermission")
    private fun connectDevice(device: BluetoothDevice) {
        if (!hasPermissions()) return
                bluetoothGatt = device.connectGatt(this, false, gattCallback, BluetoothDevice.TRANSPORT_LE)
    }

    private fun hasPermissions(): Boolean {
        return ActivityCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_SCAN) == PackageManager.PERMISSION_GRANTED &&
                ActivityCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
    }

    private val gattCallback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
            if (status == BluetoothGatt.GATT_SUCCESS && newState == BluetoothProfile.STATE_CONNECTED) {
                Log.d(TAG, "Connected, discovering services...")
                if (ActivityCompat.checkSelfPermission(
                        this@BleSendService,
                        Manifest.permission.BLUETOOTH_CONNECT
                    ) != PackageManager.PERMISSION_GRANTED
                ) {
                    // TODO: Consider calling
                    //    ActivityCompat#requestPermissions
                    // here to request the missing permissions, and then overriding
                    //   public void onRequestPermissionsResult(int requestCode, String[] permissions,
                    //                                          int[] grantResults)
                    // to handle the case where the user grants the permission. See the documentation
                    // for ActivityCompat#requestPermissions for more details.
                    return
                }
                gatt.requestConnectionPriority(BluetoothGatt.CONNECTION_PRIORITY_HIGH)
                gatt.discoverServices()
            } else {
                Log.w(TAG, "Disconnected or error: $status")
                retryScanLater()
            }
        }

        override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
            if (status == BluetoothGatt.GATT_SUCCESS) {
                if (ActivityCompat.checkSelfPermission(
                        this@BleSendService,
                        Manifest.permission.BLUETOOTH_CONNECT
                    ) != PackageManager.PERMISSION_GRANTED
                ) {
                    // TODO: Consider calling
                    //    ActivityCompat#requestPermissions
                    // here to request the missing permissions, and then overriding
                    //   public void onRequestPermissionsResult(int requestCode, String[] permissions,
                    //                                          int[] grantResults)
                    // to handle the case where the user grants the permission. See the documentation
                    // for ActivityCompat#requestPermissions for more details.
                    return
                }
                gatt.requestMtu(512)
            }
        }

        override fun onMtuChanged(gatt: BluetoothGatt, mtu: Int, status: Int) {
            if (status == BluetoothGatt.GATT_SUCCESS) {
                val service = gatt.getService(UUID.fromString(SERVICE_UUID))
                characteristic = service?.getCharacteristic(UUID.fromString(CHAR_UUID))?.apply {
                    writeType = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
                }
                characteristic?.let { sendNextSnapshot(gatt, it) }
            }
        }

        override fun onCharacteristicWrite(gatt: BluetoothGatt, char: BluetoothGattCharacteristic, status: Int) {
            if (status == BluetoothGatt.GATT_SUCCESS) {
                samplesSentInBatch++
                if (samplesSentInBatch >= BATCH_SIZE) {
                    batchId++
                    samplesSentInBatch = 0
                }
                // Persist progress
                prefs.edit()
                        .putInt("batchId", batchId)
                        .putInt("samplesSent", samplesSentInBatch)
                        .apply()
                sendNextSnapshot(gatt, char)
            } else {
                Log.e(TAG, "Write failed: $status")
                retryScanLater()
            }
        }
    }

    private fun retryScanLater() {
        handler.postDelayed({ startScanAndConnect() }, 2000)
    }

    @SuppressLint("MissingPermission")
    private fun sendNextSnapshot(gatt: BluetoothGatt, char: BluetoothGattCharacteristic) {
        val snapshotJson = sensorCollector.getSnapshotJsonWithBatchId(batchId)
        Log.d(TAG, "Sending JSON: $snapshotJson")
        char.value = snapshotJson.toByteArray(Charsets.UTF_8)
        gatt.writeCharacteristic(char)
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(CHANNEL_ID, "BLE Send Service", NotificationManager.IMPORTANCE_LOW)
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun buildNotification(text: String) =
        NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("BLE JSON Sender")
            .setContentText(text)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .build()

    override fun onDestroy() {
        wakeLock.release()
        if (ActivityCompat.checkSelfPermission(
                this@BleSendService,
                Manifest.permission.BLUETOOTH_CONNECT
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            // TODO: Consider calling
            //    ActivityCompat#requestPermissions
            // here to request the missing permissions, and then overriding
            //   public void onRequestPermissionsResult(int requestCode, String[] permissions,
            //                                          int[] grantResults)
            // to handle the case where the user grants the permission. See the documentation
            // for ActivityCompat#requestPermissions for more details.
            return
        }
        bluetoothGatt?.close()
        sensorCollector.stop()
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    override fun onBind(intent: Intent): IBinder? = null
}
