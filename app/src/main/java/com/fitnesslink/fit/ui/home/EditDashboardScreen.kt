package com.fitnesslink.fit.ui.home

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddCircle
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.RemoveCircle
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fitnesslink.fit.home.DashboardCardContent
import com.fitnesslink.fit.home.DashboardCardID
import com.fitnesslink.fit.home.DashboardCardProvider
import com.fitnesslink.fit.home.HomeDashboardStore
import com.fitnesslink.fit.model.ProgressCategory
import com.fitnesslink.fit.ui.profile.charts.reportThemeColor
import com.fitnesslink.fit.ui.progress.ProgressBarAction
import com.fitnesslink.fit.ui.progress.ProgressTitleBar
import com.fitnesslink.fit.ui.progress.progressIcon
import com.fitnesslink.fit.ui.theme.FLPrimary
import com.fitnesslink.fit.ui.theme.FLTheme
import kotlinx.coroutines.launch

/**
 * Edit Dashboard (Home Dashboard PRD §14.3, HD-UI-015A; iOS
 * `EditDashboardView`). Every change lives in a draft until Save Dashboard
 * (HD-CU-034); leaving with changes asks first (HD-CU-035); a failed save
 * keeps the draft for a retry (HD-CU-028). Reordering uses up/down arrows,
 * like Customize Quick Stats, which also serve as the accessible alternative
 * to drag-and-drop (HD-CU-017).
 *
 * @param startInLibrary opened from the Add Card placeholder / empty state:
 *   go straight to Add Cards with the saved cards as the starting draft.
 */
@Composable
fun EditDashboardScreen(startInLibrary: Boolean, onClose: () -> Unit) {
    val saved = remember { HomeDashboardStore.cards }
    var draftRaw by rememberSaveable { mutableStateOf(saved.map { it.rawValue }) }
    val draft = draftRaw.mapNotNull { DashboardCardID.fromRaw(it) }
    var showLibrary by rememberSaveable { mutableStateOf(startInLibrary) }
    var isSaving by remember { mutableStateOf(false) }
    var saveFailed by remember { mutableStateOf(false) }
    var showUnsaved by remember { mutableStateOf(false) }
    var showRestore by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val isDirty = draft != saved

    fun update(list: List<DashboardCardID>) { draftRaw = list.map { it.rawValue } }

    fun save() {
        if (isSaving) return
        isSaving = true
        scope.launch {
            val ok = runCatching { HomeDashboardStore.save(draft) }.isSuccess
            isSaving = false
            if (ok) onClose() else saveFailed = true
        }
    }

    fun cancel() { if (isDirty) showUnsaved = true else onClose() }

    if (showLibrary) {
        BackHandler { showLibrary = false }
        AddDashboardCardsScreen(draft = draft, onChange = ::update, onDone = { showLibrary = false })
    } else {
        BackHandler(enabled = !isSaving) { cancel() }
        Column(modifier = Modifier.fillMaxSize().background(FLTheme.colors.background)) {
            ProgressTitleBar("Edit Dashboard", onBack = { if (!isSaving) cancel() })
            LazyColumn(modifier = Modifier.weight(1f), contentPadding = PaddingValues(bottom = 16.dp)) {
                item {
                    Column(modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        SelectionCounter(draft.size)
                        Text("Rearrange your cards in the order you want them to appear.", fontSize = 12.sp, color = FLTheme.colors.textSecondary)
                    }
                }
                if (draft.isEmpty()) {
                    item {
                        Text(
                            "No cards selected. Your dashboard will be empty until you add cards.",
                            fontSize = 14.sp,
                            color = FLTheme.colors.textSecondary,
                            modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)
                        )
                    }
                }
                itemsIndexed(draft, key = { _, card -> card.rawValue }) { index, card ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(FLTheme.colors.surface)
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        RoundAction(Icons.Filled.RemoveCircle, "Remove ${card.title}", FLTheme.colors.danger) { update(draft - card) }
                        Icon(progressIcon(card.icon), contentDescription = null, tint = reportThemeColor(card.color), modifier = Modifier.size(20.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(card.title, fontSize = 15.sp, color = FLTheme.colors.textPrimary)
                            Text(card.periodLabel, fontSize = 12.sp, color = FLTheme.colors.textSecondary)
                        }
                        RoundAction(Icons.Filled.KeyboardArrowUp, "Move ${card.title} up", FLTheme.colors.textSecondary, enabled = index > 0) {
                            update(draft.toMutableList().apply { add(index - 1, removeAt(index)) })
                        }
                        RoundAction(Icons.Filled.KeyboardArrowDown, "Move ${card.title} down", FLTheme.colors.textSecondary, enabled = index < draft.lastIndex) {
                            update(draft.toMutableList().apply { add(index + 1, removeAt(index)) })
                        }
                    }
                }
                item {
                    Column(modifier = Modifier.padding(top = 20.dp).background(FLTheme.colors.surface)) {
                        Row(
                            modifier = Modifier.fillMaxWidth().clickable { showLibrary = true }.padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(Icons.Filled.AddCircle, contentDescription = null, tint = FLPrimary, modifier = Modifier.size(24.dp))
                            Text("Add Cards", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = FLPrimary)
                        }
                        Text(
                            "Restore Default Dashboard",
                            fontSize = 15.sp,
                            color = FLPrimary,
                            modifier = Modifier.fillMaxWidth().clickable { showRestore = true }.padding(horizontal = 16.dp, vertical = 14.dp)
                        )
                    }
                }
                item {
                    Text(
                        "Removing a card never deletes your workouts, nutrition, health records, goals or habits.",
                        fontSize = 12.sp,
                        color = FLTheme.colors.textSecondary,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)
                    )
                }
            }
            BottomButton(if (isSaving) null else "Save Dashboard", enabled = !isSaving) { save() }
        }
    }

    if (showUnsaved) {
        AlertDialog(
            onDismissRequest = { showUnsaved = false },
            title = { Text("Unsaved Changes") },
            text = { Text("You have unsaved changes to your dashboard. Would you like to save them before leaving?") },
            // All three choices stay visible (HD-CU-035).
            confirmButton = {
                Column(horizontalAlignment = Alignment.End) {
                    TextButton(onClick = { showUnsaved = false; save() }) { Text("Save Changes", color = FLPrimary) }
                    TextButton(onClick = { showUnsaved = false; onClose() }) { Text("Discard Changes", color = FLTheme.colors.danger) }
                    TextButton(onClick = { showUnsaved = false }) { Text("Continue Editing", color = FLPrimary) }
                }
            }
        )
    }
    if (showRestore) {
        AlertDialog(
            onDismissRequest = { showRestore = false },
            title = { Text("Restore Default Dashboard?") },
            text = { Text("Replaces your selection with four recommended cards based on your current goals. Nothing is saved until you tap Save Dashboard.") },
            confirmButton = {
                TextButton(onClick = {
                    showRestore = false
                    scope.launch { update(HomeDashboardStore.recommendedDefaults()) }
                }) { Text("Restore Defaults", color = FLPrimary) }
            },
            dismissButton = { TextButton(onClick = { showRestore = false }) { Text("Cancel", color = FLPrimary) } }
        )
    }
    if (saveFailed) {
        AlertDialog(
            onDismissRequest = { saveFailed = false },
            title = { Text("Couldn't save your dashboard") },
            text = { Text("Your changes are still here. Check your connection and try again.") },
            confirmButton = { TextButton(onClick = { saveFailed = false; save() }) { Text("Retry", color = FLPrimary) } },
            dismissButton = { TextButton(onClick = { saveFailed = false }) { Text("Cancel", color = FLPrimary) } }
        )
    }
}

// MARK: - Add Cards library (§14.4, HD-UI-016B)

/**
 * Mirrors All Stats: category headings (no filter tabs), metric-specific
 * icons, two-column cards with live values, search and the selected-card
 * counter. Newly selected cards are appended (HD-CU-018).
 */
@Composable
private fun AddDashboardCardsScreen(draft: List<DashboardCardID>, onChange: (List<DashboardCardID>) -> Unit, onDone: () -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    var previews by remember { mutableStateOf<Map<DashboardCardID, DashboardCardContent>>(emptyMap()) }
    LaunchedEffect(Unit) { previews = DashboardCardProvider.content(DashboardCardID.released) }

    val isFull = draft.size >= DashboardCardID.MAX_SELECTED
    val terms = query.lowercase().split(" ").filter { it.isNotBlank() }
    val matches = DashboardCardID.released.filter { card -> terms.all { card.searchTerms.contains(it) } }

    fun toggle(card: DashboardCardID) {
        if (card in draft) onChange(draft - card) else if (!isFull) onChange(draft + card)
    }

    Column(modifier = Modifier.fillMaxSize().background(FLTheme.colors.background)) {
        ProgressTitleBar("Add Cards", onBack = onDone) { ProgressBarAction("Done", onDone) }
        // Search field.
        Row(
            modifier = Modifier
                .padding(horizontal = 20.dp, vertical = 8.dp)
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(FLTheme.colors.surface)
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(Icons.Filled.Search, contentDescription = null, tint = FLTheme.colors.textSecondary, modifier = Modifier.size(20.dp))
            Box(Modifier.weight(1f)) {
                if (query.isEmpty()) Text("Search dashboard cards", fontSize = 15.sp, color = FLTheme.colors.textTertiary)
                BasicTextField(
                    value = query,
                    onValueChange = { query = it },
                    singleLine = true,
                    textStyle = TextStyle(fontSize = 15.sp, color = FLTheme.colors.textPrimary),
                    cursorBrush = SolidColor(FLPrimary),
                    modifier = Modifier.fillMaxWidth().semantics { contentDescription = "Search dashboard cards" }
                )
            }
        }
        // Counter stays visible while browsing (HD-CU-033).
        Column(modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp)) {
            SelectionCounter(draft.size)
            if (isFull) Text("Remove a selected card before adding another.", fontSize = 12.sp, color = FLTheme.colors.textSecondary)
        }
        Column(
            modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            if (matches.isEmpty()) {
                Column(Modifier.fillMaxWidth().padding(top = 40.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(Icons.Filled.Search, contentDescription = null, tint = FLTheme.colors.textSecondary, modifier = Modifier.size(24.dp))
                    Text("No Cards Found", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = FLTheme.colors.textPrimary)
                    Text("Try a different metric name.", fontSize = 13.sp, color = FLTheme.colors.textSecondary)
                }
            }
            ProgressCategory.entries.forEach { category ->
                val cards = matches.filter { it.category == category }
                if (cards.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(category.title, fontSize = 17.sp, fontWeight = FontWeight.Bold, color = FLTheme.colors.textPrimary, modifier = Modifier.semantics { heading() })
                        cards.chunked(2).forEach { row ->
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                row.forEach { card ->
                                    LibraryCard(
                                        card = card,
                                        content = previews[card] ?: DashboardCardContent.LOADING,
                                        isSelected = card in draft,
                                        isDisabled = isFull && card !in draft,
                                        modifier = Modifier.weight(1f)
                                    ) { toggle(card) }
                                }
                                if (row.size == 1) Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
        }
        BottomButton("Done · ${draft.size} selected", enabled = true, onClick = onDone)
    }
}

@Composable
private fun LibraryCard(
    card: DashboardCardID,
    content: DashboardCardContent,
    isSelected: Boolean,
    isDisabled: Boolean,
    modifier: Modifier,
    onTap: () -> Unit
) {
    val preview = when {
        content.status == DashboardCardContent.Status.LOADING -> " "
        content.value != null -> content.value
        content.cells.isNotEmpty() -> content.cells.first().value
        else -> "—"
    }
    Row(
        modifier = modifier
            .heightIn(min = 92.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(FLTheme.colors.surface)
            .border(1.5.dp, if (isSelected) FLPrimary else androidx.compose.ui.graphics.Color.Transparent, RoundedCornerShape(12.dp))
            .clickable(enabled = !isDisabled, onClick = onTap)
            .alpha(if (isDisabled) 0.45f else 1f)
            .semantics {
                contentDescription = "${card.title}, ${card.periodLabel}"
                selected = isSelected
                stateDescription = when {
                    isSelected -> "Selected"
                    isDisabled -> "Unavailable, eight cards selected"
                    else -> "Not selected"
                }
            }
            .padding(12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(progressIcon(card.icon), contentDescription = null, tint = reportThemeColor(card.color), modifier = Modifier.size(20.dp))
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(card.title, fontSize = 12.sp, color = FLTheme.colors.textSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(preview, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = FLTheme.colors.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(card.periodLabel, fontSize = 11.sp, color = FLTheme.colors.textSecondary)
        }
        // Shape + colour, so selection never relies on colour alone (HD-UX-005).
        Icon(
            if (isSelected) Icons.Filled.CheckCircle else Icons.Filled.RadioButtonUnchecked,
            contentDescription = null,
            tint = if (isSelected) FLPrimary else FLTheme.colors.textTertiary,
            modifier = Modifier.size(22.dp)
        )
    }
}

/** "4 of 8 cards selected · 4 available" (HD-CU-004 / HD-CU-011). */
@Composable
private fun SelectionCounter(selected: Int) {
    Row(modifier = Modifier.fillMaxWidth()) {
        Text(
            "$selected of ${DashboardCardID.MAX_SELECTED} cards selected",
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            color = FLTheme.colors.textPrimary
        )
        Spacer(Modifier.weight(1f))
        Text("${DashboardCardID.MAX_SELECTED - selected} available", fontSize = 13.sp, color = FLTheme.colors.textSecondary)
    }
}

/** Primary button pinned to the bottom (existing CTA colours: FLPrimary fill, onBrand text). */
@Composable
private fun BottomButton(label: String?, enabled: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .background(FLTheme.colors.surface)
            .navigationBarsPadding()
            .padding(horizontal = 20.dp, vertical = 8.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(FLPrimary)
                .clickable(enabled = enabled, onClick = onClick)
                .padding(vertical = 15.dp),
            contentAlignment = Alignment.Center
        ) {
            if (label == null) {
                CircularProgressIndicator(color = FLTheme.colors.onBrand, strokeWidth = 2.dp, modifier = Modifier.size(20.dp))
            } else {
                Text(label, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = FLTheme.colors.onBrand, textAlign = TextAlign.Center)
            }
        }
    }
}

@Composable
private fun RoundAction(icon: ImageVector, description: String, tint: androidx.compose.ui.graphics.Color, enabled: Boolean = true, onClick: () -> Unit) {
    Box(
        modifier = Modifier.size(36.dp).clip(CircleShape).clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription = description, tint = if (enabled) tint else tint.copy(alpha = 0.3f), modifier = Modifier.size(24.dp))
    }
}
