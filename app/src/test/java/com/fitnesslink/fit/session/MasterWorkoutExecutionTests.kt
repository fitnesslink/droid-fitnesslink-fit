package com.fitnesslink.fit.session

import com.fitnesslink.fit.model.IntervalMath
import com.fitnesslink.fit.model.IntervalMode
import com.fitnesslink.fit.model.IntervalPhase
import com.fitnesslink.fit.model.IntervalSequence
import com.fitnesslink.fit.model.TaskRow
import com.fitnesslink.fit.model.TaskSetConfig
import com.fitnesslink.fit.model.WorkoutTask
import com.fitnesslink.fit.session.SessionFixtures.group
import com.fitnesslink.fit.session.SessionFixtures.indexed
import com.fitnesslink.fit.session.SessionFixtures.movement
import com.fitnesslink.fit.workouts.WorkoutInfoText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Master Workout PRD execution area (§6 runner sequencing, §25–27 Playlist guidance, §24 QSR-05,
 * §29 unconfirmed copy, §31 Home card, §32 mode switching, §22 Workout Information copy).
 */
class MasterWorkoutExecutionTests {

    // MARK: - Runner sequencing (PRD §6, §15.4)

    private class Clock(var now: Long = 1_700_000_000_000L)

    private fun intervalRow(
        mode: IntervalMode, members: Int, rounds: Int, cycles: Int = 1, work: Int = 20, rest: Int = 10,
        cycleRest: Int = 60, sequence: IntervalSequence? = null
    ): TaskRow {
        val lead = WorkoutTask(
            id = "m1", name = "M1", isMovement = true, movementId = "x1", isInterval = true, groupId = "g",
            intervalMode = mode, intervalWorkSeconds = work, intervalRestSeconds = rest, rounds = rounds, totalRounds = rounds,
            intervalSets = cycles, intervalSetRestSeconds = cycleRest, intervalSequence = sequence
        )
        val others = (2..members).map { WorkoutTask(id = "m$it", name = "M$it", isMovement = true, movementId = "x$it", isInterval = true, groupId = "g") }
        return TaskRow(task = lead, advanced = "Interval", totalRounds = rounds, isInterval = true, intervalMode = mode, advancedTasks = others)
    }

    /** Runs the block to the end; returns (member index per WORK phase, elapsed seconds excluding prepare). */
    private fun run(row: TaskRow): Pair<List<Int>, Int> {
        val clock = Clock()
        val runner = IntervalRunner(row, prepareSeconds = 0) { clock.now }
        runner.start()
        val start = clock.now
        val members = mutableListOf<Int>()
        var steps = 0
        while (runner.phase != IntervalPhase.DONE && steps < 10_000) {
            if (runner.phase == IntervalPhase.WORK) members.add(runner.currentExerciseIndex)
            clock.now += runner.secondsRemaining * 1000L
            runner.reconcile(clock.now)
            steps += 1
        }
        return members to ((clock.now - start) / 1000).toInt()
    }

    @Test fun alternateSequenceRestartsAtTheFirstExerciseEveryCycle() {
        // N = 5, E = 2, C = 2: A B A B A | A B A B A (restart, not B A B A B).
        val (members, _) = run(intervalRow(IntervalMode.HIIT, members = 2, rounds = 5, cycles = 2, sequence = IntervalSequence.ALTERNATE))
        assertEquals(listOf(0, 1, 0, 1, 0, 0, 1, 0, 1, 0), members)
    }

    @Test fun sequentialSequencePlaysEachExercisesShareBackToBack() {
        // N = 8, E = 3 sequential: 3 + 3 + 2 consecutive intervals per cycle.
        val (members, _) = run(intervalRow(IntervalMode.TABATA, members = 3, rounds = 8, cycles = 2, sequence = IntervalSequence.SEQUENTIAL))
        val cycle = listOf(0, 0, 0, 1, 1, 1, 2, 2)
        assertEquals(cycle + cycle, members)
    }

    @Test fun nullSequenceIsAlternate() {
        val (members, _) = run(intervalRow(IntervalMode.TABATA, members = 2, rounds = 4))
        assertEquals(listOf(0, 1, 0, 1), members)
    }

    @Test fun nextExerciseFollowsTheSequence() {
        val clock = Clock()
        val runner = IntervalRunner(intervalRow(IntervalMode.HIIT, members = 2, rounds = 4, sequence = IntervalSequence.SEQUENTIAL), prepareSeconds = 0) { clock.now }
        runner.start()
        assertEquals("m1", runner.currentExercise?.id)
        assertEquals("sequential: round 2 is still the first exercise", "m1", runner.nextExercise?.id)
        clock.now += runner.secondsRemaining * 1000L; runner.reconcile(clock.now) // → rest after round 1
        clock.now += runner.secondsRemaining * 1000L; runner.reconcile(clock.now) // → work round 2
        assertEquals("m1", runner.currentExercise?.id)
        assertEquals("m2", runner.nextExercise?.id)
    }

    @Test fun runnerElapsedEqualsIntervalMathTotals() {
        // Tabata 1 cycle 4:00, 2 cycles B60 9:00, 3 cycles 14:00; HIIT W30 R15 N3 C3 B60 8:00.
        val cases = listOf(
            intervalRow(IntervalMode.TABATA, members = 2, rounds = 8, cycles = 1) to 240,
            intervalRow(IntervalMode.TABATA, members = 2, rounds = 8, cycles = 2) to 540,
            intervalRow(IntervalMode.TABATA, members = 3, rounds = 8, cycles = 3, sequence = IntervalSequence.SEQUENTIAL) to 840,
            intervalRow(IntervalMode.HIIT, members = 3, rounds = 3, cycles = 3, work = 30, rest = 15) to 480
        )
        for ((row, expected) in cases) {
            val plan = IntervalMath.plan(row.task!!, row.totalRounds, row.intervalMode)
            assertEquals(expected, IntervalMath.blockSeconds(plan))
            assertEquals("runner elapsed == IntervalMath total", expected, run(row).second)
        }
    }

    @Test fun leavingEarlyCreditsOnlyTheIntervalsEachMemberPlayed() {
        val clock = Clock()
        val runner = IntervalRunner(intervalRow(IntervalMode.HIIT, members = 2, rounds = 4, cycles = 2, sequence = IntervalSequence.SEQUENTIAL), prepareSeconds = 0) { clock.now }
        runner.start()
        // Play 3 work intervals (A A B), landing in the rest after the third.
        repeat(5) { clock.now += runner.secondsRemaining * 1000L; runner.reconcile(clock.now) }
        assertEquals(IntervalPhase.REST, runner.phase)
        assertEquals(3, runner.workIntervalsPlayed)
        assertEquals(mapOf("m1" to 2, "m2" to 1), IntervalOccurrences.playedByMember(runner.memberTasks.map { it.id }, runner.sequenceOrder, runner.workIntervalsPlayed))
    }

    @Test fun playedByMemberWrapsAtTheCycle() {
        val order = listOf(0, 1, 0)
        assertEquals(mapOf("a" to 4, "b" to 2), IntervalOccurrences.playedByMember(listOf("a", "b"), order, 6))
        assertEquals(listOf(4, 2), IntervalOccurrences.occurrences(2, 3, 2))
    }

    // MARK: - Flexible Up Next (PRD §27)

    private val order = listOf("squat", "rdl", "bench", "row")

    @Test fun upNextIsTheFirstIncompleteExerciseExcludingCurrent() {
        val done = mutableSetOf<String>()
        var b = PlaylistGuidance.badges(order, { done.contains(it) }, focus = null)
        assertNull("nothing selected yet", b.currentTaskId)
        assertEquals("squat", b.upNextTaskId)

        b = PlaylistGuidance.badges(order, { done.contains(it) }, focus = "squat")
        assertEquals("squat", b.currentTaskId)
        assertEquals("rdl", b.upNextTaskId)

        // Skip ahead to bench: squat stays incomplete and becomes Up Next; order is untouched.
        b = PlaylistGuidance.badges(order, { done.contains(it) }, focus = "bench")
        assertEquals("bench", b.currentTaskId)
        assertEquals("squat", b.upNextTaskId)
    }

    @Test fun completingTheCurrentExerciseClearsItAndEverythingDoneRemovesUpNext() {
        val done = mutableSetOf("squat")
        val b = PlaylistGuidance.badges(order, { done.contains(it) }, focus = "squat")
        assertNull("a complete exercise is not current", b.currentTaskId)
        assertEquals("rdl", b.upNextTaskId)
        done.addAll(order)
        val all = PlaylistGuidance.badges(order, { done.contains(it) }, focus = "row")
        assertNull(all.currentTaskId)
        assertNull(all.upNextTaskId)
    }

    @Test fun activityDrivesReplaceProtection() {
        val p = SessionProgress()
        assertEquals(PlaylistGuidance.ExerciseActivity.NONE, PlaylistGuidance.activity("A", p, 3, null))
        p.setDraft("A", 1, TaskSetConfig(setNumber = 1, reps = 10), userModified = false)
        assertEquals("untouched prefill is not user-entered", PlaylistGuidance.ExerciseActivity.NONE, PlaylistGuidance.activity("A", p, 3, null))
        p.setDraft("A", 1, TaskSetConfig(setNumber = 1, reps = 12), userModified = true)
        assertEquals(PlaylistGuidance.ExerciseActivity.UNCONFIRMED_METRICS, PlaylistGuidance.activity("A", p, 3, null))
        assertTrue(PlaylistGuidance.canReplace(PlaylistGuidance.ExerciseActivity.UNCONFIRMED_METRICS))
        p.complete("A", 2)
        assertEquals(PlaylistGuidance.ExerciseActivity.PERFORMED, PlaylistGuidance.activity("A", p, 3, null))
        assertTrue(!PlaylistGuidance.canReplace(PlaylistGuidance.ExerciseActivity.PERFORMED))
    }

    // MARK: - Unconfirmed entries copy (PRD §29.3)

    @Test fun unconfirmedTitlesFollowTheActivityType() {
        assertEquals("You Have Unconfirmed Sets", UnconfirmedEntriesCopy.title(UnconfirmedEntriesCopy.kind(listOf("", ""))))
        assertEquals("Review Rounds", UnconfirmedEntriesCopy.reviewLabel(UnconfirmedEntriesCopy.kind(listOf("g1", "g2"))))
        assertEquals("You Have Unconfirmed Entries", UnconfirmedEntriesCopy.title(UnconfirmedEntriesCopy.kind(listOf("", "g1"))))
        assertEquals("Finish Without Completing", UnconfirmedEntriesCopy.FINISH_LABEL)
    }

    @Test fun partialWorkoutHeadlineNeverClaimsCompletion() {
        fun stats(percent: Int?, missed: List<MissedExercise>?) =
            WorkoutSummaryStats(600, 1, 3, 30, null, missed, percent, null)
        assertEquals("WORKOUT FINISHED", WorkoutSummaryLayout.headline(stats(60, null)))
        assertEquals("WORKOUT FINISHED", WorkoutSummaryLayout.headline(stats(100, listOf(MissedExercise("t", "Row", 1, 3)))))
        assertEquals("WORKOUT COMPLETE ✓", WorkoutSummaryLayout.headline(stats(100, emptyList())))
    }

    // MARK: - QSR-05 (PRD §24.4)

    private fun log(n: Int, reps: Int) = TaskSetConfig(setNumber = n, reps = reps)

    @Test fun reusableCircuitUsesTheHighestCompletedRoundCount() {
        // 3 full rounds + one extra Goblet Squat → 4 programmed rounds.
        val squat = movement("squat", group = "c"); val row = movement("row", group = "c"); val plank = movement("plank", group = "c")
        val block = TaskRow(task = squat, advanced = "Circuit", rounds = "1 rounds", totalRounds = 1, isCircuit = true, advancedTasks = listOf(row, plank))
        val logs = mapOf(
            "squat" to listOf(log(1, 10), log(2, 10), log(3, 10), log(4, 10)),
            "row" to listOf(log(1, 12), log(2, 12), log(3, 12))
        )
        // Plank was ticked done for rounds 1–3 without values.
        val completed = mapOf("plank" to listOf(1, 2, 3))
        val mirrored = QuickStartPlan.mirrorLogs(block, completed = { completed[it] ?: emptyList() }) { logs[it] ?: emptyList() }
        assertEquals(4, mirrored.totalRounds)
        assertEquals(4, mirrored.task?.rounds)
        assertEquals(listOf(4, 4), mirrored.advancedTasks.map { it.rounds })
        assertEquals(4, QuickStartPlan.reusableRounds(listOf(listOf(1, 2, 3, 4), listOf(1, 2, 3), listOf(1, 2, 3))))
        assertEquals("never below 1", 1, QuickStartPlan.reusableRounds(listOf(emptyList())))
    }

    @Test fun historyKeepsActualPartialRounds() {
        // The reusable plan says 4 rounds, but the session's entries are still 4 / 3 / 3.
        val tasks = indexed(group(listOf("squat", "row", "plank"), "c", rounds = 4, circuit = true))
        val p = SessionProgress()
        for (r in 1..4) p.log("squat", r)
        for (r in 1..3) { p.log("row", r); p.complete("plank", r) }
        val rows = SessionHistoryRows.build(tasks, emptyMap(), p, SessionProgress.requiredIterations(tasks))
        val perTask = rows.filter { it.isPerformed }.groupingBy { it.task.id }.eachCount()
        assertEquals(mapOf("squat" to 4, "row" to 3, "plank" to 3), perTask)
    }

    // MARK: - Mode switching (PRD §32.3)

    @Test fun resumeRestartsTheCurrentBlockWhenNothingInItWasConfirmed() {
        val tasks = indexed(listOf(movement("A", sets = 2)) + group(listOf("B", "C"), "s", rounds = 3))
        val required = SessionProgress.requiredIterations(tasks)
        val p = SessionProgress()
        // Typed into the superset (a draft is not confirmed) while A is untouched.
        p.setDraft("C", 1, TaskSetConfig(setNumber = 1, reps = 9), userModified = true)
        val c = p.resumeCursor(tasks, required, focusTaskId = "C")
        assertEquals("block start (B, round 1)", SessionTransitionEngine.Cursor(1, 1, 1), c)
    }

    @Test fun resumeContinuesAtTheFirstIncompleteEntryOfTheCurrentBlock() {
        val tasks = indexed(listOf(movement("A", sets = 3)) + group(listOf("B", "C"), "s", rounds = 3))
        val required = SessionProgress.requiredIterations(tasks)
        val p = SessionProgress()
        p.complete("B", 1); p.complete("C", 1); p.complete("B", 2)
        assertEquals(SessionTransitionEngine.Cursor(2, 1, 2), p.resumeCursor(tasks, required, focusTaskId = "B"))
        // Bench-press example: set 1 confirmed → resume at set 2.
        p.complete("A", 1)
        assertEquals(SessionTransitionEngine.Cursor(0, 2, 1), p.resumeCursor(tasks, required, focusTaskId = "A"))
        // No focus → the workout's first upcoming entry.
        assertEquals(SessionTransitionEngine.Cursor(0, 2, 1), p.resumeCursor(tasks, required, focusTaskId = null))
    }

    // MARK: - Home resume card (PRD §31.4)

    @Test fun resumeCardShowsLiveElapsedProgressAndStatus() {
        val entry = InProgressSessionEntry("s1", "w1", "Full Body Dumbbell Strength", 40, 0, SessionMode.PLAYLIST, startedAt = 0)
        val paused = ResumeCardModel.from(entry, nowMs = 0, live = Triple(24 * 60 + 18, false, 45))
        assertEquals("Workout Paused", paused.statusTitle)
        assertEquals("24:18", paused.elapsedText)
        assertEquals(45, paused.percent)
        val running = ResumeCardModel.from(entry, nowMs = 0, live = Triple(3909, true, 45))
        assertEquals("Workout in Progress", running.statusTitle)
        assertEquals("1:05:09", running.elapsedText)
        val stored = ResumeCardModel.from(entry, nowMs = 90_000, live = null)
        assertEquals("1:30", stored.elapsedText)
        assertEquals(40, stored.percent)
    }

    // MARK: - Workout Information copy (PRD §22)

    @Test fun workoutInformationLines() {
        assertEquals("50 min · 15 exercises · Home", WorkoutInfoText.metaLine("50 min", 15, "Home"))
        assertEquals("1 exercise", WorkoutInfoText.metaLine("", 1, ""))
        assertEquals("Beginner – Intermediate", WorkoutInfoText.levels(listOf("Intermediate", "Beginner"), ""))
        assertEquals("Advanced", WorkoutInfoText.levels(emptyList(), "Advanced"))
        assertEquals("Delete “Leg Day”?", WorkoutInfoText.deleteTitle("Leg Day"))
        val uniform = movement("A", sets = 2).copy(sameAcrossSets = false, setConfigs = listOf(log(1, 10), log(2, 10)))
        val ranged = uniform.copy(setConfigs = listOf(log(1, 12), log(2, 8)))
        assertTrue(!WorkoutInfoText.setsDiffer(uniform))
        assertTrue(WorkoutInfoText.setsDiffer(ranged))
    }
}
