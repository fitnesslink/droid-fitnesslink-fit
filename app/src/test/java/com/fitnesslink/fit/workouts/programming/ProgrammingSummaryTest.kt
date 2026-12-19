package com.fitnesslink.fit.workouts.programming

import com.fitnesslink.fit.model.DistanceUnit
import com.fitnesslink.fit.model.ExerciseGroupType
import com.fitnesslink.fit.model.IntervalMode
import com.fitnesslink.fit.model.IntervalSequence
import com.fitnesslink.fit.model.ProgramMetric
import com.fitnesslink.fit.model.TaskRow
import com.fitnesslink.fit.model.TaskSetConfig
import com.fitnesslink.fit.model.WorkoutTask
import com.fitnesslink.fit.workouts.programming.ProgrammingSummary.BlockKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Master Workout PRD §3.3 / §4.3 / §33.3 copy — mirrors iOS `ProgrammingSummary` string for string. */
class ProgrammingSummaryTest {

    @Before fun units() {
        DistanceUnit.current = DistanceUnit.MI
    }

    private fun movement(id: String = "m", sets: Int = 3, reps: Int = 10, weight: Int? = null) =
        WorkoutTask(id = id, name = id, isMovement = true, sets = sets, reps = reps, weightKg = weight)

    // MARK: - Exercise lines

    @Test fun `individual reps with weight`() {
        assertEquals("3 sets · 10 reps · 30 lbs", ProgrammingSummary.exercise(movement(weight = 30)))
        assertEquals("3 sets · 10 reps", ProgrammingSummary.exercise(movement()))
    }

    @Test fun `timed exercise`() {
        val plank = WorkoutTask(id = "p", isMovement = true, sets = 2, usesDuration = true, durationSeconds = 30)
        assertEquals("2 sets · 30 sec", ProgrammingSummary.exercise(plank))
        assertEquals("2 sets · 1 min 30 sec", ProgrammingSummary.exercise(plank.copy(durationSeconds = 90)))
        assertEquals("2 sets · 2 min", ProgrammingSummary.exercise(plank.copy(durationSeconds = 120)))
    }

    @Test fun `singular forms`() {
        assertEquals("1 set · 1 rep", ProgrammingSummary.exercise(movement(sets = 1, reps = 1)))
        assertEquals("1 set", ProgrammingSummary.exercise(movement(sets = 0, reps = 0)))
        assertEquals("1 round", ProgrammingSummary.plural(1, "round"))
        assertEquals("3 cycles", ProgrammingSummary.plural(3, "cycle"))
    }

    @Test fun `individually edited sets render ranges`() {
        val t = movement(weight = 25).copy(
            sameAcrossSets = false,
            setConfigs = listOf(
                TaskSetConfig(setNumber = 1, reps = 12, weightKg = 25.0),
                TaskSetConfig(setNumber = 2, reps = 10, weightKg = 30.0),
                TaskSetConfig(setNumber = 3, reps = 8, weightKg = 35.0)
            )
        )
        assertEquals("3 sets · 8–12 reps · 25–35 lbs", ProgrammingSummary.exercise(t))
        val same = t.copy(setConfigs = t.setConfigs.map { it.copy(reps = 10, weightKg = 30.0) })
        assertEquals("3 sets · 10 reps · 30 lbs", ProgrammingSummary.exercise(same))
        val timed = WorkoutTask(id = "t", isMovement = true, sets = 2, usesDuration = true, sameAcrossSets = false,
            setConfigs = listOf(TaskSetConfig(setNumber = 1, durationSeconds = 30), TaskSetConfig(setNumber = 2, durationSeconds = 90)))
        assertEquals("2 sets · 30 sec–1 min 30 sec", ProgrammingSummary.exercise(timed))
    }

    @Test fun `target rpe distance and machine metrics`() {
        assertEquals("3 sets · 10 reps · 30 lbs · RPE 8", ProgrammingSummary.exercise(movement(weight = 30).copy(targetRpe = 8)))
        val run = WorkoutTask(id = "r", isMovement = true, sets = 1, usesDuration = true, durationSeconds = 1200,
            distance = 1.5, distanceUnit = "mi", speed = 6.0, incline = 2.5)
        assertEquals("1 set · 20 min · 1.5 mi · 6 mph · 2.5% incline", ProgrammingSummary.exercise(run))
        val bike = WorkoutTask(id = "b", isMovement = true, sets = 1, usesDuration = true, durationSeconds = 600, resistance = 8.0)
        assertEquals("1 set · 10 min · Resistance 8", ProgrammingSummary.exercise(bike))
        val rpeRange = movement().copy(sameAcrossSets = false, setConfigs = listOf(
            TaskSetConfig(setNumber = 1, reps = 10, targetRpe = 7), TaskSetConfig(setNumber = 2, reps = 10, targetRpe = 9)))
        assertEquals("3 sets · 10 reps · RPE 7–9", ProgrammingSummary.exercise(rpeRange))
    }

    @Test fun `fragments follow the stored metric order`() {
        val t = movement(weight = 30).copy(programmedMetrics = listOf(ProgramMetric.WEIGHT, ProgramMetric.REPS))
        assertEquals("3 sets · 30 lbs · 10 reps", ProgrammingSummary.exercise(t))
        val hidden = movement(weight = 30).copy(programmedMetrics = listOf(ProgramMetric.REPS))
        assertEquals("3 sets · 10 reps", ProgrammingSummary.exercise(hidden))
    }

    @Test fun `group member lines`() {
        assertEquals("10 reps · 30 lbs", ProgrammingSummary.groupMember(movement(weight = 30)))
        assertEquals("12 reps per round", ProgrammingSummary.groupMemberPerRound(movement(reps = 12)))
        assertEquals("", ProgrammingSummary.groupMemberPerRound(movement(reps = 0)))
    }

    // MARK: - Rest / duration / levels

    @Test fun `rest lines`() {
        assertEquals("45 sec rest between sets", ProgrammingSummary.restBetweenSets(45))
        assertEquals("1 min rest between sets", ProgrammingSummary.restBetweenSets(60))
        assertEquals("1 min 30 sec rest between sets", ProgrammingSummary.restBetweenSets(90))
        assertNull(ProgrammingSummary.restBetweenSets(0))
        assertEquals("1 min rest between rounds", ProgrammingSummary.restBetweenRounds(60))
        assertEquals("2 min rest between cycles", ProgrammingSummary.restBetweenCycles(120))
        assertEquals("1:00", ProgrammingSummary.clock(60))
        assertEquals("45s", ProgrammingSummary.restChip(45))
        assertEquals("Rest Between Exercises · 1 min", ProgrammingSummary.restCard(60))
        assertEquals("Recovery between exercises or training blocks.", ProgrammingSummary.RestContext.BETWEEN_EXERCISES.helper)
        assertEquals(listOf(0, 15, 30, 45, 60, 90, 120, 180), ProgrammingSummary.restPresets)
    }

    @Test fun `duration formatting`() {
        assertEquals("30 sec", ProgrammingSummary.duration(30))
        assertEquals("1 min", ProgrammingSummary.duration(60))
        assertEquals("1 min 30 sec", ProgrammingSummary.duration(90))
        assertEquals("0 sec", ProgrammingSummary.duration(-5))
    }

    @Test fun `levels use canonical order and first to last`() {
        assertEquals("Beginner – Intermediate", ProgrammingSummary.levels(listOf("Intermediate", "Beginner")))
        assertEquals("Beginner – Advanced", ProgrammingSummary.levels(listOf("Advanced", "Specialized", "Beginner")))
        assertEquals("Intermediate", ProgrammingSummary.levels(listOf("Intermediate")))
        assertEquals("", ProgrammingSummary.levels(emptyList()))
    }

    // MARK: - Blocks

    @Test fun `superset subtitle and description`() {
        val lead = movement("a").copy(isSuperset = true, rounds = 4, roundRestSeconds = 60, groupId = "g")
        val row = TaskRow(task = lead, isSuperset = true, totalRounds = 4, advancedTasks = listOf(movement("b").copy(isSuperset = true)))
        assertEquals("4 rounds · 1 min rest between rounds", ProgrammingSummary.blockSubtitle(row))
        assertEquals("4 rounds · 45 sec rest between rounds", ProgrammingSummary.blockSubtitle(row.copy(task = lead.copy(roundRestSeconds = 45))))
        assertEquals("Perform both exercises back-to-back, following the programmed rest between exercises and rounds.", ProgrammingSummary.blockDescription(row))
        assertEquals("4 rounds", ProgrammingSummary.blockSubtitle(row.copy(task = lead.copy(roundRestSeconds = 0))))
        assertEquals("3 rounds inherited from superset", ProgrammingSummary.inheritedRounds(3, BlockKind.SUPERSET))
    }

    @Test fun `circuit by row flag`() {
        val row = TaskRow(task = movement("a").copy(rounds = 3), isCircuit = true, totalRounds = 3, advancedTasks = listOf(movement("b"), movement("c")))
        assertEquals(BlockKind.CIRCUIT, ProgrammingSummary.blockKind(row))
        assertEquals("Perform all exercises in sequence, following the programmed rest between exercises and rounds.", ProgrammingSummary.blockDescription(row))
        assertNull(ProgrammingSummary.blockKind(TaskRow(task = movement())))
    }

    @Test fun `tabata subtitle and modified description`() {
        val lead = movement("a").copy(isInterval = true, intervalMode = IntervalMode.TABATA, intervalWorkSeconds = 20,
            intervalRestSeconds = 10, rounds = 8, intervalSets = 1)
        val row = TaskRow(task = lead, isInterval = true, intervalMode = IntervalMode.TABATA, totalRounds = 8)
        assertEquals("4:00 · 8 rounds · 1 cycle", ProgrammingSummary.blockSubtitle(row))
        assertEquals(ProgrammingSummary.blockDescription(BlockKind.TABATA), ProgrammingSummary.blockDescription(row))
        val threeCycles = row.copy(task = lead.copy(intervalSets = 3, intervalSetRestSeconds = 60))
        assertEquals("14:00 · 8 rounds · 3 cycles", ProgrammingSummary.blockSubtitle(threeCycles))
        val custom = row.copy(task = lead.copy(intervalWorkSeconds = 30))
        assertEquals(
            "Modified Tabata protocol. Traditional Tabata uses 8 rounds of 20 sec work and 10 sec recovery.",
            ProgrammingSummary.blockDescription(custom)
        )
        assertTrue(ProgrammingSummary.isCustomizedTabata(20, 10, 6))
        assertFalse(ProgrammingSummary.isCustomizedTabata(20, 10, 8))
    }

    @Test fun `hiit subtitle uses the PRD duration`() {
        val lead = movement("a").copy(isInterval = true, intervalMode = IntervalMode.HIIT, intervalWorkSeconds = 30,
            intervalRestSeconds = 15, rounds = 3, intervalSets = 3, intervalSetRestSeconds = 60)
        val row = TaskRow(task = lead, isInterval = true, intervalMode = IntervalMode.HIIT, totalRounds = 3)
        assertEquals("8:00 · 3 rounds · 3 cycles", ProgrammingSummary.blockSubtitle(row))
        assertEquals("9 total work intervals", ProgrammingSummary.totalWorkIntervals(3, 3))
    }

    @Test fun `interval descriptions match the PRD`() {
        assertEquals(
            "Alternate short work and recovery intervals. Traditional Tabata uses eight rounds of 20 seconds of work and 10 seconds of recovery.",
            ProgrammingSummary.blockDescription(BlockKind.TABATA)
        )
        assertEquals("Perform each exercise for the programmed work interval, followed by the prescribed rest. Follow side-switching cues when applicable.", ProgrammingSummary.blockDescription(BlockKind.HIIT))
        assertEquals("Complete the assigned exercise at the beginning of each interval and recover during the remaining time.",
            ProgrammingSummary.blockDescription(BlockKind.EMOM))
        assertEquals("Complete as many rounds or repetitions as possible within the programmed duration.",
            ProgrammingSummary.blockDescription(BlockKind.AMRAP))
        assertEquals(listOf(IntervalMode.EMOM, IntervalMode.HIIT, IntervalMode.TABATA, IntervalMode.AMRAP), IntervalStyleInfo.all.map { it.mode })
    }

    @Test fun `amrap subtitle`() {
        val lead = movement("a").copy(isInterval = true, intervalMode = IntervalMode.AMRAP, intervalWindowSeconds = 600)
        val row = TaskRow(task = lead, isInterval = true, intervalMode = IntervalMode.AMRAP)
        assertEquals("10 min AMRAP", ProgrammingSummary.blockSubtitle(row))
        assertNull(ProgrammingSummary.blockDescription(TaskRow(task = movement())))
    }

    // MARK: - Rules

    @Test fun `quick programming presets`() {
        assertEquals(listOf("3 × 5", "3 × 8", "3 × 10", "3 × 12", "4 × 8", "5 × 5"), QuickProgrammingPreset.presets(false).map { it.label })
        assertEquals(listOf("2 × 30s", "3 × 30s", "3 × 45s", "3 × 60s"), QuickProgrammingPreset.presets(true).map { it.label })
        assertTrue(QuickProgrammingPreset(3, 10, false).matches(movement()))
        assertFalse(QuickProgrammingPreset(3, 12, false).matches(movement()))
        val plank = WorkoutTask(id = "p", isMovement = true, sets = 3, usesDuration = true, durationSeconds = 45)
        assertTrue(QuickProgrammingPreset(3, 45, true).matches(plank))
        assertFalse(QuickProgrammingPreset(3, 45, false).matches(plank))
    }

    @Test fun `grouping rules`() {
        assertTrue(GroupingRules.isValid(ExerciseGroupType.Superset, 2))
        assertFalse(GroupingRules.isValid(ExerciseGroupType.Superset, 3))
        assertTrue(GroupingRules.isValid(ExerciseGroupType.Circuit, 3))
        assertFalse(GroupingRules.isValid(ExerciseGroupType.Circuit, 2))
        assertTrue(GroupingRules.isValid(ExerciseGroupType.Interval, 1))
        assertEquals(4, GroupingRules.sharedRounds(listOf(3, 4, 2)))
        val configs = listOf(TaskSetConfig(id = "1", setNumber = 1, reps = 10), TaskSetConfig(id = "2", setNumber = 2, reps = 8))
        val grown = GroupingRules.resized(configs, 4)
        assertEquals(listOf(1, 2, 3, 4), grown.map { it.setNumber })
        assertEquals(listOf(10, 8, 8, 8), grown.map { it.reps })
        assertEquals(1, GroupingRules.resized(configs, 1).size)
        val custom = movement().copy(sameAcrossSets = false, setConfigs = configs)
        assertTrue(GroupingRules.dropsCustomizedRounds(custom, 1))
        assertFalse(GroupingRules.dropsCustomizedRounds(custom.copy(setConfigs = grown), 2))
    }

    @Test fun `interval timing editor model`() {
        val lead = movement("a").copy(isInterval = true, intervalMode = IntervalMode.HIIT, intervalWorkSeconds = 30, intervalRestSeconds = 15,
            rounds = 5, intervalSets = 1, intervalSequence = IntervalSequence.SEQUENTIAL)
        val row = TaskRow(task = lead, isInterval = true, intervalMode = IntervalMode.HIIT, totalRounds = 5, advancedTasks = listOf(movement("b")))
        val t = IntervalTiming.from(row)
        assertEquals(2, t.exerciseCount)
        assertTrue(t.isSequential)
        assertEquals("Rounds per Exercise", t.roundsLabel)
        assertEquals(2, t.roundsStepperValue)
        assertEquals(8, t.storedRounds(4))
        assertEquals(listOf(0, 0, 0, 1, 1), t.order)
        assertEquals(listOf(4, 6), t.adjustments)
        assertFalse(t.isEven)
        assertEquals(5 * 30 + 4 * 15, t.totalSeconds)
        val tabata = IntervalTiming.from(row.copy(intervalMode = IntervalMode.TABATA, task = lead.copy(intervalMode = IntervalMode.TABATA, rounds = 8)))
        assertEquals(8 * (30 + 15), tabata.totalSeconds) // Tabata keeps the final rest
        assertTrue(tabata.isModifiedTabata) // 30 / 15 work-rest
    }
}
