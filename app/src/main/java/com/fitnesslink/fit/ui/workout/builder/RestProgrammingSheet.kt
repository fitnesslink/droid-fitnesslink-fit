package com.fitnesslink.fit.ui.workout.builder

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fitnesslink.fit.ui.theme.FLPrimary
import com.fitnesslink.fit.ui.theme.FLTheme
import com.fitnesslink.fit.workouts.programming.ProgrammingSummary

/**
 * Shared rest component (Master Workout PRD §18, contract §7): title by
 * context (Rest Between Sets / Exercises / Rounds / Cycles), big `m:ss`
 * value, chips 0 sec … 180 + Custom (mm:ss), and a helper line. Used for Add
 * Rest, the standalone rest card, rest between rounds / cycles.
 * [helper] defaults to the [ProgrammingSummary.RestContext] whose title
 * matches [title].
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun RestProgrammingSheet(
    initialSeconds: Int,
    title: String,
    confirmLabel: String,
    onConfirm: (Int) -> Unit,
    onDismiss: () -> Unit,
    helper: String? = ProgrammingSummary.RestContext.entries.firstOrNull { it.title.equals(title, ignoreCase = true) }?.helper
        ?: ProgrammingSummary.RestContext.BETWEEN_EXERCISES.helper
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val presets = ProgrammingSummary.restPresets
    var seconds by remember { mutableIntStateOf(maxOf(0, initialSeconds)) }
    var showCustom by remember { mutableStateOf(!presets.contains(maxOf(0, initialSeconds))) }
    var minutesText by remember { mutableStateOf("${maxOf(0, initialSeconds) / 60}") }
    var secondsText by remember { mutableStateOf(String.format(java.util.Locale.US, "%02d", maxOf(0, initialSeconds) % 60)) }

    fun commitCustom() {
        val m = minutesText.toIntOrNull()?.coerceIn(0, 59) ?: 0
        val s = secondsText.toIntOrNull()?.coerceIn(0, 59) ?: 0
        seconds = m * 60 + s
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss, sheetState = sheetState,
        containerColor = FLTheme.colors.surfaceElevated, contentColor = FLTheme.colors.textPrimary
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onDismiss) { Text("Cancel", color = FLTheme.colors.textSecondary) }
                Text(title, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
                TextButton(onClick = { if (showCustom) commitCustom(); onConfirm(seconds) }) {
                    Text(confirmLabel, fontWeight = FontWeight.SemiBold, color = FLPrimary)
                }
            }
            Text(
                ProgrammingSummary.clock(seconds), fontSize = 44.sp, fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth()
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                presets.forEach { p ->
                    RestChip(if (p == 0) "0 sec" else "$p", selected = !showCustom && seconds == p) { showCustom = false; seconds = p }
                }
                RestChip("Custom", selected = showCustom) {
                    showCustom = true
                    minutesText = "${seconds / 60}"
                    secondsText = String.format(java.util.Locale.US, "%02d", seconds % 60)
                }
            }
            if (showCustom) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TimeField(minutesText, "mm") { minutesText = it.filter(Char::isDigit).take(2); commitCustom() }
                    Text(":", fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                    TimeField(secondsText, "ss") { secondsText = it.filter(Char::isDigit).take(2); commitCustom() }
                }
            }
            if (!helper.isNullOrEmpty()) Text(helper, fontSize = 13.sp, color = FLTheme.colors.textSecondary)
            Spacer(Modifier.height(4.dp))
        }
    }
}

@Composable
private fun RestChip(label: String, selected: Boolean, onClick: () -> Unit) {
    Text(
        label, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
        color = if (selected) FLTheme.colors.onBrand else FLTheme.colors.textPrimary,
        modifier = Modifier
            .clip(RoundedCornerShape(16.dp))
            .background(if (selected) FLPrimary else FLTheme.colors.surface)
            .border(1.dp, if (selected) FLPrimary else FLTheme.colors.border, RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 7.dp)
    )
}

@Composable
private fun TimeField(value: String, placeholder: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value, onValueChange = onChange, singleLine = true,
        placeholder = { Text(placeholder, textAlign = TextAlign.Center) },
        textStyle = TextStyle(fontSize = 18.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        modifier = Modifier.width(72.dp)
    )
}
