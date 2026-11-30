package com.fitnesslink.fit.ui.workout

import androidx.compose.foundation.border
import androidx.compose.material.icons.filled.DragIndicator
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import com.fitnesslink.fit.ui.workout.builder.RestProgrammingSheet
import com.fitnesslink.fit.viewmodel.requestMoveToPhase
import com.fitnesslink.fit.workouts.programming.ProgrammingSummary
import com.fitnesslink.fit.ui.theme.FLTheme
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.DirectionsRun
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fitnesslink.fit.media.MediaRef
import com.fitnesslink.fit.model.RestType
import com.fitnesslink.fit.model.WorkoutTask
import com.fitnesslink.fit.ui.components.FLImageView
import com.fitnesslink.fit.ui.theme.FLPrimary
import com.fitnesslink.fit.viewmodel.WorkoutEditorViewModel
import com.fitnesslink.fit.workouts.WorkoutRowOps

/**
 * Standalone rest card (Master Workout PRD §18, contract §7): "Rest Between
 * Exercises · 1 min"; tap opens the shared rest sheet. ⋯: Move to Phase,
 * Active Recovery / Passive Rest (retained feature), Remove Rest. With active
 * recovery the recovery-exercise picker row shows under the card.
 */
@Composable
fun RestEditorRow(task: WorkoutTask, phaseIndex: Int, viewModel: WorkoutEditorViewModel, modifier: Modifier = Modifier, dragHandleModifier: Modifier = Modifier) {
    var showEditor by remember(task.id) { mutableStateOf(false) }
    var showMenu by remember(task.id) { mutableStateOf(false) }
    val seconds = task.restSeconds

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(FLTheme.colors.surface)
            .border(1.dp, FLTheme.colors.border, RoundedCornerShape(12.dp))
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().clickable { showEditor = true }.padding(horizontal = 10.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(Icons.Filled.DragIndicator, contentDescription = "Reorder", tint = FLTheme.colors.textTertiary, modifier = dragHandleModifier.size(20.dp))
            Box(Modifier.size(36.dp).clip(RoundedCornerShape(8.dp)).background(FLPrimary.copy(alpha = 0.12f)), contentAlignment = Alignment.Center) {
                Icon(Icons.Filled.Timer, contentDescription = null, tint = FLPrimary, modifier = Modifier.size(20.dp))
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(ProgrammingSummary.RestContext.BETWEEN_EXERCISES.title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = FLTheme.colors.textPrimary)
                val sub = ProgrammingSummary.duration(seconds) + if (task.restType == RestType.ACTIVE_RECOVERY) " · Active Recovery" else ""
                Text(sub, fontSize = 12.sp, color = FLTheme.colors.textSecondary)
            }
            Text(ProgrammingSummary.clock(seconds), fontSize = 15.sp, fontWeight = FontWeight.Bold, color = FLPrimary)
            Box {
                Icon(
                    Icons.Filled.MoreHoriz, contentDescription = "Rest actions", tint = FLTheme.colors.textTertiary,
                    modifier = Modifier.size(28.dp).clip(RoundedCornerShape(14.dp)).clickable { showMenu = true }.padding(3.dp)
                )
                DropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }) {
                    if (viewModel.workout.phases.size > 1) {
                        DropdownMenuItem(text = { Text("Move to Phase") }, onClick = { showMenu = false; viewModel.requestMoveToPhase(task.id, phaseIndex) })
                    }
                    if (task.restType == RestType.ACTIVE_RECOVERY) {
                        DropdownMenuItem(text = { Text("Use Passive Rest") }, onClick = { showMenu = false; viewModel.updateRestType(task.id, RestType.PASSIVE) })
                    } else {
                        DropdownMenuItem(text = { Text("Use Active Recovery") }, onClick = {
                            showMenu = false
                            viewModel.updateRestType(task.id, RestType.ACTIVE_RECOVERY)
                            if (task.restMovementId == null) viewModel.restMovementPickerTaskId = task.id
                        })
                    }
                    DropdownMenuItem(text = { Text("Remove Rest", color = FLTheme.colors.danger) }, onClick = { showMenu = false; viewModel.removeRest(task.id, phaseIndex) })
                }
            }
        }
        if (task.restType == RestType.ACTIVE_RECOVERY) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 10.dp, end = 10.dp, bottom = 10.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(FLTheme.colors.background)
                    .clickable { viewModel.restMovementPickerTaskId = task.id }
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                RecoveryThumbnail(task.restMovementThumbnailId, 32)
                Text(
                    text = task.restMovementName ?: "Choose Recovery Exercise",
                    fontSize = 14.sp, fontWeight = FontWeight.Medium,
                    color = if (task.restMovementName == null) FLTheme.colors.textSecondary else FLTheme.colors.textPrimary,
                    modifier = Modifier.weight(1f)
                )
                Icon(Icons.Filled.KeyboardArrowRight, contentDescription = null, tint = FLTheme.colors.textTertiary)
            }
        }
    }

    if (showEditor) {
        RestProgrammingSheet(
            initialSeconds = seconds,
            title = ProgrammingSummary.RestContext.BETWEEN_EXERCISES.title,
            confirmLabel = "Done",
            onConfirm = { viewModel.updateRest(task.id, it); showEditor = false },
            onDismiss = { showEditor = false }
        )
    }
}

@Composable
internal fun SegmentPill(label: String, active: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Text(
        text = label, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, maxLines = 1,
        color = if (active) FLTheme.colors.onBrand else FLTheme.colors.textPrimary,
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(if (active) FLPrimary else FLTheme.colors.surface)
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp, horizontal = 4.dp)
    )
}

@Composable
internal fun RecoveryThumbnail(thumbnailId: String?, sizeDp: Int) {
    if (thumbnailId != null) {
        FLImageView(ref = MediaRef.MovementThumbnail(thumbnailId), modifier = Modifier.size(sizeDp.dp).clip(RoundedCornerShape(6.dp)))
    } else {
        Box(
            modifier = Modifier.size(sizeDp.dp).clip(RoundedCornerShape(6.dp)).background(FLTheme.colors.imagePlaceholder),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.AutoMirrored.Filled.DirectionsRun, contentDescription = null, tint = FLTheme.colors.textTertiary, modifier = Modifier.size((sizeDp / 2).dp))
        }
    }
}

/**
 * Seconds entry with quick presets (iOS `RestDurationPickerSheet`). Used for
 * Add Rest, rest duration, round rest, member rest and between-sets rest.
 */
@Composable
fun RestDurationPickerSheet(
    initialSeconds: Int = 60,
    title: String = "Rest Duration",
    confirmLabel: String = "Save",
    onConfirm: (Int) -> Unit,
    onCancel: () -> Unit
) {
    var secondsText by remember { mutableStateOf(maxOf(0, initialSeconds).toString()) }
    val presets = listOf(30, 60, 90, 120, 180)
    val valid = (secondsText.toIntOrNull() ?: 0) > 0

    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = secondsText,
                        onValueChange = { secondsText = it.filter(Char::isDigit) },
                        singleLine = true,
                        textStyle = TextStyle(fontSize = 26.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.width(120.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("seconds", fontSize = 16.sp, color = FLTheme.colors.textSecondary)
                }
                Text("Quick presets", fontSize = 12.sp, fontWeight = FontWeight.Medium, color = FLTheme.colors.textSecondary)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    presets.forEach { secs ->
                        Text(
                            text = WorkoutRowOps.formatRest(secs), fontSize = 13.sp, fontWeight = FontWeight.Medium, color = FLPrimary, textAlign = TextAlign.Center,
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(6.dp))
                                .background(FLPrimary.copy(alpha = 0.08f))
                                .clickable { secondsText = secs.toString() }
                                .padding(vertical = 8.dp)
                        )
                    }
                }
                Spacer(modifier = Modifier.height(4.dp))
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(maxOf(0, secondsText.toIntOrNull() ?: 0)) }, enabled = valid) { Text(confirmLabel, fontWeight = FontWeight.SemiBold) }
        },
        dismissButton = { TextButton(onClick = onCancel) { Text("Cancel") } }
    )
}
