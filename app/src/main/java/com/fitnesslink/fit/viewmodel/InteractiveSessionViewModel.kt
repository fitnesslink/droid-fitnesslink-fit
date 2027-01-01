package com.fitnesslink.fit.viewmodel

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fitnesslink.fit.classification.ClassificationStore
import com.fitnesslink.fit.model.DistanceRule
import com.fitnesslink.fit.model.DistanceUnit
import com.fitnesslink.fit.model.DistanceValue
import com.fitnesslink.fit.model.EmomMath
import com.fitnesslink.fit.model.IntervalMath
import com.fitnesslink.fit.model.IntervalMode
import com.fitnesslink.fit.model.IntervalPhase
import com.fitnesslink.fit.model.MovementLibraryItem
import com.fitnesslink.fit.model.RestType
import com.fitnesslink.fit.model.TaskRow
import com.fitnesslink.fit.model.TaskSetConfig
import com.fitnesslink.fit.model.WeightUnit
import com.fitnesslink.fit.model.Workout
import com.fitnesslink.fit.model.WorkoutDurationEstimator
import com.fitnesslink.fit.model.WorkoutTask
import com.fitnesslink.fit.persistence.DatabaseManager
import com.fitnesslink.fit.session.ActiveWorkoutSession
import com.fitnesslink.fit.session.AudioCueService
import com.fitnesslink.fit.session.CueVoiceStore
import com.fitnesslink.fit.session.EmomCoach
import com.fitnesslink.fit.session.EmomCueContext
import com.fitnesslink.fit.session.EmomOutcomeWriter
import com.fitnesslink.fit.session.IntervalRunner
import com.fitnesslink.fit.session.MovementHistoryStore
import com.fitnesslink.fit.session.MovementPreviousWeight
import com.fitnesslink.fit.session.PhaseChangeCue
import com.fitnesslink.fit.session.PreparationBlockSummary
import com.fitnesslink.fit.session.SessionAchievements
import com.fitnesslink.fit.session.SessionAchievementsBuilder
import com.fitnesslink.fit.session.SessionCueEvent
import com.fitnesslink.fit.session.SessionCuePhrasing
import com.fitnesslink.fit.session.SessionFinishRule
import com.fitnesslink.fit.session.SessionHistoryRows
import com.fitnesslink.fit.session.SessionMode
import com.fitnesslink.fit.session.SessionPrescription
import com.fitnesslink.fit.session.SessionProgress
import com.fitnesslink.fit.session.SessionRecorder
import com.fitnesslink.fit.session.SessionSettings
import com.fitnesslink.fit.session.SessionTransitionEngine
import com.fitnesslink.fit.session.SessionTransitionEngine.Cursor
import com.fitnesslink.fit.session.SessionTransitionEngine.PhaseChange
import com.fitnesslink.fit.session.SessionTransitionEngine.RestKind
import com.fitnesslink.fit.model.ExerciseSide
import com.fitnesslink.fit.model.IntervalSideCue
import com.fitnesslink.fit.model.UnilateralCopy
import com.fitnesslink.fit.model.isSequential
import com.fitnesslink.fit.session.SessionTransitionEngine.Transition
import com.fitnesslink.fit.session.SessionWorkoutRefresh
import com.fitnesslink.fit.session.SetState
import com.fitnesslink.fit.session.UnconfirmedSetItem
import com.fitnesslink.fit.session.UpNextDescriptor
import com.fitnesslink.fit.session.WorkoutSummaryStats
import com.fitnesslink.fit.session.CoachLines
import com.fitnesslink.fit.session.EmomCue
import com.fitnesslink.fit.session.EmomRoundOutcome
import com.fitnesslink.fit.session.EmomRoundRecord
import com.fitnesslink.fit.session.EmomProgressWrite
import com.fitnesslink.fit.session.InteractiveCheckpoint
import com.fitnesslink.fit.session.InteractiveCheckpointStore
import com.fitnesslink.fit.session.IntervalCoach
import com.fitnesslink.fit.session.RecoveryCoach
import com.fitnesslink.fit.session.VoiceCategory
import com.fitnesslink.fit.network.ApiClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.Locale
import java.util.UUID

/**
 * Interactive Mode state machine — port of iOS `InteractiveSessionViewModel`. Exactly one of
 * these is live at a time: a transient rest ([activeRestKind] + [afterRest]), the preparation
 * screen ([isPreparing]), an interval runner, or work. The pure engine decides every transition;
 * this class applies it and owns the clocks (one 250 ms ticker recomputing from wall-clock anchors).
 *
 * Contract: `docs/parity/INTERACTIVE_MODE_PRD.md` (Interactive Mode Master PRD v3.0).
 */
/** Plays a preparation cue and calls back when its voice is done. */
typealias PrepCuePlayer = (SessionCueEvent, () -> Unit) -> Unit

class InteractiveSessionViewModel : ViewModel() {

    private var workoutTasks: List<WorkoutTask> = emptyList()
    private var position = 0
    private var currentSet = 1
    private var workoutId: String = ""

    /** Injectable wall clock (millis). */
    var clock: () -> Long = { System.currentTimeMillis() }

    private val session: ActiveWorkoutSession get() = ActiveWorkoutSession

    // MARK: - Observable state

    /** Bumped by the ticker and on every mutation so composables re-read the derived getters. */
    var tick by mutableIntStateOf(0)
        private set
    var workoutTask by mutableStateOf(WorkoutTask())
        private set
    var currentRound by mutableIntStateOf(1)
        private set
    var isRest by mutableStateOf(false)
        private set
    var isPreparing by mutableStateOf(false)
        private set
    var pendingPhaseChange by mutableStateOf<PhaseChange?>(null)
        private set
    var isAwaitingPrepCue by mutableStateOf(false)
        private set
    var isVideoPaused by mutableStateOf(false)
        private set
    var isMuted by mutableStateOf(false)
        private set
    var isWorkoutComplete by mutableStateOf(false)
        private set
    /** Workout-end "You Have Unconfirmed Sets" sheet (Universal Logging §11.3). */
    var showUnconfirmedSets by mutableStateOf(false)
    var showFinishConfirmation by mutableStateOf(false)
        private set
    var workoutName by mutableStateOf("")
        private set
    var workoutNotFound by mutableStateOf(false)
        private set
    var isLoadingWorkout by mutableStateOf(false)
        private set
    var intervalRunner: IntervalRunner? = null
        private set
    /** Interval voice coaches; one per session so their phrase rotations carry across blocks. */
    private val emomCoach = EmomCoach()
    private val intervalCoach = IntervalCoach()
    /** A preparation countdown just ran into the block's first round. */
    private var blockStartsAfterPrep = false
    /** The recovery on screen was long enough to name what comes next. */
    private var recoveryNamedNext = false
    /** EMOM round outcomes already written to the session (round → outcome). */
    private var emomWrittenOutcomes: Map<Int, EmomRoundRecord> = emptyMap()
    var phaseOptions by mutableStateOf<List<PhaseOption>>(emptyList())
        private set
    var isWorkoutEditable by mutableStateOf(false)
        private set
    var summaryAchievements by mutableStateOf(SessionAchievements())
        private set
    var completedElapsedSeconds: Int? = null
        private set

    val timerText: String get() = session.timerText
    val sessionId: String get() = session.sessionId
    val startDateMs: Long get() = session.startDateMs
    val secondsElapsed: Int get() = session.secondsElapsed
    val actualSetLogs: Map<String, Map<Int, TaskSetConfig>> get() = session.actualSetLogs
    val completedTaskIds: Set<String> get() = session.completedTaskIds

    // MARK: - Transient rest / prep

    var activeRestKind: RestKind? = null
        private set
    private var afterRest: Transition? = null
    val isRoundRest: Boolean get() = activeRestKind == RestKind.BETWEEN_ROUNDS
    val isSetRest: Boolean get() = activeRestKind == RestKind.BETWEEN_SETS
    val isMemberRest: Boolean get() = activeRestKind == RestKind.BETWEEN_MEMBERS

    /** Length of the preparation countdown. 0 disables the prep screen (tests). */
    var preparationSeconds = preWorkoutCountdownSeconds

    var prepCuePlayer: PrepCuePlayer = { event, done -> AudioCueService.play(event); done() }
    private var prepCueToken: String? = null
    private var prepCueHoldJob: Job? = null
    /** The introduction has been given; it plays once per session, on the first preparation screen (IM-10.3). */
    private var hasIntroduced = false
    /** Work has started at least once. Until then the header hides the workout progress bar (IM-02). */
    var hasActivated = false
        private set
    /** This view model already opened its first screen, so a re-applied workout (server refresh) is not another entry. */
    private var hasEntered = false
    /** A preparation cue that couldn't be spoken because the session was paused; it plays on Resume. */
    private var deferredPrepEvent: SessionCueEvent? = null

    // MARK: Coaching lines

    private val introductions = CoachLines.Rotation()
    private val starts = CoachLines.Rotation()
    private val encouragement = CoachLines.Rotation()
    private val recovery = CoachLines.Rotation()
    private val completions = CoachLines.Rotation()
    /** "When you finish, tap Log Set" is said on the first two rep sets. */
    private var logRemindersGiven = 0
    private val reminders = CoachLines.Rotation()
    /** Movement id → a short library tip; "" when it has none. */
    private val formTips = mutableMapOf<String, String>()
    private val formTipsGiven = mutableSetOf<String>()
    /** Fetches technique tips. Set by [loadData]; null in tests / previews. */
    var formTipLoader: (suspend (String) -> String?)? = null

    /** Play a cue for something happening now. Nothing sounds while paused, and nothing is caught up on Resume (IM-10). */
    private fun cue(event: SessionCueEvent) { if (!isVideoPaused) AudioCueService.play(event) }

    private fun startLine(): String = finalPush() ?: starts.next(CoachLines.starts(coachTone, isRepBased))

    private val isRepBased: Boolean get() = timedSetSeconds(workoutTask, currentIteration) == null
    private val coachTone: CoachLines.Tone get() = CoachLines.Tone.of(workoutTask.phaseName)

    /**
     * A line for the last set of an exercise or the last round of a superset / circuit; null anywhere
     * else, and in calm phases.
     */
    private fun finalPush(): String? {
        if (coachTone == CoachLines.Tone.CALM) return null
        currentGroupRange()?.let { range ->
            val rounds = engine.groupRounds(range)
            return if (rounds > 1 && currentRound == rounds && position == range.first) starts.next(CoachLines.finalRound) else null
        }
        return if (workoutTask.sets > 1 && currentSet == workoutTask.sets) starts.next(CoachLines.finalSet) else null
    }

    // Rest / prep countdown (wall-clock anchored)
    private var restSecondsRemaining = 0
    private var restTotalSeconds = 0
    private var restEndMs: Long? = null
    private var restPausedRemainingMs: Long? = null
    private var restRunning = false
    var rest by mutableStateOf("00:00")
        private set

    // Set timer
    var setTimerSeconds by mutableIntStateOf(0)
        private set
    var setTimerElapsedSeconds = 0
        private set
    private var setRunning = false
    private var setAnchorMs: Long? = null
    private var setAccumulatedMs: Long = 0
    private var timedSetKey = ""
    private var lastSeenGroupId = ""
    private var tickerJob: Job? = null

    private val engine: SessionTransitionEngine get() = SessionTransitionEngine(workoutTasks)
    private val cursor: Cursor get() = Cursor(position, currentSet, currentRound, currentSide)

    // MARK: Unilateral sides (Unilateral Exercise PRD UE-08)

    /** The left half the cursor moved to, pinned to the set it belongs to; any other cursor move falls back to the right side. */
    private var leftSideKey: String? = null
    private val sideKey: String get() = "$position#$currentSet#$currentRound"

    /** Which half of a sequential set is on screen; null for ordinary work. */
    val currentSide: ExerciseSide?
        get() {
            if (!workoutTask.isMovement || !workoutTask.isSequential || workoutTask.isInterval) return null
            return if (leftSideKey == sideKey) ExerciseSide.LEFT else ExerciseSide.RIGHT
        }

    /** "Right side" / "Left side" for the work screen. */
    val currentSideLabel: String?
        get() {
            if (intervalRunner != null) return intervalSideLabel
            return currentSide?.let { if (it == ExerciseSide.RIGHT) "Right side" else "Left side" }
        }

    /** Side of the sequential member in the running interval block. */
    var intervalSideLabel: String? = null
        private set

    /** UE-04.3..04.6: side cues inside Tabata / HIIT / EMOM / AMRAP — never extends the work interval. */
    private fun cueIntervalSides(event: IntervalRunner.Event, runner: IntervalRunner) {
        val member = runner.currentExercise ?: run { intervalSideLabel = null; return }
        val mode = runner.intervalMode
        when (event) {
            IntervalRunner.Event.TransitionToWork -> {
                val occ = IntervalSideCue.occurrence(
                    runner.currentExerciseIndex, runner.currentSet, runner.currentRound,
                    runner.sequenceOrder
                ) { runner.memberIndex(it) }
                // The coach names the side as part of the work start.
                intervalSideLabel = IntervalSideCue.workStart(member, mode, occ)?.label
            }
            is IntervalRunner.Event.Tick -> {
                if (runner.phase == IntervalPhase.WORK &&
                    IntervalSideCue.isMidpoint(member, mode, event.remaining, runner.phaseDuration)
                ) {
                    intervalSideLabel = "Left side"
                    cue(SessionCueEvent.SideCue(UnilateralCopy.Cue.SWITCH_TO_LEFT, switching = true))
                }
            }
            IntervalRunner.Event.TransitionToRest, IntervalRunner.Event.TransitionToBetweenSetsRest,
            IntervalRunner.Event.BlockComplete -> intervalSideLabel = null
            else -> Unit
        }
    }
    val currentSetNumber: Int get() = currentSet
    private val currentIteration: Int get() = if (workoutTask.groupId.isEmpty()) currentSet else currentRound
    val setTimerText: String get() = formatRestTime(setTimerSeconds)
    val setTimerTargetSeconds: Int? get() = timedSetSeconds(workoutTask, currentIteration)
    val setTimerCountsDown: Boolean get() = setTimerTargetSeconds != null
    val isVideoAudioEnabled: Boolean get() = SessionSettings.sessionVideoAudioEnabled
    val isVideoMuted: Boolean get() = isMuted || !isVideoAudioEnabled

    fun setVideoAudioEnabled(enabled: Boolean) { SessionSettings.sessionVideoAudioEnabled = enabled; bump() }
    fun setMasterMuted(muted: Boolean) {
        isMuted = muted
        AudioCueService.isMasterMuted = muted
        if (muted) AudioCueService.silenceVoice()
    }

    // MARK: - Derived display

    val preparationPrescription: String? get() = SessionPrescription.line(workoutTask, currentGroupRange()?.let { engine.groupRounds(it) })
    val preparationBlock: PreparationBlockSummary? get() = if (isPreparing && workoutTasks.isNotEmpty()) SessionPrescription.block(workoutTasks, position) else null
    val countdownSecondsRemaining: Int get() = maxOf(restSecondsRemaining, 0)
    val countdownTotalSeconds: Int get() = maxOf(restTotalSeconds, 0)
    private val restUpNextIndex: Int? get() = if (isPreparing) null else upNext?.taskId?.let { id -> workoutTasks.indexOfFirst { it.id == id }.takeIf { it >= 0 } }
    val restUpNextStructureLabel: String?
        get() {
            val idx = restUpNextIndex ?: return null
            if (!workoutTasks[idx].isMovement) return null
            return SessionPrescription.block(workoutTasks, idx)?.title
        }
    val restUpNextPrescription: String?
        get() {
            val idx = restUpNextIndex ?: return null
            val task = workoutTasks[idx]
            // Mid-exercise and mid-block rests show the single set / round about to happen.
            return if (activeRestKind != null) SessionPrescription.workTarget(task, restTargetIteration, onSide = activeRestKind == RestKind.BETWEEN_SIDES)
            else SessionPrescription.line(task, engine.groupRange(idx)?.let { engine.groupRounds(it) })
        }
    /** The set / round the rest counts down toward. */
    private val restTargetIteration: Int
        get() {
            val target = afterRest?.targetCursor ?: return 1
            val task = workoutTasks.getOrNull(target.position) ?: return 1
            return if (task.groupId.isEmpty()) target.set else target.round
        }
    /** The upcoming set's programmed load; null when none was programmed. */
    val restUpNextWeight: String? get() = restUpNextIndex?.let { SessionPrescription.programmedWeight(workoutTasks[it], restTargetIteration) }
    /** "Set 2 of 3" / "Round 2 of 4 · Left side" for what comes next. */
    val restUpNextPosition: String?
        get() {
            val target = afterRest?.targetCursor ?: return null
            val task = workoutTasks.getOrNull(target.position) ?: return null
            val side = if (task.isSequential) (if (target.side == ExerciseSide.LEFT) "Left side" else "Right side") else null
            val range = engine.groupRange(target.position)
            val place = when {
                task.isInterval -> null
                range != null -> "Round ${target.round} of ${engine.groupRounds(range)}"
                else -> if (task.sets > 1) "Set ${target.set} of ${task.sets}" else null
            }
            return listOfNotNull(place, side).joinToString(" · ").ifEmpty { null }
        }
    /** "Exercise 2 of 3" inside the superset / circuit coming up; null for a loose exercise. */
    val restUpNextMemberText: String?
        get() {
            val target = afterRest?.targetCursor?.position ?: return null
            if (workoutTasks.getOrNull(target)?.isInterval != false) return null
            val members = (engine.groupRange(target) ?: return null).filter { workoutTasks[it].isMovement }
            val index = members.indexOf(target)
            return if (members.size > 1 && index >= 0) "Exercise ${index + 1} of ${members.size}" else null
        }
    /** The exercise whose video plays behind a rest: the one coming up. */
    val restVideoTask: WorkoutTask?
        get() {
            if (!isRest || isPreparing) return null
            return firstMovement(afterRest?.targetCursor?.position ?: (position + 1))
        }
    val restUpNextNote: String? get() = restUpNextIndex?.let { workoutTasks[it].instructions }
    val restPhaseChange: PhaseChange?
        get() {
            if (isPreparing || !workoutTask.isRest || workoutTasks.isEmpty() || !engine.endsOnRestBlock(position)) return null
            val target = engine.afterItem(position).targetCursor ?: return null
            return engine.phaseChange(position, target.position)
        }
    val phaseLabelText: String? get() = if (workoutTasks.isEmpty()) null else engine.phaseLabel(position)
    val exerciseCount: Int get() = workoutTasks.count { it.isMovement }
    val completionPercent: Int get() = session.completionPercent
    val incompleteExerciseCount: Int get() = session.unresolvedTaskIds.size
    val finishConfirmationMessage: String get() = SessionFinishRule.message(incompleteExerciseCount)
    val currentSetState: SetState get() = session.setState(workoutTask.id, currentIteration)
    val currentSetIsLogged: Boolean get() = actualSetLogs[workoutTask.id]?.get(currentIteration) != null
    val hasSessionOnlyEdits: Boolean get() = !session.overrides.isEmpty
    /**
     * Swap is offered for interval movements too (FTNSSLNK-515): only the movement fields change,
     * so the block's work / rest / rounds structure is kept, and a live runner is rebuilt in place.
     */
    val canSwapCurrentMovement: Boolean get() = SessionWorkoutEditor.canSwap(swapTargetTask)
    val canRemoveCurrentExercise: Boolean get() = SessionWorkoutEditor.canRemove(workoutTask)
    /** Rep- and time-based loose movements alike (FTNSSLNK-512); [currentUsesDuration] picks the sheet. */
    val canEditCurrentSets: Boolean get() = SessionWorkoutEditor.canEditSets(workoutTask)
    /** True when the current exercise is time-based — the menu opens the duration editor. */
    val currentUsesDuration: Boolean get() = workoutTask.usesDuration
    /** "Edit Sets & Time" / "Edit Sets & Reps" for the current exercise. */
    val editCurrentSetsTitle: String get() = SessionWorkoutEditor.editSetsTitle(workoutTask)

    /**
     * The movement a swap replaces: inside a live interval block, the member on screen (the runner
     * rotates through the group while the cursor stays on the lead); otherwise the current task.
     */
    val swapTargetTask: WorkoutTask
        get() {
            val runner = intervalRunner
            if (runner != null && runner.phase != IntervalPhase.DONE) {
                val member = runner.currentExercise
                if (member != null) workoutTasks.firstOrNull { it.id == member.id }?.let { return it }
            }
            return workoutTask
        }

    /**
     * Whether the info strip's ⋯ menu has anything to show — it is hidden otherwise, so it never
     * opens empty (FTNSSLNK-515).
     */
    val hasEditMenuItems: Boolean
        get() {
            if (!isWorkoutEditable) return true
            if (!workoutTask.isMovement) return false
            return canSwapCurrentMovement || canEditCurrentSets || canRemoveCurrentExercise
        }

    val summaryStats: WorkoutSummaryStats
        get() = WorkoutSummaryStats.build(
            workoutTasks, actualSetLogs, session.progress, session.requiredIterations,
            completedElapsedSeconds ?: secondsElapsed,
            session.totalDistance(DistanceUnit.current)?.let { DistanceValue(it, DistanceUnit.current) }
        )

    // MARK: - Up Next

    val upNext: UpNextDescriptor?
        get() {
            val runner = intervalRunner
            if (runner != null && runner.phase != IntervalPhase.DONE) {
                val next = runner.nextExercise
                val slot = runner.nextSlot
                if (next != null && slot != null && runner.emomPlan != null) {
                    // EMOM REST card (§7.3): "Push-ups · 10 reps" / "Round 3 / 20".
                    return descriptor(next, UpNextDescriptor.Kind.NextExercise, prescription = EmomMath.displayTarget(next),
                        detail = "Round ${slot.second} / ${runner.roundsTotal}", startsIn = null)
                }
                if (next != null && slot != null) {
                    val detail = if (runner.intervalMode != IntervalMode.AMRAP) {
                        if (runner.setsTotal > 1) "Cycle ${slot.first} · Round ${slot.second} of ${runner.roundsTotal}" else "Round ${slot.second} of ${runner.roundsTotal}"
                    } else if (runner.setsTotal > 1) "Cycle ${slot.first} of ${runner.setsTotal}" else null
                    val seconds = if (runner.intervalMode == IntervalMode.AMRAP) runner.plan.windowSeconds else runner.plan.workSeconds
                    return descriptor(next, UpNextDescriptor.Kind.Interval("Work", seconds), detail = detail, startsIn = null)
                }
                val after = currentGroupRange()?.let { it.last + 1 } ?: (position + 1)
                val task = firstMovement(after) ?: return null
                return descriptor(task, UpNextDescriptor.Kind.NextExercise, prescription = compactPrescription(task), startsIn = null)
            }
            if (isPreparing) return descriptor(workoutTask, UpNextDescriptor.Kind.NextExercise, prescription = compactPrescription(workoutTask), startsIn = restSecondsRemaining)
            val deferred = afterRest
            val target = deferred?.targetCursor
            if (deferred != null && target != null) {
                val task = firstMovement(target.position)
                if (task != null) when (activeRestKind) {
                    RestKind.BETWEEN_SIDES -> return descriptor(task, UpNextDescriptor.Kind.NextSet(target.set, maxOf(workoutTask.sets, 1)), detail = "Left side", startsIn = restSecondsRemaining)
                    RestKind.BETWEEN_SETS -> return descriptor(task, UpNextDescriptor.Kind.NextSet(target.set, workoutTask.sets), detail = "Set ${target.set} of ${workoutTask.sets}", startsIn = restSecondsRemaining)
                    RestKind.BETWEEN_MEMBERS -> return descriptor(task, UpNextDescriptor.Kind.NextMember(engine.memberLabel(task.order) ?: ""), prescription = SessionPrescription.unit(task), startsIn = restSecondsRemaining)
                    RestKind.BETWEEN_ROUNDS -> {
                        val range = engine.groupRange(target.position)
                        if (target.round > 1 && range != null) {
                            val rounds = engine.groupRounds(range)
                            return descriptor(task, UpNextDescriptor.Kind.NextRound(target.round, rounds, engine.memberLabel(task.order)), detail = "Round ${target.round} of $rounds", startsIn = restSecondsRemaining)
                        }
                        return descriptor(task, UpNextDescriptor.Kind.NextExercise, prescription = compactPrescription(task), startsIn = restSecondsRemaining)
                    }
                    null -> Unit
                }
            }
            nextRoundLead()?.let { (task, round, rounds) ->
                return descriptor(task, UpNextDescriptor.Kind.NextRound(round, rounds, engine.memberLabel(task.order)), detail = "Round $round of $rounds", startsIn = if (workoutTask.isRest) restSecondsRemaining else null)
            }
            val range = currentGroupRange()
            if (range != null && !workoutTask.isInterval) {
                val member = firstMovement(position + 1)
                if (member != null && member.order in range) {
                    return descriptor(member, UpNextDescriptor.Kind.NextMember(engine.memberLabel(member.order) ?: ""), prescription = SessionPrescription.unit(member), startsIn = if (workoutTask.isRest) restSecondsRemaining else null)
                }
            }
            val task = firstMovement(position + 1) ?: return null
            return descriptor(task, UpNextDescriptor.Kind.NextExercise, prescription = compactPrescription(task), startsIn = if (workoutTask.isRest) restSecondsRemaining else null)
        }

    private fun nextRoundLead(): Triple<WorkoutTask, Int, Int>? {
        val range = currentGroupRange() ?: return null
        if (workoutTask.isInterval || position != range.last) return null
        val lead = workoutTasks[range.first]
        val rounds = maxOf(lead.rounds ?: lead.totalRounds, 1)
        if (currentRound >= rounds) return null
        val first = firstMovement(range.first) ?: return null
        if (first.order !in range) return null
        return Triple(first, currentRound + 1, rounds)
    }

    private fun descriptor(task: WorkoutTask, kind: UpNextDescriptor.Kind, prescription: String? = null, detail: String? = null, startsIn: Int?): UpNextDescriptor? {
        if (task.name.isEmpty()) return null
        return UpNextDescriptor(task.id, task.name, task.movementThumbnailId ?: task.movementImageId, prescription, kind, detail, startsIn)
    }

    private fun compactPrescription(task: WorkoutTask): String? = SessionPrescription.compact(task, engine.groupRange(task.order)?.let { engine.groupRounds(it) })
    val nextMovementMediaId: String? get() = upNext?.mediaId
    private fun firstMovement(index: Int): WorkoutTask? = if (index < 0) null else workoutTasks.drop(index).firstOrNull { it.isMovement }

    val logSetCTALabel: String
        get() {
            val label = if (workoutTask.groupId.isEmpty()) "Set" else "Round"
            val logged = actualSetLogs[workoutTask.id]?.get(currentIteration) ?: return "Log $label $currentIteration"
            val weight = logged.weightKg ?: 0.0
            val weightStr = "${WeightUnit.displayNumber(fromLbs = weight)} ${WeightUnit.current.label}"
            if (workoutTask.usesDuration) {
                val dur = formatDuration(logged.durationSeconds ?: 0)
                return if (weight > 0) "$label ${logged.setNumber} · $weightStr × $dur" else "$label ${logged.setNumber} · $dur"
            }
            return "$label ${logged.setNumber} · $weightStr × ${logged.reps}"
        }

    /** The active set's target without its load, and the load on its own line, for the expanded panel. */
    val currentWorkTarget: String? get() = SessionPrescription.workTarget(workoutTask, currentIteration, onSide = currentSide != null)
    val currentProgrammedWeight: String? get() = SessionPrescription.programmedWeight(workoutTask, currentIteration)
    val currentTargetText: String? get() = SessionPrescription.target(workoutTask, currentIteration)
    val workoutProgressText: String
        get() {
            val total = exerciseCount
            if (total <= 0 || workoutTasks.isEmpty()) return ""
            val done = (0..minOf(position, workoutTasks.size - 1)).count { workoutTasks[it].isMovement }
            return "Exercise ${maxOf(done, 1)} of $total"
        }
    val exerciseProgressText: String?
        get() {
            intervalRunner?.let { r ->
                val total = maxOf(1, r.setsTotal)
                if (total <= 1) return intervalSideLabel
                return listOfNotNull("Cycle ${maxOf(1, r.currentSet)} of $total", intervalSideLabel).joinToString(" · ")
            }
            if (!workoutTask.isMovement) return null
            if (workoutTask.groupId.isNotEmpty()) {
                return listOfNotNull("Round $currentRound of ${maxOf(workoutTask.rounds ?: workoutTask.totalRounds, 1)}", currentSideLabel).joinToString(" · ")
            }
            val total = maxOf(workoutTask.sets, 1)
            if (total <= 1) return currentSideLabel
            return listOfNotNull("Set $currentSet of $total", currentSideLabel).joinToString(" · ")
        }
    val restBackgroundMediaId: String?
        get() = when {
            isSetRest -> workoutTask.movementThumbnailId ?: workoutTask.movementImageId
            workoutTask.isRest && workoutTask.restType == RestType.ACTIVE_RECOVERY -> workoutTask.restMovementThumbnailId
            else -> nextMovementMediaId
        }

    val workoutRemainingSeconds: Int
        get() {
            if (workoutTasks.isEmpty() || position >= workoutTasks.size) return 0
            var current = 0
            var tailFrom = position + 1
            val runner = intervalRunner
            val range = currentGroupRange()
            if (runner != null && runner.phase != IntervalPhase.DONE) {
                current = runner.blockRemainingSeconds + (if (runner.phase == IntervalPhase.PREPARE) runner.secondsRemaining else 0)
                tailFrom = range?.let { it.last + 1 } ?: (position + 1)
            } else if (isPreparing) {
                current = restSecondsRemaining + WorkoutDurationEstimator.plannedSeconds(listOf(workoutTask))
            } else if (range != null) {
                val lead = workoutTasks[range.first]
                val rounds = maxOf(lead.rounds ?: lead.totalRounds, 1)
                val block = WorkoutDurationEstimator.plannedSeconds(range.map { workoutTasks[it] })
                val roundsLeft = maxOf(0, rounds - currentRound + (if (isRoundRest) 0 else 1))
                current = block * roundsLeft / rounds + (if (isRoundRest) restSecondsRemaining else 0)
                tailFrom = range.last + 1
            } else if (workoutTask.isRest) {
                current = restSecondsRemaining
            } else if (workoutTask.isMovement) {
                val sets = maxOf(workoutTask.sets, 1)
                val task = WorkoutDurationEstimator.plannedSeconds(listOf(workoutTask))
                val setsLeft = maxOf(0, sets - currentSet + (if (isSetRest) 0 else 1))
                current = task * setsLeft / sets + (if (isSetRest) restSecondsRemaining else 0)
            }
            return maxOf(0, current + WorkoutDurationEstimator.plannedSeconds(workoutTasks, tailFrom))
        }
    val workoutRemainingText: String get() = IntervalMath.formatTime(workoutRemainingSeconds)

    /** The demo video stops only for a pause. Preparation and recovery play the upcoming exercise. */
    val shouldHoldVideo: Boolean get() = isVideoPaused

    // MARK: - Progress and panel

    /** The workout progress bar under the timer: hidden until work has started once. */
    val showsProgress: Boolean get() = hasActivated

    /**
     * The exercise panel shrinks to its essentials after ten seconds of work so the video has the
     * screen. Opened by hand, it stays open for the rest of that set.
     */
    var isPanelCollapsed by mutableStateOf(false)
        private set
    private var panelStaysOpen = false

    fun togglePanel() {
        isPanelCollapsed = !isPanelCollapsed
        panelStaysOpen = !isPanelCollapsed
    }

    private fun expandPanel() {
        isPanelCollapsed = false
        panelStaysOpen = false
    }

    private fun collapsePanelIfDue(workedSeconds: Int) {
        if (workedSeconds < panelCollapseSeconds || panelStaysOpen || isPanelCollapsed || isLoggerOpen || isVideoPaused || isAwaitingSetConfirmation) return
        isPanelCollapsed = true
    }

    // MARK: - Logging protection (IM-05 / IM-06 controlling amendment)
    //
    // Opening the logger never pauses or ends work, and nothing may move on underneath it: a clock
    // that runs out waits at 0:00 until the logger closes, then the session moves on exactly once.

    /** The logging screen opened for a set other than the one under the cursor. */
    data class ReviewLogTarget(
        val task: WorkoutTask,
        val setNumber: Int,
        /** Done opens the next exercise waiting to be logged. */
        val continues: Boolean = false,
        /** Only these sets are shown (occurrences actually performed). */
        val sets: List<Int>? = null
    )

    private var logSheetShown by mutableStateOf(false)
    private var reviewTargetShown by mutableStateOf<ReviewLogTarget?>(null)
    var showLogSheet: Boolean
        get() = logSheetShown
        set(value) { val was = isLoggerOpen; logSheetShown = value; loggerVisibilityChanged(was) }
    /** Review Sets, pending logs during a rest, Log Metrics. */
    var reviewLogTarget: ReviewLogTarget?
        get() = reviewTargetShown
        set(value) { val was = isLoggerOpen; reviewTargetShown = value; loggerVisibilityChanged(was) }
    val isLoggerOpen: Boolean get() = logSheetShown || reviewTargetShown != null
    /** Done was tapped in the logger that is closing. */
    private var loggerDone = false
    /** A guided timed set ran out unlogged: the timer stays at 0:00 until the user logs the set or taps Next. */
    var isAwaitingSetConfirmation by mutableStateOf(false)
        private set
    /** The set timer / the rest clock ran out while the logger was open. */
    private var isSetHeldAtZero = false
    private var isRestHeldAtZero = false
    /** The set under the cursor already had an outcome when the user got to it (Previous): logging it is an edit, not progress. */
    private var setWasDoneOnArrival = false

    private fun loggerVisibilityChanged(wasOpen: Boolean) {
        if (wasOpen == isLoggerOpen) return
        if (isLoggerOpen) {
            loggerDone = false
            intervalRunner?.holdsAtZero = true
            return
        }
        val done = loggerDone
        loggerDone = false
        intervalRunner?.holdsAtZero = false
        bump()
        if (done) cue(SessionCueEvent.Confirmed)
        if (isRestHeldAtZero) {
            if (!isVideoPaused) getNext()
            return
        }
        if (isSetHeldAtZero) {
            isSetHeldAtZero = false
            resolveTimedSetExpiry()
            return
        }
        if (!currentSetIsConfirmed || isPreparing || isRest || intervalRunner != null || blockCompletion != null) return
        if (isAwaitingSetConfirmation) getNext()
        else if (done && !setWasDoneOnArrival && setTimerTargetSeconds == null) getNext()
    }

    /** Done in the logger. Returns true when the logger should stay up and show the next exercise waiting to be logged. */
    fun loggerDoneTapped(): Boolean {
        loggerDone = true
        if (showLogSheet) saveCurrentSet()
        val current = reviewLogTarget?.takeIf { it.continues } ?: return false
        val next = nextLogTarget(current) ?: return false
        AudioCueService.play(SessionCueEvent.Confirmed)
        reviewLogTarget = next
        return true
    }

    /**
     * Done on the active set finishes it. Numbers are written only when the user entered some; an
     * untouched target is not a result.
     */
    private fun saveCurrentSet() {
        val task = workoutTask
        if (!task.isMovement || isPreparing || isRest || currentSide == ExerciseSide.RIGHT || currentSetIsConfirmed) return
        if (!task.isSequential && session.progress.isUserModified(task.id, currentIteration)) session.toggleSetCompletion(task, currentIteration)
        else markCurrentSetCompleted()
    }

    private val currentSetIsConfirmed: Boolean get() = workoutTask.isMovement && session.isSetCompleted(workoutTask.id, currentIteration)

    /** The line above Done: what saving will actually do next. Null when saving moves nothing. */
    val logHelperText: String?
        get() {
            reviewLogTarget?.let { target ->
                if (!target.continues) return null
                nextLogTarget(target)?.let { return "Save your set and log ${it.task.name}." }
                return if (blockCompletion == null && isRest) "Save your set and return to rest." else null
            }
            if (!showLogSheet || isRest || isPreparing || setWasDoneOnArrival || currentSide == ExerciseSide.RIGHT) return null
            if (setTimerTargetSeconds != null && !isAwaitingSetConfirmation && !isSetHeldAtZero) return null
            return when (val next = skippingResolved(engine.next(cursor))) {
                is Transition.NextSet -> "Save your set and begin Set ${next.cursor.set} of ${maxOf(workoutTask.sets, 1)}"
                is Transition.Step -> "Save your set and begin ${workoutTasks[next.cursor.position].name}"
                is Transition.Rest -> "Save your set and begin your ${restPhrase(next.seconds)} rest"
                is Transition.RestBlock -> "Save your set and begin your ${restPhrase(workoutTasks[next.cursor.position].restSeconds)} rest"
                is Transition.Prepare ->
                    if (next.cursor.round > 1 && workoutTasks[next.cursor.position].groupId == workoutTask.groupId) "Save your set and prepare for Round ${next.cursor.round}"
                    else "Save your set and prepare for the next exercise"
                Transition.WorkoutComplete -> "Save your set and finish your workout"
            }
        }

    private fun restPhrase(seconds: Int): String = if (seconds >= 120 && seconds % 60 == 0) "${seconds / 60}-minute" else "$seconds-second"

    // MARK: Pending logs during a group rest (IM-07.7 / IM-07.8)

    /** Sets of this round finished without logging, in the order they were done. Skipped work is never pending. */
    val pendingRestLogs: List<ReviewLogTarget>
        get() {
            if (activeRestKind != RestKind.BETWEEN_MEMBERS && activeRestKind != RestKind.BETWEEN_ROUNDS) return emptyList()
            val range = currentGroupRange() ?: return emptyList()
            if (workoutTasks[range.first].isInterval) return emptyList()
            return range.filter { it <= position && workoutTasks[it].isMovement }.map { workoutTasks[it] }
                .filter { session.isSetCompleted(it.id, currentRound) && !session.isSetLogged(it.id, currentRound) }
                .map { ReviewLogTarget(it, currentRound, continues = true) }
        }

    /** Open the first set still waiting; Done goes on to the next. */
    fun logPendingRestSets() { reviewLogTarget = pendingRestLogs.firstOrNull() }

    /** Log Metrics on the interval completion screen: each performed exercise once, with only the performed occurrences. */
    fun logBlockMetrics() { reviewLogTarget = blockCompletion?.performed?.firstOrNull() }

    private fun nextLogTarget(current: ReviewLogTarget): ReviewLogTarget? {
        blockCompletion?.performed?.let { performed ->
            val i = performed.indexOfFirst { it.task.id == current.task.id }
            return if (i < 0) null else performed.getOrNull(i + 1)
        }
        return pendingRestLogs.firstOrNull { it.task.order > current.task.order }
    }

    // MARK: - Load

    fun loadData(workoutId: String, programId: String? = null) {
        this.workoutId = workoutId.lowercase(Locale.US)
        val cached = DatabaseManager.workout(workoutId)
        if (cached == null) { workoutNotFound = true; return }
        session.begin(workoutId, programId)
        session.recordMode(SessionMode.INTERACTIVE)
        prepCuePlayer = { event, done -> AudioCueService.play(event, done) }
        formTipLoader = ::libraryTip
        applyDetail(cached)
        startTicker()
        refreshFromServerIfNeeded(workoutId, cached)
    }

    fun refreshFromServerIfNeeded(workoutId: String, cached: Workout) {
        if (!SessionWorkoutRefresh.shouldRefresh(workoutId, cached, session)) return
        isLoadingWorkout = true
        viewModelScope.launch {
            try {
                val refreshed = SessionWorkoutRefresh.refresh(workoutId, cached, session) ?: return@launch
                applyDetail(refreshed)
            } finally {
                isLoadingWorkout = false
            }
        }
    }

    fun applyDetail(workout: Workout) {
        val detail = workout.hydrateGroupRounds()
        workoutName = detail.name
        phaseOptions = detail.phases.map { PhaseOption.from(it) }
        isWorkoutEditable = SessionWorkoutEditor.isEditable(detail)
        workoutTasks = session.overrides.apply(detail.allTasks).mapIndexed { i, t -> t.copy(order = i) }
        session.registerTasks(workoutTasks)
        lastSeenGroupId = ""
        if (workoutTasks.isEmpty()) return
        val progress = session.progress
        if (progress.isEmpty) {
            val index = session.currentIndex?.takeIf { it in workoutTasks.indices } ?: 0
            val task = workoutTasks[index]
            val saved = session.currentRound
            val round = if (task.groupId.isNotEmpty() && !task.isInterval && saved != null && saved > 1)
                minOf(saved, maxOf(task.rounds ?: task.totalRounds, 1)) else 1
            enter(Cursor(index, 1, round))
            return
        }
        // Master Workout PRD §32.3: resume in the block the user was on (its first upcoming entry —
        // the block start when nothing in it was confirmed), else the first upcoming entry; with nothing
        // upcoming, an exercise left incomplete, else the completion screen.
        val c = progress.resumeCursor(workoutTasks, session.requiredIterations, session.focusTaskId)
            ?: progress.continueCursor(workoutTasks, session.requiredIterations)
        if (c != null) enter(c) else completeWorkout()
    }

    // MARK: - Entry and restoration (IM-14)

    /**
     * First render after choosing where to open. The first entry of a session introduces itself and
     * prepares. Every later one — back from the playlist, or relaunched after a crash — comes back
     * paused exactly where the guided session stopped, with the time it had left and no second
     * introduction. When the playlist moved past that point, it opens paused on the next set to do.
     */
    private fun enter(c: Cursor) {
        val checkpoint = if (hasEntered) null else InteractiveCheckpointStore.load(sessionId)
        hasEntered = true
        if (checkpoint == null) {
            // A re-applied workout keeps the block parked on the session.
            land(c, preparing = preparesOnEntry(c), phaseChange = null)
            return
        }
        hasIntroduced = true
        hasActivated = checkpoint.activated
        isVideoPaused = true
        if (!restore(checkpoint, c)) {
            session.intervalSnapshot = null
            land(c, preparing = preparesOnEntry(c), phaseChange = null)
        }
        saveCheckpoint()
        bump()
    }

    private fun preparesOnEntry(c: Cursor): Boolean {
        val task = workoutTasks[c.position]
        return (task.isMovement || engine.groupRange(c.position) != null) && !task.isRest
    }

    /** Put the session back on [checkpoint]; false when the workout or the recorded sets have moved on since. */
    private fun restore(checkpoint: InteractiveCheckpoint, c: Cursor): Boolean {
        val index = workoutTasks.indexOfFirst { it.id == checkpoint.taskId }
        if (index < 0) return false
        val saved = Cursor(index, checkpoint.set, checkpoint.round, if (checkpoint.isLeftSide) ExerciseSide.LEFT else null)
        val isHere = index == c.position && checkpoint.set == c.set && checkpoint.round == c.round
        fun place() {
            position = index
            currentSet = checkpoint.set
            currentRound = checkpoint.round
            workoutTask = workoutTasks[index]
            if (checkpoint.isLeftSide) leftSideKey = sideKey
        }
        when (checkpoint.stage) {
            InteractiveCheckpoint.Stage.PREPARING -> {
                if (!isHere) return false
                land(saved, preparing = true, phaseChange = null)
                if (!isPreparing) return true
                showRest(checkpoint.remainingMs, checkpoint.total)
                // The announcement was already made before the switch.
                if (checkpoint.remainingMs < preparationSeconds * 1000L) deferredPrepEvent = null
                return true
            }
            InteractiveCheckpoint.Stage.BLOCK -> {
                val snapshot = checkpoint.interval ?: return false
                val range = engine.groupRange(index) ?: return false
                if (c.position !in range) return false
                place()
                session.intervalSnapshot = snapshot
                updateUI(resetRoundOnGroupChange = false)
                return intervalRunner != null
            }
            InteractiveCheckpoint.Stage.RESTING -> {
                place()
                val next = skippingResolved(engine.next(saved))
                val target = next.targetCursor
                if (next is Transition.Rest && target != null && target.position == c.position && target.set == c.set && target.round == c.round) {
                    activeRestKind = next.kind
                    afterRest = next.then
                    isRest = true
                    showRest(checkpoint.remainingMs, checkpoint.total)
                    return true
                }
                if (!isHere || !workoutTask.isRest) return false
                updateUI(resetRoundOnGroupChange = false)
                showRest(checkpoint.remainingMs, checkpoint.total)
                return true
            }
            InteractiveCheckpoint.Stage.WORKING -> {
                if (!isHere) return false
                place()
                updateUI(resetRoundOnGroupChange = false)
                setAccumulatedMs = checkpoint.elapsedMs
                refreshSetTimer((checkpoint.elapsedMs / 1000).toInt())
                isAwaitingSetConfirmation = checkpoint.isAwaitingLog
                return true
            }
        }
    }

    /** Show a paused countdown with [remainingMs] left of [total] seconds. */
    private fun showRest(remainingMs: Long, total: Int) {
        removeRestTimer()
        restTotalSeconds = total
        restSecondsRemaining = IntervalRunner.ceilSeconds(remainingMs)
        rest = formatRestTime(restSecondsRemaining)
        restPausedRemainingMs = remainingMs
    }

    /**
     * Record where the guided session stands. Called at every transition, on pause, when the app goes
     * to the background and on the way out, so a crash or a mode switch loses at most the set in progress.
     */
    fun saveCheckpoint() {
        if (!hasEntered || isWorkoutComplete || blockCompletion != null || position !in workoutTasks.indices) return
        val now = clock()
        val stage: InteractiveCheckpoint.Stage
        var remaining = 0L
        var interval: IntervalRunner.Snapshot? = null
        val runner = intervalRunner
        if (isPreparing || isRest) {
            stage = if (isPreparing) InteractiveCheckpoint.Stage.PREPARING else InteractiveCheckpoint.Stage.RESTING
            remaining = restPausedRemainingMs ?: restEndMs?.let { maxOf(0L, it - now) } ?: (restSecondsRemaining * 1000L)
        } else if (runner != null && runner.phase != IntervalPhase.DONE) {
            stage = InteractiveCheckpoint.Stage.BLOCK
            interval = runner.snapshot().frozen(now)
        } else stage = InteractiveCheckpoint.Stage.WORKING
        InteractiveCheckpointStore.save(
            InteractiveCheckpoint(
                sessionId = sessionId, taskId = workoutTasks[position].id, set = currentSet, round = currentRound,
                isLeftSide = currentSide == ExerciseSide.LEFT, stage = stage,
                elapsedMs = setAccumulatedMs + (setAnchorMs?.let { maxOf(0L, now - it) } ?: 0L),
                isAwaitingLog = isAwaitingSetConfirmation, remainingMs = remaining, total = restTotalSeconds,
                interval = interval, activated = hasActivated
            )
        )
    }

    // MARK: - Navigation

    /** NEXT, and the re-entry point for every countdown that runs out. */
    fun getNext() {
        if (isPreparing) { startWork(); return }
        // The user moves on from a finished block with Continue Workout.
        if (blockCompletion != null) return
        isRestHeldAtZero = false
        removeRestTimer()
        val deferred = afterRest
        if (deferred != null) {
            afterRest = null; activeRestKind = null; isRest = false
            apply(deferred, followsRest = true)
            return
        }
        val runner = intervalRunner
        if (runner != null && runner.phase != IntervalPhase.DONE) {
            AudioCueService.silenceVoice()
            runner.skip()
            bump()
            return
        }
        val transition = engine.next(cursor)
        markCurrentSetCompleted()
        apply(skippingResolved(transition))
    }

    /** Start Now on the preparation screen, and the countdown's own expiry. */
    fun startWork() {
        if (!isPreparing) return
        cancelPrepCueGate()
        AudioCueService.silenceVoice()
        removeRestTimer()
        // Moving around while paused stays paused (IM-13), but Start Now asks for exactly one thing:
        // that the work begins.
        isVideoPaused = false
        hasActivated = true
        isPreparing = false
        pendingPhaseChange = null
        isRest = workoutTask.isRest
        val row = currentIntervalTaskRow()
        if (workoutTask.isInterval && workoutTask.groupId.isNotEmpty() && row != null) {
            // The preparation screen was the block's countdown — no second lead-in (FTNSSLNK-436).
            blockStartsAfterPrep = true
            makeRunner(row, prepareSeconds = 0)
            bump()
            return
        }
        cue(SessionCueEvent.PrepEnded(startLine()))
        syncSetTimer()
        bump()
    }

    /** Apply an engine decision. A pause stays in place: the user resumes when ready (IM-13). */
    private fun apply(transition: Transition, completing: Boolean = false, followsRest: Boolean = false) {
        if (completing) markCurrentSetCompleted()
        isAwaitingSetConfirmation = false
        isSetHeldAtZero = false
        when (transition) {
            is Transition.NextSet -> {
                val c = transition.cursor
                currentSet = c.set
                if (c.side == ExerciseSide.LEFT && c.position == position) {
                    // Right → Left inside the same set (UE-08).
                    currentRound = c.round
                    leftSideKey = sideKey
                    syncSetTimer()
                    cue(SessionCueEvent.SideCue(UnilateralCopy.Cue.SWITCH_TO_LEFT, switching = !followsRest))
                } else {
                    syncSetTimer()
                    // A rest already said what's coming; without one this is the only signal the set changed.
                    cue(
                        if (followsRest) SessionCueEvent.PrepEnded(startLine())
                        else SessionCueEvent.SetAdvanced(c.set, maxOf(workoutTask.sets, 1), spokenCurrentTarget, finalPush())
                    )
                }
            }
            is Transition.Step -> {
                val leavingRestBlock = engine.endsOnRestBlock(position)
                position = transition.cursor.position
                currentSet = transition.cursor.set
                currentRound = transition.cursor.round
                updateUI(resetRoundOnGroupChange = false)
                if (workoutTask.isMovement && intervalRunner == null) {
                    cue(
                        if (leavingRestBlock || followsRest) SessionCueEvent.PrepEnded(startLine())
                        // Straight on to the next exercise of the round.
                        else SessionCueEvent.ExerciseStarted(workoutTask.name, spokenCurrentTarget)
                    )
                }
            }
            is Transition.Rest -> {
                activeRestKind = transition.kind
                afterRest = transition.then
                isRest = true
                stopSetTimer()
                startRestCountdown(transition.seconds)
                if (transition.kind == RestKind.BETWEEN_SIDES) {
                    // Rest Between Sides / Switch-Side Transition (UE-03.1/2).
                    cue(SessionCueEvent.SideCue(CoachLines.sideSwitchAhead, switching = true))
                } else cue(SessionCueEvent.RestStarted(transition.seconds, spokenRestUpNext))
            }
            is Transition.RestBlock -> land(transition.cursor, preparing = false, phaseChange = null)
            is Transition.Prepare -> land(transition.cursor, preparing = true, phaseChange = transition.phaseChange)
            Transition.WorkoutComplete -> requestWorkoutComplete()
        }
        bump()
    }

    /** "10 reps on each side at 85 pounds, starting with your right side" for the set under the cursor. */
    private val spokenCurrentTarget: String?
        get() = listOfNotNull(
            SessionPrescription.spokenTarget(workoutTask, currentIteration, onSide = currentSide == ExerciseSide.LEFT),
            currentSide?.let { if (it == ExerciseSide.RIGHT) STARTING_RIGHT else "left side" }
        ).joinToString(", ").ifEmpty { null }

    /** What the rest leads to, with its target: "Squat. Set 2 of 3. 10 reps at 85 pounds" / "Round 2 of 3. Squat. 10 reps". */
    private val spokenRestUpNext: String?
        get() {
            val target = afterRest?.targetCursor
            val task = target?.let { workoutTasks.getOrNull(it.position) }
            if (target == null || task == null || !task.isMovement || task.isInterval) return SessionCuePhrasing.spokenUpNext(upNext?.title)
            val set = if (activeRestKind == RestKind.BETWEEN_SETS) "Set ${target.set} of ${maxOf(task.sets, target.set)}" else null
            val round = if (activeRestKind == RestKind.BETWEEN_ROUNDS) engine.groupRange(target.position)?.let { "Round ${target.round} of ${engine.groupRounds(it)}" } else null
            val side = if (task.isSequential && activeRestKind != RestKind.BETWEEN_SIDES) STARTING_RIGHT else null
            val goal = listOfNotNull(SessionPrescription.spokenTarget(task, restTargetIteration), side).joinToString(", ")
            return listOfNotNull(round, task.name, set, goal).filter { it.isNotEmpty() }.joinToString(". ")
        }

    /**
     * Step over sets of the current superset / circuit already marked skipped (Skip Exercise takes an
     * exercise out of every later round). A recovery already earned is kept.
     */
    private fun skippingResolved(transition: Transition): Transition {
        val c = transition.targetCursor ?: return transition
        val task = workoutTasks.getOrNull(c.position) ?: return transition
        if (!task.isMovement || task.isInterval || task.groupId.isEmpty() || task.groupId != workoutTask.groupId ||
            session.setState(task.id, c.round) != SetState.SKIPPED
        ) return transition
        val after = skippingResolved(engine.next(c.copy(side = ExerciseSide.LEFT)))
        if (transition is Transition.Rest) return if (after is Transition.Rest) after else Transition.Rest(transition.seconds, transition.kind, after)
        return after
    }

    /**
     * Land the cursor on an item: straight into work (or a Rest task's own countdown), or behind the
     * preparation screen when [preparing] and `preparationSeconds > 0`.
     */
    private fun land(c: Cursor, preparing: Boolean, phaseChange: PhaseChange?) {
        position = c.position; currentSet = c.set; currentRound = c.round
        afterRest = null; activeRestKind = null
        if (preparing && preparationSeconds > 0) {
            isPreparing = true
            pendingPhaseChange = phaseChange
            updateUI(resetRoundOnGroupChange = false)
            stopSetTimer()
            // Show the full countdown but hold it until the voice has finished (FTNSSLNK-422).
            removeRestTimer()
            restEndMs = null
            restSecondsRemaining = preparationSeconds
            restTotalSeconds = preparationSeconds
            rest = formatRestTime(preparationSeconds)
            val event = SessionCueEvent.PrepStarted(
                exercise = workoutTask.name,
                prescription = spokenPreparationTarget,
                phaseChange = phaseChange?.let { PhaseChangeCue(it.completedPhaseName, it.nextPhaseName) },
                structure = if (c.round > 1) spokenRound else preparationBlock?.spoken,
                intro = if (hasIntroduced) null else introductions.next(CoachLines.introductions)
            )
            hasIntroduced = true
            loadFormTip()
            if (isVideoPaused) {
                deferredPrepEvent = event
                restPausedRemainingMs = preparationSeconds * 1000L
            } else playPrepCue(event)
            saveCheckpoint()
        } else {
            isPreparing = false
            pendingPhaseChange = null
            updateUI(resetRoundOnGroupChange = false)
        }
        bump()
    }

    /** "3 sets of 10 reps at 85 pounds, starting with your right side" / "Set 2 of 3. 10 reps". */
    private val spokenPreparationTarget: String?
        get() {
            if (workoutTask.isInterval) return SessionCuePhrasing.spokenPrescription(preparationPrescription)
            val sets = if (currentGroupRange() == null) workoutTask.sets else 1
            val count = if (sets > 1) (if (currentSet > 1) "Set $currentSet of $sets" else "$sets sets") else null
            val goal = spokenCurrentTarget ?: return count
            if (count == null) return goal
            // "3 sets of 10 reps", but "3 sets. Alternate sides for 20 total reps".
            return if (currentSet > 1 || goal.startsWith(SessionPrescription.alternateSides) || goal.startsWith(STARTING_RIGHT)) "$count. $goal"
            else "$count of $goal"
        }

    /** "Round 2 of 3. Bench Press. 10 reps": a later round of a superset or circuit that opens with its own preparation. */
    private val spokenRound: String?
        get() {
            val range = currentGroupRange()?.takeIf { !workoutTask.isInterval } ?: return null
            return listOfNotNull("Round $currentRound of ${engine.groupRounds(range)}", workoutTask.name, spokenCurrentTarget).joinToString(". ")
        }

    private fun playPrepCue(event: SessionCueEvent) {
        val token = UUID.randomUUID().toString()
        prepCueToken = token
        isAwaitingPrepCue = true
        prepCuePlayer(event) { prepCueFinished(token) }
        if (isAwaitingPrepCue && prepCueToken == token) armPrepCueHold(token)
    }

    /** The preparation cue's voice finished (or the hold ran out): start the countdown, unless the screen has moved on. */
    private fun prepCueFinished(token: String) {
        if (token != prepCueToken || !isPreparing) return
        cancelPrepCueGate()
        startRestCountdown(preparationSeconds)
        bump()
    }

    private fun armPrepCueHold(token: String) {
        prepCueHoldJob?.cancel()
        prepCueHoldJob = viewModelScope.launch { delay(prepCueMaxHoldMs); prepCueFinished(token) }
    }

    /** Drop a pending cue gate so a late voice completion can't start a countdown elsewhere. */
    private fun cancelPrepCueGate() {
        deferredPrepEvent = null
        prepCueToken = null
        isAwaitingPrepCue = false
        prepCueHoldJob?.cancel()
        prepCueHoldJob = null
    }

    private fun markCurrentSetCompleted() {
        if (!workoutTask.isMovement || workoutTask.isInterval || intervalRunner != null) return
        // Unilateral Exercise PRD: NEXT completes the half on screen; the logical set completes with its second half (UE-05 / UE-09).
        currentSide?.let { side ->
            session.completeSide(workoutTask, currentIteration, side)
            return
        }
        session.completeSet(workoutTask.id, currentIteration, if (setTimerElapsedSeconds > 0) setTimerElapsedSeconds else null)
    }

    private fun clearTransientState() {
        cancelPrepCueGate()
        AudioCueService.silenceVoice()
        isRestHeldAtZero = false
        isAwaitingSetConfirmation = false
        isSetHeldAtZero = false
        removeRestTimer()
        afterRest = null; activeRestKind = null
        isPreparing = false; pendingPhaseChange = null
        isRest = workoutTask.isRest
    }

    /** Previous has somewhere to go. */
    val canGoPrevious: Boolean
        get() {
            if (isWorkoutComplete || blockCompletion != null) return false
            if (isPreparing) return position > 0
            val runner = intervalRunner
            if (runner != null && runner.phase != IntervalPhase.DONE) return runner.canGoBack || (currentGroupRange()?.first ?: position) > 0
            return afterRest != null || currentSide == ExerciseSide.LEFT || currentSet > 1 || currentRound > 1 || position > 0
        }

    /** PREVIOUS never marks anything complete and never advances. */
    fun getPrevious() {
        if (!canGoPrevious) return
        AudioCueService.silenceVoice()
        isRestHeldAtZero = false
        isAwaitingSetConfirmation = false
        isSetHeldAtZero = false
        stepBack()
        bump()
    }

    private fun stepBack() {
        if (isPreparing) {
            clearTransientState()
            stepBackToPreviousTask()
            return
        }
        removeRestTimer()
        val runner = intervalRunner
        if (runner != null && runner.phase != IntervalPhase.DONE) {
            if (runner.back()) return
            val blockStart = currentGroupRange()?.first ?: position
            if (blockStart <= 0) return
            cancelRunner()
            position = blockStart
            stepBackToPreviousTask()
            return
        }
        if (afterRest != null) {
            val wasRoundRest = isRoundRest
            afterRest = null; activeRestKind = null; isRest = false
            if (wasRoundRest) updateUI(resetRoundOnGroupChange = false) else syncSetTimer()
            return
        }
        // Second side → first side of the same set.
        if (currentSide == ExerciseSide.LEFT) {
            leftSideKey = null
            syncSetTimer()
            return
        }
        val range = currentGroupRange()
        if (range != null) {
            if (position > range.first) { position -= 1; updateUI(resetRoundOnGroupChange = false); return }
            if (currentRound > 1) { currentRound -= 1; position = range.last; updateUI(resetRoundOnGroupChange = false); return }
            currentRound = 1
            stepBackToPreviousTask()
            return
        }
        if (workoutTask.sets > 0 && currentSet > 1) { currentSet -= 1; syncSetTimer(); return }
        currentSet = 1
        stepBackToPreviousTask()
    }

    private fun stepBackToPreviousTask() {
        if (position <= 0) return
        position -= 1
        landAtEndOfCurrentTask()
    }

    private fun landAtEndOfCurrentTask() {
        val range = currentGroupRange()
        if (range == null) {
            val task = workoutTasks[position]
            currentSet = if (task.isMovement) maxOf(task.sets, 1) else 1
            updateUI()
            return
        }
        val lead = workoutTasks[range.first]
        if (lead.isInterval) {
            position = range.first
            currentRound = 1
            updateUI()
            intervalRunner?.jumpToLastRound()
            if (isVideoPaused) intervalRunner?.pause()
            return
        }
        currentRound = maxOf(lead.rounds ?: lead.totalRounds, 1)
        position = range.last
        lastSeenGroupId = lead.groupId
        updateUI(resetRoundOnGroupChange = false)
    }

    private fun currentGroupRange(): IntRange? = engine.groupRange(position)

    /** The Up Next skip affordance: inside an interval block, exactly the work phase the card names. */
    fun getNextExercise() {
        if (blockCompletion != null) return
        val runner = intervalRunner
        if (runner != null) {
            if (runner.phase != IntervalPhase.DONE && runner.jumpToNextWork()) { bump(); return }
            // The block's last recovery: skipping it ends the block.
            getNext()
            return
        }
        clearTransientState()
        val insideGroup = currentGroupRange() != null
        val transition = engine.skipForward(cursor)
        if (transition == Transition.WorkoutComplete && !insideGroup) { syncSetTimer(); bump(); return }
        apply(transition, completing = insideGroup)
    }

    // MARK: - Transport

    val canSkipSet: Boolean
        get() = workoutTask.isMovement && !workoutTask.isInterval && !workoutTask.isRest && intervalRunner == null && activeRestKind == null && !isWorkoutComplete

    /** First side of a rep set: the way on is to the other side. */
    val showsSwitchSides: Boolean
        get() = currentSide == ExerciseSide.RIGHT && !isPreparing && !isRest && !setTimerCountsDown && intervalRunner == null

    /** Which buttons the transport bar shows. */
    sealed class TransportMode {
        object Preparing : TransportMode()
        object Resting : TransportMode()
        object SwitchingSides : TransportMode()
        object Amrap : TransportMode()
        object Interval : TransportMode()
        /** EMOM recovery: Next starts the next round. */
        object IntervalRest : TransportMode()
        /** [detail] is Next's second line. */
        data class Working(val detail: String?) : TransportMode()
    }

    val transportMode: TransportMode
        get() {
            if (isPreparing) return TransportMode.Preparing
            intervalRunner?.let { runner ->
                return when (runner.phase) {
                    IntervalPhase.REST, IntervalPhase.BETWEEN_SETS_REST -> if (runner.emomPlan == null) TransportMode.Resting else TransportMode.IntervalRest
                    else -> if (runner.intervalMode == IntervalMode.AMRAP) TransportMode.Amrap else TransportMode.Interval
                }
            }
            if (isRest) return TransportMode.Resting
            if (showsSwitchSides) return TransportMode.SwitchingSides
            if (!workoutTask.isMovement || currentSetIsLogged || currentSide == ExerciseSide.RIGHT) return TransportMode.Working(null)
            return TransportMode.Working(if (currentGroupRange() == null) "No Log" else "Log Later")
        }

    /** "SET 2 OF 3" / "ROUND 1 OF 4" for the exercise panel. */
    val panelPositionText: String
        get() = currentGroupRange()?.let { "ROUND $currentRound OF ${engine.groupRounds(it)}" } ?: "SET $currentSet OF ${maxOf(workoutTask.sets, 1)}"

    /** The interval block is in one of its recoveries, which take the whole screen like any other rest. */
    val isIntervalRecovery: Boolean
        get() = intervalRunner?.phase.let { it == IntervalPhase.REST || it == IntervalPhase.BETWEEN_SETS_REST }

    // MARK: - Skip (IM-07 / IM-08)

    /** What the Skip menu offers right now, and how far each one reaches. */
    enum class SkipAction(val title: String, /** Skipping one occurrence is immediate; anything wider asks. */ val needsConfirmation: Boolean) {
        SET("Skip Set", false),
        EXERCISE("Skip Exercise", true),
        ROUND("Skip Round", true),
        GROUP("Skip Group", true),
        INTERVAL_ROUND("Skip Round", false),
        AMRAP_EXERCISE("Skip Exercise", false),
        BLOCK("Skip Block", true)
    }

    val skipActions: List<SkipAction>
        get() {
            if (isWorkoutComplete || blockCompletion != null) return emptyList()
            intervalRunner?.let { runner ->
                return when {
                    runner.phase == IntervalPhase.DONE -> emptyList()
                    runner.intervalMode != IntervalMode.AMRAP -> listOf(SkipAction.INTERVAL_ROUND, SkipAction.BLOCK)
                    runner.phase == IntervalPhase.WORK -> listOf(SkipAction.AMRAP_EXERCISE, SkipAction.BLOCK)
                    else -> listOf(SkipAction.BLOCK)
                }
            }
            // On the preparation screen of an interval block.
            if (workoutTask.isInterval) return if (isPreparing) listOf(SkipAction.BLOCK) else emptyList()
            if (!canSkipSet) return emptyList()
            return if (currentGroupRange() == null) listOf(SkipAction.SET, SkipAction.EXERCISE)
            else listOf(SkipAction.SET, SkipAction.EXERCISE, SkipAction.ROUND, SkipAction.GROUP)
        }

    /** A skip waiting for the user's yes, and the state it was asked in ([token]). */
    data class PendingSkip(val action: SkipAction, val message: String, val token: String)
    var pendingSkip by mutableStateOf<PendingSkip?>(null)

    /** Identity of what [action] would skip. When it changes while the question is up, the answer no longer applies. */
    private fun skipToken(action: SkipAction): String = when {
        action == SkipAction.GROUP || action == SkipAction.BLOCK -> workoutTask.groupId
        action == SkipAction.EXERCISE && currentGroupRange() == null -> workoutTask.id
        else -> "${workoutTask.id}#$currentSet#$currentRound#$isPreparing"
    }

    private fun skipMessage(action: SkipAction): String {
        val what = when (action) {
            SkipAction.EXERCISE ->
                if (currentGroupRange() == null) "The remaining sets of ${workoutTask.name} will be marked as skipped."
                else "${workoutTask.name} will be skipped in this round and every round after it."
            SkipAction.ROUND -> "The remaining exercises in Round $currentRound will be marked as skipped."
            SkipAction.GROUP -> "The rest of this group will be marked as skipped."
            else -> "The rest of this block will be marked as skipped."
        }
        return "$what Anything you've already done is kept."
    }

    /** A tap in the Skip menu. */
    fun requestSkip(action: SkipAction) {
        if (action !in skipActions) return
        if (action.needsConfirmation) pendingSkip = PendingSkip(action, skipMessage(action), skipToken(action)) else performSkip(action)
    }

    /** The user confirmed. Does nothing when the session has moved on. */
    fun confirmSkip(pending: PendingSkip) {
        pendingSkip = null
        if (pending.action !in skipActions || skipToken(pending.action) != pending.token) return
        performSkip(pending.action)
    }

    fun performSkip(action: SkipAction) {
        if (action !in skipActions) return
        AudioCueService.silenceVoice()
        when (action) {
            SkipAction.SET -> skipCurrentSet()
            SkipAction.EXERCISE -> if (currentGroupRange() == null) skipCurrentExercise() else skipExerciseInGroup()
            SkipAction.ROUND -> skipRoundInGroup()
            SkipAction.GROUP -> skipCurrentExercise()
            SkipAction.INTERVAL_ROUND -> { cue(SessionCueEvent.Skipped); intervalRunner?.skipRound() }
            SkipAction.AMRAP_EXERCISE -> intervalRunner?.skipAmrapExercise()
            SkipAction.BLOCK -> skipBlock()
        }
        bump()
    }

    /** The set under the cursor taken as finished on both sides. */
    private val wholeSetCursor: Cursor get() = if (workoutTask.isSequential) cursor.copy(side = ExerciseSide.LEFT) else cursor

    /** Skip Set: recorded incomplete, and the flow moves straight on with no rest in between. */
    fun skipCurrentSet() {
        if (!canSkipSet) return
        clearTransientState()
        stopSetTimer()
        val next = engine.next(wholeSetCursor)
        session.skipSet(workoutTask.id, currentIteration)
        cue(SessionCueEvent.Skipped)
        apply(droppingRest(skippingResolved(next)))
    }

    /** Skip Exercise inside a superset / circuit: out of this round and every later one; the others carry on. */
    private fun skipExerciseInGroup() {
        clearTransientState()
        stopSetTimer()
        val next = engine.next(wholeSetCursor)
        session.skipRemainingSets(workoutTask.id, currentRound)
        cue(SessionCueEvent.Skipped)
        apply(keepingRoundRest(skippingResolved(next)))
    }

    /** Skip Round: what is left of this round. The recovery between rounds stays. */
    private fun skipRoundInGroup() {
        val range = currentGroupRange() ?: return
        clearTransientState()
        stopSetTimer()
        for (i in position..range.last) {
            val task = workoutTasks[i]
            if (task.isMovement && !session.isSetCompleted(task.id, currentRound)) session.skipSet(task.id, currentRound)
        }
        cue(SessionCueEvent.Skipped)
        apply(skippingResolved(engine.next(Cursor(range.last, currentSet, currentRound, ExerciseSide.LEFT))))
    }

    /**
     * Skip Exercise on a loose movement / Skip Group: every remaining set — or every remaining round
     * of every member — is recorded skipped (completed sets are kept).
     */
    fun skipCurrentExercise() {
        if (!canSkipSet) return
        clearTransientState()
        stopSetTimer()
        val range = currentGroupRange()
        val transition = if (range != null) {
            // Members before the cursor already did this round.
            for (i in range) if (workoutTasks[i].isMovement) session.skipRemainingSets(workoutTasks[i].id, if (i >= position) currentRound else currentRound + 1)
            engine.afterItem(range.last)
        } else {
            session.skipRemainingSets(workoutTask.id, currentIteration)
            engine.afterItem(position)
        }
        cue(SessionCueEvent.Skipped)
        apply(transition)
    }

    /** Skip Block: the rest of the interval block, from its preparation screen or from inside it. */
    private fun skipBlock() {
        val range = currentGroupRange()
        if (intervalRunner == null && range != null) {
            clearTransientState()
            for (i in range) if (workoutTasks[i].isMovement) session.skipRemainingSets(workoutTasks[i].id, 1)
        }
        finishBlock(skipped = true)
    }

    /** The recovery between two rounds survives a skip; the shorter ones between sets and exercises don't. */
    private fun keepingRoundRest(t: Transition): Transition = if (t is Transition.Rest && t.kind != RestKind.BETWEEN_ROUNDS) t.then else t

    private fun droppingRest(t: Transition): Transition = if (t is Transition.Rest) t.then else t

    // MARK: - Pause / clocks (IM-13)

    fun toggleVideoState() {
        if (isVideoPaused) { isVideoPaused = false; resumeTimers() } else pauseSession()
        bump()
    }

    /**
     * Pause, from the transport bar or because something needs the user's attention (an exercise edit,
     * End Workout, a call). Only Resume starts it again.
     */
    fun pauseSession() {
        if (isVideoPaused || isWorkoutComplete) return
        pauseTimers()
        isVideoPaused = true
        saveCheckpoint()
        bump()
    }

    /** Freeze every exercise-level clock — not the whole-workout timer (FTNSSLNK-394). */
    private fun pauseTimers() {
        stopSetTimer()
        if (isAwaitingPrepCue) {
            // The announcement is cut; the countdown keeps its full length.
            cancelPrepCueGate()
            restPausedRemainingMs = preparationSeconds * 1000L
        } else pauseRestTimer()
        // Pausing stops speech; nothing is replayed.
        AudioCueService.silenceVoice()
        intervalRunner?.pause()
    }

    private fun resumeTimers() {
        val deferred = deferredPrepEvent
        if (isRestHeldAtZero) {
            if (!isLoggerOpen) getNext()
        } else if (deferred != null) {
            // Paused before the announcement could be made.
            deferredPrepEvent = null
            removeRestTimer()
            playPrepCue(deferred)
        } else if (isRest) setRestTimer() else syncSetTimer()
        intervalRunner?.resume()
        saveCheckpoint()
    }

    fun resyncClocks() {
        session.resync()
        onTick()
    }

    private fun startTicker() {
        tickerJob?.cancel()
        tickerJob = viewModelScope.launch {
            while (isActive) {
                delay(250)
                onTick()
            }
        }
    }

    private fun onTick() {
        val now = clock()
        val runner = intervalRunner
        if (runner != null && runner.phase != IntervalPhase.DONE && !runner.isPaused) runner.reconcile(now)
        if (restRunning) reconcileRestTimer(now)
        if (setRunning) tickSetTimer(now)
        bump()
    }

    private fun bump() { tick += 1 }

    /** Tear down local clocks; the guided session waits, frozen, until the user comes back. */
    fun stop() {
        saveCheckpoint()
        val parked = intervalRunner?.takeIf { it.phase != IntervalPhase.DONE }?.snapshot()?.frozen(clock())
        cancelRunner()
        session.intervalSnapshot = parked
        session.activeSet = null
        cancelPrepCueGate()
        removeRestTimer()
        stopSetTimer()
        tickerJob?.cancel(); tickerJob = null
        AudioCueService.silenceVoice()
        AudioCueService.isMasterMuted = false
        // Android can bring this same view model back (its screen returning to the front of the back
        // stack): that is another entry, restored from the checkpoint like any other.
        hasEntered = false
    }

    private fun removeRestTimer() { restRunning = false; restPausedRemainingMs = null }

    private fun pauseRestTimer() {
        val end = restEndMs
        if (end != null && restRunning) restPausedRemainingMs = maxOf(0L, end - clock())
        restRunning = false
    }

    // MARK: - Logging

    val previousWeight: MovementPreviousWeight?
        get() = if (workoutTask.isMovement) MovementHistoryStore.previousWeight(workoutTask.movementId, workoutTask.name, sessionId) else null

    data class LogDefaults(val weightLbs: Double?, val reps: Int, val durationSeconds: Int?)

    fun logDefaults(): LogDefaults {
        val logs = actualSetLogs[workoutTask.id] ?: emptyMap()
        val n = currentIteration
        val prev = logs.keys.filter { it < n }.maxOrNull()?.let { logs[it] }
        if (prev != null) return LogDefaults(prev.weightKg, prev.reps, prev.durationSeconds)
        val previousLbs = previousWeight?.weightLbs
        val planned = workoutTask.setConfigs.firstOrNull { it.setNumber == n }
        if (planned != null) return LogDefaults(previousLbs ?: planned.weightKg ?: workoutTask.weightKg?.toDouble(), planned.reps, planned.durationSeconds ?: workoutTask.durationSeconds)
        return LogDefaults(previousLbs ?: workoutTask.weightKg?.toDouble(), workoutTask.reps, workoutTask.durationSeconds)
    }

    fun logCurrentSet(weightLbs: Double?, reps: Int, durationSeconds: Int? = null, distance: Double? = null, distanceUnit: DistanceUnit? = null) {
        session.logSet(workoutTask.id, currentIteration, weightLbs, reps, durationSeconds, distance, distanceUnit?.rawValue)
        bump()
    }

    val currentSetIsDistanceCapable: Boolean
        get() {
            val anatomy = workoutTask.movementId?.let { id -> DatabaseManager.anatomyIds(id).mapNotNull { ClassificationStore.anatomyName(it) } } ?: emptyList()
            return DistanceRule.isDistanceCapable(workoutTask, anatomy)
        }
    val currentSetLoggedDistance: DistanceValue? get() = actualSetLogs[workoutTask.id]?.get(currentIteration)?.distanceValue

    // MARK: - Finish / discard

    private fun requestWorkoutComplete() {
        InteractiveCheckpointStore.clear()
        // Unconfirmed sets first (Universal Logging §11.3).
        if (unconfirmedSetItems.isNotEmpty()) { stopSetTimer(); showUnconfirmedSets = true; return }
        if (incompleteExerciseCount == 0) { currentSet = 1; currentRound = 1; completeWorkout() }
        else { stopSetTimer(); showFinishConfirmation = true }
    }

    fun finishAnyway() { showFinishConfirmation = false; currentSet = 1; currentRound = 1; completeWorkout() }

    /** Incomplete sets holding entered values (Universal Logging §11.3). */
    val unconfirmedSetItems: List<UnconfirmedSetItem> get() = session.unconfirmedSetItems(workoutTasks.filter { it.isMovement })

    /** "Finish Without Completing": finish with the sets left incomplete. */
    fun finishWithoutCompleting() { showUnconfirmedSets = false; finishAnyway() }

    /** FIN-05: confirm one entry inside the end-of-workout sheet. */
    fun confirmUnconfirmed(item: UnconfirmedSetItem) = session.toggleSetCompletion(item.task, item.setNumber)

    /** Every listed entry was confirmed inline — carry on with the finish (FIN-10). */
    fun continueFinishAfterConfirming() { showUnconfirmedSets = false; requestWorkoutComplete() }

    /** "Review Sets": open the logging screen on the first affected set. The cursor stays put; the user finishes again when ready. */
    fun reviewUnconfirmedSets() {
        showUnconfirmedSets = false
        syncSetTimer()
        reviewLogTarget = unconfirmedSetItems.firstOrNull()?.let { ReviewLogTarget(it.task, it.setNumber) }
    }

    /** The set the logging screen highlights when opened from the player: the cursor's set / round. */
    val logSheetSetNumber: Int get() = currentIteration

    fun continueWorkout() {
        showFinishConfirmation = false
        val c = session.progress.continueCursor(workoutTasks, session.requiredIterations) ?: run { syncSetTimer(); bump(); return }
        clearTransientState()
        cancelRunner()
        lastSeenGroupId = workoutTasks[c.position].groupId
        land(c, preparing = true, phaseChange = null)
    }

    // MARK: End Workout (IM-15)

    /** The user ended the workout before its end. */
    var endedEarly = false
        private set
    /** The final interval block already celebrated; the summary doesn't celebrate a second time. */
    var celebratesCompletion = true
        private set
    var showEndConfirmation by mutableStateOf(false)

    /** End Workout in the session menu: hold everything and ask. */
    fun requestEndWorkout() {
        pauseSession()
        showEndConfirmation = true
    }

    /** Confirmed: what was done is kept; the rest stays not completed. */
    fun endWorkout() {
        showEndConfirmation = false
        if (intervalRunner != null) recordBlock()
        // Everything had an outcome already: that is a finished workout.
        endedEarly = incompleteExerciseCount > 0 || completionPercent < 100
        finishAnyway()
    }

    private fun completeWorkout() {
        if (isWorkoutComplete) return
        isWorkoutComplete = true
        completedElapsedSeconds = session.secondsElapsed
        blockCompletion = null
        InteractiveCheckpointStore.clear()
        stopSetTimer(); removeRestTimer(); cancelRunner()
        session.activeSet = null
        summaryAchievements = buildAchievements()
        AudioCueService.play(if (endedEarly) SessionCueEvent.WorkoutEnded else SessionCueEvent.WorkoutComplete(completions.next(CoachLines.completions), celebrates = celebratesCompletion))
        bump()
    }

    private fun buildAchievements(): SessionAchievements {
        val rows = SessionHistoryRows.build(workoutTasks, actualSetLogs, session.progress, session.requiredIterations)
        return SessionAchievementsBuilder.build(rows, sessionId, workoutId, session.programId)
    }

    fun discardSession(onDone: () -> Unit = {}) {
        showFinishConfirmation = false
        stop()
        InteractiveCheckpointStore.clear()
        val id = sessionId
        viewModelScope.launch { ActiveWorkoutSession.discard(id); onDone() }
    }

    fun saveSession(rpe: Int?) {
        SessionRecorder.save(sessionId, workoutId, workoutName, workoutTasks, startDateMs, completedElapsedSeconds ?: secondsElapsed,
            actualSetLogs, session.progress, session.requiredIterations, rpe)
        session.reset()
    }

    // MARK: - In-session editing (Do → Build)

    sealed class AddPlacement { object AfterCurrent : AddPlacement(); object End : AddPlacement(); data class Phase(val id: String) : AddPlacement() }

    fun addExercise(movement: MovementLibraryItem, placement: AddPlacement, scope: SessionWorkoutEditor.Scope) {
        val anchorId = if (placement == AddPlacement.AfterCurrent && workoutTasks.isNotEmpty()) {
            currentGroupRange()?.let { workoutTasks[it.last].id } ?: workoutTask.id
        } else null
        val phaseId = (placement as? AddPlacement.Phase)?.id
        val template = anchorId?.let { id -> workoutTasks.firstOrNull { it.id == id } } ?: workoutTasks.lastOrNull()
        SessionWorkoutEditor.add(movement, workoutId, anchorId, phaseId, template, scope)
        reloadFromCache(if (workoutTasks.isEmpty()) null else workoutTask.id)
    }

    fun swapCurrentMovement(movement: MovementLibraryItem, scope: SessionWorkoutEditor.Scope) {
        if (!canSwapCurrentMovement) return
        val anchorId = workoutTask.id
        val targetId = swapTargetTask.id
        // A live interval block keeps its place: capture it before the reload, then rebuild the
        // runner on the swapped row (the reload keeps the old runner, which holds the old movement).
        val liveBlock = intervalRunner?.takeIf { it.phase != IntervalPhase.DONE }?.snapshot()
        SessionWorkoutEditor.swap(targetId, movement, workoutId, scope)
        reloadFromCache(anchorId)
        val row = currentIntervalTaskRow()
        if (liveBlock != null && intervalRunner != null && row != null && row.task?.groupId == liveBlock.groupId) {
            session.intervalSnapshot = liveBlock
            makeRunner(row)
            bump()
        }
    }

    /** Edits made here change this session only; the workout itself stays as it was (IM-13). */
    val editScope: SessionWorkoutEditor.Scope get() = SessionWorkoutEditor.Scope.SESSION_ONLY

    /** Sets already done can't be edited away. */
    val minimumSetCount: Int
        get() {
            val id = workoutTask.id
            return (maxOf(session.required(id), 1) downTo 1).firstOrNull { session.isSetCompleted(id, it) } ?: 1
        }

    fun removeCurrentExercise(scope: SessionWorkoutEditor.Scope) {
        if (!canRemoveCurrentExercise) return
        val next = workoutTasks.getOrNull(position + 1)?.id
        SessionWorkoutEditor.remove(workoutTask.id, workoutId, scope)
        reloadFromCache(next)
    }

    fun updateCurrentSets(sets: Int, reps: Int, scope: SessionWorkoutEditor.Scope) {
        if (!canEditCurrentSets) return
        val id = workoutTask.id
        SessionWorkoutEditor.updateSets(id, maxOf(sets, minimumSetCount), reps, workoutTask.weightKg, workoutId, scope)
        reloadFromCache(id)
    }

    /**
     * Sets × time for a timed exercise (FTNSSLNK-512). The set timer's target is derived from the
     * task, so the reload re-targets the running set; logged sets stay logged.
     */
    fun updateCurrentDuration(sets: Int, durationSeconds: Int, weightLbs: Int?, scope: SessionWorkoutEditor.Scope) {
        if (!canEditCurrentSets) return
        val id = workoutTask.id
        SessionWorkoutEditor.updateDuration(id, maxOf(sets, minimumSetCount), durationSeconds, weightLbs, workoutId, scope)
        reloadFromCache(id)
    }

    fun saveMyVersion(name: String? = null): String? = SessionWorkoutEditor.saveMyVersion(workoutId, name)

    fun reloadFromCache(anchorTaskId: String?) {
        val detail = DatabaseManager.workout(workoutId)?.hydrateGroupRounds() ?: return
        phaseOptions = detail.phases.map { PhaseOption.from(it) }
        applyTaskList(detail.allTasks, anchorTaskId)
    }

    fun applyTaskList(base: List<WorkoutTask>, anchorTaskId: String?) {
        val tasks = session.overrides.apply(base).mapIndexed { i, t -> t.copy(order = i) }
        if (tasks.isEmpty()) return
        val previousPosition = position
        val previousGroupId = workoutTask.groupId
        workoutTasks = tasks
        session.registerTasks(workoutTasks)
        val idx = anchorTaskId?.let { id -> tasks.indexOfFirst { it.id == id } } ?: -1
        position = if (idx >= 0) idx else minOf(previousPosition, tasks.size - 1)
        cancelPrepCueGate(); removeRestTimer()
        afterRest = null; activeRestKind = null; isPreparing = false; pendingPhaseChange = null; isRest = false
        val task = workoutTasks[position]
        if (task.groupId != previousGroupId || task.groupId.isEmpty()) { cancelRunner(); currentRound = 1 }
        else currentRound = minOf(currentRound, maxOf(task.rounds ?: task.totalRounds, 1))
        currentSet = minOf(currentSet, maxOf(task.sets, 1))
        lastSeenGroupId = task.groupId
        updateUI(resetRoundOnGroupChange = false)
        bump()
    }

    // MARK: - updateUI

    private fun updateUI(resetRoundOnGroupChange: Boolean = true) {
        if (workoutTasks.isEmpty()) return
        workoutTask = workoutTasks[position]
        isRest = workoutTask.isRest || isPreparing
        var gidChanged = false
        if (resetRoundOnGroupChange) {
            val gid = workoutTask.groupId
            gidChanged = gid != lastSeenGroupId
            if (gidChanged) currentRound = 1
            lastSeenGroupId = gid
        } else lastSeenGroupId = workoutTask.groupId

        if (isPreparing) {
            // A block parked mid-way for this same group stays parked so it resumes where it was.
            val parked = session.intervalSnapshot?.takeIf { workoutTask.groupId.isNotEmpty() && it.groupId == workoutTask.groupId && it.phase != IntervalPhase.DONE }
            cancelRunner()
            session.intervalSnapshot = parked
        } else if (workoutTask.isInterval && workoutTask.groupId.isNotEmpty()) {
            val row = currentIntervalTaskRow()
            if ((intervalRunner == null || gidChanged) && row != null) makeRunner(row)
        } else {
            cancelRunner()
            if (workoutTask.isRest) {
                startRestCountdown(workoutTask.restSeconds)
                cue(SessionCueEvent.RestStarted(workoutTask.restSeconds, spokenRestUpNext, restPhaseChange?.nextPhaseName))
            }
        }

        val newPhase = workoutTask.workoutPhaseId?.lowercase(Locale.US)
        val nextMovement = nextMovementIdAfter(position)
        if (!newPhase.isNullOrEmpty() && newPhase != session.workoutPhaseId) session.enqueueProgress(newPhase, position, nextMovement)
        else session.recordPositionLocally(position, nextMovement)
        session.recordPositionLocally(null, null, if (workoutTask.groupId.isEmpty()) 1 else currentRound)
        syncSetTimer()
    }

    // MARK: - Set timer

    /**
     * Reconcile the SET timer with the cursor: a new set (task + iteration + side) starts over, the
     * same set after a rest or a pause keeps its time, and anything that isn't work stops it.
     */
    private fun syncSetTimer() {
        session.activeSet = if (workoutTask.isMovement && !workoutTask.isInterval && !isWorkoutComplete && intervalRunner == null)
            ActiveWorkoutSession.ActiveSetKey(workoutTask.id, currentIteration) else null
        if (!workoutTask.isMovement || workoutTask.isInterval || isRest || isWorkoutComplete || intervalRunner != null || blockCompletion != null) {
            stopSetTimer()
            return
        }
        hasActivated = true
        val key = "${workoutTask.id}#$currentIteration#${currentSide?.rawValue ?: ""}"
        val isNewSet = key != timedSetKey
        if (isNewSet) {
            isAwaitingSetConfirmation = false
            isSetHeldAtZero = false
            setWasDoneOnArrival = currentSetIsConfirmed
            expandPanel()
            loadFormTip()
            timedSetKey = key
            setAccumulatedMs = 0; setAnchorMs = null
            setTimerElapsedSeconds = 0
            setTimerSeconds = setTimerTargetSeconds ?: 0
            AudioCueService.resetCountdownCues()
        }
        if (isVideoPaused || isAwaitingSetConfirmation || isSetHeldAtZero) stopSetTimer()
        else {
            if (setAnchorMs == null) setAnchorMs = clock()
            setRunning = true
        }
        if (isNewSet) saveCheckpoint()
    }

    /** The active set waits for the user at the end of its timer. */
    val isGuidedSet: Boolean get() = !advancesTimedSetsAutomatically(workoutTask.phaseName)

    /**
     * The set's time is up: hold for an open logger, move on when the set is logged or the phase runs
     * by itself, else wait for the user.
     */
    private fun resolveTimedSetExpiry() {
        if (isLoggerOpen) {
            isSetHeldAtZero = true
            return
        }
        // First side of a set: the change of side is always automatic.
        if (currentSide == ExerciseSide.RIGHT || !isGuidedSet || currentSetIsConfirmed) {
            cue(SessionCueEvent.TimedSetEnded)
            getNext()
            return
        }
        isAwaitingSetConfirmation = true
        isPanelCollapsed = false
        cue(SessionCueEvent.AwaitingSetLog)
        saveCheckpoint()
    }

    /**
     * Optional lines during work (IM-10): a technique tip once per exercise, where to tap on the first
     * sets, encouragement after. None while logging.
     */
    private fun coachWork(elapsed: Int, target: Int?) {
        if (isLoggerOpen) return
        if (target != null) {
            if (target >= 16 && elapsed == target * 2 / 5) cue(nextFormTip()?.let { SessionCueEvent.FormTip(it) } ?: nextEncouragement())
            return
        }
        when (elapsed) {
            10 -> nextFormTip()?.let { cue(SessionCueEvent.FormTip(it)) }
            25 -> cue(nextGuidance()?.let { SessionCueEvent.LogReminder(it) } ?: nextEncouragement())
            60 -> cue(nextEncouragement())
        }
    }

    private fun nextEncouragement() = SessionCueEvent.Encouragement(encouragement.next(CoachLines.encouragement(coachTone, isRepBased)))

    /** Where to tap, on the first two sets. */
    private fun nextGuidance(): String? {
        if (logRemindersGiven >= 2) return null
        if (currentSide == ExerciseSide.RIGHT) return CoachLines.switchSides
        logRemindersGiven += 1
        if (currentSide == ExerciseSide.LEFT) return CoachLines.logBothSides
        return if (logRemindersGiven == 1) CoachLines.logSet else reminders.next(CoachLines.logSetReminders)
    }

    private fun nextFormTip(): String? {
        val id = workoutTask.movementId ?: return null
        val tip = formTips[id]?.takeIf { it.isNotEmpty() } ?: return null
        return if (formTipsGiven.add(id)) tip else null
    }

    /** Fetch the exercise's library tip ahead of the moment it is said. */
    private fun loadFormTip() {
        val loader = formTipLoader ?: return
        val id = workoutTask.movementId ?: return
        if (id in formTips) return
        formTips[id] = ""
        viewModelScope.launch { loader(id)?.let { formTips[id] = it } }
    }

    private fun refreshSetTimer(elapsed: Int) {
        val target = setTimerTargetSeconds
        if (target != null) { setTimerElapsedSeconds = minOf(elapsed, target); setTimerSeconds = maxOf(0, target - elapsed) }
        else { setTimerElapsedSeconds = elapsed; setTimerSeconds = elapsed }
    }

    private fun tickSetTimer(now: Long) {
        val anchor = setAnchorMs ?: return
        val elapsed = maxOf(0, ((setAccumulatedMs + (now - anchor)) / 1000).toInt())
        val target = setTimerTargetSeconds
        if (target != null) {
            val remaining = maxOf(0, target - elapsed)
            setTimerElapsedSeconds = minOf(elapsed, target)
            if (remaining != setTimerSeconds) {
                setTimerSeconds = remaining
                if (remaining > 0) {
                    cue(SessionCueEvent.TimedSetTick(remaining, target))
                    coachWork(elapsed, target)
                }
                collapsePanelIfDue(elapsed)
            }
            if (elapsed >= target) {
                stopSetTimer()
                resolveTimedSetExpiry()
            }
            return
        }
        setTimerElapsedSeconds = elapsed
        if (elapsed != setTimerSeconds) {
            setTimerSeconds = elapsed
            coachWork(elapsed, null)
            collapsePanelIfDue(elapsed)
        }
    }

    private fun stopSetTimer() {
        setAnchorMs?.let { anchor ->
            setAccumulatedMs += maxOf(0L, clock() - anchor)
            setAnchorMs = null
            refreshSetTimer((setAccumulatedMs / 1000).toInt())
        }
        setRunning = false
    }

    // MARK: - Interval runner lifecycle

    /**
     * Spin up the runner for the current block. [prepareSeconds] is the block's own lead-in: 0 when the
     * preparation screen just ran. When the session holds this block's position (`intervalSnapshot`)
     * the runner is rebuilt from it instead of starting over.
     */
    private fun makeRunner(row: TaskRow, prepareSeconds: Int = IntervalMath.defaultPrepareSeconds) {
        val gid = row.task?.groupId
        // Read before `cancelRunner()`, which clears it.
        val restorable = session.intervalSnapshot?.takeIf { !gid.isNullOrEmpty() && it.groupId == gid && it.phase != IntervalPhase.DONE }
        cancelRunner()
        hasActivated = true
        expandPanel()
        val runner: IntervalRunner
        if (restorable != null) {
            runner = IntervalRunner(row, restorable, clock)
            runner.onEvent = { handleRunnerEvent(it, runner) }
            intervalRunner = runner
            emomWrittenOutcomes = runner.emomOutcomes.toMap()
            session.intervalSnapshot = restorable
            runner.reconcile(clock())
            // It comes back frozen; the bar shows Resume.
            if (runner.isPaused) isVideoPaused = true
        } else {
            runner = IntervalRunner(row, prepareSeconds, clock)
            runner.onEvent = { handleRunnerEvent(it, runner) }
            intervalRunner = runner
            emomWrittenOutcomes = emptyMap()
            if (runner.emomPlan != null) emomCoach.beginBlock()
            runner.start()
        }
        if (isVideoPaused) runner.pause()
        runner.holdsAtZero = isLoggerOpen
        if (runner.phase != IntervalPhase.DONE) session.intervalSnapshot = runner.snapshot()
        saveCheckpoint()
    }

    private fun cancelRunner() {
        intervalRunner?.cancel()
        intervalRunner = null
        session.intervalSnapshot = null
    }

    private fun handleRunnerEvent(event: IntervalRunner.Event, runner: IntervalRunner) {
        if (runner !== intervalRunner) return
        cueIntervalSides(event, runner)
        if (!isVideoPaused) {
            AudioCueService.handle(event)
            if (runner.emomPlan != null) coachEmom(event, runner) else coachInterval(event, runner)
        }
        if (runner.emomPlan != null) writeEmomOutcomes(runner.emomOutcomes, runner)
        else if (runner.intervalMode != IntervalMode.AMRAP && event !is IntervalRunner.Event.Tick) syncWorkOutcomes(runner)
        session.intervalSnapshot = if (runner.phase == IntervalPhase.DONE) null else runner.snapshot()
        when (event) {
            is IntervalRunner.Event.Tick -> if (runner.phase == IntervalPhase.WORK) collapsePanelIfDue(runner.phaseDuration - event.remaining)
            IntervalRunner.Event.TransitionToWork, IntervalRunner.Event.TransitionToRest, IntervalRunner.Event.TransitionToBetweenSetsRest -> {
                expandPanel()
                saveCheckpoint()
            }
            // On the next main-loop hop (Main, not Main.immediate), so the runner leaves its own call
            // stack before it is dropped.
            IntervalRunner.Event.BlockComplete ->
                viewModelScope.launch(Dispatchers.Main) { if (runner === intervalRunner) { finishBlock(skipped = false); bump() } }
            else -> Unit
        }
    }

    // MARK: - Interval coaching (IM-08.14)

    private fun coachInterval(event: IntervalRunner.Event, runner: IntervalRunner) {
        val exercise = runner.currentExercise
        val context = IntervalCoach.Context(
            mode = runner.intervalMode,
            phaseSeconds = runner.phaseDuration,
            exercise = exercise?.name ?: "",
            bothSides = exercise?.isSequential == true,
            target = if (runner.intervalMode == IntervalMode.AMRAP) exercise?.let { EmomMath.spokenTarget(it) } else null,
            side = intervalSideLabel,
            next = runner.nextExercise?.name,
            round = runner.currentRound,
            cycle = runner.currentSet, cycles = runner.setsTotal,
            isFinalRound = runner.isFinalRound, isFinalRecovery = runner.isFinalRecovery,
            wasAnnounced = recoveryNamedNext, roundsCompleted = runner.roundsCompleted,
            afterPreparation = blockStartsAfterPrep
        )
        val cues: List<EmomCue> = when (event) {
            IntervalRunner.Event.PrepareStarted -> listOf(EmomCue("Get ready.", 1))
            is IntervalRunner.Event.Tick -> listOfNotNull(
                when (runner.phase) {
                    IntervalPhase.PREPARE -> if (event.remaining in 1..5) EmomCue("${event.remaining}", 3) else null
                    IntervalPhase.WORK -> intervalCoach.workTick(event.remaining, context)
                    IntervalPhase.REST, IntervalPhase.BETWEEN_SETS_REST -> intervalCoach.recoveryTick(event.remaining, context)
                    IntervalPhase.DONE -> null
                }
            ).filter { !isLoggerOpen || it.level < 5 } // Optional lines wait while logging.
            IntervalRunner.Event.TransitionToWork -> intervalCoach.workStarted(context).also {
                blockStartsAfterPrep = false
                recoveryNamedNext = false
            }
            IntervalRunner.Event.TransitionToRest -> {
                recoveryNamedNext = context.next != null
                listOf(intervalCoach.recoveryStarted(context))
            }
            IntervalRunner.Event.TransitionToBetweenSetsRest -> {
                recoveryNamedNext = context.next != null
                listOf(intervalCoach.cycleRecoveryStarted(context))
            }
            IntervalRunner.Event.AmrapExerciseConfirmed -> intervalCoach.exerciseAdvanced(context, confirmed = true, completedRound = false)
            IntervalRunner.Event.AmrapExerciseSkipped -> intervalCoach.exerciseAdvanced(context, confirmed = false, completedRound = false)
            IntervalRunner.Event.RoundComplete ->
                if (runner.intervalMode == IntervalMode.AMRAP) intervalCoach.exerciseAdvanced(context, confirmed = true, completedRound = true) else emptyList()
            // Nothing to log after an AMRAP without a finished round.
            IntervalRunner.Event.BlockComplete -> listOfNotNull(
                intervalCoach.blockCompleted(runner.intervalMode),
                if (runner.intervalMode != IntervalMode.AMRAP || runner.roundsCompleted > 0) blockLogging else null
            )
            else -> emptyList()
        }
        AudioCueService.speakCoach(cues)
    }

    /** NAV-011 / 012: what the completion screen offers. */
    private val blockLogging: EmomCue?
        get() {
            val range = currentGroupRange() ?: return null
            val hasMore = engine.afterItem(endingAt = range.last) != Transition.WorkoutComplete
            return EmomCue(listOf(CoachLines.blockLogging(hasMore)), 1, VoiceCategory.NAVIGATION)
        }

    /** The EMOM coach's line for a runner event, plus where to tap Round Done in the first two rounds. */
    private fun coachEmom(event: IntervalRunner.Event, runner: IntervalRunner) {
        // A block that ended by skipping its last round has nothing to praise.
        if (event == IntervalRunner.Event.BlockComplete && runner.emomOutcome(runner.roundsTotal)?.outcome == EmomRoundOutcome.SKIPPED) return
        var cues = emomCoach.cues(event, EmomCueContext.from(runner))
        if (runner.canConfirmEmomRound && runner.currentRound <= 2) {
            val guidance = listOf(CoachLines.roundDone(bothSides = runner.currentExercise?.isSequential == true))
            if (event == IntervalRunner.Event.TransitionToWork) cues = cues + EmomCue(guidance, 2, VoiceCategory.NAVIGATION)
            // One reminder late in the first rounds still unconfirmed.
            else if (event is IntervalRunner.Event.Tick && event.remaining == 18 && cues.isEmpty() && !isLoggerOpen) cues = listOf(EmomCue(guidance, 5, VoiceCategory.NAVIGATION))
        }
        if (event == IntervalRunner.Event.BlockComplete) cues = cues + listOfNotNull(blockLogging)
        if (event == IntervalRunner.Event.TransitionToWork) blockStartsAfterPrep = false
        AudioCueService.speakCoach(cues)
    }

    // MARK: - Interval outcomes

    /**
     * Mirror the runner's round outcomes into the session (EMOM PRD §10.2) as they happen. A skipped /
     * unconfirmed round never overwrites an occurrence already completed; a restarted one is upcoming again.
     */
    private fun writeEmomOutcomes(current: Map<Int, EmomRoundRecord>, runner: IntervalRunner) {
        val emom = runner.emomPlan ?: return
        if (current == emomWrittenOutcomes) return
        val ids = runner.memberTasks.map { it.id }
        val writes = mutableListOf<EmomProgressWrite>()
        for (round in (current.keys + emomWrittenOutcomes.keys).sorted()) {
            val record = current[round]
            if (record == emomWrittenOutcomes[round]) continue
            val write = EmomOutcomeWriter.write(emom, ids, round, record) ?: continue
            if (record == null) session.clearSetOutcome(write.taskId, write.iteration) else writes.add(write)
        }
        session.recordEmomOutcomes(writes)
        emomWrittenOutcomes = current.toMap()
    }

    /**
     * Mirror the runner's Tabata / HIIT work intervals into the session as they finish, so workout
     * progress moves with the block. Each member earns only the intervals it was on screen for (PRD
     * §26.3); with [isLeaving], everything not performed is recorded skipped.
     */
    private fun syncWorkOutcomes(runner: IntervalRunner, isLeaving: Boolean = false) {
        for (outcome in runner.workOutcomes) {
            val id = runner.memberTasks.getOrNull(outcome.memberIndex)?.id ?: continue
            if (session.isSetCompleted(id, outcome.occurrence)) continue
            if (outcome.isPlayed) session.completeSet(id, outcome.occurrence)
            else if (outcome.isSkipped && session.setState(id, outcome.occurrence) != SetState.INCOMPLETE) session.skipSet(id, outcome.occurrence)
        }
        // Completed intervals are kept.
        if (isLeaving) runner.memberTasks.forEach { session.skipRemainingSets(it.id, 1) }
    }

    /**
     * AMRAP: each exercise gets one completed set per confirmed pass. No reps or loads are recorded for
     * it, and no score is written into them (IM-16: nothing the user didn't log). An exercise that was
     * never confirmed isn't completed.
     */
    private fun recordAmrap(runner: IntervalRunner, ranOut: Boolean) {
        runner.memberTasks.forEachIndexed { i, member ->
            if (!member.isMovement) return@forEachIndexed
            val count = runner.amrapConfirmedByMember.getOrElse(i) { 0 }
            while (session.setCount(member.id) < count) session.addSet(member)
            for (n in 1..count) session.completeSet(member.id, n)
            if (ranOut && count == 0) {
                session.recordEmomOutcomes((1..maxOf(session.required(member.id), 1)).map { EmomProgressWrite(member.id, it, SetState.INCOMPLETE) })
            } else session.skipRemainingSets(member.id, count + 1)
        }
    }

    private fun nextMovementIdAfter(position: Int): String? =
        workoutTasks.drop(position + 1).firstOrNull { it.isMovement && it.movementId != null }?.movementId

    private fun currentIntervalTaskRow(): TaskRow? {
        val range = currentGroupRange() ?: return null
        val lead = workoutTasks[range.first]
        return TaskRow(task = lead, totalRounds = lead.totalRounds, isInterval = true, intervalMode = lead.intervalMode,
            advancedTasks = range.drop(1).map { workoutTasks[it] })
    }

    // MARK: - Interval completion (IM-08.13)

    /** A finished (or skipped) interval block, waiting for the user to log it or go on. Nothing advances by itself. */
    data class BlockCompletion(
        val mode: IntervalMode,
        /** Left with Skip Block (or nothing in it was performed): neutral screen, no celebration. */
        val isSkipped: Boolean,
        /** Something follows; otherwise the button reads Finish Workout. */
        val hasMore: Boolean,
        /** One entry per exercise performed, with its performed sets. */
        val performed: List<ReviewLogTarget>
    )
    var blockCompletion by mutableStateOf<BlockCompletion?>(null)
        private set

    /** The block under the cursor is over: record it and show its screen. */
    private fun finishBlock(skipped: Boolean) {
        val range = currentGroupRange() ?: return
        val mode = intervalRunner?.intervalMode ?: workoutTasks[range.first].intervalMode ?: IntervalMode.HIIT
        recordBlock()
        val performed = range.map { workoutTasks[it] }.filter { it.isMovement }.mapNotNull { task ->
            val sets = (1..maxOf(session.required(task.id), 1)).filter { session.isSetCompleted(task.id, it) }
            sets.firstOrNull()?.let { ReviewLogTarget(task, it, continues = true, sets = sets) }
        }
        currentRound = 1
        isRest = false
        if (skipped) cue(SessionCueEvent.Skipped)
        // The checkpoint stays on the block: with every set in it settled, coming back opens paused on
        // what follows, not on this screen again ([restore]).
        blockCompletion = BlockCompletion(
            mode = mode,
            isSkipped = skipped || performed.isEmpty(),
            hasMore = engine.afterItem(range.last) != Transition.WorkoutComplete,
            performed = performed
        )
    }

    /** Write the block's outcomes to the session and drop the runner. */
    private fun recordBlock() {
        val runner = intervalRunner ?: return
        val ranOut = runner.phase == IntervalPhase.DONE
        if (!ranOut) AudioCueService.silenceVoice()
        val emom = runner.emomPlan
        if (emom != null) {
            // Every round without an outcome was skipped.
            val outcomes = (1..maxOf(1, emom.totalRounds)).associateWith { runner.emomOutcome(it) ?: EmomRoundRecord(it, EmomRoundOutcome.SKIPPED) }
            writeEmomOutcomes(outcomes, runner)
            emomWrittenOutcomes = emptyMap()
        } else if (runner.intervalMode == IntervalMode.AMRAP) recordAmrap(runner, ranOut)
        else syncWorkOutcomes(runner, isLeaving = true)
        intervalSideLabel = null
        cancelRunner()
    }

    /** Continue Workout / Finish Workout on the completion screen. */
    fun continueAfterBlock() {
        val finished = blockCompletion ?: return
        val range = currentGroupRange() ?: return
        AudioCueService.silenceVoice()
        blockCompletion = null
        if (!finished.hasMore && !finished.isSkipped) celebratesCompletion = false
        val finishedLead = workoutTasks[range.first]
        var transition = engine.afterItem(range.last)
        // Chained-Tabata recovery (legacy rows only): a single-cycle Tabata with a round rest, followed
        // by another Tabata, rests before the next block's preparation screen.
        val recoveryRest = finishedLead.roundRestSeconds
        if (finishedLead.intervalMode == IntervalMode.TABATA && IntervalMath.plan(finishedLead, finishedLead.totalRounds).sets <= 1 &&
            recoveryRest != null && recoveryRest > 0 && transition is Transition.Prepare
        ) {
            val nextLead = workoutTasks[transition.cursor.position]
            if (nextLead.isInterval && nextLead.intervalMode == IntervalMode.TABATA && nextLead.groupId.isNotEmpty()) {
                transition = Transition.Rest(recoveryRest, RestKind.BETWEEN_ROUNDS, transition)
            }
        }
        apply(transition)
    }

    // MARK: - Rest countdown

    private fun startRestCountdown(seconds: Int) {
        removeRestTimer()
        val total = maxOf(0, seconds)
        restSecondsRemaining = total
        if (!isPreparing || restTotalSeconds <= 0) restTotalSeconds = total
        rest = formatRestTime(total)
        restEndMs = clock() + total * 1000L
        if (isVideoPaused) restPausedRemainingMs = total * 1000L else setRestTimer()
        saveCheckpoint()
    }

    private fun setRestTimer() {
        if (isVideoPaused) return
        restPausedRemainingMs?.let { restEndMs = clock() + it; restPausedRemainingMs = null }
        restRunning = true
    }

    private fun reconcileRestTimer(now: Long) {
        val end = restEndMs ?: return
        val remaining = end - now
        if (remaining <= 0) {
            removeRestTimer()
            restEndMs = null
            restSecondsRemaining = 0
            rest = formatRestTime(0)
            // Nothing starts under the logger; it waits at 0:00.
            if (isLoggerOpen) isRestHeldAtZero = true else getNext()
            return
        }
        val seconds = IntervalRunner.ceilSeconds(remaining)
        if (seconds == restSecondsRemaining) return
        restSecondsRemaining = seconds
        rest = formatRestTime(seconds)
        if (isPreparing) cue(SessionCueEvent.PrepTick(seconds))
        else if (activeRestKind != null || workoutTask.isRest) {
            val calming = if (RecoveryCoach.isCalmingMoment(seconds, restTotalSeconds)) recovery.next(CoachLines.recovery(beforeASet = activeRestKind == RestKind.BETWEEN_SETS)) else null
            cue(SessionCueEvent.RestTick(seconds, restTotalSeconds, spokenRestUpNext, calming))
        }
    }

    private fun formatRestTime(seconds: Int): String = String.format(Locale.US, "%02d:%02d", seconds / 60, seconds % 60)

    override fun onCleared() {
        super.onCleared()
        tickerJob?.cancel()
        prepCueHoldJob?.cancel()
        intervalRunner?.cancel()
    }

    companion object {
        /** Default length of the preparation countdown (FTNSSLNK-398). */
        const val preWorkoutCountdownSeconds = 10
        const val panelCollapseSeconds = 10
        private const val STARTING_RIGHT = "starting with your right side"
        /** Longest the countdown waits for the voice before starting anyway. */
        const val prepCueMaxHoldMs = 20_000L

        /** Programmed duration for [iteration] of [task] when the set is time-based; null for rep-based work, rests, interval members. */
        fun timedSetSeconds(task: WorkoutTask, iteration: Int): Int? {
            if (!task.isMovement || task.isRest || task.isInterval) return null
            if (task.hasPerSetBreakdown) task.setConfigs.firstOrNull { it.setNumber == iteration }?.durationSeconds?.takeIf { it > 0 }?.let { return it }
            return if (task.usesDuration) task.durationSeconds?.takeIf { it > 0 } else null
        }

        /**
         * Phases whose timed sets run into what follows on their own: warm-up, mobility, flexibility,
         * recovery and cool-down. Everywhere else a timed set waits for Log Set or Next (IM-05-FR-001).
         */
        fun advancesTimedSetsAutomatically(phaseName: String): Boolean {
            val name = SessionTransitionEngine.phaseDisplayName(phaseName).lowercase(Locale.US).filter { it.isLetter() }
            return listOf("warmup", "mobility", "flexibility", "recovery", "cooldown").any { it in name }
        }

        /**
         * The movement's recorded tip. Without one, encouragement takes its place. Setup steps are no use
         * once the set has started.
         */
        suspend fun libraryTip(movementId: String): String? = CueVoiceStore.shared?.findTip(movementId, AudioCueService.voice)

        /** `0:30` / `1:00` / `12:00` for duration chips. */
        fun formatDuration(seconds: Int): String = String.format(Locale.US, "%d:%02d", maxOf(0, seconds) / 60, maxOf(0, seconds) % 60)
    }
}
