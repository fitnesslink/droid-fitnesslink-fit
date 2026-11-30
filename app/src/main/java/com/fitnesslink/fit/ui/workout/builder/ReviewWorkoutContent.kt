package com.fitnesslink.fit.ui.workout.builder

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FitnessCenter
import androidx.compose.material.icons.filled.KeyboardArrowRight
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fitnesslink.fit.ui.theme.FLPrimary
import com.fitnesslink.fit.ui.theme.FLTheme
import com.fitnesslink.fit.ui.workout.ClassificationPickerSheet
import com.fitnesslink.fit.ui.workout.ContentTagKind
import com.fitnesslink.fit.viewmodel.WorkoutEditorViewModel
import com.fitnesslink.fit.viewmodel.summaryAnatomyText
import com.fitnesslink.fit.viewmodel.summaryEquipmentText
import com.fitnesslink.fit.viewmodel.summaryFocusText
import com.fitnesslink.fit.viewmodel.summaryLevelText
import com.fitnesslink.fit.viewmodel.summaryLocationText
import com.fitnesslink.fit.viewmodel.summaryTimeText

/**
 * Review Workout (PRD §20, mock p11): cover with Edit Cover, name + Edit
 * Details, meta line, description, Workout Details cards (Anatomy /
 * Equipment open the existing tag pickers), then the SAME editable Workout
 * Structure as Build on the same in-memory draft (REV-04..09).
 */
@Composable
fun ReviewWorkoutContent(
    viewModel: WorkoutEditorViewModel,
    onEditCover: () -> Unit,
    onEditDetails: () -> Unit,
    onAddPhase: () -> Unit,
    onAddRest: (Int) -> Unit
) {
    @Suppress("UNUSED_VARIABLE") val rev = viewModel.tagsRevision
    var pickerKind by remember { mutableStateOf<ContentTagKind?>(null) }
    val workout = viewModel.workout

    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Box(modifier = Modifier.fillMaxWidth().height(170.dp).clip(RoundedCornerShape(14.dp))) {
            BuilderCoverImage(viewModel, Modifier.fillMaxSize())
            Row(
                modifier = Modifier.align(Alignment.BottomEnd).padding(10.dp).clip(RoundedCornerShape(16.dp))
                    .background(FLTheme.colors.scrim.copy(alpha = 0.55f)).clickable(onClick = onEditCover).padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(Icons.Filled.CameraAlt, contentDescription = null, tint = FLTheme.colors.onBrand, modifier = Modifier.size(14.dp))
                Text("Edit Cover", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = FLTheme.colors.onBrand)
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.Top) {
                Text(workout.name.ifBlank { "Untitled Workout" }, fontSize = 22.sp, fontWeight = FontWeight.Bold, color = FLTheme.colors.textPrimary, modifier = Modifier.weight(1f))
                Row(
                    modifier = Modifier.clip(RoundedCornerShape(6.dp)).clickable(onClick = onEditDetails).padding(horizontal = 4.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(Icons.Filled.Edit, contentDescription = null, tint = FLPrimary, modifier = Modifier.size(14.dp))
                    Text("Edit Details", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = FLPrimary)
                }
            }
            val meta = listOfNotNull(viewModel.summaryTimeText, viewModel.summaryLevelText, viewModel.summaryLocationText, viewModel.summaryFocusText)
            if (meta.isNotEmpty()) Text(meta.joinToString(" · "), fontSize = 13.sp, color = FLTheme.colors.textSecondary)
            if (workout.description.isNotBlank()) Text(workout.description, fontSize = 14.sp, color = FLTheme.colors.textPrimary)
        }

        Text("Workout Details", fontSize = 17.sp, fontWeight = FontWeight.Bold, color = FLTheme.colors.textPrimary)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            DetailCard(AnatomyIcon, "Anatomy", viewModel.summaryAnatomyText ?: "None yet", viewModel.anatomyTags.isLoaded, Modifier.weight(1f)) { pickerKind = ContentTagKind.ANATOMY }
            DetailCard(Icons.Filled.FitnessCenter, "Equipment", viewModel.summaryEquipmentText ?: "None yet", viewModel.equipmentTags.isLoaded, Modifier.weight(1f)) { pickerKind = ContentTagKind.EQUIPMENT }
        }

        Text("Workout Structure", fontSize = 17.sp, fontWeight = FontWeight.Bold, color = FLTheme.colors.textPrimary)
        BuilderWorkoutStructure(viewModel, onAddPhase = onAddPhase, onAddRest = onAddRest)
    }

    pickerKind?.let { kind ->
        val selection = if (kind == ContentTagKind.EQUIPMENT) viewModel.equipmentTags else viewModel.anatomyTags
        ClassificationPickerSheet(
            title = kind.title, groups = kind.groups(), selectedIds = selection.selectedIds,
            onSelectionChange = { ids -> if (kind == ContentTagKind.EQUIPMENT) viewModel.selectEquipmentTags(ids) else viewModel.selectAnatomyTags(ids) },
            onDismiss = { pickerKind = null }
        )
    }
}

@Composable
private fun DetailCard(icon: ImageVector, title: String, value: String, enabled: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Row(
        modifier = modifier.clip(RoundedCornerShape(12.dp)).background(FLTheme.colors.surface).clickable(enabled = enabled, onClick = onClick).padding(10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(icon, contentDescription = null, tint = FLPrimary, modifier = Modifier.size(26.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = FLTheme.colors.textPrimary)
            Text(if (enabled) value else "Unavailable offline", fontSize = 11.sp, color = FLTheme.colors.textSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Icon(Icons.Filled.KeyboardArrowRight, contentDescription = null, tint = FLTheme.colors.textTertiary, modifier = Modifier.size(18.dp))
    }
}
