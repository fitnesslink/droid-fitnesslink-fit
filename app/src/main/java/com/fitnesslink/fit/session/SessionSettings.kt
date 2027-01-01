package com.fitnesslink.fit.session

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Local user preferences for session cues (port of iOS `SettingsStore`'s session half). Backed by
 * `SharedPreferences` once [attach]ed (the session screens attach on first composition); until then
 * the in-memory defaults apply. Device-level, never synced.
 */
object SessionSettings {
    private const val PREFS = "fl_session_settings"
    private const val KEY_CUES = "interval_cues_enabled"
    private const val KEY_VOICE = "interval_voice_cues_enabled"
    private const val KEY_HAPTICS = "interval_haptics_enabled"
    private const val KEY_VIDEO_AUDIO = "session_video_audio_enabled"
    private const val KEY_HINT = "playlist_interactive_hint_announced"
    private const val KEY_COACH_VOICE = "coach_voice_identifier"
    private const val KEY_DUCK_MUSIC = "interval_duck_music_enabled"

    private var prefs: SharedPreferences? = null
    /** Application context captured by [attach]; used for best-effort device-calendar mirroring. */
    var appContext: Context? = null
        private set
    private val _version = MutableStateFlow(0)
    /** Bumped on every write so Compose readers refresh. */
    val version: StateFlow<Int> = _version.asStateFlow()

    fun attach(context: Context) {
        if (appContext == null) appContext = context.applicationContext
        if (prefs == null) prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    }

    private fun bool(key: String, default: Boolean): Boolean = prefs?.getBoolean(key, default) ?: default
    private fun put(key: String, value: Boolean) { prefs?.edit()?.putBoolean(key, value)?.apply(); _version.value += 1 }

    /** Countdown beeps + transition dings / chimes ("Countdown Beeps"). */
    var intervalCuesEnabled: Boolean
        get() = bool(KEY_CUES, true)
        set(value) = put(KEY_CUES, value)

    /** Spoken coach phrases plus the 3-2-1 into work ("Voice Cues"). */
    var intervalVoiceCuesEnabled: Boolean
        get() = bool(KEY_VOICE, true)
        set(value) { put(KEY_VOICE, value); AudioCueService.voiceSettingsChanged() }

    /** The five coaching categories (Voice Coaching Settings). All on by default; the master voice switch never changes them. */
    fun isVoiceCategoryEnabled(category: VoiceCategory): Boolean = bool("voice_category_${category.rawValue}", true)

    fun setVoiceCategory(category: VoiceCategory, enabled: Boolean) {
        put("voice_category_${category.rawValue}", enabled)
        AudioCueService.voiceSettingsChanged()
    }

    val disabledVoiceCategories: Set<VoiceCategory>
        get() = VoiceCategory.entries.filterNot { isVoiceCategoryEnabled(it) }.toSet()

    var intervalHapticsEnabled: Boolean
        get() = bool(KEY_HAPTICS, true)
        set(value) = put(KEY_HAPTICS, value)

    /** Audio for exercise demo videos during a session. Off = videos start muted. */
    var sessionVideoAudioEnabled: Boolean
        get() = bool(KEY_VIDEO_AUDIO, true)
        set(value) = put(KEY_VIDEO_AUDIO, value)

    /**
     * When on, music + podcasts dip only while a coach phrase is being spoken and come back to full
     * level right after (transient may-duck audio focus — see `AudioCueService`). When off, cues mix
     * at full volume alongside other audio. Never held for a whole session (FTNSSLNK-498). No UI on
     * either platform yet; iOS `SettingsStore.intervalDuckMusicEnabled`, default true.
     */
    var intervalDuckMusicEnabled: Boolean
        get() = bool(KEY_DUCK_MUSIC, true)
        set(value) = put(KEY_DUCK_MUSIC, value)

    /** Set once the playlist has spoken the "interactive mode is up here" tip. */
    var didAnnounceInteractiveModeHint: Boolean
        get() = bool(KEY_HINT, false)
        set(value) = put(KEY_HINT, value)

    /**
     * The recorded coach chosen in Preferences ("Coach Voice"); null = the first of
     * [CoachRecording.voices]. Older versions stored device voices here, which no longer count.
     */
    var coachVoiceIdentifier: String?
        get() = prefs?.getString(KEY_COACH_VOICE, null)
        set(value) {
            prefs?.edit()?.apply { if (value == null) remove(KEY_COACH_VOICE) else putString(KEY_COACH_VOICE, value) }?.apply()
            _version.value += 1
        }

    /** The live channel switches for the cue policy. */
    fun policy(isMasterMuted: Boolean): SessionCuePolicy = SessionCuePolicy(
        isMasterMuted = isMasterMuted,
        soundsEnabled = intervalCuesEnabled,
        voiceEnabled = intervalVoiceCuesEnabled,
        hapticsEnabled = intervalHapticsEnabled,
        disabledCategories = disabledVoiceCategories
    )
}
