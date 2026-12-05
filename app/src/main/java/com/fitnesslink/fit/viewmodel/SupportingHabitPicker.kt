package com.fitnesslink.fit.viewmodel

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.fitnesslink.fit.model.GoalType
import com.fitnesslink.fit.model.HabitCatalog
import com.fitnesslink.fit.model.HabitCatalogEntry
import com.fitnesslink.fit.model.HabitDraft
import com.fitnesslink.fit.model.HabitIdentity

/**
 * Selection + per-habit configuration state for supporting habits (Goals PRD
 * 2.0 §7.1–§7.2), shared by the goal setup flow and Manage Habits' add flow.
 * Nothing is pre-selected (HAB-01). [drafts] stays in display order —
 * catalog order, then custom habits in the order they were added — which is
 * also the "Configure Habit i of N" order.
 */
class SupportingHabitPicker(
    category: GoalType? = null,
    /** Normalized titles already linked to the goal (Manage's add flow hides those catalog rows). */
    private val excludedTitles: Set<String> = emptySet()
) {
    var category by mutableStateOf(category)
    val drafts = mutableStateListOf<HabitDraft>()
    var customName by mutableStateOf("")
    var customDescription by mutableStateOf("")
    var isAddingCustom by mutableStateOf(false)
    private var customCount = 0

    /** Catalog rows for the category, minus habits the goal already links. */
    val options: List<HabitCatalogEntry>
        get() = category?.let { HabitCatalog.recommendations(it) }.orEmpty()
            .filter { HabitIdentity.normalizedTitle(it.title) !in excludedTitles }

    val customDrafts: List<HabitDraft> get() = drafts.filter { it.catalogKey == null }

    fun isSelected(entry: HabitCatalogEntry): Boolean = drafts.any { it.catalogKey == entry.key }

    fun toggle(entry: HabitCatalogEntry) {
        val index = drafts.indexOfFirst { it.catalogKey == entry.key }
        if (index >= 0) {
            drafts.removeAt(index)
            return
        }
        val order = options.indexOfFirst { it.key == entry.key }.coerceAtLeast(0)
        insertOrdered(HabitDraft.fromCatalog(entry, order))
    }

    val canAddCustom: Boolean
        get() {
            if (!HabitCatalog.isValidCustomName(customName)) return false
            val key = HabitIdentity.normalizedTitle(customName)
            return drafts.none { HabitIdentity.normalizedTitle(it.title) == key } && key !in excludedTitles
        }

    /** Adds the inline custom habit (name 1–40 chars, optional description, manual completion only). */
    fun addCustom(): Boolean {
        if (!canAddCustom) return false
        // A custom name that matches a catalog option selects that option instead of duplicating it.
        val key = HabitIdentity.normalizedTitle(customName)
        val catalogMatch = options.firstOrNull { HabitIdentity.normalizedTitle(it.title) == key }
        if (catalogMatch != null) {
            if (!isSelected(catalogMatch)) toggle(catalogMatch)
        } else {
            customCount += 1
            insertOrdered(HabitDraft(title = customName.trim(), description = customDescription.trim(), order = 100 + customCount))
        }
        customName = ""
        customDescription = ""
        isAddingCustom = false
        return true
    }

    fun remove(draft: HabitDraft) {
        drafts.removeAll { it.id == draft.id }
    }

    fun update(index: Int, draft: HabitDraft) {
        if (index in drafts.indices) drafts[index] = draft
    }

    fun reset() {
        drafts.clear()
        customName = ""
        customDescription = ""
        isAddingCustom = false
    }

    private fun insertOrdered(draft: HabitDraft) {
        val at = drafts.indexOfFirst { it.order > draft.order }
        if (at < 0) drafts.add(draft) else drafts.add(at, draft)
    }
}
