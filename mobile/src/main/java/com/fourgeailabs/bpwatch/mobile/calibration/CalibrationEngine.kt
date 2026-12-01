package com.fourgeailabs.bpwatch.mobile.calibration

import kotlin.math.roundToInt

/**
 * The honest core of this app.
 *
 * The Galaxy Watch's blood-pressure feature is Samsung-proprietary and only
 * works with Samsung phones. No public API exposes blood pressure
 * to third-party apps, so instead we do what Samsung's own feature does at a
 * high level: calibrate against a real cuff.
 *
 * Protocol: the user takes N (>=3) cuff readings while the watch measures
 * heart rate at the same time. We fit a least-squares line mapping resting
 * heart rate -> systolic and heart rate -> diastolic. Later watch readings
 * are run through that line to produce an ESTIMATE.
 *
 * This is a wellness estimate, not a medical measurement. Heart rate alone
 * is a weak predictor of blood pressure; the estimate is only as good as
 * the calibration, and it drifts as fitness, medication, or stress change.
 * Always confirm with a cuff before making any health decision.
 */
data class CalibrationPoint(
    val heartRate: Float,
    val sys: Int,
    val dia: Int,
)

data class CalibrationModel(
    val aSys: Double,
    val bSys: Double,
    val aDia: Double,
    val bDia: Double,
    val points: Int,
    /**
     * v2.4.7: root-mean-square of the fit residuals, in mmHg. This is the
     * honest error bar of the model on its own calibration data — a new
     * estimate is reported as sys ± sysRmse / dia ± diaRmse. It does NOT
     * capture drift over time, medication changes, or exertion; the true
     * uncertainty is larger, and the UI says so.
     */
    val sysRmse: Double = 0.0,
    val diaRmse: Double = 0.0,
    /**
     * v2.4.7: the heart-rate range the calibration actually covers. An
     * estimate for an HR outside [minHr, maxHr] is an extrapolation, not an
     * interpolation — the UI must flag it.
     */
    val minHr: Float = 0f,
    val maxHr: Float = 0f,
)

/**
 * v2.4.7: an estimate plus its honest uncertainty.
 *
 * @param plusMinusSys/Dia the ± mmHg band from the calibration residuals.
 * @param extrapolated true when [heartRate] lies outside the HR range the
 *   calibration was built on — the number is a guess beyond the data.
 */
data class EstimateWithUncertainty(
    val sys: Int,
    val dia: Int,
    val plusMinusSys: Int,
    val plusMinusDia: Int,
    val extrapolated: Boolean,
)

object CalibrationEngine {

    const val MIN_POINTS = 3

    fun fit(points: List<CalibrationPoint>): CalibrationModel? {
        if (points.size < MIN_POINTS) return null
        val sysLine = leastSquares(points.map { it.heartRate.toDouble() to it.sys.toDouble() })
            ?: return null
        val diaLine = leastSquares(points.map { it.heartRate.toDouble() to it.dia.toDouble() })
            ?: return null
        // v2.4.7: residual spread = the model's honest error bar on its own
        // calibration data. A tight cluster of points can still produce a
        // misleadingly small RMSE — the UI labels the band accordingly.
        val sysRmse = rmse(points, sysLine.first, sysLine.second) { it.sys.toDouble() }
        val diaRmse = rmse(points, diaLine.first, diaLine.second) { it.dia.toDouble() }
        val hrs = points.map { it.heartRate }
        return CalibrationModel(
            aSys = sysLine.first, bSys = sysLine.second,
            aDia = diaLine.first, bDia = diaLine.second,
            points = points.size,
            sysRmse = sysRmse,
            diaRmse = diaRmse,
            minHr = hrs.minOrNull() ?: 0f,
            maxHr = hrs.maxOrNull() ?: 0f,
        )
    }

    fun estimate(model: CalibrationModel, heartRate: Float): Pair<Int, Int> {
        val sys = (model.aSys * heartRate + model.bSys).toInt().coerceIn(70, 260)
        val dia = (model.aDia * heartRate + model.bDia).toInt().coerceIn(40, 160)
        return sys to dia
    }

    /**
     * v2.4.7: the estimate with its honest uncertainty band. The ± comes
     * from the calibration residuals (rounded up, minimum ±3 mmHg — a
     * cuff itself is only accurate to about ±3). [extrapolated] is true
     * when the heart rate falls outside the calibrated range.
     */
    fun estimateWithUncertainty(model: CalibrationModel, heartRate: Float): EstimateWithUncertainty {
        val (sys, dia) = estimate(model, heartRate)
        val extrapolated = heartRate < model.minHr || heartRate > model.maxHr
        return EstimateWithUncertainty(
            sys = sys,
            dia = dia,
            plusMinusSys = model.sysRmse.roundToInt().coerceAtLeast(3),
            plusMinusDia = model.diaRmse.roundToInt().coerceAtLeast(3),
            extrapolated = extrapolated,
        )
    }

    private fun rmse(
        points: List<CalibrationPoint>,
        slope: Double,
        intercept: Double,
        actual: (CalibrationPoint) -> Double,
    ): Double {
        val sumSq = points.sumOf { p ->
            val predicted = slope * p.heartRate + intercept
            val err = actual(p) - predicted
            err * err
        }
        return kotlin.math.sqrt(sumSq / points.size)
    }

    /** Ordinary least squares: returns (slope, intercept), or null if degenerate. */
    private fun leastSquares(xy: List<Pair<Double, Double>>): Pair<Double, Double>? {
        val n = xy.size.toDouble()
        val meanX = xy.sumOf { it.first } / n
        val meanY = xy.sumOf { it.second } / n
        val denom = xy.sumOf { (it.first - meanX) * (it.first - meanX) }
        if (denom == 0.0) return null // all heart rates identical: can't fit a line
        val slope = xy.sumOf { (it.first - meanX) * (it.second - meanY) } / denom
        return slope to (meanY - slope * meanX)
    }
}
