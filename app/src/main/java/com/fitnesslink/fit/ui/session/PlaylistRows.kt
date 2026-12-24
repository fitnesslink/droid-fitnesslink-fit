package com.fitnesslink.fit.ui.session

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckBox
import androidx.compose.material.icons.filled.CheckBoxOutlineBlank
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.PriorityHigh
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fitnesslink.fit.media.MediaRef
import com.fitnesslink.fit.model.IntervalMath
import com.fitnesslink.fit.model.IntervalMetrics
import com.fitnesslink.fit.model.IntervalMode
import com.fitnesslink.fit.model.RestType
import com.fitnesslink.fit.model.TaskRow
import com.fitnesslink.fit.model.WorkoutTask
import com.fitnesslink.fit.session.ActiveWorkoutSession
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.fitnesslink.fit.session.EmomPlaylist
import com.fitnesslink.fit.session.ExerciseState
import com.fitnesslink.fit.session.IntervalOccurrences
import com.fitnesslink.fit.session.MovementHistoryStore
import com.fitnesslink.fit.session.PlaylistGuidance
import com.fitnesslink.fit.workouts.programming.ProgrammingSummary
import com.fitnesslink.fit.session.SetState
import com.fitnesslink.fit.ui.components.FLImageView
import com.fitnesslink.fit.ui.theme.BlueTheme
import com.fitnesslink.fit.ui.theme.FLPrimary
import com.fitnesslink.fit.ui.theme.FLTheme
import com.fitnesslink.fit.ui.theme.OrangeTheme
import com.fitnesslink.fit.ui.theme.PurpleTheme
import com.fitnesslink.fit.viewmodel.PlaylistEditRequest
import com.fitnesslink.fit.viewmodel.PlaylistViewModel
import com.fitnesslink.fit.viewmodel.SessionWorkoutEditor
import java.util.Locale

// Playlist rows (ports of PlaylistWorkoutMovementView / PlaylistSetStatusRow /
// AdvancedPlaylistMovementsView / WorkoutRestView).

/**
 * One exercise card (Master Workout PRD §25.4, Unilateral Exercise PRD UE-07): Exercise Information
 * at the far left beside the thumbnail (tap = fullscreen video), the badge + wrapping name beside the
 * thumbnail, the square completion checkbox in the upper-right corner, the prescription under the
 * name, the logical set circles beneath with the circled ⋯ (Replace Exercise / Add Exercise After
 * [Block] / Remove Exercise) to their right, then the logging helper, previous performance and
 * expandable Instructions. Reused for individual exercises, superset / circuit members and intervals.
 */
@Composable
fun PlaylistMovementRow(
    task: WorkoutTask,
    viewModel: PlaylistViewModel,
    isGrouped: Boolean = false,
    onPlayVideo: (WorkoutTask) -> Unit,
    onInfo: (WorkoutTask) -> Unit,
    /** EMOM member (PRD §6): target line + at most ONE logging circle, like a single-set exercise. */
    isEmomMember: Boolean = false,
    /** Tabata / HIIT member: pure timed work — the line shows its work intervals instead ("4 work intervals"). */
    timedIntervalLine: String? = null,
    /** Interval block mode for a member: the side-execution line (UE-07). */
    blockMode: IntervalMode? = null
) {
    @Suppress("UNUSED_VARIABLE") val tick = viewModel.tick
    val historyVersion by MovementHistoryStore.version.collectAsState()
    val isCompleted = viewModel.isCompleted(task.id)
    val allStates = viewModel.setStates(task.id)
    val states = if (isEmomMember) EmomPlaylist.circleStates(allStates) else allStates
    val exerciseState = viewModel.exerciseState(task.id)
    val loggedCount = viewModel.actualSetLogs[task.id]?.size ?: 0
    val previous = remember(task.id, task.movementId, loggedCount, historyVersion) {
        MovementHistoryStore.previousWeight(task.movementId, task.name, ActiveWorkoutSession.sessionId)
    }
    val unit = if (task.groupId.isEmpty()) "Set" else "Round"
    var menu by remember { mutableStateOf(false) }
    val hasVideo = task.effectiveMovementVideoId != null
    val badges = viewModel.badges
    val badge = when (task.id) {
        badges.currentTaskId -> "CURRENT EXERCISE"
        badges.upNextTaskId -> "UP NEXT"
        else -> null
    }
    val summary = when {
        isEmomMember -> com.fitnesslink.fit.model.EmomMath.targetText(task)
        timedIntervalLine != null -> timedIntervalLine
        // UE-07: grouped children read per round ("10 reps per side per round").
        isGrouped -> ProgrammingSummary.groupMemberPerRound(task)
        else -> ProgrammingSummary.exercise(task)
    }
    // UE-07: interval members show their side execution in context.
    val sideLine = if (isEmomMember) null else ProgrammingSummary.intervalSideLine(task, blockMode ?: task.intervalMode)
    // PL-09: one rest line — rest between sets for an individual exercise only (block rests live on the block header).
    val restLine = if (isGrouped) null else ProgrammingSummary.restBetweenSets(task.restSeconds)
    val canReplace = SessionWorkoutEditor.canSwap(task) && PlaylistGuidance.canReplace(viewModel.activity(task.id))
    // Never render a ⋯ with nothing behind it (FTNSSLNK-515).
    val showsMenu = viewModel.onEditRequest != null && task.isMovement

    @Composable
    fun EditMenu() {
        if (!showsMenu) return
        Box {
            Box(
                Modifier.size(36.dp).clip(CircleShape).clickable { menu = true }
                    .semantics { contentDescription = "Options for ${task.name}" },
                contentAlignment = Alignment.Center
            ) {
                Box(Modifier.size(26.dp).border(1.5.dp, FLTheme.colors.textTertiary, CircleShape), contentAlignment = Alignment.Center) {
                    Icon(Icons.Filled.MoreHoriz, contentDescription = null, tint = FLTheme.colors.textTertiary, modifier = Modifier.size(18.dp))
                }
            }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                if (canReplace) DropdownMenuItem(text = { Text("Replace Exercise") }, onClick = { menu = false; viewModel.requestEdit(PlaylistEditRequest.Swap(task.id)) })
                if (isGrouped) {
                    DropdownMenuItem(text = { Text("Add Exercise After Block") }, onClick = { menu = false; viewModel.requestEdit(PlaylistEditRequest.Add(viewModel.blockAnchorTaskId(task.id))) })
                } else {
                    DropdownMenuItem(text = { Text("Add Exercise After") }, onClick = { menu = false; viewModel.requestEdit(PlaylistEditRequest.Add(task.id)) })
                }
                if (SessionWorkoutEditor.canRemove(task)) DropdownMenuItem(text = { Text("Remove Exercise", color = sessionDestructive) }, onClick = { menu = false; viewModel.requestEdit(PlaylistEditRequest.Remove(task.id)) })
            }
        }
    }

    // Card per exercise (FTNSSLNK-499): surface on the page background, with a hairline that keeps
    // it crisp on a superset / circuit / interval block's accent wash. The current exercise gets a brand outline.
    val cardShape = RoundedCornerShape(12.dp)
    val outline = if (badge == "CURRENT EXERCISE") FLPrimary.copy(alpha = 0.6f) else FLTheme.colors.textPrimary.copy(alpha = 0.06f)
    Row(
        Modifier.fillMaxWidth().clip(cardShape).background(FLTheme.colors.surface).border(1.dp, outline, cardShape)
            .padding(vertical = 10.dp, horizontal = 10.dp),
        verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Exercise Information, far left (UE-07). Keeps its column without a catalog movement so cards align.
        Box(Modifier.padding(top = 13.dp).size(24.dp), contentAlignment = Alignment.Center) {
            if (task.movementId != null) {
                Icon(Icons.Outlined.Info, contentDescription = "Exercise Information", tint = FLPrimary,
                    modifier = Modifier.size(24.dp).clip(CircleShape).clickable { onInfo(task) })
            }
        }
        Box(Modifier.size(50.dp).clip(RoundedCornerShape(8.dp)).clickable(enabled = hasVideo) { onPlayVideo(task) }, contentAlignment = Alignment.Center) {
            FLImageView(ref = (task.movementThumbnailId ?: task.movementImageId)?.let { MediaRef.MovementThumbnail(it) }, modifier = Modifier.size(50.dp))
            if (hasVideo) Icon(Icons.Filled.PlayCircle, contentDescription = "Play video", tint = Color.White.copy(alpha = 0.95f), modifier = Modifier.size(22.dp)) // theme-exempt: over media
        }
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(Modifier.weight(1f).clickable { viewModel.openLogSheet(task.id) }, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    badge?.let { label ->
                        Text(label, color = if (label == "UP NEXT") FLPrimary else FLTheme.colors.onBrand, fontSize = 10.sp, fontWeight = FontWeight.Black,
                            modifier = Modifier.padding(bottom = 4.dp).clip(CircleShape)
                                .background(if (label == "UP NEXT") FLPrimary.copy(alpha = 0.12f) else FLPrimary)
                                .padding(horizontal = 7.dp, vertical = 3.dp))
                    }
                    Text(task.name, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = FLTheme.colors.textPrimary,
                        textDecoration = if (isCompleted) TextDecoration.LineThrough else null)
                    if (summary.isNotEmpty()) Text(summary, fontSize = 13.sp, color = FLTheme.colors.textSecondary)
                    sideLine?.let { Text(it, fontSize = 13.sp, color = FLTheme.colors.textSecondary) }
                    restLine?.let { Text(it, fontSize = 12.sp, color = FLTheme.colors.textSecondary) }
                }
                // Square completion checkbox, upper-right corner (UE-07).
                Icon(
                    if (isCompleted) Icons.Filled.CheckBox else Icons.Filled.CheckBoxOutlineBlank, contentDescription = if (isCompleted) "Completed" else "Mark completed",
                    tint = if (isCompleted) FLPrimary else FLTheme.colors.textTertiary, modifier = Modifier.size(28.dp).clickable { viewModel.toggleCompleted(task.id) }
                )
            }
            if (states.isNotEmpty()) {
                // One ring per logical set; the circled ⋯ sits to the right of the indicators (UE-07).
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) {
                        PlaylistSetStatusRow(states, exerciseState, unit, partial = ActiveWorkoutSession.partialSetIndices(task.id)) { viewModel.openLogSheet(task.id, it) }
                    }
                    EditMenu()
                }
                val latest = viewModel.latestLoggedSetLine(task.id, unit)
                if (latest != null) Text(latest, fontSize = 13.sp, color = FLTheme.colors.textSecondary, modifier = Modifier.padding(top = 6.dp))
                else if (viewModel.showsLoggingHelper(task.id)) Text(PlaylistGuidance.LOGGING_HELPER, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = FLPrimary, modifier = Modifier.padding(top = 6.dp))
            } else if (showsMenu) {
                Row { Spacer(Modifier.weight(1f)); EditMenu() }
            }
            SetBreakdown(task)
            previous?.let { Text(it.previousLine, fontSize = 12.sp, fontWeight = FontWeight.Medium, color = FLPrimary, modifier = Modifier.padding(top = 4.dp)) }
            InstructionsDisclosure(task.instructions, Modifier.padding(top = 6.dp))
        }
    }
}

/** PL-08: programmed Instructions, collapsed to one tappable line until expanded. Hidden when blank. */
@Composable
fun InstructionsDisclosure(text: String?, modifier: Modifier = Modifier) {
    val trimmed = text?.trim().orEmpty()
    if (trimmed.isEmpty()) return
    var expanded by remember { mutableStateOf(false) }
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.clickable { expanded = !expanded }.padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Instructions", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = FLPrimary)
            Icon(if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, contentDescription = if (expanded) "Hide instructions" else "Show instructions", tint = FLPrimary, modifier = Modifier.size(16.dp))
        }
        if (expanded) Text(trimmed, fontSize = 13.sp, color = FLTheme.colors.textPrimary)
    }
}

/** Per-set breakdown ("Set 1  12 reps  122 lbs") for individually-edited sets. */
@Composable
private fun SetBreakdown(task: WorkoutTask) {
    if (!task.hasPerSetBreakdown) return
    var expanded by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(if (expanded) "Hide ${if (task.groupId.isEmpty()) "set" else "round"} details" else "Show ${if (task.groupId.isEmpty()) "set" else "round"} details", fontSize = 12.sp, color = FLPrimary, modifier = Modifier.clickable { expanded = !expanded })
        if (expanded) task.setConfigs.sortedBy { it.setNumber }.forEach { c ->
            val work = c.durationSeconds?.takeIf { it > 0 }?.let { WorkoutTask.humanizeDuration(it) } ?: "${c.reps} reps"
            val load = c.weightKg?.takeIf { it > 0 }?.let { "  ${com.fitnesslink.fit.model.WeightUnit.displayString(fromLbs = it)}" } ?: ""
            Text("${if (task.groupId.isEmpty()) "Set" else "Round"} ${c.setNumber}  $work$load", fontSize = 12.sp, color = FLTheme.colors.textSecondary)
        }
    }
}

/**
 * One ring per set / round (FTNSSLNK-444): filled check once done, the next set carries a `+` with a
 * pulsing halo, Skipped / Incomplete tag once the exercise resolves that way, and long lists
 * collapse to "3 of 8 ✓".
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PlaylistSetStatusRow(
    states: List<SetState>, exerciseState: ExerciseState, unit: String = "Set",
    /** 0-based sets with one sequential side completed (UE-07): drawn half-filled until the other side is done. */
    partial: Set<Int> = emptySet(),
    glyphLimit: Int = 12, onTapSet: ((Int) -> Unit)? = null
) {
    val transition = rememberInfiniteTransition(label = "halo")
    val pulse by transition.animateFloat(1f, 1.2f, infiniteRepeatable(tween(1100), RepeatMode.Reverse), label = "halo")
    val nextIndex = states.indexOfFirst { it == SetState.UPCOMING || it == SetState.ACTIVE }.takeIf { it >= 0 }
    val ringSize = if (onTapSet == null) 20.dp else 32.dp
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 10.dp, bottom = 2.dp)) {
        if (states.size <= glyphLimit) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(if (onTapSet == null) 4.dp else 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                states.forEachIndexed { index, state ->
                    val isNext = index == nextIndex && onTapSet != null
                    val color = if (isNext) FLPrimary else stateColor(state, FLTheme.colors.textTertiary)
                    val filled = state == SetState.COMPLETED
                    val half = partial.contains(index) && !filled
                    Box(
                        Modifier.size(ringSize).clickable(enabled = onTapSet != null) { onTapSet?.invoke(index + 1) }
                            .then(if (half) Modifier.semantics { contentDescription = "$unit ${index + 1} one side completed" } else Modifier),
                        contentAlignment = Alignment.Center
                    ) {
                        if (isNext) Box(Modifier.size(ringSize).scale(pulse).clip(CircleShape).border(4.dp, FLPrimary.copy(alpha = 0.25f), CircleShape))
                        Box(
                            Modifier.size(ringSize).clip(CircleShape).background(if (filled) color else Color.Transparent)
                                // Left half filled: one sequential side done (UE-07).
                                .then(if (half) Modifier.drawBehind { drawRect(FLPrimary, size = size.copy(width = size.width / 2f)) } else Modifier)
                                .border(1.5.dp, if (half) FLPrimary else color, CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            val icon = if (half) null else when (state) {
                                SetState.UPCOMING -> if (isNext) Icons.Filled.Add else null
                                SetState.ACTIVE -> if (isNext) Icons.Filled.Add else Icons.Filled.PlayArrow
                                SetState.COMPLETED -> Icons.Filled.Check
                                SetState.SKIPPED -> Icons.Filled.Block
                                SetState.INCOMPLETE -> Icons.Filled.PriorityHigh
                            }
                            icon?.let { Icon(it, contentDescription = "$unit ${index + 1} ${state.rawValue}", tint = if (filled) FLTheme.colors.onBrand else color, modifier = Modifier.size(ringSize * 0.5f)) }
                        }
                    }
                }
            }
        } else {
            val done = states.count { it == SetState.COMPLETED }
            Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = if (done == states.size) FLPrimary else FLTheme.colors.textSecondary, modifier = Modifier.size(14.dp))
            Text("$done of ${states.size}", fontSize = 11.sp, color = if (done == states.size) FLPrimary else FLTheme.colors.textSecondary)
        }
        when (exerciseState) {
            ExerciseState.SKIPPED -> Tag("SKIPPED")
            ExerciseState.INCOMPLETE -> Tag("INCOMPLETE")
            else -> Unit
        }
    }
}

private fun stateColor(state: SetState, upcoming: Color): Color = when (state) {
    SetState.UPCOMING -> upcoming
    SetState.ACTIVE, SetState.COMPLETED -> FLPrimary
    SetState.SKIPPED, SetState.INCOMPLETE -> OrangeTheme
}

@Composable
private fun Tag(text: String) {
    Text(text, color = FLTheme.colors.onBrand, fontSize = 10.sp, fontWeight = FontWeight.Black, modifier = Modifier.clip(CircleShape).background(OrangeTheme).padding(horizontal = 6.dp, vertical = 2.dp))
}

/**
 * Standalone rest row. Unilateral Exercise PRD UE-07: a passive rest is the compact static row —
 * stopwatch, "Rest", duration; no photo, no countdown. Active recovery keeps naming its exercise.
 */
@Composable
fun PlaylistRestRow(task: WorkoutTask, tint: Color = FLPrimary) {
    if (task.restType != RestType.ACTIVE_RECOVERY) {
        val shape = RoundedCornerShape(10.dp)
        Row(
            Modifier.fillMaxWidth().clip(shape).background(tint.copy(alpha = 0.10f)).border(1.dp, tint.copy(alpha = 0.25f), shape)
                .semantics(mergeDescendants = true) {}.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(Icons.Filled.Timer, contentDescription = null, tint = tint, modifier = Modifier.size(16.dp))
            Text("Rest", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = FLTheme.colors.textPrimary)
            Spacer(Modifier.weight(1f))
            Text(if (task.restSeconds > 0) ProgrammingSummary.duration(task.restSeconds) else task.rest, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = tint)
        }
        return
    }
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp, horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Icon(Icons.Filled.Timer, contentDescription = null, tint = tint, modifier = Modifier.size(18.dp))
        Text(if (task.restType == RestType.ACTIVE_RECOVERY) "Active Recovery${task.restMovementName?.let { " · $it" } ?: ""}" else "Rest", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = FLTheme.colors.textPrimary)
        Spacer(Modifier.weight(1f))
        Text(formatSeconds(task.restSeconds), fontSize = 13.sp, color = FLTheme.colors.textSecondary)
    }
}

/** Superset / circuit / interval container with badges, rounds, member rest chips, round-rest chip, interval metrics grid and RECOVERY row. */
@Composable
fun PlaylistGroupContainer(row: TaskRow, viewModel: PlaylistViewModel, onPlayVideo: (WorkoutTask) -> Unit, onInfo: (WorkoutTask) -> Unit) {
    val isInterval = (row.task?.isInterval ?: false) || row.isInterval
    val movementCount = (if (row.task?.isMovement == true) 1 else 0) + row.advancedTasks.count { it.isMovement }
    val flaggedSuperset = (row.task?.isSuperset ?: false) || row.isSuperset
    val flaggedCircuit = (row.task?.isCircuit ?: false) || row.isCircuit
    val isSuperset = !isInterval && (flaggedSuperset || (!flaggedCircuit && movementCount == 2))
    val isCircuit = !isInterval && (flaggedCircuit || (!flaggedSuperset && movementCount >= 3))
    val badgeColor = when { isSuperset -> PurpleTheme; isCircuit -> OrangeTheme; isInterval -> BlueTheme; else -> FLPrimary }
    val badgeText = when { isInterval -> "INTERVAL"; row.advanced.isNotEmpty() -> row.advanced.uppercase(Locale.US); isSuperset -> "SUPERSET"; isCircuit -> "CIRCUIT"; else -> "" }
    val blockSubtitle = if (isSuperset || isCircuit) ProgrammingSummary.blockSubtitle(row) else ""
    val blockDescription = ProgrammingSummary.blockDescription(row)
    val lastMovementId = row.advancedTasks.lastOrNull { it.isMovement }?.id ?: row.task?.takeIf { it.isMovement }?.id
    fun display(t: WorkoutTask) = if (isInterval) t.copy(isInterval = true) else t
    val blockMode = if (isInterval) row.intervalMode ?: row.task?.intervalMode else null
    // A group-level Rest Between Exercises is summarised once in the header (UE-07), so per-member
    // chips only remain for legacy groups that program rest member by member.
    val memberChips = (isSuperset || isCircuit) && (row.task?.exerciseRestSeconds ?: 0) == 0
    val isEmom = isInterval && com.fitnesslink.fit.model.EmomMath.plan(row.copy(isInterval = true, intervalMode = row.intervalMode ?: row.task?.intervalMode)) != null

    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(badgeColor.copy(alpha = 0.07f)).border(1.dp, badgeColor.copy(alpha = 0.22f), RoundedCornerShape(10.dp))) {
        Box(Modifier.width(4.dp).fillMaxHeight().background(badgeColor))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val metrics = if (isInterval) IntervalMetrics.from(row) else null
            if (metrics != null) {
                IntervalMetricsGrid(metrics, badgeColor, Modifier.padding(horizontal = 10.dp).padding(top = 10.dp))
            } else {
                Row(Modifier.padding(horizontal = 10.dp).padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (badgeText.isNotEmpty()) Badge(badgeText, badgeColor)
                    if (blockSubtitle.isNotEmpty()) Text(blockSubtitle, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = FLTheme.colors.textSecondary)
                }
                // UE-07 group rest summary: Rest Between Exercises as its own duration.
                if (isSuperset || isCircuit) ProgrammingSummary.blockExerciseRest(row)?.let {
                    Text(it, fontSize = 12.sp, color = FLTheme.colors.textSecondary, modifier = Modifier.padding(horizontal = 10.dp))
                }
            }
            blockDescription?.let { Text(it, fontSize = 12.sp, color = FLTheme.colors.textSecondary, modifier = Modifier.padding(horizontal = 10.dp)) }
            Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                val lead = row.task
                // Tabata / HIIT: each member's share of the work intervals, from the same sequencer the runner plays.
                val timedLines: Map<String, String> = remember(row) { timedIntervalLines(row) }
                if (lead != null && lead.isMovement) {
                    PlaylistMovementRow(display(lead), viewModel, isGrouped = true, onPlayVideo, onInfo, isEmomMember = isEmom, timedIntervalLine = timedLines[lead.id], blockMode = blockMode)
                    MemberRestChip(lead, memberChips, lastMovementId)
                }
                row.advancedTasks.forEach { task ->
                    if (task.isMovement) {
                        PlaylistMovementRow(display(task), viewModel, isGrouped = true, onPlayVideo, onInfo, isEmomMember = isEmom, timedIntervalLine = timedLines[task.id], blockMode = blockMode)
                        MemberRestChip(task, memberChips, lastMovementId)
                    } else if (task.isRest) PlaylistRestRow(task, badgeColor)
                }
                if (isInterval && !isEmom && lead != null && lead.restType == RestType.ACTIVE_RECOVERY && lead.restMovementId != null) {
                    Row(Modifier.padding(vertical = 8.dp, horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Spacer(Modifier.width(22.dp))
                        FLImageView(ref = lead.restMovementThumbnailId?.let { MediaRef.MovementThumbnail(it) }, modifier = Modifier.size(50.dp).clip(RoundedCornerShape(8.dp)))
                        Text("RECOVERY", color = FLTheme.colors.onBrand, fontSize = 9.sp, fontWeight = FontWeight.Black, modifier = Modifier.clip(CircleShape).background(OrangeTheme).padding(horizontal = 6.dp, vertical = 2.dp))
                        Text(lead.restMovementName ?: "Recovery", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = FLTheme.colors.textPrimary)
                    }
                }
            }
        }
    }
}

@Composable
private fun MemberRestChip(task: WorkoutTask, isGroup: Boolean, lastMovementId: String?) {
    if (!isGroup || task.restSeconds <= 0 || task.id == lastMovementId) return
    Row(Modifier.padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Spacer(Modifier.width(22.dp))
        Row(Modifier.clip(RoundedCornerShape(5.dp)).background(FLTheme.colors.textSecondary).padding(horizontal = 8.dp, vertical = 3.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Icon(Icons.Filled.Timer, contentDescription = null, tint = FLTheme.colors.surface, modifier = Modifier.size(10.dp))
            Text("${ProgrammingSummary.duration(task.restSeconds)} rest", color = FLTheme.colors.surface, fontSize = 12.sp)
        }
    }
}

/** Work / Rest / Rounds / Sets / Total tiles from the same math the runner uses. EMOM: the shared header (PRD §6). */
@Composable
fun IntervalMetricsGrid(metrics: IntervalMetrics, accent: Color, modifier: Modifier = Modifier) {
    if (metrics.emom != null) { com.fitnesslink.fit.ui.workout.EmomMetricsHeader(metrics, accent, modifier); return }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Filled.Timer, contentDescription = null, tint = accent, modifier = Modifier.size(14.dp))
            Badge(metrics.badgeText, accent)
            metrics.recoveryMovementName?.let { Badge("Recovery · $it", FLTheme.colors.textSecondary, textColor = FLTheme.colors.surface) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            metrics.tiles.forEach { tile ->
                Column(Modifier.weight(1f).clip(RoundedCornerShape(8.dp)).background(FLTheme.colors.background).padding(vertical = 6.dp, horizontal = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(tile.value, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = FLTheme.colors.textPrimary, maxLines = 1)
                    Text(tile.label, fontSize = 9.sp, color = FLTheme.colors.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

/** "4 work intervals" per Tabata / HIIT member (sequence occurrences × cycles); empty for other blocks. */
internal fun timedIntervalLines(row: TaskRow): Map<String, String> {
    val lead = row.task ?: return emptyMap()
    val mode = row.intervalMode ?: lead.intervalMode
    if (mode != IntervalMode.TABATA && mode != IntervalMode.HIIT) return emptyMap()
    val members = (listOf(lead) + row.advancedTasks).filter { it.isMovement }
    val plan = IntervalMath.plan(lead, rowTotalRounds = row.totalRounds, mode = mode)
    val occ = IntervalOccurrences.occurrences(members.size, plan.roundsPerSet, plan.sets)
    return members.mapIndexed { k, m ->
        val n = occ.getOrElse(k) { 0 }
        m.id to "$n work ${if (n == 1) "interval" else "intervals"}"
    }.toMap()
}

internal fun formatSeconds(s: Int): String = String.format(Locale.US, "%d:%02d", s / 60, s % 60)
