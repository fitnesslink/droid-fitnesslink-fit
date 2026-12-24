package com.fitnesslink.fit.workouts.programming

import com.fitnesslink.fit.model.DistanceUnit
import com.fitnesslink.fit.model.EmomMath
import com.fitnesslink.fit.model.ExecutionKind
import com.fitnesslink.fit.model.SideExecution
import com.fitnesslink.fit.model.effectiveSideExecution
import com.fitnesslink.fit.model.executionKind
import com.fitnesslink.fit.model.IntervalMath
import com.fitnesslink.fit.model.IntervalMode
import com.fitnesslink.fit.model.ProgramMetric
import com.fitnesslink.fit.model.TargetBasis
import com.fitnesslink.fit.model.TaskRow
import com.fitnesslink.fit.model.UnilateralCopy
import com.fitnesslink.fit.model.basisSuffix
import com.fitnesslink.fit.model.effectiveSideRestSeconds
import com.fitnesslink.fit.model.effectiveSideTransitionSeconds
import com.fitnesslink.fit.model.effectiveTargetBasis
import com.fitnesslink.fit.model.isSequential
import com.fitnesslink.fit.model.WorkoutTask
import com.fitnesslink.fit.workouts.WorkoutTaskInputs
import java.util.Locale
import kotlin.math.roundToLong

/**
 * Master Workout PRD §3.3 / §4.3 / §22.6 / §33.3 — the shared programming
 * copy used by the builder's collapsed card, Review, Workout Information and
 * Playlist. Pure; 1:1 port of iOS `ProgrammingSummary`
 * (`Models/WorkoutProgramming.swift`) — both platforms must produce the same
 * strings for the same workout, so weights render as stored lbs (the iOS
 * contract) and ranges use an en dash ("8–12 reps").
 */
object ProgrammingSummary {
    const val SEPARATOR = " · "

    /** Quick-select rest presets (PRD §10.6 / §18.3), seconds. */
    val restPresets: List<Int> = listOf(0, 15, 30, 45, 60, 90, 120, 180)

    // MARK: - Basics

    /** "30 sec", "1 min", "1 min 30 sec", "2 min 5 sec". Negative → "0 sec". */
    fun duration(seconds: Int): String {
        val s = maxOf(0, seconds)
        if (s < 60) return "$s sec"
        val m = s / 60
        val r = s % 60
        return if (r == 0) "$m min" else "$m min $r sec"
    }

    /** "m:ss" big-number form for rest pickers (60 → "1:00"). */
    fun clock(seconds: Int): String {
        val s = maxOf(0, seconds)
        return String.format(Locale.US, "%d:%02d", s / 60, s % 60)
    }

    /** "1 set" / "3 sets"; [pluralForm] defaults to singular + "s". */
    fun plural(n: Int, singular: String, pluralForm: String? = null): String =
        "$n ${if (n == 1) singular else (pluralForm ?: singular + "s")}"

    /** "45 sec rest between sets" / "1 min rest between sets"; null for 0. */
    fun restBetweenSets(seconds: Int): String? = if (seconds <= 0) null else "${duration(seconds)} rest between sets"

    /** "1 min rest between rounds"; null for 0. */
    fun restBetweenRounds(seconds: Int): String? = if (seconds <= 0) null else "${duration(seconds)} rest between rounds"

    /** Group "Rest Between Exercises" (UE-04.1/2); null for 0. */
    fun restBetweenExercises(seconds: Int): String? = if (seconds <= 0) null else "${duration(seconds)} rest between exercises"

    /**
     * Sequential side timing line for a card: "30 sec rest between sides" (reps) /
     * "5 sec switch-side transition" (timed); null for 0.
     */
    fun sideTiming(task: WorkoutTask): String? {
        if (!task.isSequential || task.effectiveTargetBasis != TargetBasis.PER_SIDE) return null
        if (task.usesDuration) {
            val t = task.effectiveSideTransitionSeconds
            return if (t > 0) "${duration(t)} switch-side transition" else null
        }
        val r = task.effectiveSideRestSeconds
        return if (r > 0) "${duration(r)} rest between sides" else null
    }

    /** "1 min rest between cycles"; null for 0. */
    fun restBetweenCycles(seconds: Int): String? = if (seconds <= 0) null else "${duration(seconds)} rest between cycles"

    /**
     * Training levels as one label: a single level, or "First – Last" of the
     * selected levels in canonical order (Beginner, Intermediate,
     * Specialized, Advanced; en dash, PRD §4.3). Unknown levels sort last.
     */
    fun levels(levels: List<String>): String {
        val canonical = WorkoutTaskInputs.trainingLevelOptions
        val ordered = canonical.filter { levels.contains(it) } + levels.filter { !canonical.contains(it) }
        val first = ordered.firstOrNull() ?: return ""
        if (ordered.size <= 1) return first
        return "$first – ${ordered.last()}"
    }

    // MARK: - Exercise lines

    /**
     * Metric fragments ("10 reps", "30 lbs", "RPE 7", "30 sec", "1.5 mi",
     * "6 mph", "2% incline", "Resistance 5") in [ProgramMetrics.resolved]
     * order, ranged across sets when "Edit Each Set Individually" is on.
     */
    fun metricFragments(task: WorkoutTask): List<String> {
        val metrics = ProgramMetrics.resolved(task)
        val perSet = !task.sameAcrossSets && task.setConfigs.isNotEmpty()
        val out = mutableListOf<String>()
        for (m in metrics) {
            when (m) {
                ProgramMetric.REPS -> {
                    val r = if (perSet) range(task.setConfigs.map { it.reps }.filter { it > 0 })
                    else task.reps.takeIf { it > 0 }?.toString()
                    // Unilateral Exercise PRD: "10 reps per side" / "20 total reps".
                    if (r != null) {
                        val noun = if (r == "1") "rep" else "reps"
                        out.add(when (task.effectiveTargetBasis) {
                            TargetBasis.PER_SIDE -> "$r $noun per side"
                            TargetBasis.TOTAL -> "$r total $noun"
                            null -> "$r $noun"
                        })
                    }
                }
                ProgramMetric.WEIGHT -> {
                    val w = if (perSet) rangeD(task.setConfigs.mapNotNull { it.weightKg }.filter { it > 0 })
                    else task.weightKg?.takeIf { it > 0 }?.toString()
                    if (w != null) out.add("$w lbs")
                }
                ProgramMetric.DURATION -> {
                    if (perSet) {
                        val ds = task.setConfigs.mapNotNull { it.durationSeconds }.filter { it > 0 }
                        if (ds.isNotEmpty()) {
                            val lo = ds.min()
                            val hi = ds.max()
                            out.add((if (lo == hi) duration(lo) else "${duration(lo)}–${duration(hi)}") + task.basisSuffix)
                        }
                    } else {
                        task.durationSeconds?.takeIf { it > 0 }?.let { out.add(duration(it) + task.basisSuffix) }
                    }
                }
                ProgramMetric.DISTANCE -> {
                    val unit = task.distanceUnit ?: DistanceUnit.current.label
                    val d = if (perSet) rangeD(task.setConfigs.mapNotNull { it.distance }.filter { it > 0 })
                    else task.distance?.takeIf { it > 0 }?.let(::number)
                    if (d != null) out.add("$d $unit")
                }
                ProgramMetric.RPE -> {
                    val r = if (perSet) range(task.setConfigs.mapNotNull { it.targetRpe }) else task.targetRpe?.toString()
                    if (r != null) out.add("RPE $r")
                }
                ProgramMetric.SPEED -> task.speed?.takeIf { it > 0 }?.let { out.add("${number(it)} mph") }
                ProgramMetric.INCLINE -> task.incline?.takeIf { it > 0 }?.let { out.add("${number(it)}% incline") }
                ProgramMetric.RESISTANCE -> task.resistance?.takeIf { it > 0 }?.let { out.add("Resistance ${number(it)}") }
            }
        }
        return out
    }

    /** Individual exercise card: "3 sets · 10 reps · 30 lbs", "2 sets · 30 sec". The set count is at least 1. */
    fun exercise(task: WorkoutTask): String =
        (listOf(plural(maxOf(1, task.sets), "set")) + metricFragments(task)).joinToString(SEPARATOR)

    /** Superset / circuit member card: "10 reps · 30 lbs" (no set count — rounds live on the block). */
    fun groupMember(task: WorkoutTask): String = metricFragments(task).joinToString(SEPARATOR)

    /**
     * Grouped member wording: "12 reps per round"; "" when there are no targets. UE-07: the
     * round qualifier follows the target, before any load ("10 reps per side per round · 16 lbs").
     */
    fun groupMemberPerRound(task: WorkoutTask): String {
        val f = metricFragments(task).toMutableList()
        if (f.isEmpty()) return ""
        f[0] = f[0] + " per round"
        return f.joinToString(SEPARATOR)
    }

    /**
     * UE-07 interval member line: the side-execution prescription in context. Null for
     * ordinary members and for EMOM / AMRAP, whose target line already says "both sides".
     */
    fun intervalSideLine(task: WorkoutTask, mode: IntervalMode?): String? {
        if (mode != IntervalMode.HIIT && mode != IntervalMode.TABATA) return null
        return when (task.executionKind) {
            ExecutionKind.ORDINARY -> null
            ExecutionKind.ALTERNATING -> "Alternate sides"
            ExecutionKind.SEQUENTIAL ->
                if (task.effectiveSideExecution(mode) == SideExecution.ALTERNATE_ROUNDS) "Alternate sides each round"
                else "Switch sides within interval"
        }
    }

    /** UE-07 group rest summary, second line: the group-level Rest Between Exercises. Null when not set. */
    fun blockExerciseRest(row: TaskRow): String? {
        val lead = row.task ?: return null
        return when (blockKind(row)) {
            BlockKind.SUPERSET, BlockKind.CIRCUIT, null -> restBetweenExercises(lead.exerciseRestSeconds ?: 0)
            else -> null
        }
    }

    // MARK: - Blocks

    enum class BlockKind { SUPERSET, CIRCUIT, TABATA, HIIT, EMOM, AMRAP }

    /** Interval rows by mode (none stored → HIIT), then circuit, then superset (flag or any members); null for a loose row. */
    fun blockKind(row: TaskRow): BlockKind? {
        if (row.isInterval || row.task?.isInterval == true) {
            return when (row.intervalMode ?: row.task?.intervalMode ?: IntervalMode.HIIT) {
                IntervalMode.TABATA -> BlockKind.TABATA
                IntervalMode.HIIT -> BlockKind.HIIT
                IntervalMode.EMOM -> BlockKind.EMOM
                IntervalMode.AMRAP -> BlockKind.AMRAP
            }
        }
        if (row.isCircuit) return BlockKind.CIRCUIT
        if (row.isSuperset || row.advancedTasks.isNotEmpty()) return BlockKind.SUPERSET
        return null
    }

    /** Shared educational descriptions (PRD §33.3). Tabata adapts when the timing is customised so it never contradicts the programming. */
    fun blockDescription(kind: BlockKind, customizedTabata: Boolean = false): String = when (kind) {
        BlockKind.SUPERSET -> UnilateralCopy.SUPERSET_HELPER
        BlockKind.CIRCUIT -> UnilateralCopy.CIRCUIT_HELPER
        BlockKind.TABATA ->
            if (customizedTabata) "Modified Tabata protocol. Traditional Tabata uses 8 rounds of 20 sec work and 10 sec recovery."
            else "Alternate short work and recovery intervals. Traditional Tabata uses eight rounds of 20 seconds of work and 10 seconds of recovery."
        BlockKind.HIIT -> UnilateralCopy.HIIT_HELPER
        BlockKind.EMOM -> "Complete the assigned exercise at the beginning of each interval and recover during the remaining time."
        BlockKind.AMRAP -> "Complete as many rounds or repetitions as possible within the programmed duration."
    }

    /** Description for a concrete row (customized Tabata detected from its plan); null for a loose row. */
    fun blockDescription(row: TaskRow): String? {
        val kind = blockKind(row) ?: return null
        if (kind != BlockKind.TABATA) return blockDescription(kind)
        val lead = row.task ?: return blockDescription(kind)
        val plan = IntervalMath.plan(lead, rowTotalRounds = row.totalRounds, mode = IntervalMode.TABATA)
        return blockDescription(kind, isCustomizedTabata(plan.workSeconds, plan.restSeconds, plan.roundsPerSet))
    }

    /** Tabata whose timing differs from the traditional 20 / 10 × 8 (drives the "Modified Tabata protocol" description). */
    fun isCustomizedTabata(workSeconds: Int, restSeconds: Int, roundsPerCycle: Int): Boolean =
        !(workSeconds == 20 && restSeconds == 10 && roundsPerCycle == 8)

    /**
     * Block subtitle:
     * - superset / circuit (and a loose row): "4 rounds · 1 min rest between rounds";
     * - Tabata / HIIT: "4:00 · 8 rounds · 1 cycle";
     * - EMOM: "10:00 · 10 rounds";
     * - AMRAP: "10 min AMRAP".
     */
    fun blockSubtitle(row: TaskRow): String {
        val lead = row.task ?: return ""
        val exerciseCount = 1 + row.advancedTasks.count { it.isMovement }
        return when (blockKind(row)) {
            BlockKind.SUPERSET, BlockKind.CIRCUIT, null -> {
                val rounds = maxOf(1, lead.rounds ?: (if (row.totalRounds > 0) row.totalRounds else maxOf(1, lead.sets)))
                // Rest Between Exercises is its own line (`blockExerciseRest`, UE-07).
                val parts = mutableListOf(plural(rounds, "round"))
                restBetweenRounds(lead.roundRestSeconds ?: 0)?.let(parts::add)
                parts.joinToString(SEPARATOR)
            }
            BlockKind.TABATA, BlockKind.HIIT -> {
                val plan = IntervalMath.plan(lead, rowTotalRounds = row.totalRounds, mode = row.intervalMode, exerciseCount = exerciseCount)
                listOf(IntervalMath.formatTime(IntervalMath.blockSeconds(plan)), plural(plan.roundsPerSet, "round"), plural(plan.sets, "cycle"))
                    .joinToString(SEPARATOR)
            }
            BlockKind.EMOM -> {
                val plan = IntervalMath.plan(lead, rowTotalRounds = row.totalRounds, mode = IntervalMode.EMOM, exerciseCount = exerciseCount)
                "${IntervalMath.formatTime(IntervalMath.blockSeconds(plan))}$SEPARATOR${plural(plan.roundsPerSet, "round")}"
            }
            BlockKind.AMRAP -> {
                val plan = IntervalMath.plan(lead, rowTotalRounds = row.totalRounds, mode = IntervalMode.AMRAP)
                "${duration(plan.windowSeconds)} AMRAP"
            }
        }
    }

    /** Context-specific rest title + helper (PRD §18.2). */
    enum class RestContext(val title: String, val helper: String) {
        BETWEEN_SETS("Rest Between Sets", "Recovery between sets of the same exercise."),
        BETWEEN_EXERCISES("Rest Between Exercises", "Recovery between exercises or training blocks."),
        BETWEEN_ROUNDS("Rest Between Rounds", "Recovery between repeated rounds of the block."),
        BETWEEN_CYCLES("Rest Between Cycles", "Recovery between complete interval cycles.")
    }

    /** Rest chip label: "0s", "15s", … "180s" (mock p5). */
    fun restChip(seconds: Int): String = "${maxOf(0, seconds)}s"

    /** Standalone rest card: "Rest Between Exercises · 1 min". */
    fun restCard(seconds: Int): String = "${RestContext.BETWEEN_EXERCISES.title}$SEPARATOR${duration(seconds)}"

    /** "3 rounds inherited from superset" on a member card. */
    fun inheritedRounds(rounds: Int, kind: BlockKind): String {
        val block = when (kind) {
            BlockKind.SUPERSET -> "superset"
            BlockKind.CIRCUIT -> "circuit"
            else -> "interval"
        }
        return "${plural(maxOf(1, rounds), "round")} inherited from $block"
    }

    /** "N total work intervals" under the Tabata / HIIT total. */
    fun totalWorkIntervals(roundsPerCycle: Int, cycles: Int): String {
        val n = maxOf(0, roundsPerCycle) * maxOf(1, cycles)
        return "$n total work ${if (n == 1) "interval" else "intervals"}"
    }

    // MARK: - Private

    /** Whole numbers bare, else one decimal (iOS `number`). */
    private fun number(v: Double): String =
        if (Math.rint(v) == v) v.roundToLong().toString() else String.format(Locale.US, "%.1f", v)

    private fun range(values: List<Int>): String? {
        if (values.isEmpty()) return null
        val lo = values.min()
        val hi = values.max()
        return if (lo == hi) "$lo" else "$lo–$hi"
    }

    private fun rangeD(values: List<Double>): String? {
        if (values.isEmpty()) return null
        val lo = values.min()
        val hi = values.max()
        return if (lo == hi) number(lo) else "${number(lo)}–${number(hi)}"
    }
}
