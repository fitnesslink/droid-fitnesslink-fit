package com.fitnesslink.fit.ui.session

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.NonSkippableComposable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fitnesslink.fit.model.IntervalMode
import com.fitnesslink.fit.model.IntervalPhase
import com.fitnesslink.fit.model.IntervalSideAssignment
import com.fitnesslink.fit.model.SideExecution
import com.fitnesslink.fit.model.effectiveSideExecution
import com.fitnesslink.fit.model.isUnilateralExecution
import com.fitnesslink.fit.session.IntervalRunner
import com.fitnesslink.fit.session.SessionPrescription
import com.fitnesslink.fit.ui.theme.FLPrimary
import com.fitnesslink.fit.ui.theme.OrangeTheme
import java.util.Locale

// theme-exempt: always-dark player. The interval panel sits on the Interactive video, dark in
// both modes as on iOS, so its white-on-dark palette is fixed.

/**
 * Interval (HIIT / Tabata / EMOM / AMRAP) work panel, in place of the exercise panel (port of iOS
 * `IntervalOverlayView`). Recoveries take the whole screen instead ([SessionCountdownStage]).
 *
 * Expanded: phase and chevron; the mode pill (and FINAL ROUND); the exercise; cycle / round; the target
 * of a rep or timed round; what is left of the block; the work clock, with LEFT SIDE and RIGHT SIDE
 * either side of it when the clock drives the sides; and the button that moves a rep-based round on
 * (EMOM Round Done, AMRAP Exercise Done). Collapsed: block, position, target and clock only.
 *
 * The runner drives the state machine; this view only renders. [tick] is read only to recompose with
 * the ticker; the parts below take the same runner every time, so they must not be skipped or their
 * numbers would freeze.
 */
@Composable
fun IntervalOverlayView(
    runner: IntervalRunner,
    tick: Int,
    /** "Right side" / "Left side" for the work interval on screen. */
    sideLabel: String?,
    phaseLabel: String?,
    isCollapsed: Boolean,
    onTogglePanel: () -> Unit,
    onInfo: () -> Unit,
    /** The ⋯ exercise menu; null when it would be empty. */
    menu: (@Composable () -> Unit)?,
    onChanged: () -> Unit
) {
    @Suppress("UNUSED_VARIABLE") val t = tick
    val isAmrap = runner.intervalMode == IntervalMode.AMRAP
    val exercise = runner.currentExercise
    // Only a clock-driven exercise names both sides: with reps, the user decides when to change.
    val isClockDriven = runner.intervalMode == IntervalMode.HIIT || runner.intervalMode == IntervalMode.TABATA || exercise?.usesDuration == true
    val side = sideLabel.takeIf { runner.phase == IntervalPhase.WORK && isClockDriven }
    Column(
        Modifier.fillMaxWidth().sessionPanel().animateContentSize().padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        when {
            !isCollapsed -> Expanded(runner, side, phaseLabel, isAmrap, onTogglePanel, onInfo, menu)
            else -> {
                PanelChevron(isCollapsed = true, onTogglePanel)
                if (isAmrap) AmrapCollapsed(runner) else Collapsed(runner, side)
            }
        }
        DoneControl(runner, onChanged)
    }
}

@Composable
@NonSkippableComposable
private fun Expanded(runner: IntervalRunner, side: String?, phaseLabel: String?, isAmrap: Boolean, onTogglePanel: () -> Unit, onInfo: () -> Unit, menu: (@Composable () -> Unit)?) {
    val exercise = runner.currentExercise
    PanelPhaseRow(phaseLabel, onTogglePanel)
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SessionPill(runner.intervalMode.displayName.uppercase(Locale.US))
            if (runner.isFinalRound && runner.phase == IntervalPhase.WORK && !isAmrap) SessionPill("FINAL ROUND", isFilled = false)
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FitText(exercise?.name ?: "", Color.White, 22.sp, FontWeight.Bold, Modifier.weight(1f), maxLines = 2, minScale = 0.75f)
            if (exercise?.movementId != null) SessionInfoButton(onInfo)
        }
        if (isAmrap) TargetText(runner)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PositionText(runner, Modifier.weight(1f, fill = false))
                if (isAmrap) PassDots(runner)
            }
            menu?.invoke()
        }
        if (runner.emomPlan != null) TargetText(runner)
        if (!isAmrap) BlockProgress(runner)
    }
    SessionDivider()
    WorkClock(runner, side, isCollapsed = false)
    if (isAmrap) BlockProgress(runner, showsTime = false)
}

@Composable
@NonSkippableComposable
private fun Collapsed(runner: IntervalRunner, side: String?) {
    BlockProgress(runner, alignment = Alignment.CenterHorizontally)
    PositionText(runner)
    val target = if (runner.emomPlan != null && side == null) runner.currentExercise?.let { runner.targetText(it) } else null
    if (target == null) {
        WorkClock(runner, side, isCollapsed = true)
        return
    }
    SessionDivider()
    Row(verticalAlignment = Alignment.CenterVertically) {
        FitText(target, OrangeTheme, 22.sp, FontWeight.ExtraBold, Modifier.weight(1f), maxLines = 2, textAlign = TextAlign.Center)
        Box(Modifier.width(1.dp).height(52.dp).background(Color.White.copy(alpha = 0.3f)))
        Box(Modifier.weight(1f)) { WorkClock(runner, null, isCollapsed = true) }
    }
}

@Composable
@NonSkippableComposable
private fun AmrapCollapsed(runner: IntervalRunner) {
    PositionText(runner)
    TargetText(runner)
    SessionDivider()
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        WorkLabel(runner)
        Box(Modifier.width(1.dp).height(36.dp).background(Color.White.copy(alpha = 0.35f)))
        Countdown(runner, 46)
        Text("TIME\nREMAINING", color = Color.White.copy(alpha = 0.85f), fontSize = 11.sp, lineHeight = 14.sp, fontWeight = FontWeight.Bold)
    }
    BlockProgress(runner, showsTime = false)
}

/** "Complete 15 Reps" / "20 Seconds / Side". */
@Composable
@NonSkippableComposable
private fun TargetText(runner: IntervalRunner) {
    val exercise = runner.currentExercise ?: return
    val target = runner.targetText(exercise) ?: return
    FitText(if (exercise.usesDuration) target else "Complete $target", OrangeTheme, 20.sp, FontWeight.ExtraBold, minScale = 0.8f)
}

@Composable
@NonSkippableComposable
private fun PositionText(runner: IntervalRunner, modifier: Modifier = Modifier) = FitText(runner.positionText, Color.White, 15.sp, FontWeight.SemiBold, modifier, minScale = 0.8f, style = TabularFigures)

/** This round's exercises: filled once confirmed. */
@Composable
@NonSkippableComposable
private fun PassDots(runner: IntervalRunner) {
    Row(Modifier.clearAndSetSemantics { }, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        runner.amrapPassStates.forEachIndexed { i, done ->
            Box(Modifier.size(8.dp).clip(CircleShape).background(if (done == true) FLPrimary else Color.White.copy(alpha = if (i == runner.currentExerciseIndex) 0.9f else 0.3f)))
        }
    }
}

// MARK: - Work clock

@Composable
@NonSkippableComposable
private fun WorkClock(runner: IntervalRunner, side: String?, isCollapsed: Boolean) {
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (side != null) SidePill("LEFT SIDE", isActive = side == "Left side", Modifier.weight(1f))
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                WorkLabel(runner)
                // Leaves the side pills room for their words on small phones.
                Countdown(runner, if (side != null) 44 else if (isCollapsed) 46 else 58)
            }
            if (side != null) SidePill("RIGHT SIDE", isActive = side == "Right side", Modifier.weight(1f))
        }
        if (!isCollapsed) clockCaption(runner, side != null)?.let { Text(it, color = Color.White.copy(alpha = 0.9f), fontSize = 13.sp, lineHeight = 17.sp, fontWeight = FontWeight.SemiBold) }
    }
}

/** Under the clock: how long the interval is. An EMOM says it in the target already. */
private fun clockCaption(runner: IntervalRunner, showsSides: Boolean): String? {
    if (runner.intervalMode == IntervalMode.AMRAP) return "TIME REMAINING"
    if (runner.emomPlan != null || runner.phase != IntervalPhase.WORK) return null
    val length = SessionPrescription.seconds(runner.plan.workSeconds)
    val execution = runner.currentExercise?.effectiveSideExecution(runner.intervalMode) ?: SideExecution.WITHIN_INTERVAL
    if (!showsSides || execution != SideExecution.WITHIN_INTERVAL) return length
    val (right, left) = IntervalSideAssignment.midpointSplit(runner.plan.workSeconds)
    return if (right == left) "$length TOTAL (${right}s per side)" else "$length TOTAL"
}

@Composable
@NonSkippableComposable
private fun WorkLabel(runner: IntervalRunner) =
    Text(if (runner.phase == IntervalPhase.PREPARE) "GET READY" else "WORK", color = OrangeTheme, fontSize = 16.sp, lineHeight = 19.sp, fontWeight = FontWeight.ExtraBold)

@Composable
@NonSkippableComposable
private fun Countdown(runner: IntervalRunner, size: Int) =
    Text(sessionClock(runner.secondsRemaining), color = Color.White, fontSize = size.sp, lineHeight = (size * 1.1f).sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, softWrap = false, style = TabularFigures)

@Composable
private fun SidePill(text: String, isActive: Boolean, modifier: Modifier) {
    val spoken = text.lowercase(Locale.US).replaceFirstChar { it.uppercase(Locale.US) } + if (isActive) ", now" else ""
    Box(
        modifier.height(36.dp).clip(CircleShape).background(if (isActive) OrangeTheme else Color.White.copy(alpha = 0.12f))
            .border(1.dp, if (isActive) Color.Transparent else Color.White.copy(alpha = 0.35f), CircleShape).padding(horizontal = 6.dp).clearAndSetSemantics { contentDescription = spoken },
        contentAlignment = Alignment.Center
    ) { FitText(text, if (isActive) Color.Black else Color.White.copy(alpha = 0.65f), 12.sp, FontWeight.ExtraBold) }
}

// MARK: - Done

@Composable
@NonSkippableComposable
private fun DoneControl(runner: IntervalRunner, onChanged: () -> Unit) {
    if (runner.intervalMode == IntervalMode.AMRAP && runner.phase == IntervalPhase.WORK) {
        val bothSides = runner.currentExercise?.isUnilateralExecution == true
        DoneButton("Exercise Done", if (bothSides) "Finished both sides? Tap to continue." else "Finished your reps? Tap to continue.") { runner.confirmAmrapExercise(); onChanged() }
    } else if (runner.canConfirmEmomRound) {
        // Rep targets only: the rest of the interval becomes REST. Time targets complete on their own.
        DoneButton("Round Done", "Finished your reps? Tap to rest.") { runner.markEmomRoundDone(); onChanged() }
    }
}

@Composable
private fun DoneButton(title: String, helper: String, onClick: () -> Unit) {
    Column(
        modifier = Modifier.padding(top = 2.dp).widthIn(min = 240.dp).height(54.dp).clip(CircleShape).background(FLPrimary).clickable(role = Role.Button) { onClick() }.padding(horizontal = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = Color.White, modifier = Modifier.size(20.dp))
            Text(title, color = Color.White, fontSize = 18.sp, lineHeight = 22.sp, fontWeight = FontWeight.Bold)
        }
        Text(helper, color = Color.White.copy(alpha = 0.9f), fontSize = 12.sp, lineHeight = 15.sp, fontWeight = FontWeight.Medium)
    }
}
