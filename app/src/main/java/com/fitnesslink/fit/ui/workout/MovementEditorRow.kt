package com.fitnesslink.fit.ui.workout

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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DragIndicator
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fitnesslink.fit.media.MediaRef
import com.fitnesslink.fit.model.WorkoutTask
import com.fitnesslink.fit.ui.components.FLImageView
import com.fitnesslink.fit.ui.theme.FLPrimary
import com.fitnesslink.fit.ui.theme.FLTheme
import com.fitnesslink.fit.viewmodel.WorkoutEditorViewModel
import com.fitnesslink.fit.viewmodel.beginGrouping
import com.fitnesslink.fit.viewmodel.requestMoveToPhase
import com.fitnesslink.fit.viewmodel.toggleGroupingSelection
import com.fitnesslink.fit.workouts.programming.ProgrammingSummary

/**
 * Loose exercise programming card (Master Workout PRD §10, mock p5–7).
 * Collapsed: drag handle · thumbnail · name · summary (`3 sets · 10 reps ·
 * 30 lbs`) · ⋯ · chevron. Expanded: [ExerciseProgrammingEditor]. While the
 * phase is in Group Exercises mode the handle becomes a selection circle and
 * a tap toggles the pick. ⋯: Replace Exercise, Move to Phase, Move Up / Down,
 * Remove Exercise. [dragHandleModifier] lets the builder attach its
 * long-press reorder gesture to the handle.
 */
@Composable
fun MovementEditorRow(
    task: WorkoutTask,
    phaseIndex: Int,
    isSelected: Boolean,
    viewModel: WorkoutEditorViewModel,
    modifier: Modifier = Modifier,
    dragHandleModifier: Modifier = Modifier
) {
    val taskId = task.id
    val grouping = viewModel.groupingPhaseIndex == phaseIndex
    val legacySelect = viewModel.isMultiSelectMode
    val picked = if (grouping) viewModel.selectedTaskIds.contains(taskId) else isSelected
    val isExpanded = viewModel.expandedTaskId == taskId && !grouping
    var showMenu by remember(taskId) { mutableStateOf(false) }
    val phaseCount = viewModel.workout.phases.size

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(FLTheme.colors.surface)
            .then(if (isExpanded) Modifier.border(1.dp, FLTheme.colors.border, RoundedCornerShape(12.dp)) else Modifier)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable {
                    when {
                        grouping -> viewModel.toggleGroupingSelection(taskId)
                        legacySelect -> viewModel.toggleTaskSelection(taskId)
                        else -> viewModel.expandedTaskId = if (isExpanded) null else taskId
                    }
                }
                .padding(horizontal = 10.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (grouping || legacySelect) {
                Icon(
                    if (picked) Icons.Filled.CheckCircle else Icons.Filled.RadioButtonUnchecked,
                    contentDescription = if (picked) "Selected" else "Not selected",
                    tint = if (picked) FLPrimary else FLTheme.colors.textTertiary,
                    modifier = Modifier.size(24.dp)
                )
            } else {
                Icon(
                    Icons.Filled.DragIndicator, contentDescription = "Reorder", tint = FLTheme.colors.textTertiary,
                    modifier = dragHandleModifier.size(20.dp)
                )
            }

            ExerciseThumb(task)

            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(task.name, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = FLTheme.colors.textPrimary,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    if (isExpanded) {
                        // Link icon starts Group Exercises with this exercise preselected (PRD §11.3 Method A).
                        Icon(
                            Icons.Filled.Link, contentDescription = "Group Exercises", tint = FLPrimary,
                            modifier = Modifier.size(18.dp).clip(RoundedCornerShape(9.dp)).clickable { viewModel.beginGrouping(phaseIndex, taskId) }
                        )
                    }
                }
                Text(ProgrammingSummary.exercise(task), fontSize = 12.sp, color = FLTheme.colors.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }

            if (!grouping && !legacySelect) {
                Box {
                    Icon(
                        Icons.Filled.MoreHoriz, contentDescription = "Exercise actions", tint = FLTheme.colors.textTertiary,
                        modifier = Modifier.size(28.dp).clip(RoundedCornerShape(14.dp)).clickable { showMenu = true }.padding(3.dp)
                    )
                    DropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }) {
                        DropdownMenuItem(text = { Text("Replace Exercise") }, onClick = { showMenu = false; viewModel.replaceExerciseTaskId = taskId })
                        if (phaseCount > 1) {
                            DropdownMenuItem(text = { Text("Move to Phase") }, onClick = { showMenu = false; viewModel.requestMoveToPhase(taskId, phaseIndex) })
                        }
                        DropdownMenuItem(text = { Text("Move Up") }, onClick = { showMenu = false; viewModel.moveExerciseUp(taskId, phaseIndex) })
                        DropdownMenuItem(text = { Text("Move Down") }, onClick = { showMenu = false; viewModel.moveExerciseDown(taskId, phaseIndex) })
                        DropdownMenuItem(
                            text = { Text("Remove Exercise", color = FLTheme.colors.danger) },
                            onClick = { showMenu = false; viewModel.removeExercise(taskId, phaseIndex) }
                        )
                    }
                }
                Icon(
                    if (isExpanded) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
                    contentDescription = if (isExpanded) "Collapse" else "Expand", tint = FLTheme.colors.textTertiary,
                    modifier = Modifier.size(22.dp)
                )
            }
        }

        if (isExpanded) {
            HorizontalDivider(modifier = Modifier.padding(horizontal = 12.dp), color = FLTheme.colors.divider)
            Box(modifier = Modifier.padding(horizontal = 12.dp).padding(bottom = 10.dp)) {
                ExerciseProgrammingEditor(task = task, viewModel = viewModel, scope = ProgrammingScope.Individual)
            }
        }
    }
}

/** 44 dp exercise thumbnail (placeholder tile when the exercise has no image). */
@Composable
internal fun ExerciseThumb(task: WorkoutTask, sizeDp: Int = 44) {
    val thumbId = task.movementThumbnailId ?: task.movementImageId
    if (thumbId != null) {
        FLImageView(ref = MediaRef.MovementThumbnail(thumbId), modifier = Modifier.size(sizeDp.dp).clip(RoundedCornerShape(8.dp)))
    } else {
        Box(modifier = Modifier.size(sizeDp.dp).clip(RoundedCornerShape(8.dp)).background(FLTheme.colors.imagePlaceholder))
    }
}
