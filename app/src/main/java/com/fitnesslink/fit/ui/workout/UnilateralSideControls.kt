package com.fitnesslink.fit.ui.workout

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.RadioButtonChecked
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.outlined.Info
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fitnesslink.fit.model.IntervalMode
import com.fitnesslink.fit.model.IntervalSideAssignment
import com.fitnesslink.fit.model.SideExecution
import com.fitnesslink.fit.model.TargetBasis
import com.fitnesslink.fit.model.UnilateralCopy
import com.fitnesslink.fit.model.UnilateralDefaults
import com.fitnesslink.fit.model.WorkoutTask
import com.fitnesslink.fit.model.effectiveSideExecution
import com.fitnesslink.fit.model.effectiveSideRestSeconds
import com.fitnesslink.fit.model.effectiveSideTransitionSeconds
import com.fitnesslink.fit.model.effectiveTargetBasis
import com.fitnesslink.fit.model.hasOddAlternatingTarget
import com.fitnesslink.fit.model.isAlternating
import com.fitnesslink.fit.model.isSequential
import com.fitnesslink.fit.ui.theme.FLPrimary
import com.fitnesslink.fit.ui.theme.FLTheme
import com.fitnesslink.fit.ui.theme.OrangeTheme
import com.fitnesslink.fit.ui.workout.builder.RestProgrammingSheet
import com.fitnesslink.fit.viewmodel.WorkoutEditorViewModel
import com.fitnesslink.fit.viewmodel.intervalOccurrences
import com.fitnesslink.fit.viewmodel.intervalWorkSeconds
import com.fitnesslink.fit.viewmodel.setSideExecution
import com.fitnesslink.fit.viewmodel.setSideRest
import com.fitnesslink.fit.viewmodel.setSideTransition
import com.fitnesslink.fit.viewmodel.setTargetBasis
import com.fitnesslink.fit.workouts.programming.ProgrammingSummary

/**
 * Unilateral Exercise PRD (UE-03, UE-04) per-side builder controls for a unilateral task: the
 * odd-total notice and basis choice (alternating), Rest Between Sides / Switch-Side Transition
 * chips (sequential, outside interval blocks), and the Side Execution selector + uneven-side
 * notice (sequential interval member). Renders nothing for ordinary work. Port of iOS
 * `UnilateralSideControls` (SetEditorView.swift).
 */
@Composable
fun UnilateralSideControls(task: WorkoutTask, viewModel: WorkoutEditorViewModel, intervalMode: IntervalMode?) {
    if (!task.isAlternating && !task.isSequential) return
    val taskId = task.id
    var showCustom by remember(taskId) { mutableStateOf(false) }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (task.isAlternating) {
            if (intervalMode != null) {
                UnilateralNotice(UnilateralCopy.ALTERNATING_INTERVAL_NOTICE, FLTheme.colors.textSecondary)
            } else {
                val basis = task.effectiveTargetBasis ?: TargetBasis.TOTAL
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                    EditorChip("Total", basis == TargetBasis.TOTAL, onClick = { viewModel.setTargetBasis(TargetBasis.TOTAL, taskId) }, modifier = Modifier.weight(1f))
                    EditorChip("Per Side", basis == TargetBasis.PER_SIDE, onClick = { viewModel.setTargetBasis(TargetBasis.PER_SIDE, taskId) }, modifier = Modifier.weight(1f))
                }
            }
            if (task.hasOddAlternatingTarget) UnilateralNotice(UnilateralCopy.ODD_ALTERNATING_NOTICE, OrangeTheme)
        } else if (intervalMode != null) {
            if (intervalMode != IntervalMode.AMRAP) SideExecutionPicker(task, viewModel, intervalMode)
        } else {
            SideTimingChips(task, viewModel) { showCustom = true }
        }
    }

    if (showCustom) {
        val timed = task.usesDuration
        RestProgrammingSheet(
            initialSeconds = if (timed) task.effectiveSideTransitionSeconds else maxOf(15, task.effectiveSideRestSeconds),
            title = if (timed) "Switch-Side Transition" else "Rest Between Sides",
            confirmLabel = "Save",
            onConfirm = { s ->
                if (timed) viewModel.setSideTransition(s, taskId) else viewModel.setSideRest(s, taskId)
                showCustom = false
            },
            onDismiss = { showCustom = false },
            helper = if (timed) "Time to switch sides. Not counted as active time." else "Rest after the right side before starting the left side."
        )
    }
}

@Composable
private fun SideTimingChips(task: WorkoutTask, viewModel: WorkoutEditorViewModel, onCustom: () -> Unit) {
    val timed = task.usesDuration
    val presets = if (timed) UnilateralDefaults.sideTransitionPresets else UnilateralDefaults.sideRestPresets
    val current = if (timed) task.effectiveSideTransitionSeconds else task.effectiveSideRestSeconds
    val isCustom = !presets.contains(current)
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            if (timed) "Switch-Side Transition" else "Rest Between Sides",
            fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = FLTheme.colors.textPrimary
        )
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
            presets.forEach { s ->
                EditorChip("$s sec", current == s && !isCustom, onClick = {
                    if (timed) viewModel.setSideTransition(s, task.id) else viewModel.setSideRest(s, task.id)
                })
            }
            EditorChip(if (isCustom) ProgrammingSummary.duration(current) else "Custom", isCustom, onClick = onCustom)
        }
        Text(
            if (timed) "Time to switch sides. Not counted as active time." else "Rest after the right side before starting the left side.",
            fontSize = 12.sp, color = FLTheme.colors.textSecondary
        )
    }
}

@Composable
private fun SideExecutionPicker(task: WorkoutTask, viewModel: WorkoutEditorViewModel, mode: IntervalMode) {
    val selected = task.effectiveSideExecution(mode) ?: SideExecution.WITHIN_INTERVAL
    val workSeconds = viewModel.intervalWorkSeconds(task.id)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Side Execution", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = FLTheme.colors.textPrimary)
        // Selectable cards: title + what the choice means for this block's timing (approved mockups UE-04.3..04.5).
        SideExecution.entries.forEach { option ->
            val on = selected == option
            val shape = RoundedCornerShape(10.dp)
            Row(
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(shape)
                    .background(if (on) FLPrimary.copy(alpha = 0.12f) else FLTheme.colors.background)
                    .border(1.dp, if (on) FLPrimary else FLTheme.colors.textTertiary.copy(alpha = 0.3f), shape)
                    .clickable(role = Role.RadioButton) { viewModel.setSideExecution(option, task.id) }
                    .semantics { this.selected = on }
                    .padding(12.dp)
            ) {
                Icon(
                    if (on) Icons.Filled.RadioButtonChecked else Icons.Filled.RadioButtonUnchecked,
                    contentDescription = null, tint = if (on) FLPrimary else FLTheme.colors.textTertiary, modifier = Modifier.size(20.dp)
                )
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(option.title(mode), fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = FLTheme.colors.textPrimary)
                    Text(option.detail(mode, workSeconds), fontSize = 12.sp, color = FLTheme.colors.textSecondary)
                }
            }
        }
        if (selected == SideExecution.ALTERNATE_ROUNDS) {
            val occurrences = viewModel.intervalOccurrences(task.id)
            val text = occurrences?.let { IntervalSideAssignment.unevenNotice(task, mode, it) }
            if (text != null) UnevenSidesBox(text)
        }
    }
}

/** Amber titled box (approved mockup "Uneven Side Distribution"). */
@Composable
private fun UnevenSidesBox(text: String) {
    val shape = RoundedCornerShape(10.dp)
    Row(
        Modifier.fillMaxWidth().clip(shape).background(OrangeTheme.copy(alpha = 0.12f)).border(1.dp, OrangeTheme.copy(alpha = 0.5f), shape)
            .semantics(mergeDescendants = true) {}.padding(12.dp),
        verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(Icons.Outlined.ErrorOutline, contentDescription = null, tint = OrangeTheme, modifier = Modifier.size(18.dp))
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text("Uneven Side Distribution", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = OrangeTheme)
            Text(text, fontSize = 12.sp, color = FLTheme.colors.textPrimary)
        }
    }
}

@Composable
internal fun UnilateralNotice(text: String, color: Color) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.Top) {
        Icon(Icons.Outlined.Info, contentDescription = null, tint = color, modifier = Modifier.size(14.dp).padding(top = 1.dp))
        Text(text, fontSize = 12.sp, color = color)
    }
}

/** "R → L" (sequential) or "R L R L" (alternating) chip glyph. */
@Composable
fun SidePatternBadge(pattern: com.fitnesslink.fit.model.UnilateralPattern, highlighted: Boolean = false) {
    val tint = if (highlighted) FLPrimary else FLTheme.colors.textSecondary
    val letters = if (pattern == com.fitnesslink.fit.model.UnilateralPattern.SEQUENTIAL) listOf("R", "→", "L") else listOf("R", "L", "R", "L")
    Row(horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.CenterVertically) {
        letters.forEach { l ->
            if (l == "→") Text(l, fontSize = 10.sp, fontWeight = FontWeight.Bold, color = tint)
            else Text(
                l, fontSize = 10.sp, fontWeight = FontWeight.Bold, color = tint,
                modifier = Modifier
                    .clip(RoundedCornerShape(3.dp))
                    .border(1.dp, tint.copy(alpha = 0.35f), RoundedCornerShape(3.dp))
                    .padding(horizontal = 4.dp, vertical = 1.dp)
            )
        }
    }
}
