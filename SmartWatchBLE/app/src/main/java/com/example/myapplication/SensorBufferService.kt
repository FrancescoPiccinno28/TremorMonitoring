package com.example.blejsonsender

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Binder
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.Base64
import android.util.Log
import java.time.Instant
import java.util.UUID

typealias TripleF = Triple<Float, Float, Float>

class SensorBufferService : Service(), SensorEventListener {

    private val CHANNEL_ID = "SensorServiceChannel"
    private val TAG = "SensorService"

    // Binder interno per il binding
    inner class LocalBinder : Binder() {
        fun getService(): SensorBufferService = this@SensorBufferService
    }
    private val binder = LocalBinder()

    // Callback impostata da MainActivity
    private var bleCallback: ((String) -> Unit)? = null
    fun setBleCallback(cb: (String) -> Unit) {
        bleCallback = cb
    }

    private lateinit var sensorManager: SensorManager
    private var hrSensor: Sensor? = null
    private var gyroSensor: Sensor? = null
    private var accelSensor: Sensor? = null

    @Volatile private var pendingHr = 0f
    @Volatile private var pendingGyro = TripleF(0f,0f,0f)
    @Volatile private var pendingAccel = TripleF(0f,0f,0f)

    private val intervalMs = 2000L
    private val targetBatchSize = 400
    private val handler = Handler(Looper.getMainLooper())

    data class Snapshot(val timestamp: String, val hr: Float, val gyro: TripleF, val accel: TripleF)
    private val snapshotBuffer = mutableListOf<Snapshot>()
    private val bufferLock = Any()

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        sensorManager = getSystemService(Context.SENSOR_SERVICE) as SensorManager
        hrSensor    = sensorManager.getDefaultSensor(Sensor.TYPE_HEART_RATE)
        gyroSensor  = sensorManager.getDefaultSensor(Sensor.TYPE_GYROSCOPE)
        accelSensor = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)

        if (hrSensor == null && gyroSensor == null && accelSensor == null) {
            Log.e(TAG, "Nessun sensore disponibile, stopSelf()")
            stopSelf()
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Foreground notification
        val notif = Notification.Builder(this, CHANNEL_ID)
            .setContentTitle("Sensor Service")
            .setContentText("Raccolta dati sensori attiva")
            .setSmallIcon(android.R.drawable.ic_menu_info_details)
            .build()
        startForeground(1, notif)

        // Registro i listener a 200 Hz
        val usPeriod = (1_000_000.0 / 200.0).toInt()
        hrSensor?.let { sensorManager.registerListener(this, it, usPeriod) }
        gyroSensor?.let { sensorManager.registerListener(this, it, usPeriod) }
        accelSensor?.let { sensorManager.registerListener(this, it, usPeriod) }

        // Avvio flush periodico
        handler.postDelayed(flushRunnable, intervalMs)
        return START_STICKY
    }

    override fun onDestroy() {
        handler.removeCallbacks(flushRunnable)
        sensorManager.unregisterListener(this)
        super.onDestroy()
    }

    /** Rende il servizio bindable */
    override fun onBind(intent: Intent?): IBinder = binder

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {
        // non usato
    }

    override fun onSensorChanged(event: SensorEvent) {
        // Aggiorno ultimo valore
        when (event.sensor.type) {
            Sensor.TYPE_HEART_RATE ->
                pendingHr = event.values[0]
            Sensor.TYPE_GYROSCOPE ->
                pendingGyro = TripleF(event.values[0], event.values[1], event.values[2])
            Sensor.TYPE_ACCELEROMETER ->
                pendingAccel = TripleF(event.values[0], event.values[1], event.values[2])
        }

        // Creo snapshot e bufferizzo
        val snap = Snapshot(Instant.now().toString(), pendingHr, pendingGyro, pendingAccel)
        var toSend: List<Snapshot>? = null

        synchronized(bufferLock) {
            snapshotBuffer.add(snap)
            if (snapshotBuffer.size >= targetBatchSize) {
                toSend = snapshotBuffer.subList(0, targetBatchSize).toList()
                snapshotBuffer.subList(0, targetBatchSize).clear()
            }
        }

        toSend?.let { postBatchOverBle(it) }
    }

    private val flushRunnable = object : Runnable {
        override fun run() {
            var toSend: List<Snapshot>? = null
            synchronized(bufferLock) {
                if (snapshotBuffer.isNotEmpty()) {
                    toSend = snapshotBuffer.toList()
                    snapshotBuffer.clear()
                }
            }
            toSend?.let { postBatchOverBle(it) }
            handler.postDelayed(this, intervalMs)
        }
    }

    /** Suddivide in chunk, marca con msgId/index/total e invia via BLE */
    private fun postBatchOverBle(batch: List<Snapshot>) {
        // 1) Genera un ID univoco per il batch
        val msgId = UUID.randomUUID().toString()

        // 2) Serializza tutto il batch in JSON UTF-8
        val fullJson = batch.joinToString(prefix = """{"samples":[""", postfix = """]}""") { s ->
            """{"timestamp":"${s.timestamp}","hr":${s.hr},"gyro":{"x":${s.gyro.first},"y":${s.gyro.second},"z":${s.gyro.third}},"accel":{"x":${s.accel.first},"y":${s.accel.second},"z":${s.accel.third}}}"""
        }
        val payloadBytes = fullJson.toByteArray(Charsets.UTF_8)

        // 3) Definisci la dimensione massima di payload utile (MTU 23 - 3 header = 20)
        val maxDataBytes = 20

        // 4) Calcola quanti chunk servono
        val totalChunks = (payloadBytes.size + maxDataBytes - 1) / maxDataBytes

        // 5) Invia ogni chunk come JSON con header
        for (index in 0 until totalChunks) {
            val start = index * maxDataBytes
            val end = minOf(start + maxDataBytes, payloadBytes.size)
            val chunkData = payloadBytes.copyOfRange(start, end)

            // Costruisci l’header JSON
            val headerJson = """
                {
                  "msgId":"$msgId",
                  "index":$index,
                  "total":$totalChunks,
                  "data":"${Base64.encodeToString(chunkData, Base64.NO_WRAP)}"
                }
            """.trimIndent()

            // Log per debug
            Log.d(TAG, "BLE chunk $index/$totalChunks for msgId=$msgId: ${chunkData.size} bytes")

            // Invio
            bleCallback?.invoke(headerJson)
                ?: Log.e(TAG, "BLE callback non impostata, frammento perso")
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Sensor Service",
                NotificationManager.IMPORTANCE_LOW
            )
            getSystemService(NotificationManager::class.java)
                .createNotificationChannel(channel)
        }
    }
}