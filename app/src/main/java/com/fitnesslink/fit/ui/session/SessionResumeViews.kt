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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fitnesslink.fit.session.ActiveWorkoutSession
import com.fitnesslink.fit.session.InProgressSessionEntry
import com.fitnesslink.fit.session.ResumeCardModel
import com.fitnesslink.fit.session.SessionDiscardRule
import com.fitnesslink.fit.ui.theme.OrangeTheme
import androidx.compose.foundation.layout.height
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import kotlinx.coroutines.delay
import com.fitnesslink.fit.ui.theme.FLPrimary
import com.fitnesslink.fit.ui.theme.FLTheme
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope

/**
 * Workout Details resume card (FTNSSLNK-404): "62% complete · 12m elapsed" with Resume / Restart /
 * Discard. The host confirms Restart and Discard with its own dialogs.
 */
@Composable
fun SessionResumeCard(entry: InProgressSessionEntry, onResume: () -> Unit, onRestart: () -> Unit, onDiscard: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(FLTheme.colors.highlight).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Session in progress", color = FLTheme.colors.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                Text(entry.summaryText(), color = FLTheme.colors.textSecondary, fontSize = 13.sp)
            }
            Icon(Icons.Filled.Close, contentDescription = "Discard session", tint = FLTheme.colors.textTertiary, modifier = Modifier.size(20.dp).clickable { onDiscard() })
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.weight(1f).clip(RoundedCornerShape(10.dp)).background(FLPrimary).clickable { onResume() }.padding(vertical = 10.dp),
                horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Filled.PlayArrow, contentDescription = null, tint = FLTheme.colors.onBrand, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Resume", color = FLTheme.colors.onBrand, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
            }
            Box(
                modifier = Modifier.weight(1f).clip(RoundedCornerShape(10.dp)).background(FLTheme.colors.surface).clickable { onRestart() }.padding(vertical = 10.dp),
                contentAlignment = Alignment.Center
            ) { Text("Restart from beginning", color = FLTheme.colors.textPrimary, fontWeight = FontWeight.SemiBold, fontSize = 13.sp) }
        }
    }
}

/**
 * Home resume card(s) (Master Workout PRD §31.4): "Workout Paused" / "Workout in Progress", the
 * workout name, live Elapsed Time, Workout Progress % with a bar, a full-width Resume Workout and
 * an X to discard (confirmed with [SessionDiscardRule] copy). Every unfinished session, newest
 * first; renders nothing when there is none.
 */
@Composable
fun ResumeSessionBanner(onResume: (InProgressSessionEntry) -> Unit) {
    val state by ActiveWorkoutSession.state.collectAsState()
    var entries by remember { mutableStateOf(ActiveWorkoutSession.inProgressEntries()) }
    var discardTarget by remember { mutableStateOf<InProgressSessionEntry?>(null) }
    var nowMs by remember { mutableStateOf(System.currentTimeMillis()) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(state.version, state.sessionId) { entries = ActiveWorkoutSession.inProgressEntries() }
    LaunchedEffect(Unit) {
        ActiveWorkoutSession.events.collect { entries = ActiveWorkoutSession.inProgressEntries() }
    }
    // Live elapsed time while Home is on screen.
    LaunchedEffect(entries.isEmpty()) {
        while (entries.isNotEmpty()) { delay(1_000); nowMs = System.currentTimeMillis() }
    }
    if (entries.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
        entries.forEach { entry ->
            @Suppress("UNUSED_VARIABLE") val tick = nowMs
            val live = ResumeCardModel.from(entry, nowMs)
            ResumeWorkoutCard(live, onResume = { onResume(entry) }, onDiscard = { discardTarget = entry })
        }
    }
    discardTarget?.let { target ->
        SessionDiscardDialog(
            workoutName = target.workoutName,
            onConfirm = {
                discardTarget = null
                scope.launch { ActiveWorkoutSession.discard(target.sessionId); entries = ActiveWorkoutSession.inProgressEntries() }
            },
            onDismiss = { discardTarget = null }
        )
    }
}

@Composable
private fun ResumeWorkoutCard(model: ResumeCardModel, onResume: () -> Unit, onDiscard: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(FLTheme.colors.surface).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Box(Modifier.size(8.dp).clip(CircleShape).background(if (model.isPaused) OrangeTheme else FLPrimary))
                    Text(model.statusTitle, color = if (model.isPaused) OrangeTheme else FLPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
                Text(model.workoutName, color = FLTheme.colors.textPrimary, fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            Icon(Icons.Filled.Close, contentDescription = "Discard session", tint = FLTheme.colors.textTertiary, modifier = Modifier.size(22.dp).clickable { onDiscard() })
        }
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Column(Modifier.weight(1f)) {
                Text("Elapsed Time", color = FLTheme.colors.textSecondary, fontSize = 12.sp)
                Text(model.elapsedText, color = FLTheme.colors.textPrimary, fontSize = 20.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
            }
            model.percent?.let { p ->
                Column(Modifier.weight(1f)) {
                    Text("Workout Progress", color = FLTheme.colors.textSecondary, fontSize = 12.sp)
                    Text("$p%", color = FLPrimary, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
        model.percent?.let { p ->
            LinearProgressIndicator(progress = { p / 100f }, modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)),
                color = FLPrimary, trackColor = FLTheme.colors.background)
        }
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(FLPrimary).clickable { onResume() }.padding(vertical = 12.dp),
            horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Filled.PlayArrow, contentDescription = null, tint = FLTheme.colors.onBrand, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("Resume Workout", color = FLTheme.colors.onBrand, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
        }
    }
}

/** The one Discard Session confirmation every surface uses. */
@Composable
fun SessionDiscardDialog(workoutName: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(SessionDiscardRule.title) },
        text = { Text(SessionDiscardRule.message(workoutName)) },
        confirmButton = { TextButton(onClick = onConfirm) { Text(SessionDiscardRule.confirmLabel, color = sessionDestructive, fontWeight = FontWeight.SemiBold) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(SessionDiscardRule.cancelLabel) } }
    )
}
