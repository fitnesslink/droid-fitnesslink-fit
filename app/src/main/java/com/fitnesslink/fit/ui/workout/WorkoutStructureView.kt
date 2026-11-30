package com.fitnesslink.fit.ui.workout

import com.fitnesslink.fit.ui.theme.FLTheme
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fitnesslink.fit.ui.theme.FLPrimary
import com.fitnesslink.fit.workouts.WorkoutPhaseSummary
import com.fitnesslink.fit.workouts.programming.PhaseCatalog

/**
 * "Workout Structure" (FTNSSLNK-407, PRD §22.4): every phase in order with its icon and one-line
 * summary. Rows are navigation shortcuts — the parent expands the phase and scrolls to it.
 */
@Composable
fun WorkoutStructureView(phases: List<WorkoutPhaseSummary>, onSelect: ((WorkoutPhaseSummary) -> Unit)? = null) {
    if (phases.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(text = "Workout Structure", fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        Column(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(FLTheme.colors.surface)) {
            phases.forEachIndexed { index, phase ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(enabled = onSelect != null) { onSelect?.invoke(phase) }
                        .padding(horizontal = 14.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val key = PhaseCatalog.iconKey(phase.name)
                    Box(Modifier.size(30.dp).clip(RoundedCornerShape(8.dp)).background(key.tint.copy(alpha = 0.15f)), contentAlignment = Alignment.Center) {
                        Icon(key.icon, contentDescription = null, tint = key.tint, modifier = Modifier.size(16.dp))
                    }
                    Column(Modifier.weight(1f)) {
                        Text(text = phase.name, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = FLTheme.colors.textPrimary)
                        Text(text = phase.summary, fontSize = 13.sp, color = FLTheme.colors.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Spacer(modifier = Modifier.size(4.dp))
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "Go to ${phase.name}", tint = FLPrimary, modifier = Modifier.size(18.dp))
                }
                if (index < phases.size - 1) HorizontalDivider(modifier = Modifier.padding(start = 14.dp))
            }
        }
    }
}
