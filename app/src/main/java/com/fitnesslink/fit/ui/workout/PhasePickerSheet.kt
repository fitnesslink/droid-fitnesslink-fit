package com.fitnesslink.fit.ui.workout

import com.fitnesslink.fit.ui.theme.FLTheme
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.ui.graphics.vector.ImageVector
import com.fitnesslink.fit.workouts.programming.PhaseCatalog
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fitnesslink.fit.model.api.AvailableWorkoutPhase
import com.fitnesslink.fit.network.ApiClient
import com.fitnesslink.fit.network.NetworkMonitor
import com.fitnesslink.fit.network.dto.WorkoutPhaseTemplate
import com.fitnesslink.fit.network.dto.WorkoutPhaseTemplateSummary
import com.fitnesslink.fit.ui.theme.BlueTheme
import com.fitnesslink.fit.ui.theme.FLPrimary
import com.fitnesslink.fit.ui.theme.PurpleTheme
import com.fitnesslink.fit.workouts.WorkoutPhaseStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

/**
 * Add Phase sheet (Master Workout PRD §8.2, mock p3 left, contract §4): the 8
 * standard phases with icon + one-line description ([onPickStandard] maps
 * each to the system phase by `PhaseCatalog` key — prod's "Warmup" is the
 * Warm-Up row — else the user's phase of that name, else creates one), then
 * My Phases (user phases with rename + delete, and saved phase templates),
 * then Custom Phase (create + attach). Picking attaches the phase and the
 * builder expands it (PH-03).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PhasePickerSheet(
    alreadyAttachedIds: Set<String>,
    attachedPhaseNames: List<String> = emptyList(),
    onPickStandard: (PhaseCatalog.Entry) -> Unit,
    onPick: (AvailableWorkoutPhase) -> Unit,
    onPickTemplate: ((WorkoutPhaseTemplate) -> Unit)? = null,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    val available by WorkoutPhaseStore.available.collectAsState()
    val attachedKeys = attachedPhaseNames.map { PhaseCatalog.normalized(it) }.toSet()
    // Standard names are offered by the rows above; My Phases lists everything else.
    val myPhases = available.filter { !PhaseCatalog.isStandard(it.name) || PhaseCatalog.entry(it.name)?.let { e -> PhaseCatalog.normalized(e.name) != PhaseCatalog.normalized(it.name) } == true }
        .sortedWith(compareBy({ it.isSystem.not() }, { it.name.lowercase(Locale.US) }))

    var newPhaseName by remember { mutableStateOf("") }
    var showCustomField by remember { mutableStateOf(false) }
    var inlineError by remember { mutableStateOf<String?>(null) }
    var isCreating by remember { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<AvailableWorkoutPhase?>(null) }
    var renameDraft by remember { mutableStateOf("") }
    var deleteTarget by remember { mutableStateOf<AvailableWorkoutPhase?>(null) }
    var deleteAlertMessage by remember { mutableStateOf<String?>(null) }
    var templates by remember { mutableStateOf<List<WorkoutPhaseTemplateSummary>>(emptyList()) }
    var loadingTemplateId by remember { mutableStateOf<String?>(null) }
    var templateError by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        WorkoutPhaseStore.refresh()
        if (onPickTemplate != null && NetworkMonitor.isConnected.value) {
            templates = withContext(Dispatchers.IO) { runCatching { ApiClient.workoutPhaseApi.listTemplates() }.getOrNull() } ?: templates
        }
    }

    /** Custom Phase: reuse the user's phase of that name when it exists, else create it; then attach. */
    fun createCustom() {
        val name = newPhaseName.trim()
        if (name.isEmpty() || isCreating) return
        inlineError = null
        PhaseCatalog.standard.firstOrNull { PhaseCatalog.normalized(it.name) == PhaseCatalog.normalized(name) }?.let {
            onPickStandard(it); onDismiss(); return
        }
        available.firstOrNull { it.name.equals(name, ignoreCase = true) }?.let { onPick(it); onDismiss(); return }
        isCreating = true
        scope.launch {
            try {
                val id = WorkoutPhaseStore.create(name)
                onPick(AvailableWorkoutPhase(id = id, name = name, sortOrder = 0, isSystem = false))
                newPhaseName = ""
                onDismiss()
            } catch (e: Exception) {
                inlineError = e.message ?: "Couldn't create the phase."
            } finally {
                isCreating = false
            }
        }
    }

    renameTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            title = { Text("Rename Phase") },
            text = { OutlinedTextField(value = renameDraft, onValueChange = { renameDraft = it }, singleLine = true, label = { Text("Phase name") }) },
            confirmButton = {
                TextButton(onClick = {
                    val name = renameDraft.trim()
                    renameTarget = null
                    if (name.isNotEmpty() && name != target.name) scope.launch { runCatching { WorkoutPhaseStore.rename(target.id, name) } }
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { renameTarget = null }) { Text("Cancel") } }
        )
    }
    deleteTarget?.takeIf { deleteAlertMessage == null }?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("Delete Phase?") },
            text = { Text("\"${target.name}\" will be removed from your phases.") },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch {
                        try {
                            WorkoutPhaseStore.deletePhase(target.id)
                            deleteTarget = null
                        } catch (e: WorkoutPhaseStore.PhaseError.InUse) {
                            deleteAlertMessage = "\"${target.name}\" is attached to one or more workouts. Remove it from those workouts before deleting."
                        } catch (e: Exception) {
                            deleteAlertMessage = e.message ?: "Couldn't delete the phase."
                        }
                    }
                }) { Text("Delete", color = FLTheme.colors.danger) }
            },
            dismissButton = { TextButton(onClick = { deleteTarget = null }) { Text("Cancel") } }
        )
    }
    deleteAlertMessage?.let { msg ->
        AlertDialog(
            onDismissRequest = { deleteAlertMessage = null; deleteTarget = null },
            title = { Text("Phase In Use") },
            text = { Text(msg) },
            confirmButton = { TextButton(onClick = { deleteAlertMessage = null; deleteTarget = null }) { Text("OK") } }
        )
    }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState, containerColor = FLTheme.colors.background, contentColor = FLTheme.colors.textPrimary) {
        LazyColumn(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
            item {
                Column(modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("Add Phase", fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    Text("Choose a phase type to organize your workout.", fontSize = 13.sp, color = FLTheme.colors.textSecondary)
                }
            }
            items(PhaseCatalog.standard, key = { "std-${it.name}" }) { entry ->
                CatalogPhaseRow(
                    icon = entry.icon, tint = entry.tint, title = entry.name, subtitle = entry.description,
                    isAttached = attachedKeys.contains(PhaseCatalog.normalized(entry.name)),
                    onClick = { onPickStandard(entry); onDismiss() }
                )
            }
            if (myPhases.isNotEmpty() || (onPickTemplate != null && templates.isNotEmpty())) {
                item { SectionHeader(PhaseCatalog.MY_PHASES_TITLE) }
            }
            items(myPhases, key = { "mine-${it.id}" }) { phase ->
                PhaseRow(
                    phase, alreadyAttachedIds.contains(phase.id.lowercase(Locale.US)),
                    onPick = { onPick(phase); onDismiss() },
                    onRename = if (phase.isSystem) null else ({ renameTarget = phase; renameDraft = phase.name }),
                    onDelete = if (phase.isSystem) null else ({ deleteTarget = phase })
                )
            }
            if (onPickTemplate != null && templates.isNotEmpty()) {
                item { Text("Templates", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = FLTheme.colors.textTertiary, modifier = Modifier.padding(top = 6.dp, bottom = 4.dp)) }
                items(templates, key = { "tpl-${it.id}" }) { template ->
                    Row(
                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(FLTheme.colors.surface)
                            .clickable(enabled = loadingTemplateId == null) {
                                templateError = null
                                loadingTemplateId = template.id
                                scope.launch {
                                    try {
                                        val full = withContext(Dispatchers.IO) { ApiClient.workoutPhaseApi.getTemplate(template.id) }
                                        onPickTemplate(full)
                                        onDismiss()
                                    } catch (_: Exception) {
                                        templateError = "Couldn't load \"${template.name}\". Please try again."
                                    } finally {
                                        loadingTemplateId = null
                                    }
                                }
                            }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(Icons.Filled.Layers, contentDescription = null, tint = PurpleTheme, modifier = Modifier.size(18.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(template.name, fontSize = 15.sp, color = FLTheme.colors.textPrimary)
                            Text(if (template.taskCount == 1) "1 item" else "${template.taskCount} items", fontSize = 12.sp, color = FLTheme.colors.textSecondary)
                        }
                        if (loadingTemplateId == template.id) CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                        else if (template.isSystem) PickerBadge("System", FLPrimary)
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                }
                templateError?.let { item { Text(it, fontSize = 12.sp, color = FLTheme.colors.danger) } }
            }
            item {
                Spacer(Modifier.height(8.dp))
                CatalogPhaseRow(
                    icon = PhaseCatalog.icon(""), tint = PhaseCatalog.tint(""), title = PhaseCatalog.CUSTOM_PHASE_TITLE,
                    subtitle = "Create a personalized workout phase (e.g. Skill, Power, Technique).", isAttached = false,
                    onClick = { showCustomField = !showCustomField }
                )
                if (showCustomField) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 4.dp)) {
                        OutlinedTextField(
                            value = newPhaseName, onValueChange = { newPhaseName = it }, placeholder = { Text("Phase name, e.g. Power") },
                            singleLine = true, modifier = Modifier.weight(1f)
                        )
                        if (isCreating) CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
                        else TextButton(enabled = newPhaseName.isNotBlank(), onClick = { createCustom() }) {
                            Text("Add", fontWeight = FontWeight.SemiBold, color = if (newPhaseName.isBlank()) FLTheme.colors.textTertiary else FLPrimary)
                        }
                    }
                }
                inlineError?.let { Text(it, fontSize = 12.sp, color = FLTheme.colors.danger, modifier = Modifier.padding(top = 4.dp)) }
                Spacer(modifier = Modifier.height(32.dp))
            }
        }
    }
}

@Composable
private fun CatalogPhaseRow(icon: ImageVector, tint: Color, title: String, subtitle: String, isAttached: Boolean, onClick: () -> Unit) {
    Column {
        Row(
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(FLTheme.colors.surface)
                .clickable(enabled = !isAttached, onClick = onClick).padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(modifier = Modifier.size(36.dp).clip(RoundedCornerShape(9.dp)).background(tint.copy(alpha = 0.15f)), contentAlignment = Alignment.Center) {
                Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(20.dp))
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(title, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = if (isAttached) FLTheme.colors.textSecondary else FLTheme.colors.textPrimary)
                Text(subtitle, fontSize = 12.sp, color = FLTheme.colors.textSecondary)
            }
            if (isAttached) Text("Added", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = FLTheme.colors.textSecondary)
            else Icon(Icons.Filled.KeyboardArrowRight, contentDescription = null, tint = FLTheme.colors.textTertiary)
        }
        Spacer(modifier = Modifier.height(6.dp))
    }
}

@Composable
private fun SectionHeader(title: String) {
    Text(title, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = FLTheme.colors.textSecondary, modifier = Modifier.padding(top = 14.dp, bottom = 6.dp))
}

@Composable
private fun PickerBadge(text: String, color: Color) {
    Text(
        text, fontSize = 10.sp, fontWeight = FontWeight.SemiBold, color = color,
        modifier = Modifier.clip(RoundedCornerShape(4.dp)).background(color.copy(alpha = 0.1f)).padding(horizontal = 6.dp, vertical = 2.dp)
    )
}

@Composable
private fun PhaseRow(
    phase: AvailableWorkoutPhase, isAttached: Boolean, onPick: () -> Unit,
    onRename: (() -> Unit)? = null, onDelete: (() -> Unit)? = null
) {
    Column {
        Row(
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(FLTheme.colors.surface)
                .clickable(enabled = !isAttached, onClick = onPick).padding(horizontal = 12.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(PhaseCatalog.icon(phase.name), contentDescription = null, tint = PhaseCatalog.tint(phase.name), modifier = Modifier.size(18.dp))
            Text(phase.name, fontSize = 15.sp, color = if (isAttached) FLTheme.colors.textSecondary else FLTheme.colors.textPrimary, modifier = Modifier.weight(1f))
            if (isAttached) Text("Added", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = FLTheme.colors.textSecondary)
            else if (!phase.isSystem) PickerBadge("Custom", BlueTheme)
            if (onRename != null) Icon(Icons.Filled.Edit, contentDescription = "Rename", tint = FLTheme.colors.textTertiary, modifier = Modifier.size(18.dp).clickable(onClick = onRename))
            if (onDelete != null) Icon(Icons.Filled.Delete, contentDescription = "Delete", tint = FLTheme.colors.textTertiary, modifier = Modifier.size(18.dp).clickable(onClick = onDelete))
        }
        Spacer(modifier = Modifier.height(4.dp))
    }
}
