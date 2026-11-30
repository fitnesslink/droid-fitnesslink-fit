package com.fitnesslink.fit.ui.workout

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fitnesslink.fit.model.EmomMath
import com.fitnesslink.fit.model.IntervalMath
import com.fitnesslink.fit.model.IntervalMode
import com.fitnesslink.fit.model.IntervalSequence
import com.fitnesslink.fit.model.RestType
import com.fitnesslink.fit.model.TaskRow
import com.fitnesslink.fit.model.WorkoutTask
import com.fitnesslink.fit.ui.theme.BlueTheme
import com.fitnesslink.fit.ui.theme.FLPrimary
import com.fitnesslink.fit.ui.theme.FLTheme
import com.fitnesslink.fit.ui.workout.builder.RestProgrammingSheet
import com.fitnesslink.fit.viewmodel.WorkoutEditorViewModel
import com.fitnesslink.fit.viewmodel.setBlockCoachNotes
import com.fitnesslink.fit.viewmodel.setIntervalCycles
import com.fitnesslink.fit.viewmodel.setIntervalRounds
import com.fitnesslink.fit.viewmodel.setIntervalSequence
import com.fitnesslink.fit.workouts.programming.IntervalSequencer
import com.fitnesslink.fit.workouts.programming.IntervalTiming
import com.fitnesslink.fit.workouts.programming.ProgrammingSummary
import java.util.Locale

/**
 * Interval timing editor (Master Workout PRD §13–15, §17; contract §6).
 * Tabata / HIIT: live Total Duration + "N total work intervals", Work, Rest
 * Between Rounds, Rounds per Cycle (alternate) / per Exercise (sequential,
 * stores N = r × E), Cycles, Rest Between Cycles (C > 1), Exercise Sequence
 * (E ≥ 2), distribution banner with one-tap adjustments, Sequence Preview
 * and the modified-Tabata note. AMRAP: total duration only. No per-exercise
 * metric editing here (PRD §12.4) — members are programmed on their cards.
 * Every number comes from [IntervalTiming] / `IntervalMath`.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun IntervalEditSheet(row: TaskRow, viewModel: WorkoutEditorViewModel, onDismiss: () -> Unit) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val lead = row.task ?: WorkoutTask()
    val taskId = lead.id
    val timing = IntervalTiming.from(row)
    val mode = timing.mode
    val members = EmomMath.members(row)
    val names = members.map { it.name }
    val windowSeconds = lead.intervalWindowSeconds ?: 600
    var showModeChangeConfirm by remember { mutableStateOf(false) }
    var showModePicker by remember { mutableStateOf(false) }
    var showCycleRest by remember { mutableStateOf(false) }

    if (showModeChangeConfirm) {
        AlertDialog(
            onDismissRequest = { showModeChangeConfirm = false },
            title = { Text("Change interval style?") },
            text = { Text("Switching styles resets the timing to the new style's defaults. Exercise targets stay.") },
            confirmButton = { TextButton(onClick = { showModeChangeConfirm = false; showModePicker = true }) { Text("Continue", color = FLTheme.colors.danger) } },
            dismissButton = { TextButton(onClick = { showModeChangeConfirm = false }) { Text("Cancel") } }
        )
    }
    if (showModePicker) {
        IntervalModePickerSheet(onPick = { viewModel.updateIntervalMode(taskId, it); showModePicker = false }, onCancel = { showModePicker = false }, initial = mode)
    }
    if (showCycleRest) {
        RestProgrammingSheet(
            initialSeconds = timing.betweenCyclesSeconds, title = ProgrammingSummary.RestContext.BETWEEN_CYCLES.title, confirmLabel = "Done",
            onConfirm = { viewModel.updateIntervalSetRest(taskId, it); showCycleRest = false }, onDismiss = { showCycleRest = false }
        )
    }
    if (viewModel.restMovementPickerTaskId == taskId) {
        // HIIT-007: the recovery picker is presented from inside this sheet.
        ExerciseBrowserSheet(
            onSelect = { movement -> viewModel.updateRestMovement(taskId, movement); viewModel.restMovementPickerTaskId = null },
            onCreateNew = {},
            onDismiss = { viewModel.restMovementPickerTaskId = null },
            pendingGroupType = null, pendingCount = 0,
            mode = BrowserMode.Single("Recovery Exercise")
        )
    }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState, containerColor = FLTheme.colors.background, contentColor = FLTheme.colors.textPrimary) {
        Column(
            modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Edit ${mode.displayName}", fontSize = 17.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                TextButton(onClick = onDismiss) { Text("Done", fontWeight = FontWeight.SemiBold, color = FLPrimary) }
            }

            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("INTERVAL · ${mode.displayName.uppercase(Locale.US)}", fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, color = BlueTheme)
                val total = if (mode == IntervalMode.AMRAP) windowSeconds else timing.totalSeconds
                Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(IntervalMath.formatTime(total), fontSize = 34.sp, fontWeight = FontWeight.Bold)
                    Text("Total Duration", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = FLTheme.colors.textSecondary, modifier = Modifier.padding(bottom = 6.dp))
                }
                if (mode != IntervalMode.AMRAP) {
                    Text(ProgrammingSummary.totalWorkIntervals(timing.rounds, timing.cycles), fontSize = 13.sp, color = FLTheme.colors.textSecondary)
                }
            }

            when (mode) {
                IntervalMode.TABATA, IntervalMode.HIIT -> {
                    SectionCard("Timing") {
                        LabeledStepper("Work", timing.workSeconds, 5, 300, 5, "s") { viewModel.updateIntervalWork(taskId, it) }
                        LabeledStepper("Rest Between Rounds", timing.restSeconds, 0, 300, 5, "s") { viewModel.updateIntervalRest(taskId, it) }
                        LabeledStepper(timing.roundsLabel, timing.roundsStepperValue, 1, 50, 1, "") { viewModel.setIntervalRounds(timing.storedRounds(it), taskId) }
                        LabeledStepper("Cycles", timing.cycles, 1, 20, 1, "") { viewModel.setIntervalCycles(it, taskId) }
                        if (timing.cycles > 1) {
                            HorizontalDivider(modifier = Modifier.padding(vertical = 2.dp))
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { showCycleRest = true }) {
                                Text(ProgrammingSummary.RestContext.BETWEEN_CYCLES.title, fontSize = 13.sp, modifier = Modifier.weight(1f))
                                Text(ProgrammingSummary.duration(timing.betweenCyclesSeconds), fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = FLPrimary)
                                Icon(Icons.Filled.KeyboardArrowRight, contentDescription = null, tint = FLTheme.colors.textTertiary, modifier = Modifier.size(16.dp))
                            }
                        }
                    }
                    if (timing.showsSequence) {
                        SectionCard("Exercise Sequence") {
                            IntervalSequence.entries.forEach { seq ->
                                SequenceOption(seq, timing.sequence == seq) {
                                    if (timing.sequence != seq) {
                                        // Switching keeps the same total N; the stepper re-reads as r or N.
                                        viewModel.setIntervalSequence(seq, taskId)
                                    }
                                }
                            }
                        }
                        DistributionBanner(timing, names) { viewModel.setIntervalRounds(it, taskId) }
                    }
                    SectionCard("Sequence Preview") { SequencePreview(timing, names) }
                    val description = if (mode == IntervalMode.TABATA) {
                        ProgrammingSummary.blockDescription(ProgrammingSummary.BlockKind.TABATA, timing.isModifiedTabata)
                    } else ProgrammingSummary.blockDescription(ProgrammingSummary.BlockKind.HIIT)
                    Text(description, fontSize = 12.sp, color = FLTheme.colors.textSecondary)
                    SectionCard("Active Recovery") { ActiveRecoverySection(row = row, viewModel = viewModel) }
                }
                IntervalMode.AMRAP -> {
                    SectionCard("Timing") {
                        LabeledStepper("Total Duration", maxOf(1, windowSeconds / 60), 1, 60, 1, " min") { viewModel.updateIntervalWindow(taskId, it * 60) }
                        Text(ProgrammingSummary.blockDescription(ProgrammingSummary.BlockKind.AMRAP), fontSize = 12.sp, color = FLTheme.colors.textSecondary)
                    }
                }
                IntervalMode.EMOM -> {
                    // EMOM blocks open EmomEditSheet; a legacy row lands here only before its defaults apply.
                    SectionCard("Preview") { IntervalTimelinePreview(row = row) }
                }
            }

            SectionCard("Notes") {
                InstructionsField(
                    value = lead.coachNotes ?: "", onValueChange = { viewModel.setBlockCoachNotes(it, taskId) },
                    label = "", placeholder = "Coaching notes for the whole block (optional)"
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(FLTheme.colors.surface).clickable { showModeChangeConfirm = true }.padding(14.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(Icons.Filled.Sync, contentDescription = null, tint = FLPrimary, modifier = Modifier.size(16.dp))
                Text("Change interval style…", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = FLPrimary, modifier = Modifier.weight(1f))
                Icon(Icons.Filled.KeyboardArrowRight, contentDescription = null, tint = FLTheme.colors.textTertiary, modifier = Modifier.size(16.dp))
            }
        }
    }
}

@Composable
private fun SequenceOption(sequence: IntervalSequence, selected: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(if (selected) FLPrimary.copy(alpha = 0.08f) else FLTheme.colors.background)
            .border(1.dp, if (selected) FLPrimary else FLTheme.colors.border, RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(sequence.title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = FLTheme.colors.textPrimary)
            Text(sequence.subtitle, fontSize = 12.sp, color = FLTheme.colors.textSecondary)
        }
        if (selected) Icon(Icons.Filled.CheckCircle, contentDescription = "Selected", tint = FLPrimary, modifier = Modifier.size(20.dp))
    }
}

/** Even / uneven distribution line; uneven adds one-tap "Use {n} rounds" fixes (never blocks save, PRD §15.5). */
@Composable
private fun DistributionBanner(timing: IntervalTiming, names: List<String>, onUseRounds: (Int) -> Unit) {
    if (timing.isEven) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = FLPrimary, modifier = Modifier.size(14.dp))
            Text("Even exercise distribution", fontSize = 12.sp, fontWeight = FontWeight.Medium, color = FLTheme.colors.textSecondary)
        }
        return
    }
    Column(
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(BlueTheme.copy(alpha = 0.10f)).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Filled.Info, contentDescription = null, tint = BlueTheme, modifier = Modifier.size(16.dp))
            Text(IntervalSequencer.distributionMessage(names, timing.rounds), fontSize = 13.sp, color = FLTheme.colors.textPrimary)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            timing.adjustments.forEach { n ->
                Text(
                    "Use $n rounds", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = FLPrimary,
                    modifier = Modifier.clip(RoundedCornerShape(14.dp)).border(1.dp, FLPrimary, RoundedCornerShape(14.dp))
                        .clickable { onUseRounds(n) }.padding(horizontal = 12.dp, vertical = 6.dp)
                )
            }
        }
    }
}

/** "Cycle 1 · Repeated at the beginning of each cycle", chips `A R1` …, then "Squat · 8 intervals" per exercise. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SequencePreview(timing: IntervalTiming, names: List<String>) {
    Text("Cycle 1 · Repeated at the beginning of each cycle", fontSize = 12.sp, color = FLTheme.colors.textSecondary)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        timing.order.forEachIndexed { i, ex ->
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.width(34.dp).clip(RoundedCornerShape(8.dp)).background(BlueTheme.copy(alpha = if (ex % 2 == 0) 0.18f else 0.08f)).padding(vertical = 4.dp)
            ) {
                Text(IntervalSequencer.letter(ex), fontSize = 12.sp, fontWeight = FontWeight.Bold, color = FLTheme.colors.textPrimary)
                Text("R${i + 1}", fontSize = 9.sp, color = FLTheme.colors.textSecondary, textAlign = TextAlign.Center)
            }
        }
    }
    val counts = timing.distribution
    names.forEachIndexed { k, name ->
        val c = counts.getOrElse(k) { 0 }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(IntervalSequencer.letter(k), fontSize = 12.sp, fontWeight = FontWeight.Bold, color = BlueTheme, modifier = Modifier.width(16.dp))
            Text("$name · $c ${if (c == 1) "interval" else "intervals"}", fontSize = 12.sp, color = FLTheme.colors.textPrimary)
        }
    }
}

@Composable
private fun SectionCard(title: String, content: @Composable () -> Unit) {
    Column(
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(FLTheme.colors.surface).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(title.uppercase(Locale.US), fontSize = 11.sp, fontWeight = FontWeight.Bold, color = FLTheme.colors.textSecondary)
        content()
    }
}

@Composable
private fun LabeledStepper(label: String, value: Int, min: Int, max: Int, step: Int, suffix: String, onChange: (Int) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, fontSize = 13.sp, modifier = Modifier.weight(1f))
        EditorStepper(value = value, onChange = onChange, min = min, max = max, step = step, suffix = suffix, valueWidth = 64)
    }
}

/** Passive vs active rest for the interval's per-round rest, plus the recovery-exercise picker and in-group quick-picks. */
@Composable
private fun ActiveRecoverySection(row: TaskRow, viewModel: WorkoutEditorViewModel) {
    val lead = row.task ?: return
    val taskId = lead.id
    val restType = lead.restType
    val inGroup = (listOf(lead) + row.advancedTasks).filter { !it.movementId.isNullOrEmpty() }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(FLTheme.colors.background)) {
            SegmentPill("Passive", restType == RestType.PASSIVE, Modifier.weight(1f)) { viewModel.updateRestType(taskId, RestType.PASSIVE) }
            SegmentPill("Active", restType == RestType.ACTIVE_RECOVERY, Modifier.weight(1f)) { viewModel.updateRestType(taskId, RestType.ACTIVE_RECOVERY) }
        }
        Text(
            if (restType == RestType.PASSIVE) "Stop and recover between rounds." else "Keep moving lightly between rounds — walk, jog, or mobility work.",
            fontSize = 11.sp, color = FLTheme.colors.textSecondary
        )
        if (restType == RestType.ACTIVE_RECOVERY) {
            if (lead.restMovementId != null) {
                Row(
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(FLTheme.colors.background).padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    RecoveryThumbnail(lead.restMovementThumbnailId, 40)
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("Recovery Exercise", fontSize = 10.sp, fontWeight = FontWeight.SemiBold, color = FLTheme.colors.textSecondary)
                        Text(lead.restMovementName ?: "Recovery", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = FLTheme.colors.textPrimary, maxLines = 1)
                    }
                    Text("Edit", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = FLPrimary, modifier = Modifier.clickable { viewModel.restMovementPickerTaskId = taskId })
                    Text("Remove", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = FLTheme.colors.danger, modifier = Modifier.clickable { viewModel.clearRestMovement(taskId) })
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(FLTheme.colors.background)
                        .clickable { viewModel.restMovementPickerTaskId = taskId }.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Recovery Exercise", fontSize = 13.sp, fontWeight = FontWeight.Medium, color = FLTheme.colors.textSecondary, modifier = Modifier.weight(1f))
                    Text("+ Add Exercise", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = FLPrimary)
                }
            }
            if (inGroup.isNotEmpty()) {
                Text("Or use one of these", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = FLTheme.colors.textSecondary)
                Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    inGroup.forEach { mvt ->
                        val selected = lead.restMovementId == mvt.movementId
                        Row(
                            modifier = Modifier.clip(RoundedCornerShape(14.dp)).background(if (selected) FLPrimary else FLTheme.colors.background)
                                .clickable { viewModel.updateRestMovementFromInGroupTask(taskId, mvt) }.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            if (selected) Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = FLTheme.colors.onBrand, modifier = Modifier.size(12.dp))
                            Text(mvt.name, fontSize = 12.sp, fontWeight = FontWeight.Medium, color = if (selected) FLTheme.colors.onBrand else FLTheme.colors.textPrimary, maxLines = 1)
                        }
                    }
                }
            }
        }
    }
}
