package com.fourgeailabs.bpwatch.wear

import android.content.Context
import android.os.Handler
import android.os.HandlerThread
import kotlinx.coroutines.delay

/**
 * One self-contained heart-rate sampling run, usable from the UI or from the
 * background hourly check. The sensor listener runs on its own thread so this
 * works without a UI Looper.
 */
object HrMeasurement {
    const val DURATION_MS = 30_000L

    data class Result(
        /** Average heart rate in bpm. */
        val averageHr: Float,
        /** Raw bpm samples (for stress estimation). */
        val samples: List<Float>,
        /**
         * True when the hardware off-body sensor explicitly reported
         * off-body during this run (v2.3). Callers should treat this as
         * "watch not on wrist" and skip recording/alerts.
         */
        val offBody: Boolean = false,
        /**
         * v2.4.7: true when the accelerometer saw significant movement
         * during the sampling window. The HR→BP calibration was fitted on
         * resting readings, so a moving check's estimate deserves a
         * caution flag — never a silent number.
         */
        val movementDetected: Boolean = false,
    )

    /** @return the measurement, or null if no valid samples. */
    suspend fun measure(context: Context, durationMs: Long = DURATION_MS): Result? {
        val monitor = HeartRateMonitor(context)
        if (!monitor.available) return null
        // Start the hardware off-body sensor alongside the HR sensor when
        // present — its lastState is authoritative for this window.
        val offBodySensor = OffBodySensor(context)
        // v2.4.7: movement context rides along with the same window, so the
        // phone can report it truthfully instead of inventing a posture.
        val motion = MotionDetector(context)
        val samples = mutableListOf<Float>()
        val thread = HandlerThread("bpwatch-hr").apply { start() }
        try {
            monitor.onSample = { hr ->
                if (hr > 0f) samples.add(hr)
            }
            monitor.start(Handler(thread.looper))
            if (offBodySensor.present) offBodySensor.start(Handler(thread.looper))
            if (motion.available) motion.start(Handler(thread.looper))
            delay(durationMs)
        } finally {
            monitor.stop()
            offBodySensor.stop()
            motion.stop()
            thread.quitSafely()
        }
        val valid = samples.filter { it in 25f..250f }
        if (valid.isEmpty()) return null
        return Result(
            averageHr = valid.average().toFloat(),
            samples = valid,
            offBody = offBodySensor.lastState == false,
            movementDetected = if (motion.available) motion.movementDetected else false,
        )
    }
}
