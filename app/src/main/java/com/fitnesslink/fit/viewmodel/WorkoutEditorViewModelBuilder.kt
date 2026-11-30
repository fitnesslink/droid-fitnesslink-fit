package com.fitnesslink.fit.viewmodel

import com.fitnesslink.fit.classification.ClassificationStore
import com.fitnesslink.fit.model.TaskRow
import com.fitnesslink.fit.model.Workout
import com.fitnesslink.fit.model.WorkoutPhase
import com.fitnesslink.fit.model.api.AvailableWorkoutPhase
import com.fitnesslink.fit.persistence.DatabaseManager
import com.fitnesslink.fit.workouts.WorkoutPhaseStore
import com.fitnesslink.fit.workouts.WorkoutRowOps
import com.fitnesslink.fit.workouts.programming.PhaseCatalog
import com.fitnesslink.fit.workouts.programming.ProgrammingSummary
import com.fitnesslink.fit.workouts.programming.TrainingFocusCatalog

// Workout Builder flow (Master Workout PRD §4 phases, §8 organization, §9
// creation & saving). Builder-level logic only: the 4-step creation flow,
// phase cards (expand / collapse / reorder / remove), the Add Phase catalog
// mapping, Move to Phase, save validation and Discard Changes. Grouping,
// intervals and metric programming live in WorkoutEditorViewModelProgramming.kt.
// Port of iOS `WorkoutEditorViewModel+Builder`.

/** Steps of the new-workout creation flow (PRD §5.2, mock p1–p3, p11). Editing an existing workout starts at [BUILD] (SAVE-11). */
enum class WorkoutBuilderStep(val number: Int) {
    CREATE(1), DETAILS(2), BUILD(3), REVIEW(4);

    /** 0.25 / 0.5 / 0.75 / 1.0 for the progress bar. */
    val progress: Float get() = number.toFloat() / COUNT
    val percentText: String get() = "${number * 100 / COUNT}%"
    val counterText: String get() = "Step $number of $COUNT"

    companion object {
        const val COUNT = 4
    }
}

/** Pure builder rules (JVM-tested): save validation, phase naming / mapping, phase list transforms. */
object WorkoutBuilderRules {
    const val MISSING_NAME_MESSAGE = "Add a workout name to save."
    const val MISSING_EXERCISE_MESSAGE = "Add at least one exercise to save."

    private fun tasks(row: TaskRow) = listOfNotNull(row.task) + row.advancedTasks

    /** Exercises in a phase: every non-rest task, block members included. */
    fun exerciseCount(phase: WorkoutPhase): Int =
        phase.taskRows.sumOf { row -> tasks(row).count { it.isMovement || !it.isRest } }

    fun exerciseCount(workout: Workout): Int = workout.phases.sumOf(::exerciseCount)

    /** The PRD §21.2 minimums: a name and at least one exercise. Optional details never block. */
    fun saveValidationMessage(workout: Workout): String? = when {
        workout.name.isBlank() -> MISSING_NAME_MESSAGE
        exerciseCount(workout) == 0 -> MISSING_EXERCISE_MESSAGE
        else -> null
    }

    /** Standard system phases use the catalog spelling ("Warmup" → "Warm-Up"); everything else keeps its own name. */
    fun displayName(phase: WorkoutPhase): String {
        if (!phase.isSystem) return phase.name
        val entry = PhaseCatalog.entry(phase.name) ?: return phase.name
        return if (PhaseCatalog.normalized(entry.name) == PhaseCatalog.normalized(phase.name)) entry.name else phase.name
    }

    /**
     * The catalog phase a standard Add Phase row maps to: the system phase
     * with the same key ("Warmup" = Warm-Up), else the user's own phase of
     * that name, else null (caller creates a user phase).
     */
    fun resolveStandardPhase(entry: PhaseCatalog.Entry, available: List<AvailableWorkoutPhase>): AvailableWorkoutPhase? {
        val key = PhaseCatalog.normalized(entry.name)
        return available.firstOrNull { it.isSystem && PhaseCatalog.normalized(it.name) == key }
            ?: available.firstOrNull { !it.isSystem && PhaseCatalog.normalized(it.name) == key }
    }

    /** True when the workout already has this standard phase (by key). */
    fun containsStandardPhase(workout: Workout, entry: PhaseCatalog.Entry): Boolean {
        val key = PhaseCatalog.normalized(entry.name)
        return workout.phases.any { PhaseCatalog.normalized(it.name) == key }
    }

    /** Row lead-task ids of a phase in display order (what "move all items" carries over). */
    fun rowLeadIds(phase: WorkoutPhase): List<String> = phase.taskRows.mapNotNull { it.task?.id }

    /**
     * Move the rows led by [taskIds] (in that order) from [source] to the
     * END of [destination], rehomed to the destination phase. Order within
     * the moved set is preserved; nothing else changes.
     */
    fun movingRows(phases: List<WorkoutPhase>, source: Int, destination: Int, taskIds: List<String>): List<WorkoutPhase> {
        if (source !in phases.indices || destination !in phases.indices || source == destination) return phases
        val ids = taskIds.toSet()
        val src = phases[source]
        val dst = phases[destination]
        val moving = taskIds.mapNotNull { id -> src.taskRows.firstOrNull { it.task?.id == id } }
        if (moving.isEmpty()) return phases
        val out = phases.toMutableList()
        out[source] = src.copy(taskRows = src.taskRows.filterNot { row -> row.task?.id?.let(ids::contains) == true })
        out[destination] = dst.copy(taskRows = dst.taskRows + moving.map { WorkoutRowOps.rehomed(it, dst) })
        return out
    }

    /** Drop phase [index] and its contents, re-stamping orders. */
    fun removingPhase(phases: List<WorkoutPhase>, index: Int): List<WorkoutPhase> {
        if (index !in phases.indices) return phases
        return WorkoutRowOps.restampPhaseOrders(phases.filterIndexed { i, _ -> i != index })
    }

    /** Task ids (leads + members) held by a phase. */
    fun taskIds(phase: WorkoutPhase): Set<String> = phase.taskRows.flatMap { row -> tasks(row).map { it.id } }.toSet()
}

// MARK: - Expand / collapse (PRD §8.3 PH-07/08) — visual only

fun WorkoutEditorViewModel.isPhaseExpanded(phaseId: String): Boolean = !collapsedPhaseIds.contains(phaseId)

fun WorkoutEditorViewModel.togglePhaseExpanded(phaseId: String) {
    collapsedPhaseIds = if (collapsedPhaseIds.contains(phaseId)) collapsedPhaseIds - phaseId else collapsedPhaseIds + phaseId
}

fun WorkoutEditorViewModel.expandPhase(phaseId: String) { collapsedPhaseIds = collapsedPhaseIds - phaseId }

fun WorkoutEditorViewModel.expandAllPhases() { collapsedPhaseIds = emptySet() }

// MARK: - Phase reorder / remove (PRD §8.3 PH-05, PH-09..12)

/** Move Up (-1) / Move Down (+1); programming rides along and grouping mode stays on the same phase. */
fun WorkoutEditorViewModel.movePhaseBy(index: Int, offset: Int) {
    val target = index + offset
    if (index !in workout.phases.indices || target !in workout.phases.indices) return
    movePhase(index, up = offset < 0)
    when (groupingPhaseIndex) {
        index -> groupingPhaseIndex = target
        target -> groupingPhaseIndex = index
    }
}

/** Remove a phase and everything in it (empty phase, or "Remove Phase and Contents"). The catalog phase itself is untouched. */
fun WorkoutEditorViewModel.removePhaseAt(index: Int) {
    val removed = workout.phases.getOrNull(index) ?: return
    workout = workout.copy(phases = WorkoutBuilderRules.removingPhase(workout.phases, index))
    collapsedPhaseIds = collapsedPhaseIds - removed.id
    selectedTaskIds = selectedTaskIds - WorkoutBuilderRules.taskIds(removed)
    groupingPhaseIndex?.let { g ->
        if (g == index) { groupingPhaseIndex = null; cancelMultiSelect() }
        else if (g > index) groupingPhaseIndex = g - 1
    }
    if (activePhaseIndex >= workout.phases.size) activePhaseIndex = maxOf(0, workout.phases.size - 1)
    isDirty = true
}

// MARK: - Add Phase (PRD §8.2, contract §4)

/** Attach a catalog phase and expand it (PH-03). Already attached → just expands it. */
fun WorkoutEditorViewModel.attachPhase(phase: AvailableWorkoutPhase) {
    addPhase(phase)
    workout.phases.firstOrNull { it.id.equals(phase.id, ignoreCase = true) }?.let { expandPhase(it.id) }
}

/** Resolve (or create) the catalog phase for a standard Add Phase row. */
suspend fun catalogPhaseFor(entry: PhaseCatalog.Entry): AvailableWorkoutPhase {
    WorkoutBuilderRules.resolveStandardPhase(entry, WorkoutPhaseStore.available.value)?.let { return it }
    return try {
        val id = WorkoutPhaseStore.create(entry.name)
        AvailableWorkoutPhase(id = id, name = entry.name, sortOrder = 0, isSystem = false)
    } catch (e: WorkoutPhaseStore.PhaseError.DuplicateName) {
        // The server already has it but the cache didn't — refresh and map.
        WorkoutPhaseStore.refresh()
        WorkoutBuilderRules.resolveStandardPhase(entry, WorkoutPhaseStore.available.value) ?: throw e
    }
}

/** Add a standard phase (system, else the user's phase of that name, else a new user phase), expanded. Returns an error message or null. */
suspend fun WorkoutEditorViewModel.addStandardPhase(entry: PhaseCatalog.Entry): String? = try {
    attachPhase(catalogPhaseFor(entry))
    null
} catch (e: Exception) {
    e.message ?: "Couldn't add the phase. Please try again."
}

/** "Build a Workout" from an exercise: new workouts have no phases, so attach Exercises (system or user) and return its index. */
suspend fun WorkoutEditorViewModel.ensureExercisesPhase(): Int? {
    val entry = PhaseCatalog.standard.firstOrNull { it.name == "Exercises" } ?: return null
    val key = PhaseCatalog.normalized(entry.name)
    workout.phases.indexOfFirst { PhaseCatalog.normalized(it.name) == key }.takeIf { it >= 0 }?.let { return it }
    val phase = runCatching { catalogPhaseFor(entry) }.getOrNull() ?: return null
    attachPhase(phase)
    return workout.phases.indexOfFirst { it.id.equals(phase.id, ignoreCase = true) }.takeIf { it >= 0 }
}

// MARK: - Move to Phase (PRD §19.2 ORG-06..09, PH-11)

/**
 * Apply a Move to Phase pick: one row ([MoveToPhaseContext.taskId]) or every
 * row of the source phase in order; optionally removes the emptied source.
 * Then expands the destination and posts the "Moved to <Phase>" toast.
 */
fun WorkoutEditorViewModel.performMove(context: MoveToPhaseContext, destination: Int) {
    val phases = workout.phases
    if (destination !in phases.indices || context.sourcePhaseIndex !in phases.indices || destination == context.sourcePhaseIndex) return
    val destinationId = phases[destination].id
    val destinationName = WorkoutBuilderRules.displayName(phases[destination])
    val sourceId = phases[context.sourcePhaseIndex].id
    val ids = context.taskId?.let { listOf(it) } ?: WorkoutBuilderRules.rowLeadIds(phases[context.sourcePhaseIndex])
    workout = workout.copy(phases = WorkoutBuilderRules.movingRows(phases, context.sourcePhaseIndex, destination, ids))
    if (context.removeSourceAfterMove) {
        workout.phases.indexOfFirst { it.id == sourceId }.takeIf { it >= 0 }?.let { removePhaseAt(it) }
    }
    expandPhase(destinationId)
    moveToPhaseContext = null
    toastMessage = "Moved to $destinationName"
    isDirty = true
}

// MARK: - Save validation / discard (PRD §21.2, §21.4)

/** Everything that stops a save before it starts: the PRD minimums, then component rules (EMOM time target vs interval). */
val WorkoutEditorViewModel.saveBlockingMessage: String?
    get() = WorkoutBuilderRules.saveValidationMessage(workout) ?: emomSaveBlockingMessage

/**
 * Revert the draft to the last successful save (or load). A workout that
 * was never saved just stays unsaved — nothing is deleted. Keeps the current
 * id (a create may have swapped the local id for the server's).
 */
fun WorkoutEditorViewModel.discardUnsavedChanges() {
    lastSavedWorkout?.let { workout = it.copy(id = workout.id) }
    groupingPhaseIndex = null
    moveToPhaseContext = null
    cancelMultiSelect()
    isDirty = false
}

// MARK: - Training focus (PRD §2)

/** Set (or clear with null / blank) the workout's training focus. */
fun WorkoutEditorViewModel.setTrainingFocus(label: String?) {
    val value = label?.let(TrainingFocusCatalog::normalize) ?: ""
    if (value == workout.trainingFocus) return
    workout = workout.copy(trainingFocus = value)
    isDirty = true
}

/** Distinct non-preset training focuses on the user's own cached workouts (offered after the saved custom ones). */
fun ownWorkoutTrainingFocuses(): List<String> = runCatching {
    DatabaseManager.allWorkouts()
        .filter { it.contributorId == null && it.sharedByUserId == null }
        .map { it.trainingFocus.trim() }
        .filter { it.isNotEmpty() && !TrainingFocusCatalog.isPreset(it) }
        .distinctBy { it.lowercase() }
}.getOrDefault(emptyList())

// MARK: - Summary chips (Build summary card / Review meta line)

/** "45 min", null when unset. */
val WorkoutEditorViewModel.summaryTimeText: String?
    get() = workout.time.trim().ifEmpty { null }

/** "Beginner – Intermediate" (PRD §4.3), null when unset. */
val WorkoutEditorViewModel.summaryLevelText: String?
    get() {
        val levels = workout.trainingLevels.ifEmpty { listOfNotNull(workout.trainingLevel.ifEmpty { null }) }
        return ProgrammingSummary.levels(levels).ifEmpty { null }
    }

val WorkoutEditorViewModel.summaryLocationText: String?
    get() = workout.location.trim().ifEmpty { null }

val WorkoutEditorViewModel.summaryFocusText: String?
    get() = workout.trainingFocus.trim().ifEmpty { null }

val WorkoutEditorViewModel.summaryEquipmentText: String?
    get() = equipmentTags.selectedIds.mapNotNull { ClassificationStore.equipmentName(it) }.sorted().joinToString(", ").ifEmpty { null }

val WorkoutEditorViewModel.summaryAnatomyText: String?
    get() = anatomyTags.selectedIds.mapNotNull { ClassificationStore.anatomyName(it) }.sorted().joinToString(", ").ifEmpty { null }
