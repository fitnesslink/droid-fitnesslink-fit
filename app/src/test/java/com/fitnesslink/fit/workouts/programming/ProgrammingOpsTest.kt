package com.fitnesslink.fit.workouts.programming

import com.fitnesslink.fit.model.ExerciseGroupType
import com.fitnesslink.fit.model.IntervalMode
import com.fitnesslink.fit.model.IntervalSequence
import com.fitnesslink.fit.model.ModelGson
import com.fitnesslink.fit.model.ProgramMetric
import com.fitnesslink.fit.model.TaskRow
import com.fitnesslink.fit.model.TaskSetConfig
import com.fitnesslink.fit.model.WorkoutTask
import com.fitnesslink.fit.workouts.WorkoutTaskInputs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Master Workout PRD §10, §11, §13–15 — programming card, grouping, ungroup, rounds, interval timing. */
class ProgrammingOpsTest {

    private fun exercise(
        id: String, sets: Int = 3, reps: Int = 10, weight: Int? = null, rest: Int = 0,
        perSet: List<TaskSetConfig>? = null, instructions: String? = null, metrics: List<ProgramMetric>? = null
    ): WorkoutTask {
        val base = WorkoutTask(
            id = id, name = id, isMovement = true, sets = sets, reps = reps, weightKg = weight, restSeconds = rest,
            instructions = instructions, programmedMetrics = metrics,
            sameAcrossSets = perSet == null
        )
        return base.copy(setConfigs = perSet ?: (1..sets).map { ProgrammingOps.uniformConfig(base, it) })
    }

    private fun cfg(n: Int, reps: Int, weight: Double? = null) = TaskSetConfig(id = "c$n-$reps", setNumber = n, reps = reps, weightKg = weight)

    private fun block(type: ExerciseGroupType, vararg members: WorkoutTask, rounds: Int = 3): TaskRow {
        val flags = { t: WorkoutTask -> t.copy(groupId = "g", isSuperset = type == ExerciseGroupType.Superset, isCircuit = type == ExerciseGroupType.Circuit, isInterval = type == ExerciseGroupType.Interval) }
        return TaskRow(
            task = flags(members[0]).copy(rounds = rounds, totalRounds = rounds, roundRestSeconds = 60),
            advancedTasks = members.drop(1).map(flags),
            totalRounds = rounds, rounds = "$rounds rounds", advanced = type.label,
            isSuperset = type == ExerciseGroupType.Superset, isCircuit = type == ExerciseGroupType.Circuit, isInterval = type == ExerciseGroupType.Interval
        )
    }

    // MARK: - Grouping rules (§11.4)

    @Test fun `group validity superset exactly 2 circuit 3 plus interval 1 plus`() {
        assertFalse(GroupingRules.isValid(ExerciseGroupType.Superset, 1))
        assertTrue(GroupingRules.isValid(ExerciseGroupType.Superset, 2))
        assertFalse(GroupingRules.isValid(ExerciseGroupType.Superset, 3))
        assertFalse(GroupingRules.isValid(ExerciseGroupType.Circuit, 2))
        assertTrue(GroupingRules.isValid(ExerciseGroupType.Circuit, 3))
        assertTrue(GroupingRules.isValid(ExerciseGroupType.Interval, 1))
        assertFalse(GroupingRules.isValid(ExerciseGroupType.Interval, 0))
    }

    @Test fun `grouping uses max sets and extends per-set targets by copying the last`() {
        val bench = exercise("Bench", sets = 3, reps = 10, rest = 90)
        val row = exercise("Row", sets = 4, reps = 12, perSet = listOf(cfg(1, 12), cfg(2, 10), cfg(3, 8), cfg(4, 6)))
        val curl = exercise("Curl", sets = 2, perSet = listOf(cfg(1, 15, 20.0), cfg(2, 12, 25.0)))
        val grouped = ProgrammingOps.withSharedRounds(block(ExerciseGroupType.Circuit, bench, row, curl, rounds = 3), listOf(3, 4, 2))
        assertEquals(4, grouped.totalRounds)
        val members = listOf(grouped.task!!) + grouped.advancedTasks
        members.forEach { assertEquals(4, it.sets); assertEquals(4, it.rounds); assertEquals(0, it.restSeconds) }
        assertEquals(60, grouped.task!!.roundRestSeconds)
        // Per-round targets extended by copying the last round.
        val curlRounds = grouped.advancedTasks[1].setConfigs
        assertEquals(listOf(15, 12, 12, 12), curlRounds.map { it.reps })
        assertEquals(listOf(1, 2, 3, 4), curlRounds.map { it.setNumber })
        assertEquals(25.0, curlRounds[3].weightKg!!, 0.0)
        assertEquals(listOf(12, 10, 8, 6), grouped.advancedTasks[0].setConfigs.map { it.reps })
    }

    @Test fun `interval rows keep their own rounds`() {
        val row = block(ExerciseGroupType.Interval, exercise("A"), rounds = 8)
        assertEquals(row, ProgrammingOps.withSharedRounds(row, listOf(3)))
    }

    // MARK: - Rounds (§11.7)

    @Test fun `increasing rounds copies the last round, decreasing customized rounds needs confirm`() {
        val custom = exercise("A", sets = 3, perSet = listOf(cfg(1, 10), cfg(2, 8), cfg(3, 6)))
        val uniform = exercise("B", sets = 3)
        val row = block(ExerciseGroupType.Superset, custom, uniform)
        val up = ProgrammingOps.withBlockRounds(row, 5)
        assertEquals(5, up.totalRounds)
        assertEquals(listOf(10, 8, 6, 6, 6), up.task!!.setConfigs.map { it.reps })
        assertEquals(5, up.advancedTasks[0].sets)
        assertTrue(ProgrammingOps.roundsDecreaseNeedsConfirm(row, 2))
        assertFalse(ProgrammingOps.roundsDecreaseNeedsConfirm(row, 3))
        assertFalse(ProgrammingOps.roundsDecreaseNeedsConfirm(block(ExerciseGroupType.Superset, uniform, uniform.copy(id = "C")), 1))
        assertEquals(listOf(10, 8), ProgrammingOps.withBlockRounds(row, 2).task!!.setConfigs.map { it.reps })
    }

    // MARK: - Ungroup (§11.9)

    @Test fun `ungroup turns rounds into sets and drops block rest and interval timing`() {
        val a = exercise("A", instructions = "Brace", metrics = listOf(ProgramMetric.REPS, ProgramMetric.WEIGHT), weight = 30)
        val b = exercise("B")
        val loose = TaskRow(task = exercise("Loose"))
        val row = block(ExerciseGroupType.Superset, a, b, rounds = 4)
        val out = ProgrammingOps.ungrouped(listOf(loose, row), row.task!!.id)
        assertEquals(listOf("Loose", "A", "B"), out.map { it.task!!.id })
        val ua = out[1].task!!
        assertEquals(4, ua.sets)
        assertEquals(4, ua.setConfigs.size)
        assertEquals("", ua.groupId)
        assertFalse(ua.isSuperset || ua.isCircuit || ua.isInterval)
        assertNull(ua.roundRestSeconds)
        assertEquals(0, ua.restSeconds) // block rest is not copied into rest between sets
        assertEquals("Brace", ua.instructions)
        assertEquals(listOf(ProgramMetric.REPS, ProgramMetric.WEIGHT), ua.programmedMetrics)
        assertEquals(30, ua.weightKg)
    }

    @Test fun `ungrouping an interval clears every interval field`() {
        val lead = exercise("A").copy(intervalMode = IntervalMode.TABATA, intervalWorkSeconds = 20, intervalRestSeconds = 10,
            intervalSets = 2, intervalSetRestSeconds = 60, intervalSequence = IntervalSequence.SEQUENTIAL, coachNotes = "Go")
        val row = block(ExerciseGroupType.Interval, lead, exercise("B"), rounds = 8).copy(intervalMode = IntervalMode.TABATA)
        val out = ProgrammingOps.ungrouped(listOf(row), "A")
        val t = out[0].task!!
        assertFalse(t.isInterval)
        assertNull(t.intervalMode); assertNull(t.intervalWorkSeconds); assertNull(t.intervalSets)
        assertNull(t.intervalSetRestSeconds); assertNull(t.intervalSequence); assertNull(t.coachNotes)
        assertEquals(3, t.sets) // interval rounds are not sets
        assertEquals(2, out.size)
    }

    // MARK: - Member removal (§11.10)

    @Test fun `member removal kinds`() {
        assertEquals(ProgrammingOps.MemberRemoval.SUPERSET, ProgrammingOps.memberRemoval(block(ExerciseGroupType.Superset, exercise("A"), exercise("B"))))
        assertEquals(ProgrammingOps.MemberRemoval.CIRCUIT_TO_SUPERSET, ProgrammingOps.memberRemoval(block(ExerciseGroupType.Circuit, exercise("A"), exercise("B"), exercise("C"))))
        assertEquals(ProgrammingOps.MemberRemoval.DIRECT, ProgrammingOps.memberRemoval(block(ExerciseGroupType.Circuit, exercise("A"), exercise("B"), exercise("C"), exercise("D"))))
        assertEquals(ProgrammingOps.MemberRemoval.LAST_INTERVAL_EXERCISE, ProgrammingOps.memberRemoval(block(ExerciseGroupType.Interval, exercise("A"))))
        assertEquals(ProgrammingOps.MemberRemoval.DIRECT, ProgrammingOps.memberRemoval(block(ExerciseGroupType.Interval, exercise("A"), exercise("B"))))
        val converted = ProgrammingOps.convertedToSuperset(block(ExerciseGroupType.Circuit, exercise("A"), exercise("B"), exercise("C")))
        assertTrue(converted.isSuperset && !converted.isCircuit)
        assertTrue((listOf(converted.task!!) + converted.advancedTasks).all { it.isSuperset && !it.isCircuit })
        assertEquals("Superset", converted.advanced)
    }

    @Test fun `reordering a member onto the lead migrates block config`() {
        val lead = exercise("A").copy(intervalSequence = IntervalSequence.SEQUENTIAL)
        val row = block(ExerciseGroupType.Circuit, lead, exercise("B"), exercise("C"))
        val out = ProgrammingOps.reorderedMember(row, "C", "A")
        assertEquals(listOf("C", "A", "B"), (listOf(out.task!!) + out.advancedTasks).map { it.id })
        assertEquals(60, out.task!!.roundRestSeconds)
        assertEquals(IntervalSequence.SEQUENTIAL, out.task!!.intervalSequence)
        assertEquals(3, out.task!!.rounds)
        assertNull(out.advancedTasks[0].roundRestSeconds)
    }

    // MARK: - Metrics (§3)

    @Test fun `adding duration to a rep card keeps it rep-primary and seeds 30 sec`() {
        val t = ProgrammingOps.addingMetric(exercise("Squat"), ProgramMetric.DURATION)
        assertEquals(listOf(ProgramMetric.REPS, ProgramMetric.DURATION), t.programmedMetrics)
        assertFalse(t.usesDuration)
        assertEquals(30, t.durationSeconds)
        assertTrue(t.setConfigs.all { it.durationSeconds == 30 && it.reps == 10 })
        // Removing reps makes the card time-primary.
        val timed = ProgrammingOps.removingMetric(t, ProgramMetric.REPS)
        assertEquals(listOf(ProgramMetric.DURATION), timed.programmedMetrics)
        assertTrue(timed.usesDuration)
        assertEquals(0, timed.reps)
    }

    @Test fun `removing a metric clears its targets and the last metric stays`() {
        val t = exercise("Squat", weight = 30, metrics = listOf(ProgramMetric.REPS, ProgramMetric.WEIGHT, ProgramMetric.RPE)).copy(targetRpe = 7)
        val noWeight = ProgrammingOps.removingMetric(t, ProgramMetric.WEIGHT)
        assertEquals(listOf(ProgramMetric.REPS, ProgramMetric.RPE), noWeight.programmedMetrics)
        assertNull(noWeight.weightKg)
        assertTrue(noWeight.setConfigs.all { it.weightKg == null })
        val noRpe = ProgrammingOps.removingMetric(noWeight, ProgramMetric.RPE)
        assertNull(noRpe.targetRpe)
        assertEquals(noRpe, ProgrammingOps.removingMetric(noRpe, ProgramMetric.REPS))
        assertEquals("3 sets · 10 reps", ProgrammingSummary.exercise(noRpe))
    }

    @Test fun `target values mirror into uniform sets and per-set rpe is independent`() {
        var t = ProgrammingOps.addingMetric(exercise("Squat"), ProgramMetric.RPE)
        t = ProgrammingOps.withValue(t, ProgramMetric.RPE, 14.0)
        assertEquals(10, t.targetRpe) // clamped 1–10
        assertTrue(t.setConfigs.all { it.targetRpe == 10 })
        t = ProgrammingOps.editIndividually(t, on = true, count = 3, grouped = false)
        t = t.copy(setConfigs = t.setConfigs.map { if (it.setNumber == 2) ProgrammingOps.withValue(it, ProgramMetric.RPE, 8.0, null) else it })
        assertEquals(listOf(10, 8, 10), t.setConfigs.map { it.targetRpe })
        assertEquals("3 sets · 10 reps · RPE 8–10", ProgrammingSummary.exercise(t))
        // Off: set 1 becomes the card's target again.
        val off = ProgrammingOps.editIndividually(t, on = false, count = 3, grouped = false)
        assertTrue(off.sameAcrossSets)
        assertEquals(listOf(10, 10, 10), off.setConfigs.map { it.targetRpe })
    }

    @Test fun `quick preset sets sets and primary only`() {
        val t = exercise("Squat", weight = 30, rest = 90, instructions = "Brace")
        val out = ProgrammingOps.applyQuickPreset(t, QuickProgrammingPreset(4, 8, false))
        assertEquals(4, out.sets); assertEquals(8, out.reps); assertEquals(30, out.weightKg)
        assertEquals(90, out.restSeconds); assertEquals("Brace", out.instructions)
        assertEquals(4, out.setConfigs.size)
        assertTrue(QuickProgrammingPreset(4, 8, false).matches(out))
        assertEquals("4 sets · 8 reps · 30 lbs", ProgrammingSummary.exercise(out))
    }

    @Test fun `sets stepper copies the last set when editing individually`() {
        val t = exercise("Row", sets = 2, perSet = listOf(cfg(1, 12, 20.0), cfg(2, 8, 30.0)))
        val out = ProgrammingOps.resizeSets(t, 4)
        assertEquals(listOf(12, 8, 8, 8), out.setConfigs.map { it.reps })
        assertEquals(30.0, out.setConfigs[3].weightKg!!, 0.0)
    }

    @Test fun `new exercise defaults`() {
        fun make(name: String) = ProgrammingOps.applyDefaultProgramming(
            WorkoutTask(id = name, name = name, isMovement = true, sets = 3, reps = 10, setConfigs = (1..3).map { TaskSetConfig(setNumber = it, reps = 10) }), emptyList()
        )
        val plank = make("Plank")
        assertTrue(plank.usesDuration); assertEquals(3, plank.sets); assertEquals(30, plank.durationSeconds)
        assertEquals("3 sets · 30 sec", ProgrammingSummary.exercise(plank))
        val run = make("Treadmill Run")
        assertEquals(1, run.sets); assertEquals(600, run.durationSeconds)
        assertEquals(listOf(ProgramMetric.DURATION, ProgramMetric.DISTANCE, ProgramMetric.SPEED, ProgramMetric.INCLINE), run.programmedMetrics)
        val crunch = make("Bicycle Crunch")
        assertFalse(crunch.usesDuration); assertEquals("3 sets · 10 reps", ProgrammingSummary.exercise(crunch))
    }

    @Test fun `replace keeps shared targets and rpe and clears instructions`() {
        val t = exercise("Goblet Squat", weight = 30, instructions = "Chest up", metrics = listOf(ProgramMetric.REPS, ProgramMetric.WEIGHT, ProgramMetric.RPE)).copy(targetRpe = 7)
        val out = ProgrammingOps.applyReplacementProgramming(t, "Push-Up", listOf("Bodyweight"))
        assertEquals(listOf(ProgramMetric.REPS, ProgramMetric.RPE), out.programmedMetrics)
        assertEquals(10, out.reps); assertEquals(7, out.targetRpe); assertNull(out.weightKg)
        assertNull(out.instructions)
        assertEquals(3, out.sets)
        val loaded = ProgrammingOps.applyReplacementProgramming(t, "DB Bench Press", emptyList())
        assertEquals(30, loaded.weightKg)
    }

    // MARK: - Interval timing (§13–15)

    @Test fun `tabata and hiit totals`() {
        fun timing(mode: IntervalMode, w: Int, r: Int, n: Int, c: Int, b: Int) =
            IntervalTiming(mode, w, r, n, c, b, IntervalSequence.ALTERNATE, 2)
        assertEquals(240, timing(IntervalMode.TABATA, 20, 10, 8, 1, 60).totalSeconds)
        assertEquals(540, timing(IntervalMode.TABATA, 20, 10, 8, 2, 60).totalSeconds)
        assertEquals(840, timing(IntervalMode.TABATA, 20, 10, 8, 3, 60).totalSeconds)
        assertEquals(480, timing(IntervalMode.HIIT, 30, 15, 3, 3, 60).totalSeconds)
        assertEquals("16 total work intervals", ProgrammingSummary.totalWorkIntervals(8, 2))
    }

    @Test fun `sequential rounds per exercise store N as r times E`() {
        val seq = IntervalTiming(IntervalMode.TABATA, 20, 10, 24, 1, 60, IntervalSequence.SEQUENTIAL, 3)
        assertEquals("Rounds per Exercise", seq.roundsLabel)
        assertEquals(8, seq.roundsStepperValue)
        assertEquals(27, seq.storedRounds(9))
        assertEquals(List(8) { 0 } + List(8) { 1 } + List(8) { 2 }, seq.order)
        val alt = seq.copy(sequence = IntervalSequence.ALTERNATE, rounds = 5, exerciseCount = 2)
        assertEquals("Rounds per Cycle", alt.roundsLabel)
        assertEquals(listOf(0, 1, 0, 1, 0), alt.order)
        assertFalse(alt.isEven)
        assertEquals(listOf(4, 6), alt.adjustments)
        assertEquals("Uneven exercise distribution: Squat 3 intervals, Push-Up 2 intervals.",
            IntervalSequencer.distributionMessage(listOf("Squat", "Push-Up"), 5))
        // One exercise: no sequencing, no adjustments.
        val single = alt.copy(exerciseCount = 1)
        assertFalse(single.showsSequence)
        assertTrue(single.adjustments.isEmpty())
    }

    // MARK: - Wire (§1, coordinator item 7)

    @Test fun `rep plus duration card ships intervalSeconds and decodes rep-primary`() {
        val t = ProgrammingOps.addingMetric(exercise("Squat"), ProgramMetric.DURATION)
        val phase = com.fitnesslink.fit.model.WorkoutPhase(id = "p", name = "Strength", taskRows = listOf(TaskRow(task = t)))
        val input = WorkoutTaskInputs.taskInputs(phase).single()
        assertEquals(30, input.intervalSeconds)
        assertEquals(10, input.reps)
        val json = """{"id":"x","name":"Squat","reps":10,"intervalSeconds":30,"programmedMetrics":"reps,duration"}"""
        val decoded = ModelGson.instance.fromJson(json, WorkoutTask::class.java)
        assertFalse(decoded.usesDuration)
        assertEquals(30, decoded.durationSeconds)
        val timed = ModelGson.instance.fromJson("""{"id":"y","name":"Plank","intervalSeconds":30}""", WorkoutTask::class.java)
        assertTrue(timed.usesDuration)
    }
}
