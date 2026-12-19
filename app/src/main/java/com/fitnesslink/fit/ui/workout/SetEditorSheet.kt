package com.fitnesslink.fit.ui.workout

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AddCircle
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.RemoveCircle
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fitnesslink.fit.model.IntervalMode
import com.fitnesslink.fit.model.ProgramMetric
import com.fitnesslink.fit.model.WeightUnit
import com.fitnesslink.fit.model.WorkoutTask
import com.fitnesslink.fit.model.durationTargetLabel
import com.fitnesslink.fit.model.repsTargetLabel
import com.fitnesslink.fit.persistence.DatabaseManager
import com.fitnesslink.fit.persistence.exerciseHistorySets
import com.fitnesslink.fit.persistence.exerciseNotes
import com.fitnesslink.fit.session.ExerciseHistorySession
import com.fitnesslink.fit.ui.session.ExerciseHistoryContent
import com.fitnesslink.fit.ui.theme.FLPrimary
import com.fitnesslink.fit.ui.theme.FLTheme
import com.fitnesslink.fit.ui.workout.builder.RestProgrammingSheet
import com.fitnesslink.fit.viewmodel.WorkoutEditorViewModel
import com.fitnesslink.fit.viewmodel.addProgramMetric
import com.fitnesslink.fit.viewmodel.applyQuickPreset
import com.fitnesslink.fit.viewmodel.openExerciseHistory
import com.fitnesslink.fit.viewmodel.removeProgramMetric
import com.fitnesslink.fit.viewmodel.setEditIndividually
import com.fitnesslink.fit.viewmodel.setProgramSets
import com.fitnesslink.fit.viewmodel.setProgramValue
import com.fitnesslink.fit.viewmodel.setSetProgramValue
import com.fitnesslink.fit.workouts.WorkoutRowOps
import com.fitnesslink.fit.workouts.programming.ProgramMetrics
import com.fitnesslink.fit.workouts.programming.ProgrammingOps
import com.fitnesslink.fit.workouts.programming.ProgrammingSummary
import com.fitnesslink.fit.workouts.programming.QuickProgrammingPreset
import java.util.Locale

// MARK: - Shared editor controls

/** Selectable pill chip used across the editor (time / level / location / presets). */
@Composable
fun EditorChip(label: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    Text(
        text = label,
        fontSize = 12.sp,
        fontWeight = FontWeight.Medium,
        color = if (selected) FLTheme.colors.onBrand else FLTheme.colors.textPrimary,
        maxLines = 1,
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(if (selected) FLPrimary else FLTheme.colors.background)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp)
    )
}

/** Minus / value / plus stepper. */
@Composable
fun EditorStepper(value: Int, onChange: (Int) -> Unit, min: Int, max: Int, step: Int = 1, suffix: String = "", valueWidth: Int = 36) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(
            Icons.Filled.RemoveCircle, contentDescription = "Decrease", tint = FLTheme.colors.textTertiary,
            modifier = Modifier.size(24.dp).clickable { onChange(maxOf(min, value - step)) }
        )
        Text(text = "$value$suffix", fontSize = 16.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, modifier = Modifier.width(valueWidth.dp))
        Icon(
            Icons.Filled.AddCircle, contentDescription = "Increase", tint = FLPrimary,
            modifier = Modifier.size(24.dp).clickable { onChange(minOf(max, value + step)) }
        )
    }
}

@Composable
private fun StepperWithLabel(label: String, content: @Composable () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, fontSize = 11.sp, color = FLTheme.colors.textSecondary)
        content()
    }
}

/** Compact chip label: "15s" under a minute, "1m" on whole minutes, "m:ss" otherwise. */
private fun restLabel(seconds: Int): String = when {
    seconds < 60 -> "${seconds}s"
    seconds % 60 == 0 -> "${seconds / 60}m"
    else -> WorkoutRowOps.formatDuration(seconds)
}

// MARK: - Universal Exercise Programming (Master Workout PRD §10, contract §3.3)

/**
 * Where an exercise programming card lives (PRD §10.3, §11, §12.4):
 * - [Individual]: loose exercise — Quick Programming, Sets, rest between sets.
 * - [BlockMember]: superset / circuit member — "Target (Per Round)", "Edit
 *   Each Round Individually", rounds + rest owned by the block.
 * - [IntervalMember]: Tabata / HIIT / AMRAP member — targets + Instructions;
 *   the timing editor owns work / rest (Tabata / HIIT hide Duration).
 */
sealed class ProgrammingScope {
    data object Individual : ProgrammingScope()
    data class BlockMember(val rounds: Int, val kind: ProgrammingSummary.BlockKind) : ProgrammingScope()
    data class IntervalMember(val mode: IntervalMode) : ProgrammingScope()
}

/**
 * Expanded exercise programming card body (mock p5–6 / p8–9): View Exercise
 * History, Quick Programming chips, Sets stepper, Target Metrics (+ Add
 * Metric / remove), Edit Each Set (Round) Individually, Rest Between Sets
 * chips + Custom, Instructions, Done. EMOM members keep their own editor
 * (EMOM PRD) via [emomIntervalSeconds].
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ExerciseProgrammingEditor(
    task: WorkoutTask,
    viewModel: WorkoutEditorViewModel,
    scope: ProgrammingScope = ProgrammingScope.Individual,
    emomIntervalSeconds: Int? = null
) {
    val taskId = task.id
    if (viewModel.exerciseHistoryContext?.taskId == taskId) {
        ExerciseHistorySheet(task = task, onDismiss = { viewModel.exerciseHistoryContext = null })
    }
    if (emomIntervalSeconds != null) {
        EmomMemberEditor(task, viewModel, emomIntervalSeconds)
        return
    }
    val metrics = ProgramMetrics.resolved(task)
    val excluded = when (scope) {
        is ProgrammingScope.IntervalMember ->
            if (scope.mode == IntervalMode.TABATA || scope.mode == IntervalMode.HIIT) setOf(ProgramMetric.DURATION) else emptySet()
        else -> emptySet()
    }
    val shown = metrics.filter { !excluded.contains(it) }.ifEmpty { listOf(ProgramMetric.REPS) }
    val isBlockMember = scope is ProgrammingScope.BlockMember
    val unitWord = if (isBlockMember) "Round" else "Set"
    val perSetCount = when (scope) {
        is ProgrammingScope.BlockMember -> maxOf(1, scope.rounds)
        else -> maxOf(1, task.sets)
    }
    val perSet = !task.sameAcrossSets && task.setConfigs.isNotEmpty() && scope !is ProgrammingScope.IntervalMember
    var showCustomRest by remember(taskId) { mutableStateOf(false) }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(top = 6.dp)) {
        if (scope is ProgrammingScope.Individual) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) { HistoryButton { viewModel.openExerciseHistory(taskId) } }
            QuickProgrammingRow(task, metrics) { viewModel.applyQuickPreset(it, taskId) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Sets", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = FLTheme.colors.textPrimary, modifier = Modifier.weight(1f))
                EditorStepper(maxOf(1, task.sets), { viewModel.setProgramSets(it, taskId) }, min = 1, max = 20, valueWidth = 32)
            }
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (isBlockMember) "Target (Per Round)" else "Target",
                    fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = FLTheme.colors.textPrimary, modifier = Modifier.weight(1f)
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.clip(RoundedCornerShape(6.dp)).clickable { viewModel.openExerciseHistory(taskId) }.padding(4.dp)
                ) {
                    Icon(Icons.Filled.History, contentDescription = null, tint = FLPrimary, modifier = Modifier.size(14.dp))
                    Text("View Exercise History", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = FLPrimary)
                }
            }
        }

        // Target metrics: exercise-level fields (all of them in uniform mode), then the per-set table.
        val fieldMetrics = if (perSet) shown.filter { !it.supportsPerSet } else shown
        if (scope is ProgrammingScope.Individual && !perSet) {
            Text("Target Metrics", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = FLTheme.colors.textPrimary)
        }
        if (fieldMetrics.isNotEmpty()) {
            fieldMetrics.chunked(3).forEach { chunk ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    chunk.forEach { m ->
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            MetricLabel(m, removable = shown.size > 1, task = task) { viewModel.removeProgramMetric(m, taskId) }
                            MetricInput(m, ProgrammingOps.value(m, task), key = "$taskId-$m") { viewModel.setProgramValue(m, it, taskId) }
                        }
                    }
                    repeat(3 - chunk.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
        if (perSet) {
            PerSetTable(task, shown.filter { it.supportsPerSet }, unitWord, removable = shown.size > 1,
                onRemove = { viewModel.removeProgramMetric(it, taskId) },
                onChange = { m, set, v -> viewModel.setSetProgramValue(m, v, set, taskId) })
        }
        AddMetricButton(ProgramMetrics.addable(metrics, excluded)) { viewModel.addProgramMetric(it, taskId) }

        // Unilateral Exercise PRD (UE-03, UE-04): per-side controls; nothing for ordinary work.
        UnilateralSideControls(task, viewModel, (scope as? ProgrammingScope.IntervalMember)?.mode)

        if (scope !is ProgrammingScope.IntervalMember) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Edit Each $unitWord Individually", fontSize = 13.sp, fontWeight = FontWeight.Medium, color = FLTheme.colors.textPrimary, modifier = Modifier.weight(1f))
                Switch(
                    checked = !task.sameAcrossSets,
                    onCheckedChange = { on -> viewModel.setEditIndividually(on, taskId, perSetCount, grouped = isBlockMember) },
                    colors = SwitchDefaults.colors(checkedTrackColor = FLPrimary)
                )
            }
        }

        if (scope is ProgrammingScope.Individual) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Rest Between Sets", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = FLTheme.colors.textPrimary)
                val presets = ProgrammingSummary.restPresets
                val custom = task.restSeconds > 0 && !presets.contains(task.restSeconds)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    presets.forEach { secs ->
                        EditorChip(ProgrammingSummary.restChip(secs), task.restSeconds == secs, onClick = { viewModel.updateExerciseRest(taskId, secs) })
                    }
                    EditorChip(if (custom) ProgrammingSummary.clock(task.restSeconds) else "Custom", custom, onClick = { showCustomRest = true })
                }
            }
        }

        if (scope is ProgrammingScope.BlockMember) {
            Text(
                ProgrammingSummary.inheritedRounds(scope.rounds, scope.kind),
                fontSize = 12.sp, color = FLTheme.colors.textSecondary
            )
        }

        InstructionsField(
            value = task.instructions ?: "", onValueChange = { viewModel.updateInstructions(taskId, it) },
            label = "Instructions (Optional)", placeholder = "Add instructions, form cues, or notes…"
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            Text(
                "Done", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = FLPrimary,
                modifier = Modifier.clip(RoundedCornerShape(6.dp)).clickable { viewModel.expandedTaskId = null }.padding(horizontal = 8.dp, vertical = 4.dp)
            )
        }
    }

    if (showCustomRest) {
        RestProgrammingSheet(
            initialSeconds = task.restSeconds.takeIf { it > 0 } ?: 60,
            title = ProgrammingSummary.RestContext.BETWEEN_SETS.title, confirmLabel = "Done",
            onConfirm = { viewModel.updateExerciseRest(taskId, it); showCustomRest = false },
            onDismiss = { showCustomRest = false }
        )
    }
}

@Composable
private fun HistoryButton(onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier
            .clip(RoundedCornerShape(16.dp))
            .border(1.dp, FLPrimary, RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 6.dp)
    ) {
        Icon(Icons.Filled.BarChart, contentDescription = null, tint = FLPrimary, modifier = Modifier.size(14.dp))
        Text("View Exercise History", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = FLPrimary)
    }
}

@Composable
private fun QuickProgrammingRow(task: WorkoutTask, metrics: List<ProgramMetric>, onPick: (QuickProgrammingPreset) -> Unit) {
    val timed = ProgramMetrics.usesDuration(metrics)
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Quick Programming", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = FLTheme.colors.textPrimary)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
            QuickProgrammingPreset.presets(timed).forEach { preset ->
                EditorChip(preset.label, preset.matches(task), onClick = { onPick(preset) })
            }
        }
    }
}

/** Field label: "Reps", "Weight (lbs)", "Target RPE (Optional)", "Distance (mi)" … */
internal fun metricFieldLabel(metric: ProgramMetric, task: WorkoutTask? = null): String = when (metric) {
    // Unilateral Exercise PRD: "Reps per Side" / "Total Reps", "Duration per Side" / "Total Duration".
    ProgramMetric.REPS -> task?.repsTargetLabel ?: "Reps"
    ProgramMetric.DURATION -> task?.durationTargetLabel ?: "Duration"
    ProgramMetric.RPE -> "Target RPE (Optional)"
    else -> metric.unit?.let { "${metric.label} ($it)" } ?: metric.label
}

@Composable
private fun MetricLabel(metric: ProgramMetric, removable: Boolean, task: WorkoutTask? = null, onRemove: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(metricFieldLabel(metric, task), fontSize = 11.sp, color = FLTheme.colors.textSecondary, maxLines = 1, modifier = Modifier.weight(1f, fill = false))
        if (removable) {
            Icon(
                Icons.Filled.Close, contentDescription = "Remove ${metric.label}", tint = FLTheme.colors.textTertiary,
                modifier = Modifier.size(16.dp).clip(RoundedCornerShape(8.dp)).clickable(onClick = onRemove).padding(2.dp)
            )
        }
    }
}

private fun formatMetricValue(metric: ProgramMetric, value: Double?): String {
    val v = value ?: return ""
    return when (metric) {
        ProgramMetric.DURATION -> ProgrammingSummary.clock(v.toInt())
        ProgramMetric.REPS, ProgramMetric.RPE -> v.toInt().toString()
        else -> if (Math.rint(v) == v) v.toLong().toString() else String.format(Locale.US, "%.1f", v)
    }
}

private fun parseMetricValue(metric: ProgramMetric, text: String): Double? = when (metric) {
    ProgramMetric.DURATION -> WorkoutRowOps.parseSetDuration(text)?.toDouble()
    else -> text.trim().toDoubleOrNull()
}

/** One target field: RPE is a 1–10 picker; duration takes `m:ss` or seconds; the rest are numbers. Commits as you type. */
@Composable
internal fun MetricInput(metric: ProgramMetric, value: Double?, key: String, modifier: Modifier = Modifier, onCommit: (Double?) -> Unit) {
    if (metric == ProgramMetric.RPE) {
        RpePicker(value?.toInt(), modifier) { onCommit(it?.toDouble()) }
        return
    }
    var text by remember(key) { mutableStateOf(formatMetricValue(metric, value)) }
    var focused by remember(key) { mutableStateOf(false) }
    LaunchedEffect(value) { if (!focused && parseMetricValue(metric, text) != value) text = formatMetricValue(metric, value) }
    val keyboard = when (metric) {
        ProgramMetric.REPS -> KeyboardType.Number
        ProgramMetric.DURATION -> KeyboardType.Ascii
        else -> KeyboardType.Decimal
    }
    BasicTextField(
        value = text,
        onValueChange = { raw ->
            text = if (metric == ProgramMetric.REPS) raw.filter(Char::isDigit).take(4) else raw.take(8)
            val parsed = parseMetricValue(metric, text)
            if (text.isBlank()) onCommit(null) else if (parsed != null) onCommit(parsed)
        },
        singleLine = true,
        textStyle = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, color = FLTheme.colors.textPrimary),
        cursorBrush = SolidColor(FLPrimary),
        keyboardOptions = KeyboardOptions(keyboardType = keyboard),
        modifier = modifier
            .fillMaxWidth()
            .height(36.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(FLTheme.colors.background)
            .border(1.dp, if (focused) FLPrimary else FLTheme.colors.border, RoundedCornerShape(8.dp))
            .onFocusChanged { state ->
                focused = state.isFocused
                if (!state.isFocused) text = formatMetricValue(metric, value)
            },
        decorationBox = { inner ->
            Box(Modifier.fillMaxWidth().padding(horizontal = 6.dp), contentAlignment = Alignment.Center) {
                if (text.isEmpty()) Text(if (metric == ProgramMetric.DURATION) "0:30" else "–", fontSize = 15.sp, color = FLTheme.colors.textTertiary)
                inner()
            }
        }
    )
}

/** Target RPE 1–10 (optional): "7 ⌄", or "–" when unset. */
@Composable
private fun RpePicker(value: Int?, modifier: Modifier = Modifier, onChange: (Int?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        Row(
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center,
            modifier = Modifier
                .fillMaxWidth()
                .height(36.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(FLTheme.colors.background)
                .border(1.dp, FLTheme.colors.border, RoundedCornerShape(8.dp))
                .clickable { open = true }
                .semantics { contentDescription = "Target RPE ${value ?: "not set"}" }
        ) {
            Text(value?.toString() ?: "–", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = if (value == null) FLTheme.colors.textTertiary else FLTheme.colors.textPrimary)
            Icon(Icons.Filled.KeyboardArrowDown, contentDescription = null, tint = FLTheme.colors.textTertiary, modifier = Modifier.size(16.dp))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(text = { Text("None") }, onClick = { open = false; onChange(null) })
            (1..10).forEach { n -> DropdownMenuItem(text = { Text("$n") }, onClick = { open = false; onChange(n) }) }
        }
    }
}

@Composable
private fun AddMetricButton(options: List<ProgramMetric>, onAdd: (ProgramMetric) -> Unit) {
    if (options.isEmpty()) return
    var open by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxWidth()) {
        Row(
            horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .height(36.dp)
                .clip(RoundedCornerShape(18.dp))
                .border(1.dp, FLPrimary, RoundedCornerShape(18.dp))
                .clickable { open = true }
        ) {
            Icon(Icons.Filled.Add, contentDescription = null, tint = FLPrimary, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
            Text("Add Metric", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = FLPrimary)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            options.forEach { m ->
                DropdownMenuItem(text = { Text(if (m == ProgramMetric.RPE) "Target RPE" else metricFieldLabel(m)) }, onClick = { open = false; onAdd(m) })
            }
        }
    }
}

/** "Edit Each Set Individually" table (mock p6): Set n + one field per per-set metric. */
@Composable
private fun PerSetTable(
    task: WorkoutTask, metrics: List<ProgramMetric>, unitWord: String, removable: Boolean,
    onRemove: (ProgramMetric) -> Unit, onChange: (ProgramMetric, Int, Double?) -> Unit
) {
    if (metrics.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(unitWord, fontSize = 11.sp, color = FLTheme.colors.textSecondary, modifier = Modifier.width(40.dp))
            metrics.forEach { m ->
                Box(Modifier.weight(1f)) {
                    MetricLabel(m, removable, task = task) { onRemove(m) }
                }
            }
        }
        task.setConfigs.sortedBy { it.setNumber }.forEach { config ->
            key(config.id) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.width(40.dp), contentAlignment = Alignment.CenterStart) {
                        Text(
                            "${config.setNumber}", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = FLTheme.colors.textPrimary,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.size(24.dp).clip(RoundedCornerShape(12.dp)).background(FLTheme.colors.surfaceMuted).padding(top = 3.dp)
                        )
                    }
                    metrics.forEach { m ->
                        MetricInput(m, ProgrammingOps.value(m, config), key = "${config.id}-$m", modifier = Modifier.weight(1f)) {
                            onChange(m, config.setNumber, it)
                        }
                    }
                }
            }
        }
    }
}

/**
 * View Exercise History (PRD §10.7): the Universal Logging history component,
 * read-only — newest session expanded, empty state, programming untouched.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExerciseHistorySheet(task: WorkoutTask, onDismiss: () -> Unit) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val sessions = remember(task.id, task.movementId) {
        runCatching {
            val userId = DatabaseManager.user()?.id ?: "user1"
            val found = DatabaseManager.exerciseHistorySets(task.movementId, task.name, userId)
            val ids = found.sets.map { it.sessionId }.distinct()
            ExerciseHistorySession.group(found.sets, found.names, DatabaseManager.exerciseNotes(task.movementId, task.name, ids))
        }.getOrDefault(emptyList())
    }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState, containerColor = FLTheme.colors.background, contentColor = FLTheme.colors.textPrimary) {
        ExerciseHistoryContent(task = task, sessions = sessions, onBack = onDismiss)
    }
}

/**
 * Expanded EMOM member (PRD §3.3): Reps / Time selector, the target control (reps stepper, or
 * duration chips + custom) and Exercise Notes. No sets, no per-round weights.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EmomMemberEditor(task: WorkoutTask, viewModel: WorkoutEditorViewModel, intervalSeconds: Int) {
    val taskId = task.id
    val weightLbs = task.weightKg?.toDouble()
    val presets = listOf(10, 15, 20, 30, 40, 45, 60, 90, 120).filter { it <= intervalSeconds }.ifEmpty { listOf(intervalSeconds) }
    var showCustom by remember(taskId) { mutableStateOf(false) }
    var customSeconds by remember(taskId) { mutableStateOf("") }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(top = 4.dp)) {
        Row(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(FLTheme.colors.background)) {
            ModePill("Reps", !task.usesDuration, Modifier.weight(1f)) { viewModel.setEmomMemberUsesDuration(taskId, false, intervalSeconds); showCustom = false }
            ModePill("Time", task.usesDuration, Modifier.weight(1f)) { viewModel.setEmomMemberUsesDuration(taskId, true, intervalSeconds) }
        }
        if (!task.usesDuration) {
            StepperWithLabel("Reps") {
                EditorStepper(task.reps, { viewModel.updateTaskSets(taskId, maxOf(task.sets, 1), it, weightLbs) }, min = 1, max = 100)
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Time", fontSize = 11.sp, color = FLTheme.colors.textSecondary)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    presets.forEach { secs ->
                        EditorChip(restLabel(secs), task.durationSeconds == secs && !showCustom, onClick = {
                            showCustom = false
                            viewModel.updateTaskDuration(taskId, maxOf(task.sets, 1), secs, weightLbs)
                        })
                    }
                    EditorChip("Custom", showCustom, onClick = {
                        showCustom = !showCustom
                        if (showCustom) customSeconds = "${task.durationSeconds ?: intervalSeconds}"
                    })
                }
                if (showCustom) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        SmallNumberField(customSeconds, "30", 64) { raw ->
                            customSeconds = raw.filter(Char::isDigit).take(4)
                            customSeconds.toIntOrNull()?.takeIf { it > 0 }?.let { viewModel.updateTaskDuration(taskId, maxOf(task.sets, 1), it, weightLbs) }
                        }
                        Text("seconds", fontSize = 11.sp, color = FLTheme.colors.textSecondary)
                    }
                }
                com.fitnesslink.fit.model.EmomMath.targetTooLongMessage(task, intervalSeconds)?.let {
                    Text(it, fontSize = 12.sp, color = FLTheme.colors.danger)
                }
            }
        }
        UnilateralSideControls(task, viewModel, IntervalMode.EMOM)
        HorizontalDivider()
        InstructionsField(value = task.instructions ?: "", onValueChange = { viewModel.updateInstructions(taskId, it) }, label = "Exercise Notes")
    }
}

@Composable
private fun ModePill(label: String, active: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Text(
        text = label, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center,
        color = if (active) FLTheme.colors.onBrand else FLTheme.colors.textPrimary,
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(if (active) FLPrimary else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp)
    )
}

/** Coaching cue field shared by the set editor and the interval sheet. */
@Composable
fun InstructionsField(value: String, onValueChange: (String) -> Unit, label: String = "Notes", placeholder: String = "Movement cues") {
    var text by remember(value) { mutableStateOf(value) }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, fontSize = 11.sp, color = FLTheme.colors.textSecondary)
        OutlinedTextField(
            value = text,
            onValueChange = { text = it; onValueChange(it) },
            placeholder = { Text(placeholder, fontSize = 14.sp) },
            textStyle = TextStyle(fontSize = 14.sp),
            minLines = 1, maxLines = 3,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
private fun SmallNumberField(value: String, placeholder: String, width: Int, onValueChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        placeholder = { Text(placeholder, fontSize = 13.sp, textAlign = TextAlign.Center) },
        singleLine = true,
        textStyle = TextStyle(fontSize = 14.sp, textAlign = TextAlign.Center),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        modifier = Modifier.width(width.dp)
    )
}
