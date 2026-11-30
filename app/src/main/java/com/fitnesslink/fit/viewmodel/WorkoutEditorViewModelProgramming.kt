package com.fitnesslink.fit.viewmodel

import com.fitnesslink.fit.classification.ClassificationStore
import com.fitnesslink.fit.model.ExerciseGroupType
import com.fitnesslink.fit.model.IntervalSequence
import com.fitnesslink.fit.model.MovementLibraryItem
import com.fitnesslink.fit.model.ProgramMetric
import com.fitnesslink.fit.model.TaskRow
import com.fitnesslink.fit.model.WorkoutTask
import com.fitnesslink.fit.workouts.programming.GroupingRules
import com.fitnesslink.fit.workouts.programming.ProgramMetrics
import com.fitnesslink.fit.workouts.programming.ProgrammingOps
import com.fitnesslink.fit.workouts.programming.QuickProgrammingPreset

// Master Workout Builder PRD v1.0 — programming area (contract §3, §5, §6,
// §7, §8): Universal Exercise Programming, grouping, block rounds, member
// removal rules, block member reorder, Tabata / HIIT sequencing. Port of iOS
// `WorkoutEditorViewModel+Programming.swift`; the pure transformations live in
// `ProgrammingOps` (JVM-tested).

// MARK: - Lookup

/** Any task in the workout (loose, lead or block member). */
fun WorkoutEditorViewModel.taskWithId(id: String): WorkoutTask? {
    for (phase in workout.phases) for (row in phase.taskRows) {
        if (row.task?.id == id) return row.task
        row.advancedTasks.firstOrNull { it.id == id }?.let { return it }
    }
    return null
}

/** (phaseIndex, rowIndex) of the row holding [taskId] as its lead OR as a block member. */
fun WorkoutEditorViewModel.rowLocationContaining(taskId: String): Pair<Int, Int>? {
    workout.phases.forEachIndexed { pi, phase ->
        val ri = phase.taskRows.indexOfFirst { row -> row.task?.id == taskId || row.advancedTasks.any { it.id == taskId } }
        if (ri >= 0) return pi to ri
    }
    return null
}

/** The live row holding [taskId] (lead or member). */
fun WorkoutEditorViewModel.rowContaining(taskId: String): TaskRow? =
    rowLocationContaining(taskId)?.let { (pi, ri) -> workout.phases[pi].taskRows[ri] }

private fun WorkoutEditorViewModel.replaceRow(phaseIndex: Int, rowIndex: Int, transform: (TaskRow) -> TaskRow) {
    updatePhase(phaseIndex) { p ->
        val rows = p.taskRows.toMutableList()
        rows[rowIndex] = transform(rows[rowIndex])
        p.copy(taskRows = rows)
    }
    isDirty = true
}

/** Equipment names of a library exercise (for the metric heuristic). */
fun equipmentNames(movement: MovementLibraryItem): List<String> =
    movement.equipmentIds.mapNotNull { ClassificationStore.equipmentName(it) }

// MARK: - Programming card actions

fun WorkoutEditorViewModel.programMetrics(taskId: String): List<ProgramMetric> =
    taskWithId(taskId)?.let(ProgramMetrics::resolved) ?: listOf(ProgramMetric.REPS)

fun WorkoutEditorViewModel.addProgramMetric(metric: ProgramMetric, taskId: String) {
    forTask(taskId) { ProgrammingOps.addingMetric(it, metric) }
    isDirty = true
}

fun WorkoutEditorViewModel.removeProgramMetric(metric: ProgramMetric, taskId: String) {
    forTask(taskId) { ProgrammingOps.removingMetric(it, metric) }
    isDirty = true
}

fun WorkoutEditorViewModel.setProgramValue(metric: ProgramMetric, value: Double?, taskId: String) {
    forTask(taskId) { ProgrammingOps.withValue(it, metric, value) }
    isDirty = true
}

fun WorkoutEditorViewModel.setSetProgramValue(metric: ProgramMetric, value: Double?, setNumber: Int, taskId: String) {
    forTask(taskId) { task ->
        var unit = task.distanceUnit
        val configs = task.setConfigs.map { c ->
            if (c.setNumber != setNumber) c
            else ProgrammingOps.withValue(c, metric, value, unit).also { if (unit == null) unit = it.distanceUnit }
        }
        task.copy(setConfigs = configs, distanceUnit = unit)
    }
    isDirty = true
}

/** Sets stepper (individual exercises). New sets copy the last set. */
fun WorkoutEditorViewModel.setProgramSets(sets: Int, taskId: String) {
    forTask(taskId) { ProgrammingOps.resizeSets(it, sets) }
    isDirty = true
}

/** Quick Programming chip: sets + primary target only (PRD §10.5). */
fun WorkoutEditorViewModel.applyQuickPreset(preset: QuickProgrammingPreset, taskId: String) {
    forTask(taskId) { ProgrammingOps.applyQuickPreset(it, preset) }
    isDirty = true
}

/** "Edit Each Set Individually" ([count] = sets) / "Edit Each Round Individually" ([count] = block rounds, [grouped]). */
fun WorkoutEditorViewModel.setEditIndividually(on: Boolean, taskId: String, count: Int, grouped: Boolean) {
    forTask(taskId) { ProgrammingOps.editIndividually(it, on, count, grouped) }
    isDirty = true
}

fun WorkoutEditorViewModel.openExerciseHistory(taskId: String) {
    val t = taskWithId(taskId) ?: return
    exerciseHistoryContext = ExerciseHistoryContext(taskId = t.id, movementId = t.movementId ?: "", exerciseName = t.name)
}

/** ⋯ → Move to Phase (the builder presents the slide-up selector from [WorkoutEditorViewModel.moveToPhaseContext]). */
fun WorkoutEditorViewModel.requestMoveToPhase(taskId: String, phaseIndex: Int) {
    moveToPhaseContext = MoveToPhaseContext(taskId = taskId, sourcePhaseIndex = phaseIndex)
}

// MARK: - Grouping (PRD §11.4, contract §5)

/** Enter "Group Exercises" selection mode on a phase, optionally pre-selecting [preselect]. */
fun WorkoutEditorViewModel.beginGrouping(phaseIndex: Int, preselect: String? = null) {
    if (phaseIndex !in workout.phases.indices) return
    expandedTaskId = null
    groupingPhaseIndex = phaseIndex
    isMultiSelectMode = false
    selectedTaskIds = setOfNotNull(preselect)
}

fun WorkoutEditorViewModel.cancelGrouping() {
    groupingPhaseIndex = null
    selectedTaskIds = emptySet()
    isMultiSelectMode = false
}

/** Loose exercises only — rests and existing blocks can't be picked. */
fun isGroupable(row: TaskRow): Boolean {
    val t = row.task ?: return false
    if (t.isRest || !t.isMovement) return false
    return row.advancedTasks.isEmpty() && !row.isSuperset && !row.isCircuit && !row.isInterval
}

fun WorkoutEditorViewModel.toggleGroupingSelection(taskId: String) {
    selectedTaskIds = if (selectedTaskIds.contains(taskId)) selectedTaskIds - taskId else selectedTaskIds + taskId
}

/** Picked exercise ids in the grouping phase, in phase order. */
val WorkoutEditorViewModel.groupingSelection: List<String>
    get() {
        val pi = groupingPhaseIndex ?: return emptyList()
        val phase = workout.phases.getOrNull(pi) ?: return emptyList()
        return phase.taskRows.filter(::isGroupable).mapNotNull { it.task?.id }.filter { selectedTaskIds.contains(it) }
    }

fun WorkoutEditorViewModel.canCreateGroup(type: ExerciseGroupType): Boolean =
    GroupingRules.isValid(type, groupingSelection.size)

/**
 * Selection bar action. Interval routes through the Select Interval Style
 * sheet first ([WorkoutEditorViewModel.beginIntervalFromSelection]);
 * superset / circuit group at once with shared rounds = max sets.
 */
fun WorkoutEditorViewModel.commitGrouping(type: ExerciseGroupType) {
    val pi = groupingPhaseIndex ?: return
    if (!canCreateGroup(type)) return
    selectedTaskIds = groupingSelection.toSet()
    if (type == ExerciseGroupType.Interval) {
        groupingPhaseIndex = null
        beginIntervalFromSelection()
    } else {
        createGroup(type, pi)
        groupingPhaseIndex = null
        selectedTaskIds = emptySet()
    }
}

/**
 * After [WorkoutEditorViewModel.createGroup] built a superset / circuit row
 * from tasks whose set counts were [setCounts]: apply the shared rounds
 * (max sets), per-round extension and the 60 sec round-rest default.
 */
internal fun WorkoutEditorViewModel.applySharedRounds(leadTaskId: String, setCounts: List<Int>) {
    val (pi, ri) = locateRow(leadTaskId) ?: return
    replaceRow(pi, ri) { ProgrammingOps.withSharedRounds(it, setCounts) }
}

// MARK: - Block rounds (PRD §11.7)

/** True when lowering a superset / circuit to [rounds] would drop a customized per-round target — confirm first. */
fun WorkoutEditorViewModel.blockRoundsDecreaseNeedsConfirm(taskId: String, rounds: Int): Boolean =
    rowContaining(taskId)?.let { ProgrammingOps.roundsDecreaseNeedsConfirm(it, rounds) } ?: false

/** Shared rounds for a superset / circuit: every member follows; added rounds copy each member's last round. */
fun WorkoutEditorViewModel.setBlockRounds(taskId: String, rounds: Int) {
    val (pi, ri) = rowLocationContaining(taskId) ?: return
    replaceRow(pi, ri) { ProgrammingOps.withBlockRounds(it, rounds) }
}

// MARK: - Removing a member (PRD §11.10)

fun WorkoutEditorViewModel.memberRemoval(taskId: String): ProgrammingOps.MemberRemoval =
    rowContaining(taskId)?.let(ProgrammingOps::memberRemoval) ?: ProgrammingOps.MemberRemoval.DIRECT

/** Remove the member (a block that falls below its minimum is ungrouped by `removedGroupMember`). */
fun WorkoutEditorViewModel.removeBlockMember(taskId: String) {
    val (pi, _) = rowLocationContaining(taskId) ?: return
    removeGroupMember(taskId, pi)
}

/** Circuit of 3 → remove one member and keep the other two as a superset (rounds, round rest and targets unchanged). */
fun WorkoutEditorViewModel.removeMemberConvertingToSuperset(taskId: String) {
    val (pi, ri) = rowLocationContaining(taskId) ?: return
    replaceRow(pi, ri, ProgrammingOps::convertedToSuperset)
    removeGroupMember(taskId, pi)
}

/** Remove the whole block containing [taskId]. */
fun WorkoutEditorViewModel.removeBlockContaining(taskId: String) {
    val (pi, ri) = rowLocationContaining(taskId) ?: return
    updatePhase(pi) { p -> p.copy(taskRows = p.taskRows.filterIndexed { i, _ -> i != ri }) }
    isDirty = true
}

/** Ungroup the block containing [taskId] (PRD §11.9). */
fun WorkoutEditorViewModel.ungroupBlockContaining(taskId: String) {
    val (pi, ri) = rowLocationContaining(taskId) ?: return
    val leadId = workout.phases[pi].taskRows[ri].task?.id ?: return
    ungroupExercise(leadId, pi)
}

// MARK: - Reorder inside a block (PRD §19.2)

/** Move a member onto another member's slot in the same block; lead-owned config migrates with the lead. */
fun WorkoutEditorViewModel.reorderBlockMember(draggedTaskId: String, ontoTaskId: String) {
    val loc = rowLocationContaining(draggedTaskId) ?: return
    if (rowLocationContaining(ontoTaskId) != loc) return
    replaceRow(loc.first, loc.second) { ProgrammingOps.reorderedMember(it, draggedTaskId, ontoTaskId) }
}

// MARK: - Tabata / HIIT timing (PRD §13–15, contract §6)

fun WorkoutEditorViewModel.setIntervalSequence(sequence: IntervalSequence, taskId: String) =
    forRow(taskId) { it.copy(task = it.task?.copy(intervalSequence = sequence)) }

/** Store N (total work intervals per cycle) on the block. */
fun WorkoutEditorViewModel.setIntervalRounds(rounds: Int, taskId: String) = updateGroupRounds(taskId, maxOf(1, rounds))

/** Tabata / HIIT cycles (C) and rest between cycles (B). */
fun WorkoutEditorViewModel.setIntervalCycles(cycles: Int, taskId: String) = updateIntervalSets(taskId, maxOf(1, cycles))

/** Interval block notes — the lead's `coachNotes` for every interval style (blank clears). */
fun WorkoutEditorViewModel.setBlockCoachNotes(notes: String, taskId: String) =
    forRow(taskId) { it.copy(task = it.task?.copy(coachNotes = notes.takeIf { n -> n.isNotBlank() })) }

/**
 * Superset removal "Ungroup": the block is ungrouped (rounds → sets) and the
 * picked exercise removed; the survivor stays as an individual exercise.
 */
fun WorkoutEditorViewModel.ungroupRemovingMember(taskId: String) {
    val (pi, ri) = rowLocationContaining(taskId) ?: return
    val leadId = workout.phases[pi].taskRows[ri].task?.id ?: return
    updatePhase(pi) { p ->
        p.copy(taskRows = ProgrammingOps.ungrouped(p.taskRows, leadId).filter { it.task?.id != taskId })
    }
    isDirty = true
}
