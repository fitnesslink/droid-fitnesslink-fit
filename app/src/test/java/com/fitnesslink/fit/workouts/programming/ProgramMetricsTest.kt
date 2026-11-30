package com.fitnesslink.fit.workouts.programming

import com.fitnesslink.fit.model.IntervalMode
import com.fitnesslink.fit.model.IntervalSequence
import com.fitnesslink.fit.model.ModelGson
import com.fitnesslink.fit.model.ProgramMetric
import com.fitnesslink.fit.model.TaskRow
import com.fitnesslink.fit.model.TaskSetConfig
import com.fitnesslink.fit.model.Workout
import com.fitnesslink.fit.model.WorkoutPhase
import com.fitnesslink.fit.model.WorkoutTask
import com.fitnesslink.fit.workouts.WorkoutTaskInputs
import com.google.gson.JsonParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ProgramMetricsTest {
    private fun task(
        usesDuration: Boolean = false, weight: Int? = null, metrics: List<ProgramMetric>? = null,
        sets: List<TaskSetConfig> = emptyList(), distance: Double? = null, rpe: Int? = null,
        speed: Double? = null, incline: Double? = null, resistance: Double? = null
    ) = WorkoutTask(
        id = "t", name = "Squat", isMovement = true, sets = 3, reps = 10, usesDuration = usesDuration,
        durationSeconds = if (usesDuration) 30 else null, weightKg = weight, programmedMetrics = metrics,
        sameAcrossSets = sets.isEmpty(), setConfigs = sets, distance = distance, distanceUnit = distance?.let { "mi" },
        targetRpe = rpe, speed = speed, incline = incline, resistance = resistance
    )

    // MARK: - Derivation (§3.2)

    @Test fun `reps task derives reps only`() {
        assertEquals(listOf(ProgramMetric.REPS), ProgramMetrics.resolved(task()))
    }

    @Test fun `timed task leads with duration`() {
        assertEquals(listOf(ProgramMetric.DURATION), ProgramMetrics.resolved(task(usesDuration = true)))
        // Derived lists are canonical order (iOS parity): weight sorts before duration.
        assertEquals(listOf(ProgramMetric.WEIGHT, ProgramMetric.DURATION), ProgramMetrics.resolved(task(usesDuration = true, weight = 20)))
    }

    @Test fun `weight from task or any set`() {
        assertEquals(listOf(ProgramMetric.REPS, ProgramMetric.WEIGHT), ProgramMetrics.resolved(task(weight = 30)))
        val sets = listOf(TaskSetConfig(setNumber = 1, reps = 10), TaskSetConfig(setNumber = 2, reps = 8, weightKg = 25.0))
        assertEquals(listOf(ProgramMetric.REPS, ProgramMetric.WEIGHT), ProgramMetrics.resolved(task(sets = sets)))
        assertEquals(listOf(ProgramMetric.REPS), ProgramMetrics.resolved(task(weight = 0)))
    }

    @Test fun `every metric with a value appears in canonical order`() {
        val t = task(weight = 30, distance = 1.5, rpe = 8, speed = 6.0, incline = 2.0, resistance = 5.0)
        assertEquals(
            listOf(ProgramMetric.REPS, ProgramMetric.WEIGHT, ProgramMetric.DISTANCE, ProgramMetric.RPE,
                ProgramMetric.SPEED, ProgramMetric.INCLINE, ProgramMetric.RESISTANCE),
            ProgramMetrics.resolved(t)
        )
    }

    @Test fun `rpe from any set target`() {
        val sets = listOf(TaskSetConfig(setNumber = 1, reps = 10, targetRpe = 7))
        assertEquals(listOf(ProgramMetric.REPS, ProgramMetric.RPE), ProgramMetrics.resolved(task(sets = sets)))
    }

    @Test fun `stored list wins and keeps its order`() {
        val stored = listOf(ProgramMetric.WEIGHT, ProgramMetric.REPS, ProgramMetric.RPE)
        assertEquals(stored, ProgramMetrics.resolved(task(weight = 30, metrics = stored)))
        assertEquals(listOf(ProgramMetric.REPS), ProgramMetrics.resolved(task(metrics = emptyList())))
    }

    // MARK: - New exercise heuristic

    @Test fun `defaults by name and equipment`() {
        val treadmill = listOf(ProgramMetric.DURATION, ProgramMetric.DISTANCE, ProgramMetric.SPEED, ProgramMetric.INCLINE)
        val bike = listOf(ProgramMetric.DURATION, ProgramMetric.DISTANCE, ProgramMetric.RESISTANCE)
        assertEquals(treadmill, ProgramMetrics.defaults("Treadmill Walk"))
        assertEquals(treadmill, ProgramMetrics.defaults("Hill Sprint"))
        assertEquals(bike, ProgramMetrics.defaults("Assault Bike Intervals"))
        assertEquals(bike, ProgramMetrics.defaults("Steady State", listOf("Elliptical")))
        assertEquals(listOf(ProgramMetric.DURATION, ProgramMetric.DISTANCE), ProgramMetrics.defaults("Rowing Machine", listOf("Machine")))
        assertEquals(listOf(ProgramMetric.DURATION), ProgramMetrics.defaults("Hamstring Stretch"))
        assertEquals(listOf(ProgramMetric.DURATION), ProgramMetrics.defaults("Front Plank"))
        assertEquals(listOf(ProgramMetric.REPS, ProgramMetric.WEIGHT), ProgramMetrics.defaults("Goblet Squat", listOf("Dumbbell")))
        assertEquals(listOf(ProgramMetric.REPS, ProgramMetric.WEIGHT), ProgramMetrics.defaults("Lat Pulldown", listOf("Cable Machine")))
        assertEquals(listOf(ProgramMetric.REPS, ProgramMetric.WEIGHT), ProgramMetrics.defaults("Walking Lunge", listOf("Kettlebell")))
        assertEquals(listOf(ProgramMetric.REPS, ProgramMetric.WEIGHT), ProgramMetrics.defaults("DB Bench Press"))
        assertEquals(listOf(ProgramMetric.REPS), ProgramMetrics.defaults("Push-Up", listOf("Bodyweight")))
    }

    @Test fun `defaults match whole words not substrings`() {
        val treadmill = listOf(ProgramMetric.DURATION, ProgramMetric.DISTANCE, ProgramMetric.SPEED, ProgramMetric.INCLINE)
        // "Crunch" contains "run", "Bicycle" contains "cycle", "Hanging" contains "hang".
        assertEquals(listOf(ProgramMetric.REPS), ProgramMetrics.defaults("Crunch"))
        assertEquals(listOf(ProgramMetric.REPS), ProgramMetrics.defaults("Bicycle Crunch"))
        assertEquals(listOf(ProgramMetric.REPS), ProgramMetrics.defaults("Hanging Leg Raise"))
        assertEquals(treadmill, ProgramMetrics.defaults("Treadmill Run"))
        assertEquals(listOf(ProgramMetric.DURATION), ProgramMetrics.defaults("Plank"))
        assertEquals(listOf(ProgramMetric.REPS, ProgramMetric.WEIGHT), ProgramMetrics.defaults("DB Bench Press"))
        // Multi-word phrases must be consecutive tokens; "db" / "kb" are whole tokens.
        assertEquals(listOf(ProgramMetric.REPS, ProgramMetric.WEIGHT), ProgramMetrics.defaults("KB Swing"))
        assertEquals(listOf(ProgramMetric.REPS), ProgramMetrics.defaults("Dbl Under"))
        assertEquals(listOf(ProgramMetric.DURATION), ProgramMetrics.defaults("Wall-Sit"))
    }

    @Test fun `add and remove metrics`() {
        val shown = listOf(ProgramMetric.REPS, ProgramMetric.WEIGHT)
        assertEquals(listOf(ProgramMetric.DURATION, ProgramMetric.DISTANCE, ProgramMetric.RPE, ProgramMetric.SPEED,
            ProgramMetric.INCLINE, ProgramMetric.RESISTANCE), ProgramMetrics.addable(shown))
        assertEquals(listOf(ProgramMetric.DISTANCE, ProgramMetric.RPE, ProgramMetric.SPEED, ProgramMetric.INCLINE, ProgramMetric.RESISTANCE),
            ProgramMetrics.addable(shown, excluded = setOf(ProgramMetric.DURATION)))
        // Adding keeps canonical order.
        assertEquals(listOf(ProgramMetric.REPS, ProgramMetric.WEIGHT, ProgramMetric.DURATION),
            ProgramMetrics.adding(ProgramMetric.DURATION, shown))
        assertEquals(listOf(ProgramMetric.REPS, ProgramMetric.WEIGHT), ProgramMetrics.adding(ProgramMetric.REPS, listOf(ProgramMetric.WEIGHT)))
        assertEquals(shown, ProgramMetrics.adding(ProgramMetric.REPS, shown))
        assertEquals(listOf(ProgramMetric.REPS), ProgramMetrics.removing(ProgramMetric.WEIGHT, shown))
        assertEquals(listOf(ProgramMetric.REPS), ProgramMetrics.removing(ProgramMetric.REPS, listOf(ProgramMetric.REPS)))
        assertEquals(true, ProgramMetrics.usesDuration(listOf(ProgramMetric.DURATION, ProgramMetric.WEIGHT)))
        assertEquals(false, ProgramMetrics.usesDuration(listOf(ProgramMetric.REPS, ProgramMetric.DURATION)))
        assertEquals(listOf(ProgramMetric.REPS, ProgramMetric.WEIGHT, ProgramMetric.RPE),
            ProgramMetrics.afterReplacement(old = listOf(ProgramMetric.DURATION, ProgramMetric.RPE), newDefaults = listOf(ProgramMetric.REPS, ProgramMetric.WEIGHT)))
    }

    // MARK: - Wire / cache

    @Test fun `csv codec drops unknown keys and duplicates`() {
        assertEquals(listOf(ProgramMetric.REPS, ProgramMetric.WEIGHT), ProgramMetric.decodeCsv(" reps,WEIGHT,bogus,reps"))
        assertNull(ProgramMetric.decodeCsv(""))
        assertNull(ProgramMetric.decodeCsv("bogus"))
        assertEquals("duration,distance", ProgramMetric.encodeCsv(listOf(ProgramMetric.DURATION, ProgramMetric.DISTANCE)))
        assertNull(ProgramMetric.encodeCsv(emptyList()))
    }

    @Test fun `server payload decodes new keys`() {
        val json = """{"id":"x","name":"X","targetRpe":8,"resistance":4.5,"intervalSequence":"Sequential",
            "programmedMetrics":"reps,weight,rpe","setConfigs":[{"setNumber":1,"reps":10,"targetRpe":7,"distance":1.5,"distanceUnit":"mi"}]}"""
        val t = ModelGson.instance.fromJson(json, WorkoutTask::class.java)
        assertEquals(8, t.targetRpe)
        assertEquals(4.5, t.resistance!!, 0.0)
        assertEquals(IntervalSequence.SEQUENTIAL, t.intervalSequence)
        assertEquals(listOf(ProgramMetric.REPS, ProgramMetric.WEIGHT, ProgramMetric.RPE), t.programmedMetrics)
        assertEquals(7, t.setConfigs[0].targetRpe)
        assertEquals(1.5, t.setConfigs[0].distance!!, 0.0)
    }

    @Test fun `old server payload without the keys decodes to nulls`() {
        val t = ModelGson.instance.fromJson("""{"id":"x","name":"X","intervalSequence":"zigzag","programmedMetrics":null}""", WorkoutTask::class.java)
        assertNull(t.targetRpe)
        assertNull(t.resistance)
        assertNull(t.intervalSequence)
        assertNull(t.programmedMetrics)
        val w = ModelGson.instance.fromJson("""{"id":"w","name":"W"}""", Workout::class.java)
        assertEquals("", w.trainingFocus)
        val focused = ModelGson.instance.fromJson("""{"id":"w","name":"W","trainingFocus":"Glute Day"}""", Workout::class.java)
        assertEquals("Glute Day", focused.trainingFocus)
    }

    @Test fun `cache json keeps the csv shape and round-trips`() {
        val original = task(weight = 30, rpe = 8, resistance = 3.0, metrics = listOf(ProgramMetric.WEIGHT, ProgramMetric.REPS))
            .copy(intervalSequence = IntervalSequence.SEQUENTIAL, setConfigs = listOf(TaskSetConfig(id = "s1", setNumber = 1, targetRpe = 9)))
        val json = ModelGson.instance.toJson(original)
        val tree = JsonParser.parseString(json).asJsonObject
        assertEquals("weight,reps", tree.get("programmedMetrics").asString)
        assertEquals("sequential", tree.get("intervalSequence").asString)
        val back = ModelGson.instance.fromJson(json, WorkoutTask::class.java)
        assertEquals(original.programmedMetrics, back.programmedMetrics)
        assertEquals(original.intervalSequence, back.intervalSequence)
        assertEquals(8, back.targetRpe)
        assertEquals(3.0, back.resistance!!, 0.0)
        assertEquals(9, back.setConfigs[0].targetRpe)
        // Cached arrays (any older shape) still decode.
        val fromArray = ModelGson.instance.fromJson("""{"id":"x","programmedMetrics":["duration","bogus"]}""", WorkoutTask::class.java)
        assertEquals(listOf(ProgramMetric.DURATION), fromArray.programmedMetrics)
    }

    @Test fun `task input carries the new wire fields`() {
        val lead = WorkoutTask(
            id = "L", name = "Squat", isMovement = true, isInterval = true, intervalMode = IntervalMode.TABATA,
            intervalSequence = IntervalSequence.SEQUENTIAL, targetRpe = 8, resistance = 4.0,
            programmedMetrics = listOf(ProgramMetric.REPS, ProgramMetric.WEIGHT), distance = 1.25, distanceUnit = "MI",
            sameAcrossSets = false,
            setConfigs = listOf(TaskSetConfig(setNumber = 1, reps = 10, targetRpe = 7, distance = 0.5, distanceUnit = "km"),
                TaskSetConfig(setNumber = 2, reps = 10, targetRpe = 11))
        )
        val input = WorkoutTaskInputs.makeInput(lead, phaseId = "P", order = 0, groupId = "g")
        assertEquals(8, input.targetRpe)
        assertEquals(4.0, input.resistance!!.toDouble(), 0.0)
        assertEquals("sequential", input.intervalSequence)
        assertEquals("reps,weight", input.programmedMetrics)
        assertEquals(1.25, input.distance!!.toDouble(), 0.0)
        assertEquals("mi", input.distanceUnit)
        assertEquals(7, input.setConfigs!![0].targetRpe)
        assertEquals(0.5, input.setConfigs!![0].distance!!.toDouble(), 0.0)
        assertEquals("km", input.setConfigs!![0].distanceUnit)
        assertNull("RPE outside 1–10 is not sent", input.setConfigs!![1].targetRpe)

        // Sequence is a Tabata / HIIT lead field only.
        val loose = WorkoutTaskInputs.makeInput(WorkoutTask(id = "x", isMovement = true, intervalSequence = IntervalSequence.SEQUENTIAL), "P", 0, null)
        assertNull(loose.intervalSequence)
        assertNull(loose.programmedMetrics)
        assertNull(loose.distance)
    }

    @Test fun `workout requests carry training focus`() {
        val w = Workout(id = "w", name = "Leg Day", trainingFocus = "  Lower Body ",
            phases = listOf(WorkoutPhase(id = "p", name = "Strength", taskRows = listOf(TaskRow(task = task())))))
        assertEquals("Lower Body", WorkoutTaskInputs.createRequest(w, emptyList(), statusId = "s").trainingFocus)
        assertNull(WorkoutTaskInputs.createRequest(w.copy(trainingFocus = ""), emptyList(), statusId = "s").trainingFocus)
        assertEquals("Lower Body", WorkoutTaskInputs.updateRequest(w).trainingFocus)
        assertEquals("", WorkoutTaskInputs.updateRequest(w.copy(trainingFocus = "")).trainingFocus)
    }
}
