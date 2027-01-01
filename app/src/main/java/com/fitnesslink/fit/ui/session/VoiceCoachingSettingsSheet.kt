package com.fitnesslink.fit.ui.session

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fitnesslink.fit.session.SessionSettings
import com.fitnesslink.fit.session.VoiceCategory
import com.fitnesslink.fit.ui.theme.FLPrimary
import com.fitnesslink.fit.ui.theme.FLTheme
import com.fitnesslink.fit.ui.theme.OrangeTheme
import com.fitnesslink.fit.viewmodel.InteractiveSessionViewModel
import java.util.Locale

/**
 * Voice Coaching Settings (IM-10.2): the master voice switch, the five kinds of coaching, and haptics
 * on their own. Changes are saved and heard at once; opening it doesn't pause the workout.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VoiceCoachingSettingsSheet(onDismiss: () -> Unit) {
    var voiceOn by remember { mutableStateOf(SessionSettings.intervalVoiceCuesEnabled) }
    var hapticsOn by remember { mutableStateOf(SessionSettings.intervalHapticsEnabled) }
    var disabled by remember { mutableStateOf(SessionSettings.disabledVoiceCategories) }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = FLTheme.colors.background, contentColor = FLTheme.colors.textPrimary) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Voice Coaching", color = FLTheme.colors.textPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                Text("Done", color = FLPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.clip(CircleShape).clickable(role = Role.Button) { onDismiss() }.padding(horizontal = 12.dp, vertical = 8.dp))
            }
            SettingsGroup {
                SettingsToggle("Voice Coaching", null, voiceOn) { voiceOn = it; SessionSettings.intervalVoiceCuesEnabled = it }
            }
            Text("What your coach says", color = FLTheme.colors.textSecondary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 4.dp, top = 6.dp))
            SettingsGroup {
                VoiceCategory.entries.forEach { category ->
                    SettingsToggle(category.title, category.detail, category !in disabled, enabled = voiceOn) { on ->
                        disabled = if (on) disabled - category else disabled + category
                        SessionSettings.setVoiceCategory(category, on)
                    }
                }
            }
            SettingsGroup {
                SettingsToggle("Haptics", null, hapticsOn) { hapticsOn = it; SessionSettings.intervalHapticsEnabled = it }
            }
            Text("Vibrations for changes of exercise, side and rest, and for finished work.", color = FLTheme.colors.textSecondary, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 4.dp))
        }
    }
}

@Composable
private fun SettingsGroup(content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(FLTheme.colors.surface).padding(vertical = 4.dp)) { content() }
}

@Composable
private fun SettingsToggle(title: String, detail: String?, isOn: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().toggleable(value = isOn, enabled = enabled, role = Role.Switch, onValueChange = onChange).padding(horizontal = 16.dp, vertical = 8.dp).alpha(if (enabled) 1f else 0.5f),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = FLTheme.colors.textPrimary, fontSize = 16.sp)
            detail?.let { Text(it, color = FLTheme.colors.textSecondary, fontSize = 12.sp) }
        }
        Switch(checked = isOn, onCheckedChange = null, enabled = enabled, colors = SwitchDefaults.colors(checkedTrackColor = FLPrimary, checkedThumbColor = FLTheme.colors.onBrand))
    }
}

/**
 * The recovery clock pinned above the logger, so a rest is never out of sight while its sets are being
 * logged. Orange for the last ten seconds; Pause / Resume stays within reach throughout.
 */
@Composable
fun LoggerRestBar(viewModel: InteractiveSessionViewModel) {
    @Suppress("UNUSED_VARIABLE") val tick = viewModel.tick
    val seconds = viewModel.countdownSecondsRemaining
    val paused = viewModel.isVideoPaused
    val ending = !paused && seconds <= 10
    val tint = if (paused || ending) OrangeTheme else FLPrimary
    val shape = RoundedCornerShape(16.dp)
    Row(
        Modifier.fillMaxWidth().background(FLTheme.colors.surface).padding(horizontal = 16.dp, vertical = 6.dp).clip(shape).background(tint.copy(alpha = 0.14f)).border(1.5.dp, tint, shape)
            .padding(horizontal = 14.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(if (paused) "REST PAUSED" else if (ending) "REST ENDING SOON" else "REST TIME REMAINING", color = FLTheme.colors.textPrimary, fontSize = 12.sp, lineHeight = 15.sp,
            fontWeight = FontWeight.ExtraBold, maxLines = 2, modifier = Modifier.weight(1f))
        Text(String.format(Locale.US, "%02d:%02d", seconds / 60, seconds % 60), color = tint, fontSize = 26.sp, lineHeight = 31.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, softWrap = false,
            style = TextStyle(fontFeatureSettings = "tnum"), modifier = Modifier.clearAndSetSemantics { contentDescription = "$seconds seconds" })
        val content = if (paused) FLTheme.colors.onBrand else FLTheme.colors.textPrimary
        Row(
            Modifier.height(38.dp).clip(CircleShape).background(if (paused) FLPrimary else FLTheme.colors.textSecondary.copy(alpha = 0.18f)).clickable(role = Role.Button) { viewModel.toggleVideoState() }.padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(if (paused) Icons.Filled.PlayArrow else Icons.Filled.Pause, contentDescription = null, tint = content, modifier = Modifier.size(18.dp))
            Text(if (paused) "Resume" else "Pause", color = content, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
        }
    }
}
