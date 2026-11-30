package com.fitnesslink.fit.workouts.programming

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.AcUnit
import androidx.compose.material.icons.filled.Eco
import androidx.compose.material.icons.filled.FitnessCenter
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material.icons.filled.Loop
import androidx.compose.material.icons.filled.SelfImprovement
import androidx.compose.material.icons.filled.TrackChanges
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import com.fitnesslink.fit.ui.theme.BlueTheme
import com.fitnesslink.fit.ui.theme.FLPrimary
import com.fitnesslink.fit.ui.theme.OrangeTheme
import com.fitnesslink.fit.ui.theme.PurpleTheme
import java.util.Locale

/**
 * Glyph family for a phase (PRD §4), mirroring the iOS SF Symbols: Warm-Up
 * flame, Strength dumbbell, Exercises list, Core target (scope),
 * Conditioning loop, Cool Down snowflake (figure.cooldown), Mobility
 * flexibility figure, Recovery leaf, custom = stack.
 */
enum class PhaseIconKey {
    WARM_UP, STRENGTH, EXERCISES, CORE, CONDITIONING, COOL_DOWN, MOBILITY, RECOVERY, CUSTOM;

    /** Material glyph. Resolved lazily so the pure catalog stays JVM-testable. */
    val icon: ImageVector
        get() = when (this) {
            WARM_UP -> Icons.Filled.LocalFireDepartment
            STRENGTH -> Icons.Filled.FitnessCenter
            EXERCISES -> Icons.AutoMirrored.Filled.List
            CORE -> Icons.Filled.TrackChanges
            CONDITIONING -> Icons.Filled.Loop
            COOL_DOWN -> Icons.Filled.AcUnit
            MOBILITY -> Icons.Filled.SelfImprovement
            RECOVERY -> Icons.Filled.Eco
            CUSTOM -> Icons.Filled.Layers
        }

    /** Icon-tile tint — brand theme tokens only, same assignment as iOS `PhaseCatalog` (custom phases purple). */
    val tint: Color
        get() = when (this) {
            WARM_UP, CONDITIONING -> OrangeTheme
            STRENGTH, EXERCISES, MOBILITY -> FLPrimary
            CORE, COOL_DOWN -> BlueTheme
            RECOVERY, CUSTOM -> PurpleTheme
        }
}

/**
 * Master Workout PRD §4 — the standard phase list (Add Phase sheet) and the
 * name → icon mapping shared by Builder, Quick Start, Workout Information
 * and Playlist. Port of iOS `PhaseCatalog`.
 */
object PhaseCatalog {
    data class Entry(val name: String, val description: String, val iconKey: PhaseIconKey) {
        val icon: ImageVector get() = iconKey.icon
        val tint: Color get() = iconKey.tint
    }

    /** The 8 standard phases, in Add Phase sheet order, with their one-line descriptions. */
    val standard: List<Entry> = listOf(
        Entry("Warm-Up", "Prepare the body for physical activity.", PhaseIconKey.WARM_UP),
        Entry("Strength", "Resistance-based training.", PhaseIconKey.STRENGTH),
        Entry("Exercises", "General exercise programming.", PhaseIconKey.EXERCISES),
        Entry("Core", "Core strength and stability training.", PhaseIconKey.CORE),
        Entry("Conditioning", "Cardiovascular and metabolic conditioning.", PhaseIconKey.CONDITIONING),
        Entry("Cool Down", "Gradual recovery following training.", PhaseIconKey.COOL_DOWN),
        Entry("Mobility", "Improve movement capacity and range of motion.", PhaseIconKey.MOBILITY),
        Entry("Recovery", "Recovery-focused activities.", PhaseIconKey.RECOVERY)
    )

    /** Sheet section titles. */
    const val MY_PHASES_TITLE = "My Phases"
    const val CUSTOM_PHASE_TITLE = "Custom Phase"

    /** Loose key: lowercase letters only, so "Warm-Up" == "Warmup" == "warm up", "Cool Down" == "Cooldown" (iOS `key`). */
    fun normalized(name: String): String = name.lowercase(Locale.US).filter { it.isLetter() }

    /**
     * The standard entry a phase name refers to (loosely matched; legacy
     * "Main" / "Main Set" / "Workout" → Exercises), else null for a custom phase.
     */
    fun entry(forPhaseNamed: String): Entry? {
        val key = normalized(forPhaseNamed)
        if (key.isEmpty()) return null
        standard.firstOrNull { normalized(it.name) == key }?.let { return it }
        if (key == "main" || key == "mainset" || key == "workout") return standard.first { it.name == "Exercises" }
        return null
    }

    fun isStandard(name: String): Boolean = entry(name) != null

    /** Icon family for any phase name; custom phases get [PhaseIconKey.CUSTOM]. */
    fun iconKey(forPhaseNamed: String): PhaseIconKey = entry(forPhaseNamed)?.iconKey ?: PhaseIconKey.CUSTOM

    /** Glyph for any phase name (custom → stack). */
    fun icon(forPhaseNamed: String): ImageVector = iconKey(forPhaseNamed).icon

    fun tint(forPhaseNamed: String): Color = iconKey(forPhaseNamed).tint

    /** One-line description for a standard phase, null for custom ones. */
    fun description(forPhaseNamed: String): String? = entry(forPhaseNamed)?.description

    /** "1 exercise" / "6 exercises" for the phase card header. */
    fun exerciseCountLine(count: Int): String = ProgrammingSummary.plural(count, "exercise")
}
