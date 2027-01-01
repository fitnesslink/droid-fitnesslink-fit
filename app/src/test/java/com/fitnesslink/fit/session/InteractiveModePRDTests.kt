package com.fitnesslink.fit.session

import android.os.Handler
import com.fitnesslink.fit.model.IntervalMode
import com.fitnesslink.fit.model.IntervalPhase
import com.fitnesslink.fit.model.Laterality
import com.fitnesslink.fit.model.TaskRow
import com.fitnesslink.fit.model.TaskSetConfig
import com.fitnesslink.fit.model.UnilateralPattern
import com.fitnesslink.fit.model.Workout
import com.fitnesslink.fit.model.WorkoutPhase
import com.fitnesslink.fit.model.WorkoutTask
import com.fitnesslink.fit.persistence.DatabaseManager
import com.fitnesslink.fit.session.SessionTransitionEngine.RestKind
import com.fitnesslink.fit.viewmodel.InteractiveSessionViewModel
import com.fitnesslink.fit.viewmodel.InteractiveSessionViewModel.SkipAction
import com.fitnesslink.fit.viewmodel.InteractiveSessionViewModel.TransportMode
import com.fitnesslink.fit.viewmodel.SessionWorkoutEditor
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Port of iOS `InteractiveModePRDTests` (Interactive Mode Master PRD v3.0): logging protection,
 * guided timed sets, skip scopes, interval completion, paused navigation, checkpoint restore and End
 * Workout, driven through the real view model on an injected clock.
 *
 * The few Android classes the view model touches are replaced under `app/src/test/java/android`.
 */
class InteractiveModePRDTests {

    private var now = START
    private val session get() = ActiveWorkoutSession

    @Before fun setUp() {
        DatabaseManager.initializeForTesting()
        MovementHistoryStore.fetch = { emptyList() }   // never the network
        Handler.clear()
        session.reset()
        InteractiveCheckpointStore.clear()
        now = START
    }

    @After fun tearDown() {
        session.reset()
        InteractiveCheckpointStore.clear()
        Handler.clear()
        MovementHistoryStore.fetch = null
        MovementHistoryStore.reset()
    }

    // MARK: - Fixtures

    private fun movement(id: String, sets: Int = 1, reps: Int = 10, rest: Int = 0, seconds: Int? = null, group: String = "", phase: String = "Strength"): WorkoutTask =
        SessionFixtures.movement(id, sets = sets, reps = reps, rest = rest, group = group, phase = phase, seconds = seconds)

    private fun row(task: WorkoutTask) = TaskRow(task = task)

    private fun circuit(ids: List<String>, rounds: Int, memberRest: Int = 0, roundRest: Int? = null): TaskRow {
        val lead = movement(ids[0], group = "c").copy(isCircuit = true, rounds = rounds, totalRounds = rounds, exerciseRestSeconds = memberRest, roundRestSeconds = roundRest)
        return TaskRow(task = lead, isCircuit = true, totalRounds = rounds, advancedTasks = ids.drop(1).map { movement(it, group = "c") })
    }

    private fun interval(mode: IntervalMode, ids: List<String>, work: Int = 20, rest: Int = 10, rounds: Int = 4, window: Int? = null): TaskRow {
        val lead = movement(ids[0], group = "i").copy(
            isInterval = true, intervalMode = mode, intervalWorkSeconds = work, intervalRestSeconds = rest, intervalSets = 1,
            rounds = rounds, totalRounds = rounds, intervalWindowSeconds = window
        )
        return TaskRow(task = lead, advanced = "Interval", totalRounds = rounds, isInterval = true, intervalMode = mode,
            advancedTasks = ids.drop(1).map { movement(it, group = "i").copy(isInterval = true) })
    }

    private fun workout(rows: List<TaskRow>) = Workout(
        id = "w-im", name = "IM", phases = listOf(WorkoutPhase(id = "p", name = rows.first().task?.phaseName ?: "Strength", taskRows = rows))
    )

    private fun makeVM(rows: List<TaskRow>, prep: Int = 0, cues: PrepCuePlayerOrNull = null): InteractiveSessionViewModel {
        val vm = InteractiveSessionViewModel()
        vm.preparationSeconds = prep
        vm.clock = { now }
        if (cues != null) vm.prepCuePlayer = cues
        vm.applyDetail(workout(rows))
        return vm
    }

    private fun advance(vm: InteractiveSessionViewModel, by: Int) { now += by * 1000L; vm.resyncClocks() }

    /** One turn of the main loop. */
    private fun hop() = Handler.drain()

    /** Tap Done in the logger, then let the sheet close. */
    private fun done(vm: InteractiveSessionViewModel) {
        if (!vm.loggerDoneTapped()) { vm.showLogSheet = false; vm.reviewLogTarget = null }
    }

    // MARK: - Guided and automatic timed sets (IM-05-FR-001)

    @Test fun testGuidedTimedSetWaitsAtZeroUntilLogged() {
        val vm = makeVM(listOf(row(movement("Plank", sets = 2, rest = 30, seconds = 20))))
        advance(vm, by = 25)
        assertTrue(vm.isAwaitingSetConfirmation)
        assertFalse(vm.isRest)
        assertEquals("running out is not completing", SetState.ACTIVE, session.setState("Plank", 1))
        advance(vm, by = 60)
        assertTrue("waits for as long as it takes", vm.isAwaitingSetConfirmation)
        vm.showLogSheet = true
        assertEquals("Save your set and begin your 30-second rest", vm.logHelperText)
        done(vm)
        assertTrue(vm.isSetRest)
        assertEquals(30, vm.countdownSecondsRemaining)
        assertEquals(SetState.COMPLETED, session.setState("Plank", 1))
    }

    @Test fun testAutomaticPhasesRunOnByThemselves() {
        for (name in listOf("Warm-Up", "warmup", "Mobility", "Flexibility", "Recovery", "Cool-Down", "Cool Down")) {
            assertTrue(name, InteractiveSessionViewModel.advancesTimedSetsAutomatically(name))
        }
        for (name in listOf("Strength", "Exercises", "Conditioning", "", "Finisher")) {
            assertFalse(name, InteractiveSessionViewModel.advancesTimedSetsAutomatically(name))
        }
        val vm = makeVM(listOf(row(movement("March", sets = 2, rest = 10, seconds = 20, phase = "Warm-Up"))))
        advance(vm, by = 20)
        assertTrue(vm.isSetRest)
    }

    /** A set logged while its timer still runs moves on once, at zero. */
    @Test fun testSetLoggedDuringTheTimerAdvancesOnceAtZero() {
        val vm = makeVM(listOf(row(movement("Plank", sets = 3, rest = 30, seconds = 20))))
        advance(vm, by = 5)
        vm.showLogSheet = true
        assertNull("no promise while the timer runs", vm.logHelperText)
        done(vm)
        assertFalse("the work goes on", vm.isRest)
        advance(vm, by = 15)
        assertTrue(vm.isSetRest)
        assertEquals(1, vm.currentSetNumber)
    }

    // MARK: - Nothing moves under the logger (IM-05 / IM-06)

    @Test fun testAutomaticTimerHoldsAtZeroWhileLoggingThenAdvancesOnce() {
        val vm = makeVM(listOf(row(movement("March", sets = 3, rest = 10, seconds = 20, phase = "Warm-Up"))))
        advance(vm, by = 10)
        vm.showLogSheet = true
        advance(vm, by = 60)
        assertFalse("held at 0:00", vm.isRest)
        assertEquals(0, vm.setTimerSeconds)
        done(vm)
        assertTrue(vm.isSetRest)
        assertEquals("the rest starts in full", 10, vm.countdownSecondsRemaining)
        assertEquals(1, vm.currentSetNumber)
    }

    @Test fun testRestHoldsAtZeroWhileLogging() {
        val vm = makeVM(listOf(circuit(listOf("A", "B"), rounds = 2, roundRest = 30)))
        vm.getNext(); vm.getNext()
        assertTrue(vm.isRoundRest)
        vm.logPendingRestSets()
        advance(vm, by = 90)
        assertTrue(vm.isRest)
        assertEquals(0, vm.countdownSecondsRemaining)
        vm.reviewLogTarget = null
        assertFalse(vm.isRest)
        assertEquals("A", vm.workoutTask.name)
        assertEquals(2, vm.currentRound)
    }

    @Test fun testIntervalHoldsAtZeroWhileLoggingAndStartsTheNextPhaseInFull() {
        val vm = makeVM(listOf(interval(IntervalMode.HIIT, listOf("A", "B"))))
        val runner = vm.intervalRunner!!
        advance(vm, by = runner.secondsRemaining + 5)
        assertEquals(IntervalPhase.WORK, runner.phase)
        vm.showLogSheet = true
        advance(vm, by = 100)
        assertEquals(IntervalPhase.WORK, runner.phase)
        assertTrue(runner.isHeldAtZero)
        vm.showLogSheet = false
        assertEquals(IntervalPhase.REST, runner.phase)
        assertEquals(10, runner.secondsRemaining)
    }

    @Test fun testClosingTheLoggerWithoutDoneDoesNotAdvance() {
        val vm = makeVM(listOf(row(movement("Squat", sets = 3))))
        vm.showLogSheet = true
        vm.showLogSheet = false
        assertEquals(1, vm.currentSetNumber)
        assertEquals(SetState.ACTIVE, session.setState("Squat", 1))
    }

    // MARK: - Done (IM-05-FR-017)

    @Test fun testDoneFinishesTheSetAndMovesOnWithoutInventingNumbers() {
        val vm = makeVM(listOf(row(movement("Squat", sets = 3))))
        vm.showLogSheet = true
        assertEquals("Save your set and begin Set 2 of 3", vm.logHelperText)
        done(vm)
        assertEquals(2, vm.currentSetNumber)
        assertEquals(SetState.COMPLETED, session.setState("Squat", 1))
        assertNull("an untouched target is not a result", session.actualSetLogs["Squat"]?.get(1))
    }

    @Test fun testDoneSavesWhatWasEntered() {
        val vm = makeVM(listOf(row(movement("Squat", sets = 2))))
        vm.showLogSheet = true
        session.updateSetValues(vm.workoutTask, 1, TaskSetConfig(setNumber = 1, reps = 8, weightKg = 95.0))
        done(vm)
        assertEquals(8, session.actualSetLogs["Squat"]?.get(1)?.reps)
        assertEquals(2, vm.currentSetNumber)
    }

    @Test fun testEditingAnEarlierSetDoesNotMoveOn() {
        val vm = makeVM(listOf(row(movement("Squat", sets = 3))))
        vm.getNext()
        vm.getPrevious()
        assertEquals(1, vm.currentSetNumber)
        vm.showLogSheet = true
        assertNull(vm.logHelperText)
        done(vm)
        assertEquals(1, vm.currentSetNumber)
    }

    // MARK: - Pending logs on a group rest (IM-07.8)

    @Test fun testRoundLogGoesThroughEveryUnloggedExerciseAndReturnsToTheRest() {
        val vm = makeVM(listOf(circuit(listOf("A", "B", "C"), rounds = 2, roundRest = 60)))
        vm.getNext()
        vm.performSkip(SkipAction.SET)                 // B skipped: never pending
        vm.getNext()
        assertTrue(vm.isRoundRest)
        assertEquals(listOf("A", "C"), vm.pendingRestLogs.map { it.task.name })
        vm.logPendingRestSets()
        assertEquals("Save your set and log C.", vm.logHelperText)
        assertTrue("the logger stays up for C", vm.loggerDoneTapped())
        assertEquals("C", vm.reviewLogTarget?.task?.name)
        assertEquals("Save your set and return to rest.", vm.logHelperText)
        done(vm)
        assertTrue(vm.isRest)
    }

    // MARK: - Skip scopes (IM-07 / IM-08)

    @Test fun testSkipExerciseInAGroupLeavesEveryLaterRoundToTheOthers() {
        val vm = makeVM(listOf(circuit(listOf("A", "B", "C"), rounds = 2, roundRest = 30)))
        vm.getNext()
        vm.performSkip(SkipAction.EXERCISE)            // B out
        assertEquals("C", vm.workoutTask.name)
        assertEquals(listOf(SetState.SKIPPED, SetState.SKIPPED), session.setStates("B"))
        vm.getNext()
        assertTrue(vm.isRoundRest)
        vm.getNext()
        assertEquals("A", vm.workoutTask.name)
        vm.getNext()
        assertEquals("B is passed over in round 2", "C", vm.workoutTask.name)
        vm.getNext()
        assertTrue(vm.isWorkoutComplete)
    }

    @Test fun testSkippingTheLastExerciseStillEndsTheRoundWithItsRest() {
        val vm = makeVM(listOf(circuit(listOf("A", "B"), rounds = 3, roundRest = 30)))
        vm.getNext()
        vm.performSkip(SkipAction.EXERCISE)            // B out, from round 1
        assertTrue(vm.isRoundRest)
        vm.getNext(); vm.getNext()                     // A#2 done
        assertTrue("the recovery between rounds stays", vm.isRoundRest)
        vm.getNext()
        assertEquals(3, vm.currentRound)
    }

    @Test fun testSkipRoundKeepsWhatWasDoneAndTheRecovery() {
        val vm = makeVM(listOf(circuit(listOf("A", "B", "C"), rounds = 2, roundRest = 30)))
        vm.getNext()
        vm.performSkip(SkipAction.ROUND)
        assertTrue(vm.isRoundRest)
        assertEquals(SetState.COMPLETED, session.setState("A", 1))
        assertNotEquals(SetState.COMPLETED, session.setState("C", 1))
        vm.getNext()
        assertEquals("A", vm.workoutTask.name)
        assertEquals(2, vm.currentRound)
    }

    @Test fun testOnlyWiderSkipsAskAndAStaleAnswerDoesNothing() {
        val vm = makeVM(listOf(circuit(listOf("A", "B"), rounds = 2)))
        vm.requestSkip(SkipAction.ROUND)
        val pending = vm.pendingSkip!!
        vm.pendingSkip = null
        vm.getNext()                                   // moved on meanwhile
        val before = session.progress.encodedJSON()
        vm.confirmSkip(pending)
        assertEquals(before, session.progress.encodedJSON())
        assertEquals("B", vm.workoutTask.name)
        vm.requestSkip(SkipAction.SET)
        assertNull("one set is skipped at once", vm.pendingSkip)
        assertEquals(2, vm.currentRound)
    }

    // MARK: - Interval completion (IM-08.13)

    @Test fun testBlockWaitsOnItsCompletionScreenAndLogsOnlyWhatWasPerformed() {
        val vm = makeVM(listOf(interval(IntervalMode.HIIT, listOf("A", "B")), row(movement("C"))))
        val runner = vm.intervalRunner!!
        advance(vm, by = runner.secondsRemaining + 1)
        vm.performSkip(SkipAction.INTERVAL_ROUND)      // A's first interval skipped
        repeat(12) { if (runner.phase != IntervalPhase.DONE) advance(vm, by = runner.secondsRemaining) }
        hop()
        val completion = vm.blockCompletion!!
        assertFalse(completion.isSkipped)
        assertTrue(completion.hasMore)
        assertEquals(listOf("A", "B"), completion.performed.map { it.task.name })
        assertEquals(listOf(listOf(2), listOf(1, 2)), completion.performed.map { it.sets })
        advance(vm, by = 600)
        assertNotNull("never moves on by itself", vm.blockCompletion)
        vm.logBlockMetrics()
        assertTrue(vm.loggerDoneTapped())
        assertEquals("B", vm.reviewLogTarget?.task?.name)
        done(vm)
        assertNotNull("back on the completion screen", vm.blockCompletion)
        vm.continueAfterBlock()
        assertEquals("C", vm.workoutTask.name)
    }

    @Test fun testSkippedBlockIsNeutralAndTheFinalBlockFinishesTheWorkout() {
        val vm = makeVM(listOf(interval(IntervalMode.HIIT, listOf("A"), rounds = 2)))
        vm.performSkip(SkipAction.BLOCK)
        assertEquals(true, vm.blockCompletion?.isSkipped)
        assertEquals(false, vm.blockCompletion?.hasMore)
        assertEquals(emptyList<InteractiveSessionViewModel.ReviewLogTarget>(), vm.blockCompletion?.performed)
        assertEquals(listOf(SetState.SKIPPED, SetState.SKIPPED), session.setStates("A"))
        vm.continueAfterBlock()
        assertTrue(vm.isWorkoutComplete)
        assertTrue("a skipped block had no celebration to repeat", vm.celebratesCompletion)
    }

    @Test fun testAmrapRecordsConfirmedPassesAndNoInventedReps() {
        val vm = makeVM(listOf(interval(IntervalMode.AMRAP, listOf("A", "B"), rounds = 1, window = 300)))
        val runner = vm.intervalRunner!!
        advance(vm, by = runner.secondsRemaining + 1)
        assertEquals(IntervalPhase.WORK, runner.phase)
        assertEquals(listOf(SkipAction.AMRAP_EXERCISE, SkipAction.BLOCK), vm.skipActions)
        repeat(5) { runner.confirmAmrapExercise() }    // A B A B A
        assertEquals(2, runner.roundsCompleted)
        advance(vm, by = runner.secondsRemaining)
        hop()
        assertEquals(List(3) { SetState.COMPLETED }, session.setStates("A"))
        assertEquals(List(2) { SetState.COMPLETED }, session.setStates("B"))
        assertNull("no score written as reps or weight", session.actualSetLogs["A"])
        assertEquals(listOf(listOf(1, 2, 3), listOf(1, 2)), vm.blockCompletion?.performed?.map { it.sets })
    }

    @Test fun testAmrapPassWithASkipIsNotARound() {
        val vm = makeVM(listOf(interval(IntervalMode.AMRAP, listOf("A", "B"), rounds = 1, window = 300)))
        val runner = vm.intervalRunner!!
        advance(vm, by = runner.secondsRemaining + 1)
        runner.confirmAmrapExercise()
        vm.performSkip(SkipAction.AMRAP_EXERCISE)
        assertEquals(0, runner.roundsCompleted)
        assertEquals(0, runner.currentExerciseIndex)
        assertEquals(2, runner.amrapPass)
    }

    /** iOS covers this in `UpNextDescriptorTests`: tapping Up Next on the final round ends the block. */
    @Test fun testUpNextOnTheFinalRoundEndsTheBlockOnItsCompletionScreen() {
        val vm = makeVM(listOf(interval(IntervalMode.HIIT, listOf("A"), rounds = 2), row(movement("Cool"))))
        val runner = vm.intervalRunner!!
        advance(vm, by = runner.secondsRemaining)
        vm.getNextExercise()                           // → round 2 work (final)
        assertEquals(2, runner.currentRound)
        assertEquals("Cool · 10 reps", vm.upNext?.title)
        vm.getNextExercise()                           // → ends the block
        hop()
        assertNotNull("it waits on the completion screen", vm.blockCompletion)
        vm.continueAfterBlock()
        assertNull(vm.intervalRunner)
        assertEquals("Cool", vm.workoutTask.name)
    }

    // MARK: - Pause (IM-13)

    @Test fun testMovingAroundWhilePausedStaysPausedAndEditsHold() {
        val vm = makeVM(listOf(row(movement("A", sets = 3)), row(movement("B"))))
        vm.toggleVideoState()
        vm.getNext()
        assertTrue(vm.isVideoPaused)
        vm.performSkip(SkipAction.SET)
        assertTrue(vm.isVideoPaused)
        vm.getPrevious()
        assertTrue(vm.isVideoPaused)
        advance(vm, by = 30)
        assertEquals(0, vm.setTimerSeconds)
        vm.pauseSession()
        assertTrue("pausing twice is still paused", vm.isVideoPaused)
        vm.toggleVideoState()
        assertFalse(vm.isVideoPaused)
    }

    @Test fun testSetsAlreadyDoneCannotBeEditedAway() {
        val vm = makeVM(listOf(row(movement("A", sets = 4))))
        vm.getNext(); vm.getNext()
        assertEquals(2, vm.minimumSetCount)
        assertEquals(SessionWorkoutEditor.Scope.SESSION_ONLY, vm.editScope)
    }

    // MARK: - Checkpoint (IM-14)

    @Test fun testReturningRestoresTheTimedSetPausedWithTheSameTimeLeft() {
        val rows = listOf(row(movement("Plank", sets = 2, seconds = 60)))
        val first = makeVM(rows)
        advance(first, by = 20)
        first.stop()
        advance(first, by = 500)
        val second = makeVM(rows, prep = 10)
        assertTrue(second.isVideoPaused)
        assertFalse(second.isPreparing)
        assertEquals(40, second.setTimerSeconds)
        second.toggleVideoState()
        advance(second, by = 10)
        assertEquals(30, second.setTimerSeconds)
    }

    @Test fun testReturningRestoresARestAndAPreparation() {
        val rows = listOf(row(movement("A", sets = 2, rest = 60)), row(movement("B")))
        val first = makeVM(rows, prep = 10)
        first.startWork()
        first.getNext()
        advance(first, by = 15)
        assertEquals(45, first.countdownSecondsRemaining)
        first.stop()
        advance(first, by = 100)
        val second = makeVM(rows, prep = 10)
        assertTrue(second.isSetRest)
        assertEquals(45, second.countdownSecondsRemaining)
        second.toggleVideoState()
        advance(second, by = 45)
        assertEquals(2, second.currentSetNumber)
        second.getNext()                               // → B's preparation
        assertTrue(second.isPreparing)
        advance(second, by = 4)
        second.stop()
        val third = makeVM(rows, prep = 10)
        assertTrue(third.isPreparing)
        assertTrue(third.isVideoPaused)
        assertEquals(6, third.countdownSecondsRemaining)
    }

    /** The playlist moved past the saved place: open on what's next. */
    @Test fun testProgressMadeElsewhereWinsOverTheCheckpoint() {
        val rows = listOf(row(movement("A", sets = 2)), row(movement("B")))
        val first = makeVM(rows, prep = 10)
        first.startWork()
        first.stop()
        session.markExerciseCompleted("A")
        val second = makeVM(rows, prep = 10)
        assertEquals("B", second.workoutTask.name)
        assertTrue(second.isPreparing)
        assertTrue(second.isVideoPaused)
        advance(second, by = 60)
        assertTrue("waits for Resume", second.isPreparing)
    }

    @Test fun testLeavingFromABlocksCompletionScreenComesBackPausedOnWhatFollows() {
        val rows = listOf(interval(IntervalMode.HIIT, listOf("A"), rounds = 2), row(movement("C")))
        val first = makeVM(rows, prep = 10)
        first.startWork()
        first.performSkip(SkipAction.BLOCK)
        assertNotNull(first.blockCompletion)
        first.stop()
        val intros = mutableListOf<String?>()
        val second = makeVM(rows, prep = 10) { event, done -> (event as? SessionCueEvent.PrepStarted)?.let { intros.add(it.intro) }; done() }
        assertNull(second.blockCompletion)
        assertEquals("C", second.workoutTask.name)
        assertTrue(second.isVideoPaused)
        assertTrue(second.isPreparing)
        second.toggleVideoState()
        assertEquals("prepared, without a second introduction", listOf<String?>(null), intros)
    }

    @Test fun testIntroductionIsGivenOnce() {
        val intros = mutableListOf<String?>()
        val vm = makeVM(listOf(row(movement("A")), row(movement("B"))), prep = 10) { event, done ->
            (event as? SessionCueEvent.PrepStarted)?.let { intros.add(it.intro) }; done()
        }
        vm.startWork()
        vm.getNext()
        assertEquals(2, intros.size)
        assertNotNull(intros[0])
        assertNull(intros[1])
    }

    // MARK: - End Workout (IM-15)

    @Test fun testEndWorkoutPausesAsksAndKeepsOnlyWhatWasDone() {
        val vm = makeVM(listOf(row(movement("A", sets = 2)), row(movement("B"))))
        vm.getNext()
        vm.requestEndWorkout()
        assertTrue(vm.isVideoPaused)
        assertTrue(vm.showEndConfirmation)
        vm.showEndConfirmation = false                 // Continue Workout
        assertTrue("waits for Resume", vm.isVideoPaused)
        vm.requestEndWorkout()
        vm.endWorkout()
        assertTrue(vm.isWorkoutComplete)
        assertTrue(vm.endedEarly)
        assertEquals(SetState.COMPLETED, session.setState("A", 1))
        assertNotEquals(SetState.COMPLETED, session.setState("A", 2))
        assertNotEquals(SetState.COMPLETED, session.setState("B", 1))
    }

    // MARK: - Panel, progress and controls

    @Test fun testPanelCollapsesAfterTenSecondsUnlessOpenedByHand() {
        val vm = makeVM(listOf(row(movement("A", sets = 2))))
        advance(vm, by = 9)
        assertFalse(vm.isPanelCollapsed)
        advance(vm, by = 1)
        assertTrue(vm.isPanelCollapsed)
        vm.togglePanel()
        advance(vm, by = 30)
        assertFalse(vm.isPanelCollapsed)
        vm.getNext()
        advance(vm, by = 10)
        assertTrue("a new set starts over", vm.isPanelCollapsed)
    }

    @Test fun testTransportFollowsTheState() {
        val side = movement("Lunge").copy(laterality = Laterality.UNILATERAL, unilateralPattern = UnilateralPattern.SEQUENTIAL)
        val vm = makeVM(listOf(row(movement("A", sets = 2, rest = 30)), row(side)), prep = 10)
        assertEquals(TransportMode.Preparing, vm.transportMode)
        assertFalse(vm.canGoPrevious)
        assertFalse(vm.showsProgress)
        vm.startWork()
        assertTrue(vm.showsProgress)
        assertEquals(TransportMode.Working("No Log"), vm.transportMode)
        vm.getNext()
        assertEquals(TransportMode.Resting, vm.transportMode)
        vm.getNext(); vm.getNext(); vm.startWork()
        assertEquals(TransportMode.SwitchingSides, vm.transportMode)
        vm.getNext()
        assertEquals(RestKind.BETWEEN_SIDES, vm.activeRestKind)
        assertEquals(5, vm.countdownSecondsRemaining)
        vm.getNext()
        assertEquals(TransportMode.Working("No Log"), vm.transportMode)
        vm.getPrevious()
        assertEquals("Previous goes back to the first side", TransportMode.SwitchingSides, vm.transportMode)
    }

    // MARK: - What the panels say (Visual Mockup Companion v1.0)

    @Test fun panelPositionCountsSetsOrRounds() {
        assertEquals("SET 1 OF 3", makeVM(listOf(row(movement("A", sets = 3)))).panelPositionText)
        assertEquals("ROUND 1 OF 4", makeVM(listOf(circuit(listOf("A", "B"), rounds = 4))).panelPositionText)
    }

    @Test fun restNamesTheMemberComingUp() {
        val vm = makeVM(listOf(circuit(listOf("A", "B"), rounds = 2, memberRest = 20)))
        vm.getNext()
        assertEquals(RestKind.BETWEEN_MEMBERS, vm.activeRestKind)
        assertEquals("Exercise 2 of 2", vm.restUpNextMemberText)
    }

    private fun cycles(row: TaskRow, sets: Int) = row.copy(task = row.task!!.copy(intervalSets = sets, intervalSetRestSeconds = 60))

    @Test fun intervalPositionAndTargetText() {
        val vm = makeVM(listOf(cycles(interval(IntervalMode.HIIT, listOf("A", "B"), work = 40, rest = 20, rounds = 2), sets = 3)))
        val runner = vm.intervalRunner!!
        runner.skip()
        assertEquals("Cycle 1 of 3 • Round 1 of 2", runner.positionText)
        assertEquals("HIIT works the whole interval", "40 Seconds", runner.targetText(runner.currentExercise!!))
        runner.skip()
        assertEquals(IntervalPhase.REST, runner.phase)
        assertEquals("Cycle 1 of 3 • Round 2 of 2", runner.upcomingPositionText)
        assertNull(runner.completedCycle)
        runner.skip(); runner.skip()
        assertEquals(IntervalPhase.BETWEEN_SETS_REST, runner.phase)
        assertEquals(1, runner.completedCycle)
        assertEquals("Cycle 2 of 3 • Round 1 of 2", runner.upcomingPositionText)
    }

    @Test fun emomRecoveryOffersNextInsteadOfSkip() {
        val vm = makeVM(listOf(interval(IntervalMode.EMOM, listOf("A", "B"), rounds = 4, window = 240)))
        val runner = vm.intervalRunner!!
        runner.skip()
        assertEquals("Cycle 1 of 2 • Round 1 of 4", runner.positionText)
        assertEquals("10 Reps", runner.targetText(runner.currentExercise!!))
        assertEquals(TransportMode.Interval, vm.transportMode)
        assertFalse(vm.isIntervalRecovery)
        runner.markEmomRoundDone()
        assertEquals(TransportMode.IntervalRest, vm.transportMode)
        assertTrue(vm.isIntervalRecovery)
        assertNull("round 2 is still cycle 1", runner.completedCycle)
    }

    @Test fun preparationFactsDescribeTheBlock() {
        val block = makeVM(listOf(cycles(interval(IntervalMode.HIIT, listOf("A", "B"), work = 40, rest = 20, rounds = 5), sets = 4)), prep = 10).preparationBlock!!
        assertEquals(listOf("5 Rounds (per cycle)", "4 Cycles", "40 Seconds Work", "20 Seconds Rest"), block.facts.map { "${it.value} ${it.label}" })
        assertEquals("1 Minute", block.cycleRest)
    }

    // MARK: - Interval coaching (IM-08.14)

    @Test fun testIntervalCoachSaysOnlyWhatFits() {
        val coach = IntervalCoach()
        fun spoken(total: Int, mode: IntervalMode = IntervalMode.HIIT): Map<Int, String> {
            val c = IntervalCoach.Context(mode, phaseSeconds = total, exercise = "Burpee")
            return (total - 1 downTo 1).mapNotNull { s -> coach.workTick(s, c)?.takeIf { it.level == 3 }?.let { s to it.lines[0] } }.toMap()
        }
        assertEquals(mapOf(10 to "Ten seconds remaining.", 3 to "3", 2 to "2", 1 to "1"), spoken(40))
        assertEquals("no ten-second warning in a Tabata interval", mapOf(3 to "3", 2 to "2", 1 to "1"), spoken(20))
        assertEquals(setOf(150, 60, 30, 10, 5, 4, 3, 2, 1), spoken(300, IntervalMode.AMRAP).keys)
        val last = IntervalCoach.Context(IntervalMode.TABATA, phaseSeconds = 10, exercise = "Burpee", isFinalRecovery = true)
        assertEquals(listOf("Final round complete. Recover."), coach.recoveryStarted(last).lines)
        assertNull("nothing follows, so nothing is counted in", coach.recoveryTick(3, last))
    }

    private companion object {
        const val START = 1_700_000_000_000L
    }
}

private typealias PrepCuePlayerOrNull = ((SessionCueEvent, () -> Unit) -> Unit)?
