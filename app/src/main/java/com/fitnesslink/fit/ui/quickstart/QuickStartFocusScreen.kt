package com.fitnesslink.fit.ui.quickstart

import com.fitnesslink.fit.ui.theme.FLTheme
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccessibilityNew
import androidx.compose.material.icons.filled.AddCircleOutline
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DirectionsRun
import androidx.compose.material.icons.filled.DirectionsWalk
import androidx.compose.material.icons.filled.FitnessCenter
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.SelfImprovement
import androidx.compose.material.icons.filled.Spa
import androidx.compose.material.icons.filled.SportsGymnastics
import androidx.compose.material.icons.filled.SportsMartialArts
import androidx.compose.material.icons.filled.Rowing
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.fitnesslink.fit.model.TrainingFocus
import com.fitnesslink.fit.ui.components.HeaderBackView
import com.fitnesslink.fit.ui.navigation.AppRouter
import com.fitnesslink.fit.ui.theme.FLPrimary
import com.fitnesslink.fit.viewmodel.QuickStartViewModel
import com.fitnesslink.fit.ui.workout.builder.TrainingFocusPicker
import kotlinx.coroutines.launch

/** Material glyph for a focus's symbol key. */
fun focusIcon(symbol: String): ImageVector = when (symbol) {
    "lowerBody" -> Icons.Filled.DirectionsWalk
    "upperBody" -> Icons.Filled.AccessibilityNew
    "fullBody" -> Icons.Filled.SportsGymnastics
    "legs" -> Icons.Filled.DirectionsWalk
    "push" -> Icons.Filled.ArrowUpward
    "pull" -> Icons.Filled.ArrowDownward
    "chest" -> Icons.Filled.FitnessCenter
    "back" -> Icons.Filled.Rowing
    "shoulders" -> Icons.Filled.SportsMartialArts
    "arms" -> Icons.Filled.FitnessCenter
    "core" -> Icons.Filled.SelfImprovement
    "conditioning" -> Icons.Filled.DirectionsRun
    "mobility" -> Icons.Filled.SelfImprovement
    "recovery" -> Icons.Filled.Spa
    "other" -> Icons.Filled.MoreHoriz
    else -> Icons.Filled.AutoAwesome
}

/**
 * Quick Start focus screen — the shared training focus selector (Master
 * Workout PRD §6 TF-01, [TrainingFocusPicker], same component as the Workout
 * Builder, incl. Custom Focus) above a Next button. Next mints the workout,
 * starts the session clock and hands off to the live canvas (replacing this
 * screen in the stack, so Back from the canvas doesn't land here). Port of
 * iOS `QuickStartFocusView`.
 *
 * In picker mode ([onPick] set — the canvas's "Change focus") the choice
 * is handed back and the presenter dismisses.
 */
@Composable
fun QuickStartFocusScreen(
    onBack: () -> Unit,
    onPick: ((TrainingFocus) -> Unit)? = null,
    initial: TrainingFocus? = null,
    onStarted: ((String) -> Unit)? = null
) {
    val viewModel: QuickStartViewModel = viewModel()
    val scope = rememberCoroutineScope()
    /** Selected focus label (preset or custom); null = none. */
    var selectedLabel by remember { mutableStateOf(initial?.name) }
    var isStarting by remember { mutableStateOf(false) }
    val isPickerMode = onPick != null
    // The label as the session's TrainingFocus (legacy preset glyph when the name matches one, else custom).
    val selected: TrainingFocus? = selectedLabel?.let { TrainingFocus.custom(it) }

    fun next() {
        val focus = selected ?: return
        if (onPick != null) { onPick(focus); return }
        isStarting = true
        scope.launch {
            val id = viewModel.start(focus, null)
            isStarting = false
            // Swap this screen for the canvas so Back returns to wherever Quick Start was launched from.
            if (onStarted != null) onStarted(id)
            else if (!AppRouter.replaceTop("quickStartCanvas/$id")) AppRouter.push("quickStartCanvas/$id")
        }
    }

    Column(modifier = Modifier.fillMaxSize().background(FLTheme.colors.background)) {
        Box(modifier = Modifier.fillMaxWidth()) {
            HeaderBackView(onBack = onBack)
            Text(
                if (isPickerMode) "Training Focus" else "Quick Start", fontSize = 17.sp, fontWeight = FontWeight.SemiBold,
                color = FLTheme.colors.textPrimary, modifier = Modifier.align(Alignment.Center)
            )
        }
        Column(modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(top = 12.dp, bottom = 24.dp)) {
            TrainingFocusPicker(selection = selectedLabel, onSelectionChange = { selectedLabel = it })
        }
        // A real inset, not an overlay, so short content never slides under the button.
        Box(Modifier.fillMaxWidth().background(FLTheme.colors.background).padding(horizontal = 20.dp, vertical = 8.dp)) {
            val enabled = selected != null && !isStarting
            Box(
                modifier = Modifier.fillMaxWidth().height(50.dp).clip(RoundedCornerShape(14.dp))
                    .background(if (enabled) FLPrimary else FLTheme.colors.textTertiary.copy(alpha = 0.5f)).clickable(enabled = enabled) { next() },
                contentAlignment = Alignment.Center
            ) {
                if (isStarting) CircularProgressIndicator(color = FLTheme.colors.onBrand, modifier = Modifier.size(22.dp))
                else Text(if (isPickerMode) "Use This Focus" else "Next", color = FLTheme.colors.onBrand, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}
