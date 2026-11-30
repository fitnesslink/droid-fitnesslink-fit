package com.fitnesslink.fit.ui.workout.builder

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddCircleOutline
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fitnesslink.fit.ui.theme.FLPrimary
import com.fitnesslink.fit.ui.theme.FLTheme
import com.fitnesslink.fit.viewmodel.ownWorkoutTrainingFocuses
import com.fitnesslink.fit.workouts.programming.TrainingFocusCatalog

// Shared training focus selector (Master Workout PRD §6 TF-01..07, contract
// §2). One component for Workout Builder step 1 (as the full-height
// TrainingFocusSheet) and Quick Start (TrainingFocusPicker embedded in its
// focus screen): "What Are We Training?", a 2-column single-select grid of
// the presets then saved custom focuses (and focuses already used on the
// user's own workouts), and an outlined "+ Custom Focus" button. Custom
// focuses persist via TrainingFocusCatalog.addCustom (SharedPreferences
// `customTrainingFocuses`). Port of iOS `TrainingFocusPicker` / `TrainingFocusSheet`.

/**
 * Header + grid + Custom Focus button. [selection] is the focus label
 * ("Full Body" or a custom label); null = none. Tapping the selected chip
 * again deselects it (focus is optional).
 */
@Composable
fun TrainingFocusPicker(
    selection: String?,
    onSelectionChange: (String?) -> Unit,
    modifier: Modifier = Modifier,
    showsHeader: Boolean = true
) {
    val context = LocalContext.current
    var customOptions by remember { mutableStateOf(TrainingFocusCatalog.customOptions(context, ownWorkoutTrainingFocuses())) }
    var showCustomPrompt by remember { mutableStateOf(false) }
    var customDraft by remember { mutableStateOf("") }

    // Presets, then customs, then the current selection when it's a custom label not saved here (e.g. loaded from the server).
    val options = buildList {
        addAll(TrainingFocusCatalog.presets)
        customOptions.forEach { c -> if (none { it.equals(c, ignoreCase = true) }) add(c) }
        selection?.takeIf { it.isNotBlank() }?.let { s -> if (none { it.equals(s, ignoreCase = true) }) add(s) }
    }

    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(16.dp)) {
        if (showsHeader) {
            Column(modifier = Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(TrainingFocusCatalog.SHEET_TITLE, fontSize = 22.sp, fontWeight = FontWeight.Bold, color = FLTheme.colors.textPrimary, textAlign = TextAlign.Center)
                Text(TrainingFocusCatalog.SHEET_SUBTITLE, fontSize = 14.sp, color = FLTheme.colors.textSecondary, textAlign = TextAlign.Center)
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            options.chunked(2).forEach { pair ->
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    pair.forEach { option ->
                        val isSelected = selection?.equals(option, ignoreCase = true) == true
                        FocusChip(option, isSelected, Modifier.weight(1f)) { onSelectionChange(if (isSelected) null else option) }
                    }
                    if (pair.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth().height(44.dp).clip(RoundedCornerShape(10.dp))
                .border(1.dp, FLPrimary.copy(alpha = 0.8f), RoundedCornerShape(10.dp))
                .clickable { customDraft = ""; showCustomPrompt = true },
            horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Filled.AddCircleOutline, contentDescription = null, tint = FLPrimary, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(TrainingFocusCatalog.CUSTOM_BUTTON_TITLE.removePrefix("+ "), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = FLPrimary)
        }
    }

    if (showCustomPrompt) {
        AlertDialog(
            onDismissRequest = { showCustomPrompt = false },
            title = { Text("Custom Focus") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Name your training focus, e.g. Athletic Performance or Glute Day.", fontSize = 13.sp, color = FLTheme.colors.textSecondary)
                    OutlinedTextField(
                        value = customDraft, onValueChange = { customDraft = it.take(TrainingFocusCatalog.MAX_LENGTH) },
                        singleLine = true, placeholder = { Text("e.g. Glute Day") }, modifier = Modifier.fillMaxWidth(),
                        supportingText = { Text("${customDraft.length}/${TrainingFocusCatalog.MAX_LENGTH}") }
                    )
                }
            },
            confirmButton = {
                TextButton(enabled = customDraft.isNotBlank(), onClick = {
                    TrainingFocusCatalog.addCustom(context, customDraft)?.let { label ->
                        customOptions = TrainingFocusCatalog.customOptions(context, ownWorkoutTrainingFocuses())
                        onSelectionChange(label)
                    }
                    showCustomPrompt = false
                }) { Text("Add", color = FLPrimary, fontWeight = FontWeight.SemiBold) }
            },
            dismissButton = { TextButton(onClick = { showCustomPrompt = false }) { Text("Cancel", color = FLTheme.colors.textSecondary) } }
        )
    }
}

@Composable
private fun FocusChip(label: String, isSelected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(10.dp)
    Row(
        modifier = modifier.height(44.dp).clip(shape).background(if (isSelected) FLPrimary else FLTheme.colors.surface)
            .border(1.dp, if (isSelected) FLPrimary else Color.Transparent, shape)
            .clickable(onClick = onClick).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            label, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
            color = if (isSelected) FLTheme.colors.onBrand else FLTheme.colors.textPrimary, modifier = Modifier.weight(1f)
        )
        if (isSelected) Icon(Icons.Filled.CheckCircle, contentDescription = "Selected", tint = FLTheme.colors.onBrand, modifier = Modifier.size(18.dp))
    }
}

/**
 * Full-height slide-up selector for Workout Builder step 1 (mock p1 middle).
 * The draft lives in the sheet; Apply hands it back (null = cleared).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TrainingFocusSheet(initial: String?, onApply: (String?) -> Unit, onDismiss: () -> Unit) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var draft by remember { mutableStateOf(initial?.takeIf { it.isNotBlank() }) }
    ModalBottomSheet(
        onDismissRequest = onDismiss, sheetState = sheetState,
        containerColor = FLTheme.colors.background, contentColor = FLTheme.colors.textPrimary
    ) {
        Column(modifier = Modifier.fillMaxWidth().fillMaxHeight(0.94f).navigationBarsPadding()) {
            Box(modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 12.dp)) {
                TrainingFocusPicker(selection = draft, onSelectionChange = { draft = it })
            }
            BuilderPrimaryButton(
                label = "Apply", modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp),
                onClick = { onApply(draft); onDismiss() }
            )
        }
    }
}
