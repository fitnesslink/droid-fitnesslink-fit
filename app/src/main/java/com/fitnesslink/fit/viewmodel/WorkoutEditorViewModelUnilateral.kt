package com.fitnesslink.fit.viewmodel

import com.fitnesslink.fit.model.IntervalMath
import com.fitnesslink.fit.model.IntervalSideAssignment
import com.fitnesslink.fit.model.SideExecution
import com.fitnesslink.fit.model.TargetBasis
import com.fitnesslink.fit.model.isUnilateralExecution

// Unilateral Exercise PRD (UE-03, UE-04) builder actions. Port of the iOS
// `WorkoutEditorViewModel+Builder` unilateral extension. Contract:
// fitnesslink-platform docs/architecture/unilateral-exercise-prd.md.

/** Sequential "Rest Between Sides" (reps-based work). null = default 0. */
fun WorkoutEditorViewModel.setSideRest(seconds: Int?, taskId: String) {
    forTask(taskId) { it.copy(sideRestSeconds = seconds?.coerceIn(0, 3600)) }
    isDirty = true
}

/** Sequential "Switch-Side Transition" (timed work). null = default 5. */
fun WorkoutEditorViewModel.setSideTransition(seconds: Int?, taskId: String) {
    forTask(taskId) { it.copy(sideTransitionSeconds = seconds?.coerceIn(0, 3600)) }
    isDirty = true
}

/** Sequential member of a Tabata / HIIT / EMOM block (UE-04.3..04.5). */
fun WorkoutEditorViewModel.setSideExecution(value: SideExecution, taskId: String) {
    forTask(taskId) { it.copy(sideExecution = value) }
    isDirty = true
}

/** Alternating work may switch its target basis to per side. */
fun WorkoutEditorViewModel.setTargetBasis(basis: TargetBasis, taskId: String) {
    forTask(taskId) { if (it.isUnilateralExecution) it.copy(targetBasis = basis) else it }
    isDirty = true
}

/** Assigned work intervals for an interval member (uneven-side notice); null outside interval blocks. */
fun WorkoutEditorViewModel.intervalOccurrences(taskId: String): Int? {
    for (phase in workout.phases) for (row in phase.taskRows) {
        val lead = row.task ?: continue
        val members = listOf(lead) + row.advancedTasks.filter { it.isMovement }
        val index = members.indexOfFirst { it.id == taskId }
        if (index < 0) continue
        if (!row.isInterval && !lead.isInterval) return null
        val plan = IntervalMath.plan(lead, rowTotalRounds = row.totalRounds, mode = row.intervalMode ?: lead.intervalMode, exerciseCount = members.size)
        return IntervalSideAssignment.occurrences(index, members.size, plan)
    }
    return null
}

/** Programmed work interval (seconds) of the interval block holding [taskId] — Side Execution card descriptions (UE-04.3..04.5). */
fun WorkoutEditorViewModel.intervalWorkSeconds(taskId: String): Int? {
    for (phase in workout.phases) for (row in phase.taskRows) {
        val lead = row.task ?: continue
        val members = listOf(lead) + row.advancedTasks.filter { it.isMovement }
        if (members.none { it.id == taskId }) continue
        if (!row.isInterval && !lead.isInterval) return null
        return IntervalMath.plan(lead, rowTotalRounds = row.totalRounds, mode = row.intervalMode ?: lead.intervalMode, exerciseCount = members.size).workSeconds
    }
    return null
}

/** Superset / circuit "Rest Between Exercises" (lead task, UE-04.1/2). Between exercises in a round, never after the last. */
fun WorkoutEditorViewModel.updateExerciseRestBetweenExercises(taskId: String, seconds: Int) {
    forRow(taskId) { it.copy(task = it.task?.copy(exerciseRestSeconds = maxOf(0, seconds))) }
    isDirty = true
}
