package com.fourgeailabs.bpwatch.wear

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Handler
import kotlin.math.sqrt

/**
 * v2.4.7: movement context for BP checks.
 *
 * A wrist accelerometer cannot tell sitting from standing — the wrist hangs
 * much the same way in both. What it CAN tell, reliably, is still versus
 * moving: the variance of the acceleration magnitude over the sampling
 * window. A check taken while walking (or gesturing, or doing the dishes)
 * drives heart rate up through exertion, and the HR→BP calibration was
 * fitted on resting readings — so a moving check deserves a warning, not a
 * silent number.
 *
 * This sampler runs alongside [HrMeasurement.measure]: start it just before
 * the HR window, stop it just after, and read [movementDetected].
 *
 * Threshold: the standard deviation of |a| − g over the window. Bench
 * testing on Wear OS hardware puts a truly still wrist under ~0.15 m/s²
 * and any walking well above 0.6 m/s²; 0.35 m/s² splits them with margin.
 * When in doubt we report *moving* — a false "still" would launder a bad
 * reading, while a false "moving" only adds a caution note.
 */
class MotionDetector(context: Context) {

    private val sensorManager =
        context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val accelerometer: Sensor? =
        sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)

    /** True when the hardware has an accelerometer at all. */
    val available: Boolean get() = accelerometer != null

    private val magnitudes = mutableListOf<Float>()
    private var listener: SensorEventListener? = null

    fun start(handler: Handler) {
        val sensor = accelerometer ?: return
        magnitudes.clear()
        val l = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                val x = event.values[0]
                val y = event.values[1]
                val z = event.values[2]
                magnitudes.add(sqrt(x * x + y * y + z * z))
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }
        listener = l
        // SENSOR_DELAY_NORMAL (~5 Hz) is plenty for still-vs-moving and sips
        // battery; we only run for the 30 s measurement window.
        sensorManager.registerListener(l, sensor, SensorManager.SENSOR_DELAY_NORMAL, handler)
    }

    fun stop() {
        listener?.let { sensorManager.unregisterListener(it) }
        listener = null
    }

    /**
     * True when the window looked active. Needs a minimum sample count —
     * with too few samples we say "unknown, assume moving" (false caution
     * beats a laundered reading).
     */
    val movementDetected: Boolean
        get() {
            if (magnitudes.size < MIN_SAMPLES) return true
            val mean = magnitudes.average()
            val variance = magnitudes.sumOf { (it - mean) * (it - mean) } / magnitudes.size
            return sqrt(variance) > MOVEMENT_STD_THRESHOLD
        }

    companion object {
        /** ~5 Hz for 30 s ≈ 150 samples; 25 is a very forgiving floor. */
        private const val MIN_SAMPLES = 25
        /** m/s² of std-dev in |a| above which the wrist was moving. */
        private const val MOVEMENT_STD_THRESHOLD = 0.35f
    }
}
