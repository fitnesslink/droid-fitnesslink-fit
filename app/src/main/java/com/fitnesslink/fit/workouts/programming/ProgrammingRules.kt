package com.fitnesslink.fit.workouts.programming

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material.icons.filled.Loop
import androidx.compose.material.icons.filled.Timer
import androidx.compose.ui.graphics.vector.ImageVector
import com.fitnesslink.fit.model.EmomMath
import com.fitnesslink.fit.model.ExerciseGroupType
import com.fitnesslink.fit.model.IntervalMath
import com.fitnesslink.fit.model.IntervalMode
import com.fitnesslink.fit.model.IntervalPlan
import com.fitnesslink.fit.model.IntervalSequence
import com.fitnesslink.fit.model.TaskRow
import com.fitnesslink.fit.model.TaskSetConfig
import com.fitnesslink.fit.model.WorkoutTask
import java.util.UUID

// Pure rules behind the exercise programming card, grouping and the interval
// timing editor (Master Workout PRD §10, §11, §13–15; contract §3, §5, §6).
// 1:1 ports of the iOS types of the same names in `Models/WorkoutProgramming.swift`.

/**
 * Quick Programming chip (PRD §10.5): a preset sets the set count and the
 * primary target only — never weight, rest or instructions.
 */
data class QuickProgrammingPreset(val sets: Int, /** Reps, or seconds when [timed]. */ val value: Int, val timed: Boolean) {
    /** "3 × 10" / "3 × 30s". */
    val label: String get() = if (timed) "$sets × ${value}s" else "$sets × $value"
    val id: String get() = label

    /** The chip to highlight: sets and the primary target match on every set (a per-set card with differing targets matches nothing). */
    fun matches(task: WorkoutTask): Boolean {
        if (task.sets != sets) return false
        val perSet = !task.sameAcrossSets && task.setConfigs.isNotEmpty()
        if (timed) {
            if (!task.usesDuration) return false
            if (perSet) return task.setConfigs.all { (it.durationSeconds ?: 0) == value }
            return task.durationSeconds == value
        }
        if (task.usesDuration) return false
        if (perSet) return task.setConfigs.all { it.reps == value }
        return task.reps == value
    }

    companion object {
        val strength: List<QuickProgrammingPreset> = listOf(
            QuickProgrammingPreset(3, 5, false), QuickProgrammingPreset(3, 8, false),
            QuickProgrammingPreset(3, 10, false), QuickProgrammingPreset(3, 12, false),
            QuickProgrammingPreset(4, 8, false), QuickProgrammingPreset(5, 5, false)
        )
        val timedPresets: List<QuickProgrammingPreset> = listOf(
            QuickProgrammingPreset(2, 30, true), QuickProgrammingPreset(3, 30, true),
            QuickProgrammingPreset(3, 45, true), QuickProgrammingPreset(3, 60, true)
        )

        fun presets(timed: Boolean): List<QuickProgrammingPreset> = if (timed) timedPresets else strength
    }
}

object GroupingRules {
    /** Superset exactly 2, circuit 3+, interval 1+ (PRD §11.4). */
    fun isValid(type: ExerciseGroupType, count: Int): Boolean = when (type) {
        ExerciseGroupType.Superset -> count == 2
        ExerciseGroupType.Circuit -> count >= 3
        ExerciseGroupType.Interval -> count >= 1
    }

    /** Shared rounds when grouping = the highest existing set count (PRD §11.6), at least 1. */
    fun sharedRounds(setCounts: List<Int>): Int = maxOf(1, setCounts.maxOrNull() ?: 1)

    /** Resize per-set / per-round configs to [count]: new entries copy the last existing one (renumbered, fresh id); extras are dropped. */
    fun resized(configs: List<TaskSetConfig>, count: Int): List<TaskSetConfig> {
        val n = maxOf(1, count)
        val sorted = configs.sortedBy { it.setNumber }
        val last = sorted.lastOrNull() ?: return emptyList()
        return (1..n).map { i ->
            if (i <= sorted.size) sorted[i - 1].copy(setNumber = i)
            else last.copy(id = UUID.randomUUID().toString(), setNumber = i)
        }
    }

    /** True when shrinking to [count] would drop a per-round target that differs from the round that becomes last (confirm "Remove customized rounds?"). */
    fun dropsCustomizedRounds(task: WorkoutTask, count: Int): Boolean {
        if (task.sameAcrossSets) return false
        val sorted = task.setConfigs.sortedBy { it.setNumber }
        if (sorted.size <= count || count < 1) return false
        val keep = sorted[count - 1]
        return sorted.drop(count).any { !sameTargets(it, keep) }
    }

    fun sameTargets(a: TaskSetConfig, b: TaskSetConfig): Boolean =
        a.reps == b.reps && a.weightKg == b.weightKg && a.durationSeconds == b.durationSeconds &&
            a.distance == b.distance && a.targetRpe == b.targetRpe
}

/** Copy for the Select Interval Style sheet (mock p10, PRD §33.3), in sheet order. */
data class IntervalStyleInfo(val mode: IntervalMode, val title: String, val subtitle: String, val description: String) {
    val id: IntervalMode get() = mode

    /** Card glyph: EMOM stopwatch, HIIT flame, Tabata stack, AMRAP loop. */
    val icon: ImageVector
        get() = when (mode) {
            IntervalMode.EMOM -> Icons.Filled.Timer
            IntervalMode.HIIT -> Icons.Filled.LocalFireDepartment
            IntervalMode.TABATA -> Icons.Filled.Layers
            IntervalMode.AMRAP -> Icons.Filled.Loop
        }

    companion object {
        val all: List<IntervalStyleInfo> = listOf(
            IntervalStyleInfo(IntervalMode.EMOM, "EMOM", "Every Minute on the Minute",
                ProgrammingSummary.blockDescription(ProgrammingSummary.BlockKind.EMOM)),
            IntervalStyleInfo(IntervalMode.HIIT, "HIIT", "High-Intensity Interval Training",
                ProgrammingSummary.blockDescription(ProgrammingSummary.BlockKind.HIIT)),
            IntervalStyleInfo(IntervalMode.TABATA, "Tabata", "Short work and recovery intervals",
                ProgrammingSummary.blockDescription(ProgrammingSummary.BlockKind.TABATA)),
            IntervalStyleInfo(IntervalMode.AMRAP, "AMRAP", "As Many Rounds (or Reps) As Possible",
                ProgrammingSummary.blockDescription(ProgrammingSummary.BlockKind.AMRAP))
        )
    }
}

/**
 * Tabata / HIIT timing as the editor shows it (PRD §13–15). [rounds] is N,
 * the TOTAL work intervals per cycle; sequential editing works in rounds per
 * exercise r and stores N = r × E.
 */
data class IntervalTiming(
    val mode: IntervalMode,
    val workSeconds: Int,
    val restSeconds: Int,
    val rounds: Int,
    val cycles: Int,
    val betweenCyclesSeconds: Int,
    val sequence: IntervalSequence,
    val exerciseCount: Int
) {
    val plan: IntervalPlan
        get() = IntervalPlan(
            mode = mode, workSeconds = workSeconds, restSeconds = restSeconds, roundsPerSet = rounds,
            sets = cycles, betweenSetsRestSeconds = betweenCyclesSeconds, windowSeconds = rounds * workSeconds
        )

    val totalSeconds: Int get() = IntervalMath.blockSeconds(plan)
    /** Sequencing only applies with 2+ exercises (SEQ-02). */
    val showsSequence: Boolean get() = exerciseCount >= 2
    val isSequential: Boolean get() = showsSequence && sequence == IntervalSequence.SEQUENTIAL
    /** Value shown in the rounds stepper: r per exercise (sequential) or N. */
    val roundsStepperValue: Int get() = if (isSequential) maxOf(1, rounds / maxOf(1, exerciseCount)) else rounds
    val roundsLabel: String get() = if (isSequential) "Rounds per Exercise" else "Rounds per Cycle"
    /** N to store for a stepper value. */
    fun storedRounds(stepperValue: Int): Int = if (isSequential) maxOf(1, stepperValue) * maxOf(1, exerciseCount) else maxOf(1, stepperValue)
    val order: List<Int>
        get() = IntervalSequencer.order(exerciseCount, rounds, if (showsSequence) sequence else IntervalSequence.ALTERNATE)
    val distribution: List<Int> get() = IntervalSequencer.distribution(exerciseCount, rounds)
    val isEven: Boolean get() = IntervalSequencer.isEven(exerciseCount, rounds)
    val adjustments: List<Int> get() = if (showsSequence) IntervalSequencer.adjustments(exerciseCount, rounds) else emptyList()
    val isModifiedTabata: Boolean
        get() = mode == IntervalMode.TABATA && ProgrammingSummary.isCustomizedTabata(workSeconds, restSeconds, rounds)

    companion object {
        /** Resolve an interval row's lead into editor timing (defaults per [IntervalMath.plan]). */
        fun from(row: TaskRow): IntervalTiming {
            val lead = row.task ?: WorkoutTask()
            val e = maxOf(1, EmomMath.members(row).size)
            val mode = row.intervalMode ?: lead.intervalMode ?: IntervalMode.HIIT
            val plan = IntervalMath.plan(lead, rowTotalRounds = row.totalRounds, mode = mode, exerciseCount = e)
            return IntervalTiming(
                mode = mode, workSeconds = plan.workSeconds, restSeconds = plan.restSeconds,
                rounds = plan.roundsPerSet, cycles = plan.sets, betweenCyclesSeconds = plan.betweenSetsRestSeconds,
                sequence = lead.intervalSequence ?: IntervalSequence.ALTERNATE, exerciseCount = e
            )
        }
    }
}
