package com.nikhil.tiltwall

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager

/** Listens only between start() and stop(), so the sensor is off while the screen is not visible. */
class TiltSensor(context: Context, private val onTilt: (step: Int, progress: Float) -> Unit) : SensorEventListener {
    private val manager = context.getSystemService(SensorManager::class.java)
    // The gyroscope feels every turn of the phone, however it is held; gravity is only the fallback.
    private val sensor = manager.getDefaultSensor(Sensor.TYPE_GYROSCOPE)
        ?: manager.getDefaultSensor(Sensor.TYPE_GRAVITY)
        ?: manager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    private var last = 0L

    val usesGyroscope get() = sensor?.type == Sensor.TYPE_GYROSCOPE
    val away get() = detector.away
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
        last = 0L
        running = manager.registerListener(this, sensor, SAMPLE_MICROS)
    }

    fun stop() {
        if (running) manager.unregisterListener(this)
        running = false
    }

    private companion object { const val SAMPLE_MICROS = 33_000 }

    override fun onSensorChanged(e: SensorEvent) {
        alive = true
        val step = if (e.sensor.type == Sensor.TYPE_GYROSCOPE) {
            val seconds = if (last == 0L) 0f else minOf((e.timestamp - last) / 1e9f, 0.1f)
            last = e.timestamp
            detector.turn(e.values[1], e.values[2], seconds)
        } else detector.feed(e.values[0], e.values[1], e.values[2])
        onTilt(step, detector.progress)
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
}
