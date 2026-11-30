package com.fitnesslink.fit.ui.workout.builder

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Loop
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fitnesslink.fit.model.ExerciseGroupType
import com.fitnesslink.fit.ui.theme.BlueTheme
import com.fitnesslink.fit.ui.theme.FLPrimary
import com.fitnesslink.fit.ui.theme.FLTheme
import com.fitnesslink.fit.ui.theme.OrangeTheme
import com.fitnesslink.fit.ui.theme.PurpleTheme
import com.fitnesslink.fit.viewmodel.WorkoutEditorViewModel
import com.fitnesslink.fit.viewmodel.beginGrouping
import com.fitnesslink.fit.viewmodel.canCreateGroup
import com.fitnesslink.fit.viewmodel.cancelGrouping
import com.fitnesslink.fit.viewmodel.commitGrouping
import com.fitnesslink.fit.viewmodel.groupingSelection

// Group Exercises controls (Master Workout PRD §11.4, mock p7, contract §5).
// The builder places GroupExercisesHeaderButton in each phase header and
// GroupSelectionBar at the bottom while `viewModel.groupingPhaseIndex != null`.
// Picks live in `viewModel.selectedTaskIds`; rows draw their selection
// circles when `viewModel.groupingPhaseIndex == phaseIndex`. Port of iOS
// `Views/Workouts/Builder/GroupingControls.swift`.

/**
 * Phase-header link button. Idle: "Group Exercises" + caption "Create a
 * superset, circuit, or interval". Active on this phase: "Select exercises to
 * group" + the selection rules, and an ✕ that cancels.
 */
@Composable
fun GroupExercisesHeaderButton(phaseIndex: Int, viewModel: WorkoutEditorViewModel) {
    val isActive = viewModel.groupingPhaseIndex == phaseIndex
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(1.dp),
            modifier = Modifier
                .widthIn(max = 200.dp)
                .clip(RoundedCornerShape(10.dp))
                .border(1.dp, FLPrimary, RoundedCornerShape(10.dp))
                .clickable { if (isActive) viewModel.cancelGrouping() else viewModel.beginGrouping(phaseIndex) }
                .semantics { contentDescription = if (isActive) "Cancel grouping" else "Group Exercises" }
                .padding(horizontal = 10.dp, vertical = 5.dp)
        ) {
            if (isActive) {
                Text("Select exercises to group", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = FLPrimary, maxLines = 1)
                Text(
                    "Choose 2 for a superset, 3+ for a circuit, or 1+ for an interval",
                    fontSize = 9.sp, color = FLTheme.colors.textSecondary, textAlign = TextAlign.Center, maxLines = 2, lineHeight = 11.sp
                )
            } else {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Icon(Icons.Filled.Link, contentDescription = null, tint = FLPrimary, modifier = Modifier.size(14.dp))
                    Text("Group Exercises", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = FLPrimary, maxLines = 1)
                }
                Text("Create a superset, circuit, or interval", fontSize = 9.sp, color = FLTheme.colors.textSecondary, maxLines = 1)
            }
        }
        if (isActive) {
            Icon(
                Icons.Filled.Close, contentDescription = "Cancel grouping", tint = FLTheme.colors.textTertiary,
                modifier = Modifier.size(28.dp).clip(RoundedCornerShape(14.dp)).clickable { viewModel.cancelGrouping() }.padding(5.dp)
            )
        }
    }
}

/**
 * Bottom bar while grouping: "N selected · Cancel", then Superset / Circuit /
 * Interval — each enabled only for a valid selection (superset exactly 2,
 * circuit 3+, interval 1+). Block colors tint the buttons as accents only.
 */
@Composable
fun GroupSelectionBar(viewModel: WorkoutEditorViewModel) {
    val count = viewModel.groupingSelection.size
    Column(
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .padding(bottom = 8.dp)
            .shadow(8.dp, RoundedCornerShape(16.dp))
            .clip(RoundedCornerShape(16.dp))
            .background(FLTheme.colors.surfaceElevated)
            .padding(14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("$count selected", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = FLTheme.colors.textPrimary)
            Spacer(Modifier.weight(1f))
            Text(
                "Cancel", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = FLPrimary,
                modifier = Modifier.clip(RoundedCornerShape(6.dp)).clickable { viewModel.cancelGrouping() }.padding(horizontal = 6.dp, vertical = 4.dp)
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GroupTypeButton(ExerciseGroupType.Superset, Icons.Filled.Sync, PurpleTheme, viewModel, Modifier.weight(1f))
            GroupTypeButton(ExerciseGroupType.Circuit, Icons.Filled.Loop, OrangeTheme, viewModel, Modifier.weight(1f))
            GroupTypeButton(ExerciseGroupType.Interval, Icons.Filled.Timer, BlueTheme, viewModel, Modifier.weight(1f))
        }
    }
}

@Composable
private fun GroupTypeButton(type: ExerciseGroupType, icon: ImageVector, tint: Color, viewModel: WorkoutEditorViewModel, modifier: Modifier) {
    val enabled = viewModel.canCreateGroup(type)
    val fg = if (enabled) tint else FLTheme.colors.disabled
    val hint = when (type) {
        ExerciseGroupType.Superset -> "Requires exactly 2 exercises"
        ExerciseGroupType.Circuit -> "Requires 3 or more exercises"
        ExerciseGroupType.Interval -> "Requires at least 1 exercise"
    }
    Row(
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .height(40.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(if (enabled) tint.copy(alpha = 0.14f) else FLTheme.colors.surfaceMuted)
            .border(1.dp, if (enabled) tint else Color.Transparent, RoundedCornerShape(10.dp))
            .clickable(enabled = enabled) { viewModel.commitGrouping(type) }
            .semantics { contentDescription = "${type.label}. $hint" }
    ) {
        Icon(icon, contentDescription = null, tint = fg, modifier = Modifier.size(15.dp))
        Spacer(Modifier.size(5.dp))
        Text(type.label, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = fg, maxLines = 1)
    }
}
