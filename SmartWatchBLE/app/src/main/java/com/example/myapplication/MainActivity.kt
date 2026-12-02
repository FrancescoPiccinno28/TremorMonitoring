package com.example.blejsonsender

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.example.blejsonsender.BleSendService

class MainActivity : ComponentActivity() {

    companion object {
        private const val REQUEST_PERM = 1001
        private const val TAG = "MainActivity"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Non abbiamo più layout BLE diretto: basta avviare il service
        Log.d(TAG, "onCreate: checking permissions and starting BleSendService")
        if (hasBlePermissions()) {
            startBleService()
        } else {
            ActivityCompat.requestPermissions(
                this,
                arrayOf(
                    Manifest.permission.BLUETOOTH_SCAN,
                    Manifest.permission.BLUETOOTH_CONNECT
                ),
                REQUEST_PERM
            )
        }
        finish() // chiudiamo Activity, operazioni in background
    }

    private fun hasBlePermissions(): Boolean =
        ContextCompat.checkSelfPermission(
            this, Manifest.permission.BLUETOOTH_SCAN
        ) == PackageManager.PERMISSION_GRANTED &&
                ContextCompat.checkSelfPermission(
                    this, Manifest.permission.BLUETOOTH_CONNECT
                ) == PackageManager.PERMISSION_GRANTED

    private fun startBleService() {
        val intent = Intent(this, BleSendService::class.java)
        startForegroundService(intent)
        Log.d(TAG, "BleSendService started")
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQUEST_PERM && grantResults.all { it == PackageManager.PERMISSION_GRANTED }) {
            Log.d(TAG, "Permissions granted, starting BleSendService")
            startBleService()
        } else {
            Log.e(TAG, "BLE permissions denied, cannot start service")
        }
        finish()
    }
}
