package com.fitnesslink.fit.session

import com.fitnesslink.fit.model.ExecutionKind
import com.fitnesslink.fit.model.ExerciseReplacement
import com.fitnesslink.fit.model.ExerciseSide
import com.fitnesslink.fit.model.EmomMath
import com.fitnesslink.fit.model.IntervalMode
import com.fitnesslink.fit.model.IntervalPlan
import com.fitnesslink.fit.model.IntervalSideAssignment
import com.fitnesslink.fit.model.IntervalSideCue
import com.fitnesslink.fit.model.Laterality
import com.fitnesslink.fit.model.LogicalSetCount
import com.fitnesslink.fit.model.ModelGson
import com.fitnesslink.fit.model.MovementClassification
import com.fitnesslink.fit.model.SideExecution
import com.fitnesslink.fit.model.SideLogMerge
import com.fitnesslink.fit.model.TargetBasis
import com.fitnesslink.fit.model.TaskSetConfig
import com.fitnesslink.fit.model.UnilateralPattern
import com.fitnesslink.fit.model.WeightUnit
import com.fitnesslink.fit.model.WorkoutTask
import com.fitnesslink.fit.model.applyingClassification
import com.fitnesslink.fit.model.effectiveSideExecution
import com.fitnesslink.fit.model.effectiveSideRestSeconds
import com.fitnesslink.fit.model.effectiveSideTransitionSeconds
import com.fitnesslink.fit.model.effectiveTargetBasis
import com.fitnesslink.fit.model.executionKind
import com.fitnesslink.fit.model.hasOddAlternatingTarget
import com.fitnesslink.fit.model.isAlternating
import com.fitnesslink.fit.model.isSequential
import com.fitnesslink.fit.model.repsTargetLabel
import com.fitnesslink.fit.session.SessionTransitionEngine.Cursor
import com.fitnesslink.fit.session.SessionTransitionEngine.RestKind
import com.fitnesslink.fit.session.SessionTransitionEngine.Transition
import com.fitnesslink.fit.workouts.programming.ProgrammingSummary
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.Date

/**
 * Unilateral Exercise PRD (UE-01..UE-09): the classification snapshot, builder summaries, Replace
 * Exercise outcomes, interval side assignment, Right / Left logging state, sided history rows,
 * logical-set analytics and the Interactive Mode side transitions. Mirrors iOS
 * `UnilateralExerciseTests` (29 cases). Contract: fitnesslink-platform
 * docs/architecture/unilateral-exercise-prd.md.
 */
class UnilateralExerciseTests {

    @Before fun setUp() { WeightUnit.current = WeightUnit.LBS }
    @After fun tearDown() { WeightUnit.current = WeightUnit.LBS }

    // MARK: - Fixtures

    private fun task(
        id: String = "t1", sets: Int = 3, reps: Int = 10,
        kind: ExecutionKind = ExecutionKind.ORDINARY, timed: Boolean = false, seconds: Int = 30
    ): WorkoutTask {
        val t = WorkoutTask(
            id = id, name = id, isMovement = true, movementId = "m-$id", sets = sets,
            reps = if (timed) 0 else reps, usesDuration = timed, durationSeconds = if (timed) seconds else null
        )
        return when (kind) {
            ExecutionKind.ORDINARY -> t.copy(laterality = Laterality.BILATERAL)
            ExecutionKind.SEQUENTIAL -> t.copy(laterality = Laterality.UNILATERAL, unilateralPattern = UnilateralPattern.SEQUENTIAL)
            ExecutionKind.ALTERNATING -> t.copy(laterality = Laterality.UNILATERAL, unilateralPattern = UnilateralPattern.ALTERNATING)
        }
    }

    private fun engine(vararg tasks: WorkoutTask) = SessionTransitionEngine(tasks.mapIndexed { i, t -> t.copy(order = i) })

    // MARK: - Snapshot + kinds (UE-01)

    @Test fun wireDecodeOfSnapshotFields() {
        val json = """
            {"id":"t1","name":"Split Squat","laterality":"unilateral","unilateralPattern":"sequential",
             "targetBasis":"per_side","sideRestSeconds":30,"sideTransitionSeconds":10,
             "sideExecution":"alternate_rounds","exerciseRestSeconds":20}
        """.trimIndent()
        val t = ModelGson.instance.fromJson(json, WorkoutTask::class.java)
        assertEquals(Laterality.UNILATERAL, t.laterality)
        assertEquals(UnilateralPattern.SEQUENTIAL, t.unilateralPattern)
        assertEquals(TargetBasis.PER_SIDE, t.targetBasis)
        assertEquals(30, t.sideRestSeconds)
        assertEquals(10, t.sideTransitionSeconds)
        assertEquals(SideExecution.ALTERNATE_ROUNDS, t.sideExecution)
        assertEquals(20, t.exerciseRestSeconds)
        assertTrue(t.isSequential)
    }

    @Test fun legacyTaskWithoutLateralityIsOrdinary() {
        val t = task().copy(laterality = null)
        assertEquals(ExecutionKind.ORDINARY, t.executionKind)
        assertNull(t.effectiveTargetBasis)
        assertEquals("Reps", t.repsTargetLabel)
    }

    @Test fun defaultsPerKind() {
        val seq = task(kind = ExecutionKind.SEQUENTIAL)
        assertEquals(TargetBasis.PER_SIDE, seq.effectiveTargetBasis)
        assertEquals(0, seq.effectiveSideRestSeconds)
        assertEquals(5, seq.effectiveSideTransitionSeconds)
        assertEquals("Reps per Side", seq.repsTargetLabel)
        val alt = task(kind = ExecutionKind.ALTERNATING)
        assertEquals(TargetBasis.TOTAL, alt.effectiveTargetBasis)
        assertEquals("Total Reps", alt.repsTargetLabel)
    }

    @Test fun applyClassificationDropsSideFieldsForNonSequential() {
        val t = task(kind = ExecutionKind.SEQUENTIAL)
            .copy(sideRestSeconds = 30, sideExecution = SideExecution.ALTERNATE_ROUNDS)
            .applyingClassification(MovementClassification(Laterality.UNILATERAL, UnilateralPattern.ALTERNATING))
        assertTrue(t.isAlternating)
        assertNull(t.sideRestSeconds)
        assertNull(t.sideExecution)
    }

    @Test fun personalClassification() {
        assertEquals(Laterality.NOT_APPLICABLE, MovementClassification.personal(false, UnilateralPattern.SEQUENTIAL).laterality)
        val on = MovementClassification.personal(true, UnilateralPattern.ALTERNATING)
        assertEquals(Laterality.UNILATERAL, on.laterality)
        assertEquals(ExecutionKind.ALTERNATING, on.kind)
    }

    // MARK: - Summaries (UE-03)

    @Test fun summaries() {
        assertEquals("3 sets · 10 reps", ProgrammingSummary.exercise(task()))
        assertEquals("3 sets · 10 reps per side", ProgrammingSummary.exercise(task(kind = ExecutionKind.SEQUENTIAL)))
        assertEquals("3 sets · 20 total reps", ProgrammingSummary.exercise(task(reps = 20, kind = ExecutionKind.ALTERNATING)))
        assertEquals("1 set · 30 sec per side", ProgrammingSummary.exercise(task(sets = 1, kind = ExecutionKind.SEQUENTIAL, timed = true)))
        assertEquals("3 sets · 30 sec total", ProgrammingSummary.exercise(task(kind = ExecutionKind.ALTERNATING, timed = true)))
    }

    @Test fun oddAlternatingNotice() {
        assertTrue(task(reps = 11, kind = ExecutionKind.ALTERNATING).hasOddAlternatingTarget)
        assertFalse(task(reps = 10, kind = ExecutionKind.ALTERNATING).hasOddAlternatingTarget)
        assertFalse(task(reps = 11, kind = ExecutionKind.SEQUENTIAL).hasOddAlternatingTarget)
    }

    @Test fun sideTimingLine() {
        var t = task(kind = ExecutionKind.SEQUENTIAL)
        assertNull("default rest between sides is 0", ProgrammingSummary.sideTiming(t))
        t = t.copy(sideRestSeconds = 30)
        assertEquals("30 sec rest between sides", ProgrammingSummary.sideTiming(t))
        val timed = task(kind = ExecutionKind.SEQUENTIAL, timed = true)
        assertEquals("5 sec switch-side transition", ProgrammingSummary.sideTiming(timed))
    }

    // MARK: - Replace Exercise (UE-03.3)

    @Test fun compatibleReplacementKeepsPrescriptionButNeverWeight() {
        val t = task(sets = 2, reps = 10).copy(weightKg = 50)
        val (out, outcome) = ExerciseReplacement.apply(t, MovementClassification(Laterality.BILATERAL, null))
        assertEquals(ExerciseReplacement.Outcome.COMPATIBLE, outcome)
        assertEquals(2, out.sets)
        assertEquals(10, out.reps)
        assertNull(out.weightKg)
    }

    @Test fun incompatibleReplacementResetsToPreset() {
        val t = task(sets = 5, reps = 8)
        val (out, outcome) = ExerciseReplacement.apply(t, MovementClassification(Laterality.UNILATERAL, UnilateralPattern.SEQUENTIAL))
        assertEquals(ExerciseReplacement.Outcome.RESET, outcome)
        assertTrue(out.isSequential)
        assertEquals(3, out.sets)
        assertEquals(10, out.reps)
        assertEquals(TargetBasis.PER_SIDE, out.effectiveTargetBasis)
        assertEquals(3, out.setConfigs.size)
    }

    @Test fun sequentialToSequentialKeepsSideTiming() {
        val t = task(kind = ExecutionKind.SEQUENTIAL).copy(sideRestSeconds = 45)
        val (out, _) = ExerciseReplacement.apply(t, MovementClassification(Laterality.UNILATERAL, UnilateralPattern.SEQUENTIAL))
        assertEquals(45, out.sideRestSeconds)
    }

    // MARK: - Intervals (UE-04.3..04.6)

    @Test fun intervalSideAssignment() {
        assertEquals(ExerciseSide.RIGHT, IntervalSideAssignment.side(1))
        assertEquals(ExerciseSide.LEFT, IntervalSideAssignment.side(2))
        assertEquals(ExerciseSide.RIGHT, IntervalSideAssignment.side(3))
        assertEquals(3 to 2, IntervalSideAssignment.counts(5))
        assertEquals(20 to 20, IntervalSideAssignment.midpointSplit(40))
        assertEquals(23 to 22, IntervalSideAssignment.midpointSplit(45))
    }

    @Test fun unevenNoticeOnlyForOddAlternateRounds() {
        var t = task(kind = ExecutionKind.SEQUENTIAL).copy(sideExecution = SideExecution.ALTERNATE_ROUNDS)
        assertEquals(
            "This exercise has 5 assigned work intervals: 3 on the right side and 2 on the left side.",
            IntervalSideAssignment.unevenNotice(t, IntervalMode.HIIT, 5)
        )
        assertNull(IntervalSideAssignment.unevenNotice(t, IntervalMode.HIIT, 4))
        t = t.copy(sideExecution = SideExecution.WITHIN_INTERVAL)
        assertNull(IntervalSideAssignment.unevenNotice(t, IntervalMode.HIIT, 5))
    }

    @Test fun sideExecutionDefaults() {
        val t = task(kind = ExecutionKind.SEQUENTIAL)
        assertEquals(SideExecution.ALTERNATE_ROUNDS, t.effectiveSideExecution(IntervalMode.TABATA))
        assertEquals(SideExecution.WITHIN_INTERVAL, t.effectiveSideExecution(IntervalMode.HIIT))
        assertEquals(SideExecution.WITHIN_INTERVAL, t.effectiveSideExecution(IntervalMode.EMOM))
        assertNull(t.effectiveSideExecution(IntervalMode.AMRAP))
    }

    @Test fun intervalOccurrencesAcrossCycles() {
        val plan = IntervalPlan(
            mode = IntervalMode.HIIT, workSeconds = 40, restSeconds = 20, roundsPerSet = 5,
            sets = 1, betweenSetsRestSeconds = 60, windowSeconds = 0
        )
        // 5 rounds over 2 members: A gets 3, B gets 2.
        assertEquals(3, IntervalSideAssignment.occurrences(0, 2, plan))
        assertEquals(2, IntervalSideAssignment.occurrences(1, 2, plan))
        assertEquals(6, IntervalSideAssignment.occurrences(0, 2, plan.copy(sets = 2)))
    }

    @Test fun intervalSideCues() {
        var t = task(kind = ExecutionKind.SEQUENTIAL)
        assertEquals("Right side", IntervalSideCue.workStart(t, IntervalMode.HIIT, 1)?.spoken)
        assertTrue(IntervalSideCue.isMidpoint(t, IntervalMode.HIIT, 20, 40))
        assertFalse(IntervalSideCue.isMidpoint(t, IntervalMode.HIIT, 21, 40))
        assertEquals("Complete both sides", IntervalSideCue.workStart(t, IntervalMode.EMOM, 1)?.spoken)
        assertFalse("reps: the user decides", IntervalSideCue.isMidpoint(t, IntervalMode.EMOM, 30, 60))
        val timed = t.copy(usesDuration = true, durationSeconds = 20)
        assertEquals("20 seconds on each side", 40, EmomMath.workSeconds(timed, 60))
        assertEquals("never longer than the interval", 30, EmomMath.workSeconds(timed, 30))
        assertEquals("Right side", IntervalSideCue.workStart(timed, IntervalMode.EMOM, 1)?.spoken)
        assertTrue(IntervalSideCue.isMidpoint(timed, IntervalMode.EMOM, 20, 40))
        t = t.copy(sideExecution = SideExecution.ALTERNATE_ROUNDS)
        assertEquals("Left side", IntervalSideCue.workStart(t, IntervalMode.HIIT, 2)?.spoken)
        assertFalse(IntervalSideCue.isMidpoint(t, IntervalMode.HIIT, 20, 40))
        assertNull(IntervalSideCue.workStart(task(), IntervalMode.HIIT, 1))
    }

    // MARK: - Session progress sides (UE-05, UE-07)

    @Test fun partialSetAndCodableRoundTrip() {
        val p = SessionProgress()
        p.setSideRecord("t1", 1, ExerciseSide.RIGHT,
            SessionProgress.SideRecord(completed = true, values = TaskSetConfig(setNumber = 1, reps = 10), userModified = true))
        assertTrue(p.isPartial("t1", 1))
        val decoded = SessionProgress.decode(p.encodedJSON())
        assertNotNull(decoded)
        assertEquals(p, decoded)
        p.log("t1", 1)
        assertFalse("a completed logical set is not partial", p.isPartial("t1", 1))
    }

    @Test fun deleteSetShiftsSidePairs() {
        val p = SessionProgress()
        p.setSideRecord("t1", 1, ExerciseSide.RIGHT, SessionProgress.SideRecord(completed = true))
        p.setSideRecord("t1", 2, ExerciseSide.LEFT, SessionProgress.SideRecord(completed = true))
        p.setSetRPE("t1", 2, 8)
        p.removeIteration("t1", 1, 2)
        assertFalse(p.isSideCompleted("t1", 1, ExerciseSide.RIGHT))
        assertTrue(p.isSideCompleted("t1", 1, ExerciseSide.LEFT))
        assertEquals(8, p.setRPE("t1", 1))
        assertNull(p.sideRecord("t1", 2, ExerciseSide.LEFT))
    }

    @Test fun revertExerciseClearsSideCompletion() {
        val p = SessionProgress()
        p.setSideRecord("t1", 1, ExerciseSide.RIGHT,
            SessionProgress.SideRecord(completed = true, values = TaskSetConfig(setNumber = 1, reps = 9), userModified = true))
        p.revertExercise("t1", 1)
        assertFalse(p.isSideCompleted("t1", 1, ExerciseSide.RIGHT))
        assertEquals("values are kept", 9, p.sideRecord("t1", 1, ExerciseSide.RIGHT)?.values?.reps)
    }

    // MARK: - History rows + analytics (UE-09)

    @Test fun sequentialSetRecordsRightAndLeftRowsAndCountsOnce() {
        val t = task(sets = 1, kind = ExecutionKind.SEQUENTIAL)
        val p = SessionProgress()
        p.setSideRecord(t.id, 1, ExerciseSide.RIGHT,
            SessionProgress.SideRecord(completed = true, values = TaskSetConfig(setNumber = 1, reps = 10, weightKg = 25.0), userModified = true))
        p.setSideRecord(t.id, 1, ExerciseSide.LEFT,
            SessionProgress.SideRecord(completed = true, values = TaskSetConfig(setNumber = 1, reps = 10, weightKg = 20.0), userModified = true))
        p.log(t.id, 1)
        val rows = SessionHistoryRows.build(listOf(t), emptyMap(), p, mapOf(t.id to 1))
        assertEquals(listOf(ExerciseSide.RIGHT, ExerciseSide.LEFT), rows.map { it.side })
        assertEquals("right", rows.first().request("w", "u", Date()).side)
        val stats = WorkoutSummaryStats.build(listOf(t), rows, mapOf(t.id to 1), 60, 100)
        assertEquals("Right + Left is one logical set", 1, stats.setsCompleted)
        assertEquals(1, stats.exercisesCompleted)
        assertEquals(20, stats.totalReps)
        assertEquals("10×25 + 10×20, no unilateral multiplier", 450.0, stats.totalVolumeLbs!!, 0.001)
    }

    @Test fun partialSetCountsVolumeButNotTheSet() {
        val t = task(sets = 1, kind = ExecutionKind.SEQUENTIAL)
        val p = SessionProgress()
        p.setSideRecord(t.id, 1, ExerciseSide.RIGHT,
            SessionProgress.SideRecord(completed = true, values = TaskSetConfig(setNumber = 1, reps = 10, weightKg = 25.0), userModified = true))
        val rows = SessionHistoryRows.build(listOf(t), emptyMap(), p, mapOf(t.id to 1))
        assertEquals(listOf(ExerciseSide.RIGHT), rows.map { it.side })
        val stats = WorkoutSummaryStats.build(listOf(t), rows, mapOf(t.id to 1), 60, 50)
        assertEquals(0, stats.setsCompleted)
        assertEquals(0, stats.exercisesCompleted)
        assertEquals(250.0, stats.totalVolumeLbs!!, 0.001)
    }

    @Test fun ordinaryRowsUnchanged() {
        val t = task(sets = 2)
        val p = SessionProgress()
        p.complete(t.id, 1)
        p.complete(t.id, 2)
        val rows = SessionHistoryRows.build(listOf(t), emptyMap(), p, mapOf(t.id to 2))
        assertEquals(2, rows.size)
        assertTrue(rows.all { it.side == null })
        assertNull(rows[0].request("w", "u", Date()).side)
    }

    @Test fun logicalSetCount() {
        val rows = listOf(
            LogicalSetCount.Row(taskId = "a", set = 1, side = ExerciseSide.RIGHT, completed = true),
            LogicalSetCount.Row(taskId = "a", set = 1, side = ExerciseSide.LEFT, completed = true),
            LogicalSetCount.Row(taskId = "a", set = 2, side = ExerciseSide.RIGHT, completed = true),
            LogicalSetCount.Row(taskId = "b", set = 1, side = null, completed = true)
        )
        assertEquals(2, LogicalSetCount.completed(rows))
        assertEquals(1, LogicalSetCount.completedByTask(rows)["a"])
    }

    @Test fun combinedLogForSequentialSet() {
        val c = SideLogMerge.combined(
            TaskSetConfig(setNumber = 1, reps = 10, weightKg = 25.0),
            TaskSetConfig(setNumber = 1, reps = 8, weightKg = 20.0),
            1, 7
        )
        assertEquals(18, c.reps)
        assertEquals(25.0, c.weightKg!!, 0.001)
        assertEquals(7, c.rpe)
    }

    // MARK: - Interactive Mode (UE-08)

    /** With no side rest programmed the player allows five seconds to change sides (Interactive Mode PRD IM-05-FR-010). */
    @Test fun sequentialSetGoesRightThenLeft() {
        val e = engine(task(sets = 2, kind = ExecutionKind.SEQUENTIAL))
        assertEquals(Transition.Rest(5, RestKind.BETWEEN_SIDES, Transition.NextSet(Cursor(0, 1, side = ExerciseSide.LEFT))), e.next(Cursor(0, 1)))
        assertEquals(Transition.NextSet(Cursor(0, 2)), e.next(Cursor(0, 1, side = ExerciseSide.LEFT)))
        assertEquals(Transition.WorkoutComplete, e.next(Cursor(0, 2, side = ExerciseSide.LEFT)))
    }

    @Test fun restBetweenSidesAndSwitchTransition() {
        val reps = task(sets = 1, kind = ExecutionKind.SEQUENTIAL).copy(sideRestSeconds = 30)
        assertEquals(
            Transition.Rest(30, RestKind.BETWEEN_SIDES, Transition.NextSet(Cursor(0, 1, side = ExerciseSide.LEFT))),
            engine(reps).next(Cursor(0))
        )
        val timed = task(sets = 1, kind = ExecutionKind.SEQUENTIAL, timed = true)
        assertEquals(
            "timed sides use the 5 s switch-side transition by default",
            Transition.Rest(5, RestKind.BETWEEN_SIDES, Transition.NextSet(Cursor(0, 1, side = ExerciseSide.LEFT))),
            engine(timed).next(Cursor(0))
        )
    }

    @Test fun groupRestBetweenExercisesComesFromTheLead() {
        val a = task("A", sets = 1).copy(groupId = "g", isSuperset = true, rounds = 2, totalRounds = 2, exerciseRestSeconds = 20)
        val b = task("B", sets = 1).copy(groupId = "g")
        assertEquals(
            Transition.Rest(20, RestKind.BETWEEN_MEMBERS, Transition.Step(Cursor(1, 1, 1))),
            engine(a, b).next(Cursor(0, round = 1))
        )
    }

    @Test fun sequentialSupersetMemberFinishesBothSidesInTheRound() {
        val a = task("A", sets = 1, kind = ExecutionKind.SEQUENTIAL).copy(groupId = "g", isSuperset = true, rounds = 2, totalRounds = 2)
        val b = task("B", sets = 1).copy(groupId = "g")
        val e = engine(a, b)
        assertEquals(Transition.Rest(5, RestKind.BETWEEN_SIDES, Transition.NextSet(Cursor(0, 1, 1, ExerciseSide.LEFT))), e.next(Cursor(0, round = 1)))
        assertEquals(Transition.Step(Cursor(1, 1, 1)), e.next(Cursor(0, round = 1, side = ExerciseSide.LEFT)))
    }

    // MARK: - Copy

    // MARK: - Playlist / Workout Information wording (UE-07)

    @Test fun groupedChildrenReadPerRound() {
        assertEquals("10 reps per side per round · 16 lbs", ProgrammingSummary.groupMemberPerRound(task(kind = ExecutionKind.SEQUENTIAL).copy(weightKg = 16)))
        assertEquals("10 total reps per round", ProgrammingSummary.groupMemberPerRound(task(kind = ExecutionKind.ALTERNATING)))
    }

    @Test fun intervalMemberSideLine() {
        val seq = task(kind = ExecutionKind.SEQUENTIAL)
        assertEquals("Switch sides within interval", ProgrammingSummary.intervalSideLine(seq, IntervalMode.HIIT))
        assertEquals("Alternate sides each round", ProgrammingSummary.intervalSideLine(seq.copy(sideExecution = SideExecution.ALTERNATE_ROUNDS), IntervalMode.HIIT))
        assertEquals("Alternate sides", ProgrammingSummary.intervalSideLine(task(kind = ExecutionKind.ALTERNATING), IntervalMode.TABATA))
        assertNull(ProgrammingSummary.intervalSideLine(task(), IntervalMode.HIIT))
        assertNull(ProgrammingSummary.intervalSideLine(seq, IntervalMode.EMOM))
    }

    @Test fun sideExecutionCardDetail() {
        assertEquals("20 sec right side · 20 sec left side.", SideExecution.WITHIN_INTERVAL.detail(IntervalMode.HIIT, 40))
        assertEquals("40 sec on one side. Switch sides the next time this exercise appears.", SideExecution.ALTERNATE_ROUNDS.detail(IntervalMode.HIIT, 40))
        assertEquals("Complete Both Sides Within Interval", SideExecution.WITHIN_INTERVAL.title(IntervalMode.EMOM))
    }

    @Test fun sessionReplaceAppliesClassificationAndClearsWeight() {
        val t = task(sets = 5, reps = 8).copy(weightKg = 60)
        val item = com.fitnesslink.fit.model.MovementLibraryItem(id = "m2", name = "Split Squat",
            classification = MovementClassification(Laterality.UNILATERAL, UnilateralPattern.SEQUENTIAL))
        val out = com.fitnesslink.fit.model.SessionMovementOverride(item).apply(t)
        assertEquals("Split Squat", out.name)
        assertTrue(out.isSequential)
        assertEquals(3, out.sets)
        assertEquals(10, out.reps)
        assertNull(out.weightKg)
    }

    @Test fun finishDialogCopy() {
        assertEquals("Finish workout?", SessionFinishRule.title)
        assertEquals(
            "You still have incomplete exercises. Your completed exercises and logged metrics will be saved.",
            SessionFinishRule.message(2)
        )
        assertEquals("Continue Workout", SessionFinishRule.continueLabel)
        assertEquals("Finish Workout", SessionFinishRule.finishAnywayLabel)
    }
}
