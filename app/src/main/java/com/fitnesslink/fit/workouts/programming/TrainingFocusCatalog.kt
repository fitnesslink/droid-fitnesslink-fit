package com.fitnesslink.fit.workouts.programming

import android.content.Context
import androidx.core.content.edit
import com.google.gson.Gson
import com.google.gson.JsonArray
import com.google.gson.JsonParser
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Master Workout PRD §2 — the training focus taxonomy shared by Workout
 * Builder step 1 and Quick Start. Port of iOS `TrainingFocusCatalog`.
 *
 * Custom focuses live in SharedPreferences under [CUSTOM_KEY]
 * (`customTrainingFocuses`, same key as iOS UserDefaults) as a JSON string
 * array: most-recent first, at most [MAX_CUSTOM], deduped case-insensitively,
 * never containing a preset. The list logic is pure ([inserting], [decode],
 * [encode], [options]) so it is unit-tested without Android.
 */
object TrainingFocusCatalog {
    /** Presets in display order; "+ Custom Focus" is the UI's own button after these. */
    val presets: List<String> = listOf(
        "Full Body", "Upper Body", "Lower Body", "Push", "Pull", "Chest", "Back", "Shoulders",
        "Arms", "Quads", "Glutes", "Posterior Chain", "Core", "Cardio", "Mobility", "Recovery"
    )

    const val PREFS = "fl_training_focus"
    const val CUSTOM_KEY = "customTrainingFocuses"
    const val MAX_CUSTOM = 20
    /** Custom focus text limit (the prompt's max length). */
    const val MAX_LENGTH = 40

    // Sheet copy (PRD §2).
    const val SHEET_TITLE = "What Are We Training?"
    const val SHEET_SUBTITLE = "Select the primary focus of your workout."
    const val CUSTOM_BUTTON_TITLE = "+ Custom Focus"

    /** The preset spelled as in [presets] when [label] names one (any case), else null. */
    fun preset(label: String): String? = presets.firstOrNull { it.equals(label.trim(), ignoreCase = true) }

    fun isPreset(label: String): Boolean = preset(label) != null

    /** Trimmed and capped at [MAX_LENGTH] (iOS `addCustom`); null when blank. A preset comes back in its canonical spelling. */
    fun normalize(raw: String): String? {
        val label = raw.trim().take(MAX_LENGTH)
        if (label.isEmpty()) return null
        return preset(label) ?: label
    }

    /**
     * Pure list update: [label] moves to the front, case-insensitive
     * duplicates dropped, capped at [MAX_CUSTOM]. Presets and blanks leave
     * the list unchanged.
     */
    fun inserting(label: String, into: List<String>): List<String> {
        val value = normalize(label) ?: return into
        if (isPreset(value)) return into
        val rest = into.filter { !it.equals(value, ignoreCase = true) }
        return (listOf(value) + rest).take(MAX_CUSTOM)
    }

    /** JSON string array → list (non-strings, blanks and presets dropped, deduped, capped). Malformed → empty. */
    fun decode(json: String?): List<String> {
        if (json.isNullOrBlank()) return emptyList()
        val array = runCatching { JsonParser.parseString(json) }.getOrNull()?.takeIf { it.isJsonArray }?.asJsonArray ?: return emptyList()
        val out = mutableListOf<String>()
        for (e in array) {
            val s = e.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }?.asString?.let(::normalize) ?: continue
            if (isPreset(s) || out.any { it.equals(s, ignoreCase = true) }) continue
            out.add(s)
            if (out.size == MAX_CUSTOM) break
        }
        return out
    }

    fun encode(list: List<String>): String = Gson().toJson(JsonArray().apply { list.forEach { add(it) } })

    /**
     * Everything the selector offers, in order: presets, then saved custom
     * focuses, then distinct non-preset focuses from the user's own workouts
     * (`DatabaseManager.workoutTrainingFocuses()`), deduped case-insensitively.
     */
    fun options(custom: List<String>, fromWorkouts: List<String> = emptyList()): List<String> {
        val out = presets.toMutableList()
        for (raw in custom + fromWorkouts) {
            val value = normalize(raw) ?: continue
            if (out.none { it.equals(value, ignoreCase = true) }) out.add(value)
        }
        return out
    }

    /** Custom options to show after the presets: saved customs plus any non-preset focus already used on the user's own workouts. */
    fun customOptions(custom: List<String>, fromWorkouts: List<String> = emptyList()): List<String> =
        options(custom, fromWorkouts).drop(presets.size)

    /** [customOptions] reading the saved list from SharedPreferences. */
    fun customOptions(context: Context, fromWorkouts: List<String> = emptyList()): List<String> =
        customOptions(customFocuses(context), fromWorkouts)

    /** Quick Start initial title (QS-03): `"Full Body · Nov 29"`; a blank focus → `"Workout · Nov 29"`. */
    fun quickStartTitle(focus: String, on: Date = Date()): String {
        val day = SimpleDateFormat("MMM d", Locale.US).format(on)
        val trimmed = focus.trim()
        return if (trimmed.isEmpty()) "Workout · $day" else "$trimmed · $day"
    }

    // MARK: - SharedPreferences

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Saved custom focuses, most recent first. */
    fun customFocuses(context: Context): List<String> = decode(prefs(context).getString(CUSTOM_KEY, null))

    /**
     * Save a user-typed focus for future selection and return the label to
     * apply (a typed preset returns the preset and isn't stored). Null when blank.
     */
    fun addCustom(context: Context, raw: String): String? {
        val value = normalize(raw) ?: return null
        if (isPreset(value)) return value
        val updated = inserting(value, customFocuses(context))
        prefs(context).edit { putString(CUSTOM_KEY, encode(updated)) }
        return value
    }

    /** Drop one saved custom focus (case-insensitive). */
    fun removeCustom(context: Context, label: String) {
        val updated = customFocuses(context).filter { !it.equals(label.trim(), ignoreCase = true) }
        prefs(context).edit { putString(CUSTOM_KEY, encode(updated)) }
    }
}
