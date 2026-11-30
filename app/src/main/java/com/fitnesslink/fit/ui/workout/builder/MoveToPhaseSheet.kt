package com.fitnesslink.fit.ui.workout.builder

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fitnesslink.fit.ui.theme.FLPrimary
import com.fitnesslink.fit.ui.theme.FLTheme
import com.fitnesslink.fit.viewmodel.MoveToPhaseContext
import com.fitnesslink.fit.viewmodel.WorkoutBuilderRules
import com.fitnesslink.fit.viewmodel.WorkoutEditorViewModel
import com.fitnesslink.fit.viewmodel.performMove
import com.fitnesslink.fit.workouts.programming.PhaseCatalog

/**
 * Slide-up Move to Phase selector (PRD §19.2 ORG-06..09, contract §8):
 * the workout's phases with the current one disabled. Picking moves one row
 * (or, for "Move Items & Remove Phase", every row in order), expands the
 * destination and posts the "Moved to <Phase>" toast.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MoveToPhaseSheet(context: MoveToPhaseContext, viewModel: WorkoutEditorViewModel, onDismiss: () -> Unit) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val phases = viewModel.workout.phases
    val source = phases.getOrNull(context.sourcePhaseIndex)
    val itemName = context.taskId?.let { id ->
        source?.taskRows?.firstOrNull { it.task?.id == id }?.let { row ->
            val t = row.task
            when {
                row.isInterval -> "Interval"
                row.isSuperset -> "Superset"
                row.isCircuit -> "Circuit"
                t?.isRest == true -> "Rest"
                else -> t?.name
            }
        }
    }
    val subtitle = when {
        context.taskId == null && source != null -> "Choose where to move the items in ${WorkoutBuilderRules.displayName(source)}. Their order is kept."
        itemName != null -> "Choose a phase for $itemName."
        else -> "Choose a destination phase."
    }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState, containerColor = FLTheme.colors.background, contentColor = FLTheme.colors.textPrimary) {
        Column(modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp).verticalScroll(rememberScrollState())) {
            Box(modifier = Modifier.fillMaxWidth()) {
                Text(if (context.taskId == null) "Move Items To" else "Move to Phase", fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.align(Alignment.Center))
                TextButton(onClick = onDismiss, modifier = Modifier.align(Alignment.CenterEnd)) { Text("Cancel", color = FLPrimary) }
            }
            Text(subtitle, fontSize = 13.sp, color = FLTheme.colors.textSecondary, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp))
            if (phases.size < 2) {
                Text("Add another phase first, then move items into it.", fontSize = 14.sp, color = FLTheme.colors.textSecondary, modifier = Modifier.padding(vertical = 12.dp))
            }
            phases.forEachIndexed { index, phase ->
                val isCurrent = index == context.sourcePhaseIndex
                val tint = PhaseCatalog.tint(phase.name)
                Row(
                    modifier = Modifier.fillMaxWidth().alpha(if (isCurrent) 0.5f else 1f).clip(RoundedCornerShape(12.dp)).background(FLTheme.colors.surface)
                        .clickable(enabled = !isCurrent) { viewModel.performMove(context, index); onDismiss() }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(modifier = Modifier.size(36.dp).clip(RoundedCornerShape(9.dp)).background(tint.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
                        Icon(PhaseCatalog.icon(phase.name), contentDescription = null, tint = tint, modifier = Modifier.size(20.dp))
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(WorkoutBuilderRules.displayName(phase), fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                        Text(PhaseCatalog.exerciseCountLine(WorkoutBuilderRules.exerciseCount(phase)), fontSize = 12.sp, color = FLTheme.colors.textSecondary)
                    }
                    if (isCurrent) Text("Current phase", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = FLTheme.colors.textSecondary)
                    else Icon(Icons.Filled.KeyboardArrowRight, contentDescription = null, tint = FLTheme.colors.textTertiary)
                }
                Spacer(Modifier.height(6.dp))
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}
