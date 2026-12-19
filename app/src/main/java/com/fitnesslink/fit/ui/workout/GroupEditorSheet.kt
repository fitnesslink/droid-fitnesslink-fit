package com.fitnesslink.fit.ui.workout

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DragIndicator
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Loop
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fitnesslink.fit.model.EmomMath
import com.fitnesslink.fit.model.IntervalMath
import com.fitnesslink.fit.model.IntervalMode
import com.fitnesslink.fit.model.RestType
import com.fitnesslink.fit.model.TaskRow
import com.fitnesslink.fit.model.WorkoutTask
import com.fitnesslink.fit.ui.theme.BlueTheme
import com.fitnesslink.fit.ui.theme.FLPrimary
import com.fitnesslink.fit.ui.theme.FLTheme
import com.fitnesslink.fit.ui.theme.OrangeTheme
import com.fitnesslink.fit.ui.theme.PurpleTheme
import com.fitnesslink.fit.ui.workout.builder.RestProgrammingSheet
import com.fitnesslink.fit.viewmodel.WorkoutEditorViewModel
import com.fitnesslink.fit.viewmodel.blockRoundsDecreaseNeedsConfirm
import com.fitnesslink.fit.viewmodel.memberRemoval
import com.fitnesslink.fit.viewmodel.removeBlockContaining
import com.fitnesslink.fit.viewmodel.removeBlockMember
import com.fitnesslink.fit.viewmodel.removeMemberConvertingToSuperset
import com.fitnesslink.fit.viewmodel.requestMoveToPhase
import com.fitnesslink.fit.viewmodel.setBlockRounds
import com.fitnesslink.fit.viewmodel.ungroupRemovingMember
import com.fitnesslink.fit.viewmodel.updateExerciseRestBetweenExercises
import com.fitnesslink.fit.model.UnilateralDefaults
import com.fitnesslink.fit.workouts.programming.IntervalStyleInfo
import com.fitnesslink.fit.workouts.programming.IntervalTiming
import com.fitnesslink.fit.workouts.programming.ProgrammingOps
import com.fitnesslink.fit.workouts.programming.ProgrammingSummary
import java.util.Locale
import kotlin.math.abs

/**
 * Training block in the editor (Master Workout PRD §11–17, mock p8–9):
 * - superset / circuit: SUPERSET / CIRCUIT header, shared Rounds stepper,
 *   "Rest Between Rounds" (shared rest sheet), ⋯ (Ungroup Exercises, Move to
 *   Phase, Remove …), educational line, member cards with per-round targets;
 * - interval (blue): `INTERVAL · TABATA  4:00  Edit`, stat chips, members,
 *   educational line; Edit opens the timing editor (EMOM keeps its sheet).
 * Members reorder by long-press dragging their handle; ⋯ Replace / Remove
 * follows the removal rules of PRD §11.10.
 */
@Composable
fun GroupEditorView(row: TaskRow, phaseIndex: Int, viewModel: WorkoutEditorViewModel, modifier: Modifier = Modifier) {
    val lead = row.task ?: return
    val leadId = lead.id
    val kind = ProgrammingSummary.blockKind(row) ?: ProgrammingSummary.BlockKind.SUPERSET
    val isInterval = row.isInterval
    val tint = when { isInterval -> BlueTheme; row.isCircuit -> OrangeTheme; else -> PurpleTheme }
    val members = listOf(lead) + row.advancedTasks
    var memberPendingRemoval by remember(leadId) { mutableStateOf<WorkoutTask?>(null) }
    var pendingRounds by remember(leadId) { mutableStateOf<Int?>(null) }

    memberPendingRemoval?.let { member -> MemberRemovalDialog(member, viewModel) { memberPendingRemoval = null } }
    pendingRounds?.let { rounds ->
        AlertDialog(
            onDismissRequest = { pendingRounds = null },
            title = { Text("Remove customized rounds?") },
            text = { Text("Some exercises have individually programmed targets in the rounds being removed. Those targets will be deleted.") },
            confirmButton = { TextButton(onClick = { viewModel.setBlockRounds(leadId, rounds); pendingRounds = null }) { Text("Remove Rounds", color = FLTheme.colors.danger) } },
            dismissButton = { TextButton(onClick = { pendingRounds = null }) { Text("Cancel") } }
        )
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(tint.copy(alpha = 0.06f))
            .border(1.dp, tint.copy(alpha = 0.7f), RoundedCornerShape(12.dp))
            .padding(bottom = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        if (isInterval) {
            IntervalBlockHeader(row, phaseIndex, viewModel)
        } else {
            RoundsBlockHeader(row, phaseIndex, tint, viewModel) { next ->
                if (next < row.totalRounds && viewModel.blockRoundsDecreaseNeedsConfirm(leadId, next)) pendingRounds = next
                else viewModel.setBlockRounds(leadId, next)
            }
        }

        val rounds = maxOf(1, if (row.totalRounds > 0) row.totalRounds else (lead.rounds ?: lead.sets))
        members.forEachIndexed { idx, task ->
            key(task.id) {
                BlockMemberCard(
                    row = row, task = task, index = idx, count = members.size, kind = kind, rounds = rounds, tint = tint,
                    viewModel = viewModel, onRemove = {
                        if (viewModel.memberRemoval(task.id) == ProgrammingOps.MemberRemoval.DIRECT) viewModel.removeBlockMember(task.id)
                        else memberPendingRemoval = task
                    }
                )
            }
        }

        if (isInterval && EmomMath.plan(row) == null && lead.restType == RestType.ACTIVE_RECOVERY && lead.restMovementId != null) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                RolePill("RECOVERY", OrangeTheme)
                RecoveryThumbnail(lead.restMovementThumbnailId, 32)
                Text(lead.restMovementName ?: "Recovery", fontSize = 14.sp, fontWeight = FontWeight.Medium, color = FLTheme.colors.textPrimary, modifier = Modifier.weight(1f))
                Icon(Icons.Filled.Sync, contentDescription = "Change recovery exercise", tint = FLTheme.colors.textTertiary,
                    modifier = Modifier.size(20.dp).clickable { viewModel.restMovementPickerTaskId = leadId })
                Icon(Icons.Filled.Cancel, contentDescription = "Passive rest", tint = FLTheme.colors.textTertiary,
                    modifier = Modifier.size(20.dp).clickable { viewModel.updateRestType(leadId, RestType.PASSIVE) })
            }
        }

        ProgrammingSummary.blockDescription(row)?.let {
            Text(it, fontSize = 12.sp, color = FLTheme.colors.textSecondary, modifier = Modifier.padding(horizontal = 14.dp, vertical = 2.dp))
        }
    }
}

// MARK: - Headers

@Composable
private fun BlockMenu(row: TaskRow, phaseIndex: Int, viewModel: WorkoutEditorViewModel) {
    val leadId = row.task?.id ?: return
    var open by remember(leadId) { mutableStateOf(false) }
    val typeName = when { row.isInterval -> "Interval"; row.isCircuit -> "Circuit"; else -> "Superset" }
    Box {
        Icon(
            Icons.Filled.MoreHoriz, contentDescription = "$typeName actions", tint = FLTheme.colors.textTertiary,
            modifier = Modifier.size(28.dp).clip(CircleShape).clickable { open = true }.padding(3.dp)
        )
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            if (row.isCircuit && viewModel.canAddNextMovement(leadId, phaseIndex)) {
                DropdownMenuItem(text = { Text("Add Next Exercise") }, onClick = { open = false; viewModel.addNextMovementToGroup(leadId, phaseIndex) })
            }
            DropdownMenuItem(text = { Text("Ungroup Exercises") }, onClick = { open = false; viewModel.ungroupExercise(leadId, phaseIndex) })
            if (viewModel.workout.phases.size > 1) {
                DropdownMenuItem(text = { Text("Move to Phase") }, onClick = { open = false; viewModel.requestMoveToPhase(leadId, phaseIndex) })
            }
            DropdownMenuItem(
                text = { Text("Remove $typeName", color = FLTheme.colors.danger) },
                onClick = { open = false; viewModel.removeGroup(leadId, phaseIndex) }
            )
        }
    }
}

/** SUPERSET / CIRCUIT · − n + Rounds · Rest Between Rounds: 60 sec ⌄ · ⋯ */
@Composable
private fun RoundsBlockHeader(row: TaskRow, phaseIndex: Int, tint: Color, viewModel: WorkoutEditorViewModel, onRounds: (Int) -> Unit) {
    val lead = row.task ?: return
    val rounds = maxOf(1, row.totalRounds)
    val rest = lead.roundRestSeconds ?: 0
    var showRest by remember(lead.id) { mutableStateOf(false) }
    // Unilateral Exercise PRD UE-04.1/2: between exercises in a round (none after the last
    // exercise), separate from rounds. Stored on the lead's `exerciseRestSeconds`.
    val exerciseRest = lead.exerciseRestSeconds ?: 0
    var exerciseRestMenu by remember(lead.id) { mutableStateOf(false) }
    var showCustomExerciseRest by remember(lead.id) { mutableStateOf(false) }
    Column(Modifier.padding(start = 12.dp, end = 6.dp, top = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(if (row.isCircuit) Icons.Filled.Loop else Icons.Filled.Sync, contentDescription = null, tint = tint, modifier = Modifier.size(16.dp))
            Text(if (row.isCircuit) "CIRCUIT" else "SUPERSET", fontSize = 13.sp, fontWeight = FontWeight.ExtraBold, color = tint)
            Spacer(Modifier.weight(1f))
            EditorStepper(rounds, onRounds, min = 1, max = 50, valueWidth = 26)
            Text("Rounds", fontSize = 11.sp, color = FLTheme.colors.textSecondary)
            BlockMenu(row, phaseIndex, viewModel)
        }
        Row(
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier.clip(RoundedCornerShape(6.dp)).clickable { showRest = true }.padding(vertical = 4.dp, horizontal = 2.dp)
        ) {
            Icon(Icons.Filled.Timer, contentDescription = null, tint = FLTheme.colors.textSecondary, modifier = Modifier.size(14.dp))
            Text(
                "Rest Between Rounds: ${ProgrammingSummary.duration(rest)}", fontSize = 12.sp,
                fontWeight = FontWeight.Medium, color = FLTheme.colors.textPrimary
            )
            Icon(Icons.Filled.KeyboardArrowDown, contentDescription = null, tint = FLTheme.colors.textSecondary, modifier = Modifier.size(16.dp))
        }
        Box {
            Row(
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.clip(RoundedCornerShape(6.dp)).clickable { exerciseRestMenu = true }.padding(vertical = 4.dp, horizontal = 2.dp)
            ) {
                Icon(Icons.Filled.Timer, contentDescription = null, tint = FLTheme.colors.textSecondary, modifier = Modifier.size(14.dp))
                Text(
                    "Rest Between Exercises: ${ProgrammingSummary.duration(exerciseRest)}", fontSize = 12.sp,
                    fontWeight = FontWeight.Medium, color = FLTheme.colors.textPrimary
                )
                Icon(Icons.Filled.KeyboardArrowDown, contentDescription = null, tint = FLTheme.colors.textSecondary, modifier = Modifier.size(16.dp))
            }
            DropdownMenu(expanded = exerciseRestMenu, onDismissRequest = { exerciseRestMenu = false }) {
                UnilateralDefaults.exerciseRestPresets.forEach { s ->
                    DropdownMenuItem(
                        text = { Text("$s sec") },
                        trailingIcon = if (s == exerciseRest) ({ Icon(Icons.Filled.Check, contentDescription = "Selected", modifier = Modifier.size(16.dp)) }) else null,
                        onClick = { exerciseRestMenu = false; viewModel.updateExerciseRestBetweenExercises(lead.id, s) }
                    )
                }
                DropdownMenuItem(text = { Text("Custom…") }, onClick = { exerciseRestMenu = false; showCustomExerciseRest = true })
            }
        }
    }
    if (showCustomExerciseRest) {
        RestProgrammingSheet(
            initialSeconds = if (exerciseRest > 0) exerciseRest else 30, title = ProgrammingSummary.RestContext.BETWEEN_EXERCISES.title,
            confirmLabel = "Save",
            onConfirm = { viewModel.updateExerciseRestBetweenExercises(lead.id, it); showCustomExerciseRest = false },
            onDismiss = { showCustomExerciseRest = false }
        )
    }
    if (showRest) {
        RestProgrammingSheet(
            initialSeconds = rest, title = ProgrammingSummary.RestContext.BETWEEN_ROUNDS.title, confirmLabel = "Done",
            onConfirm = { viewModel.updateRoundRest(lead.id, it); showRest = false }, onDismiss = { showRest = false }
        )
    }
}

/** `INTERVAL · TABATA  4:00  Edit ⋯` + stat chips. */
@Composable
private fun IntervalBlockHeader(row: TaskRow, phaseIndex: Int, viewModel: WorkoutEditorViewModel) {
    val lead = row.task ?: return
    var showEdit by remember(lead.id) { mutableStateOf(false) }
    val mode = row.intervalMode ?: lead.intervalMode ?: IntervalMode.HIIT
    val emom = EmomMath.plan(row)
    val timing = if (emom == null) IntervalTiming.from(row) else null
    val totalSeconds = emom?.totalSeconds ?: timing?.totalSeconds ?: 0
    val chips: List<String> = when {
        emom != null -> EmomMath.builderTiles(emom).map { "${it.label} ${it.value}" }
        mode == IntervalMode.AMRAP -> listOf(ProgrammingSummary.blockSubtitle(row))
        timing != null -> buildList {
            add("Work ${timing.workSeconds}s")
            add("Rest ${timing.restSeconds}s")
            add(ProgrammingSummary.plural(timing.rounds, "round"))
            add(ProgrammingSummary.plural(timing.cycles, "cycle"))
        }
        else -> emptyList()
    }
    Column(Modifier.padding(start = 12.dp, end = 6.dp, top = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Filled.Timer, contentDescription = null, tint = BlueTheme, modifier = Modifier.size(16.dp))
            Text("INTERVAL · ${mode.displayName.uppercase(Locale.US)}", fontSize = 13.sp, fontWeight = FontWeight.ExtraBold, color = BlueTheme, maxLines = 1)
            Spacer(Modifier.weight(1f))
            Text(IntervalMath.formatTime(totalSeconds), fontSize = 14.sp, fontWeight = FontWeight.Bold, color = FLTheme.colors.textPrimary)
            Text(
                "Edit", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = FLPrimary,
                modifier = Modifier.clip(RoundedCornerShape(6.dp)).clickable { showEdit = true }.padding(horizontal = 6.dp, vertical = 4.dp)
            )
            BlockMenu(row, phaseIndex, viewModel)
        }
        if (chips.isNotEmpty()) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.clickable { showEdit = true }) {
                chips.forEach { StatChip(it) }
            }
        }
    }
    if (showEdit) {
        // Re-read the live row so edits inside the sheet reflect immediately.
        val liveRow = viewModel.workout.phases.flatMap { it.taskRows }.firstOrNull { it.task?.id == lead.id } ?: row
        if (EmomMath.plan(liveRow) != null) EmomEditSheet(row = liveRow, viewModel = viewModel, onDismiss = { showEdit = false })
        else IntervalEditSheet(row = liveRow, viewModel = viewModel, onDismiss = { showEdit = false })
    }
}

@Composable
private fun StatChip(text: String) {
    Text(
        text, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = FLTheme.colors.textPrimary, maxLines = 1,
        modifier = Modifier.clip(RoundedCornerShape(10.dp)).background(BlueTheme.copy(alpha = 0.14f)).padding(horizontal = 8.dp, vertical = 4.dp)
    )
}

// MARK: - Member card

@Composable
private fun BlockMemberCard(
    row: TaskRow, task: WorkoutTask, index: Int, count: Int, kind: ProgrammingSummary.BlockKind, rounds: Int, tint: Color,
    viewModel: WorkoutEditorViewModel, onRemove: () -> Unit
) {
    val isExpanded = viewModel.expandedTaskId == task.id
    var showMenu by remember(task.id) { mutableStateOf(false) }
    val mode = row.intervalMode ?: row.task?.intervalMode
    val emomInterval = if (row.isInterval) EmomMath.plan(row)?.intervalSeconds else null
    val summary = when {
        emomInterval != null -> EmomMath.targetText(task)
        else -> ProgrammingSummary.groupMember(task)
    }
    val scope = if (row.isInterval) ProgrammingScope.IntervalMember(mode ?: IntervalMode.HIIT) else ProgrammingScope.BlockMember(rounds, kind)

    // Long-press drag on the handle reorders within the block (PRD §19.2).
    val stepPx = with(LocalDensity.current) { 52.dp.toPx() }
    val latestIndex by rememberUpdatedState(index)
    val latestCount by rememberUpdatedState(count)
    var dragAccum by remember { mutableFloatStateOf(0f) }
    val handleModifier = Modifier.pointerInput(task.id) {
        detectDragGesturesAfterLongPress(
            onDragStart = { dragAccum = 0f },
            onDragEnd = { dragAccum = 0f },
            onDragCancel = { dragAccum = 0f },
            onDrag = { change, amount ->
                change.consume()
                dragAccum += amount.y
                if (abs(dragAccum) >= stepPx) {
                    val up = dragAccum < 0
                    if ((up && latestIndex > 0) || (!up && latestIndex < latestCount - 1)) {
                        val phaseIndex = viewModel.workout.phases.indexOfFirst { p -> p.taskRows.any { it.task?.id == row.task?.id } }
                        if (phaseIndex >= 0) viewModel.moveGroupMember(task.id, up, phaseIndex)
                    }
                    dragAccum = 0f
                }
            }
        )
    }

    Column(
        Modifier
            .padding(horizontal = 8.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(FLTheme.colors.surface)
            .then(if (isExpanded) Modifier.border(1.dp, tint.copy(alpha = 0.7f), RoundedCornerShape(10.dp)) else Modifier)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().clickable { viewModel.expandedTaskId = if (isExpanded) null else task.id }.padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(Icons.Filled.DragIndicator, contentDescription = "Reorder", tint = FLTheme.colors.textTertiary, modifier = handleModifier.size(20.dp))
            ExerciseThumb(task, 40)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(task.name, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = FLTheme.colors.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (summary.isNotEmpty()) Text(summary, fontSize = 12.sp, color = FLTheme.colors.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Box {
                Icon(
                    Icons.Filled.MoreHoriz, contentDescription = "Exercise actions", tint = FLTheme.colors.textTertiary,
                    modifier = Modifier.size(28.dp).clip(CircleShape).clickable { showMenu = true }.padding(3.dp)
                )
                DropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }) {
                    DropdownMenuItem(text = { Text("Replace Exercise") }, onClick = { showMenu = false; viewModel.replaceExerciseTaskId = task.id })
                    DropdownMenuItem(text = { Text("Remove Exercise", color = FLTheme.colors.danger) }, onClick = { showMenu = false; onRemove() })
                }
            }
            Icon(
                if (isExpanded) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
                contentDescription = if (isExpanded) "Collapse" else "Expand", tint = FLTheme.colors.textTertiary, modifier = Modifier.size(20.dp)
            )
        }
        if (isExpanded) {
            HorizontalDivider(Modifier.padding(horizontal = 10.dp), color = FLTheme.colors.divider)
            Box(Modifier.padding(horizontal = 10.dp).padding(bottom = 8.dp)) {
                val editorTask = task.copy(isInterval = task.isInterval || row.isInterval, intervalMode = task.intervalMode ?: row.intervalMode)
                ExerciseProgrammingEditor(task = editorTask, viewModel = viewModel, scope = scope, emomIntervalSeconds = emomInterval)
            }
        }
    }
}

/** PRD §11.10 removal choices: superset → Replace / Ungroup; circuit → 2 → Replace / Convert to Superset; last interval exercise → Replace / Remove Interval. */
@Composable
private fun MemberRemovalDialog(member: WorkoutTask, viewModel: WorkoutEditorViewModel, onDismiss: () -> Unit) {
    val kind = viewModel.memberRemoval(member.id)
    val (message, actionLabel) = when (kind) {
        ProgrammingOps.MemberRemoval.SUPERSET ->
            "A superset needs exactly 2 exercises. Replace ${member.name}, or ungroup the superset and remove it." to "Ungroup"
        ProgrammingOps.MemberRemoval.CIRCUIT_TO_SUPERSET ->
            "A circuit needs at least 3 exercises. Replace ${member.name}, or remove it and convert the remaining two to a superset." to "Convert to Superset"
        ProgrammingOps.MemberRemoval.LAST_INTERVAL_EXERCISE ->
            "${member.name} is the only exercise in this interval. Replace it, or remove the whole interval." to "Remove Interval"
        ProgrammingOps.MemberRemoval.DIRECT -> "" to ""
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Remove ${member.name}?") },
        text = { Text(message) },
        confirmButton = {
            Column(horizontalAlignment = Alignment.End) {
                TextButton(onClick = { onDismiss(); viewModel.replaceExerciseTaskId = member.id }) { Text("Replace Exercise", color = FLPrimary) }
                TextButton(onClick = {
                    onDismiss()
                    when (kind) {
                        ProgrammingOps.MemberRemoval.SUPERSET -> viewModel.ungroupRemovingMember(member.id)
                        ProgrammingOps.MemberRemoval.CIRCUIT_TO_SUPERSET -> viewModel.removeMemberConvertingToSuperset(member.id)
                        ProgrammingOps.MemberRemoval.LAST_INTERVAL_EXERCISE -> viewModel.removeBlockContaining(member.id)
                        ProgrammingOps.MemberRemoval.DIRECT -> viewModel.removeBlockMember(member.id)
                    }
                }) { Text(actionLabel, color = FLTheme.colors.danger) }
                TextButton(onClick = onDismiss) { Text("Cancel", color = FLTheme.colors.textSecondary) }
            }
        }
    )
}

@Composable
internal fun RolePill(label: String, color: Color) {
    Text(
        text = label, fontSize = 9.sp, fontWeight = FontWeight.ExtraBold, color = FLTheme.colors.onBrand,
        modifier = Modifier.clip(CircleShape).background(color).padding(horizontal = 7.dp, vertical = 3.dp)
    )
}

// MARK: - Select Interval Style (mock p10, PRD §12.3 / §33.3)

/**
 * "Select Interval Style": EMOM / HIIT / Tabata / AMRAP cards (title,
 * subtitle, educational description), single select, **Continue** in the
 * theme primary color. Used by the builder's Interval flow, Quick Start and
 * the timing editors' style change.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun IntervalModePickerSheet(onPick: (IntervalMode) -> Unit, onCancel: () -> Unit, initial: IntervalMode? = null) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var selected by remember { mutableStateOf(initial ?: IntervalMode.EMOM) }
    ModalBottomSheet(onDismissRequest = onCancel, sheetState = sheetState, containerColor = FLTheme.colors.surfaceElevated, contentColor = FLTheme.colors.textPrimary) {
        Column(
            modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Close, contentDescription = "Close", tint = FLTheme.colors.textPrimary,
                    modifier = Modifier.size(32.dp).clip(CircleShape).clickable(onClick = onCancel).padding(4.dp))
                Text("Select Interval Style", fontSize = 18.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
                Spacer(Modifier.width(32.dp))
            }
            Text(
                "Choose the interval format for your group of exercises.", fontSize = 13.sp, color = FLTheme.colors.textSecondary,
                textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth()
            )
            IntervalStyleInfo.all.forEach { info ->
                IntervalStyleCard(info, selected == info.mode) { selected = info.mode }
            }
            Spacer(Modifier.height(4.dp))
            Text(
                "Continue", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = FLTheme.colors.onBrand, textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(FLPrimary).clickable { onPick(selected) }.padding(vertical = 14.dp)
            )
        }
    }
}

@Composable
private fun IntervalStyleCard(info: IntervalStyleInfo, selected: Boolean, onClick: () -> Unit) {
    val accent = when (info.mode) {
        IntervalMode.EMOM -> BlueTheme
        IntervalMode.HIIT -> PurpleTheme
        IntervalMode.TABATA -> OrangeTheme
        IntervalMode.AMRAP -> PurpleTheme
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(if (selected) FLPrimary.copy(alpha = 0.08f) else FLTheme.colors.surface)
            .border(1.dp, if (selected) FLPrimary else FLTheme.colors.border, RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(Modifier.size(40.dp).clip(RoundedCornerShape(10.dp)).background(accent.copy(alpha = 0.14f)), contentAlignment = Alignment.Center) {
            Icon(info.icon, contentDescription = null, tint = accent, modifier = Modifier.size(22.dp))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(info.title, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = FLTheme.colors.textPrimary)
            Text(info.subtitle, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = FLTheme.colors.textPrimary)
            Text(info.description, fontSize = 12.sp, color = FLTheme.colors.textSecondary)
        }
        Icon(Icons.Filled.ChevronRight, contentDescription = null, tint = FLTheme.colors.textTertiary)
    }
}
