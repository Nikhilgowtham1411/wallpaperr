package com.nikhil.tiltwall

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager

/** Listens only between start() and stop(), so the sensor is off while the screen is not visible. */
class TiltSensor(context: Context, private val onTilt: (step: Int, progress: Float) -> Unit) : SensorEventListener {
    private val manager = context.getSystemService(SensorManager::class.java)
    // TYPE_GRAVITY fuses the gyroscope where the phone has one.
    private val sensor = manager.getDefaultSensor(Sensor.TYPE_GRAVITY)
        ?: manager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    private val detector = TiltDetector()
    private var running = false

    /** True once the sensor has delivered a reading since the last start(). */
    var alive = false
        private set

    fun start(threshold: Float, bothNext: Boolean) {
        detector.threshold = threshold
        detector.bothNext = bothNext
        if (running || sensor == null) return
        detector.reset()
        alive = false
        running = manager.registerListener(this, sensor, SAMPLE_MICROS)
    }

    fun stop() {
        if (running) manager.unregisterListener(this)
        running = false
    }

    private companion object { const val SAMPLE_MICROS = 33_000 }

    override fun onSensorChanged(e: SensorEvent) {
        alive = true
        val step = detector.feed(e.values[0], e.values[1], e.values[2])
        onTilt(step, detector.progress)
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
}
