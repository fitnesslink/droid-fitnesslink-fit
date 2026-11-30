package com.fitnesslink.fit.workouts.programming

import com.fitnesslink.fit.model.ProgramMetric
import com.fitnesslink.fit.model.WorkoutTask
import java.util.Locale

/**
 * Master Workout PRD §3.2 — which target metrics an exercise card shows.
 * Pure; 1:1 port of iOS `ProgramMetrics` (`Models/WorkoutProgramming.swift`).
 *
 * - [resolved]: the stored `programmedMetrics` when present, else derived
 *   from the values the task carries, in canonical [ProgramMetric] order.
 * - [defaults]: the starting list for a NEWLY added exercise, by name /
 *   equipment heuristic.
 */
object ProgramMetrics {

    /** Canonical order (PRD §3.1). */
    val canonical: List<ProgramMetric> = ProgramMetric.entries.toList()

    /**
     * What the card shows for [task]: the stored list when non-empty;
     * otherwise `duration` (timed) or `reps`, plus `weight` (task or any set
     * > 0), `distance` (task or any set > 0), `rpe` (task or any set target),
     * `speed` / `incline` / `resistance` (> 0) — always in canonical order.
     */
    fun resolved(task: WorkoutTask): List<ProgramMetric> {
        task.programmedMetrics?.takeIf { it.isNotEmpty() }?.let { return it }
        val set = mutableSetOf(if (task.usesDuration) ProgramMetric.DURATION else ProgramMetric.REPS)
        if ((task.weightKg ?: 0) > 0 || task.setConfigs.any { (it.weightKg ?: 0.0) > 0 }) set.add(ProgramMetric.WEIGHT)
        if ((task.distance ?: 0.0) > 0 || task.setConfigs.any { (it.distance ?: 0.0) > 0 }) set.add(ProgramMetric.DISTANCE)
        if (task.targetRpe != null || task.setConfigs.any { it.targetRpe != null }) set.add(ProgramMetric.RPE)
        if ((task.speed ?: 0.0) > 0) set.add(ProgramMetric.SPEED)
        if ((task.incline ?: 0.0) > 0) set.add(ProgramMetric.INCLINE)
        if ((task.resistance ?: 0.0) > 0) set.add(ProgramMetric.RESISTANCE)
        return canonical.filter { set.contains(it) }
    }

    /**
     * Contextual initial metrics for a newly added exercise (PRD §10.3).
     * Whole-word matching over the lowercased name + equipment names, split
     * into letter/digit tokens: a single-word keyword must EQUAL a token and a
     * multi-word phrase must appear as consecutive tokens (so "Crunch" never
     * matches "run", "Bicycle Crunch" never matches "cycle", "Hanging" never
     * matches "hang"). First hit wins: treadmill / run / jog / sprint / walk
     * (not "walking lunge" / "farmer") → duration, distance, speed, incline;
     * bike / cycle / elliptical / stair / spin → duration, distance,
     * resistance; rower / ski erg → duration, distance; stretch / hold /
     * plank / … → duration; loaded equipment (incl. "db" / "kb" tokens) →
     * reps, weight; else reps. Same rule as iOS.
     */
    fun defaults(name: String, equipment: List<String> = emptyList()): List<ProgramMetric> {
        val sources = (listOf(name) + equipment).map { tokens(it) }
        fun has(words: List<String>) = words.any { phrase ->
            val p = tokens(phrase)
            p.isNotEmpty() && sources.any { containsRun(it, p) }
        }

        if (has(listOf("treadmill", "run", "jog", "sprint", "walk")) && !has(listOf("walking lunge", "farmer"))) {
            return listOf(ProgramMetric.DURATION, ProgramMetric.DISTANCE, ProgramMetric.SPEED, ProgramMetric.INCLINE)
        }
        if (has(listOf("bike", "cycle", "cycling", "elliptical", "stair", "spin"))) {
            return listOf(ProgramMetric.DURATION, ProgramMetric.DISTANCE, ProgramMetric.RESISTANCE)
        }
        if (has(listOf("row erg", "rower", "rowing machine", "ski erg", "skierg"))) {
            return listOf(ProgramMetric.DURATION, ProgramMetric.DISTANCE)
        }
        if (has(listOf("stretch", "hold", "plank", "wall sit", "hang", "breath", "foam roll", "pose"))) {
            return listOf(ProgramMetric.DURATION)
        }
        if (has(listOf("dumbbell", "barbell", "kettlebell", "cable", "machine", "plate", "ez bar", "trap bar", "smith",
                "sandbag", "med ball", "medicine ball", "db", "kb"))) {
            return listOf(ProgramMetric.REPS, ProgramMetric.WEIGHT)
        }
        return listOf(ProgramMetric.REPS)
    }

    /** Lowercased letter/digit runs: "DB Bench-Press" → [db, bench, press]. */
    internal fun tokens(text: String): List<String> =
        text.lowercase(Locale.US).split(Regex("[^a-z0-9]+")).filter { it.isNotEmpty() }

    /** True when [phrase] occurs as consecutive tokens inside [tokens]. */
    private fun containsRun(tokens: List<String>, phrase: List<String>): Boolean {
        if (phrase.size > tokens.size) return false
        for (start in 0..tokens.size - phrase.size) {
            if (phrase.indices.all { tokens[start + it] == phrase[it] }) return true
        }
        return false
    }

    /** Duration is the primary target when it's programmed and reps aren't (a "Reps + Duration" card stays rep-primary). */
    fun usesDuration(metrics: List<ProgramMetric>): Boolean =
        metrics.contains(ProgramMetric.DURATION) && !metrics.contains(ProgramMetric.REPS)

    /** Insert [metric] keeping canonical order; no-op when present. */
    fun adding(metric: ProgramMetric, to: List<ProgramMetric>): List<ProgramMetric> {
        if (to.contains(metric)) return to
        return canonical.filter { to.contains(it) || it == metric }
    }

    /** Remove [metric] unless only one metric is left (min 1 metric). */
    fun removing(metric: ProgramMetric, from: List<ProgramMetric>): List<ProgramMetric> {
        if (from.size <= 1) return from
        return from.filter { it != metric }
    }

    /** "+ Add Metric" options: the keys not shown, canonical order. [excluded] hides keys the context owns (Tabata / HIIT work time). */
    fun addable(current: List<ProgramMetric>, excluded: Set<ProgramMetric> = emptySet()): List<ProgramMetric> =
        canonical.filter { !current.contains(it) && !excluded.contains(it) }

    /**
     * Metrics after replacing an exercise (PRD §19.5): the new exercise's
     * defaults plus RPE when the old card had it (exercise-agnostic), canonical order.
     */
    fun afterReplacement(old: List<ProgramMetric>, newDefaults: List<ProgramMetric>): List<ProgramMetric> {
        val carried = old.filter { it == ProgramMetric.RPE }
        return canonical.filter { newDefaults.contains(it) || carried.contains(it) }
    }
}
