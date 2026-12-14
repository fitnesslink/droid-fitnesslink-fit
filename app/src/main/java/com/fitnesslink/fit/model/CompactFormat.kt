package com.fitnesslink.fit.model

import java.text.NumberFormat
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToLong

/**
 * Display-only compact formatting shared by Home Dashboard cards and the
 * Progress metric registry (Home Dashboard PRD §7.1; iOS `CompactFormat`).
 * Detailed reports keep full precision; this only shortens what fits on a
 * card (HD-ISS-003).
 */
object CompactFormat {
    /**
     * 850 → "850", 3,100 → "3.1k", 12,479 → "12.5k", 125,400 → "125.4k",
     * 1,250,000 → "1.25M". Trailing ".0" is dropped (3,000 → "3k").
     */
    fun number(value: Double): String {
        val magnitude = abs(value)
        val sign = if (value < 0) "−" else ""
        if (magnitude >= 1_000_000) return sign + trimmed(magnitude / 1_000_000, 2) + "M"
        if (magnitude >= 1_000) {
            // 999,950 would round to "1000k"; promote it to millions.
            val thousands = Math.round(magnitude / 100) / 10.0
            if (thousands >= 1000) return sign + trimmed(magnitude / 1_000_000, 2) + "M"
            return sign + trimmed(thousands, 1) + "k"
        }
        return sign + grouped(magnitude)
    }

    /** Whole numbers with grouping separators ("1,406"). */
    fun grouped(value: Double): String = NumberFormat.getIntegerInstance().format(value.roundToLong())

    /** 25 min → "25m", 60 min → "1h", 158 min → "2h 38m". */
    fun duration(seconds: Double): String {
        val totalMinutes = Math.round(seconds / 60).toInt()
        val h = totalMinutes / 60
        val m = totalMinutes % 60
        if (h == 0) return "${m}m"
        return if (m == 0) "${h}h" else "${h}h ${m}m"
    }

    /** Body weight / training volume (stored lbs) in the user's unit, compact ("12.5k lbs"). */
    fun weight(lbs: Double): String = "${number(WeightUnit.displayValue(lbs))} ${WeightUnit.current.label}"

    /** Average RPE 6.13 → "6.1/10". */
    fun rpe(value: Double): String = String.format(Locale.US, "%.1f/10", value)

    private fun trimmed(value: Double, digits: Int): String {
        var text = String.format(Locale.US, "%.${digits}f", value)
        if (text.contains('.')) text = text.trimEnd('0').trimEnd('.')
        return text
    }
}
