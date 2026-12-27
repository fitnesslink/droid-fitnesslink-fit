package com.fitnesslink.fit.ui.session

import android.provider.Settings
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.ArrowForward
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.FastRewind
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SportsScore
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.VolumeOff
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fitnesslink.fit.media.MediaRef
import com.fitnesslink.fit.model.IntervalMode
import com.fitnesslink.fit.model.WorkoutTask
import com.fitnesslink.fit.session.BlockCompletionCopy
import com.fitnesslink.fit.session.SessionTransitionEngine.RestKind
import com.fitnesslink.fit.session.UpNextDescriptor
import com.fitnesslink.fit.ui.components.FLImageView
import com.fitnesslink.fit.ui.theme.BlueTheme
import com.fitnesslink.fit.ui.theme.FLPrimary
import com.fitnesslink.fit.ui.theme.OrangeTheme
import com.fitnesslink.fit.ui.theme.PurpleTheme
import com.fitnesslink.fit.ui.theme.FLTheme
import com.fitnesslink.fit.viewmodel.InteractiveSessionViewModel
import java.util.Locale
import kotlin.random.Random

// Shared chrome for the interactive session (ports of SessionTopBar / SessionTransportBar /
// SessionDockView / SessionInfoStrip pieces / WorkoutControlTopView / SessionCountdownRing /
// SessionNoteCard / SessionStructureTag / UpNextLabel).
//
// theme-exempt: always-dark player. Everything here draws on the Interactive video / rest image,
// which is dark in both modes (as on iOS), so its fixed white-on-black palette is intentional.
// The themed exceptions are the Material menus (they follow the app theme), Badge's default
// text colour (onBrand) and SessionNoteCard's `onLight` variant used by Playlist rows.

/** One audio channel exposed in the top bar's long-press menu. */
data class SessionAudioChannel(val id: String, val title: String, val isOn: Boolean, val toggle: () -> Unit)

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SessionTopBar(
    timerText: String,
    onPlaylist: (() -> Unit)?,
    isMuted: Boolean,
    onToggleMute: () -> Unit,
    audioChannels: List<SessionAudioChannel>,
    onVoiceSettings: () -> Unit,
    onEndWorkout: () -> Unit,
    onDiscard: () -> Unit,
    /** Share of the workout done, under the timer; null hides the bar (before work has started). */
    progressPercent: Int? = null,
    modifier: Modifier = Modifier
) {
    var channelMenu by remember { mutableStateOf(false) }
    var moreMenu by remember { mutableStateOf(false) }
    Row(modifier = modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        if (onPlaylist != null) {
            Row(
                modifier = Modifier.height(36.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.35f))
                    .clickable { onPlaylist() }.padding(horizontal = 11.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Icon(Icons.AutoMirrored.Filled.List, contentDescription = null, tint = Color.White, modifier = Modifier.size(14.dp))
                Text("Playlist", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            }
        }
        Spacer(Modifier.weight(1f))
        Column(
            modifier = Modifier.clip(RoundedCornerShape(20.dp)).background(Color.Black.copy(alpha = 0.35f)).padding(horizontal = 14.dp, vertical = 5.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text("WORKOUT", color = Color.White.copy(alpha = 0.7f), fontSize = 9.sp, fontWeight = FontWeight.Black, letterSpacing = 1.5.sp)
            Text(timerText, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, fontFamily = FontFamily.Monospace)
            if (progressPercent != null) {
                val percent = progressPercent.coerceIn(0, 100)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.padding(bottom = 2.dp).clearAndSetSemantics { contentDescription = "$percent percent complete" }) {
                    Box(Modifier.width(64.dp).height(4.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.25f))) {
                        Box(Modifier.fillMaxWidth(percent / 100f).height(4.dp).clip(CircleShape).background(FLPrimary))
                    }
                    Text("$percent%", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
        Spacer(Modifier.weight(1f))
        Box {
            Box(
                modifier = Modifier.size(36.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.35f))
                    .combinedClickable(onClick = onToggleMute, onLongClick = { channelMenu = true }),
                contentAlignment = Alignment.Center
            ) {
                Icon(if (isMuted) Icons.Filled.VolumeOff else Icons.Filled.VolumeUp, contentDescription = if (isMuted) "Unmute all audio" else "Mute all audio", tint = Color.White, modifier = Modifier.size(18.dp))
            }
            DropdownMenu(expanded = channelMenu, onDismissRequest = { channelMenu = false }) {
                audioChannels.forEach { channel ->
                    DropdownMenuItem(
                        text = { Text(channel.title) },
                        leadingIcon = { Icon(if (channel.isOn) Icons.Filled.CheckCircle else Icons.Filled.RadioButtonUnchecked, contentDescription = null, tint = if (channel.isOn) FLPrimary else Color.Gray) },
                        onClick = { channel.toggle(); channelMenu = false }
                    )
                }
            }
        }
        Spacer(Modifier.width(8.dp))
        Box {
            Box(
                modifier = Modifier.size(36.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.35f)).clickable { moreMenu = true },
                contentAlignment = Alignment.Center
            ) { Icon(Icons.Filled.MoreVert, contentDescription = "Session options", tint = Color.White, modifier = Modifier.size(18.dp)) }
            DropdownMenu(expanded = moreMenu, onDismissRequest = { moreMenu = false }) {
                DropdownMenuItem(
                    text = { Text("Voice Coaching Settings") },
                    leadingIcon = { Icon(Icons.Filled.GraphicEq, contentDescription = null) },
                    onClick = { moreMenu = false; onVoiceSettings() }
                )
                DropdownMenuItem(
                    text = { Text("End Workout") },
                    leadingIcon = { Icon(Icons.Filled.SportsScore, contentDescription = null) },
                    onClick = { moreMenu = false; onEndWorkout() }
                )
                DropdownMenuItem(
                    text = { Text("Discard Session", color = sessionDestructive) },
                    leadingIcon = { Icon(Icons.Filled.Delete, contentDescription = null, tint = sessionDestructive) },
                    onClick = { moreMenu = false; onDiscard() }
                )
            }
        }
    }
}

@Composable
fun PausedBadge(modifier: Modifier = Modifier) {
    Row(
        modifier = modifier.clip(CircleShape).background(FLPrimary.copy(alpha = 0.9f)).padding(horizontal = 14.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Icon(Icons.Filled.Pause, contentDescription = null, tint = Color.White, modifier = Modifier.size(12.dp))
        Text("PAUSED", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Black, letterSpacing = 2.sp)
    }
}

/**
 * Transport bar: three or four equal buttons that sit in the bottom stack and never move.
 *
 * - work: Previous · Pause · Skip · Next — Next finishes the set without logging it, Skip records it
 *   as not done (a menu, one entry per scope);
 * - preparation: Previous · Pause · Skip, with Start Now underneath;
 * - recovery: Previous · Pause · Skip Rest;
 * - AMRAP: Previous · Pause · Skip — Exercise Done in the panel moves on.
 *
 * Every button is neutral. Only Resume is filled, and only while the session is paused.
 */
@Composable
fun SessionTransportBar(viewModel: InteractiveSessionViewModel) {
    @Suppress("UNUSED_VARIABLE") val tick = viewModel.tick
    val isPaused = viewModel.isVideoPaused
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
        TransportButton("Previous", Icons.Filled.FastRewind, Modifier.weight(1f), enabled = viewModel.canGoPrevious) { viewModel.getPrevious() }
        TransportButton(if (isPaused) "Resume" else "Pause", if (isPaused) Icons.Filled.PlayArrow else Icons.Filled.Pause, Modifier.weight(1f),
            style = if (isPaused) TransportStyle.FILLED else TransportStyle.NEUTRAL) { viewModel.toggleVideoState() }
        val mode = viewModel.transportMode
        if (mode != InteractiveSessionViewModel.TransportMode.Resting) SkipMenu(viewModel, Modifier.weight(1f))
        when (mode) {
            InteractiveSessionViewModel.TransportMode.Resting -> {
                // Changing sides isn't a rest to skip.
                val isSwitching = viewModel.activeRestKind == RestKind.BETWEEN_SIDES
                TransportButton(if (isSwitching) "Start Now" else "Skip Rest", if (isSwitching) Icons.Filled.PlayArrow else Icons.Filled.FastForward,
                    Modifier.weight(1f), style = TransportStyle.OUTLINED) { viewModel.getNext() }
            }
            InteractiveSessionViewModel.TransportMode.SwitchingSides ->
                TransportButton("Switch Sides", Icons.Filled.SwapHoriz, Modifier.weight(1f), style = TransportStyle.OUTLINED) { viewModel.getNext() }
            InteractiveSessionViewModel.TransportMode.Interval -> TransportButton("Next", Icons.Filled.FastForward, Modifier.weight(1f)) { viewModel.getNext() }
            is InteractiveSessionViewModel.TransportMode.Working -> TransportButton("Next", Icons.Filled.FastForward, Modifier.weight(1f), detail = mode.detail) { viewModel.getNext() }
            InteractiveSessionViewModel.TransportMode.Preparing, InteractiveSessionViewModel.TransportMode.Amrap -> Unit
        }
    }
}

@Composable
private fun SkipMenu(viewModel: InteractiveSessionViewModel, modifier: Modifier) {
    @Suppress("UNUSED_VARIABLE") val tick = viewModel.tick
    var open by remember { mutableStateOf(false) }
    val actions = viewModel.skipActions
    Box(modifier) {
        TransportButton("Skip", Icons.Filled.SkipNext, Modifier.fillMaxWidth(), enabled = actions.isNotEmpty()) { open = true }
        DropdownMenu(expanded = open && actions.isNotEmpty(), onDismissRequest = { open = false }) {
            actions.forEach { action -> DropdownMenuItem(text = { Text(action.title) }, onClick = { open = false; viewModel.requestSkip(action) }) }
        }
    }
}

private enum class TransportStyle { NEUTRAL, FILLED, OUTLINED }

@Composable
private fun TransportButton(
    title: String, icon: ImageVector, modifier: Modifier, style: TransportStyle = TransportStyle.NEUTRAL,
    enabled: Boolean = true, detail: String? = null, onClick: () -> Unit
) {
    val shape = RoundedCornerShape(16.dp)
    val alpha = if (enabled) 1f else 0.4f
    Column(
        modifier = modifier.height(58.dp).clip(shape)
            .background(if (style == TransportStyle.FILLED) FLPrimary else Color.Black.copy(alpha = 0.5f * alpha))
            .then(if (style == TransportStyle.OUTLINED) Modifier.border(1.5.dp, FLPrimary, shape) else Modifier)
            .clickable(enabled = enabled, role = Role.Button) { onClick() },
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center
    ) {
        Icon(icon, contentDescription = null, tint = Color.White.copy(alpha = alpha), modifier = Modifier.size(if (detail == null) 20.dp else 18.dp))
        Text(title, color = Color.White.copy(alpha = alpha), fontSize = 12.sp, lineHeight = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        detail?.let { Text(it, color = Color.White.copy(alpha = 0.75f), fontSize = 10.sp, lineHeight = 12.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis) }
    }
}

/**
 * The one main action under the transport bar: Start Now while preparing, Log Set N while working.
 * During a recovery the transport bar's Skip Rest is the action, so there is nothing here; and when
 * both sides of a set are still to do, there is nothing to log yet.
 */
@Composable
fun SessionDockView(viewModel: InteractiveSessionViewModel) {
    @Suppress("UNUSED_VARIABLE") val tick = viewModel.tick
    when {
        viewModel.isPreparing -> DockCta("Start Now", Icons.Filled.PlayArrow) { viewModel.startWork() }
        viewModel.isRest || viewModel.showsSwitchSides -> Unit
        viewModel.workoutTask.isMovement -> {
            val logged = viewModel.currentSetIsLogged
            // Automatic phases move on by themselves, so there is nothing to continue to.
            val helper = if (logged || (viewModel.setTimerCountsDown && !viewModel.isGuidedSet)) null else "Finished? Log to continue."
            // The timer is at zero and the set isn't logged yet.
            val waiting = viewModel.isAwaitingSetConfirmation && !rememberReducedMotion()
            val pulse = if (waiting) {
                val transition = rememberInfiniteTransition(label = "waiting")
                transition.animateFloat(1f, 1.03f, infiniteRepeatable(tween(800), RepeatMode.Reverse), label = "waiting").value
            } else 1f
            DockCta(viewModel.logSetCTALabel, if (logged) Icons.Filled.CheckCircle else Icons.Filled.Edit, Modifier.scale(pulse), helper, muted = logged) { viewModel.showLogSheet = true }
        }
        // Filler tasks (warm-up notes, cool-down placeholders).
        else -> DockCta("Continue", Icons.Filled.ArrowForward, muted = true) { viewModel.getNext() }
    }
}

@Composable
private fun DockCta(label: String, icon: ImageVector, modifier: Modifier = Modifier, helper: String? = null, muted: Boolean = false, onClick: () -> Unit) {
    Column(
        modifier = modifier.fillMaxWidth().height(56.dp).clip(CircleShape).background(if (muted) Color.Black.copy(alpha = 0.5f) else FLPrimary)
            .clickable(role = Role.Button) { onClick() },
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(17.dp))
            Text(label, color = Color.White, fontSize = 17.sp, lineHeight = 21.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        helper?.let { Text(it, color = Color.White.copy(alpha = 0.9f), fontSize = 12.sp, lineHeight = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1) }
    }
}

/**
 * Sets of the round just finished that still need their numbers. Sits above the recovery controls;
 * the rest keeps counting while it is used.
 */
@Composable
fun PendingLogCard(pending: List<InteractiveSessionViewModel.ReviewLogTarget>, onClick: () -> Unit) {
    val first = pending.firstOrNull() ?: return
    val title = if (pending.size == 1) "Log Set ${first.setNumber}" else "Log Round ${first.setNumber}"
    val detail = if (pending.size == 1) first.task.name else "${pending.size} exercises awaiting logging"
    Row(
        modifier = Modifier.fillMaxWidth().height(56.dp).clip(RoundedCornerShape(18.dp)).background(FLPrimary).clickable(role = Role.Button) { onClick() }.padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Icon(Icons.Filled.Edit, contentDescription = null, tint = Color.White, modifier = Modifier.size(20.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = Color.White, fontSize = 16.sp, lineHeight = 20.sp, fontWeight = FontWeight.Bold)
            Text(detail, color = Color.White.copy(alpha = 0.85f), fontSize = 13.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Icon(Icons.Filled.ChevronRight, contentDescription = null, tint = Color.White, modifier = Modifier.size(20.dp))
    }
}

/** Collapses / opens the exercise panel. */
@Composable
fun PanelChevron(isCollapsed: Boolean, onClick: () -> Unit) {
    Box(Modifier.size(width = 48.dp, height = 32.dp).clip(CircleShape).clickable(role = Role.Button) { onClick() }, contentAlignment = Alignment.Center) {
        Icon(if (isCollapsed) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
            contentDescription = if (isCollapsed) "Show exercise details" else "Hide exercise details", tint = Color.White.copy(alpha = 0.9f), modifier = Modifier.size(24.dp))
    }
}

/**
 * End of an interval block (IM-08.13): what just finished, the chance to log it, and the way on. It
 * never moves on by itself, and shows no numbers — the workout summary has them.
 */
@Composable
fun IntervalCompletionView(completion: InteractiveSessionViewModel.BlockCompletion, onLogMetrics: () -> Unit, onContinue: () -> Unit) {
    val reducedMotion = rememberReducedMotion()
    val pop = remember { Animatable(if (reducedMotion) 1f else 0.5f) }
    LaunchedEffect(Unit) { pop.animateTo(1f, spring(dampingRatio = 0.55f, stiffness = Spring.StiffnessMediumLow)) }
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.72f)).pointerInput(Unit) { detectTapGestures { } }) {
        Column(Modifier.fillMaxSize().padding(horizontal = 28.dp).padding(bottom = 44.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Spacer(Modifier.weight(1f))
            Icon(if (completion.isSkipped) Icons.Filled.SkipNext else Icons.Filled.Bolt, contentDescription = null,
                tint = if (completion.isSkipped) Color.White.copy(alpha = 0.7f) else ConfettiGold,
                modifier = Modifier.size(if (completion.isSkipped) 60.dp else 96.dp).scale(pop.value))
            Text(BlockCompletionCopy.title(completion.mode, completion.isSkipped), color = Color.White, fontSize = 32.sp, lineHeight = 38.sp, fontWeight = FontWeight.Black, textAlign = TextAlign.Center, modifier = Modifier.semantics { heading() })
            Text(BlockCompletionCopy.subtitle(completion.mode, completion.isSkipped), color = Color.White.copy(alpha = 0.85f), fontSize = 17.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
            Spacer(Modifier.weight(1f))
            if (completion.performed.isNotEmpty()) {
                Row(
                    Modifier.fillMaxWidth().height(54.dp).clip(CircleShape).border(1.5.dp, Color.White.copy(alpha = 0.6f), CircleShape).clickable(role = Role.Button) { onLogMetrics() },
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center
                ) {
                    Icon(Icons.Filled.Edit, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Log Metrics", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                }
            }
            Box(Modifier.fillMaxWidth().height(56.dp).clip(CircleShape).background(FLPrimary).clickable(role = Role.Button) { onContinue() }, contentAlignment = Alignment.Center) {
                Text(if (completion.hasMore) "Continue Workout" else "Finish Workout", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
            }
        }
        if (!completion.isSkipped) ConfettiView(listOf(ConfettiGold, ConfettiGold.copy(alpha = 0.7f), Color.White))
    }
}

/** Celebration gold: the same in both modes. */
val ConfettiGold = Color(red = 1f, green = 0.78f, blue = 0.2f)

private class ConfettiPiece(random: Random) {
    val x = random.nextFloat()
    val drift = random.nextFloat() * 0.16f - 0.08f
    val speed = 0.32f + random.nextFloat() * 0.3f
    val size = 6f + random.nextFloat() * 6f
    val spin = (random.nextFloat() * 12f - 6f) * 57.3f
    val lag = random.nextFloat() * 0.6f
    val color = random.nextInt(60)
}

/**
 * One shower of confetti that falls, fades and stops. Never takes a touch, so whatever is underneath
 * stays usable, and shows nothing when animations are turned off on the device.
 */
@Composable
fun ConfettiView(colors: List<Color>, delaySeconds: Float = 0f, durationSeconds: Float = 3.5f) {
    if (rememberReducedMotion()) return
    val pieces = remember { List(90) { ConfettiPiece(Random.Default) } }
    var elapsed by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(Unit) {
        val start = withFrameNanos { it }
        while (elapsed < delaySeconds + durationSeconds) elapsed = (withFrameNanos { it } - start) / 1_000_000_000f
    }
    if (elapsed >= delaySeconds + durationSeconds) return
    Canvas(Modifier.fillMaxSize().clearAndSetSemantics { }) {
        val t = elapsed - delaySeconds
        if (t <= 0f) return@Canvas
        val fade = (durationSeconds - t).coerceIn(0f, 1f)
        val top = -20.dp.toPx()
        for (piece in pieces) {
            val age = t - piece.lag
            if (age <= 0f) continue
            val w = piece.size.dp.toPx()
            withTransform({
                translate((piece.x + piece.drift * age) * size.width, top + piece.speed * age * size.height)
                rotate(piece.spin * age, pivot = Offset.Zero)
            }) { drawRect(colors[piece.color % colors.size], topLeft = Offset(-w / 2, -w / 4), size = Size(w, w / 2), alpha = fade) }
        }
    }
}

/** "Remove animations" is on in the device's accessibility settings. */
@Composable
fun rememberReducedMotion(): Boolean {
    val context = LocalContext.current
    return remember { Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }
}

/** Group / interval badges for the current task (the phase itself is the separate "PHASE n — NAME" label). */
@Composable
fun WorkoutControlTopView(task: WorkoutTask, currentRound: Int) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        if (task.isSuperset || task.isCircuit) {
            val stored = task.advancedMovement.trim()
            // One line, never wrapped by character (FTNSSLNK-507): the structure badge
            // ellipsizes before the ROUND badge gives up any width.
            Badge(if (stored.isNotEmpty()) stored.uppercase(Locale.US) else if (task.isSuperset) "SUPERSET" else "CIRCUIT", if (task.isSuperset) PurpleTheme else OrangeTheme,
                modifier = Modifier.weight(1f, fill = false))
            Badge("ROUND $currentRound OF ${maxOf(task.rounds ?: task.totalRounds, 1)}", Color.White.copy(alpha = 0.18f))
        } else if (task.isInterval) {
            Badge(task.intervalMode?.let { "INTERVAL · ${it.displayName.uppercase(Locale.US)}" } ?: "INTERVAL", BlueTheme)
        }
    }
}

@Composable
fun Badge(text: String, color: Color, textColor: Color = FLTheme.colors.onBrand, modifier: Modifier = Modifier) {
    Text(
        text, color = textColor, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
        maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis,
        modifier = modifier.clip(RoundedCornerShape(5.dp)).background(color).padding(horizontal = 10.dp, vertical = 5.dp)
    )
}

/** Outlined (standard sets) or filled (block) structure capsule. */
@Composable
fun SessionStructureTag(text: String, fill: Color?) {
    val base = Modifier.clip(CircleShape)
    val styled = if (fill != null) base.background(fill) else base.border(1.dp, Color.White.copy(alpha = 0.6f), CircleShape)
    Text(text, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Black, letterSpacing = 1.5.sp, maxLines = 1,
        modifier = styled.padding(horizontal = 14.dp, vertical = 6.dp))
}

/**
 * Coach note, boxed. Renders nothing for a blank cue. `NOTES` everywhere (FTNSSLNK-506/508 — one
 * term for movement guidance). [onLight] is the Playlist row variant (FTNSSLNK-499): dark copy on a
 * faint brand tint instead of white on black.
 */
@Composable
fun SessionNoteCard(text: String?, label: String = "NOTES", maxLines: Int = 3, isBordered: Boolean = true, onLight: Boolean = false, modifier: Modifier = Modifier) {
    val trimmed = text?.trim() ?: return
    if (trimmed.isEmpty()) return
    val shape = RoundedCornerShape(12.dp)
    val fill = if (onLight) FLPrimary.copy(alpha = 0.08f) else Color.Black.copy(alpha = 0.45f)
    val boxed = if (isBordered) modifier.clip(shape).background(fill).border(1.dp, FLPrimary.copy(alpha = 0.45f), shape).padding(horizontal = 12.dp, vertical = 10.dp) else modifier
    Row(modifier = boxed, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Icon(Icons.Filled.Description, contentDescription = null, tint = FLPrimary, modifier = Modifier.size(16.dp))
        Box(Modifier.width(1.dp).height(28.dp).background(if (onLight) FLTheme.colors.textSecondary.copy(alpha = 0.3f) else Color.White.copy(alpha = 0.25f)))
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(label, color = FLPrimary, fontSize = 11.sp, fontWeight = FontWeight.Black, letterSpacing = 1.5.sp)
            Text(trimmed, color = if (onLight) FLTheme.colors.textPrimary else Color.White, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = maxLines, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Circular countdown; the arc derives from the same numbers as the digits. */
@Composable
fun SessionCountdownRing(secondsRemaining: Int, totalSeconds: Int, caption: String, tint: Color = FLPrimary, diameter: Dp = 168.dp, isClock: Boolean = false) {
    val fraction = if (totalSeconds > 0) (secondsRemaining.toFloat() / totalSeconds).coerceIn(0f, 1f) else 0f
    val s = maxOf(secondsRemaining, 0)
    // A rest reads as a clock ("00:45"); the short preparation count stays a bare number.
    val display = if (isClock) String.format(Locale.US, "%02d:%02d", s / 60, s % 60) else if (s < 60) "$s" else String.format(Locale.US, "%d:%02d", s / 60, s % 60)
    Box(modifier = Modifier.size(diameter), contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.size(diameter)) {
            drawCircle(Color.Black.copy(alpha = 0.35f))
            val stroke = 5.dp.toPx()
            drawCircle(Color.White.copy(alpha = 0.18f), radius = size.minDimension / 2 - stroke / 2, style = Stroke(stroke))
            val inset = stroke / 2 + 2.5.dp.toPx()
            drawArc(
                tint, startAngle = -90f, sweepAngle = 360f * fraction, useCenter = false,
                topLeft = Offset(inset, inset), size = Size(size.width - inset * 2, size.height - inset * 2),
                style = Stroke(stroke, cap = StrokeCap.Round)
            )
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(horizontal = 18.dp)) {
            Text(display, color = Color.White, fontSize = if (isClock) 46.sp else 56.sp, fontWeight = FontWeight.Black, maxLines = 1)
            Text(caption, color = Color.White.copy(alpha = 0.75f), fontSize = 11.sp, fontWeight = FontWeight.Black, letterSpacing = 2.sp, textAlign = TextAlign.Center, maxLines = 2)
        }
    }
}

/** Full-width thumbnail card inside an interval block while a countdown runs toward the next work phase. */
@Composable
fun UpNextCard(descriptor: UpNextDescriptor, onTap: () -> Unit) {
    val transition = rememberInfiniteTransition(label = "zoom")
    val scale by transition.animateFloat(1f, 1.12f, infiniteRepeatable(tween(12_000, easing = LinearEasing), RepeatMode.Reverse), label = "zoom")
    Row(
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Color.Black.copy(alpha = 0.55f)).clickable { onTap() }.padding(12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(Modifier.size(72.dp).clip(RoundedCornerShape(12.dp))) {
            FLImageView(ref = descriptor.mediaId?.let { MediaRef.MovementThumbnail(it) }, modifier = Modifier.size(72.dp).scale(scale))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text("UP NEXT", color = Color.White.copy(alpha = 0.65f), fontSize = 11.sp, fontWeight = FontWeight.Black, letterSpacing = 1.5.sp)
            Text(descriptor.title, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 2)
            descriptor.detail?.let { Text(it, color = Color.White.copy(alpha = 0.85f), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1) }
        }
        Icon(Icons.Filled.ArrowForward, contentDescription = null, tint = Color.White.copy(alpha = 0.6f), modifier = Modifier.size(14.dp))
    }
}

/** Set timer pill for the info strip meter row. */
@Composable
@Suppress("UNUSED_PARAMETER")
fun SetTimerLabel(text: String, countsDown: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        Icon(Icons.Filled.Timer, contentDescription = null, tint = Color.White, modifier = Modifier.size(15.dp))
        Text(text, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
    }
}

/** Structure colors shared with the editor / playlist: purple superset, orange circuit, blue interval. */
fun blockTint(kind: com.fitnesslink.fit.session.PreparationBlockSummary.Kind?): Color = when (kind) {
    com.fitnesslink.fit.session.PreparationBlockSummary.Kind.Superset -> PurpleTheme
    com.fitnesslink.fit.session.PreparationBlockSummary.Kind.Circuit -> OrangeTheme
    is com.fitnesslink.fit.session.PreparationBlockSummary.Kind.Interval -> BlueTheme
    null -> FLPrimary
}

fun intervalModeTint(mode: IntervalMode?): Color = BlueTheme
