package com.fitnesslink.fit.ui.workout.builder

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.RadioButtonChecked
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.SignalCellularAlt
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fitnesslink.fit.ui.theme.FLPrimary
import com.fitnesslink.fit.ui.theme.FLTheme
import com.fitnesslink.fit.ui.workout.ContentTagKind
import com.fitnesslink.fit.ui.workout.ContentTagsEditorSection
import com.fitnesslink.fit.viewmodel.WorkoutEditorViewModel
import com.fitnesslink.fit.viewmodel.setTrainingFocus

// Workout Details (Optional) — step 2 of the creation flow (PRD §7, mock p2
// left), also presented as the Edit Details sheet from Build / Review.
// Reuses the existing image upload, estimated-time / level / location
// writes and the equipment + anatomy tag editors (override-with-fallback).

/** The step-2 fields. [onPickImage] launches the photo picker owned by the screen. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WorkoutDetailsForm(viewModel: WorkoutEditorViewModel, onPickImage: () -> Unit, modifier: Modifier = Modifier) {
    val workout = viewModel.workout
    val minutes = (workout.estimatedTime ?: 0) / 60
    val isCustomTime = minutes > 0 && !WorkoutEditorViewModel.estimatedTimePresets.contains(minutes)
    var customTime by remember(workout.id) { mutableStateOf(if (isCustomTime) "$minutes" else "") }

    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(16.dp)) {
        // Image
        Box(
            modifier = Modifier.fillMaxWidth().height(150.dp).clip(RoundedCornerShape(12.dp)).clickable(onClick = onPickImage)
        ) {
            val hasImage = viewModel.localImageUri != null || workout.imageId != null
            if (hasImage) {
                BuilderCoverImage(viewModel, Modifier.fillMaxSize())
                Icon(
                    Icons.Filled.Edit, contentDescription = "Change image", tint = FLTheme.colors.onBrand,
                    modifier = Modifier.align(Alignment.TopEnd).padding(8.dp).size(30.dp).clip(CircleShape)
                        .background(FLTheme.colors.scrim.copy(alpha = 0.45f)).padding(7.dp)
                )
            } else {
                Column(
                    modifier = Modifier.fillMaxSize().background(FLTheme.colors.surfaceMuted),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center
                ) {
                    Icon(Icons.Filled.AddPhotoAlternate, contentDescription = null, tint = FLTheme.colors.textSecondary, modifier = Modifier.size(30.dp))
                    Spacer(Modifier.height(6.dp))
                    Text("Add Workout Image", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = FLTheme.colors.textSecondary)
                }
            }
            if (viewModel.isUploadingImage) {
                CircularProgressIndicator(color = FLPrimary, strokeWidth = 2.dp, modifier = Modifier.align(Alignment.Center).size(28.dp))
            }
        }

        DetailSection(Icons.Filled.Schedule, "Estimated Time") {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                WorkoutEditorViewModel.estimatedTimePresets.forEach { m ->
                    BuilderChip("$m", minutes == m) { customTime = ""; viewModel.setEstimatedMinutes(if (minutes == m) null else m) }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(
                    value = customTime,
                    onValueChange = { raw ->
                        val digits = raw.filter(Char::isDigit).take(3)
                        customTime = digits
                        viewModel.setEstimatedMinutes(digits.toIntOrNull())
                    },
                    placeholder = { Text("Custom", fontSize = 13.sp, textAlign = TextAlign.Center) }, singleLine = true,
                    textStyle = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center,
                        color = if (isCustomTime) FLPrimary else FLTheme.colors.textPrimary),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.width(100.dp)
                )
                Text("min", fontSize = 13.sp, color = FLTheme.colors.textSecondary)
            }
        }

        DetailSection(Icons.Filled.SignalCellularAlt, "Training Level") {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                WorkoutEditorViewModel.trainingLevelOptions.forEach { level ->
                    BuilderChip(level, workout.trainingLevels.contains(level)) { viewModel.toggleTrainingLevel(level) }
                }
            }
        }

        DetailSection(Icons.Filled.Home, "Location") {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                WorkoutEditorViewModel.locationOptions.forEach { location ->
                    val selected = workout.location == location
                    BuilderChip(location, selected) { viewModel.setLocation(if (selected) null else location) }
                }
            }
        }

        ContentTagsEditorSection(ContentTagKind.EQUIPMENT, viewModel.equipmentTags, viewModel.tagsRevision, viewModel::selectEquipmentTags, viewModel::resetEquipmentTags)
        ContentTagsEditorSection(ContentTagKind.ANATOMY, viewModel.anatomyTags, viewModel.tagsRevision, viewModel::selectAnatomyTags, viewModel::resetAnatomyTags)

        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Description (Optional)", fontSize = 13.sp, fontWeight = FontWeight.Medium, color = FLTheme.colors.textSecondary)
            OutlinedTextField(
                value = workout.description, onValueChange = { viewModel.updateDescription(it) },
                placeholder = { Text("Add workout details, goals or notes…", fontSize = 14.sp) },
                textStyle = TextStyle(fontSize = 14.sp), minLines = 2, maxLines = 5, modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
private fun DetailSection(icon: ImageVector, title: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(icon, contentDescription = null, tint = FLTheme.colors.textSecondary, modifier = Modifier.size(15.dp))
            Text(title, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = FLTheme.colors.textSecondary)
        }
        content()
    }
}

/** "Workout Details  [Optional]" + subtitle (step 2 card header). */
@Composable
fun WorkoutDetailsHeader() {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Workout Details", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = FLTheme.colors.textPrimary)
            Text(
                "Optional", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = FLTheme.colors.textSecondary,
                modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(FLTheme.colors.surfaceMuted).padding(horizontal = 6.dp, vertical = 2.dp)
            )
        }
        Text("Add more details to your workout or skip to start building.", fontSize = 13.sp, color = FLTheme.colors.textSecondary)
    }
}

/** Name + Training Focus row (step 1 fields, editable afterward from Edit Details). */
@Composable
fun WorkoutNameAndFocusFields(viewModel: WorkoutEditorViewModel, onOpenFocus: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Workout Name", fontSize = 13.sp, fontWeight = FontWeight.Medium, color = FLTheme.colors.textSecondary)
            OutlinedTextField(
                value = viewModel.workout.name, onValueChange = { viewModel.updateName(it) },
                placeholder = { Text("e.g. Full Body Dumbbell Strength") }, singleLine = true,
                textStyle = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.SemiBold), modifier = Modifier.fillMaxWidth()
            )
        }
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Training Focus", fontSize = 13.sp, fontWeight = FontWeight.Medium, color = FLTheme.colors.textSecondary)
            val focus = viewModel.workout.trainingFocus
            Row(
                modifier = Modifier.fillMaxWidth().height(52.dp).clip(RoundedCornerShape(10.dp)).background(FLTheme.colors.surfaceMuted)
                    .clickable(onClick = onOpenFocus).padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(Icons.Filled.RadioButtonChecked, contentDescription = null, tint = FLPrimary, modifier = Modifier.size(18.dp))
                Text(
                    focus.ifBlank { "Select Training Focus" }, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                    color = if (focus.isBlank()) FLTheme.colors.textSecondary else FLTheme.colors.textPrimary, modifier = Modifier.weight(1f)
                )
                Icon(Icons.Filled.KeyboardArrowRight, contentDescription = null, tint = FLTheme.colors.textTertiary)
            }
        }
    }
}

/** Edit Details sheet (Build summary card / Review): name, focus and the step-2 fields on the same draft. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WorkoutDetailsSheet(viewModel: WorkoutEditorViewModel, onPickImage: () -> Unit, onDismiss: () -> Unit) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var showFocus by remember { mutableStateOf(false) }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState, containerColor = FLTheme.colors.background, contentColor = FLTheme.colors.textPrimary) {
        Column(modifier = Modifier.fillMaxWidth().fillMaxHeight(0.94f).navigationBarsPadding()) {
            Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Edit Details", fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                TextButton(onClick = onDismiss) { Text("Done", fontWeight = FontWeight.SemiBold, color = FLPrimary) }
            }
            Column(
                modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                WorkoutNameAndFocusFields(viewModel, onOpenFocus = { showFocus = true })
                WorkoutDetailsForm(viewModel, onPickImage)
            }
        }
    }
    if (showFocus) {
        TrainingFocusSheet(initial = viewModel.workout.trainingFocus, onApply = { viewModel.setTrainingFocus(it) }, onDismiss = { showFocus = false })
    }
}
