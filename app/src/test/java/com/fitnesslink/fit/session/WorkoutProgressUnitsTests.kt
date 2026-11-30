package com.fitnesslink.fit.session

import com.fitnesslink.fit.model.IntervalMode
import com.fitnesslink.fit.model.WorkoutTask
import com.fitnesslink.fit.session.SessionFixtures.group
import com.fitnesslink.fit.session.SessionFixtures.indexed
import com.fitnesslink.fit.session.SessionFixtures.movement
import com.fitnesslink.fit.session.SessionFixtures.restTask
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Master Workout PRD §26 — progress units (contract §11). Same numbers as iOS `WorkoutProgressUnitsTests`. */
class WorkoutProgressUnitsTests {

    private fun tabata(ids: List<String>, group: String, rounds: Int = 8, cycles: Int = 1): List<WorkoutTask> =
        ids.mapIndexed { i, id ->
            var t = movement(id, group = group).copy(isInterval = true)
            if (i == 0) t = t.copy(intervalMode = IntervalMode.TABATA, intervalWorkSeconds = 20, intervalRestSeconds = 10,
                rounds = rounds, totalRounds = rounds, intervalSets = cycles)
            t
        }

    private fun hiit(ids: List<String>, group: String, rounds: Int, cycles: Int): List<WorkoutTask> =
        ids.mapIndexed { i, id ->
            var t = movement(id, group = group).copy(isInterval = true)
            if (i == 0) t = t.copy(intervalMode = IntervalMode.HIIT, intervalWorkSeconds = 30, intervalRestSeconds = 15,
                rounds = rounds, totalRounds = rounds, intervalSets = cycles, intervalSetRestSeconds = 60)
            t
        }

    private fun emom(ids: List<String>, group: String, totalRounds: Int): List<WorkoutTask> =
        ids.mapIndexed { i, id ->
            var t = movement(id, group = group).copy(isInterval = true)
            if (i == 0) t = t.copy(intervalMode = IntervalMode.EMOM, intervalWorkSeconds = 60, rounds = totalRounds, totalRounds = totalRounds)
            t
        }

    private fun amrap(ids: List<String>, group: String): List<WorkoutTask> =
        ids.mapIndexed { i, id ->
            var t = movement(id, group = group).copy(isInterval = true)
            if (i == 0) t = t.copy(intervalMode = IntervalMode.AMRAP, intervalWindowSeconds = 600)
            t
        }

    private fun tally(tasks: List<WorkoutTask>, progress: SessionProgress, required: Map<String, Int> = SessionProgress.requiredIterations(tasks)) =
        WorkoutProgressUnits.tally(tasks, progress, required)

    @Test fun individualExerciseIsOneUnitPerSet() {
        val tasks = indexed(listOf(movement("A", sets = 3), restTask("r", 60), movement("B", sets = 2)))
        val p = SessionProgress()
        p.complete("A", 1); p.complete("A", 2)
        val t = tally(tasks, p)
        assertEquals("rest is excluded", 5, t.total)
        assertEquals(2, t.completed)
        assertEquals(40, t.percent)
    }

    @Test fun supersetAndCircuitCountEachExerciseEntryPerRound() {
        val tasks = indexed(group(listOf("A", "B"), "s", rounds = 4) + group(listOf("C", "D", "E"), "c", rounds = 3, circuit = true))
        val p = SessionProgress()
        p.complete("A", 1); p.complete("B", 1); p.complete("A", 2)
        val blocks = WorkoutProgressUnits.blocks(tasks, p, SessionProgress.requiredIterations(tasks))
        assertEquals(listOf(WorkoutProgressUnits.Kind.SUPERSET, WorkoutProgressUnits.Kind.CIRCUIT), blocks.map { it.kind })
        assertEquals(8, blocks[0].total)
        assertEquals(3, blocks[0].completed)
        assertEquals(9, blocks[1].total)
    }

    @Test fun tabataAndHiitAreOneUnitPerWorkIntervalNTimesC() {
        val tab = indexed(tabata(listOf("A", "B"), "t", rounds = 8, cycles = 2))
        val required = SessionProgress.requiredIterations(tab)
        assertEquals("each member owns its share × cycles", mapOf("A" to 8, "B" to 8), required)
        assertEquals(16, tally(tab, SessionProgress()).total)

        val h = indexed(hiit(listOf("A", "B", "C"), "h", rounds = 3, cycles = 3))
        assertEquals(mapOf("A" to 3, "B" to 3, "C" to 3), SessionProgress.requiredIterations(h))
        assertEquals("HIIT 3 rounds × 3 cycles", 9, tally(h, SessionProgress()).total)

        // Uneven: N = 5, E = 2 → 3 + 2 per cycle.
        val uneven = indexed(hiit(listOf("A", "B"), "u", rounds = 5, cycles = 2))
        assertEquals(mapOf("A" to 6, "B" to 4), SessionProgress.requiredIterations(uneven))
        assertEquals(10, tally(uneven, SessionProgress()).total)
    }

    @Test fun emomIsOneUnitPerRound() {
        val tasks = indexed(emom(listOf("A", "B"), "e", totalRounds = 6))
        val p = SessionProgress()
        p.complete("A", 1); p.complete("B", 1)
        val t = tally(tasks, p)
        assertEquals(6, t.total)
        assertEquals(2, t.completed)
    }

    @Test fun amrapIsOneUnitForTheWholeBlock() {
        val tasks = indexed(amrap(listOf("A", "B", "C"), "a"))
        val required = SessionProgress.requiredIterations(tasks)
        val p = SessionProgress()
        assertEquals(1, tally(tasks, p, required).total)
        p.completeExercise("A", required.getValue("A"))
        assertEquals("partial AMRAP is not complete", 0, tally(tasks, p, required).completed)
        for (id in listOf("B", "C")) p.completeExercise(id, required.getValue(id))
        assertEquals(1, tally(tasks, p, required).completed)
    }

    @Test fun mixedWorkoutMatchesThePrdReference() {
        // PRD §26.5: individual 3 + superset 8 + HIIT 9 + EMOM 6 + AMRAP 1 = 27 units.
        val tasks = indexed(
            listOf(movement("I", sets = 3)) + group(listOf("S1", "S2"), "s", rounds = 4) +
                hiit(listOf("H1", "H2", "H3"), "h", rounds = 3, cycles = 3) + emom(listOf("E1", "E2"), "e", totalRounds = 6) +
                amrap(listOf("A1"), "a") + listOf(restTask("r", 90))
        )
        val p = SessionProgress()
        p.completeExercise("I", 3)
        p.complete("S1", 1); p.complete("S2", 1); p.complete("S1", 2); p.complete("S2", 2)
        val t = tally(tasks, p)
        assertEquals(27, t.total)
        assertEquals(7, t.completed)
        assertEquals(26, t.percent)
    }

    @Test fun manualCompletionCountsAndNothingIsCountedTwice() {
        val tasks = indexed(listOf(movement("A", sets = 3)))
        val p = SessionProgress()
        p.completeExercise("A", 3)
        p.complete("A", 2) // re-completing the same set
        p.log("A", 2)
        assertEquals(3, tally(tasks, p).completed)
        assertTrue(tally(tasks, p).isComplete)
        assertEquals(100, tally(tasks, p).percent)
    }

    @Test fun sessionAddsAndRemovesChangeTheDenominatorAndProgressMayDecrease() {
        val tasks = indexed(listOf(movement("A", sets = 2)))
        val p = SessionProgress()
        p.completeExercise("A", 2)
        assertEquals(100, tally(tasks, p).percent)
        // + Add Set (session-only): 3 sets now required.
        val added = mapOf("A" to 3)
        assertEquals(3, tally(tasks, p, added).total)
        assertEquals("percent never shows 100 while a unit is left", 67, tally(tasks, p, added).percent)
        // An exercise added during the session.
        val more = indexed(tasks + movement("B", sets = 2))
        assertEquals(4, tally(more, p).total)
        assertEquals(50, tally(more, p).percent)
    }

    @Test fun percentIsCappedAt99UntilEveryUnitIsDone() {
        val t = WorkoutProgressUnits.Tally(completed = 199, total = 200)
        assertEquals(99, t.percent)
        assertFalse(t.isComplete)
        assertEquals(0, WorkoutProgressUnits.Tally(0, 0).percent)
    }

    @Test fun finishNeedsOneCompletedActivity() {
        assertFalse(PlaylistGuidance.canFinish(WorkoutProgressUnits.Tally(0, 10)))
        assertTrue(PlaylistGuidance.canFinish(WorkoutProgressUnits.Tally(1, 10)))
    }

    @Test fun skippedAndIncompleteEntriesDoNotCount() {
        val tasks = indexed(listOf(movement("A", sets = 3)))
        val p = SessionProgress()
        p.complete("A", 1); p.skipSet("A", 2); p.skipRemaining("A", 3, 3)
        assertEquals(1, tally(tasks, p).completed)
    }
}
