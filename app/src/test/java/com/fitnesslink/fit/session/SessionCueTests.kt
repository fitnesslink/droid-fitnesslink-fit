package com.fitnesslink.fit.session

import com.fitnesslink.fit.session.SessionCueOutput.Beep
import com.fitnesslink.fit.session.SessionCueOutput.Chime
import com.fitnesslink.fit.session.SessionCueOutput.Ding
import com.fitnesslink.fit.session.SessionCueOutput.Haptic
import com.fitnesslink.fit.session.SessionCueOutput.Speak
import com.fitnesslink.fit.session.SessionCueOutput.Tone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Port of iOS `SessionCueTests` (FTNSSLNK-415) minus the AVSpeech-specific voice checks. */
class SessionCueTests {

    private val allOn = SessionCuePolicy()

    private fun line(text: String, category: VoiceCategory) = Speak(VoicePhrase.Line(text, category))

    @Test fun testPrepStartSpeaksUpNextAfterAnyPhaseChange() {
        val plain = allOn.outputs(SessionCueEvent.PrepStarted("Barbell Squat", "3 sets of 10 reps", null))
        assertEquals(listOf(Haptic(SessionHaptic.TRANSITION), Speak(VoicePhrase.UpNext("Barbell Squat", "3 sets of 10 reps"))), plain)
        assertEquals("Up next: Barbell Squat, 3 sets of 10 reps. Get ready.", VoicePhrase.UpNext("Barbell Squat", "3 sets of 10 reps").text)
        assertEquals("Up next: Rest. Get ready.", VoicePhrase.UpNext("Rest", null).text)

        val boundary = allOn.outputs(SessionCueEvent.PrepStarted("Plank", "30 seconds", PhaseChangeCue("Warm-Up", "Exercises")))
        assertEquals(listOf(
            Haptic(SessionHaptic.TRANSITION),
            Speak(VoicePhrase.PhaseTransition("Warm-Up", "Exercises")),
            Speak(VoicePhrase.UpNext("Plank", "30 seconds"))
        ), boundary)
        assertEquals("Warm-Up complete. Next phase: Exercises.", VoicePhrase.PhaseTransition("Warm-Up", "Exercises").text)
    }

    /** Interactive Mode PRD IM-10.3: introduction (once) → phase → structure (or exercise) → target. */
    @Test fun testIntroductionComesFirstThenPhaseThenStructure() {
        val structure = "Superset, 3 rounds. First exercise: Bench Press, 10 reps. Second exercise: Row, 10 reps."
        val entry = allOn.outputs(SessionCueEvent.PrepStarted("Bench Press", null, PhaseChangeCue("Warm-Up", "Strength"), structure, intro = "Let's get to work!"))
        assertEquals(listOf(
            Haptic(SessionHaptic.TRANSITION),
            line("Let's get to work!", VoiceCategory.MOTIVATIONAL),
            Speak(VoicePhrase.PhaseTransition("Warm-Up", "Strength")),
            Speak(VoicePhrase.UpNext("Bench Press", null, structure, isFirst = true))
        ), entry)
        assertEquals("First up: Squat, 10 reps. Get ready.", VoicePhrase.UpNext("Squat", "10 reps", isFirst = true).text)
        assertEquals(
            "the structure replaces the single exercise",
            "Up next: Superset, 3 rounds. First exercise: Bench Press, 10 reps. Get ready.",
            VoicePhrase.UpNext("Bench Press", null, "Superset, 3 rounds. First exercise: Bench Press, 10 reps.").text
        )
    }

    @Test fun testRestBlockNamesTheNextPhaseAndASetAdvanceIsSpoken() {
        assertEquals("Rest, 1 minute. Next phase: Core. Up next: Ab Crunch, 3 of 10.", VoicePhrase.RestFor(60, "Ab Crunch, 3 of 10", "Core").text)
        // A minute or more names the exercise at 20 s instead (IM-10).
        assertEquals(
            listOf(Ding, Haptic(SessionHaptic.TRANSITION), Speak(VoicePhrase.RestFor(60, null, "Core"))),
            allOn.outputs(SessionCueEvent.RestStarted(60, "Ab Crunch", "Core"))
        )
        assertEquals(listOf(Haptic(SessionHaptic.TRANSITION), Speak(VoicePhrase.SetAdvanced(2, 3))), allOn.outputs(SessionCueEvent.SetAdvanced(2, 3)))
        assertEquals("Set 2 of 3", VoicePhrase.SetAdvanced(2, 3).text)
        assertEquals("Great work! Starting set 2. 10 reps at 85 pounds.", VoicePhrase.SetAdvanced(2, 3, "10 reps at 85 pounds").text)
        assertEquals("Great work! Final set. 10 reps.", VoicePhrase.SetAdvanced(3, 3, "10 reps").text)
        assertEquals("waits for a trailing '1', never cuts it", VoicePhrase.Priority.QUEUE, VoicePhrase.SetAdvanced(2, 3).priority)
    }

    /** Countdowns never vibrate (IM-10). */
    @Test fun testPrepCountdownSpeaksFiveToOneThenAStartLine() {
        assertEquals(emptyList<SessionCueOutput>(), allOn.outputs(SessionCueEvent.PrepTick(6)))
        assertEquals(listOf(Speak(VoicePhrase.Five)), allOn.outputs(SessionCueEvent.PrepTick(5)))
        assertEquals(listOf(Beep, Speak(VoicePhrase.Three)), allOn.outputs(SessionCueEvent.PrepTick(3)))
        assertEquals(listOf(Beep, Speak(VoicePhrase.One)), allOn.outputs(SessionCueEvent.PrepTick(1)))
        assertEquals(
            listOf(Ding, Haptic(SessionHaptic.TRANSITION), line("It's time to work!", VoiceCategory.MOTIVATIONAL)),
            allOn.outputs(SessionCueEvent.PrepEnded("It's time to work!"))
        )
    }

    @Test fun testRestAnnouncesLengthAndUpNextThenCountsDown() {
        assertEquals(
            listOf(Ding, Haptic(SessionHaptic.TRANSITION), Speak(VoicePhrase.RestFor(30, "Set 2, Barbell Squat"))),
            allOn.outputs(SessionCueEvent.RestStarted(30, "Set 2, Barbell Squat"))
        )
        assertEquals("Rest, 30 seconds. Up next: Set 2, Barbell Squat.", VoicePhrase.RestFor(30, "Set 2, Barbell Squat").text)
        assertEquals("Rest, 1 minute 30 seconds.", VoicePhrase.RestFor(90, null).text)
        assertEquals("Rest, 2 minutes. Up next: Bench.", VoicePhrase.RestFor(120, "Bench").text)
        assertEquals(listOf(Beep, Speak(VoicePhrase.Two)), allOn.outputs(SessionCueEvent.RestTick(2, 30)))
        assertEquals(emptyList<SessionCueOutput>(), allOn.outputs(SessionCueEvent.RestTick(10, 30)))
    }

    /** IM-10 recovery table. */
    @Test fun testRecoveryCoachingFollowsTheLengthOfTheRest() {
        fun said(total: Int): Map<Int, String> =
            (1 until total).mapNotNull { s -> RecoveryCoach.line(s, total, "Squat")?.let { s to it.first } }.toMap()
        assertEquals(emptyMap<Int, String>(), said(5))
        assertEquals(mapOf(3 to "3", 2 to "2", 1 to "1"), said(10))
        assertEquals(setOf(5, 4, 3, 2, 1), said(30).keys)
        assertEquals("Ten seconds.", said(45)[10])
        assertEquals(setOf(70, 20, 10, 5, 4, 3, 2, 1), said(90).keys)
        assertEquals("Up next: Squat.", said(90)[20])
    }

    @Test fun testTimedSetHalfwayThenBeepsThenDone() {
        assertEquals(listOf(Speak(VoicePhrase.Halfway)), allOn.outputs(SessionCueEvent.TimedSetTick(20, 40)))
        assertEquals(emptyList<SessionCueOutput>(), allOn.outputs(SessionCueEvent.TimedSetTick(19, 40)))
        assertEquals(listOf(line("Ten seconds.", VoiceCategory.TIMING)), allOn.outputs(SessionCueEvent.TimedSetTick(10, 40)))
        assertEquals(listOf(Beep, Speak(VoicePhrase.Three)), allOn.outputs(SessionCueEvent.TimedSetTick(3, 40)))
        assertEquals("too short for a halfway call", emptyList<SessionCueOutput>(), allOn.outputs(SessionCueEvent.TimedSetTick(15, 30)))
        assertEquals("no room to count aloud", listOf(Beep), allOn.outputs(SessionCueEvent.TimedSetTick(2, 5)))
        assertEquals(listOf(Ding, Haptic(SessionHaptic.TRANSITION), Speak(VoicePhrase.Done)), allOn.outputs(SessionCueEvent.TimedSetEnded))
        assertEquals("Done", VoicePhrase.Done.text)
    }

    @Test fun testSpokenTextSoftensPunctuationButLeavesCanonicalTextAlone() {
        val prep = VoicePhrase.UpNext("Barbell Squat", "3 sets of 10 reps")
        assertEquals("Up next: Barbell Squat, 3 sets of 10 reps. Get ready.", prep.text)
        assertEquals("Up next, Barbell Squat, 3 sets of 10 reps. Get ready.", prep.spokenText)
        assertEquals("Rest, 1 minute. Next phase, Core. Up next, Set 2, Ab Crunch.", VoicePhrase.RestFor(60, "Set 2 — Ab Crunch", "Core").spokenText)
        assertEquals("3", VoicePhrase.Three.spokenText)
    }

    @Test fun testLongPhrasesReadSlowerThanShortCues() {
        assertEquals(1.0f, VoicePhrase.Three.speechRate)
        assertEquals(1.0f, VoicePhrase.Begin.speechRate)
        assertTrue(VoicePhrase.UpNext("Squat", null).speechRate < 1.0f)
        assertTrue(VoicePhrase.RestFor(30, null).speechRate < 1.0f)
    }

    @Test fun testSkipIsAToneWithoutSpeechAndCompleteIsAChime() {
        assertEquals(listOf(Tone, Haptic(SessionHaptic.SELECTION)), allOn.outputs(SessionCueEvent.Skipped))
        assertEquals(listOf(Chime, Haptic(SessionHaptic.CELEBRATION), Speak(VoicePhrase.WorkoutComplete)), allOn.outputs(SessionCueEvent.WorkoutComplete()))
        // Right after an interval block's own celebration, words only.
        assertEquals(listOf(Speak(VoicePhrase.WorkoutComplete)), allOn.outputs(SessionCueEvent.WorkoutComplete(celebrates = false)))
        assertFalse(allOn.outputs(SessionCueEvent.WorkoutEnded).contains(Chime))
    }

    @Test fun testMasterMuteSilencesAudioButKeepsHapticsAndNeverBlocksEvents() {
        val muted = SessionCuePolicy(isMasterMuted = true)
        assertEquals(listOf(Haptic(SessionHaptic.TRANSITION)), muted.outputs(SessionCueEvent.PrepStarted("X", null, null)))
        assertEquals(emptyList<SessionCueOutput>(), muted.outputs(SessionCueEvent.PrepTick(3)))
        assertEquals(listOf(Haptic(SessionHaptic.TRANSITION)), muted.outputs(SessionCueEvent.RestStarted(30, null)))
        assertEquals(listOf(Haptic(SessionHaptic.SELECTION)), muted.outputs(SessionCueEvent.Skipped))
        assertEquals(listOf(Haptic(SessionHaptic.CELEBRATION)), muted.outputs(SessionCueEvent.WorkoutComplete()))
    }

    @Test fun testPerChannelPreferences() {
        val noVoice = SessionCuePolicy(voiceEnabled = false)
        assertEquals(listOf(Beep), noVoice.outputs(SessionCueEvent.PrepTick(3)))
        assertEquals(listOf(Ding, Haptic(SessionHaptic.TRANSITION)), noVoice.outputs(SessionCueEvent.RestStarted(30, "X")))

        val noSounds = SessionCuePolicy(soundsEnabled = false)
        assertEquals(listOf(Speak(VoicePhrase.Three)), noSounds.outputs(SessionCueEvent.PrepTick(3)))
        assertEquals(listOf(Haptic(SessionHaptic.SELECTION)), noSounds.outputs(SessionCueEvent.Skipped))

        val noHaptics = SessionCuePolicy(hapticsEnabled = false)
        assertEquals(listOf(Tone), noHaptics.outputs(SessionCueEvent.Skipped))
        assertEquals(listOf(Ding, line("Let's go!", VoiceCategory.MOTIVATIONAL)), noHaptics.outputs(SessionCueEvent.PrepEnded("Let's go!")))

        val silent = SessionCuePolicy(soundsEnabled = false, voiceEnabled = false, hapticsEnabled = false)
        assertEquals(emptyList<SessionCueOutput>(), silent.outputs(SessionCueEvent.WorkoutComplete()))
    }

    /** Voice Coaching Settings: each category silences its own lines and nothing else (IM-10.2). */
    @Test fun testVoiceCategoriesAreIndependent() {
        val noTiming = SessionCuePolicy(disabledCategories = setOf(VoiceCategory.TIMING))
        assertEquals(listOf(Beep), noTiming.outputs(SessionCueEvent.PrepTick(3)))
        assertEquals(3, noTiming.outputs(SessionCueEvent.PrepEnded("Go!")).size)
        val noMotivation = SessionCuePolicy(disabledCategories = setOf(VoiceCategory.MOTIVATIONAL))
        assertEquals(listOf(Ding, Haptic(SessionHaptic.TRANSITION)), noMotivation.outputs(SessionCueEvent.PrepEnded("Go!")))
        assertEquals(listOf(Beep, Speak(VoicePhrase.Three)), noMotivation.outputs(SessionCueEvent.PrepTick(3)))
        val noNavigation = SessionCuePolicy(disabledCategories = setOf(VoiceCategory.NAVIGATION))
        assertEquals(listOf(Ding, line("Great work! Set 1 is complete.", VoiceCategory.INSTRUCTIONAL)), noNavigation.outputs(SessionCueEvent.AwaitingSetLog(1)))
        val noForm = SessionCuePolicy(disabledCategories = setOf(VoiceCategory.FORM))
        assertEquals(emptyList<SessionCueOutput>(), noForm.outputs(SessionCueEvent.FormTip("Chest up.")))
    }

    @Test fun testSchedulerAnnouncesHalfwayOncePerSetAndOneCuePerSecond() {
        var now = 1_700_000_000_000L
        val scheduler = SessionCueScheduler(allOn) { now }
        assertEquals(listOf(Speak(VoicePhrase.Halfway)), scheduler.cues(SessionCueEvent.TimedSetTick(20, 40)))
        assertEquals("same second, no repeat", emptyList<SessionCueOutput>(), scheduler.cues(SessionCueEvent.TimedSetTick(20, 40)))
        assertEquals(listOf(Beep, Speak(VoicePhrase.Three)), scheduler.cues(SessionCueEvent.TimedSetTick(3, 40)))
        assertEquals(emptyList<SessionCueOutput>(), scheduler.cues(SessionCueEvent.TimedSetTick(3, 40)))
        // Backgrounded past the halfway mark and back: no late "Halfway".
        assertEquals(emptyList<SessionCueOutput>(), scheduler.cues(SessionCueEvent.TimedSetTick(20, 40)))
        scheduler.resetCountdown()
        assertEquals(listOf(Speak(VoicePhrase.Halfway)), scheduler.cues(SessionCueEvent.TimedSetTick(20, 40)))
        now += 1000
        assertEquals(3, scheduler.cues(SessionCueEvent.RestStarted(30, null)).size)
        assertEquals(2, scheduler.cues(SessionCueEvent.RestTick(3, 30)).size)
        assertEquals(emptyList<SessionCueOutput>(), scheduler.cues(SessionCueEvent.RestTick(3, 30)))
    }

    @Test fun testSchedulerRateLimitsSkipTonesOnTheClock() {
        var now = 1_700_000_000_000L
        val scheduler = SessionCueScheduler(allOn) { now }
        assertEquals(listOf(Tone, Haptic(SessionHaptic.SELECTION)), scheduler.cues(SessionCueEvent.Skipped))
        now += 100
        assertEquals("a double-tap within 0.3 s plays once", emptyList<SessionCueOutput>(), scheduler.cues(SessionCueEvent.Skipped))
        now += 500
        assertEquals(listOf(Tone, Haptic(SessionHaptic.SELECTION)), scheduler.cues(SessionCueEvent.Skipped))

        val muted = SessionCueScheduler(SessionCuePolicy(isMasterMuted = true)) { now }
        assertEquals("mute drops the tone, keeps the tap", listOf(Haptic(SessionHaptic.SELECTION)), muted.cues(SessionCueEvent.Skipped))
    }

    @Test fun testSpokenPrescriptionAndUpNext() {
        assertEquals("3 sets of 10 reps", SessionCuePhrasing.spokenPrescription("3 SETS × 10 REPS"))
        assertEquals("30 seconds", SessionCuePhrasing.spokenPrescription("30 SECONDS"))
        assertEquals("4 rounds of 12 reps", SessionCuePhrasing.spokenPrescription("4 ROUNDS × 12 REPS"))
        assertEquals("HIIT, 5:45", SessionCuePhrasing.spokenPrescription("HIIT · 5:45"))
        assertEquals("Tabata, 3:50", SessionCuePhrasing.spokenPrescription("TABATA · 3:50"))
        assertNull(SessionCuePhrasing.spokenPrescription(null))
        assertNull(SessionCuePhrasing.spokenPrescription("  "))
        assertEquals("Set 2, Ab Crunch", SessionCuePhrasing.spokenUpNext("Set 2 — Ab Crunch"))
        assertEquals("A2 Bench Press, 10 reps", SessionCuePhrasing.spokenUpNext("A2 Bench Press · 10 reps"))
        assertEquals("Barbell Squat, 3 of 8", SessionCuePhrasing.spokenUpNext("Barbell Squat · 3 × 8"))
        assertNull(SessionCuePhrasing.spokenUpNext(null))
    }

    @Test fun testPhrasePrioritiesKeepShortCuesIntact() {
        assertEquals(VoicePhrase.Priority.DROP_IF_BUSY, VoicePhrase.Three.priority)
        assertEquals(VoicePhrase.Priority.QUEUE, VoicePhrase.RestFor(30, null).priority)
        assertEquals(VoicePhrase.Priority.QUEUE, VoicePhrase.UpNext("X", null).priority)
        assertEquals(VoicePhrase.Priority.INTERRUPT, VoicePhrase.Line("Let's go!", VoiceCategory.MOTIVATIONAL).priority)
        assertTrue(VoicePhrase.Done.isShort)
        assertFalse(VoicePhrase.RestFor(30, null).isShort)
        assertFalse(VoicePhrase.One.interruptsSpeech)
        assertTrue(VoicePhrase.WorkoutComplete.interruptsSpeech)
        assertEquals(VoicePhrase.Two, VoicePhrase.countdown(2))
        assertEquals(VoicePhrase.Five, VoicePhrase.countdown(5))
        assertNull(VoicePhrase.countdown(6))
        assertNull(VoicePhrase.countdown(0))
        assertEquals("1 second", VoicePhrase.spokenSeconds(1))
        assertEquals("1 minute", VoicePhrase.spokenSeconds(60))
        assertEquals("1 minute 1 second", VoicePhrase.spokenSeconds(61))
    }

    /** The coaches own the voice; the router adds sound and haptics, and countdowns never vibrate. */
    @Test fun testIntervalRunnerEventsRouteThroughThePolicy() {
        assertEquals(listOf(Ding, Haptic(SessionHaptic.TRANSITION)), IntervalCueRouter.outputs(IntervalRunner.Event.TransitionToWork, allOn))
        assertEquals(listOf(Beep), IntervalCueRouter.outputs(IntervalRunner.Event.Tick(2), allOn))
        assertEquals(emptyList<SessionCueOutput>(), IntervalCueRouter.outputs(IntervalRunner.Event.Tick(4), allOn))
        assertEquals(listOf(Haptic(SessionHaptic.CONFIRMATION)), IntervalCueRouter.outputs(IntervalRunner.Event.AmrapExerciseConfirmed, allOn))
        assertEquals(listOf(Chime, Haptic(SessionHaptic.CELEBRATION)), IntervalCueRouter.outputs(IntervalRunner.Event.BlockComplete, allOn))
        assertEquals(emptyList<SessionCueOutput>(), IntervalCueRouter.outputs(IntervalRunner.Event.PrepareStarted, allOn))
    }
}
