package com.fitnesslink.fit.session

import com.fitnesslink.fit.model.IntervalMode
import java.util.Locale

// MARK: - Coaching categories (Interactive Mode PRD IM-10.1 / IM-10.2)

/**
 * What a spoken line is for. Each category has its own switch in Voice Coaching Settings; the master
 * voice switch sits above them and never changes them.
 */
enum class VoiceCategory(val rawValue: String, val title: String, val detail: String) {
    INSTRUCTIONAL("instructional", "Instructional", "Exercise names, sets and targets"),
    NAVIGATION("navigation", "Navigation", "When to tap Log Set, Next or Done"),
    TIMING("timing", "Timing", "Countdowns and time remaining"),
    MOTIVATIONAL("motivational", "Motivational", "Encouragement while you work"),
    FORM("form", "Form & Technique", "Technique tips from the exercise library")
}

/**
 * Product's approved coaching lines (Voice Coaching Cue Library v1.3), by cue ID. Each pool rotates,
 * so a line is never said twice in a row. The wording is Product's and the lines are recorded
 * ([CoachRecording]): change it there and on iOS first. HIIT, Tabata, EMOM and AMRAP keep the lines of
 * their own sections of the PRD (IM-08) where the library has none.
 */
object CoachLines {
    /** INS-001A–H: once, as the guided session opens. */
    val introductions = listOf(
        "Way to show up! Let's put in some work.",
        "It's time to put in some work. Let's get started!",
        "You showed up for yourself today. Let's make it count!",
        "Let's get moving and make today count!",
        "You're here, you're ready. Let's get to work!",
        "Today is another opportunity to get stronger. Let's go!",
        "The hardest part is showing up. Now let's put in the work!",
        "It's your time. Let's make the most of it!"
    )

    /** MOT-START-001–012: the moment work begins. */
    val starts = listOf(
        "Let's go!", "Let's put in some work!", "It's time to work!",
        "You showed up. Now let's work!", "Let's make today count!",
        "You've got this. Let's go!", "It's your time. Let's get moving!",
        "Show up for yourself. Let's work!", "Let's get stronger today!",
        "Ready to put in the work? Let's go!", "One rep at a time. Let's do this!",
        "You're here. Let's make it happen!"
    )

    /** MOT-STR-001–010. */
    val strength = listOf(
        "Every rep counts.", "Stay strong. You've got this.", "Stay focused on the movement.",
        "One rep at a time.", "Keep showing up for yourself.", "Challenge yourself while maintaining control.",
        "Make every rep intentional.", "This is where we build strength.",
        "Focus on progress, not perfection.", "Stay present. Stay strong."
    )

    /** MOT-CON-001–010. */
    val conditioning = listOf(
        "Keep that energy going!", "Find your rhythm.", "Stay with it. You've got this!",
        "Keep moving at your pace.", "Let's keep that momentum going!", "Stay focused and keep moving.",
        "Give this interval your best effort.", "Stay strong through the finish.",
        "You're putting in the work!", "Keep showing up, one round at a time."
    )

    /** MOT-REC-001–008. */
    val recovery = listOf(
        "Nice work. Take a moment to reset.", "Take a deep breath and recover.",
        "Give yourself a moment to recharge.", "Relax your shoulders and focus on your breathing.",
        "Recovery is part of the work.", "Reset your focus for the next set.",
        "Take this time to prepare for what's next.", "Breathe, reset, and get ready."
    )

    /** MOT-MOB-001–008. */
    val mobility = listOf(
        "Take your time and move with intention.", "Focus on your breathing.",
        "Allow yourself to relax into the movement.", "Move within a comfortable range.",
        "Give your body the attention it deserves.", "Stay present with each movement.",
        "Take this moment to reconnect with your body.", "There's no need to rush."
    )

    private val finish = listOf(
        "Let's finish what we started.", "Stay with it through the finish.",
        "Finish with intention.", "You've come this far. Keep going!"
    )

    /** MOT-FIN: only when it is known to be the last set / round. */
    val finalSet = listOf("Final set. Let's finish strong!", "One more set. You've got this!") + finish
    val finalRound = listOf("Last round. Make it count!") + finish
    const val finalCycle = "Final cycle. Stay focused!"

    /** MOT-END-001–020: one as the workout is saved. */
    val completions = listOf(
        "Great work today!", "You showed up for yourself today. Be proud of that.",
        "Another workout in the books!", "Take a moment to celebrate your effort.",
        "Every workout is a step forward.", "Great effort today. Keep building on it.",
        "Consistency builds strength. Keep showing up.", "Your work today matters. Well done!",
        "That's a wrap. See you at your next workout!", "Keep showing up. Keep getting stronger.",
        "You showed up for yourself today. Way to put in the work!",
        "That's what showing up for yourself looks like. Great work today!",
        "You put in the work. Take a moment to be proud of yourself.",
        "Way to finish strong! You earned this moment.",
        "You made time for yourself today. That's something to celebrate.",
        "Another step toward a stronger you. Great work!",
        "You showed up, you put in the effort, and you made it happen!",
        "Take a deep breath. You did it! Great work today.",
        "That's another workout in the books. Keep showing up for yourself!",
        "Celebrate your progress. Every time you show up, it counts."
    )

    // NAV-001–012: where to tap.
    const val logSet = "When you finish your reps, tap Log Set."
    val logSetReminders = listOf(
        "Finished your set? Record your performance to continue.",
        "Tap Next if you'd prefer to log your set later."
    )
    const val switchSides = "When you finish this side, tap Switch Sides."
    const val logBothSides = "Once you've completed both sides, tap Log Set."
    const val timedSetOver = "Time's up. Log your set when you're ready."
    fun roundDone(bothSides: Boolean): String =
        if (bothSides) "Complete both sides before tapping Round Done." else "Once you've finished your reps, tap Round Done."
    fun exerciseDone(bothSides: Boolean): String =
        if (bothSides) "Complete both sides before tapping Exercise Done." else "When you've finished your reps, tap Exercise Done."
    fun blockLogging(hasMore: Boolean): String =
        if (hasMore) "You can log your performance or continue your workout." else "Log your performance or finish your workout."

    // TIM-002–010.
    const val tenSeconds = "Ten seconds remaining."
    const val thirtySeconds = "Thirty seconds to go."
    const val oneMinute = "One minute remaining."
    const val halfway = "You're halfway through."
    const val timesUp = "Time's up."
    const val sideSwitchAhead = "Get ready to switch sides."
    const val oneMinuteOfRest = "You have 1 minute left to recover."

    /** How the coach talks in a phase (IM-11.1). */
    enum class Tone {
        WARM_UP, STRENGTH, CONDITIONING, CALM;

        companion object {
            fun of(phaseName: String): Tone {
                val name = phaseName.lowercase(Locale.US).filter { it.isLetter() }
                fun has(vararg words: String) = words.any { it in name }
                return when {
                    has("mobility", "flexib", "stretch", "recovery", "cooldown") -> CALM
                    has("warmup") -> WARM_UP
                    has("condition", "cardio", "finisher", "metcon") -> CONDITIONING
                    else -> STRENGTH
                }
            }
        }
    }

    /** Lines about reps, intervals and rounds only where there are any. */
    fun encouragement(tone: Tone, repBased: Boolean): List<String> = when (tone) {
        Tone.WARM_UP, Tone.CALM -> mobility
        Tone.CONDITIONING -> conditioning.filter { "interval" !in it && "round" !in it }
        Tone.STRENGTH -> if (repBased) strength else strength.filter { "rep " !in it }
    }

    fun starts(tone: Tone, repBased: Boolean): List<String> = when {
        tone == Tone.CALM -> mobility
        repBased -> starts
        else -> starts.filter { "rep " !in it }
    }

    fun recovery(beforeASet: Boolean): List<String> = if (beforeASet) recovery else recovery.filter { "next set" !in it }

    /**
     * Picks the line said longest ago, from a random place in the pool while some are still unsaid.
     * Remembered across pools, because they overlap, and across the guided and the interval coach.
     */
    class Rotation {
        private val offset = (0 until 1000).random()

        fun next(pool: List<String>): String {
            val line = pool.indices.map { pool[(it + offset) % pool.size] }.minByOrNull { said[it] ?: 0 } ?: return ""
            count += 1
            said[line] = count
            return line
        }

        private companion object {
            val said = mutableMapOf<String, Int>()
            var count = 0
        }
    }
}

/**
 * What the coach says through a recovery, by its length (IM-10 recovery table): 1–5 s nothing further,
 * 6–10 s a final three, 11 s+ a final five, 31 s+ a ten-second warning, 60 s+ a calming line and the
 * upcoming exercise again at 20 s, 90 s+ how much is left at a minute.
 */
object RecoveryCoach {
    fun line(remaining: Int, total: Int, upNext: String?, calming: String? = null): Pair<String, VoiceCategory>? {
        val countFrom = if (total >= 11) 5 else if (total >= 6) 3 else 0
        if (remaining in 1..countFrom) return "$remaining" to VoiceCategory.TIMING
        if (total >= 31 && remaining == 10) return CoachLines.tenSeconds to VoiceCategory.TIMING
        if (total >= 60) {
            if (remaining == 20 && !upNext.isNullOrEmpty()) return VoicePhrase.comingUp(upNext) to VoiceCategory.INSTRUCTIONAL
            if (isCalmingMoment(remaining, total) && calming != null) return calming to VoiceCategory.MOTIVATIONAL
            if (total >= 90 && remaining == 60) return CoachLines.oneMinuteOfRest to VoiceCategory.TIMING
        }
        return null
    }

    /** When a long rest has room for a line from [CoachLines.recovery]. */
    fun isCalmingMoment(remaining: Int, total: Int): Boolean = total >= 60 && remaining == total - 20

    /** The upcoming exercise is named as the rest opens, except on a long rest, where it comes at 20 s. */
    fun namesUpNextAtStart(total: Int): Boolean = total in 6..59
}

// MARK: - Voice and sound cues (FTNSSLNK-415) — pure policy, no Android.

/**
 * Spoken coach phrases — every string the coach says lives here so
 * localisation is one file. Port of iOS `AudioCueService.VoicePhrase`.
 */
sealed class VoicePhrase {
    object GetReady : VoicePhrase()
    object Begin : VoicePhrase()
    object Rest : VoicePhrase()
    object FinalRound : VoicePhrase()
    /** One-time playlist onboarding: where the interactive-mode button lives. */
    object InteractiveModeHint : VoicePhrase()
    object Five : VoicePhrase()
    object Four : VoicePhrase()
    object Three : VoicePhrase()
    object Two : VoicePhrase()
    object One : VoicePhrase()
    /** A timed set reached zero. */
    object Done : VoicePhrase()
    /** A timed set is half over. */
    object Halfway : VoicePhrase()
    /** Preparation screen: "Coming up, Squat. 3 sets of 10 reps. Get ready." [structure] replaces exercise + prescription. */
    data class UpNext(val exercise: String, val prescription: String?, val structure: String? = null, val isFirst: Boolean = false) : VoicePhrase()
    /** Phase boundary: "Warm-Up complete. Next phase: Exercises." */
    data class PhaseTransition(val completed: String, val next: String) : VoicePhrase()
    /** Rest: "Rest for 30 seconds. Coming up, Squat. Set 2 of 3." — with "Next phase: Core." before what is coming up when given. */
    data class RestFor(val seconds: Int, val upNext: String?, val nextPhase: String? = null) : VoicePhrase()
    /** A new set of the same exercise began: "Set 2 of 3", or "Set 2 of 3. 10 reps." with its [target]. */
    data class SetAdvanced(val set: Int, val total: Int, val target: String? = null) : VoicePhrase()
    /** A coach line of a known category. */
    data class Line(val line: String, val lineCategory: VoiceCategory) : VoicePhrase()
    /** Unilateral Exercise PRD (UE-08): "Right side", "Switch to your left side.", "Complete both sides", … */
    data class Side(val line: String) : VoicePhrase()

    /** How a phrase meets speech already in flight. */
    enum class Priority {
        /** Cuts whatever is playing ("Begin" wins over a trailing "1"). */
        INTERRUPT,
        /** Waits for a short phrase to finish, but cuts a long one. */
        QUEUE,
        /** Dropped for that moment ("Get ready" must not be cut by "2"). */
        DROP_IF_BUSY
    }

    /** The settings switch this phrase answers to; null = only the master voice switch. */
    val category: VoiceCategory?
        get() = when (this) {
            InteractiveModeHint -> null
            Five, Four, Three, Two, One, Halfway -> VoiceCategory.TIMING
            is Line -> lineCategory
            else -> VoiceCategory.INSTRUCTIONAL
        }

    /** The utterance. */
    val text: String
        get() = when (this) {
            GetReady -> "Get ready"
            Begin -> "Begin"
            Rest -> "Rest"
            FinalRound -> "Final round"
            InteractiveModeHint ->
                "Tip: tap the white play button at the top right to switch to interactive mode. It guides you through each exercise with videos and timers."
            Five -> "5"
            Four -> "4"
            Three -> "3"
            Two -> "2"
            One -> "1"
            Done -> CoachLines.timesUp
            Halfway -> CoachLines.halfway
            is UpNext -> {
                val lead = if (isFirst) "First up, " else "Coming up, "
                val structureText = structure?.trim()
                if (!structureText.isNullOrEmpty()) {
                    val body = if (structureText.endsWith(".")) structureText.dropLast(1) else structureText
                    "${if (opensItself(body)) "" else lead}$body. Get ready."
                } else {
                    val name = exercise.trim()
                    if (!prescription.isNullOrEmpty()) "$lead$name. $prescription. Get ready."
                    else "$lead$name. Get ready."
                }
            }
            is PhaseTransition -> "$completed complete. Next phase: $next."
            is RestFor -> {
                var rest = "Rest for ${spokenSeconds(seconds)}."
                if (!nextPhase.isNullOrEmpty()) rest += " Next phase: $nextPhase."
                if (!upNext.isNullOrEmpty()) "$rest ${comingUp(upNext)}" else rest
            }
            is SetAdvanced -> (if (total > 1) "Set $set of $total" else "Set $set") + if (target.isNullOrEmpty()) "" else ". $target."
            is Line -> line
            is Side -> line
        }

    val priority: Priority
        get() = when (this) {
            Five, Four, Three, Two, One -> Priority.DROP_IF_BUSY
            is UpNext, is RestFor, is PhaseTransition, is SetAdvanced, is Side -> Priority.QUEUE
            // Optional coaching never talks over anything.
            is Line -> if (lineCategory == VoiceCategory.FORM || lineCategory == VoiceCategory.NAVIGATION) Priority.DROP_IF_BUSY else Priority.INTERRUPT
            else -> Priority.INTERRUPT
        }

    /** Short phrases a queued phrase waits for. */
    val isShort: Boolean
        get() = when (this) {
            Five, Four, Three, Two, One, Done, Halfway, Begin, Rest, GetReady, FinalRound, is Side -> true
            is SetAdvanced -> target == null
            is Line -> line.length <= 3
            else -> false
        }

    /** Countdown numbers never interrupt a phrase in flight; every other phrase cuts (or queues behind) what is playing. */
    val interruptsSpeech: Boolean get() = priority != Priority.DROP_IF_BUSY

    override fun toString(): String = "VoicePhrase(${text})"

    companion object {
        /** "Coming up, Squat. 10 reps." — or just "Round 2 of 3. Squat. 10 reps.", which says the same. */
        fun comingUp(what: String): String = "${if (opensItself(what)) "" else "Coming up, "}$what."
        private val roundLead = Regex("""^Round \d""")
        private fun opensItself(text: String): Boolean = text.startsWith(SessionCuePhrasing.nextUpA) || roundLead.containsMatchIn(text)

        /** The countdown number for [remaining] seconds, null outside 1…5. */
        fun countdown(remaining: Int): VoicePhrase? = when (remaining) {
            5 -> Five
            4 -> Four
            3 -> Three
            2 -> Two
            1 -> One
            else -> null
        }

        /** `30 seconds` / `1 minute` / `1 minute 30 seconds`. */
        fun spokenSeconds(seconds: Int): String {
            val s = maxOf(0, seconds)
            if (s < 60) return "$s ${if (s == 1) "second" else "seconds"}"
            val m = s / 60
            val r = s % 60
            val minutes = "$m ${if (m == 1) "minute" else "minutes"}"
            return if (r == 0) minutes else "$minutes $r ${if (r == 1) "second" else "seconds"}"
        }
    }
}

/** The phase-change wording carried by a preparation-screen cue. */
data class PhaseChangeCue(val completed: String, val next: String)

/** What happens in a session that the coach may react to. */
sealed class SessionCueEvent {
    /**
     * The preparation screen opened for [exercise] (and, on a phase boundary, announces the phase
     * change first). [structure] is the spoken description of a structured block, which replaces
     * exercise + prescription; [intro] is the once-per-session introduction that opens the first
     * preparation screen (INS-001).
     */
    data class PrepStarted(
        val exercise: String,
        val prescription: String?,
        val phaseChange: PhaseChangeCue?,
        val structure: String? = null,
        val intro: String? = null
    ) : SessionCueEvent()
    data class PrepTick(val remaining: Int) : SessionCueEvent()
    /** The countdown hit zero / the user tapped Start Now — work begins with a motivational start [line] (MOT-START). */
    data class PrepEnded(val line: String = "Let's go!") : SessionCueEvent()
    data class RestStarted(val seconds: Int, val upNext: String?, val nextPhase: String? = null) : SessionCueEvent()
    /** The same exercise moved on to its next set. [push] is the motivational line of a final set. */
    data class SetAdvanced(val set: Int, val total: Int, val target: String? = null, val push: String? = null) : SessionCueEvent()
    /** The next exercise of a superset / circuit began with no rest. */
    data class ExerciseStarted(val name: String, val target: String?) : SessionCueEvent()
    /** The rest countdown shows [remaining] of [total] seconds. */
    data class RestTick(val remaining: Int, val total: Int, val upNext: String? = null, val calming: String? = null) : SessionCueEvent()
    data class TimedSetTick(val remaining: Int, val total: Int) : SessionCueEvent()
    object TimedSetEnded : SessionCueEvent() { override fun toString() = "TimedSetEnded" }
    /** A guided timed set ran out and waits for Log Set or Next. */
    object AwaitingSetLog : SessionCueEvent() { override fun toString() = "AwaitingSetLog" }
    /** Log Set / Round Done / Exercise Done saved — a short pulse. */
    object Confirmed : SessionCueEvent() { override fun toString() = "Confirmed" }
    /** Optional lines during work; dropped when anything else is playing. */
    data class Encouragement(val line: String) : SessionCueEvent()
    data class FormTip(val line: String) : SessionCueEvent()
    data class LogReminder(val line: String) : SessionCueEvent()
    object Skipped : SessionCueEvent() { override fun toString() = "Skipped" }
    /** The whole workout is done. [celebrates] is false when the final interval block just had its own celebration. */
    data class WorkoutComplete(val line: String = CoachLines.completions[0], val celebrates: Boolean = true) : SessionCueEvent()
    /** End Workout before the end: saved, no celebration. */
    object WorkoutEnded : SessionCueEvent() { override fun toString() = "WorkoutEnded" }
    /** Unilateral Exercise PRD (UE-08): a spoken side cue. [switching] marks an actual change of side, which has its own double pulse. */
    data class SideCue(val text: String, val switching: Boolean = false) : SessionCueEvent()
}

/**
 * Haptic patterns (IM-10), weakest first: a short pulse for a confirmation, a single one for a
 * transition, a double for a change of side, a triple for a completion. Countdowns never vibrate.
 */
enum class SessionHaptic { SELECTION, CONFIRMATION, TRANSITION, SIDE_SWITCH, CELEBRATION }

/** One thing to play. Speech carries its phrase; sounds are named by role. */
sealed class SessionCueOutput {
    data class Speak(val phrase: VoicePhrase) : SessionCueOutput()
    /** Countdown tick (3-2-1). */
    object Beep : SessionCueOutput() { override fun toString() = "Beep" }
    /** Transition ding (work begins). */
    object Ding : SessionCueOutput() { override fun toString() = "Ding" }
    /** Short neutral tone (skip). */
    object Tone : SessionCueOutput() { override fun toString() = "Tone" }
    /** Celebratory chime (workout complete). */
    object Chime : SessionCueOutput() { override fun toString() = "Chime" }
    data class Haptic(val kind: SessionHaptic) : SessionCueOutput()
}

/**
 * The channel switches: the session's master mute on top of the per-channel preferences.
 * Muting silences every audio output and nothing else — the workout never pauses for it.
 */
data class SessionCuePolicy(
    val isMasterMuted: Boolean = false,
    val soundsEnabled: Boolean = true,
    val voiceEnabled: Boolean = true,
    val hapticsEnabled: Boolean = true,
    val disabledCategories: Set<VoiceCategory> = emptySet()
) {
    val soundsOn: Boolean get() = !isMasterMuted && soundsEnabled
    val voiceOn: Boolean get() = !isMasterMuted && voiceEnabled

    /** Whether the coach may say [phrase] with these switches. */
    fun allows(phrase: VoicePhrase): Boolean = voiceOn && phrase.category !in disabledCategories

    /** Outputs for an event, already filtered by the switches. */
    fun outputs(event: SessionCueEvent): List<SessionCueOutput> {
        val out = mutableListOf<SessionCueOutput>()
        fun speak(phrase: VoicePhrase) { if (allows(phrase)) out.add(SessionCueOutput.Speak(phrase)) }
        fun line(text: String, category: VoiceCategory) = speak(VoicePhrase.Line(text, category))
        fun sound(output: SessionCueOutput) { if (soundsOn) out.add(output) }
        fun haptic(kind: SessionHaptic) { if (hapticsEnabled) out.add(SessionCueOutput.Haptic(kind)) }

        when (event) {
            is SessionCueEvent.PrepStarted -> {
                // Introduction → phase → exercise / structure → target → "Get ready", as one sequence.
                haptic(SessionHaptic.TRANSITION)
                event.intro?.let { line(it, VoiceCategory.MOTIVATIONAL) }
                event.phaseChange?.let { speak(VoicePhrase.PhaseTransition(it.completed, it.next)) }
                speak(VoicePhrase.UpNext(event.exercise, event.prescription, event.structure, isFirst = event.intro != null))
            }
            is SessionCueEvent.SetAdvanced -> {
                haptic(SessionHaptic.TRANSITION)
                speak(VoicePhrase.SetAdvanced(event.set, event.total, event.target))
                event.push?.let { line(it, VoiceCategory.MOTIVATIONAL) }
            }
            is SessionCueEvent.ExerciseStarted -> {
                haptic(SessionHaptic.TRANSITION)
                line("Straight into " + listOfNotNull(event.name, event.target).joinToString(". ") + ".", VoiceCategory.INSTRUCTIONAL)
            }
            is SessionCueEvent.PrepTick -> {
                // Every number from five down is spoken; the beep joins for the last three.
                if (event.remaining in 1..3) sound(SessionCueOutput.Beep)
                VoicePhrase.countdown(event.remaining)?.let(::speak)
            }
            is SessionCueEvent.RestTick -> {
                if (event.remaining in 1..3) sound(SessionCueOutput.Beep)
                RecoveryCoach.line(event.remaining, event.total, event.upNext, event.calming)?.let { (text, category) ->
                    speak(VoicePhrase.countdown(event.remaining) ?: VoicePhrase.Line(text, category))
                }
            }
            is SessionCueEvent.PrepEnded -> {
                sound(SessionCueOutput.Ding)
                haptic(SessionHaptic.TRANSITION)
                line(event.line, VoiceCategory.MOTIVATIONAL)
            }
            is SessionCueEvent.RestStarted -> {
                sound(SessionCueOutput.Ding)
                haptic(SessionHaptic.TRANSITION)
                speak(VoicePhrase.RestFor(event.seconds, event.upNext.takeIf { RecoveryCoach.namesUpNextAtStart(event.seconds) }, event.nextPhase))
            }
            is SessionCueEvent.TimedSetTick -> {
                if (event.total >= minimumHalfwaySeconds) {
                    if (event.remaining == 10) line(CoachLines.tenSeconds, VoiceCategory.TIMING)
                    else if (event.remaining == event.total / 2) speak(VoicePhrase.Halfway)
                }
                // Under six seconds only the start and the end are marked.
                if (event.remaining in 1..3) {
                    sound(SessionCueOutput.Beep)
                    if (event.total >= 6) VoicePhrase.countdown(event.remaining)?.let(::speak)
                }
            }
            SessionCueEvent.TimedSetEnded -> {
                sound(SessionCueOutput.Ding)
                haptic(SessionHaptic.TRANSITION)
                speak(VoicePhrase.Done)
            }
            SessionCueEvent.AwaitingSetLog -> {
                sound(SessionCueOutput.Ding)
                val guidance = VoicePhrase.Line(CoachLines.timedSetOver, VoiceCategory.NAVIGATION)
                speak(if (allows(guidance)) guidance else VoicePhrase.Line(CoachLines.timesUp, VoiceCategory.TIMING))
            }
            SessionCueEvent.Confirmed -> haptic(SessionHaptic.CONFIRMATION)
            is SessionCueEvent.Encouragement -> line(event.line, VoiceCategory.MOTIVATIONAL)
            is SessionCueEvent.FormTip -> line(event.line, VoiceCategory.FORM)
            is SessionCueEvent.LogReminder -> line(event.line, VoiceCategory.NAVIGATION)
            SessionCueEvent.Skipped -> {
                sound(SessionCueOutput.Tone)
                haptic(SessionHaptic.SELECTION)
            }
            is SessionCueEvent.WorkoutComplete -> {
                if (event.celebrates) {
                    sound(SessionCueOutput.Chime)
                    haptic(SessionHaptic.CELEBRATION)
                }
                line(event.line, VoiceCategory.MOTIVATIONAL)
            }
            SessionCueEvent.WorkoutEnded -> line("Workout ended. Your progress is saved.", VoiceCategory.INSTRUCTIONAL)
            is SessionCueEvent.SideCue -> {
                haptic(if (event.switching) SessionHaptic.SIDE_SWITCH else SessionHaptic.TRANSITION)
                speak(VoicePhrase.Side(event.text))
            }
        }
        return out
    }

    companion object {
        /** Timed sets shorter than this get no halfway call. */
        const val minimumHalfwaySeconds = 31
    }
}

/**
 * Stateful scheduling on top of the policy: a halfway call once per set, one cue per countdown
 * second, and skip tones rate-limited on the injected clock (millis).
 */
class SessionCueScheduler(
    var policy: SessionCuePolicy = SessionCuePolicy(),
    private val clock: () -> Long = { System.currentTimeMillis() }
) {
    private var halfwayAnnounced = false
    private var lastCountdownSecond: Int? = null
    private var lastSkipAtMs: Long? = null

    /** A new set / rest / preparation started — countdown bookkeeping starts over. */
    fun resetCountdown() {
        halfwayAnnounced = false
        lastCountdownSecond = null
    }

    fun cues(event: SessionCueEvent): List<SessionCueOutput> {
        when (event) {
            is SessionCueEvent.PrepStarted, is SessionCueEvent.RestStarted, is SessionCueEvent.SetAdvanced,
            is SessionCueEvent.ExerciseStarted, is SessionCueEvent.PrepEnded, SessionCueEvent.TimedSetEnded,
            SessionCueEvent.AwaitingSetLog, is SessionCueEvent.WorkoutComplete, SessionCueEvent.WorkoutEnded -> resetCountdown()
            is SessionCueEvent.PrepTick -> {
                if (event.remaining == lastCountdownSecond) return emptyList()
                lastCountdownSecond = event.remaining
            }
            is SessionCueEvent.RestTick -> {
                if (event.remaining == lastCountdownSecond) return emptyList()
                lastCountdownSecond = event.remaining
            }
            is SessionCueEvent.TimedSetTick -> {
                if (event.remaining == lastCountdownSecond) return emptyList()
                lastCountdownSecond = event.remaining
                if (event.total >= SessionCuePolicy.minimumHalfwaySeconds && event.remaining == event.total / 2) {
                    if (halfwayAnnounced) {
                        return policy.outputs(event).filter { it != SessionCueOutput.Speak(VoicePhrase.Halfway) }
                    }
                    halfwayAnnounced = true
                }
            }
            is SessionCueEvent.SideCue, SessionCueEvent.Confirmed, is SessionCueEvent.Encouragement,
            is SessionCueEvent.FormTip, is SessionCueEvent.LogReminder -> Unit
            SessionCueEvent.Skipped -> {
                val now = clock()
                val last = lastSkipAtMs
                if (last != null && now - last < skipToneSpacingMs) return emptyList()
                lastSkipAtMs = now
            }
        }
        return policy.outputs(event)
    }

    companion object {
        /** Minimum spacing between two skip tones. */
        const val skipToneSpacingMs = 300L
    }
}

/** Text shaping for spoken cues (the screen keeps `3 SETS × 10 REPS`, the voice says "3 sets of 10 reps"). */
object SessionCuePhrasing {
    /** `3 SETS × 10 REPS` → `3 sets of 10 reps`; `HIIT · 5:45` → `HIIT, 5:45`; null stays null. */
    fun spokenPrescription(line: String?): String? {
        if (line == null || line.trim().isEmpty()) return null
        val keepUpper = setOf("HIIT", "EMOM", "AMRAP")
        var spoken = line.split(" ").joinToString(" ") { word ->
            if (keepUpper.contains(word.uppercase(Locale.US))) word.uppercase(Locale.US) else word.lowercase(Locale.US)
        }
        spoken = spoken.replace(" × ", " of ")
        spoken = spoken.replace("×", " of ")
        spoken = spoken.replace(" · ", ", ")
        spoken = spoken.replace("tabata", "Tabata")
        return spoken.replace("  ", " ")
    }

    /** A display target (`12 REPS @ 135 lbs`, `30 SEC`) as the coach says it: `12 reps at 135 pounds`, `30 seconds`. */
    fun spokenTarget(target: String?): String? {
        var spoken = spokenPrescription(target) ?: return null
        val words = listOf(
            " @ " to " at ", " lbs" to " pounds", " kg" to " kilograms",
            " sec" to " seconds", " min" to " minutes", " / side" to " on each side"
        )
        for ((from, to) in words) if (!(from == " sec" && spoken.contains("seconds"))) spoken = spoken.replace(from, to)
        return spoken
    }

    /** An Up Next title (`Set 2 — Ab Crunch`, `A2 Bench Press · 10 reps`) as the coach says it: `Set 2, Ab Crunch`. */
    fun spokenUpNext(title: String?): String? {
        if (title.isNullOrEmpty()) return null
        return title.replace(" — ", ", ").replace(" · ", ", ").replace(" × ", " of ")
    }

    /**
     * A structured block as the coach announces it (FTNSSLNK-428): structure first, then its
     * configuration, then the exercises: "Next up, a 3-round superset. First exercise: Bench Press,
     * 10 reps. …" / "HIIT, 4 rounds, 30 seconds work, 15 seconds rest. First exercise: Burpees."
     */
    fun spokenBlock(block: PreparationBlockSummary): String {
        val parts = mutableListOf<String>()
        if (block.isInterval) parts.add(listOf(block.spokenTitle, block.spokenDetail).filter { it.isNotEmpty() }.joinToString(", ") + ".")
        else parts.add("$nextUpA${if (block.rounds in setOf(8, 11, 18)) "n" else ""} ${block.rounds}-round ${block.spokenTitle.lowercase(Locale.US)}.")
        // An interval block names its structure and the first exercise only; the others are announced
        // as they come up (IM-08.3).
        for (member in if (block.isInterval) block.members.take(1) else block.members) {
            val metric = member.metric?.let { ", $it" } ?: ""
            parts.add("${ordinalExercise(if (block.isInterval) 1 else member.ordinal)}: ${member.name}$metric.")
        }
        return parts.joinToString(" ")
    }

    /** INS-013 opens a superset or circuit; it needs no other lead-in. */
    const val nextUpA = "Next up, a"

    /** "First exercise" … "Tenth exercise", then "Exercise 11". */
    fun ordinalExercise(n: Int): String {
        val words = listOf("First", "Second", "Third", "Fourth", "Fifth", "Sixth", "Seventh", "Eighth", "Ninth", "Tenth")
        if (n in 1..words.size) return "${words[n - 1]} exercise"
        return "Exercise $n"
    }
}

// MARK: - Interval coaching (IM-08.14)

/**
 * HIIT / Tabata / AMRAP voice coaching as a pure decision maker, the counterpart of [EmomCoach]: given
 * what just happened in the block and where it stands, the lines to say and their priority — or nothing.
 */
class IntervalCoach {
    data class Context(
        val mode: IntervalMode,
        /** Length of the phase on screen. */
        val phaseSeconds: Int,
        val exercise: String,
        /** Right, then left, before Exercise Done. */
        val bothSides: Boolean = false,
        val target: String? = null,
        /** "Right side" / "Left side" when the exercise has one. */
        val side: String? = null,
        /** The exercise the next work interval brings. */
        val next: String? = null,
        val round: Int = 1,
        val cycle: Int = 1,
        val cycles: Int = 1,
        val isFinalRound: Boolean = false,
        /** Recovery after the block's last work interval. */
        val isFinalRecovery: Boolean = false,
        /** The recovery before this work interval already named it. */
        val wasAnnounced: Boolean = false,
        val roundsCompleted: Int = 0,
        val afterPreparation: Boolean = false
    )

    private val starts = CoachLines.Rotation()
    private val encouragement = CoachLines.Rotation()
    private val recovery = CoachLines.Rotation()
    private var lastSecond: Int? = null
    private var confirmations = 0

    private fun sentence(vararg parts: String?): String =
        parts.filterNot { it.isNullOrEmpty() }.joinToString(" ") { if (it!!.last() in "!.?") it else "$it." }

    fun workStarted(c: Context): List<EmomCue> {
        lastSecond = null
        val out = mutableListOf<EmomCue>()
        if (c.mode == IntervalMode.AMRAP) {
            if (!c.afterPreparation) out.add(EmomCue(sentence(c.exercise, c.target), 1))
            out.add(EmomCue(listOf(starts.next(CoachLines.starts)), 1, VoiceCategory.MOTIVATIONAL))
            out.add(EmomCue(listOf(CoachLines.exerciseDone(c.bothSides)), 1, VoiceCategory.NAVIGATION))
            return out
        }
        val cycle = when {
            c.cycles <= 1 || c.round != 1 || c.afterPreparation -> null
            c.cycle >= c.cycles -> CoachLines.finalCycle
            else -> "Cycle ${c.cycle} of ${c.cycles}"
        }
        val line = sentence(cycle, if (c.isFinalRound) "Final round" else null, if (c.wasAnnounced || c.afterPreparation) null else c.exercise, c.side)
        if (line.isNotEmpty()) out.add(EmomCue(line, 1))
        // Short work has room for the essentials only.
        if (c.afterPreparation || (c.phaseSeconds >= 16 && line.isEmpty())) {
            out.add(EmomCue(listOf(starts.next(CoachLines.starts(CoachLines.Tone.CONDITIONING, repBased = false))), 1, VoiceCategory.MOTIVATIONAL))
        } else if (line.isEmpty()) out.add(EmomCue("Go!", 1))
        return out
    }

    fun workTick(remaining: Int, c: Context): EmomCue? {
        if (remaining == lastSecond) return null
        lastSecond = remaining
        val total = c.phaseSeconds
        if (c.mode == IntervalMode.AMRAP) {
            if (total <= remaining) return null
            return when (remaining) {
                in 1..5 -> EmomCue("$remaining", 3)
                60 -> EmomCue(CoachLines.oneMinute, 3)
                30 -> EmomCue(CoachLines.thirtySeconds, 3)
                10 -> EmomCue(CoachLines.tenSeconds, 3)
                total / 2 -> EmomCue(CoachLines.halfway, 3)
                else -> null
            }
        }
        if (total >= 6 && remaining in 1..3) return EmomCue("$remaining", 3)
        if (total >= 31 && remaining == 10) return EmomCue(CoachLines.tenSeconds, 3)
        if (total >= 16 && remaining == total * 3 / 5) return EmomCue(encouragement.next(CoachLines.conditioning), 5)
        return null
    }

    fun recoveryStarted(c: Context): EmomCue {
        lastSecond = null
        if (c.isFinalRecovery) return EmomCue("Final round complete. Recover.", 1)
        if (c.phaseSeconds <= 5) return EmomCue(c.next?.let(VoicePhrase::comingUp) ?: "Rest.", 1)
        return EmomCue(sentence("Rest", nextUp(c)), 1)
    }

    fun cycleRecoveryStarted(c: Context): EmomCue {
        lastSecond = null
        return EmomCue(sentence("Cycle ${c.cycle} complete", "Rest for ${VoicePhrase.spokenSeconds(c.phaseSeconds)}", nextUp(c)), 1)
    }

    private fun nextUp(c: Context): String? = if (RecoveryCoach.namesUpNextAtStart(c.phaseSeconds)) c.next?.let(VoicePhrase::comingUp) else null

    fun recoveryTick(remaining: Int, c: Context): EmomCue? {
        if (c.isFinalRecovery || remaining == lastSecond) return null
        lastSecond = remaining
        val calming = if (RecoveryCoach.isCalmingMoment(remaining, c.phaseSeconds)) recovery.next(CoachLines.recovery(beforeASet = false)) else null
        val (text, category) = RecoveryCoach.line(remaining, c.phaseSeconds, c.next, calming) ?: return null
        return EmomCue(listOf(text), if (category == VoiceCategory.MOTIVATIONAL) 5 else 3, category)
    }

    /** AMRAP: Exercise Done / Skip Exercise / a full round. */
    fun exerciseAdvanced(c: Context, confirmed: Boolean, completedRound: Boolean): List<EmomCue> {
        if (confirmed) confirmations += 1
        val out = mutableListOf(
            EmomCue(sentence(if (completedRound) "Round ${c.roundsCompleted} complete" else null, "Straight into ${c.exercise}", c.target), 2)
        )
        // The button is taught twice, then left alone.
        if (confirmed && confirmations == 1) out.add(EmomCue(listOf(CoachLines.exerciseDone(c.bothSides)), 2, VoiceCategory.NAVIGATION))
        return out
    }

    fun blockCompleted(mode: IntervalMode): EmomCue = EmomCue(BlockCompletionCopy.spoken(mode), 1)
}

/** Wording of the interval completion screen (IM-08.13). */
object BlockCompletionCopy {
    fun title(mode: IntervalMode, skipped: Boolean): String = "${mode.displayName} ${if (skipped) "Skipped" else "Complete!"}"

    fun subtitle(mode: IntervalMode, skipped: Boolean): String = if (skipped) "That's okay. Everything you did is saved." else when (mode) {
        IntervalMode.TABATA -> "You crushed it!"
        IntervalMode.EMOM -> "Great work! You finished strong."
        IntervalMode.AMRAP -> "Time's up! Great work!"
        IntervalMode.HIIT -> "Great work. You finished your HIIT block."
    }

    fun spoken(mode: IntervalMode): String = when (mode) {
        IntervalMode.AMRAP -> "Time's up! Great work!"
        IntervalMode.EMOM -> "Great work! You finished strong."
        IntervalMode.TABATA -> "Tabata complete! You crushed it!"
        IntervalMode.HIIT -> "HIIT complete! Great work!"
    }
}

/**
 * Sound and haptics for an [IntervalRunner.Event], the way iOS `AudioCueService.handle` does. The
 * voice belongs to [EmomCoach] / [IntervalCoach].
 */
object IntervalCueRouter {
    fun outputs(event: IntervalRunner.Event, policy: SessionCuePolicy): List<SessionCueOutput> {
        val out = mutableListOf<SessionCueOutput>()
        fun sound(output: SessionCueOutput) { if (policy.soundsOn) out.add(output) }
        fun haptic(kind: SessionHaptic) { if (policy.hapticsEnabled) out.add(SessionCueOutput.Haptic(kind)) }
        when (event) {
            // The final three seconds beep. Countdowns never vibrate.
            is IntervalRunner.Event.Tick -> if (event.remaining in 1..3) sound(SessionCueOutput.Beep)
            IntervalRunner.Event.TransitionToWork, IntervalRunner.Event.TransitionToRest,
            IntervalRunner.Event.TransitionToBetweenSetsRest -> {
                sound(SessionCueOutput.Ding)
                haptic(SessionHaptic.TRANSITION)
            }
            IntervalRunner.Event.RoundComplete -> {
                sound(SessionCueOutput.Chime)
                haptic(SessionHaptic.CONFIRMATION)
            }
            IntervalRunner.Event.BlockComplete -> {
                sound(SessionCueOutput.Chime)
                haptic(SessionHaptic.CELEBRATION)
            }
            IntervalRunner.Event.EmomRoundConfirmed, IntervalRunner.Event.AmrapExerciseConfirmed -> haptic(SessionHaptic.CONFIRMATION)
            IntervalRunner.Event.PrepareStarted, IntervalRunner.Event.FinalRound,
            IntervalRunner.Event.SetComplete, IntervalRunner.Event.AmrapExerciseSkipped -> Unit
        }
        return out
    }
}
