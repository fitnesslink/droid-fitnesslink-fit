package com.fitnesslink.fit.model

import com.google.gson.annotations.SerializedName
import java.util.Locale

/**
 * Master Workout PRD §3.1 — the target metrics an exercise card can show,
 * in canonical order. [key] is the wire / cache spelling used inside the
 * `programmedMetrics` CSV ("reps,weight"). Port of iOS `ProgramMetric`.
 */
enum class ProgramMetric(val key: String) {
    @SerializedName("reps") REPS("reps"),
    @SerializedName("weight") WEIGHT("weight"),
    @SerializedName("duration") DURATION("duration"),
    @SerializedName("distance") DISTANCE("distance"),
    @SerializedName("rpe") RPE("rpe"),
    @SerializedName("speed") SPEED("speed"),
    @SerializedName("incline") INCLINE("incline"),
    @SerializedName("resistance") RESISTANCE("resistance");

    /** Field label on the exercise card. */
    val label: String
        get() = when (this) {
            REPS -> "Reps"
            WEIGHT -> "Weight"
            DURATION -> "Duration"
            DISTANCE -> "Distance"
            RPE -> "Target RPE"
            SPEED -> "Speed"
            INCLINE -> "Incline"
            RESISTANCE -> "Resistance"
        }

    /** Unit suffix shown next to the label ("Weight (lbs)"); null for RPE. Distance follows [DistanceUnit.current]. */
    val unit: String?
        get() = when (this) {
            REPS -> "reps"
            WEIGHT -> "lbs"
            DURATION -> "sec"
            DISTANCE -> DistanceUnit.current.label
            RPE -> null
            SPEED -> "mph"
            INCLINE -> "%"
            RESISTANCE -> "level"
        }

    /** Programmable per set when "Edit Each Set Individually" is on; speed / incline / resistance stay exercise-level. */
    val supportsPerSet: Boolean
        get() = when (this) {
            REPS, WEIGHT, DURATION, DISTANCE, RPE -> true
            SPEED, INCLINE, RESISTANCE -> false
        }

    companion object {
        /** Case-insensitive key lookup; unknown keys are null. */
        fun fromKey(raw: String?): ProgramMetric? {
            val k = raw?.trim()?.lowercase(Locale.US) ?: return null
            return entries.firstOrNull { it.key == k }
        }

        /** `"reps, Weight,bogus"` → [REPS, WEIGHT]: trimmed, unknown keys dropped, duplicates removed, order kept. Empty → null. */
        fun decodeCsv(csv: String?): List<ProgramMetric>? {
            if (csv.isNullOrBlank()) return null
            val out = csv.split(",").mapNotNull { fromKey(it) }.distinct()
            return out.ifEmpty { null }
        }

        /** Inverse of [decodeCsv]; null / empty → null (the wire's "derive" value). */
        fun encodeCsv(metrics: List<ProgramMetric>?): String? =
            metrics?.distinct()?.takeIf { it.isNotEmpty() }?.joinToString(",") { it.key }
    }
}

/**
 * Master Workout PRD §6 — how a Tabata / HIIT block walks its exercises
 * within a cycle. Stored on the interval LEAD as `intervalSequence`; null on
 * the wire means [ALTERNATE]. Port of iOS `IntervalSequence`.
 */
enum class IntervalSequence(val rawValue: String) {
    /** Exercise `i % E` for round `i` — "Alternate after each work interval." */
    @SerializedName("alternate") ALTERNATE("alternate"),
    /** Each exercise runs its share of rounds back-to-back — "Complete assigned rounds before changing exercises." */
    @SerializedName("sequential") SEQUENTIAL("sequential");

    /** Segmented-control title. */
    val title: String
        get() = when (this) {
            ALTERNATE -> "Alternate Exercises"
            SEQUENTIAL -> "One Exercise at a Time"
        }

    /** Helper line under the segmented control. */
    val subtitle: String
        get() = when (this) {
            ALTERNATE -> "Alternate after each work interval."
            SEQUENTIAL -> "Complete assigned rounds before changing exercises."
        }

    companion object {
        fun fromWire(raw: String?): IntervalSequence? {
            val r = raw?.trim()?.lowercase(Locale.US) ?: return null
            return entries.firstOrNull { it.rawValue == r }
        }

        /** The value the runner / editor uses: null → [ALTERNATE]. */
        fun resolved(value: IntervalSequence?): IntervalSequence = value ?: ALTERNATE
    }
}
