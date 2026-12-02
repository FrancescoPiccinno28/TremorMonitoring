package com.example.myapplication;


import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager

import org.json.JSONObject
import java.time.Instant

public class SensorDataCollector(context: Context) : SensorEventListener {
    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val accSensor = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    private val gyroSensor = sensorManager.getDefaultSensor(Sensor.TYPE_GYROSCOPE)
    private var lastAcc = FloatArray(3)
    private var lastGyro = FloatArray(3)

    fun start() {
        sensorManager.registerListener(this, accSensor, SensorManager.SENSOR_DELAY_NORMAL)
        sensorManager.registerListener(this, gyroSensor, SensorManager.SENSOR_DELAY_NORMAL)
    }
    fun stop() {
        sensorManager.unregisterListener(this)
    }
    override fun onSensorChanged(event: SensorEvent) {
        when (event.sensor.type) {
            Sensor.TYPE_ACCELEROMETER -> lastAcc = event.values.clone()
            Sensor.TYPE_GYROSCOPE     -> lastGyro = event.values.clone()
        }
    }
    override fun onAccuracyChanged(sensor: Sensor, accuracy: Int) {}

    fun getSnapshotJsonWithBatchId(batchId: Int): String {
        val json = JSONObject()
        json.put("batchId", batchId)
        json.put("timestamp", Instant.now().toString())
        val acc = JSONObject().apply {
            put("x", lastAcc[0]); put("y", lastAcc[1]); put("z", lastAcc[2])
        }
        val gyro = JSONObject().apply {
            put("x", lastGyro[0]); put("y", lastGyro[1]); put("z", lastGyro[2])
        }
        json.put("accel", acc)
        json.put("gyro", gyro)
        return json.toString()
    }
}
