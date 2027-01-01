package com.fitnesslink.fit.ui.session

import android.provider.Settings
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.material.icons.automirrored.filled.Assignment
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.ArrowForward
import androidx.compose.material.icons.filled.BarChart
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
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SportsScore
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.VolumeOff
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.times
import com.fitnesslink.fit.session.BlockCompletionCopy
import com.fitnesslink.fit.session.SessionTransitionEngine.RestKind
import com.fitnesslink.fit.ui.theme.FLPrimary
import com.fitnesslink.fit.ui.theme.FLTheme
import com.fitnesslink.fit.ui.theme.OrangeTheme
import com.fitnesslink.fit.viewmodel.InteractiveSessionViewModel
import java.util.Locale
import kotlin.random.Random

// Shared look and chrome of Interactive Mode (Final Visual Mockup Companion v1.0): translucent
// outlined panels over the exercise video, teal for the workout and its actions, orange for targets
// and block progress. Ports of iOS SessionStyle / SessionTopBar / SessionTransportBar /
// SessionDockView / PendingLogCard / SessionCountdownRing / IntervalCompletionView / SessionNoteCard.
//
// theme-exempt: always-dark player. Everything here draws on the Interactive video / rest image,
// which is dark in both modes (as on iOS), so its fixed white-on-black palette is intentional.
// The themed exceptions are the Material menus (they follow the app theme), Badge's default
// text colour (onBrand) and SessionNoteCard's `onLight` variant used by Playlist rows.

/** One audio channel exposed in the top bar's long-press menu. */
data class SessionAudioChannel(val id: String, val title: String, val isOn: Boolean, val toggle: () -> Unit)

internal val SessionPanelFill = Color(0xFF0A141A)
internal val SessionOutline = Color.White.copy(alpha = 0.32f)

/** `00:39` — every clock in the session reads the same way. */
internal fun sessionClock(seconds: Int): String = maxOf(seconds, 0).let { String.format(Locale.US, "%02d:%02d", it / 60, it % 60) }

/** Translucent panel with a hairline outline. */
internal fun Modifier.sessionPanel(radius: Dp = 20.dp, outline: Color = SessionOutline): Modifier = RoundedCornerShape(radius).let { shape ->
    clip(shape).background(SessionPanelFill.copy(alpha = 0.72f)).border(1.dp, outline, shape)
}

@Composable
internal fun SessionDivider(modifier: Modifier = Modifier) = Box(modifier.fillMaxWidth().height(1.dp).background(Color.White.copy(alpha = 0.25f)))

/** `HIIT`, `TABATA`… filled; `FINAL ROUND` outlined. */
@Composable
internal fun SessionPill(text: String, isFilled: Boolean = true) {
    Text(text, color = if (isFilled) Color.White else FLPrimary, fontSize = 12.sp, lineHeight = 15.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.sp, maxLines = 1, softWrap = false,
        modifier = Modifier.clip(CircleShape).background(if (isFilled) FLPrimary else Color.Transparent).border(1.5.dp, FLPrimary, CircleShape).padding(horizontal = 12.dp, vertical = 5.dp))
}

/** A rounded progress line: teal for the workout, orange for a block. */
@Composable
internal fun SessionProgressLine(fraction: Float, modifier: Modifier = Modifier, tint: Color = FLPrimary) {
    Box(modifier.fillMaxWidth().height(6.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.28f))) {
        Box(Modifier.fillMaxWidth(fraction.coerceIn(0f, 1f)).fillMaxHeight().clip(CircleShape).background(tint))
    }
}

/**
 * Text that shrinks (down to [minScale]) before it is cut off; with [prefersOneLine] it shrinks before it
 * takes its second line. Not for a running clock: it refits whenever
 * the words change.
 */
@Composable
internal fun FitText(
    text: String, color: Color, fontSize: TextUnit, fontWeight: FontWeight, modifier: Modifier = Modifier, maxLines: Int = 1, minScale: Float = 0.7f,
    prefersOneLine: Boolean = false, letterSpacing: TextUnit = 0.sp, textAlign: TextAlign? = null, style: TextStyle = LocalTextStyle.current
) {
    var scale by remember(text) { mutableFloatStateOf(1f) }
    var lines by remember(text) { mutableIntStateOf(if (prefersOneLine) 1 else maxLines) }
    Text(text, color = color, fontSize = fontSize * scale, lineHeight = fontSize * scale * 1.2f, fontWeight = fontWeight, letterSpacing = letterSpacing * scale, textAlign = textAlign,
        maxLines = lines, overflow = TextOverflow.Ellipsis, style = style, modifier = modifier,
        onTextLayout = {
            if (it.hasVisualOverflow) {
                if (scale > minScale) scale = maxOf(minScale, scale - 0.05f)
                else if (lines < maxLines) { lines = maxLines; scale = 1f }
            }
        })
}

/** Figures that keep their width while they count. */
internal val TabularFigures = TextStyle(fontFeatureSettings = "tnum")

/**
 * Playlist on the left, mute and ⋯ on the right, the workout's name over its running time between
 * them, and the share of the workout done as a full-width line underneath.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SessionTopBar(
    workoutName: String,
    timerText: String,
    onPlaylist: (() -> Unit)?,
    isMuted: Boolean,
    onToggleMute: () -> Unit,
    audioChannels: List<SessionAudioChannel>,
    onVoiceSettings: () -> Unit,
    onEndWorkout: () -> Unit,
    onDiscard: () -> Unit,
    modifier: Modifier = Modifier,
    /** 0–100; null hides the line (before the first exercise has started). */
    progressPercent: Int? = null
) {
    var channelMenu by remember { mutableStateOf(false) }
    var moreMenu by remember { mutableStateOf(false) }
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Row(verticalAlignment = Alignment.CenterVertically) {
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
                    ) { Icon(Icons.Filled.MoreHoriz, contentDescription = "Session options", tint = Color.White, modifier = Modifier.size(20.dp)) }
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
            val name = workoutName.ifBlank { "Workout" }
            Column(Modifier.padding(horizontal = 98.dp).clearAndSetSemantics { contentDescription = "$name, workout timer $timerText" }, horizontalAlignment = Alignment.CenterHorizontally) {
                Text(name, color = Color.White.copy(alpha = 0.85f), fontSize = 12.sp, lineHeight = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(timerText, color = Color.White, fontSize = 22.sp, lineHeight = 26.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false, style = TabularFigures)
            }
        }
        if (progressPercent != null) {
            val percent = progressPercent.coerceIn(0, 100)
            Row(Modifier.clearAndSetSemantics { contentDescription = "Workout $percent percent complete" }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SessionProgressLine(percent / 100f, Modifier.weight(1f))
                Text("$percent%", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold, style = TabularFigures)
            }
        }
    }
}

@Composable
fun PausedBadge(modifier: Modifier = Modifier) {
    Row(
        modifier = modifier.clip(CircleShape).background(SessionPanelFill.copy(alpha = 0.8f)).border(1.dp, SessionOutline, CircleShape).padding(horizontal = 18.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Icon(Icons.Filled.Pause, contentDescription = null, tint = FLPrimary, modifier = Modifier.size(18.dp))
        Text("PAUSED", color = FLPrimary, fontSize = 16.sp, lineHeight = 19.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 2.sp)
    }
}

/**
 * Transport bar: three or four equal buttons that sit in the bottom stack and never move.
 *
 * - work: Previous · Pause · Skip · Next — Next finishes the set without logging it, Skip records it
 *   as not done (a menu, one entry per scope);
 * - preparation: Previous · Pause · Skip, with Start Now underneath;
 * - recovery: Previous · Pause · Skip Rest (Next in an EMOM);
 * - AMRAP: Previous · Pause · Skip — Exercise Done in the panel moves on.
 *
 * Buttons are neutral and outlined. The way on (Next, Skip Rest, Switch Sides) has a teal outline;
 * only Resume is filled, and only while the session is paused.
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
        if (mode != InteractiveSessionViewModel.TransportMode.Resting && mode != InteractiveSessionViewModel.TransportMode.IntervalRest) SkipMenu(viewModel, Modifier.weight(1f))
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
            InteractiveSessionViewModel.TransportMode.IntervalRest ->
                TransportButton("Next", Icons.Filled.FastForward, Modifier.weight(1f), style = TransportStyle.OUTLINED) { viewModel.getNext() }
            is InteractiveSessionViewModel.TransportMode.Working ->
                TransportButton("Next", Icons.Filled.FastForward, Modifier.weight(1f), style = TransportStyle.OUTLINED, detail = mode.detail) { viewModel.getNext() }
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
    Column(
        modifier = modifier.height(62.dp).alpha(if (enabled) 1f else 0.4f).clip(shape)
            .background(if (style == TransportStyle.FILLED) FLPrimary else SessionPanelFill.copy(alpha = 0.72f))
            .background(if (style == TransportStyle.OUTLINED) FLPrimary.copy(alpha = 0.3f) else Color.Transparent)
            .border(if (style == TransportStyle.OUTLINED) 1.5.dp else 1.dp, if (style == TransportStyle.NEUTRAL) SessionOutline else FLPrimary, shape)
            .clickable(enabled = enabled, role = Role.Button) { onClick() },
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center
    ) {
        Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(if (detail == null) 26.dp else 22.dp))
        FitText(title, Color.White, 12.sp, FontWeight.SemiBold, Modifier.padding(horizontal = 3.dp), minScale = 0.75f)
        detail?.let { Text(it, color = Color.White.copy(alpha = 0.75f), fontSize = 10.sp, lineHeight = 12.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis) }
    }
}

/**
 * The one main action under the transport bar: Start Now while preparing, Log Set N while working.
 * During a recovery the transport bar's Skip Rest is the action, so there is nothing here. On the
 * first side of a set there is nothing to log yet: the button waits, dimmed.
 */
@Composable
fun SessionDockView(viewModel: InteractiveSessionViewModel) {
    @Suppress("UNUSED_VARIABLE") val tick = viewModel.tick
    when {
        viewModel.isPreparing -> DockCta("Start Now", Icons.Filled.PlayArrow) { viewModel.startWork() }
        viewModel.isRest -> Unit
        viewModel.showsSwitchSides -> DockCta(viewModel.logSetCTALabel, Icons.Filled.Edit, Modifier.alpha(0.8f), muted = true, enabled = false) {}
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
private fun DockCta(label: String, icon: ImageVector, modifier: Modifier = Modifier, helper: String? = null, muted: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) {
    Column(
        modifier = modifier.fillMaxWidth().height(60.dp).clip(CircleShape).background(if (muted) SessionPanelFill.copy(alpha = 0.72f) else FLPrimary)
            .border(1.dp, SessionOutline, CircleShape).clickable(enabled = enabled, role = Role.Button) { onClick() },
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(20.dp))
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
    Row(
        modifier = Modifier.fillMaxWidth().height(56.dp).sessionPanel(18.dp, outline = FLPrimary).background(FLPrimary.copy(alpha = 0.25f)).clickable(role = Role.Button) { onClick() }.padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Icon(if (pending.size == 1) Icons.Filled.Edit else Icons.AutoMirrored.Filled.Assignment, contentDescription = null, tint = FLPrimary, modifier = Modifier.size(22.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = Color.White, fontSize = 17.sp, lineHeight = 21.sp, fontWeight = FontWeight.Bold)
            Text(pending.joinToString(", ") { it.task.name }, color = Color.White.copy(alpha = 0.85f), fontSize = 13.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Icon(Icons.Filled.ChevronRight, contentDescription = null, tint = Color.White, modifier = Modifier.size(20.dp))
    }
}

/** `PHASE 2 — STRENGTH` with the collapse chevron; the first row of both the exercise and the interval panel. */
@Composable
internal fun PanelPhaseRow(phase: String?, onCollapse: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FitText(phase ?: "", Color.White.copy(alpha = 0.9f), 12.sp, FontWeight.Bold, Modifier.weight(1f), minScale = 0.8f, letterSpacing = 1.sp)
        PanelChevron(isCollapsed = false, onCollapse)
    }
}

/** Opens the movement-info sheet. */
@Composable
internal fun SessionInfoButton(onClick: () -> Unit) {
    Box(Modifier.size(32.dp).clip(CircleShape).clickable(role = Role.Button) { onClick() }, contentAlignment = Alignment.Center) {
        Icon(Icons.Outlined.Info, contentDescription = "Exercise information", tint = Color.White, modifier = Modifier.size(22.dp))
    }
}

/** Collapses / opens the exercise panel. */
@Composable
fun PanelChevron(isCollapsed: Boolean, onClick: () -> Unit) {
    Box(Modifier.size(width = 44.dp, height = 28.dp).clip(CircleShape).clickable(role = Role.Button) { onClick() }, contentAlignment = if (isCollapsed) Alignment.Center else Alignment.CenterEnd) {
        Icon(if (isCollapsed) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
            contentDescription = if (isCollapsed) "Show exercise details" else "Hide exercise details", tint = Color.White, modifier = Modifier.size(26.dp))
    }
}

/**
 * End of an interval block (IM-08.13): what just finished, the chance to log it, and the way on. It
 * never moves on by itself, and shows no numbers — the workout summary has them.
 */
@Composable
fun IntervalCompletionView(completion: InteractiveSessionViewModel.BlockCompletion, modifier: Modifier = Modifier, onLogMetrics: () -> Unit, onContinue: () -> Unit) {
    val skipped = completion.isSkipped
    val accent = if (skipped) Color.White.copy(alpha = 0.4f) else FLPrimary
    val badge = 128.dp
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        // The badge straddles the card's top edge; the space above it is for its glow.
        Box(Modifier.verticalScroll(rememberScrollState()).padding(start = 8.dp, end = 8.dp, top = 24.dp, bottom = 4.dp), contentAlignment = Alignment.TopCenter) {
            Column(
                Modifier.padding(top = badge / 2).fillMaxWidth().sessionPanel(26.dp, outline = if (skipped) SessionOutline else FLPrimary.copy(alpha = 0.7f))
                    .padding(start = 20.dp, end = 20.dp, top = badge / 2 + 18.dp, bottom = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    buildAnnotatedString {
                        withStyle(SpanStyle(color = if (skipped) Color.White else FLPrimary)) { append(completion.mode.displayName) }
                        append(BlockCompletionCopy.title(completion.mode, skipped).removePrefix(completion.mode.displayName))
                    },
                    color = Color.White, fontSize = 32.sp, lineHeight = 38.sp, fontWeight = FontWeight.ExtraBold, fontStyle = if (skipped) FontStyle.Normal else FontStyle.Italic,
                    textAlign = TextAlign.Center, modifier = Modifier.semantics { heading() }
                )
                Text(BlockCompletionCopy.subtitle(completion.mode, skipped), color = Color.White, fontSize = 17.sp, lineHeight = 22.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center)
                Box(Modifier.padding(vertical = 6.dp).size(width = 64.dp, height = 3.dp).clip(CircleShape).background(accent))
                if (completion.performed.isNotEmpty()) {
                    Text("Would you like to log your performance metrics?", color = Color.White.copy(alpha = 0.9f), fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center)
                    CompletionButton("Log Metrics", Icons.Filled.BarChart, Modifier.padding(top = 4.dp).height(54.dp).clip(CircleShape).border(1.5.dp, Color.White.copy(alpha = 0.6f), CircleShape), onLogMetrics)
                }
                CompletionButton(if (completion.hasMore) "Continue Workout" else "Finish Workout", if (completion.hasMore) Icons.Filled.PlayArrow else Icons.Filled.SportsScore,
                    Modifier.height(58.dp).clip(CircleShape).background(FLPrimary), onContinue)
            }
            CompletionBadge(skipped, badge, accent)
        }
    }
}

@Composable
private fun CompletionButton(title: String, icon: ImageVector, modifier: Modifier, onClick: () -> Unit) {
    Row(modifier.fillMaxWidth().clickable(role = Role.Button) { onClick() }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
        Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(22.dp))
        Text(title, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
    }
}

/** A gold bolt in a glowing teal ring; a skipped block gets a plain grey one. */
@Composable
private fun CompletionBadge(skipped: Boolean, size: Dp, accent: Color) {
    val reducedMotion = rememberReducedMotion()
    val pop = remember { Animatable(if (reducedMotion) 1f else 0.5f) }
    LaunchedEffect(Unit) { pop.animateTo(1f, spring(dampingRatio = 0.55f, stiffness = Spring.StiffnessMediumLow)) }
    Box(
        Modifier.size(size).scale(pop.value)
            .drawBehind {
                if (skipped) return@drawBehind
                val radius = this.size.minDimension / 2 * 1.4f
                drawCircle(Brush.radialGradient(0.65f to accent.copy(alpha = 0.6f), 1f to Color.Transparent, center = center, radius = radius), radius = radius)
            }
            .clip(CircleShape).background(SessionPanelFill).border(5.dp, accent, CircleShape),
        contentAlignment = Alignment.Center
    ) {
        if (skipped) Icon(Icons.Filled.SkipNext, contentDescription = null, tint = Color.White.copy(alpha = 0.7f), modifier = Modifier.size(52.dp))
        else Icon(Icons.Filled.Bolt, contentDescription = null, tint = ConfettiGold, modifier = Modifier.size(92.dp).graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen).drawWithContent {
            drawContent()
            drawRect(Brush.verticalGradient(listOf(Color(0xFFFFE073), ConfettiGold, OrangeTheme)), blendMode = BlendMode.SrcAtop)
        })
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

@Composable
fun Badge(text: String, color: Color, textColor: Color = FLTheme.colors.onBrand, modifier: Modifier = Modifier) {
    Text(
        text, color = textColor, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
        maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis,
        modifier = modifier.clip(RoundedCornerShape(5.dp)).background(color).padding(horizontal = 10.dp, vertical = 5.dp)
    )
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
            Text(label, color = FLPrimary, fontSize = 11.sp, lineHeight = 14.sp, fontWeight = FontWeight.Black, letterSpacing = 1.5.sp)
            Text(trimmed, color = if (onLight) FLTheme.colors.textPrimary else Color.White, fontSize = 13.sp, lineHeight = 17.sp, fontWeight = FontWeight.Medium, maxLines = maxLines, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Circular countdown for the preparation and recovery screens; the arc derives from the same numbers as the digits. */
@Composable
fun SessionCountdownRing(secondsRemaining: Int, totalSeconds: Int, caption: String, diameter: Dp) {
    val fraction = if (totalSeconds > 0) (secondsRemaining.toFloat() / totalSeconds).coerceIn(0f, 1f) else 0f
    val strokeWidth = maxOf(diameter * 0.045f, 5.dp)
    val spoken = "${maxOf(secondsRemaining, 0)} seconds, ${caption.lowercase(Locale.US)}"
    Box(Modifier.size(diameter).clearAndSetSemantics { contentDescription = spoken }, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val stroke = strokeWidth.toPx()
            val radius = (size.minDimension - stroke) / 2
            drawCircle(Color.Black.copy(alpha = 0.5f))
            drawCircle(Color.White.copy(alpha = 0.25f), radius = radius, style = Stroke(stroke))
            if (fraction > 0f) drawArc(FLPrimary, startAngle = -90f, sweepAngle = 360f * fraction, useCenter = false,
                topLeft = Offset(stroke / 2, stroke / 2), size = Size(radius * 2, radius * 2), style = Stroke(stroke, cap = StrokeCap.Round))
        }
        // Sized from the ring, so it always fits inside it.
        val (digits, label) = with(LocalDensity.current) { (diameter * 0.27f).toSp() to maxOf(diameter * 0.06f, 9.dp).toSp() }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(sessionClock(secondsRemaining), color = Color.White, fontSize = digits, lineHeight = digits * 1.15f, fontWeight = FontWeight.ExtraBold, maxLines = 1, softWrap = false, style = TabularFigures)
            Text(caption, color = Color.White.copy(alpha = 0.9f), fontSize = label, lineHeight = label * 1.2f, fontWeight = FontWeight.Bold, letterSpacing = 0.5.sp, maxLines = 1, softWrap = false)
        }
    }
}
