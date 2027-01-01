package com.fitnesslink.fit.ui.session

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.NonSkippableComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fitnesslink.fit.model.IntervalMode
import com.fitnesslink.fit.model.IntervalPhase
import com.fitnesslink.fit.model.RestType
import com.fitnesslink.fit.model.TargetBasis
import com.fitnesslink.fit.model.effectiveTargetBasis
import com.fitnesslink.fit.model.isUnilateralExecution
import com.fitnesslink.fit.session.IntervalRunner
import com.fitnesslink.fit.session.PreparationBlockSummary
import com.fitnesslink.fit.session.SessionRestHeadline
import com.fitnesslink.fit.session.SessionTransitionEngine.RestKind
import com.fitnesslink.fit.ui.theme.FLPrimary
import com.fitnesslink.fit.ui.theme.OrangeTheme
import com.fitnesslink.fit.viewmodel.InteractiveSessionViewModel
import java.util.Locale

// theme-exempt: always-dark player. The rest / preparation screens draw on the Interactive
// video, dark in both modes as on iOS, so their white-on-dark palette is fixed.

/**
 * What fills the screen between the header and the bottom controls while a preparation or a recovery
 * counts down (port of iOS `SessionCountdownStage`): the headline, the ring and, before an interval
 * block, how the block is built.
 *
 * The exercise itself is named in [SessionUpNextPanel], above the transport bar. Everything shrinks,
 * then scrolls, on a small screen.
 */
@Composable
fun SessionCountdownStage(viewModel: InteractiveSessionViewModel, modifier: Modifier = Modifier) {
    val block = if (viewModel.isPreparing) viewModel.preparationBlock?.takeIf { it.isInterval } else null
    // Interval block being prepared: every exercise, not just the first.
    var showsAllMembers by remember(block?.title) { mutableStateOf(false) }
    val toggleMembers = { showsAllMembers = !showsAllMembers }
    val sizes = listOf(210.dp, 170.dp, 132.dp, 100.dp, 84.dp)
    SubcomposeLayout(modifier) { constraints ->
        val free = Constraints(minWidth = constraints.maxWidth, maxWidth = constraints.maxWidth)
        val fitting = sizes.firstNotNullOfOrNull { size ->
            subcompose(size) { StageContent(viewModel, size, showsAllMembers, toggleMembers) }.first().measure(free).takeIf {
                // The two large rings only where they leave some air around them.
                it.height + (if (size > 140.dp) 16.dp.roundToPx() else 0) <= constraints.maxHeight
            }
        } ?: subcompose("scrolling") {
            if (block != null) CompactIntervalPreparation(viewModel, block, showsAllMembers, toggleMembers)
            else Box(Modifier.verticalScroll(rememberScrollState())) { StageContent(viewModel, 84.dp, showsAllMembers, toggleMembers) }
        }.first().measure(free.copy(maxHeight = constraints.maxHeight))
        layout(constraints.maxWidth, constraints.maxHeight) { fitting.place(0, (constraints.maxHeight - fitting.height) / 2) }
    }
}

@Composable
private fun StageContent(viewModel: InteractiveSessionViewModel, diameter: Dp, showsAllMembers: Boolean, onToggleMembers: () -> Unit) {
    @Suppress("UNUSED_VARIABLE") val tick = viewModel.tick
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(if (diameter > 140.dp) 14.dp else 8.dp)) {
        val runner = viewModel.intervalRunner
        when {
            runner != null -> IntervalRecovery(runner, diameter)
            viewModel.isPreparing -> Preparation(viewModel, diameter, showsAllMembers, onToggleMembers)
            else -> Rest(viewModel, diameter)
        }
    }
}

// MARK: - Preparation

@Composable
@NonSkippableComposable
private fun Preparation(viewModel: InteractiveSessionViewModel, diameter: Dp, showsAllMembers: Boolean, onToggleMembers: () -> Unit) {
    val block = viewModel.preparationBlock
    val change = viewModel.pendingPhaseChange
    val isInterval = block?.isInterval == true
    // A later round of the same superset / circuit.
    val isNextRound = block != null && !isInterval && viewModel.currentRound > 1
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (change != null && change.completedPhaseName.isNotEmpty()) PhaseText("${change.completedPhaseName.uppercase(Locale.US)} COMPLETE ✓")
        if (!isInterval) viewModel.phaseLabelText?.let { StageText(it, 14, FontWeight.ExtraBold, FLPrimary, letterSpacing = 1f) }
        Headline(if (isNextRound) "PREPARE" else "GET READY", diameter)
        when {
            isNextRound -> Subtitle("Round ${viewModel.currentRound} of ${block?.rounds}")
            isInterval -> SessionPill(block?.title.orEmpty())
            !change?.summary.isNullOrEmpty() -> Subtitle(change?.summary.orEmpty())
        }
    }
    if (isInterval && block != null) IntervalBlockCard(viewModel, block, showsAllMembers, onToggleMembers)
    SessionCountdownRing(viewModel.countdownSecondsRemaining, viewModel.countdownTotalSeconds, if (isNextRound) "GET READY" else "STARTS IN",
        if (isInterval) minOf(diameter, 170.dp) else diameter)
}

/** No room for the ring under the card: the countdown stays in view at the top and only the card scrolls. */
@Composable
private fun CompactIntervalPreparation(viewModel: InteractiveSessionViewModel, block: PreparationBlockSummary, showsAllMembers: Boolean, onToggleMembers: () -> Unit) {
    @Suppress("UNUSED_VARIABLE") val tick = viewModel.tick
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Headline("GET READY", 84.dp)
                SessionPill(block.title)
            }
            SessionCountdownRing(viewModel.countdownSecondsRemaining, viewModel.countdownTotalSeconds, "STARTS IN", 84.dp)
        }
        Box(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) { IntervalBlockCard(viewModel, block, showsAllMembers, onToggleMembers) }
    }
}

/** How an interval block is built and what it opens with. */
@Composable
private fun IntervalBlockCard(viewModel: InteractiveSessionViewModel, block: PreparationBlockSummary, showsAllMembers: Boolean, onToggleMembers: () -> Unit) {
    val first = block.members.firstOrNull { it.ordinal == block.currentOrdinal } ?: block.members.firstOrNull()
    val position = remember(block) {
        if ((block.kind as? PreparationBlockSummary.Kind.Interval)?.mode == IntervalMode.AMRAP) null else {
            val rounds = block.facts.firstOrNull { "Rounds" in it.label }?.value
            val cycles = block.facts.firstOrNull { it.label == "Cycles" }?.value
            listOfNotNull(cycles?.let { "Cycle 1 of $it" }, rounds?.let { "Round 1 of $it" }).joinToString(" • ")
        }
    }
    Column(Modifier.fillMaxWidth().sessionPanel().padding(14.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
        viewModel.phaseLabelText?.let { FitText(it, Color.White.copy(alpha = 0.9f), 12.sp, FontWeight.ExtraBold, letterSpacing = 1.2.sp) }
        block.facts.chunked(2).forEach { pair ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                pair.forEach { FactTile(it, Modifier.weight(1f)) }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
        block.cycleRest?.let { rest ->
            Text(buildAnnotatedString {
                append("Rest Between Cycles: ")
                withStyle(SpanStyle(color = OrangeTheme, fontWeight = FontWeight.Bold)) { append(rest) }
            }, color = Color.White, fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
        }
        SessionDivider()
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp)) {
            PanelLabel("UP NEXT", FLPrimary)
            PanelName(viewModel.workoutTask.name)
            // HIIT and Tabata exercises work the whole interval.
            (first?.metric ?: block.facts.firstOrNull { it.label == "Work" }?.value)?.let { Text(titleCase(it), color = OrangeTheme, fontSize = 18.sp, lineHeight = 22.sp, fontWeight = FontWeight.ExtraBold) }
            if (!position.isNullOrEmpty()) Text(position, color = Color.White.copy(alpha = 0.9f), fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium)
            if (block.members.size > 1) Row(
                Modifier.clip(CircleShape).clickable(role = Role.Button) { onToggleMembers() }.padding(horizontal = 12.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(if (showsAllMembers) "Hide Exercises" else "View All ${block.members.size} Exercises", color = FLPrimary, fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold)
                Icon(if (showsAllMembers) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown, contentDescription = null, tint = FLPrimary, modifier = Modifier.size(20.dp))
            }
        }
        if (showsAllMembers) MemberList(block)
        PanelNote(viewModel.workoutTask.instructions)
    }
}

private fun titleCase(text: String) = text.split(" ").joinToString(" ") { word -> word.lowercase(Locale.US).replaceFirstChar { it.uppercase(Locale.US) } }

@Composable
private fun FactTile(fact: PreparationBlockSummary.Fact, modifier: Modifier) {
    val shape = RoundedCornerShape(10.dp)
    Column(
        modifier.clip(shape).background(FLPrimary.copy(alpha = 0.18f)).border(1.dp, FLPrimary.copy(alpha = 0.35f), shape).padding(horizontal = 4.dp, vertical = 6.dp).semantics(mergeDescendants = true) { },
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        FitText(fact.value, Color.White, 20.sp, FontWeight.ExtraBold)
        FitText(fact.label, Color.White.copy(alpha = 0.85f), 12.sp, FontWeight.Medium)
    }
}

/** The exercises of a block, the one being started marked. */
@Composable
private fun MemberList(block: PreparationBlockSummary, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        block.members.forEach { member ->
            val isCurrent = member.ordinal == block.currentOrdinal
            val spoken = (if (isCurrent) "Starting with " else "") + "${member.ordinal}. ${member.name}" + (member.metric?.let { ", $it" } ?: "")
            Row(Modifier.clearAndSetSemantics { contentDescription = spoken }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.size(24.dp).clip(CircleShape).background(if (isCurrent) FLPrimary else Color.White.copy(alpha = 0.15f)), contentAlignment = Alignment.Center) {
                    Text("${member.ordinal}", color = Color.White, fontSize = 12.sp, lineHeight = 15.sp, fontWeight = FontWeight.ExtraBold)
                }
                FitText(member.name, Color.White.copy(alpha = if (isCurrent) 1f else 0.75f), 15.sp, if (isCurrent) FontWeight.ExtraBold else FontWeight.SemiBold, Modifier.weight(1f), minScale = 0.8f)
                member.metric?.let { Text(it, color = OrangeTheme, fontSize = 13.sp, lineHeight = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1) }
            }
        }
    }
}

// MARK: - Rest

@Composable
@NonSkippableComposable
private fun Rest(viewModel: InteractiveSessionViewModel, diameter: Dp) {
    val kind = viewModel.activeRestKind
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        when (val headline = SessionRestHeadline.headline(viewModel.workoutTask, isTransientRest = kind != null)) {
            is SessionRestHeadline.ActiveRecovery -> {
                Headline("ACTIVE RECOVERY", diameter)
                headline.movement?.let { Subtitle(it) }
            }
            SessionRestHeadline.Rest -> {
                Headline(if (kind == RestKind.BETWEEN_SIDES) "SWITCH SIDES" else "REST", diameter)
                when (kind) {
                    RestKind.BETWEEN_SETS -> "Between Sets"
                    RestKind.BETWEEN_ROUNDS -> "Between Rounds"
                    RestKind.BETWEEN_SIDES -> null
                    RestKind.BETWEEN_MEMBERS, null -> "Between Exercises"
                }?.let { Subtitle(it) }
            }
        }
        // A rest block that leads into a new phase names it: the rest screen stands in for the
        // phase-transition preparation screen (FTNSSLNK-422).
        viewModel.restPhaseChange?.let { PhaseText("NEXT PHASE · ${it.nextPhaseName.uppercase(Locale.US)}") }
    }
    SessionCountdownRing(viewModel.countdownSecondsRemaining, viewModel.countdownTotalSeconds, "TIME REMAINING", diameter)
}

// MARK: - Interval recovery

@Composable
@NonSkippableComposable
private fun IntervalRecovery(runner: IntervalRunner, diameter: Dp) {
    val isFinal = runner.nextExercise == null
    val recoveryMovement = runner.leadTask?.takeIf { runner.phase == IntervalPhase.REST && it.restType == RestType.ACTIVE_RECOVERY && !isFinal }?.restMovementName?.takeIf { it.isNotEmpty() }
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Headline(if (recoveryMovement == null) "REST" else "ACTIVE RECOVERY", diameter)
        Subtitle(recoveryMovement ?: when {
            isFinal -> "Final Recovery"
            runner.emomPlan != null -> "Recover & Prepare for the Next Round"
            runner.phase == IntervalPhase.BETWEEN_SETS_REST -> "Rest Between Cycles"
            else -> "Rest Between Rounds"
        })
    }
    SessionCountdownRing(runner.secondsRemaining, runner.phaseDuration, "TIME REMAINING", diameter)
    (if (isFinal) "Final Round Complete" else runner.completedCycle?.let { "Cycle $it Complete" })?.let { text ->
        Row(
            Modifier.clip(CircleShape).background(FLPrimary.copy(alpha = 0.35f)).border(1.5.dp, FLPrimary, CircleShape).padding(horizontal = 16.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(Icons.Filled.Check, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
            Text(text, color = Color.White, fontSize = 15.sp, lineHeight = 19.sp, fontWeight = FontWeight.Bold)
        }
    }
}

// MARK: - Stage pieces

private val StageShadow = TextStyle(shadow = Shadow(Color.Black.copy(alpha = 0.6f), Offset.Zero, blurRadius = 10f))

@Composable
private fun Headline(text: String, diameter: Dp) =
    FitText(text, Color.White, if (diameter > 140.dp) 42.sp else 30.sp, FontWeight.ExtraBold, Modifier.padding(horizontal = 16.dp).semantics { heading() }, minScale = 0.6f, textAlign = TextAlign.Center, style = StageShadow)

@Composable
private fun Subtitle(text: String) = StageText(text, 17, FontWeight.Medium, Color.White)

@Composable
private fun PhaseText(text: String) = StageText(text, 13, FontWeight.ExtraBold, OrangeTheme, letterSpacing = 1.5f)

@Composable
private fun StageText(text: String, size: Int, weight: FontWeight, color: Color, letterSpacing: Float = 0f) =
    Text(text, color = color, fontSize = size.sp, lineHeight = (size * 1.25f).sp, fontWeight = weight, letterSpacing = letterSpacing.sp, textAlign = TextAlign.Center,
        maxLines = 2, overflow = TextOverflow.Ellipsis, style = StageShadow, modifier = Modifier.padding(horizontal = 24.dp))

// MARK: - Up next

/**
 * The exercise a preparation or a recovery leads to, above the transport bar (port of iOS
 * `SessionUpNextPanel`). An interval recovery adds what is left of the block. The last recovery of a
 * block has nothing up next, so it shows only the block.
 */
@Composable
fun SessionUpNextPanel(viewModel: InteractiveSessionViewModel) {
    @Suppress("UNUSED_VARIABLE") val tick = viewModel.tick
    val runner = viewModel.intervalRunner
    if (runner != null) {
        IntervalUpNext(runner)
        return
    }
    if (viewModel.isPreparing) {
        // An interval block has its own card, with the ring under it.
        if (viewModel.preparationBlock?.isInterval != true) PreparationPanel(viewModel)
        return
    }
    val next = viewModel.upNext ?: return
    CenteredPanel {
        PanelLabel("UP NEXT")
        PanelContext(viewModel.restUpNextStructureLabel, viewModel.restUpNextPosition?.uppercase(Locale.US))
        viewModel.restUpNextMemberText?.let { PanelDetail(it) }
        PanelName(next.name)
        PanelTarget(viewModel.restUpNextPrescription, viewModel.restUpNextWeight)
        PanelNote(viewModel.restUpNextNote)
    }
}

@Composable
@NonSkippableComposable
private fun PreparationPanel(viewModel: InteractiveSessionViewModel) {
    val block = viewModel.preparationBlock
    val task = viewModel.workoutTask
    val isNextRound = block != null && viewModel.currentRound > 1
    CenteredPanel {
        PanelLabel(if (isNextRound) "UP NEXT" else "PREPARE")
        if (block != null) PanelContext(block.title, if (isNextRound) "ROUND ${viewModel.currentRound} OF ${block.rounds}" else block.detail)
        if (block != null && !isNextRound) {
            PanelName(task.name)
            MemberList(block, Modifier.padding(top = 4.dp))
        } else {
            block?.currentOrdinal?.let { PanelDetail("Exercise $it of ${block.members.size}") }
            PanelName(task.name)
            // "3 SETS × 10 REPS", "2 SETS × 30 SECONDS PER SIDE".
            val perSide = !task.hasPerSetBreakdown && task.isUnilateralExecution && task.effectiveTargetBasis == TargetBasis.PER_SIDE
            PanelTarget(if (block == null) viewModel.preparationPrescription?.let { it + if (perSide) " PER SIDE" else "" } else viewModel.currentWorkTarget, viewModel.currentProgrammedWeight)
        }
        PanelNote(task.instructions)
    }
}

@Composable
@NonSkippableComposable
private fun IntervalUpNext(runner: IntervalRunner) {
    Column(Modifier.fillMaxWidth().sessionPanel().padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        runner.nextExercise?.let { next ->
            PanelLabel("UP NEXT", FLPrimary)
            FitText(next.name, Color.White, 22.sp, FontWeight.Bold, maxLines = 2, minScale = 0.75f)
            runner.targetText(next)?.let { Text(it, color = OrangeTheme, fontSize = 20.sp, lineHeight = 24.sp, fontWeight = FontWeight.ExtraBold) }
        }
        BlockProgress(runner)
        SessionDivider(Modifier.padding(top = 2.dp))
        Text(runner.upcomingPositionText, color = Color.White, fontSize = 15.sp, lineHeight = 19.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, style = TabularFigures, modifier = Modifier.fillMaxWidth())
    }
}

/** "13:40 remaining" over the orange block progress line. */
@Composable
@NonSkippableComposable
internal fun BlockProgress(runner: IntervalRunner, alignment: Alignment.Horizontal = Alignment.Start, showsTime: Boolean = true) {
    val total = maxOf(1, runner.blockTotalSeconds)
    Column(Modifier.fillMaxWidth(), horizontalAlignment = alignment, verticalArrangement = Arrangement.spacedBy(5.dp)) {
        if (showsTime) Text("${sessionClock(runner.blockRemainingSeconds)} remaining", color = Color.White.copy(alpha = 0.9f), fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium, style = TabularFigures)
        SessionProgressLine((total - runner.blockRemainingSeconds).toFloat() / total, tint = OrangeTheme)
    }
}

// MARK: - Panel pieces

@Composable
private fun CenteredPanel(content: @Composable ColumnScope.() -> Unit) =
    Column(Modifier.fillMaxWidth().sessionPanel().animateContentSize().padding(14.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp), content = content)

@Composable
private fun PanelLabel(text: String, color: Color = Color.White) =
    Text(text, color = color, fontSize = 13.sp, lineHeight = 16.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.2.sp)

/** `SUPERSET • ROUND 2 OF 3` */
@Composable
private fun PanelContext(vararg parts: String?) {
    val text = parts.filterNot { it.isNullOrEmpty() }.joinToString(" • ")
    if (text.isNotEmpty()) FitText(text, FLPrimary, 14.sp, FontWeight.ExtraBold)
}

@Composable
private fun PanelDetail(text: String) = Text(text, color = Color.White.copy(alpha = 0.9f), fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium)

@Composable
private fun PanelName(text: String) = FitText(text, Color.White, 22.sp, FontWeight.Bold, maxLines = 2, minScale = 0.75f, textAlign = TextAlign.Center)

@Composable
private fun PanelTarget(target: String?, weight: String?) {
    val text = listOf(target, weight).filterNot { it.isNullOrEmpty() }.joinToString(" • ")
    if (text.isNotEmpty()) FitText(text, OrangeTheme, 19.sp, FontWeight.ExtraBold, maxLines = 2, minScale = 0.8f, prefersOneLine = true, textAlign = TextAlign.Center)
}

@Composable
private fun PanelNote(text: String?) {
    if (text.isNullOrBlank()) return
    SessionDivider(Modifier.padding(vertical = 4.dp))
    SessionNoteCard(text, maxLines = 2, isBordered = false, modifier = Modifier.fillMaxWidth())
}
