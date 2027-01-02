package com.journex.safety.utils

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import kotlin.math.sqrt

/**
 * Pure-Android accelerometer shake detector for discreet pocket SOS triggering.
 * Requires 3 strong shakes (>2.6G) within 1.5 seconds, with a 10-second cooldown.
 */
class ShakeDetector(
    private val context: Context,
    private val onShakeTriggered: () -> Unit
) : SensorEventListener {

    private var sensorManager: SensorManager? = null
    private var accelerometer: Sensor? = null
    private var shakeCount = 0
    private var firstShakeTimeMs = 0L
    private var lastPeakTimeMs = 0L
    private var lastTriggerTimeMs = 0L

    companion object {
        private const val SHAKE_THRESHOLD_G = 1.80f
        private const val SHAKE_WINDOW_MS = 3000L
        private const val MIN_PEAK_GAP_MS = 450L
        private const val REQUIRED_SHAKES = 3
        private const val COOLDOWN_MS = 10_000L

        fun isShakeMagnitudeExceeded(x: Float, y: Float, z: Float): Boolean {
            val gForce = sqrt((x * x + y * y + z * z).toDouble()) / SensorManager.GRAVITY_EARTH
            return gForce >= SHAKE_THRESHOLD_G
        }
    }

    fun start() {
        val sm = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager ?: return
        val accel = sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) ?: return
        sensorManager = sm
        accelerometer = accel
        sm.registerListener(this, accel, SensorManager.SENSOR_DELAY_GAME)
    }

    fun stop() {
        sensorManager?.unregisterListener(this)
        sensorManager = null
        accelerometer = null
    }

    override fun onSensorChanged(event: SensorEvent?) {
        if (event == null) return
        val now = System.currentTimeMillis()
        if (now - lastTriggerTimeMs < COOLDOWN_MS) return

        if (isShakeMagnitudeExceeded(event.values[0], event.values[1], event.values[2])) {
            if (now - lastPeakTimeMs < MIN_PEAK_GAP_MS) return
            lastPeakTimeMs = now

            if (now - firstShakeTimeMs > SHAKE_WINDOW_MS) {
                shakeCount = 1
                firstShakeTimeMs = now
            } else {
                shakeCount += 1
            }

            if (shakeCount >= REQUIRED_SHAKES) {
                shakeCount = 0
                lastTriggerTimeMs = now
                onShakeTriggered()
            }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
}
