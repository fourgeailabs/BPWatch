package com.fourgeailabs.bpwatch.mobile.data

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * One blood-pressure tracking record.
 *
 * A record can come from several sources:
 * - "watch": heart rate measured on the Galaxy Watch, BP estimated from calibration
 * - "cuff":  a calibration point (cuff reading + simultaneous watch heart rate)
 * - "manual": hand-entered BP
 */
@Entity(tableName = "readings")
data class Reading(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val timestamp: Long,
    val heartRate: Float? = null,
    val sysCuff: Int? = null,
    val diaCuff: Int? = null,
    val sysEstimate: Int? = null,
    val diaEstimate: Int? = null,
    /** Experimental stress score 0-100 from the watch (-1/NULL = unknown). */
    val stress: Int? = null,
    val source: String = "manual",
    /**
     * v2.4.7: truthful measurement context.
     * - wristSide: "left" | "right" | null (null = user hasn't chosen yet).
     * - bodyPosition: a Health Connect BloodPressureRecord BODY_POSITION_*
     *   constant, or null when the posture wasn't reliably known. We never
     *   invent "sitting" — unknown stays unknown.
     * - movementDetected: true when the watch's accelerometer saw significant
     *   motion during the check (null = not measured, e.g. manual entries).
     */
    val wristSide: String? = null,
    val bodyPosition: Int? = null,
    val movementDetected: Boolean? = null,
)
