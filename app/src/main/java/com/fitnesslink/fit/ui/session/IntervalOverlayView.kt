package com.fitnesslink.fit.ui.session

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fitnesslink.fit.model.EmomMath
import com.fitnesslink.fit.model.IntervalMath
import com.fitnesslink.fit.model.IntervalMode
import com.fitnesslink.fit.model.IntervalPhase
import com.fitnesslink.fit.model.RestType
import com.fitnesslink.fit.model.TargetBasis
import com.fitnesslink.fit.model.WorkoutTask
import com.fitnesslink.fit.model.effectiveTargetBasis
import com.fitnesslink.fit.model.isUnilateralExecution
import com.fitnesslink.fit.session.IntervalRunner
import com.fitnesslink.fit.ui.theme.BlueTheme
import com.fitnesslink.fit.ui.theme.FLPrimary
import com.fitnesslink.fit.ui.theme.OrangeTheme
import java.util.Locale

// theme-exempt: always-dark player. The interval strip sits on the Interactive video, dark in
// both modes as on iOS, so its white-on-dark palette is fixed.

/**
 * Interval (HIIT / Tabata / EMOM / AMRAP) panel (port of iOS `IntervalOverlayView`): mode chip and
 * phase badge, the block's remaining time over a thin bar, the exercise or rest beside the big phase
 * countdown with the round counter under it, and the button that moves a rep-based block on (EMOM
 * Round Done, AMRAP Exercise Done). A timed exercise worked one side at a time has LEFT SIDE and RIGHT
 * SIDE either side of the timer. The runner drives the state machine; this view only renders. [tick]
 * is read only to recompose with the ticker; the parts below take the same runner every time, so they
 * must not be skipped or their numbers would freeze.
 */
@Composable
fun IntervalOverlayView(
    runner: IntervalRunner,
    tick: Int,
    sideLabel: String?,
    phaseLabel: String?,
    isCollapsed: Boolean,
    onTogglePanel: () -> Unit,
    onChanged: () -> Unit
) {
    @Suppress("UNUSED_VARIABLE") val t = tick
    val mode = runner.intervalMode
    val phaseStyle = phaseStyle(runner)
    val isWork = runner.phase == IntervalPhase.WORK
    // Only a clock-driven exercise names both sides: with reps, the user decides when to change.
    val exercise = runner.currentExercise
    val showsSides = isWork && sideLabel != null && exercise != null && (mode == IntervalMode.HIIT || mode == IntervalMode.TABATA || exercise.usesDuration)
    Column(
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Color.Black.copy(alpha = 0.5f)).animateContentSize().padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (!isCollapsed && phaseLabel != null) {
            Text(phaseLabel, color = Color.White.copy(alpha = 0.75f), fontSize = 11.sp, fontWeight = FontWeight.Black, letterSpacing = 1.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Text(mode.displayName.uppercase(Locale.US), color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Black, maxLines = 1,
                modifier = Modifier.clip(CircleShape).background(Color.White.copy(alpha = 0.18f)).padding(horizontal = 10.dp, vertical = 4.dp))
            val badge = Modifier.clip(CircleShape).let { m -> if (phaseStyle.outlined) m.border(1.5.dp, phaseStyle.color, CircleShape) else m.background(phaseStyle.color) }
            Text(phaseStyle.text, color = if (phaseStyle.outlined) phaseStyle.color else Color.White, fontSize = 12.sp, fontWeight = FontWeight.Black, letterSpacing = 1.5.sp, maxLines = 1,
                modifier = badge.padding(horizontal = 12.dp, vertical = 4.dp))
            Text(if (!isCollapsed && isWork && runner.isFinalRound && mode != IntervalMode.AMRAP) "FINAL ROUND" else "",
                color = OrangeTheme, fontSize = 12.sp, fontWeight = FontWeight.Black, letterSpacing = 1.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            if (isWork) PanelChevron(isCollapsed, onTogglePanel)
        }
        if (!isCollapsed) BlockProgress(runner)
        when {
            showsSides -> Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxWidth()) {
                if (!isCollapsed) PhaseBody(runner)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SideText("LEFT SIDE", isActive = sideLabel == "Left side", Modifier.weight(1f))
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        BigCountdown(runner, isCollapsed)
                        RoundIndicator(runner)
                    }
                    SideText("RIGHT SIDE", isActive = sideLabel == "Right side", Modifier.weight(1f))
                }
            }
            isCollapsed -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(Modifier.weight(1f)) { RoundIndicator(runner) }
                BigCountdown(runner, isCollapsed = true)
            }
            else -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) { PhaseBody(runner) }
                if (runner.emomPlan != null) Box(Modifier.width(1.dp).height(64.dp).background(Color.White.copy(alpha = 0.25f)))
                Column(horizontalAlignment = Alignment.End) {
                    BigCountdown(runner, isCollapsed = false)
                    RoundIndicator(runner)
                }
            }
        }
        Controls(runner, onChanged)
    }
}

@Composable
@NonSkippableComposable
private fun BlockProgress(runner: IntervalRunner) {
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Text("${IntervalMath.formatTime(runner.blockRemainingSeconds)} remaining", color = Color.White.copy(alpha = 0.85f), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        val total = maxOf(1, runner.blockTotalSeconds)
        val done = (total - runner.blockRemainingSeconds).coerceIn(0, total)
        Box(Modifier.fillMaxWidth().height(4.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.18f))) {
            Box(Modifier.fillMaxWidth(done.toFloat() / total).fillMaxHeight().clip(CircleShape).background(OrangeTheme))
        }
    }
}

@Composable
private fun SideText(text: String, isActive: Boolean, modifier: Modifier) {
    Text(text, color = if (isActive) OrangeTheme else Color.White.copy(alpha = 0.5f), fontSize = 13.sp, fontWeight = FontWeight.Black, textAlign = TextAlign.Center,
        modifier = modifier.semantics { contentDescription = if (isActive) "$text, now" else text })
}

/** m:ss for the current phase; tabular figures keep it from shifting as it counts. */
@Composable
@NonSkippableComposable
private fun BigCountdown(runner: IntervalRunner, isCollapsed: Boolean) {
    val s = maxOf(0, runner.secondsRemaining)
    Text(String.format(Locale.US, "%d:%02d", s / 60, s % 60), color = Color.White, maxLines = 1, softWrap = false,
        style = TextStyle(fontSize = if (isCollapsed) 40.sp else 60.sp, fontWeight = FontWeight.Black, fontFeatureSettings = "tnum"))
}

private data class PhaseStyle(val text: String, val color: Color, val outlined: Boolean)

/** WORK orange · REST gray (blue in EMOM) · ACTIVE RECOVERY orange outline · FINAL RECOVERY, REST BETWEEN CYCLES and GET READY blue. */
private fun phaseStyle(runner: IntervalRunner): PhaseStyle = when (runner.phase) {
    IntervalPhase.PREPARE -> PhaseStyle("GET READY", BlueTheme, false)
    IntervalPhase.WORK -> PhaseStyle("WORK", OrangeTheme, false)
    IntervalPhase.REST -> when {
        runner.emomPlan != null -> PhaseStyle("REST", BlueTheme, false)
        runner.isFinalRecovery -> PhaseStyle("FINAL RECOVERY", BlueTheme, false)
        runner.leadTask?.restType == RestType.ACTIVE_RECOVERY -> PhaseStyle("ACTIVE RECOVERY", OrangeTheme, true)
        else -> PhaseStyle("REST", Color.Gray, false)
    }
    IntervalPhase.BETWEEN_SETS_REST -> PhaseStyle("REST BETWEEN CYCLES", BlueTheme, false)
    IntervalPhase.DONE -> PhaseStyle("DONE", Color.Gray, false)
}

@Composable
@NonSkippableComposable
private fun RoundIndicator(runner: IntervalRunner) {
    val emom = runner.emomPlan
    if (emom != null) {
        // "ROUND 2 / 20"; REST adds "CYCLE 1 / 10" above it when several exercises rotate. No cycle on WORK.
        val round = runner.currentRound.coerceIn(1, emom.totalRounds)
        Column(horizontalAlignment = Alignment.End) {
            if (runner.phase == IntervalPhase.REST && emom.exerciseCount > 1) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("CYCLE", color = BlueTheme, fontSize = 13.sp, fontWeight = FontWeight.Black)
                    Text("${emom.cycle(round)} / ${emom.cycles}", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Black)
                }
            }
            Text("ROUND $round / ${emom.totalRounds}", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Black, maxLines = 1)
        }
        return
    }
    val cycle = if (runner.setsTotal > 1) "CYCLE ${maxOf(1, runner.currentSet)} OF ${runner.setsTotal} · " else ""
    val text = when {
        runner.intervalMode == IntervalMode.AMRAP -> "${cycle}ROUNDS COMPLETED: ${runner.roundsCompleted}"
        runner.roundsTotal > 0 -> "${cycle}ROUND ${maxOf(1, runner.currentRound)} OF ${runner.roundsTotal}"
        else -> return
    }
    Text(text, color = Color.White.copy(alpha = 0.85f), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
}

/** The current exercise during work and the lead-in, the rest prompt during a recovery. */
@Composable
@NonSkippableComposable
private fun PhaseBody(runner: IntervalRunner) {
    val lead = runner.leadTask
    val isEmom = runner.emomPlan != null
    when (runner.phase) {
        IntervalPhase.REST -> {
            val name = lead?.restMovementName
            when {
                isEmom -> Text("REST", color = Color.White, fontSize = 38.sp, fontWeight = FontWeight.Black, maxLines = 1)
                runner.isFinalRecovery -> Text("Final Round Complete", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Black)
                lead?.restType == RestType.ACTIVE_RECOVERY && !name.isNullOrEmpty() -> Text(name.uppercase(Locale.US), color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 2)
                else -> Text("REST", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Black)
            }
        }
        IntervalPhase.BETWEEN_SETS_REST -> {
            Text("CYCLE ${maxOf(1, runner.currentSet)} COMPLETE", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Black, letterSpacing = 1.sp)
            Text("Rest, then start cycle ${runner.currentSet + 1} of ${runner.setsTotal}", color = Color.White.copy(alpha = 0.85f), fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 2)
        }
        else -> {
            val exercise = runner.currentExercise ?: return
            val isLeadIn = runner.phase == IntervalPhase.PREPARE
            if (isLeadIn) Text("FIRST UP", color = Color.White.copy(alpha = 0.7f), fontSize = 11.sp, fontWeight = FontWeight.Black, letterSpacing = 1.5.sp)
            Text(exercise.name.uppercase(Locale.US), color = Color.White, fontSize = if (isEmom) 20.sp else 17.sp, fontWeight = if (isEmom) FontWeight.Black else FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (isEmom) EmomMath.displayTarget(exercise)?.let { Text(it, color = Color.White.copy(alpha = 0.75f), fontSize = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 1) }
            // AMRAP's target; HIIT / Tabata work the whole interval.
            if (runner.intervalMode == IntervalMode.AMRAP) amrapTarget(exercise)?.let { Text(it, color = OrangeTheme, fontSize = 18.sp, fontWeight = FontWeight.Black) }
            val notes = (if (isEmom) lead?.coachNotes else lead?.instructions)?.trim()
            if (isLeadIn && !notes.isNullOrEmpty()) Text(notes, color = Color.White.copy(alpha = 0.85f), fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 3)
        }
    }
}

/** "Complete 10 Reps" / "Complete 10 Reps / Side". */
private fun amrapTarget(exercise: WorkoutTask): String? {
    val target = EmomMath.displayTarget(exercise) ?: return null
    val perSide = exercise.isUnilateralExecution && exercise.effectiveTargetBasis == TargetBasis.PER_SIDE
    return "Complete ${target.split(" ").joinToString(" ") { word -> word.replaceFirstChar { it.uppercase(Locale.US) } }}" + if (perSide) " / Side" else ""
}

@Composable
@NonSkippableComposable
private fun Controls(runner: IntervalRunner, onChanged: () -> Unit) {
    if (runner.intervalMode == IntervalMode.AMRAP && runner.phase == IntervalPhase.WORK) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            val bothSides = runner.currentExercise?.isUnilateralExecution == true
            DoneButton("Exercise Done", if (bothSides) "Finished both sides? Tap to continue." else "Finished your reps? Tap to continue.") { runner.confirmAmrapExercise(); onChanged() }
            // This round's exercises: filled once confirmed.
            val states = runner.amrapPassStates
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.clearAndSetSemantics { contentDescription = "Round ${runner.amrapPass}, exercise ${runner.currentExerciseIndex + 1} of ${states.size}" }) {
                states.forEachIndexed { i, done ->
                    Box(Modifier.size(8.dp).clip(CircleShape).background(if (done == true) FLPrimary else Color.White.copy(alpha = if (i == runner.currentExerciseIndex) 0.9f else 0.3f)))
                }
            }
        }
    } else if (runner.canConfirmEmomRound) {
        // Rep targets only: the rest of the interval becomes REST. Time targets complete on their own.
        DoneButton("Round Done", "Finished your reps? Tap to rest.") { runner.markEmomRoundDone(); onChanged() }
    }
}

@Composable
private fun DoneButton(title: String, helper: String, onClick: () -> Unit) {
    Column(
        modifier = Modifier.padding(top = 4.dp).fillMaxWidth().height(58.dp).clip(CircleShape).background(Color.White).clickable(role = Role.Button) { onClick() },
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = Color.Black, modifier = Modifier.size(20.dp))
            Text(title, color = Color.Black, fontSize = 19.sp, lineHeight = 23.sp, fontWeight = FontWeight.Black)
        }
        Text(helper, color = Color.Black.copy(alpha = 0.75f), fontSize = 12.sp, lineHeight = 15.sp, fontWeight = FontWeight.Medium)
    }
}
