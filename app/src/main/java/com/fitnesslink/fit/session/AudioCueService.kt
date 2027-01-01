package com.fitnesslink.fit.session

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.Log
import java.io.File

/**
 * Plays session cues — countdown beeps, transition dings, chimes, spoken coach phrases and
 * haptics — through the recorded coach ([CoachRecording], [CoachPlayer]), `ToneGenerator` and
 * `VibrationEffect`. The device's own voice is never used: what wasn't recorded, such as an exercise a
 * member named themselves, is left out and stays on screen. Port of iOS `AudioCueService`: every
 * decision comes from the pure [SessionCuePolicy] / [SessionCueScheduler] / [IntervalCueRouter]; this
 * object only performs the outputs.
 *
 * Channels: beeps / dings / chimes → `SessionSettings.intervalCuesEnabled`; voice →
 * `intervalVoiceCuesEnabled`; haptics → `intervalHapticsEnabled`; [isMasterMuted] silences every
 * audio channel for the current session without touching the preferences.
 */
object AudioCueService {
    private const val TAG = "AudioCueService"

    private var appContext: Context? = null
    private var toneGenerator: ToneGenerator? = null
    private val main by lazy { Handler(Looper.getMainLooper()) }
    private val scheduler = SessionCueScheduler()

    /** One announcement: joined recordings, whose [last] phrase decides how later ones meet it. */
    private class Run(val pieces: List<CoachRecording.Piece>, val last: VoicePhrase, val completion: (() -> Unit)?)

    /** What is being said. */
    private var run: Run? = null
    /** One announcement that waits for a short phrase to finish. */
    private var waiting: Run? = null
    /** Plays the recordings. Set by [attach]; null in plain unit tests, where nothing is said. */
    internal var output: CoachOutput? = null
    /** From the moment something is handed over until its last word. */
    val isSpeaking: Boolean get() = run != null
    /** Priority level of the EMOM coach announcement in flight (null when none / non-coach speech). */
    private var coachLevelInFlight: Int? = null

    /**
     * FTNSSLNK-498: the user's music is ducked only for the length of each spoken announcement —
     * a transient may-duck focus request taken when speech starts and abandoned shortly after the
     * last word (or is cut). Never held for a whole session, and the workout videos never request
     * focus (`handleAudioFocus = false`), so music keeps its level between cues.
     */
    private var audioManager: AudioManager? = null
    private var duckRequest: AudioFocusRequest? = null
    private val speechAttributes: AudioAttributes by lazy {
        AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()
    }
    /**
     * Long enough to join "2" and "1" of one countdown into one dip, short enough that music is back
     * before the next set starts. Every path that ends speech schedules it: finished, skipped, paused,
     * voice off, session over.
     */
    private const val DUCK_RELEASE_DELAY_MS = 1_200L
    private val releaseDuckWork = Runnable { if (!isSpeaking) releaseDuck() }
    private fun scheduleDuckRelease() {
        if (duckRequest == null) return
        main.removeCallbacks(releaseDuckWork)
        main.postDelayed(releaseDuckWork, DUCK_RELEASE_DELAY_MS)
    }

    /** Session-scoped master mute (top-bar speaker). Reset by the session VM when the session ends. */
    @Volatile var isMasterMuted = false

    /** Must be called once with a context before any cue plays (the session screens do this). */
    fun attach(context: Context) {
        if (appContext != null) return
        val app = context.applicationContext
        appContext = app
        SessionSettings.attach(app)
        audioManager = app.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        CoachRecording.files = { app.assets.open("${CoachPlayer.FOLDER}/$it") }
        output = CoachPlayer(app, speechAttributes) { main.post(it) }.also { it.prepare(voice) }
    }

    /**
     * Start ducking other audio for the announcement about to be spoken ("Duck Music" on). Called
     * only when nothing is being spoken, so the focus state never flips mid-phrase.
     */
    private fun beginDuck() {
        if (duckRequest != null) main.removeCallbacks(releaseDuckWork)
        if (!SessionSettings.intervalDuckMusicEnabled || duckRequest != null) return
        val am = audioManager ?: return
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            .setAudioAttributes(speechAttributes)
            .setOnAudioFocusChangeListener { }
            .build()
        try {
            if (am.requestAudioFocus(request) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED) duckRequest = request
        } catch (e: Exception) {
            Log.w(TAG, "duck focus request failed: ${e.message}")
        }
    }

    /** Give the focus back so the user's music returns to full level. */
    private fun releaseDuck() {
        val request = duckRequest ?: return
        duckRequest = null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            try { audioManager?.abandonAudioFocusRequest(request) } catch (_: Exception) {}
        }
    }

    val policy: SessionCuePolicy get() = SessionSettings.policy(isMasterMuted)

    // MARK: - Session events

    /** Route a session-state event through the policy + scheduler and perform the outputs. */
    fun play(event: SessionCueEvent) = play(event, whenSpoken = null)

    /**
     * [play] that also reports when the event's voice has finished — the preparation screen holds
     * its countdown until then. Sounds and haptics fire immediately; the spoken phrases go out as
     * one sequence. [whenSpoken] runs at once when the event says nothing.
     */
    fun play(event: SessionCueEvent, whenSpoken: (() -> Unit)?) {
        scheduler.policy = policy
        val outputs = scheduler.cues(event)
        val phrases = mutableListOf<VoicePhrase>()
        for (output in outputs) {
            if (output is SessionCueOutput.Speak) phrases.add(output.phrase) else perform(output)
        }
        speakSequence(phrases, whenSpoken)
    }

    /** A new set / rest / preparation began — reset per-countdown state. */
    fun resetCountdownCues() = scheduler.resetCountdown()

    /** Sound and haptics for an interval-runner event; the voice belongs to the interval coaches. */
    fun handle(event: IntervalRunner.Event) {
        for (output in IntervalCueRouter.outputs(event, policy)) perform(output)
    }

    /**
     * Interval coach speech (EMOM PRD §8), spoken as one announcement at the most important level of
     * [cues]: a line lower in priority than the coach phrase in flight is dropped (never queued); an
     * equal-or-higher one interrupts. Mute, voice-off and each line's category switch suppress it.
     */
    fun speakCoach(cues: List<EmomCue>) {
        val level = cues.minOfOrNull { it.level } ?: return
        val live = policy
        val phrases = cues.flatMap { cue -> cue.lines.map { VoicePhrase.Line(it, cue.resolvedCategory) } }.filter(live::allows)
        if (phrases.isEmpty()) return
        val inFlight = if (isSpeaking) coachLevelInFlight else null
        if (CoachSpeechArbiter.decide(level, inFlight) == CoachSpeechArbiter.Decision.DROP) return
        stopSpeaking()
        coachLevelInFlight = level
        speakSequence(phrases) { coachLevelInFlight = null }
    }

    /** A voice switch was turned off: stop what it governs right away. */
    fun voiceSettingsChanged() {
        val phrase = run?.last ?: return
        if (!policy.allows(phrase)) stopSpeaking()
    }

    /** Skip Set / Skip Exercise / Skip Block: a short neutral tone plus a light tap — no speech. */
    fun skipped() = play(SessionCueEvent.Skipped)

    private fun perform(output: SessionCueOutput) {
        when (output) {
            is SessionCueOutput.Speak -> speakSequence(listOf(output.phrase), null)
            SessionCueOutput.Beep -> tone(ToneGenerator.TONE_PROP_BEEP, 120)
            SessionCueOutput.Ding -> tone(ToneGenerator.TONE_PROP_ACK, 200)
            SessionCueOutput.Tone -> tone(ToneGenerator.TONE_PROP_PROMPT, 80)
            SessionCueOutput.Chime -> tone(ToneGenerator.TONE_CDMA_CONFIRM, 400)
            is SessionCueOutput.Haptic -> haptic(output.kind)
        }
    }

    private fun tone(type: Int, durationMs: Int) {
        try {
            val generator = toneGenerator ?: ToneGenerator(AudioManager.STREAM_MUSIC, 80).also { toneGenerator = it }
            generator.startTone(type, durationMs)
        } catch (e: Exception) {
            Log.w(TAG, "tone failed: ${e.message}")
        }
    }

    private var lastPulse: Pair<SessionHaptic, Long>? = null

    /** Play a pattern. Events landing together are felt as one: the strongest wins (a completion over a transition). */
    private fun haptic(kind: SessionHaptic) {
        val context = appContext ?: return
        val now = SystemClock.elapsedRealtime()
        lastPulse?.let { (last, at) -> if (now - at < 250 && last >= kind) return }
        lastPulse = kind to now
        val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            (context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
        if (vibrator == null || !vibrator.hasVibrator()) return
        try {
            val effect = when (kind) {
                SessionHaptic.SELECTION -> VibrationEffect.createOneShot(15, 80)
                SessionHaptic.CONFIRMATION -> VibrationEffect.createOneShot(30, 150)
                SessionHaptic.TRANSITION -> VibrationEffect.createOneShot(60, VibrationEffect.DEFAULT_AMPLITUDE)
                SessionHaptic.SIDE_SWITCH -> VibrationEffect.createWaveform(longArrayOf(0, 60, 80, 60), -1)
                SessionHaptic.CELEBRATION -> VibrationEffect.createWaveform(longArrayOf(0, 60, 80, 60, 80, 60), -1)
            }
            vibrator.vibrate(effect)
        } catch (e: Exception) {
            Log.w(TAG, "haptic failed: ${e.message}")
        }
    }

    // MARK: - Speech

    /** Speak a coach phrase, honouring its priority against speech in flight. */
    fun speak(phrase: VoicePhrase) = speakSequence(listOf(phrase), null)

    /**
     * Speak [phrases] back to back as ONE announcement; only the first one's priority is weighed
     * against speech in flight. [completion] runs on the main thread once the last phrase finishes or is
     * cut off, and at once when nothing is spoken (voice off, muted, dropped, or nothing recorded).
     */
    fun speakSequence(phrases: List<VoicePhrase>, completion: (() -> Unit)?) {
        val live = policy
        @Suppress("NAME_SHADOWING") val phrases = phrases.filter(live::allows)
        val first = phrases.firstOrNull()
        if (first == null || (isSpeaking && first.priority == VoicePhrase.Priority.DROP_IF_BUSY)) { completion?.invoke(); return }
        val next = Run(pieces(phrases), phrases.last(), completion)
        if (isSpeaking && first.priority == VoicePhrase.Priority.QUEUE && run?.last?.isShort == true) {
            val replaced = waiting
            waiting = next
            replaced?.completion?.invoke()
            return
        }
        stopSpeaking()
        start(next)
    }

    private fun start(next: Run) {
        val output = output
        run = next
        if (output == null || next.pieces.isEmpty()) { finish(next); return }
        beginDuck()
        output.play(voice, next.pieces) { finish(next) }
    }

    private fun finish(finished: Run) {
        if (run !== finished) return
        run = null
        finished.completion?.invoke()
        val next = waiting
        if (run == null && next != null) { waiting = null; start(next) }
        if (run == null) scheduleDuckRelease()
    }

    /** Cut everything queued; pending completions are reported so nothing waits on a phrase that will never finish. */
    private fun stopSpeaking() {
        val cut = listOfNotNull(run, waiting)
        if (cut.isEmpty()) return
        run = null
        waiting = null
        output?.stop()
        cut.forEach { it.completion?.invoke() }
        if (run == null) scheduleDuckRelease()
    }

    /** Stop any in-flight phrase (session teardown, master mute). */
    fun silenceVoice() = stopSpeaking()

    /** Speak a sample so the user can audition the voice chosen in Preferences (ignores mute / the voice switch). */
    fun previewVoice() {
        stopSpeaking()
        val sample = VoicePhrase.UpNext("Barbell Back Squat", "3 sets of 10 reps")
        start(Run(pieces(listOf(sample)), sample, null))
    }

    // MARK: - The recorded coach

    /** The coach chosen in Preferences. */
    val voice: String get() = CoachRecording.chosen(SessionSettings.coachVoiceIdentifier)

    /** A voice's recording of a movement's technique tip; tests bring their own. */
    internal var tipSound: (tip: String, voice: String) -> File? = { tip, voice -> CueVoiceStore.shared?.sound(tip, voice) }

    /** The recordings that say [phrases]; empty when nothing in them was recorded. */
    private fun pieces(phrases: List<VoicePhrase>): List<CoachRecording.Piece> {
        val recording = CoachRecording.named(voice) ?: return emptyList()
        return phrases.flatMap { phrase ->
            val said = if (phrase is VoicePhrase.Line && phrase.lineCategory == VoiceCategory.FORM) listOfNotNull(tipSound(phrase.line, voice)?.let { CoachRecording.Piece(phrase.line, 0.0, it) })
            else recording.piecesThatCanBeSaid(phrase.text)
            said.mapIndexed { i, piece -> if (i == said.size - 1) piece.copy(pause = 0.3) else piece }
        }
    }
}
