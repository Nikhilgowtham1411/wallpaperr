package com.nikhil.tiltwall

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.SystemClock

/** Listens only between start() and stop(), so the sensor is off while the screen is not visible. */
class TiltSensor(context: Context, private val onStep: (Int) -> Unit) : SensorEventListener {
    private val manager = context.getSystemService(SensorManager::class.java)
    // TYPE_GRAVITY fuses the gyroscope where the phone has one.
    private val sensor = manager.getDefaultSensor(Sensor.TYPE_GRAVITY)
        ?: manager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    private val detector = TiltDetector()
    private var running = false

    fun start(threshold: Float) {
        detector.threshold = threshold
        if (running || sensor == null) return
        detector.reset()
        running = manager.registerListener(this, sensor, SensorManager.SENSOR_DELAY_GAME)
    }

    fun stop() {
        if (running) manager.unregisterListener(this)
        running = false
    }

    override fun onSensorChanged(e: SensorEvent) {
        val step = detector.feed(e.values[0], e.values[1], e.values[2], SystemClock.elapsedRealtime())
        if (step != 0) onStep(step)
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
}
