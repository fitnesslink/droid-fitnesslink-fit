package com.fitnesslink.fit.ui.workout.builder

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddCircleOutline
import androidx.compose.material.icons.filled.FitnessCenter
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Loop
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fitnesslink.fit.model.ExerciseGroupType
import com.fitnesslink.fit.model.WorkoutPhase
import com.fitnesslink.fit.ui.theme.BlueTheme
import com.fitnesslink.fit.ui.theme.FLPrimary
import com.fitnesslink.fit.ui.theme.FLTheme
import com.fitnesslink.fit.ui.theme.OrangeTheme
import com.fitnesslink.fit.ui.theme.PurpleTheme
import com.fitnesslink.fit.ui.workout.GroupEditorView
import com.fitnesslink.fit.ui.workout.MovementEditorRow
import com.fitnesslink.fit.ui.workout.RestEditorRow
import com.fitnesslink.fit.viewmodel.MoveToPhaseContext
import com.fitnesslink.fit.viewmodel.WorkoutBuilderRules
import com.fitnesslink.fit.viewmodel.WorkoutEditorViewModel
import com.fitnesslink.fit.viewmodel.isPhaseExpanded
import com.fitnesslink.fit.viewmodel.movePhaseBy
import com.fitnesslink.fit.viewmodel.removePhaseAt
import com.fitnesslink.fit.viewmodel.togglePhaseExpanded
import com.fitnesslink.fit.workouts.WorkoutStore
import com.fitnesslink.fit.workouts.programming.PhaseCatalog
import kotlinx.coroutines.launch

// Phase cards for the Build and Review steps (Master Workout PRD §8, mock p3
// right / p7 / p11). Review uses the SAME component so everything stays
// editable there (REV-04..08).

/**
 * Workout Structure: every phase card plus the phase dialogs (Rename, Save as
 * Template, Remove populated phase) and Add Phase. [onAddRest] opens the
 * screen's rest sheet for a phase; [onAddPhase] the Add Phase sheet.
 */
@Composable
fun BuilderWorkoutStructure(
    viewModel: WorkoutEditorViewModel,
    onAddPhase: () -> Unit,
    onAddRest: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val scope = rememberCoroutineScope()
    var renameIndex by remember { mutableStateOf<Int?>(null) }
    var renameDraft by remember { mutableStateOf("") }
    var templateIndex by remember { mutableStateOf<Int?>(null) }
    var templateName by remember { mutableStateOf("") }
    var templateResult by remember { mutableStateOf<Pair<String, String>?>(null) }
    var removeIndex by remember { mutableStateOf<Int?>(null) }
    val phases = viewModel.workout.phases

    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        phases.forEachIndexed { index, phase ->
            BuilderPhaseCard(
                phase = phase, index = index, viewModel = viewModel,
                onRename = { renameIndex = index; renameDraft = WorkoutBuilderRules.displayName(phase) },
                onSaveAsTemplate = { templateIndex = index; templateName = WorkoutBuilderRules.displayName(phase) },
                onRemove = { if (phase.taskRows.isEmpty()) viewModel.removePhaseAt(index) else removeIndex = index },
                onAddRest = { onAddRest(index) }
            )
        }
        BuilderOutlinedAction("Add Phase", FLPrimary, Modifier.fillMaxWidth(), icon = Icons.Filled.AddCircleOutline, onClick = onAddPhase)
    }

    renameIndex?.let { index ->
        AlertDialog(
            onDismissRequest = { renameIndex = null },
            title = { Text("Rename Phase") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = renameDraft, onValueChange = { renameDraft = it }, singleLine = true, label = { Text("Phase name") })
                    Text("The new name applies everywhere you use this phase.", fontSize = 12.sp, color = FLTheme.colors.textSecondary)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val name = renameDraft.trim()
                    renameIndex = null
                    if (name.isNotEmpty()) scope.launch { viewModel.renamePhase(index, name) }
                }) { Text("Rename") }
            },
            dismissButton = { TextButton(onClick = { renameIndex = null }) { Text("Cancel") } }
        )
    }
    viewModel.phaseRenameError?.let { msg ->
        AlertDialog(
            onDismissRequest = { viewModel.phaseRenameError = null },
            title = { Text("Couldn't Rename Phase") }, text = { Text(msg) },
            confirmButton = { TextButton(onClick = { viewModel.phaseRenameError = null }) { Text("OK") } }
        )
    }
    templateIndex?.let { index ->
        AlertDialog(
            onDismissRequest = { templateIndex = null },
            title = { Text("Save as Template") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = templateName, onValueChange = { templateName = it }, singleLine = true, label = { Text("Template name") })
                    Text("Saves this phase and its exercises as a reusable template you can add to any workout.", fontSize = 12.sp, color = FLTheme.colors.textSecondary)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val name = templateName.trim()
                    templateIndex = null
                    if (name.isNotEmpty()) scope.launch {
                        templateResult = try {
                            viewModel.savePhaseAsTemplate(index, name)
                            "Template Saved" to "\"$name\" was added to My Phases. You'll find it in the Add Phase sheet."
                        } catch (e: Exception) {
                            "Couldn't Save Template" to WorkoutStore.templateSaveFailureMessage(e)
                        }
                    }
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { templateIndex = null }) { Text("Cancel") } }
        )
    }
    templateResult?.let { (title, message) ->
        AlertDialog(
            onDismissRequest = { templateResult = null }, title = { Text(title) }, text = { Text(message) },
            confirmButton = { TextButton(onClick = { templateResult = null }) { Text("OK") } }
        )
    }
    removeIndex?.let { index ->
        val phase = phases.getOrNull(index)
        if (phase == null) { removeIndex = null; return@let }
        val name = WorkoutBuilderRules.displayName(phase)
        val count = WorkoutBuilderRules.exerciseCount(phase)
        AlertDialog(
            onDismissRequest = { removeIndex = null },
            title = { Text("Remove $name?") },
            text = {
                Text(
                    if (count > 0) "This phase contains ${PhaseCatalog.exerciseCountLine(count)}. Move its items to another phase, or remove the phase and everything in it."
                    else "Move its items to another phase, or remove the phase and everything in it."
                )
            },
            confirmButton = {
                Column(horizontalAlignment = Alignment.End) {
                    if (phases.size > 1) {
                        TextButton(onClick = {
                            removeIndex = null
                            viewModel.moveToPhaseContext = MoveToPhaseContext(taskId = null, sourcePhaseIndex = index, removeSourceAfterMove = true)
                        }) { Text("Move Items & Remove Phase", color = FLPrimary, fontWeight = FontWeight.SemiBold) }
                    }
                    TextButton(onClick = { removeIndex = null; viewModel.removePhaseAt(index) }) {
                        Text("Remove Phase and Contents", color = FLTheme.colors.danger, fontWeight = FontWeight.SemiBold)
                    }
                    TextButton(onClick = { removeIndex = null }) { Text("Cancel", color = FLTheme.colors.textSecondary) }
                }
            }
        )
    }
}

/**
 * One phase card: icon tile, name, "N exercises", Group Exercises (when the
 * expanded phase has an exercise), chevron and ⋯ menu; when expanded, its
 * rows (existing row composables, existing reorder) followed by the
 * persistent actions (Add Exercise / Add Rest, Superset / Circuit / Interval).
 */
@Composable
fun BuilderPhaseCard(
    phase: WorkoutPhase,
    index: Int,
    viewModel: WorkoutEditorViewModel,
    onRename: () -> Unit,
    onSaveAsTemplate: () -> Unit,
    onRemove: () -> Unit,
    onAddRest: () -> Unit
) {
    val expanded = viewModel.isPhaseExpanded(phase.id)
    val exerciseCount = WorkoutBuilderRules.exerciseCount(phase)
    val phaseCount = viewModel.workout.phases.size
    val tint = PhaseCatalog.tint(phase.name)
    val isGrouping = viewModel.groupingPhaseIndex == index
    var showMenu by remember(phase.id) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val shape = RoundedCornerShape(14.dp)

    Column(
        modifier = Modifier.fillMaxWidth().clip(shape).background(FLTheme.colors.surface)
            .border(1.dp, if (expanded) tint.copy(alpha = 0.55f) else FLTheme.colors.border.copy(alpha = 0.5f), shape)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().clickable { viewModel.togglePhaseExpanded(phase.id) }.padding(start = 12.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(modifier = Modifier.size(38.dp).clip(RoundedCornerShape(10.dp)).background(tint.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
                Icon(PhaseCatalog.icon(phase.name), contentDescription = null, tint = tint, modifier = Modifier.size(20.dp))
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(WorkoutBuilderRules.displayName(phase), fontSize = 16.sp, fontWeight = FontWeight.Bold, color = FLTheme.colors.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(PhaseCatalog.exerciseCountLine(exerciseCount), fontSize = 12.sp, color = FLTheme.colors.textSecondary)
            }
            if (expanded && (exerciseCount > 0 || isGrouping)) {
                GroupExercisesHeaderButton(index, viewModel)
            }
            if (!isGrouping) {
                Icon(
                    if (expanded) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
                    contentDescription = if (expanded) "Collapse phase" else "Expand phase", tint = FLTheme.colors.textSecondary,
                    modifier = Modifier.size(32.dp).clip(CircleShape).clickable { viewModel.togglePhaseExpanded(phase.id) }.padding(4.dp)
                )
                Box {
                    Icon(
                        Icons.Filled.MoreHoriz, contentDescription = "Phase actions", tint = FLTheme.colors.textSecondary,
                        modifier = Modifier.size(32.dp).clip(CircleShape).clickable { showMenu = true }.padding(4.dp)
                    )
                    DropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }) {
                        DropdownMenuItem(text = { Text("Rename") }, onClick = { showMenu = false; onRename() })
                        if (index > 0) DropdownMenuItem(text = { Text("Move Up") }, onClick = { showMenu = false; viewModel.movePhaseBy(index, -1) })
                        if (index < phaseCount - 1) DropdownMenuItem(text = { Text("Move Down") }, onClick = { showMenu = false; viewModel.movePhaseBy(index, +1) })
                        DropdownMenuItem(text = { Text("Duplicate Phase") }, onClick = { showMenu = false; scope.launch { viewModel.duplicatePhase(index) } })
                        if (phase.taskRows.isNotEmpty()) DropdownMenuItem(text = { Text("Save as Template") }, onClick = { showMenu = false; onSaveAsTemplate() })
                        DropdownMenuItem(text = { Text("Remove Phase", color = FLTheme.colors.danger) }, onClick = { showMenu = false; onRemove() })
                    }
                }
            }
        }

        if (expanded) {
            Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (phase.taskRows.isEmpty()) {
                    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Box(modifier = Modifier.size(36.dp).clip(CircleShape).background(FLTheme.colors.surfaceMuted), contentAlignment = Alignment.Center) {
                            Icon(Icons.Filled.FitnessCenter, contentDescription = null, tint = FLTheme.colors.textSecondary, modifier = Modifier.size(18.dp))
                        }
                        Text("No exercises added yet", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = FLTheme.colors.textPrimary)
                        Text("Add exercises to start building this phase.", fontSize = 12.sp, color = FLTheme.colors.textSecondary, textAlign = TextAlign.Center)
                    }
                }
                phase.taskRows.forEach { row ->
                    val task = row.task ?: return@forEach
                    when {
                        row.advancedTasks.isNotEmpty() || row.isInterval -> GroupEditorView(row = row, phaseIndex = index, viewModel = viewModel)
                        task.isMovement -> MovementEditorRow(task = task, phaseIndex = index, isSelected = viewModel.selectedTaskIds.contains(task.id), viewModel = viewModel)
                        task.isRest -> RestEditorRow(task = task, phaseIndex = index, viewModel = viewModel)
                    }
                }
                if (!isGrouping) PhaseActions(index, viewModel, onAddRest)
            }
        }
    }
}

/** Persistent phase actions (PRD §8.4): always visible when the phase is expanded. */
@Composable
private fun PhaseActions(index: Int, viewModel: WorkoutEditorViewModel, onAddRest: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 4.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            BuilderOutlinedAction("Add Exercise", FLPrimary, Modifier.weight(1f), icon = Icons.Filled.AddCircleOutline, filled = true) {
                viewModel.activePhaseIndex = index
                viewModel.cancelPendingGroup()
                viewModel.showExerciseBrowser = true
            }
            BuilderOutlinedAction("Add Rest", FLTheme.colors.textPrimary, Modifier.weight(1f), icon = Icons.Outlined.Timer, onClick = onAddRest)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            BuilderOutlinedAction("Superset", PurpleTheme, Modifier.weight(1f), icon = Icons.Filled.Sync) {
                viewModel.activePhaseIndex = index
                viewModel.cancelPendingGroup()
                viewModel.pendingGroupType = ExerciseGroupType.Superset
                viewModel.showExerciseBrowser = true
            }
            BuilderOutlinedAction("Circuit", OrangeTheme, Modifier.weight(1f), icon = Icons.Filled.Loop) {
                viewModel.activePhaseIndex = index
                viewModel.cancelPendingGroup()
                viewModel.pendingGroupType = ExerciseGroupType.Circuit
                viewModel.showExerciseBrowser = true
            }
            BuilderOutlinedAction("Interval", BlueTheme, Modifier.weight(1f), icon = Icons.Filled.Timer) { viewModel.beginIntervalSetup(index) }
        }
    }
}
