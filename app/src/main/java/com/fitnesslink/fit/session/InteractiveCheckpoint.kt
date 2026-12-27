package com.fitnesslink.fit.session

import android.content.Context
import android.content.SharedPreferences
import com.google.gson.Gson

/**
 * Where a guided session stands (Interactive Mode PRD IM-14), saved at every transition so a switch
 * to the playlist or a crash comes back to the same place. Remaining time is stored as a length,
 * never as a date: time away earns nothing. Port of iOS `InteractiveCheckpoint`.
 */
data class InteractiveCheckpoint(
    val sessionId: String,
    val taskId: String,
    val set: Int,
    val round: Int,
    val isLeftSide: Boolean,
    val stage: Stage,
    /** Time already on the set timer. */
    val elapsedMs: Long,
    val isAwaitingLog: Boolean,
    /** Time left on the preparation / rest clock, and its full length in seconds. */
    val remainingMs: Long,
    val total: Int,
    val interval: IntervalRunner.Snapshot?,
    val activated: Boolean
) {
    enum class Stage { PREPARING, WORKING, RESTING, BLOCK }
}

/** One checkpoint, for the one active session. Device-local; in memory until [attach]ed. */
object InteractiveCheckpointStore {
    private const val PREFS = "fl_interactive_checkpoint"
    private const val KEY = "interactive_session_checkpoint"
    private val gson = Gson()
    private var prefs: SharedPreferences? = null
    private var memory: String? = null

    fun attach(context: Context) {
        if (prefs == null) prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    }

    fun load(sessionId: String): InteractiveCheckpoint? {
        val json = prefs?.getString(KEY, null) ?: memory ?: return null
        val saved = runCatching { gson.fromJson(json, InteractiveCheckpoint::class.java) }.getOrNull() ?: return null
        // Gson fills a field missing from an older record with null whatever its Kotlin type says.
        @Suppress("SENSELESS_COMPARISON")
        if (saved.taskId == null || saved.stage == null) return null
        return saved.takeIf { it.sessionId == sessionId }
    }

    fun save(checkpoint: InteractiveCheckpoint) {
        val json = gson.toJson(checkpoint)
        val store = prefs
        if (store == null) memory = json else store.edit().putString(KEY, json).apply()
    }

    fun clear() {
        memory = null
        prefs?.edit()?.remove(KEY)?.apply()
    }
}
