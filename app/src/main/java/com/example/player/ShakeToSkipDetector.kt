package com.example.player

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.sqrt

/**
 * Battery-safe accelerometer Shake-to-Skip detector.
 * Registers only while Shake-to-Skip is enabled AND audio is actively playing,
 * with gravity low-pass filtering, configurable sensitivity, and 1.8s debounce cooldown.
 */
@Singleton
class ShakeToSkipDetector @Inject constructor(
    @ApplicationContext private val context: Context,
) : SensorEventListener {

    private val sensorManager: SensorManager? =
        context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    private val accelerometer: Sensor? =
        sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)

    private var isListening: Boolean = false
    private var sensitivityLevel: Int = 2 // 1 = Gentle, 2 = Normal, 3 = Firm
    private var onShakeCallback: (() -> Unit)? = null

    private var gravityX = 0f
    private var gravityY = 0f
    private var gravityZ = SensorManager.GRAVITY_EARTH
    private var lastShakeTimestampMs = 0L

    fun startListening(sensitivity: Int, onShake: () -> Unit) {
        sensitivityLevel = sensitivity.coerceIn(1, 3)
        onShakeCallback = onShake
        val mgr = sensorManager ?: return
        val sensor = accelerometer ?: return
        if (isListening) return
        gravityX = 0f
        gravityY = 0f
        gravityZ = SensorManager.GRAVITY_EARTH
        mgr.registerListener(this, sensor, SensorManager.SENSOR_DELAY_UI)
        isListening = true
    }

    fun updateSensitivity(sensitivity: Int) {
        sensitivityLevel = sensitivity.coerceIn(1, 3)
    }

    fun stopListening() {
        if (!isListening) return
        runCatching { sensorManager?.unregisterListener(this) }
        isListening = false
    }

    override fun onSensorChanged(event: SensorEvent?) {
        if (event == null || event.sensor.type != Sensor.TYPE_ACCELEROMETER) return

        // Low-pass filter to isolate gravity
        val alpha = 0.82f
        gravityX = alpha * gravityX + (1f - alpha) * event.values[0]
        gravityY = alpha * gravityY + (1f - alpha) * event.values[1]
        gravityZ = alpha * gravityZ + (1f - alpha) * event.values[2]

        // High-pass filter to isolate linear shake acceleration (m/s^2)
        val linX = event.values[0] - gravityX
        val linY = event.values[1] - gravityY
        val linZ = event.values[2] - gravityZ
        val magnitude = sqrt(linX * linX + linY * linY + linZ * linZ)

        val threshold = when (sensitivityLevel) {
            1 -> 11.2f // Gentle shake
            3 -> 18.0f // Firm shake (pocket/gym)
            else -> 14.2f // Normal shake
        }

        val now = System.currentTimeMillis()
        if (magnitude >= threshold && (now - lastShakeTimestampMs) >= SHAKE_COOLDOWN_MS) {
            lastShakeTimestampMs = now
            triggerSubtleHaptic()
            onShakeCallback?.invoke()
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    private fun triggerSubtleHaptic() {
        runCatching {
            val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                (context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }
            if (vibrator?.hasVibrator() == true) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    vibrator.vibrate(VibrationEffect.createOneShot(45L, VibrationEffect.DEFAULT_AMPLITUDE))
                } else {
                    @Suppress("DEPRECATION")
                    vibrator.vibrate(45L)
                }
            }
        }
    }

    companion object {
        private const val SHAKE_COOLDOWN_MS = 1_800L
    }
}
