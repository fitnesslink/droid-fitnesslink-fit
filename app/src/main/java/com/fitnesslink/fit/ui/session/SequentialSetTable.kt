package com.fitnesslink.fit.ui.session

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fitnesslink.fit.model.ExerciseSide
import com.fitnesslink.fit.model.TargetBasis
import com.fitnesslink.fit.model.TaskSetConfig
import com.fitnesslink.fit.model.UnilateralCopy
import com.fitnesslink.fit.model.WorkoutTask
import com.fitnesslink.fit.model.effectiveTargetBasis
import com.fitnesslink.fit.model.isAlternating
import com.fitnesslink.fit.session.ActiveWorkoutSession
import com.fitnesslink.fit.session.LogMetric
import com.fitnesslink.fit.session.RPEScale
import com.fitnesslink.fit.session.UniversalSetValues
import com.fitnesslink.fit.ui.theme.CompletedGreen
import com.fitnesslink.fit.ui.theme.FLTheme
import com.fitnesslink.fit.ui.theme.OrangeTheme
import com.fitnesslink.fit.ui.theme.PurpleTheme

/** Unilateral Exercise PRD (UE-05) log-table copy. Port of iOS `UnilateralLogText`. */
object UnilateralLogText {
    /** Column header: alternating work logs totals ("Total Reps"). */
    fun header(metric: LogMetric, task: WorkoutTask): String {
        if (!task.isAlternating || task.effectiveTargetBasis != TargetBasis.TOTAL) return metric.header
        if (metric != LogMetric.REPS && metric != LogMetric.DURATION) return metric.header
        return "Total ${metric.title}"
    }
}

private val SideRowHeight = 46.dp
private val SideHeaderHeight = 26.dp
private val SideSetColumnWidth = 34.dp
private val SideLabelColumnWidth = 46.dp
private val SideMetricColumnWidth = 74.dp
private val SideRpeColumnWidth = 48.dp
private val SideCircleColumnWidth = 38.dp
private val SideMenuColumnWidth = 28.dp

/**
 * Sequential Right / Left table (Unilateral Exercise PRD UE-05): one logical set = a Right row then
 * a Left row, each with its own metric cells and checkmark; one shared Set RPE cell spans the pair,
 * to the right of the metrics. The metric columns scroll horizontally together; the set number,
 * side labels, RPE and checkmarks stay put. Port of iOS `SequentialSetTable`.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SequentialSetTable(
    task: WorkoutTask,
    metrics: List<LogMetric>,
    cardio: Boolean,
    revision: Int,
    onChange: () -> Unit,
    /** Show just these sets; null shows every one. */
    onlySets: List<Int>? = null
) {
    val session = ActiveWorkoutSession
    val focusManager = LocalFocusManager.current
    val haptics = LocalHapticFeedback.current
    var expandedRPESet by remember(task.id) { mutableStateOf<Int?>(null) }
    var durationTarget by remember(task.id) { mutableStateOf<Pair<Int, ExerciseSide>?>(null) }
    var setPendingDelete by remember(task.id) { mutableStateOf<Int?>(null) }
    var active by remember(task.id) { mutableStateOf<Pair<Int, ExerciseSide>?>(null) }

    @Suppress("UNUSED_VARIABLE") val read = revision
    val setCount = session.setCount(task.id)
    val setNumbers = (if (setCount > 0) (1..setCount).toList() else emptyList()).filter { onlySets == null || it in onlySets }

    LaunchedEffect(task.id) { if (active == null) active = session.nextOpenSide(task.id) }

    fun actual(m: LogMetric, n: Int, side: ExerciseSide): Double? =
        session.sideValues(task.id, n, side)?.let { UniversalSetValues.value(m, it) }
    fun suggested(m: LogMetric, n: Int, side: ExerciseSide): Double? =
        session.sideSuggestion(task, n, side)?.let { UniversalSetValues.value(m, it) }

    /** Auto-save one edit on one half. Only the edited metric becomes an actual — untouched suggestions on the row stay suggestions. */
    fun commit(n: Int, side: ExerciseSide, edit: (TaskSetConfig) -> TaskSetConfig) {
        val values = session.sideValues(task.id, n, side) ?: TaskSetConfig(setNumber = n, reps = 0)
        session.updateSideValues(task, n, side, edit(values))
        onChange()
    }

    fun sideTitle(side: ExerciseSide) = if (side == ExerciseSide.RIGHT) "Right" else "Left"

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Sets ($setCount)", fontSize = 17.sp, fontWeight = FontWeight.Bold, color = FLTheme.colors.textPrimary)
        val hScroll = rememberScrollState()
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(FLTheme.colors.surface).padding(vertical = 6.dp)) {
            Row(Modifier.fillMaxWidth().height(SideHeaderHeight).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Spacer(Modifier.width(SideSetColumnWidth + SideLabelColumnWidth))
                SideMetricArea(hScroll) {
                    metrics.forEach { m -> SideHeaderCell(UnilateralLogText.header(m, task), SideMetricColumnWidth) }
                }
                SideHeaderCell("RPE", SideRpeColumnWidth)
                Spacer(Modifier.width(SideCircleColumnWidth + SideMenuColumnWidth))
            }
            setNumbers.forEach { n ->
                key(n) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        // Fixed: set number.
                        Box(Modifier.width(SideSetColumnWidth).height(SideRowHeight * 2), contentAlignment = Alignment.Center) {
                            Text("$n", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = FLTheme.colors.textPrimary)
                        }
                        // Side label + that side's metrics (scrolling together).
                        Column(Modifier.weight(1f)) {
                            ExerciseSide.entries.forEach { side ->
                                val isActive = active == (n to side)
                                Row(
                                    Modifier.fillMaxWidth().height(SideRowHeight).clip(RoundedCornerShape(10.dp))
                                        .background(if (isActive) PurpleTheme.copy(alpha = 0.10f) else Color.Transparent),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        sideTitle(side), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = FLTheme.colors.textSecondary,
                                        modifier = Modifier.width(SideLabelColumnWidth)
                                    )
                                    SideMetricArea(hScroll) {
                                        metrics.forEach { m ->
                                            val value = actual(m, n, side)
                                            val suggestion = suggested(m, n, side)
                                            if (m == LogMetric.DURATION) {
                                                Box(
                                                    Modifier.width(SideMetricColumnWidth).height(36.dp).clip(RoundedCornerShape(8.dp))
                                                        .background(FLTheme.colors.background)
                                                        .combinedClickable(
                                                            onClickLabel = "Set $n ${side.rawValue} time",
                                                            onDoubleClick = {
                                                                if (value == null && suggestion != null) commit(n, side) { it.copy(durationSeconds = suggestion.toInt()) }
                                                            },
                                                            onClick = { focusManager.clearFocus(); active = n to side; durationTarget = n to side }
                                                        ),
                                                    contentAlignment = Alignment.Center
                                                ) {
                                                    Text(
                                                        (value ?: suggestion)?.let { UniversalSetValues.formatDuration(it.toInt()) } ?: "–", fontSize = 16.sp,
                                                        fontWeight = if (value != null) FontWeight.SemiBold else FontWeight.Normal,
                                                        color = if (value != null) FLTheme.colors.textPrimary else FLTheme.colors.textSecondary
                                                    )
                                                }
                                            } else {
                                                key(m, side, revision) {
                                                    NumericMetricField(
                                                        value = value?.let { logDisplay(m, it) },
                                                        placeholder = suggestion?.let { UniversalSetValues.formatNumber(logDisplay(m, it)) } ?: "–",
                                                        acceptValue = suggestion?.let { logDisplay(m, it) },
                                                        decimal = m != LogMetric.REPS,
                                                        label = "Set $n ${side.rawValue} ${m.title}",
                                                        onFocus = { active = n to side },
                                                        onCommit = { shown -> commit(n, side) { logStore(m, shown, it) } }
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        // Fixed right: shared Set RPE, per-side checkmarks, ⋯.
                        val rpe = session.sequentialRPE(task.id, n)
                        Box(Modifier.width(SideRpeColumnWidth).height(SideRowHeight * 2), contentAlignment = Alignment.Center) {
                            Box(
                                Modifier.width(SideRpeColumnWidth - 6.dp).height(SideRowHeight * 2 - 12.dp).clip(RoundedCornerShape(8.dp))
                                    .background(FLTheme.colors.background)
                                    .border(1.5.dp, if (expandedRPESet == n) PurpleTheme else Color.Transparent, RoundedCornerShape(8.dp))
                                    .clickable { focusManager.clearFocus(); expandedRPESet = if (expandedRPESet == n) null else n }
                                    .semantics { contentDescription = "Set $n RPE"; stateDescription = rpe?.let { "$it, ${RPEScale.level(it).label}" } ?: "Not set" },
                                contentAlignment = Alignment.Center
                            ) {
                                Text(rpe?.toString() ?: "–", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = if (rpe != null) OrangeTheme else FLTheme.colors.textSecondary)
                            }
                        }
                        Column {
                            ExerciseSide.entries.forEach { side ->
                                val done = session.isSideCompleted(task.id, n, side)
                                Box(
                                    Modifier.width(SideCircleColumnWidth).height(SideRowHeight).clickable(
                                        onClickLabel = if (done) "Mark set $n ${side.rawValue} side incomplete" else "Complete set $n ${side.rawValue} side"
                                    ) {
                                        focusManager.clearFocus()
                                        session.toggleSideCompletion(task, n, side)
                                        if (!done) session.nextOpenSide(task.id)?.let { active = it }
                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        onChange()
                                    },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        if (done) Icons.Filled.CheckCircle else Icons.Filled.RadioButtonUnchecked,
                                        contentDescription = if (done) "Set $n ${side.rawValue} side completed" else "Complete set $n ${side.rawValue} side",
                                        tint = if (done) CompletedGreen else FLTheme.colors.textSecondary, modifier = Modifier.size(26.dp)
                                    )
                                }
                            }
                        }
                        var menu by remember { mutableStateOf(false) }
                        Box(Modifier.width(SideMenuColumnWidth).height(SideRowHeight * 2).clickable { menu = true }, contentAlignment = Alignment.Center) {
                            Icon(Icons.Filled.MoreHoriz, contentDescription = "Set $n options", tint = FLTheme.colors.textSecondary, modifier = Modifier.size(20.dp))
                            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                                DropdownMenuItem(
                                    text = { Text("Delete Set", color = if (setCount > 1) FLTheme.colors.danger else FLTheme.colors.textTertiary) },
                                    enabled = setCount > 1,
                                    onClick = { menu = false; setPendingDelete = n }
                                )
                            }
                        }
                    }
                    if (expandedRPESet == n) {
                        RPEPanel(
                            title = "Set $n – Set RPE", value = session.sequentialRPE(task.id, n), cardio = cardio,
                            onValueChange = { v -> session.setSequentialRPE(task, n, v); onChange() },
                            onClose = { expandedRPESet = null },
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                    if (n != setCount) HorizontalDivider(Modifier.padding(horizontal = 8.dp), color = FLTheme.colors.textSecondary.copy(alpha = 0.15f))
                }
            }
        }
    }

    durationTarget?.let { (n, side) ->
        DurationPickerSheet(
            title = "Set $n ${sideTitle(side)} – Time (Duration)",
            initialSeconds = (actual(LogMetric.DURATION, n, side) ?: suggested(LogMetric.DURATION, n, side) ?: 0.0).toInt(),
            onApply = { seconds -> commit(n, side) { it.copy(durationSeconds = seconds.takeIf { s -> s > 0 }) } },
            onDismiss = { durationTarget = null }
        )
    }
    setPendingDelete?.let { n ->
        AlertDialog(
            onDismissRequest = { setPendingDelete = null },
            title = { Text("Delete Set $n?") },
            text = { Text(UnilateralCopy.DELETE_SET_MESSAGE) },
            confirmButton = {
                TextButton(onClick = {
                    setPendingDelete = null
                    session.deleteSet(task, n)
                    expandedRPESet = null
                    onChange()
                }) { Text("Delete Set", color = FLTheme.colors.danger, fontWeight = FontWeight.SemiBold) }
            },
            dismissButton = { TextButton(onClick = { setPendingDelete = null }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun RowScope.SideMetricArea(scroll: ScrollState, content: @Composable () -> Unit) {
    Box(Modifier.weight(1f).fillMaxWidth()) {
        Row(Modifier.horizontalScroll(scroll).padding(horizontal = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            content()
        }
    }
}

@Composable
private fun SideHeaderCell(title: String, width: Dp) {
    Box(Modifier.width(width).height(SideHeaderHeight), contentAlignment = Alignment.Center) {
        Text(title, fontSize = 12.sp, fontWeight = FontWeight.Medium, color = FLTheme.colors.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
    }
}
