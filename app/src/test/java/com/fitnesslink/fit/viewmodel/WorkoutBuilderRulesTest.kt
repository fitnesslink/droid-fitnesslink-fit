package com.fitnesslink.fit.viewmodel

import com.fitnesslink.fit.model.TaskRow
import com.fitnesslink.fit.model.Workout
import com.fitnesslink.fit.model.WorkoutPhase
import com.fitnesslink.fit.model.WorkoutTask
import com.fitnesslink.fit.model.api.AvailableWorkoutPhase
import com.fitnesslink.fit.workouts.programming.PhaseCatalog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** Master Workout PRD §8 / §9 builder rules (contract §4, §8, §9). */
class WorkoutBuilderRulesTest {

    private fun move(id: String) = WorkoutTask(id = id, name = "Ex $id", isMovement = true)
    private fun rest(id: String) = WorkoutTask(id = id, name = "Rest", isRest = true, restSeconds = 60)
    private fun row(t: WorkoutTask, vararg members: WorkoutTask) = TaskRow(task = t, advancedTasks = members.toList())
    private fun phase(id: String, name: String, vararg rows: TaskRow, system: Boolean = false) =
        WorkoutPhase(id = id, name = name, isSystem = system, taskRows = rows.toList())

    // MARK: Save validation (PRD §21.2)

    @Test fun `blank name blocks save with the contract message`() {
        val w = Workout(name = "   ", phases = listOf(phase("p", "Strength", row(move("a")))))
        assertEquals("Add a workout name to save.", WorkoutBuilderRules.saveValidationMessage(w))
    }

    @Test fun `no exercise blocks save even with rests and empty phases`() {
        val w = Workout(name = "Leg Day", phases = listOf(phase("p", "Strength", row(rest("r"))), phase("q", "Core")))
        assertEquals("Add at least one exercise to save.", WorkoutBuilderRules.saveValidationMessage(w))
        assertEquals("Add at least one exercise to save.", WorkoutBuilderRules.saveValidationMessage(Workout(name = "Leg Day")))
    }

    @Test fun `name plus one exercise saves - optional details never block`() {
        val w = Workout(name = "Leg Day", phases = listOf(phase("p", "Strength", row(move("a")))))
        assertNull(WorkoutBuilderRules.saveValidationMessage(w))
    }

    @Test fun `exercise count includes block members and skips rests`() {
        val p = phase("p", "Strength", row(move("a"), move("b"), move("c")), row(rest("r")), row(move("d")))
        assertEquals(4, WorkoutBuilderRules.exerciseCount(p))
    }

    // MARK: Phase naming / mapping (contract §4, §13)

    @Test fun `system Warmup displays as Warm-Up, custom names untouched`() {
        assertEquals("Warm-Up", WorkoutBuilderRules.displayName(phase("w", "Warmup", system = true)))
        assertEquals("Cool Down", WorkoutBuilderRules.displayName(phase("c", "Cool Down", system = true)))
        assertEquals("Main", WorkoutBuilderRules.displayName(phase("m", "Main", system = true)))
        assertEquals("warmup", WorkoutBuilderRules.displayName(phase("u", "warmup", system = false)))
    }

    @Test fun `standard row maps to system phase by key first, then the user's phase`() {
        val warmUp = PhaseCatalog.standard.first { it.name == "Warm-Up" }
        val strength = PhaseCatalog.standard.first { it.name == "Strength" }
        val mobility = PhaseCatalog.standard.first { it.name == "Mobility" }
        val available = listOf(
            AvailableWorkoutPhase("user-warm", "Warm Up", 100, false),
            AvailableWorkoutPhase("sys-warm", "Warmup", 1, true),
            AvailableWorkoutPhase("user-strength", "strength", 101, false)
        )
        assertEquals("sys-warm", WorkoutBuilderRules.resolveStandardPhase(warmUp, available)?.id)
        assertEquals("user-strength", WorkoutBuilderRules.resolveStandardPhase(strength, available)?.id)
        assertNull(WorkoutBuilderRules.resolveStandardPhase(mobility, available))
    }

    @Test fun `contains standard phase matches by key`() {
        val warmUp = PhaseCatalog.standard.first { it.name == "Warm-Up" }
        assertTrue(WorkoutBuilderRules.containsStandardPhase(Workout(phases = listOf(phase("w", "Warmup", system = true))), warmUp))
        assertFalse(WorkoutBuilderRules.containsStandardPhase(Workout(phases = listOf(phase("s", "Strength"))), warmUp))
    }

    // MARK: Move to Phase (PRD §19, PH-11)

    @Test fun `move all appends in source order and rehomes tasks`() {
        val src = phase("src", "Strength", row(move("a")), row(rest("r")), row(move("b"), move("c")))
        val dst = phase("dst", "Conditioning", row(move("x")))
        val out = WorkoutBuilderRules.movingRows(listOf(src, dst), 0, 1, WorkoutBuilderRules.rowLeadIds(src))
        assertTrue(out[0].taskRows.isEmpty())
        assertEquals(listOf("x", "a", "r", "b"), out[1].taskRows.map { it.task?.id })
        assertEquals(listOf("c"), out[1].taskRows.last().advancedTasks.map { it.id })
        assertTrue(out[1].allTasks.drop(1).all { it.phaseId == "dst" && it.phaseName == "Conditioning" })
    }

    @Test fun `move one row leaves the rest in place`() {
        val src = phase("src", "Strength", row(move("a")), row(move("b")), row(move("c")))
        val dst = phase("dst", "Core")
        val out = WorkoutBuilderRules.movingRows(listOf(src, dst), 0, 1, listOf("b"))
        assertEquals(listOf("a", "c"), out[0].taskRows.map { it.task?.id })
        assertEquals(listOf("b"), out[1].taskRows.map { it.task?.id })
    }

    @Test fun `move to the same phase or an unknown index is a no-op`() {
        val phases = listOf(phase("src", "Strength", row(move("a"))))
        assertSame(phases, WorkoutBuilderRules.movingRows(phases, 0, 0, listOf("a")))
        assertSame(phases, WorkoutBuilderRules.movingRows(phases, 0, 3, listOf("a")))
    }

    @Test fun `removing a phase restamps orders`() {
        val phases = listOf(phase("a", "Warmup"), phase("b", "Strength"), phase("c", "Cool Down"))
        val out = WorkoutBuilderRules.removingPhase(phases, 1)
        assertEquals(listOf("a", "c"), out.map { it.id })
        assertEquals(listOf(1, 2), out.map { it.order })
    }

    // MARK: Steps

    @Test fun `step counter and progress`() {
        assertEquals("Step 1 of 4", WorkoutBuilderStep.CREATE.counterText)
        assertEquals("25%", WorkoutBuilderStep.CREATE.percentText)
        assertEquals("75%", WorkoutBuilderStep.BUILD.percentText)
        assertEquals(1f, WorkoutBuilderStep.REVIEW.progress)
    }
}
