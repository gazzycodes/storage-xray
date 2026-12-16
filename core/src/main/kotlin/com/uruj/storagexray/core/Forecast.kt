package com.uruj.storagexray.core

/** When the phone is expected to run out of space. */
sealed class ForecastResult {
    /** Fewer than [Forecast.MIN_POINTS] snapshots or under [Forecast.MIN_SPAN_MS] of history. */
    data class NotEnoughData(val daysOfData: Double) : ForecastResult()
    /** Used space is steady or falling. */
    data class Steady(val perDay: Long) : ForecastResult()
    /** Used space grows by [perDay] bytes a day and reaches [fullAt] (ms), when free space drops to the reserve. */
    data class FillingUp(val perDay: Long, val fullAt: Long, val alreadyFull: Boolean) : ForecastResult()
}

object Forecast {
    const val MIN_POINTS = 4
    const val MIN_SPAN_MS = 3 * Units.DAY_MS
    const val WINDOW_MS = 14 * Units.DAY_MS
    /** Growth under 20 MB a day is treated as steady. */
    const val STEADY_PER_DAY = 20 * Units.MB
    /** "Full" means free space down to 500 MB, where Android starts to misbehave. */
    const val RESERVE = 500 * Units.MB
    /** Forecasts further out than this are not shown as a date. */
    const val MAX_DAYS = 730

    fun forecast(history: List<Snapshot>): ForecastResult {
        // A snapshot where Android couldn't report the drive's size has no usable reading.
        val s = history.filter { it.totalBytes > 0 }.sortedBy { it.time }
        if (s.isEmpty()) return ForecastResult.NotEnoughData(0.0)
        val latest = s.last()
        val window = s.filter { it.time >= latest.time - WINDOW_MS }
        val span = window.last().time - window.first().time
        if (window.size < MIN_POINTS || span < MIN_SPAN_MS) return ForecastResult.NotEnoughData(Units.days(span))
        val slopePerMs = slope(window.map { Point(it.time, it.usedBytes) })
        val perDay = (slopePerMs * Units.DAY_MS).toLong()
        if (perDay < STEADY_PER_DAY) return ForecastResult.Steady(perDay)
        val room = latest.freeBytes - RESERVE
        if (room <= 0) return ForecastResult.FillingUp(perDay, latest.time, alreadyFull = true)
        val days = room.toDouble() / perDay
        if (days > MAX_DAYS) return ForecastResult.Steady(perDay)
        return ForecastResult.FillingUp(perDay, latest.time + (days * Units.DAY_MS).toLong(), alreadyFull = false)
    }

    /** Least-squares slope (value per ms). Returns 0 for fewer than 2 distinct times. */
    fun slope(points: List<Point>): Double {
        if (points.size < 2) return 0.0
        val t0 = points.minOf { it.time }
        val xs = points.map { (it.time - t0).toDouble() }
        val ys = points.map { it.value.toDouble() }
        val mx = xs.average()
        val my = ys.average()
        var num = 0.0
        var den = 0.0
        for (i in xs.indices) {
            num += (xs[i] - mx) * (ys[i] - my)
            den += (xs[i] - mx) * (xs[i] - mx)
        }
        return if (den == 0.0) 0.0 else num / den
    }
}
