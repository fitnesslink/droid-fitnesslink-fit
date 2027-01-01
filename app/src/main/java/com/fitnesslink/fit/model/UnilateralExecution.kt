package com.fitnesslink.fit.model

import com.fitnesslink.fit.workouts.programming.IntervalSequencer
import com.google.gson.annotations.SerializedName
import java.util.Locale

// MARK: - Unilateral Exercise Logic Master PRD v1.0 (UE-01..UE-10)
//
// Wire + rules contract: fitnesslink-platform docs/architecture/unilateral-exercise-prd.md.
// 1:1 port of iOS `Models/UnilateralExecution.swift`. Pure types and rules only — no UI,
// no persistence — so the builder, logging, Playlist, Interactive Mode and analytics all
// read one definition.

private fun wireKey(raw: String?): String? =
    raw?.trim()?.lowercase(Locale.US)?.replace(" ", "_")?.replace("-", "_")?.takeIf { it.isNotEmpty() }

/** UE-01 exercise classification (Movement.laterality / WorkoutTask.laterality). */
enum class Laterality(val rawValue: String) {
    @SerializedName("bilateral") BILATERAL("bilateral"),
    @SerializedName("unilateral") UNILATERAL("unilateral"),
    @SerializedName("not_applicable") NOT_APPLICABLE("not_applicable");

    companion object {
        /** Any casing, plus "not applicable" / "not-applicable". */
        fun fromWire(raw: String?): Laterality? = wireKey(raw)?.let { k -> entries.firstOrNull { it.rawValue == k } }
    }
}

/** UE-01 execution pattern when the exercise is unilateral. */
enum class UnilateralPattern(val rawValue: String) {
    /** Complete one prescribed side, then the other, within each logical set. */
    @SerializedName("sequential") SEQUENTIAL("sequential"),
    /** Alternate sides throughout the set. */
    @SerializedName("alternating") ALTERNATING("alternating");

    val title: String get() = if (this == SEQUENTIAL) "Sequential" else "Alternating"

    /** UE-02.2 helper copy. */
    val helper: String
        get() = when (this) {
            SEQUENTIAL -> "Complete the prescribed reps or duration on one side, then the opposite side within the same set."
            ALTERNATING -> "Alternate between sides throughout the same set."
        }

    companion object {
        fun fromWire(raw: String?): UnilateralPattern? = wireKey(raw)?.let { k -> entries.firstOrNull { it.rawValue == k } }
    }
}

/** Whether a task's reps / duration are per side or the total across sides. */
enum class TargetBasis(val rawValue: String) {
    @SerializedName("per_side") PER_SIDE("per_side"),
    @SerializedName("total") TOTAL("total");

    companion object {
        fun fromWire(raw: String?): TargetBasis? = wireKey(raw)?.let { k -> entries.firstOrNull { it.rawValue == k } }
    }
}

/** UE-04.3..04.5: how a SEQUENTIAL exercise uses an interval block's work interval. */
enum class SideExecution(val rawValue: String) {
    /** HIIT/Tabata: split the work interval at its midpoint (right, then left). EMOM: both sides inside the interval, one Round Done. */
    @SerializedName("within_interval") WITHIN_INTERVAL("within_interval"),
    /** The full work interval on one side; switch the next time the exercise appears (counted per exercise across cycles). */
    @SerializedName("alternate_rounds") ALTERNATE_ROUNDS("alternate_rounds");

    /** Card description under the title (approved mockups UE-04.3..04.5). */
    fun detail(mode: IntervalMode?, workSeconds: Int?): String = when {
        this == WITHIN_INTERVAL && mode == IntervalMode.EMOM ->
            "Complete the prescribed target on both sides before tapping Round Done."
        this == ALTERNATE_ROUNDS && mode == IntervalMode.EMOM ->
            "Complete one side per interval. Switch sides the next time this exercise appears."
        this == WITHIN_INTERVAL ->
            if (workSeconds != null && workSeconds > 0) {
                val (r, l) = IntervalSideAssignment.midpointSplit(workSeconds)
                "$r sec right side · $l sec left side."
            } else "Switch sides at the midpoint of the work interval."
        else ->
            if (workSeconds != null && workSeconds > 0) "$workSeconds sec on one side. Switch sides the next time this exercise appears."
            else "Work one side per interval. Switch sides the next time this exercise appears."
    }

    fun title(mode: IntervalMode?): String = when (this) {
        WITHIN_INTERVAL -> if (mode == IntervalMode.EMOM) "Complete Both Sides Within Interval" else "Switch Sides Within Interval"
        ALTERNATE_ROUNDS -> "Alternate Sides Each Round"
    }

    companion object {
        fun fromWire(raw: String?): SideExecution? = wireKey(raw)?.let { k -> entries.firstOrNull { it.rawValue == k } }

        /** Mode default: Tabata alternates sides each round, HIIT / EMOM keep both sides inside the interval. */
        fun defaultFor(mode: IntervalMode?): SideExecution = if (mode == IntervalMode.TABATA) ALTERNATE_ROUNDS else WITHIN_INTERVAL
    }
}

/** A side of the body for sequential logging / cues. Right is always first (UE-01.1). */
enum class ExerciseSide(val rawValue: String) {
    @SerializedName("right") RIGHT("right"),
    @SerializedName("left") LEFT("left");

    val title: String get() = if (this == RIGHT) "Right" else "Left"
    val opposite: ExerciseSide get() = if (this == RIGHT) LEFT else RIGHT

    companion object {
        fun fromWire(raw: String?): ExerciseSide? = wireKey(raw)?.let { k -> entries.firstOrNull { it.rawValue == k } }
    }
}

/** What the execution engine, logger and summaries branch on. */
enum class ExecutionKind {
    /** Bilateral, Not Applicable, or a legacy task with no snapshot. */
    ORDINARY,
    SEQUENTIAL,
    ALTERNATING
}

/** The classification pair stored on an exercise (library or personal). */
data class MovementClassification(val laterality: Laterality? = null, val pattern: UnilateralPattern? = null) {
    val kind: ExecutionKind
        get() {
            if (laterality != Laterality.UNILATERAL || pattern == null) return ExecutionKind.ORDINARY
            return if (pattern == UnilateralPattern.SEQUENTIAL) ExecutionKind.SEQUENTIAL else ExecutionKind.ALTERNATING
        }

    companion object {
        val UNCLASSIFIED = MovementClassification(null, null)

        /** UE-02.2 toggle semantics: OFF = Not Applicable. */
        fun personal(unilateral: Boolean, pattern: UnilateralPattern?): MovementClassification =
            if (unilateral) MovementClassification(Laterality.UNILATERAL, pattern)
            else MovementClassification(Laterality.NOT_APPLICABLE, null)
    }
}

object UnilateralDefaults {
    /** UE-03.2: Rest Between Sides default (sequential, rep-based). */
    const val SIDE_REST_SECONDS = 0
    /** UE-03.2: Switch-Side Transition default (sequential, time-based). */
    const val SIDE_TRANSITION_SECONDS = 5
    /** UE-03.2 chip presets. */
    val sideRestPresets = listOf(0, 15, 30, 45, 60)
    val sideTransitionPresets = listOf(0, 5, 10, 15)
    /** UE-04.1/04.2 Rest Between Exercises presets. */
    val exerciseRestPresets = listOf(0, 15, 30, 45, 60, 90)
}

// MARK: - Task-level resolution

/** UE-01.2: driven ONLY by the task's own snapshot — never the library's current classification. */
val WorkoutTask.classification: MovementClassification get() = MovementClassification(laterality, unilateralPattern)
val WorkoutTask.executionKind: ExecutionKind get() = classification.kind
val WorkoutTask.isSequential: Boolean get() = executionKind == ExecutionKind.SEQUENTIAL
val WorkoutTask.isAlternating: Boolean get() = executionKind == ExecutionKind.ALTERNATING
val WorkoutTask.isUnilateralExecution: Boolean get() = executionKind != ExecutionKind.ORDINARY

/** Sequential → per side, alternating → total, unless stored. */
val WorkoutTask.effectiveTargetBasis: TargetBasis?
    get() = when (executionKind) {
        ExecutionKind.ORDINARY -> null
        ExecutionKind.SEQUENTIAL -> targetBasis ?: TargetBasis.PER_SIDE
        ExecutionKind.ALTERNATING -> targetBasis ?: TargetBasis.TOTAL
    }

val WorkoutTask.effectiveSideRestSeconds: Int get() = sideRestSeconds ?: UnilateralDefaults.SIDE_REST_SECONDS
val WorkoutTask.effectiveSideTransitionSeconds: Int get() = sideTransitionSeconds ?: UnilateralDefaults.SIDE_TRANSITION_SECONDS

/** Side execution for a sequential member of an interval block of [mode]. AMRAP has no alternate option. */
fun WorkoutTask.effectiveSideExecution(mode: IntervalMode?): SideExecution? {
    if (!isSequential || mode == null || mode == IntervalMode.AMRAP) return null
    return sideExecution ?: SideExecution.defaultFor(mode)
}

/** Copies an exercise's classification into this task's snapshot (add / replace). Side-only fields cleared for non-sequential. */
fun WorkoutTask.applyingClassification(c: MovementClassification): WorkoutTask {
    val sequential = c.kind == ExecutionKind.SEQUENTIAL
    return copy(
        laterality = c.laterality,
        unilateralPattern = if (c.laterality == Laterality.UNILATERAL) c.pattern else null,
        targetBasis = null,
        sideRestSeconds = if (sequential) sideRestSeconds else null,
        sideTransitionSeconds = if (sequential) sideTransitionSeconds else null,
        sideExecution = if (sequential) sideExecution else null,
        movementLaterality = c.laterality,
        movementUnilateralPattern = c.pattern
    )
}

/** " per side", " total" (alternating), or "" for ordinary work. */
val WorkoutTask.basisSuffix: String
    get() = when (effectiveTargetBasis) {
        TargetBasis.PER_SIDE -> " per side"
        TargetBasis.TOTAL -> " total"
        null -> ""
    }

/** Builder label for the rep target. */
val WorkoutTask.repsTargetLabel: String
    get() = when (effectiveTargetBasis) {
        TargetBasis.PER_SIDE -> "Reps per Side"
        TargetBasis.TOTAL -> "Total Reps"
        null -> "Reps"
    }

/** Builder label for the duration target. */
val WorkoutTask.durationTargetLabel: String
    get() = when (effectiveTargetBasis) {
        TargetBasis.PER_SIDE -> "Duration per Side"
        TargetBasis.TOTAL -> "Total Duration"
        null -> "Duration"
    }

/** UE-01.1: an alternating rep target that can't split evenly (informational; never adjusted). */
val WorkoutTask.hasOddAlternatingTarget: Boolean
    get() {
        if (!isAlternating || effectiveTargetBasis != TargetBasis.TOTAL || usesDuration) return false
        if (!sameAcrossSets && setConfigs.isNotEmpty()) return setConfigs.any { it.reps % 2 != 0 }
        return reps % 2 != 0
    }

/** Programmed reps for one logical set summed across both sides (analytics only). */
fun WorkoutTask.totalProgrammedReps(perSetValue: Int): Int =
    if (effectiveTargetBasis == TargetBasis.PER_SIDE) perSetValue * 2 else perSetValue

/** Programmed ACTIVE seconds of one logical set (transitions excluded — UE-09.3). */
fun WorkoutTask.activeSeconds(perSetValue: Int): Int =
    if (effectiveTargetBasis == TargetBasis.PER_SIDE) perSetValue * 2 else perSetValue

/** Elapsed seconds of one logical set including the switch-side transition. */
fun WorkoutTask.elapsedSeconds(perSetValue: Int): Int {
    if (!isSequential || effectiveTargetBasis != TargetBasis.PER_SIDE) return perSetValue
    return perSetValue * 2 + effectiveSideTransitionSeconds
}

object UnilateralCopy {
    /** Spoken Interactive Mode side cues (UE-08). */
    object Cue {
        const val RIGHT_SIDE = "Right side"
        const val LEFT_SIDE = "Left side"
        const val SWITCH_TO_LEFT = "Switch to your left side."
        const val BOTH_SIDES = "Complete both sides"
    }

    const val ODD_ALTERNATING_NOTICE = "Odd totals can't split evenly between sides."
    const val REPLACED_NOTICE = "Target metrics have been updated for this exercise. Review and make any adjustments."
    const val SUPERSET_HELPER = "Perform both exercises back-to-back, following the programmed rest between exercises and rounds."
    const val CIRCUIT_HELPER = "Perform all exercises in sequence, following the programmed rest between exercises and rounds."
    const val HIIT_HELPER = "Perform each exercise for the programmed work interval, followed by the prescribed rest. Follow side-switching cues when applicable."
    const val ALTERNATING_INTERVAL_NOTICE = "This exercise alternates sides continuously throughout the interval. No side execution is required."
    const val LOG_HELPER_COLLAPSED = "Double tap suggested values to accept. Tap to manually enter."
    const val LOG_HELPER_EXPANDED = "Tap the checkmark to complete the set or tap Done to save the complete entries."
    const val EXECUTION_INFO = "Turn on Unilateral Exercise when the exercise is performed one side at a time. Sequential: complete one side, then the other, within each set. Alternating: switch sides throughout the set. Workouts use this to show per-side targets, side cues and logging."
    const val DELETE_SET_MESSAGE = "Both the right and left sides of this set will be removed from your current workout."

    /** UE-04.3 uneven-side warning text, null when even. */
    fun unevenSides(right: Int, left: Int): String? {
        if (right == left) return null
        val total = right + left
        return "This exercise has $total assigned work interval${if (total == 1) "" else "s"}: $right on the right side and $left on the left side."
    }
}

// MARK: - Interval side assignment (UE-04.3 / UE-04.4 / UE-04.5)

object IntervalSideAssignment {
    /** Side for the n-th (1-based) occurrence under Alternate Sides Each Round: right, left, right, … */
    fun side(forOccurrence: Int): ExerciseSide = if (forOccurrence % 2 == 1) ExerciseSide.RIGHT else ExerciseSide.LEFT

    /** (right, left) assigned-occurrence counts. */
    fun counts(occurrences: Int): Pair<Int, Int> {
        val n = maxOf(0, occurrences)
        return (n + 1) / 2 to n / 2
    }

    /** The amber uneven-side notice — only for Alternate Sides Each Round with an odd occurrence count. */
    fun unevenNotice(task: WorkoutTask, mode: IntervalMode?, occurrences: Int): String? {
        if (task.effectiveSideExecution(mode) != SideExecution.ALTERNATE_ROUNDS) return null
        val (r, l) = counts(occurrences)
        return UnilateralCopy.unevenSides(r, l)
    }

    /** Work intervals assigned to member [memberIndex] across the whole block (all cycles). */
    fun occurrences(memberIndex: Int, exerciseCount: Int, plan: IntervalPlan): Int {
        val dist = IntervalSequencer.distribution(exerciseCount, plan.roundsPerSet)
        if (memberIndex !in dist.indices) return 0
        return when (plan.mode) {
            IntervalMode.TABATA, IntervalMode.HIIT -> dist[memberIndex] * maxOf(1, plan.sets)
            IntervalMode.EMOM -> dist[memberIndex]
            IntervalMode.AMRAP -> 0
        }
    }

    /** Midpoint split (40 → 20 + 20; odd seconds give the extra second to the right side). */
    fun midpointSplit(workSeconds: Int): Pair<Int, Int> {
        val w = maxOf(0, workSeconds)
        return (w - w / 2) to (w / 2)
    }
}

// MARK: - Replace Exercise (UE-03.3)

object ExerciseReplacement {
    enum class Outcome {
        /** Sets and target semantics kept (weight / resistance still cleared). */
        COMPATIBLE,
        /** Reset to the classification preset; notify + expand + require Done. */
        RESET
    }

    /** Compatible when the execution kind is unchanged (the metric basis travels with the prescription). */
    fun outcome(current: WorkoutTask, replacement: MovementClassification): Outcome =
        if (current.executionKind == replacement.kind) Outcome.COMPATIBLE else Outcome.RESET

    /** Applies the replacement's classification + PRD rules. Never carries weight or resistance. */
    fun apply(task: WorkoutTask, replacement: MovementClassification): Pair<WorkoutTask, Outcome> {
        val outcome = outcome(task, replacement)
        var t = task.applyingClassification(replacement).copy(
            weightKg = null,
            resistance = null,
            setConfigs = task.setConfigs.map { it.copy(weightKg = null) }
        )
        t = when (outcome) {
            Outcome.COMPATIBLE -> if (replacement.kind == ExecutionKind.SEQUENTIAL) {
                t.copy(
                    targetBasis = task.targetBasis,
                    sideRestSeconds = task.sideRestSeconds,
                    sideTransitionSeconds = task.sideTransitionSeconds,
                    sideExecution = task.sideExecution
                )
            } else t.copy(targetBasis = task.targetBasis)
            Outcome.RESET -> applyResetPreset(t)
        }
        return t to outcome
    }

    /** Approved reset presets: 3 sets × 10 reps / × 30 sec in the classification's basis. */
    fun applyResetPreset(task: WorkoutTask): WorkoutTask {
        val sets = 3
        val timed = task.usesDuration
        return task.copy(
            sets = sets,
            sameAcrossSets = true,
            targetRpe = null,
            durationSeconds = if (timed) 30 else null,
            reps = if (timed) 0 else 10,
            setConfigs = (1..sets).map { n ->
                TaskSetConfig(setNumber = n, reps = if (timed) 0 else 10, durationSeconds = if (timed) 30 else null)
            },
            targetBasis = null,
            sideRestSeconds = null,
            sideTransitionSeconds = null,
            sideExecution = null
        )
    }
}

// MARK: - Logical sets (UE-09.1)

/**
 * A set counts once: rows sharing (session, task, set) are one logical set; sided rows complete it
 * only when BOTH right and left are completed. Mirrors the server's `LogicalSets`.
 */
object LogicalSetCount {
    data class Row(
        val sessionId: String = "",
        val taskId: String,
        val set: Int,
        val side: ExerciseSide? = null,
        val completed: Boolean
    )

    /** Completed logical sets per task id (lowercased). */
    fun completedByTask(rows: List<Row>): Map<String, Int> {
        val groups = LinkedHashMap<String, MutableList<Row>>()
        for (r in rows) {
            groups.getOrPut("${r.sessionId.lowercase(Locale.US)}|${r.taskId.lowercase(Locale.US)}|${r.set}") { mutableListOf() }.add(r)
        }
        val out = LinkedHashMap<String, Int>()
        for (g in groups.values) if (isComplete(g)) {
            val k = g[0].taskId.lowercase(Locale.US)
            out[k] = (out[k] ?: 0) + 1
        }
        return out
    }

    fun completed(rows: List<Row>): Int = completedByTask(rows).values.sum()

    fun isComplete(group: List<Row>): Boolean {
        val sided = group.filter { it.side != null }
        if (sided.isEmpty()) return group.any { it.completed }
        val done = sided.filter { it.completed }.mapNotNull { it.side }.toSet()
        return ExerciseSide.RIGHT in done && ExerciseSide.LEFT in done
    }
}

// MARK: - Sequential set log (UE-05)

object SideLogMerge {
    /**
     * The logical set's log built from its Right / Left halves, for surfaces that read one value per
     * set. Reps / duration / distance add up; weight, speed and incline show the heavier / higher side.
     */
    fun combined(right: TaskSetConfig?, left: TaskSetConfig?, setNumber: Int, rpe: Int?): TaskSetConfig {
        val halves = listOfNotNull(right, left)
        val durations = halves.mapNotNull { it.durationSeconds }
        val distances = halves.mapNotNull { it.distance }
        return TaskSetConfig(
            setNumber = setNumber,
            reps = halves.sumOf { maxOf(0, it.reps) },
            weightKg = halves.mapNotNull { it.weightKg }.maxOrNull(),
            durationSeconds = if (durations.isEmpty()) null else durations.sum(),
            distance = if (distances.isEmpty()) null else distances.sum(),
            distanceUnit = if (distances.isEmpty()) null else halves.firstOrNull { it.distance != null }?.distanceUnit,
            speedMph = halves.mapNotNull { it.speedMph }.maxOrNull(),
            incline = halves.mapNotNull { it.incline }.maxOrNull(),
            rpe = rpe
        )
    }
}

// MARK: - Interval side cues (UE-04.3..04.6, UE-08)

object IntervalSideCue {
    data class Cue(val spoken: String, val label: String)

    /** What to say / show as a work interval begins for [member]. [occurrence] is 1-based across the block. */
    fun workStart(member: WorkoutTask, mode: IntervalMode, occurrence: Int): Cue? {
        if (!member.isSequential) return null
        // With a rep target the user decides when to change sides; a timed one is split by the clock.
        if (!isClockDriven(member, mode)) return Cue(UnilateralCopy.Cue.BOTH_SIDES, "Both sides")
        return when (member.effectiveSideExecution(mode) ?: SideExecution.WITHIN_INTERVAL) {
            SideExecution.WITHIN_INTERVAL -> Cue(UnilateralCopy.Cue.RIGHT_SIDE, "Right side")
            SideExecution.ALTERNATE_ROUNDS ->
                if (IntervalSideAssignment.side(maxOf(1, occurrence)) == ExerciseSide.RIGHT) Cue(UnilateralCopy.Cue.RIGHT_SIDE, "Right side")
                else Cue(UnilateralCopy.Cue.LEFT_SIDE, "Left side")
        }
    }

    private fun isClockDriven(member: WorkoutTask, mode: IntervalMode): Boolean =
        mode == IntervalMode.TABATA || mode == IntervalMode.HIIT || (mode == IntervalMode.EMOM && member.usesDuration)

    /** Midpoint switch inside one clock-driven work interval: true on the tick where the left half begins. */
    fun isMidpoint(member: WorkoutTask, mode: IntervalMode, remaining: Int, workSeconds: Int): Boolean {
        if (!member.isSequential || !isClockDriven(member, mode)) return false
        if ((member.effectiveSideExecution(mode) ?: SideExecution.WITHIN_INTERVAL) != SideExecution.WITHIN_INTERVAL) return false
        val left = IntervalSideAssignment.midpointSplit(workSeconds).second
        return left > 0 && remaining == left
    }

    /** 1-based occurrence of member [index] at ([set], [round]) given the per-cycle member order. */
    fun occurrence(index: Int, set: Int, round: Int, order: List<Int>, memberAt: (Int) -> Int): Int {
        val perCycle = if (order.isEmpty()) 0 else order.count { it == index }
        val before = maxOf(0, set - 1) * perCycle
        val within = if (round >= 1) (1..round).count { memberAt(it) == index } else 0
        return before + within
    }
}
