package io.github.gazzycodes.storagexray.core

import kotlin.math.abs
import kotlin.math.roundToLong

/** Sizes are shown in base 1000 (1 GB = 1,000,000,000 bytes), the same way Android's Settings shows them. */
object Units {
    /** "1 file", "2 files", "1,204 files". */
    fun count(n: Int, one: String, many: String = one + "s"): String = "%,d %s".format(n, if (n == 1) one else many)

    const val KB = 1_000L
    const val MB = 1_000_000L
    const val GB = 1_000_000_000L
    const val DAY_MS = 86_400_000L
    const val HOUR_MS = 3_600_000L

    fun bytes(b: Long): String {
        val a = abs(b)
        val sign = if (b < 0) "-" else ""
        return sign + when {
            a >= 100 * GB -> "${(a.toDouble() / GB).roundToLong()} GB"
            a >= GB -> one(a.toDouble() / GB) + " GB"
            a >= 100 * MB -> "${(a.toDouble() / MB).roundToLong()} MB"
            a >= MB -> one(a.toDouble() / MB) + " MB"
            a >= KB -> "${(a.toDouble() / KB).roundToLong()} kB"
            else -> "$a B"
        }
    }

    /** "+1.2 GB", "-300 MB", "no change". */
    fun delta(b: Long): String = when {
        b == 0L -> "no change"
        b > 0 -> "+" + bytes(b)
        else -> bytes(b)
    }

    private fun one(v: Double): String {
        val r = (v * 10).roundToLong()
        return if (r % 10 == 0L) "${r / 10}" else "${r / 10}.${r % 10}"
    }

    fun days(ms: Long): Double = ms.toDouble() / DAY_MS
}
