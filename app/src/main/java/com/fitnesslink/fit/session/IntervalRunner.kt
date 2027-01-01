package com.fitnesslink.fit.session

import com.fitnesslink.fit.model.EmomMath
import com.fitnesslink.fit.model.EmomPlan
import com.fitnesslink.fit.model.IntervalMath
import com.fitnesslink.fit.model.IntervalMode
import com.fitnesslink.fit.model.IntervalPhase
import com.fitnesslink.fit.model.IntervalPlan
import com.fitnesslink.fit.model.TargetBasis
import com.fitnesslink.fit.model.TaskRow
import com.fitnesslink.fit.model.WorkoutTask
import com.fitnesslink.fit.model.effectiveTargetBasis
import com.fitnesslink.fit.model.isUnilateralExecution
import com.fitnesslink.fit.workouts.programming.IntervalSequencer

/**
 * Drives the work/rest state machine for an interval group. Port of iOS `IntervalRunner`.
 *
 * Every counter comes from the shared [IntervalPlan] ([IntervalMath.plan]), so the builder's
 * "Total Time" is this runner's elapsed time by construction.
 *
 * Timing is wall-clock anchored (epoch millis from [clock]): each phase records its [phaseEndMs]
 * and every [reconcile] recomputes the remaining seconds from the clock. When a phase expired while
 * no ticks were delivered the runner fast-forwards through the missed phases — chaining anchors so
 * nothing drifts — and emits exactly ONE transition event for the phase it lands on. Pause keeps
 * the sub-second remainder so a resume doesn't round away time.
 *
 * Unlike iOS the runner owns no timer: the session view model's 250 ms ticker calls [reconcile].
 *
 * EMOM (PRD v2.0 §7.2) runs one member per interval: WORK lasts the whole interval for a
 * rep-based member (Round Done flips to REST with the same end instant) or `min(target, interval)`
 * for a timed one (then REST for the remainder). Every round's outcome is recorded in
 * [emomOutcomes]; Previous / Next restart / advance whole intervals ([back], [skip], [skipRound]).
 *
 * Interactive Mode PRD v3.0: a Tabata cycle's last recovery and the between-cycles rest run as ONE
 * countdown; AMRAP is confirmed exercise by exercise and a round counts only when every exercise of
 * the pass was; [holdsAtZero] keeps an expired phase at 0:00 while the logger is open.
 */
class IntervalRunner(
    group: TaskRow,
    prepareSeconds: Int = IntervalMath.defaultPrepareSeconds,
    private val clock: () -> Long = { System.currentTimeMillis() }
) {
    sealed class Event {
        /** Seconds remaining in the current phase. */
        data class Tick(val remaining: Int) : Event()
        object PrepareStarted : Event() { override fun toString() = "PrepareStarted" }
        object TransitionToWork : Event() { override fun toString() = "TransitionToWork" }
        object TransitionToRest : Event() { override fun toString() = "TransitionToRest" }
        object TransitionToBetweenSetsRest : Event() { override fun toString() = "TransitionToBetweenSetsRest" }
        object RoundComplete : Event() { override fun toString() = "RoundComplete" }
        /** A set of rounds finished; about to start the next. */
        object SetComplete : Event() { override fun toString() = "SetComplete" }
        /** Entering the last round of the last set. */
        object FinalRound : Event() { override fun toString() = "FinalRound" }
        object BlockComplete : Event() { override fun toString() = "BlockComplete" }
        /** EMOM: the user tapped Round Done on a rep target. */
        object EmomRoundConfirmed : Event() { override fun toString() = "EmomRoundConfirmed" }
        /** AMRAP: Exercise Done / Skip Exercise moved the rotation on. */
        object AmrapExerciseConfirmed : Event() { override fun toString() = "AmrapExerciseConfirmed" }
        object AmrapExerciseSkipped : Event() { override fun toString() = "AmrapExerciseSkipped" }
    }

    /** How one Tabata / HIIT work interval ended, for the session record. */
    data class WorkOutcome(
        val memberIndex: Int,
        /** 1-based occurrence of that member across the block. */
        val occurrence: Int,
        val isPlayed: Boolean,
        /** Left with Skip Round, as opposed to never reached. */
        val isSkipped: Boolean
    )

    /**
     * Everything needed to rebuild a runner mid-block. Session-scoped (held in memory on
     * `ActiveWorkoutSession`). Exactly one of [phaseEndMs] / [pausedRemainingMs] is set while the
     * block is live. Gson-serializable.
     */
    data class Snapshot(
        val groupId: String,
        val phase: IntervalPhase,
        val currentSet: Int,
        val currentRound: Int,
        val currentExerciseIndex: Int,
        val phaseEndMs: Long?,
        val pausedRemainingMs: Long?,
        val phaseDuration: Int,
        val roundsCompleted: Int,
        val prepareSeconds: Int,
        /** EMOM round outcomes; null for other modes (and snapshots written before EMOM v2). */
        val emomOutcomes: List<EmomRoundRecord>? = null,
        /** AMRAP: outcome per occurrence of the current cycle, plus the confirmed counts banked from earlier cycles. */
        val amrapStates: Map<Int, Boolean>? = null,
        val amrapBanked: List<Int>? = null,
        val amrapBankedRounds: Int? = null,
        /** Tabata / HIIT work intervals the user skipped (0-based). */
        val skippedWork: Set<Int>? = null
    ) {
        /** The same position with its clock stopped at [nowMs]. */
        fun frozen(nowMs: Long): Snapshot =
            if (pausedRemainingMs != null) this
            else copy(pausedRemainingMs = maxOf(0L, (phaseEndMs ?: nowMs) - nowMs), phaseEndMs = null)
    }

    // MARK: - Inputs

    val plan: IntervalPlan
    /** EMOM blocks only: the resolved interval / rounds / exercise count. */
    val emomPlan: EmomPlan?
    /** `groupId` of the block this runner drives — the key a snapshot is matched against on restore. */
    val groupId: String
    private val exercises: List<WorkoutTask>
    /**
     * Tabata / HIIT: member index for each work interval of ONE cycle
     * ([IntervalSequencer.order] of the lead's `intervalSequence`), restarting at the first
     * exercise every cycle (Master Workout PRD §6, §15.4). Empty for EMOM / AMRAP.
     */
    val sequenceOrder: List<Int>
    private val emomRecords = LinkedHashMap<Int, EmomRoundRecord>()
    val prepareSeconds: Int = maxOf(0, prepareSeconds)

    // MARK: - Outputs

    var phase: IntervalPhase = IntervalPhase.PREPARE
        private set
    var secondsRemaining: Int = 0
        private set
    var currentRound: Int = 0
        private set
    var currentSet: Int = 0
        private set
    /** AMRAP score: passes in which every exercise was confirmed. */
    var roundsCompleted: Int = 0
        private set
    /**
     * AMRAP: occurrence (0-based, this cycle) → confirmed / skipped. Keyed by occurrence, so going
     * back and confirming again never earns a second credit.
     */
    var amrapStates: Map<Int, Boolean> = emptyMap()
        private set
    /** Tabata / HIIT: work intervals skipped with Skip Round. */
    var skippedWork: Set<Int> = emptySet()
        private set
    /** Set while the logger is open: an expired phase waits at 0:00 instead of moving on. */
    var holdsAtZero: Boolean = false
        set(value) {
            val was = field
            field = value
            if (!was || value || !isHeldAtZero) return
            isHeldAtZero = false
            if (isPaused || phase == IntervalPhase.DONE) return
            // The next phase starts now, at full length.
            phaseEndMs = clock()
            reconcile(clock())
        }
    var isHeldAtZero: Boolean = false
        private set
    var lastEvent: Event? = null
        private set
    var isPaused: Boolean = false
        private set
    /** Cue sink. Set by the session view model; fires synchronously from reconcile, transitions and user actions. */
    var onEvent: ((Event) -> Unit)? = null
    /** Full length of the current phase — the denominator for the phase progress ring / bar. */
    var phaseDuration: Int = 0
        private set

    // MARK: - Private

    /** Wall-clock instant the current phase ends. Null while paused or done. */
    private var phaseEndMs: Long? = null
    /** Remaining millis captured at [pause], restored by [resume]. */
    private var pausedRemainingMs: Long = 0
    private var amrapExerciseIndex: Int = 0
    /** Confirmed occurrences per member and full rounds from AMRAP cycles already finished. */
    private var amrapBanked: List<Int> = emptyList()
    private var amrapBankedRounds = 0
    private var suppressEvents = false
    private var setCompletedDuringWalk = false

    init {
        val lead = group.task
        groupId = lead?.groupId ?: ""
        val mode = group.intervalMode ?: lead?.intervalMode
        if (lead == null) {
            plan = IntervalPlan(IntervalMode.HIIT, 0, 0, 0, 1, 0, 0)
            emomPlan = null
            exercises = emptyList()
            sequenceOrder = emptyList()
        } else if (mode == IntervalMode.EMOM) {
            exercises = EmomMath.members(lead, group.advancedTasks).ifEmpty { listOf(lead) }
            emomPlan = EmomMath.plan(lead, exercises.size, group.totalRounds)
            plan = emomPlan.intervalPlan
            sequenceOrder = emptyList()
        } else {
            plan = IntervalMath.plan(lead, rowTotalRounds = group.totalRounds, mode = mode)
            emomPlan = null
            // Movement members only, in block order — the list SessionProgress.requiredIterations
            // and WorkoutProgressUnits count occurrences over.
            val all = listOf(lead) + group.advancedTasks
            exercises = all.filter { it.isMovement }.ifEmpty { all }
            sequenceOrder = if (plan.mode == IntervalMode.TABATA || plan.mode == IntervalMode.HIIT)
                IntervalSequencer.order(exercises.size, plan.roundsPerSet, lead.intervalSequence)
            else emptyList()
        }
    }

    /** Rebuild a runner from a [Snapshot]. The caller then runs [reconcile] so the block catches up with the wall clock. */
    constructor(group: TaskRow, restoring: Snapshot, clock: () -> Long = { System.currentTimeMillis() }) :
        this(group, restoring.prepareSeconds, clock) {
        phase = restoring.phase
        currentSet = restoring.currentSet
        currentRound = restoring.currentRound
        amrapExerciseIndex = restoring.currentExerciseIndex
        phaseDuration = maxOf(0, restoring.phaseDuration)
        roundsCompleted = restoring.roundsCompleted
        amrapStates = restoring.amrapStates ?: emptyMap()
        amrapBanked = restoring.amrapBanked ?: emptyList()
        amrapBankedRounds = restoring.amrapBankedRounds ?: 0
        skippedWork = restoring.skippedWork ?: emptySet()
        restoring.emomOutcomes?.forEach { emomRecords[it.round] = it }
        val paused = restoring.pausedRemainingMs
        if (paused != null) {
            isPaused = true
            pausedRemainingMs = maxOf(0L, paused)
            phaseEndMs = null
            secondsRemaining = ceilSeconds(pausedRemainingMs)
        } else {
            isPaused = false
            pausedRemainingMs = 0
            phaseEndMs = restoring.phaseEndMs
            val end = phaseEndMs
            secondsRemaining = if (end != null) maxOf(0, ceilSeconds(end - clock())) else 0
        }
    }

    /** Capture the current position for the restoring constructor. */
    fun snapshot(): Snapshot = Snapshot(
        groupId = groupId,
        phase = phase,
        currentSet = currentSet,
        currentRound = currentRound,
        currentExerciseIndex = if (plan.mode == IntervalMode.AMRAP) amrapExerciseIndex else currentExerciseIndex,
        phaseEndMs = if (isPaused) null else phaseEndMs,
        pausedRemainingMs = if (isPaused && phase != IntervalPhase.DONE) pausedRemainingMs else null,
        phaseDuration = phaseDuration,
        roundsCompleted = roundsCompleted,
        prepareSeconds = prepareSeconds,
        emomOutcomes = if (emomPlan != null) emomRecords.values.toList() else null,
        amrapStates = if (plan.mode == IntervalMode.AMRAP) amrapStates else null,
        amrapBanked = if (plan.mode == IntervalMode.AMRAP) amrapBanked else null,
        amrapBankedRounds = if (plan.mode == IntervalMode.AMRAP) amrapBankedRounds else null,
        skippedWork = skippedWork.ifEmpty { null }
    )

    // MARK: - Derived state

    /**
     * Which member of the group is on screen. Tabata / HIIT follow [sequenceOrder] (alternate or
     * one exercise at a time, restarting every cycle); EMOM rotates one exercise per round; AMRAP
     * rotates on every Exercise Done / Skip Exercise.
     */
    val currentExerciseIndex: Int
        get() {
            if (exercises.isEmpty()) return 0
            if (plan.mode == IntervalMode.AMRAP) return amrapExerciseIndex % exercises.size
            return memberIndex(currentRound)
        }

    /** Member (0-based) playing the work interval of 1-based [round] within a cycle. Tabata / HIIT read [sequenceOrder]; EMOM rotates. */
    fun memberIndex(round: Int): Int {
        if (exercises.isEmpty()) return 0
        val r = maxOf(0, round - 1)
        if (sequenceOrder.isNotEmpty()) return sequenceOrder[r % sequenceOrder.size].coerceIn(0, exercises.size - 1)
        return r % exercises.size
    }

    /**
     * Work intervals fully played across the whole block (cycles included) — the Tabata / HIIT
     * progress units earned when the block is left early. A round's work counts once its rest
     * (or the between-cycles rest) has begun.
     */
    val workIntervalsPlayed: Int
        get() {
            val perCycle = maxOf(plan.roundsPerSet, 0)
            return when (phase) {
                IntervalPhase.PREPARE -> 0
                IntervalPhase.DONE -> perCycle * maxOf(plan.sets, 1)
                IntervalPhase.WORK -> maxOf(0, currentSet - 1) * perCycle + maxOf(0, currentRound - 1)
                IntervalPhase.REST, IntervalPhase.BETWEEN_SETS_REST -> maxOf(0, currentSet - 1) * perCycle + maxOf(0, currentRound)
            }
        }

    /** 0-based index of the current round's work interval in the block. */
    private val workIndex: Int
        get() = maxOf(0, currentSet - 1) * maxOf(plan.roundsPerSet, 0) + maxOf(0, currentRound - 1)

    /** Every Tabata / HIIT work interval of the block with its outcome: played, or not (skipped, or never reached). */
    val workOutcomes: List<WorkOutcome>
        get() {
            if (sequenceOrder.isEmpty()) return emptyList()
            val played = workIntervalsPlayed
            val seen = mutableMapOf<Int, Int>()
            return (0 until maxOf(plan.roundsPerSet, 0) * maxOf(plan.sets, 1)).map { i ->
                val member = memberIndex(i % maxOf(plan.roundsPerSet, 1) + 1)
                val occurrence = (seen[member] ?: 0) + 1
                seen[member] = occurrence
                WorkOutcome(member, occurrence, isPlayed = i < played && i !in skippedWork, isSkipped = i in skippedWork)
            }
        }

    /** The final recovery of the block (Tabata keeps it after the last work interval): nothing follows it inside the block. */
    val isFinalRecovery: Boolean
        get() = phase == IntervalPhase.REST && emomPlan == null && currentRound >= plan.roundsPerSet && currentSet >= plan.sets

    val currentExercise: WorkoutTask? get() = exercises.getOrNull(currentExerciseIndex)

    /** The members the runner rotates through, in round order. */
    val memberTasks: List<WorkoutTask> get() = exercises

    /** First task in the group — carries the cycle-rest config (passive / active recovery). */
    val leadTask: WorkoutTask? get() = exercises.firstOrNull()

    val roundsTotal: Int get() = plan.roundsPerSet
    val setsTotal: Int get() = plan.sets
    val intervalMode: IntervalMode get() = plan.mode

    /** 0 → 1 through the current phase. 1 when the phase has no length. */
    val phaseProgress: Double
        get() {
            if (phaseDuration <= 0) return 1.0
            return minOf(1.0, maxOf(0.0, (phaseDuration - secondsRemaining).toDouble() / phaseDuration.toDouble()))
        }

    /** Whole-block length (prepare excluded) — the builder's Total Time. */
    val blockTotalSeconds: Int get() = IntervalMath.blockSeconds(plan)

    /** Seconds left in the block from the current position. */
    val blockRemainingSeconds: Int
        get() {
            val emom = emomPlan ?: return IntervalMath.remaining(plan, set = currentSet, round = currentRound, phase = phase, phaseRemaining = secondsRemaining)
            // EMOM: rounds advance on interval boundaries whatever happens inside them (§7.2).
            val round = minOf(maxOf(1, currentRound), emom.totalRounds)
            val after = (emom.totalRounds - round) * emom.intervalSeconds
            return when (phase) {
                IntervalPhase.PREPARE -> emom.totalSeconds
                IntervalPhase.DONE -> 0
                IntervalPhase.WORK -> maxOf(0, secondsRemaining) + maxOf(0, emom.intervalSeconds - phaseDuration) + after
                IntervalPhase.REST, IntervalPhase.BETWEEN_SETS_REST -> maxOf(0, secondsRemaining) + after
            }
        }

    // MARK: - EMOM

    /** Recorded EMOM round outcomes, by 1-based round. */
    val emomOutcomes: Map<Int, EmomRoundRecord> get() = emomRecords

    fun emomOutcome(round: Int): EmomRoundRecord? = emomRecords[round]

    /** True when the EMOM member on screen is time-based (no Round Done; WORK auto-completes). */
    val isEmomTimeBasedRound: Boolean
        get() = emomPlan != null && currentExercise?.let { EmomMath.isTimeBased(it) } == true

    /** Round Done is offered while a rep-based EMOM round is in WORK with more than 1 s left (§7.2). */
    val canConfirmEmomRound: Boolean
        get() = emomPlan != null && phase == IntervalPhase.WORK && !isEmomTimeBasedRound && secondsRemaining > 1

    /** "CYCLE 1 / 10" counter value for the current round; null outside EMOM. */
    val emomCycle: Int? get() = emomPlan?.cycle(maxOf(1, currentRound))

    // MARK: - Display text

    /** "Cycle 1 of 4 • Round 2 of 5"; AMRAP "Round 2 • Exercise 1 of 3". Cycles show only when there is more than one. */
    val positionText: String get() = positionText(maxOf(1, currentSet), maxOf(1, currentRound))

    /** The position the recovery on screen leads to; its own when nothing follows it inside the block. */
    val upcomingPositionText: String get() = nextSlot?.let { positionText(it.first, maxOf(1, it.second)) } ?: positionText

    private fun positionText(set: Int, round: Int): String {
        val parts = mutableListOf<String>()
        val emom = emomPlan
        if (emom != null) {
            if (emom.exerciseCount > 1) parts.add("Cycle ${emom.cycle(round)} of ${emom.cycles}")
        } else if (setsTotal > 1) {
            parts.add("Cycle $set of $setsTotal")
        }
        if (plan.mode == IntervalMode.AMRAP) {
            val isCurrent = set == maxOf(1, currentSet)
            parts.add("Round ${if (isCurrent) amrapPass else 1}")
            if (exercises.size > 1) parts.add("Exercise ${if (isCurrent) currentExerciseIndex + 1 else 1} of ${exercises.size}")
        } else if (roundsTotal > 0) {
            parts.add("Round ${minOf(round, roundsTotal)} of $roundsTotal")
        }
        return parts.joinToString(" • ")
    }

    /** The cycle a recovery closes: the between-cycles rest, or the EMOM rest before a new rotation. Null inside a cycle. */
    val completedCycle: Int?
        get() {
            if (phase == IntervalPhase.BETWEEN_SETS_REST) return maxOf(1, currentSet)
            val emom = emomPlan ?: return null
            if (phase != IntervalPhase.REST || emom.exerciseCount <= 1 || currentRound >= emom.totalRounds) return null
            return emom.cycle(currentRound).takeIf { emom.cycle(currentRound + 1) > it }
        }

    /** What one work interval asks of [task]: "15 Reps" / "40 Seconds" / "20 Seconds / Side". HIIT and Tabata work the whole interval. */
    fun targetText(task: WorkoutTask): String? {
        if (plan.mode == IntervalMode.HIIT || plan.mode == IntervalMode.TABATA) return SessionPrescription.secondsTitle(plan.workSeconds)
        val seconds = EmomMath.timeTarget(task)
        val target = when {
            seconds != null -> SessionPrescription.secondsTitle(seconds)
            task.reps > 0 -> "${task.reps} ${if (task.reps == 1) "Rep" else "Reps"}"
            else -> return null
        }
        return target + if (task.isUnilateralExecution && task.effectiveTargetBasis == TargetBasis.PER_SIDE) " / Side" else ""
    }

    /** True once the last round of the last set has begun. AMRAP: the last set's window. */
    val isFinalRound: Boolean
        get() {
            if (phase != IntervalPhase.WORK && phase != IntervalPhase.REST) return false
            if (currentSet < plan.sets) return false
            if (plan.mode == IntervalMode.AMRAP) return true
            return currentRound >= plan.roundsPerSet
        }

    /** True when the phase that follows the current one is work — the gate for the spoken 3-2-1. */
    val leadsIntoWork: Boolean
        get() = when (phase) {
            IntervalPhase.PREPARE, IntervalPhase.BETWEEN_SETS_REST -> true
            IntervalPhase.DONE -> false
            IntervalPhase.REST -> if (currentRound < plan.roundsPerSet) true else nextSetStartsImmediately
            IntervalPhase.WORK -> when (plan.mode) {
                IntervalMode.TABATA, IntervalMode.HIIT ->
                    if (currentRound < plan.roundsPerSet) plan.restSeconds == 0
                    else if (IntervalMath.restsAfterFinalRound(plan.mode) && plan.restSeconds > 0) false
                    else nextSetStartsImmediately
                IntervalMode.EMOM -> when {
                    isEmomTimeBasedRound && phaseDuration < plan.workSeconds -> false
                    else -> currentRound < plan.roundsPerSet
                }
                IntervalMode.AMRAP -> nextSetStartsImmediately
            }
        }

    private val nextSetStartsImmediately: Boolean
        get() = currentSet < plan.sets && plan.betweenSetsRestSeconds == 0

    /** The set / round that starts after the current phase finishes, or null when the block ends instead. */
    val nextSlot: Pair<Int, Int>?
        get() = when (phase) {
            IntervalPhase.DONE -> null
            IntervalPhase.PREPARE -> Pair(1, if (plan.mode == IntervalMode.AMRAP) 0 else 1)
            IntervalPhase.BETWEEN_SETS_REST ->
                if (currentSet < plan.sets) Pair(currentSet + 1, if (plan.mode == IntervalMode.AMRAP) 0 else 1) else null
            IntervalPhase.WORK, IntervalPhase.REST -> {
                if (plan.mode == IntervalMode.AMRAP) {
                    if (currentSet < plan.sets) Pair(currentSet + 1, 0) else null
                } else if (currentRound < plan.roundsPerSet) {
                    Pair(currentSet, currentRound + 1)
                } else if (currentSet < plan.sets) {
                    Pair(currentSet + 1, 1)
                } else null
            }
        }

    /** The exercise the next work phase will show; null once the final round of the final set is under way. */
    val nextExercise: WorkoutTask?
        get() {
            if (exercises.isEmpty()) return null
            val slot = nextSlot ?: return null
            if (plan.mode == IntervalMode.AMRAP) return exercises[0]
            return exercises[memberIndex(slot.second)]
        }

    // MARK: - Control

    fun start() {
        val now = clock()
        currentRound = 0
        currentSet = 1
        amrapExerciseIndex = 0
        roundsCompleted = 0
        amrapStates = emptyMap()
        amrapBanked = List(exercises.size) { 0 }
        amrapBankedRounds = 0
        skippedWork = emptySet()
        isHeldAtZero = false
        emomRecords.clear()
        isPaused = false
        if (prepareSeconds > 0) {
            setPhase(IntervalPhase.PREPARE, prepareSeconds, now)
            emit(Event.PrepareStarted)
        } else {
            advance(now)
        }
    }

    fun pause() {
        if (isPaused || phase == IntervalPhase.DONE) return
        isPaused = true
        phaseEndMs?.let { end -> pausedRemainingMs = maxOf(0L, end - clock()) }
        phaseEndMs = null
    }

    fun resume() {
        if (!isPaused) return
        isPaused = false
        if (phase == IntervalPhase.DONE) return
        phaseEndMs = clock() + pausedRemainingMs
        pausedRemainingMs = 0
        reconcile(clock())
    }

    /**
     * Jump to the end of the current phase — the normal advance path then decides what follows.
     * EMOM: the next round at its full interval; an unresolved round ended early and is recorded
     * unconfirmed. On the last round the block ends.
     */
    fun skip() {
        if (phase == IntervalPhase.DONE) return
        if (emomPlan != null && phase != IntervalPhase.PREPARE) { emomMoveToNextRound(EmomRoundOutcome.UNCONFIRMED); return }
        isHeldAtZero = false
        val now = clock()
        if (isPaused) {
            // Advance while frozen: land on the next phase, still paused.
            isPaused = false
            phaseEndMs = now
            reconcile(now)
            pause()
            return
        }
        phaseEndMs = now
        reconcile(now)
    }

    /**
     * The Up Next tap inside a block (FTNSSLNK-437): go straight to the work phase the card names.
     * Returns false when no work follows (the final round is under way). Never completes the block.
     */
    fun jumpToNextWork(): Boolean {
        if (phase == IntervalPhase.DONE) return false
        val slot = nextSlot ?: return false
        if (emomPlan != null && phase != IntervalPhase.PREPARE) { emomMoveToNextRound(EmomRoundOutcome.UNCONFIRMED); return true }
        val now = clock()
        when (phase) {
            IntervalPhase.PREPARE -> {
                currentRound = if (plan.mode == IntervalMode.AMRAP) 0 else 1
                enterWork(now)
            }
            IntervalPhase.WORK, IntervalPhase.REST, IntervalPhase.BETWEEN_SETS_REST -> {
                if (slot.first > currentSet) {
                    if (phase != IntervalPhase.BETWEEN_SETS_REST) emit(Event.SetComplete)
                    startNextSet(now)
                } else {
                    currentRound = slot.second
                    enterWork(now)
                }
            }
            IntervalPhase.DONE -> return false
        }
        return true
    }

    /**
     * Skip Round (Interactive Mode PRD IM-08): the current round is recorded skipped and its own short
     * recovery goes with it; the independent recovery between two cycles is kept. The last round of
     * the block ends the block.
     */
    fun skipRound() {
        if (phase != IntervalPhase.WORK && phase != IntervalPhase.REST || plan.mode == IntervalMode.AMRAP) return
        if (emomPlan != null) { emomMoveToNextRound(EmomRoundOutcome.SKIPPED); return }
        isHeldAtZero = false
        val now = clock()
        if (phase == IntervalPhase.WORK) skippedWork = skippedWork + workIndex
        if (currentRound < plan.roundsPerSet) {
            currentRound += 1
            enterWork(now)
        } else if (currentSet < plan.sets) {
            emit(Event.SetComplete)
            if (plan.betweenSetsRestSeconds > 0) {
                setPhase(IntervalPhase.BETWEEN_SETS_REST, plan.betweenSetsRestSeconds, now)
                emit(Event.TransitionToBetweenSetsRest)
            } else startNextSet(now)
        } else finishBlock()
    }

    /** Silent teardown — no `BlockComplete`, no further ticks. */
    fun cancel() {
        onEvent = null
        phaseEndMs = null
        phase = IntervalPhase.DONE
    }

    /** Legacy alias of [cancel]. */
    fun stop() = cancel()

    /** Re-enter a finished (or fresh) block on the final round's work — what Previous lands on when stepping back into a block. */
    fun jumpToLastRound() {
        val now = clock()
        isPaused = false
        currentSet = plan.sets
        currentRound = if (plan.mode == IntervalMode.AMRAP) 0 else plan.roundsPerSet
        amrapExerciseIndex = 0
        if (amrapBanked.size != exercises.size) amrapBanked = List(exercises.size) { 0 }
        enterWork(now)
    }

    /**
     * Previous inside the block. Returns false only when the block is at its very start so the
     * caller can leave the block instead. More than 3 s into any phase restarts that phase.
     */
    fun back(): Boolean {
        if (phase == IntervalPhase.DONE) return false
        if (phase == IntervalPhase.PREPARE) return false
        isHeldAtZero = false
        val now = clock()
        val remainingMs: Long = if (isPaused) pausedRemainingMs else maxOf(0L, (phaseEndMs ?: now) - now)
        val elapsed = phaseDuration.toDouble() - remainingMs / 1000.0

        if (plan.mode == IntervalMode.AMRAP && phase == IntervalPhase.WORK) {
            // AMRAP Previous revisits the prior exercise; the block clock and every credit stay.
            if (amrapExerciseIndex > 0) { amrapExerciseIndex -= 1; return true }
            // Nothing before it: leave the block only from its very start, never throw away a running window.
            return elapsed > 3
        }

        val emom = emomPlan
        if (emom != null) {
            // EMOM (§7.2): more than 3 s into the round restarts it; otherwise the previous round's
            // full interval; round 1's first seconds leave the block. "Into the round" counts from the
            // interval start in REST too (matches iOS).
            val roundElapsed = if (phase == IntervalPhase.WORK) elapsed else emom.intervalSeconds - remainingMs / 1000.0
            if (roundElapsed > 3) { restartEmomRound(currentRound, now); return true }
            if (currentRound > 1) { restartEmomRound(currentRound - 1, now); return true }
            return false
        }
        val lastRound = if (plan.mode == IntervalMode.AMRAP) 0 else plan.roundsPerSet

        if (elapsed > 3) {
            restartPhase(now)
            return true
        }

        return when (phase) {
            IntervalPhase.WORK -> {
                if (plan.mode != IntervalMode.AMRAP && currentRound > 1) {
                    currentRound -= 1
                    if (plan.restSeconds > 0) enterRest(now) else enterWork(now)
                    true
                } else if (currentSet > 1) {
                    currentSet -= 1
                    currentRound = lastRound
                    if (plan.betweenSetsRestSeconds > 0) enterBetweenSetsRest(now) else enterWork(now)
                    true
                } else false
            }
            IntervalPhase.REST, IntervalPhase.BETWEEN_SETS_REST -> {
                enterWork(now)
                true
            }
            IntervalPhase.PREPARE, IntervalPhase.DONE -> false
        }
    }

    /** Previous has somewhere to go inside the block. */
    val canGoBack: Boolean
        get() = when (phase) {
            IntervalPhase.PREPARE, IntervalPhase.DONE -> false
            IntervalPhase.WORK -> plan.mode != IntervalMode.AMRAP || amrapExerciseIndex > 0
            else -> true
        }

    // MARK: AMRAP rotation

    /**
     * Exercise Done: confirm the exercise on screen and move to the next one, wrapping after the last.
     * The round is credited only when every exercise of the pass was confirmed.
     */
    fun confirmAmrapExercise() = resolveAmrapExercise(confirmed = true)

    /** Skip Exercise: move on without credit; the pass can't count. */
    fun skipAmrapExercise() = resolveAmrapExercise(confirmed = false)

    private fun resolveAmrapExercise(confirmed: Boolean) {
        if (plan.mode != IntervalMode.AMRAP || phase != IntervalPhase.WORK || exercises.isEmpty()) return
        // A credit already earned is never taken away by skipping past it.
        if (confirmed || amrapStates[amrapExerciseIndex] != true) amrapStates = amrapStates + (amrapExerciseIndex to confirmed)
        val before = roundsCompleted
        roundsCompleted = amrapBankedRounds + currentCycleRounds
        amrapExerciseIndex += 1
        emit(
            when {
                roundsCompleted > before -> Event.RoundComplete
                confirmed -> Event.AmrapExerciseConfirmed
                else -> Event.AmrapExerciseSkipped
            }
        )
    }

    private val currentCycleRounds: Int
        get() {
            val n = exercises.size
            val last = amrapStates.keys.maxOrNull() ?: return 0
            if (n == 0) return 0
            return (0..last / n).count { pass -> (0 until n).all { amrapStates[pass * n + it] == true } }
        }

    /** 1-based pass the user is on. */
    val amrapPass: Int get() = if (exercises.isEmpty()) 1 else amrapExerciseIndex / exercises.size + 1

    /** Exercises of the current pass: confirmed / skipped / not reached (the dots). */
    val amrapPassStates: List<Boolean?>
        get() {
            val n = exercises.size
            if (n == 0) return emptyList()
            val start = (amrapExerciseIndex / n) * n
            return (0 until n).map { amrapStates[start + it] }
        }

    /** Confirmed occurrences per member across the block. */
    val amrapConfirmedByMember: List<Int>
        get() {
            val out = (if (amrapBanked.size == exercises.size) amrapBanked else List(exercises.size) { 0 }).toMutableList()
            if (exercises.isEmpty()) return out
            for ((i, ok) in amrapStates) if (ok) out[i % exercises.size] += 1
            return out
        }

    /**
     * EMOM Round Done (rep-based rounds only, §7.2): records `.confirmed` with the elapsed work and
     * flips to REST with the SAME end instant — the interval boundary never moves.
     */
    fun markEmomRoundDone() {
        if (!canConfirmEmomRound) return
        val now = clock()
        val remainingMs: Long = if (isPaused) pausedRemainingMs else maxOf(0L, (phaseEndMs ?: now) - now)
        val elapsedSeconds = ((phaseDuration * 1000L - remainingMs + 500) / 1000).toInt().coerceIn(0, phaseDuration)
        emomRecords[currentRound] = EmomRoundRecord(currentRound, EmomRoundOutcome.CONFIRMED, elapsedSeconds)
        phase = IntervalPhase.REST
        phaseDuration = ceilSeconds(remainingMs)
        secondsRemaining = phaseDuration
        emit(Event.EmomRoundConfirmed)
    }

    /**
     * EMOM Next / Skip Round: give the current round [unresolved] when it has no outcome, then the
     * next round's full interval — or the end of the block.
     */
    private fun emomMoveToNextRound(unresolved: EmomRoundOutcome) {
        val emom = emomPlan ?: return
        isHeldAtZero = false
        val now = clock()
        if (currentRound >= 1 && emomRecords[currentRound] == null) emomRecords[currentRound] = EmomRoundRecord(currentRound, unresolved)
        if (currentRound < emom.totalRounds) { currentRound += 1; enterWork(now) } else finishBlock()
    }

    /** Restart [round]'s full interval (WORK); its recorded outcome is cleared. */
    private fun restartEmomRound(round: Int, anchor: Long) {
        currentRound = round
        emomRecords.remove(round)
        enterWork(anchor)
    }

    // MARK: - Clock

    /**
     * Bring the runner up to date with the wall clock. Fast-forwards through any phases that
     * expired while no ticks were delivered; emits one transition for the landing phase (or
     * `BlockComplete`).
     */
    fun reconcile(nowMs: Long) {
        if (isPaused || phase == IntervalPhase.DONE) return
        val end = phaseEndMs ?: return
        val remaining = end - nowMs
        if (remaining > 0) {
            updateSecondsRemaining(ceilSeconds(remaining))
            return
        }
        if (holdsAtZero) {
            secondsRemaining = 0
            isHeldAtZero = true
            return
        }

        suppressEvents = true
        setCompletedDuringWalk = false
        var anchor = end
        var landed: Event? = null
        while (phase != IntervalPhase.DONE) {
            advance(anchor)
            landed = transitionEvent(phase)
            if (phase == IntervalPhase.DONE) break
            val nextEnd = phaseEndMs ?: break
            if (nextEnd > nowMs) break
            anchor = nextEnd
        }
        suppressEvents = false

        if (setCompletedDuringWalk) {
            setCompletedDuringWalk = false
            emit(Event.SetComplete)
        }
        if (phase == IntervalPhase.DONE) {
            secondsRemaining = 0
            finishBlock()
            return
        }
        phaseEndMs?.let { secondsRemaining = maxOf(0, ceilSeconds(it - nowMs)) }
        landed?.let { emit(it) }
        if (isFinalRound && landed == Event.TransitionToWork && plan.roundsPerSet * plan.sets > 1) {
            emit(Event.FinalRound)
        }
    }

    private fun updateSecondsRemaining(value: Int) {
        val clamped = maxOf(0, value)
        if (clamped == secondsRemaining) return
        secondsRemaining = clamped
        if (clamped > 0) emit(Event.Tick(clamped))
    }

    // MARK: - State machine

    private fun advance(anchor: Long) {
        when (phase) {
            IntervalPhase.PREPARE -> {
                currentRound = if (plan.mode == IntervalMode.AMRAP) 0 else 1
                enterWork(anchor)
            }
            IntervalPhase.WORK -> when (plan.mode) {
                IntervalMode.TABATA, IntervalMode.HIIT -> {
                    if (currentRound < plan.roundsPerSet) {
                        if (plan.restSeconds > 0) enterRest(anchor) else { currentRound += 1; enterWork(anchor) }
                    } else if (IntervalMath.restsAfterFinalRound(plan.mode) && plan.restSeconds > 0 &&
                        (currentSet >= plan.sets || plan.betweenSetsRestSeconds == 0)
                    ) {
                        // Tabata keeps the block's final recovery; between cycles it is part of the cycle rest.
                        enterRest(anchor)
                    } else finishSetOrAdvance(anchor)
                }
                IntervalMode.EMOM -> {
                    // WORK ran out: a timed member auto-completes, a rep-based one is unconfirmed.
                    val timed = isEmomTimeBasedRound
                    if (emomRecords[currentRound] == null) {
                        emomRecords[currentRound] = if (timed) EmomRoundRecord(currentRound, EmomRoundOutcome.AUTO_COMPLETED, phaseDuration)
                        else EmomRoundRecord(currentRound, EmomRoundOutcome.UNCONFIRMED)
                    }
                    val rest = plan.workSeconds - phaseDuration
                    if (timed && rest > 0) enterRest(anchor, rest)
                    else if (currentRound < plan.roundsPerSet) { currentRound += 1; enterWork(anchor) }
                    else finishSetOrAdvance(anchor)
                }
                IntervalMode.AMRAP -> finishSetOrAdvance(anchor)
            }
            IntervalPhase.REST -> {
                if (currentRound < plan.roundsPerSet) { currentRound += 1; enterWork(anchor) }
                else finishSetOrAdvance(anchor)
            }
            IntervalPhase.BETWEEN_SETS_REST -> startNextSet(anchor)
            IntervalPhase.DONE -> Unit
        }
    }

    private fun finishSetOrAdvance(anchor: Long) {
        if (currentSet < plan.sets) {
            if (suppressEvents) setCompletedDuringWalk = true else emit(Event.SetComplete)
            if (plan.betweenSetsRestSeconds > 0) enterBetweenSetsRest(anchor) else startNextSet(anchor)
        } else {
            phase = IntervalPhase.DONE
            phaseEndMs = null
        }
    }

    private fun startNextSet(anchor: Long) {
        if (plan.mode == IntervalMode.AMRAP) {
            amrapBanked = amrapConfirmedByMember
            amrapBankedRounds = roundsCompleted
            amrapStates = emptyMap()
        }
        currentSet += 1
        currentRound = if (plan.mode == IntervalMode.AMRAP) 0 else 1
        amrapExerciseIndex = 0
        enterWork(anchor)
    }

    private fun enterWork(anchor: Long) {
        val emom = emomPlan
        val seconds = when {
            plan.mode == IntervalMode.AMRAP -> plan.windowSeconds
            emom != null -> currentExercise?.let { EmomMath.workSeconds(it, emom.intervalSeconds) } ?: emom.intervalSeconds
            else -> plan.workSeconds
        }
        skippedWork = skippedWork - workIndex
        setPhase(IntervalPhase.WORK, seconds, anchor)
        emit(Event.TransitionToWork)
        if (isFinalRound && plan.roundsPerSet * plan.sets > 1) emit(Event.FinalRound)
    }

    private fun enterRest(anchor: Long, seconds: Int = plan.restSeconds) {
        setPhase(IntervalPhase.REST, seconds, anchor)
        emit(Event.TransitionToRest)
    }

    /** Tabata: the last round's recovery and the between-cycles rest are one continuous countdown. */
    private val betweenCyclesSeconds: Int
        get() = plan.betweenSetsRestSeconds + if (IntervalMath.restsAfterFinalRound(plan.mode)) plan.restSeconds else 0

    private fun enterBetweenSetsRest(anchor: Long) {
        setPhase(IntervalPhase.BETWEEN_SETS_REST, betweenCyclesSeconds, anchor)
        emit(Event.TransitionToBetweenSetsRest)
    }

    private fun restartPhase(anchor: Long) {
        setPhase(phase, phaseDuration, anchor)
    }

    private fun setPhase(newPhase: IntervalPhase, duration: Int, anchor: Long) {
        isHeldAtZero = false
        phase = newPhase
        phaseDuration = maxOf(0, duration)
        secondsRemaining = phaseDuration
        phaseEndMs = anchor + phaseDuration * 1000L
        if (isPaused) {
            // Entered via back() / jumpToLastRound() while frozen: hold the full phase until resume.
            pausedRemainingMs = phaseDuration * 1000L
            phaseEndMs = null
        }
    }

    private fun finishBlock() {
        phase = IntervalPhase.DONE
        phaseEndMs = null
        emit(Event.BlockComplete)
    }

    private fun transitionEvent(phase: IntervalPhase): Event? = when (phase) {
        IntervalPhase.WORK -> Event.TransitionToWork
        IntervalPhase.REST -> Event.TransitionToRest
        IntervalPhase.BETWEEN_SETS_REST -> Event.TransitionToBetweenSetsRest
        IntervalPhase.PREPARE -> Event.PrepareStarted
        IntervalPhase.DONE -> null
    }

    private fun emit(event: Event) {
        if (suppressEvents) return
        lastEvent = event
        onEvent?.invoke(event)
    }

    companion object {
        /** Round a positive remainder UP to whole seconds (iOS `rounded(.up)`). */
        fun ceilSeconds(ms: Long): Int = if (ms <= 0) 0 else ((ms + 999) / 1000).toInt()
    }
}
