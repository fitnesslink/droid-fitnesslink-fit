package com.fitnesslink.fit.ui.session

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fitnesslink.fit.model.WorkoutTask
import com.fitnesslink.fit.session.PreparationBlockSummary
import com.fitnesslink.fit.session.SessionRestHeadline
import com.fitnesslink.fit.session.SessionTransitionEngine
import com.fitnesslink.fit.session.UpNextDescriptor
import com.fitnesslink.fit.ui.theme.FLPrimary
import com.fitnesslink.fit.ui.theme.OrangeTheme
import java.util.Locale

// theme-exempt: always-dark player. The rest / preparation overlay draws on the Interactive
// video or rest image, dark in both modes as on iOS, so its white-on-dark palette is fixed.

/**
 * Text block at the top of the rest / preparation overlay (port of iOS `RestTextView`). Two forms:
 * preparation (GET READY or the phase-transition header, the exercise or block, structure tag,
 * prescription, coach note, countdown ring) and rest (REST / ACTIVE RECOVERY, ring, the single
 * Up Next block). Exactly one "UP NEXT" appears on each.
 */
@Composable
fun RestTextView(
    task: WorkoutTask,
    isTransientRest: Boolean,
    isGetReady: Boolean,
    upNext: UpNextDescriptor?,
    prescription: String?,
    coachingCue: String?,
    phaseChange: SessionTransitionEngine.PhaseChange?,
    block: PreparationBlockSummary?,
    secondsRemaining: Int,
    totalSeconds: Int,
    phaseName: String?,
    upNextStructureLabel: String?,
    upNextPrescription: String?,
    upNextNote: String?,
    /** "Set 2 of 3" / "Round 2 of 4 · Left side", and the programmed load. */
    upNextPosition: String? = null,
    upNextWeight: String? = null,
    /** Right → left inside one set: SWITCH SIDES, not REST. */
    isSwitchingSides: Boolean = false
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
        if (isGetReady) {
            PreparationBody(upNext, prescription, coachingCue, phaseChange, block, secondsRemaining, totalSeconds, phaseName)
        } else {
            RestBody(task, isTransientRest, upNext, phaseChange, secondsRemaining, totalSeconds, upNextStructureLabel, upNextPrescription, upNextNote, upNextPosition, upNextWeight, isSwitchingSides)
        }
    }
}

@Composable
private fun PreparationBody(
    upNext: UpNextDescriptor?, prescription: String?, coachingCue: String?, phaseChange: SessionTransitionEngine.PhaseChange?,
    block: PreparationBlockSummary?, secondsRemaining: Int, totalSeconds: Int, phaseName: String?
) {
    val tint = blockTint(block?.kind)
    if (phaseChange != null) {
        PhaseTransitionBlock(phaseChange)
    } else {
        Text(
            "GET READY", color = if (block == null) Color.White else Color.White.copy(alpha = 0.75f),
            fontSize = if (block == null) 34.sp else 13.sp, fontWeight = FontWeight.Black,
            letterSpacing = if (block == null) 0.sp else 3.sp
        )
    }
    if (block != null) {
        BlockBlock(block, upNext?.name, coachingCue, tint)
    } else {
        if (phaseName != null && phaseChange == null) SessionStructureTag(phaseName.uppercase(Locale.US), FLPrimary.copy(alpha = 0.4f))
        upNext?.let { Text(it.name, color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Black, textAlign = TextAlign.Center, maxLines = 2, modifier = Modifier.padding(horizontal = 24.dp)) }
        if (!prescription.isNullOrEmpty()) Text(prescription, color = OrangeTheme, fontSize = 20.sp, fontWeight = FontWeight.Black, textAlign = TextAlign.Center, maxLines = 2, modifier = Modifier.padding(horizontal = 24.dp))
        // Same boxed NOTES card as the rest screen and the block form (FTNSSLNK-506); hidden for a blank cue.
        SessionNoteCard(coachingCue, maxLines = 2, modifier = Modifier.padding(horizontal = 28.dp))
    }
    Spacer(Modifier.size(6.dp))
    SessionCountdownRing(secondsRemaining, totalSeconds, caption = if (block == null) "SECONDS TO START" else "STARTS IN", tint = if (block == null) FLPrimary else tint)
}

@Composable
private fun RestBody(
    task: WorkoutTask, isTransientRest: Boolean, upNext: UpNextDescriptor?, phaseChange: SessionTransitionEngine.PhaseChange?,
    secondsRemaining: Int, totalSeconds: Int, upNextStructureLabel: String?, upNextPrescription: String?, upNextNote: String?,
    upNextPosition: String?, upNextWeight: String?, isSwitchingSides: Boolean
) {
    when (val headline = SessionRestHeadline.headline(task, isTransientRest)) {
        SessionRestHeadline.Rest -> Text(if (isSwitchingSides) "SWITCH SIDES" else headline.title, color = Color.White, fontSize = if (isSwitchingSides) 38.sp else 44.sp, fontWeight = FontWeight.Black)
        is SessionRestHeadline.ActiveRecovery -> {
            Text(headline.title, color = Color.White.copy(alpha = 0.85f), fontSize = 13.sp, fontWeight = FontWeight.Black, letterSpacing = 2.sp)
            headline.movement?.let { Text(it.uppercase(Locale.US), color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Black, textAlign = TextAlign.Center) }
        }
    }
    SessionCountdownRing(secondsRemaining, totalSeconds, caption = "TIME REMAINING", tint = FLPrimary, isClock = true)
    phaseChange?.let {
        Text("NEXT PHASE · ${it.nextPhaseName.uppercase(Locale.US)}", color = OrangeTheme, fontSize = 13.sp, fontWeight = FontWeight.Black, letterSpacing = 2.sp,
            textAlign = TextAlign.Center, maxLines = 2, modifier = Modifier.padding(horizontal = 24.dp, vertical = 4.dp))
    }
    if (upNext != null) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(5.dp),
            modifier = Modifier.padding(horizontal = 24.dp).fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Color.Black.copy(alpha = 0.4f)).padding(14.dp)
        ) {
            Text("UP NEXT", color = Color.White.copy(alpha = 0.7f), fontSize = 13.sp, fontWeight = FontWeight.Black, letterSpacing = 2.sp)
            Text(upNext.name, color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Black, textAlign = TextAlign.Center, maxLines = 2, modifier = Modifier.padding(horizontal = 24.dp))
            upNextStructureLabel?.let { SessionStructureTag(it, null) }
            upNextPosition?.let { Text(it, color = Color.White.copy(alpha = 0.85f), fontSize = 14.sp, fontWeight = FontWeight.Bold) }
            if (!upNextPrescription.isNullOrEmpty()) Text(upNextPrescription, color = OrangeTheme, fontSize = 20.sp, fontWeight = FontWeight.Black, textAlign = TextAlign.Center, maxLines = 2)
            upNextWeight?.let { Text("$it · Programmed", color = Color.White.copy(alpha = 0.85f), fontSize = 14.sp, fontWeight = FontWeight.SemiBold) }
        }
        SessionNoteCard(upNextNote, maxLines = 2, modifier = Modifier.padding(horizontal = 28.dp))
    }
}

@Composable
private fun BlockBlock(block: PreparationBlockSummary, upNextName: String?, coachingCue: String?, tint: Color) {
    // An interval block opens on its first exercise; the rest of the list is one tap away.
    val isLongBlock = block.isInterval && block.members.size > 1
    var showsAllMembers by remember(block.title) { mutableStateOf(false) }
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        SessionStructureTag(block.title, tint)
        upNextName?.let { Text(it, color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Black, textAlign = TextAlign.Center, maxLines = 2, modifier = Modifier.padding(horizontal = 24.dp)) }
        // The whole prescription holds one line: it shrinks to fit (down to 65%) rather than losing its end.
        var detailScale by remember(block.detail) { mutableFloatStateOf(1f) }
        Text(
            block.detail, color = OrangeTheme, fontSize = 15.sp * detailScale, fontWeight = FontWeight.Black, letterSpacing = 1.2.sp * detailScale,
            textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 20.dp),
            onTextLayout = { if (it.hasVisualOverflow && detailScale > 0.65f) detailScale = maxOf(0.65f, detailScale - 0.05f) }
        )
        if (block.members.size > 1) Text("${block.members.size} EXERCISES", color = Color.White.copy(alpha = 0.7f), fontSize = 12.sp, fontWeight = FontWeight.Black, letterSpacing = 1.5.sp)
        if (!isLongBlock || showsAllMembers) Column(verticalArrangement = Arrangement.spacedBy(5.dp), modifier = Modifier.padding(top = 6.dp, start = 36.dp, end = 36.dp).fillMaxWidth()) {
            block.members.forEach { member ->
                val isCurrent = member.ordinal == block.currentOrdinal
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(Modifier.size(24.dp).clip(CircleShape).background(if (isCurrent) tint else Color.White.copy(alpha = 0.15f)), contentAlignment = Alignment.Center) {
                        Text("${member.ordinal}", color = if (isCurrent) Color.White else Color.White.copy(alpha = 0.7f), fontSize = 12.sp, fontWeight = FontWeight.Black)
                    }
                    Text(member.name, color = if (isCurrent) Color.White else Color.White.copy(alpha = 0.65f), fontSize = 15.sp, fontWeight = if (isCurrent) FontWeight.Black else FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    member.metric?.let { Text(it, color = Color.White.copy(alpha = if (isCurrent) 0.9f else 0.6f), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1) }
                }
            }
        }
        if (isLongBlock) {
            Row(Modifier.clip(CircleShape).clickable { showsAllMembers = !showsAllMembers }.padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(if (showsAllMembers) "Show First Exercise Only" else "View All Exercises", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                Icon(if (showsAllMembers) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
            }
        }
        SessionNoteCard(coachingCue, maxLines = 2, modifier = Modifier.padding(horizontal = 28.dp, vertical = 8.dp))
    }
}

@Composable
private fun PhaseTransitionBlock(change: SessionTransitionEngine.PhaseChange) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(bottom = 6.dp)) {
        if (change.completedPhaseName.isNotEmpty()) {
            Text("${change.completedPhaseName.uppercase(Locale.US)} COMPLETE ✓", color = OrangeTheme, fontSize = 13.sp, fontWeight = FontWeight.Black, letterSpacing = 2.sp, textAlign = TextAlign.Center)
        }
        Text("NEXT PHASE", color = Color.White.copy(alpha = 0.7f), fontSize = 12.sp, fontWeight = FontWeight.Black, letterSpacing = 2.sp)
        Text(change.nextPhaseName, color = Color.White, fontSize = 34.sp, fontWeight = FontWeight.Black, textAlign = TextAlign.Center, maxLines = 2, modifier = Modifier.padding(horizontal = 24.dp))
        if (change.summary.isNotEmpty()) Text(change.summary, color = Color.White.copy(alpha = 0.85f), fontSize = 14.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
    }
}
