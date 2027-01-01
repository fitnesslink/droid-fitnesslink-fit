package com.fitnesslink.fit.session

import com.fitnesslink.fit.model.IntervalMode
import com.fitnesslink.fit.model.UnilateralCopy
import com.fitnesslink.fit.model.WeightUnit
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

/**
 * Port of iOS `CoachRecordingTests`: every line the app can say on its own has a recording, cues are
 * joined from the right parts, what was never recorded is left out, and callers waiting for the voice
 * always hear back. Runs on the recordings in `assets/CoachVoice`; the TV app has a copy
 * (`scripts/sync_from_phone.sh`).
 */
class CoachRecordingTests {
    private val rate = CoachPlayer.RATE
    private lateinit var coach: CoachRecording
    private val output = FakeOutput()

    /** Says nothing, and remembers what it was asked to. */
    private class FakeOutput : CoachOutput {
        val said = mutableListOf<List<String>>()
        var clips = emptyList<File?>()
        var stops = 0
        private var finished: (() -> Unit)? = null
        override fun play(voice: String, pieces: List<CoachRecording.Piece>, finished: () -> Unit) {
            said.add(pieces.map { it.key })
            clips = pieces.map { it.clip }
            this.finished = finished
        }
        override fun stop() { stops += 1 }
        /** The last word of the announcement has been said. */
        fun finish() { finished!!() }
    }

    @Before fun setUp() {
        CoachRecording.files = { File("src/main/assets/${CoachPlayer.FOLDER}/$it").inputStream() }
        coach = CoachRecording.named("Jade")!!
        AudioCueService.output = output
    }

    @After fun tearDown() {
        AudioCueService.silenceVoice()
        AudioCueService.output = null
        AudioCueService.tipSound = { _, _ -> null }
        CoachRecording.files = null
    }

    private fun keys(text: String): List<String>? = coach.pieces(text)?.map { it.key }

    // MARK: - Every line is recorded

    /** A new or reworded line fails here until it is recorded (iOS tools/coach-voice/README.md). */
    @Test fun testEveryFixedLineIsRecorded() {
        val both = listOf(true, false)
        val lines = CoachLines.introductions + CoachLines.starts + CoachLines.strength + CoachLines.conditioning + CoachLines.recovery +
            CoachLines.mobility + CoachLines.finalSet + CoachLines.finalRound + CoachLines.completions + CoachLines.logSetReminders +
            listOf(
                CoachLines.finalCycle, CoachLines.logSet, CoachLines.switchSides, CoachLines.logBothSides, CoachLines.timedSetOver,
                CoachLines.tenSeconds, CoachLines.thirtySeconds, CoachLines.oneMinute, CoachLines.halfway, CoachLines.timesUp,
                CoachLines.sideSwitchAhead, CoachLines.oneMinuteOfRest
            ) +
            both.flatMap { listOf(CoachLines.roundDone(it), CoachLines.exerciseDone(it), CoachLines.blockLogging(it)) } +
            EmomCoach.starters + EmomCoach.roundDoneLong + EmomCoach.roundDoneShort + EmomCoach.timeLong +
            listOf(EmomCoach.timeShort, EmomCoach.letsWork, EmomCoach.tenSeconds, EmomCoach.blockComplete, "Last round! Give it all you've got!") +
            IntervalMode.entries.map(BlockCompletionCopy::spoken) +
            listOf(UnilateralCopy.Cue.RIGHT_SIDE, UnilateralCopy.Cue.LEFT_SIDE, UnilateralCopy.Cue.SWITCH_TO_LEFT, UnilateralCopy.Cue.BOTH_SIDES) +
            listOf(
                VoicePhrase.GetReady, VoicePhrase.Begin, VoicePhrase.Rest, VoicePhrase.FinalRound, VoicePhrase.InteractiveModeHint,
                VoicePhrase.Five, VoicePhrase.Four, VoicePhrase.Three, VoicePhrase.Two, VoicePhrase.One, VoicePhrase.Done, VoicePhrase.Halfway
            ).map { it.text }
        for (line in lines) assertEquals("not recorded as one line: $line", 1, coach.pieces(line)?.size)
    }

    @Test fun testEveryLineTheCoachesBuildCanBeSaid() {
        val said = mutableSetOf<String>()
        fun take(vararg events: SessionCueEvent) {
            for (event in events) SessionCuePolicy().outputs(event).filterIsInstance<SessionCueOutput.Speak>().mapTo(said) { it.phrase.text }
        }
        take(
            SessionCueEvent.AwaitingSetLog, SessionCueEvent.WorkoutEnded, SessionCueEvent.WorkoutComplete(), SessionCueEvent.TimedSetEnded,
            SessionCueEvent.SideCue(CoachLines.sideSwitchAhead, switching = true),
            SessionCueEvent.ExerciseStarted("Bench Press", "10 reps on each side at 85 pounds, starting with your right side"),
            SessionCueEvent.ExerciseStarted("Walking Lunge", "Alternate sides for 20 total reps at 85 pounds"),
            SessionCueEvent.PrepStarted("", null, null, structure = "Next up, an 8-round circuit. First exercise: Bench Press, 10 reps."),
            SessionCueEvent.PrepStarted(
                "Push-Up", "3 sets of 12 reps on each side at 32.5 pounds, starting with your right side",
                PhaseChangeCue("Warm-Up", "Cool Down"), intro = CoachLines.introductions[0]
            )
        )
        for (total in listOf(5, 10, 30, 45, 60, 90, 300)) {
            take(SessionCueEvent.RestStarted(total, "Barbell Back Squat. Set 2 of 3. 10 reps at 135 pounds", "Core"))
            for (left in 1 until total) take(
                SessionCueEvent.RestTick(left, total, "Round 2 of 3. Dumbbell Row. 12 reps", CoachLines.recovery[0]),
                SessionCueEvent.TimedSetTick(left, total)
            )
        }
        for (set in 2..12) take(SessionCueEvent.SetAdvanced(set, 12), SessionCueEvent.SetAdvanced(set, 12, "8 reps"))

        for (mode in IntervalMode.entries.filter { it != IntervalMode.EMOM }) {
            val interval = IntervalCoach()
            val base = IntervalCoach.Context(
                mode, phaseSeconds = 40, exercise = "Burpee", target = "10 reps", side = "Right side", next = "Jump Squat",
                round = 1, cycle = 2, cycles = 3, roundsCompleted = 2
            )
            for ((final, last, seconds) in listOf(Triple(false, false, 40), Triple(true, false, 20), Triple(false, true, 5), Triple(false, false, 90))) {
                val context = base.copy(isFinalRound = final, isFinalRecovery = last, phaseSeconds = seconds)
                val cues = (interval.workStarted(context) + interval.exerciseAdvanced(context, confirmed = true, completedRound = true)).toMutableList()
                cues += listOf(interval.recoveryStarted(context), interval.cycleRecoveryStarted(context), interval.blockCompleted(mode))
                for (left in 1 until seconds) cues += listOfNotNull(interval.workTick(left, context), interval.recoveryTick(left, context))
                cues.flatMapTo(said) { it.lines }
            }
        }
        for (round in 1..12) {
            val context = EmomCueContext(
                phase = com.fitnesslink.fit.model.IntervalPhase.WORK, round = round, totalRounds = 12, exerciseCount = 3, exerciseName = "Push-Up",
                spokenTarget = "15 reps", isTimeBased = false, phaseDuration = 60, secondsRemaining = 60, outcome = null
            )
            said.add(EmomCoach().roundStartLine(context))
        }
        for (text in said) assertNotNull("can't say: $text", coach.pieces(text))
        assertTrue("${said.size}", said.size > 70)
    }

    /** A movement's tip isn't in the app: it is said when its recording was downloaded, whole or not at all. */
    @Test fun testATipIsPlayedFromItsDownloadedRecording() {
        val tip = VoicePhrase.Line("Get ready to brace.", VoiceCategory.FORM)
        var finished = 0
        AudioCueService.speakSequence(listOf(tip)) { finished += 1 }
        assertEquals("nobody waits for a tip that can't be said", 1, finished)
        assertTrue(output.said.isEmpty())

        val sound = File("a1.audio")
        AudioCueService.tipSound = { text, voice -> sound.takeIf { text == tip.line && voice == "Jade" } }
        AudioCueService.speakSequence(listOf(VoicePhrase.GetReady, tip)) { finished += 1 }
        assertEquals(listOf(listOf("get ready", tip.line)), output.said)
        assertEquals(listOf(null, sound), output.clips)
        output.finish()
        assertEquals(2, finished)
    }

    // MARK: - Joining

    @Test fun testACueIsJoinedFromItsParts() {
        assertEquals(
            listOf("coming up", "barbell back squat", "3 sets of", "10 reps", "at 135 pounds", "get ready"),
            keys("Coming up, Barbell Back Squat. 3 sets of 10 reps at 135 pounds. Get ready.")
        )
        assertEquals(listOf("rest for 1 minute", "25 seconds"), keys("Rest for 1 minute 25 seconds."))
        assertEquals(listOf("next up a 3 round superset"), keys("Next up, a 3-round superset."))
        assertEquals(listOf("set 2 of 3", "10 reps on each side"), keys("Set 2 of 3. 10 reps on each side."))
        assertEquals(
            listOf("hiit", "4 rounds", "30 seconds", "work", "15 seconds", "rest", "first exercise", "burpee"),
            keys("HIIT, 4 rounds, 30 seconds work, 15 seconds rest. First exercise: Burpee.")
        )
        assertEquals(listOf(0.08, 0.26, 0.26), coach.pieces("Rest, 30 seconds. Get ready.")?.map { it.pause })
        assertEquals("spelling and hyphens don't matter", keys("Push-Up"), keys("push up"))
        assertEquals("nor do curly quotes", keys("Let's go!"), keys("Let’s go!"))
    }

    @Test fun testTargetsInTheirOnScreenFormAreReadOut() {
        assertEquals(keys("Plank, 30 seconds"), keys("Plank, 30s"))
        assertEquals(listOf("1 minute", "30 seconds"), keys("1:30 min"))
        assertEquals(keys("12 reps at 85 pounds"), keys("12 reps at 85 lbs"))
        assertEquals(listOf("1 minute"), keys("1 min"))
        assertEquals(listOf("2", "point", "5", "kilometers"), keys("2.5 km"))
    }

    @Test fun testAnyWeightCanBeSaid() {
        assertEquals(listOf("at", "1", "hundred", "37", "point", "3", "pounds"), keys("at 137.3 pounds"))
        assertEquals(listOf("at", "7", "hundred", "pounds"), keys("at 700 pounds"))
        for (tenth in 1..9999) {
            val weight = WeightUnit.format(tenth / 10.0)
            assertNotNull(weight, coach.pieces("10 reps at $weight pounds"))
            if (tenth % 7 == 0) assertNotNull(weight, coach.pieces("10 reps at $weight kilograms"))
        }
    }

    @Test fun testANameThatWasNeverRecordedIsLeftOut() {
        assertNull(keys("Coming up, Zorblax Flip, 10 reps. Get ready."))
        assertNull(keys(""))
        assertNull(keys("..."))
        fun said(text: String) = coach.piecesThatCanBeSaid(text).map { it.key }
        assertEquals(listOf("coming up", "10 reps", "get ready"), said("Coming up, Zorblax Flip. 10 reps. Get ready."))
        assertEquals(
            listOf("next phase", "strength", "coming up", "12 reps", "at 32.5 pounds"),
            said("Zorblax complete. Next phase, Strength. Coming up, Zorblax, 12 reps at 32.5 pounds.")
        )
        assertEquals(emptyList<String>(), said("Zorblax"))
        assertEquals("built from words other names share", listOf("seated", "kettlebell", "calf raise"), keys("Seated Kettlebell Calf Raise"))
    }

    @Test fun testThePausesGoBetweenThePartsOnly() {
        val pieces = coach.pieces("Coming up, Barbell Back Squat. 3 sets of 10 reps. Get ready.")!!
        val cuts = coach.cuts(pieces, rate)
        assertEquals(listOf(0.08, 0.26, 0.0, 0.26, 0.0).map { (it * rate).toInt() }, cuts.map { it.silence })
        assertTrue(cuts.sumOf { it.count + it.silence } in 2 * rate..7 * rate)
    }

    /** Countdown numbers have a second each, with the beep: long enough to be clear, and all alike. */
    @Test fun testTheCountdownIsClearAndEven() {
        for (voice in CoachRecording.voices) {
            val coach = CoachRecording.named(voice)!!
            for (n in 1..5) assertTrue("$voice $n", coach.cuts(coach.pieces("$n")!!, rate).single().count / rate.toDouble() in 0.35..0.7)
        }
    }

    @Test fun testEveryCoachHasTheSameRecordings() {
        val names = CoachRecording.voices.map { CoachRecording.named(it)!!.keys }
        assertTrue(names[0].size > 1800)
        for (other in names) assertEquals(names[0], other)
    }

    /** Members who picked one of the device's voices in an older version. */
    @Test fun testAnEarlierDeviceVoiceChoiceGetsTheCoach() {
        for (other in listOf("", "automatic", "Jade-tips", "en-us-x-iob-local")) {
            assertNull(other, CoachRecording.named(other))
            assertEquals("Jade", CoachRecording.chosen(other))
        }
        assertEquals("Jade", CoachRecording.chosen(null))
        assertEquals("Lawrence", CoachRecording.chosen("Lawrence"))
    }

    @Test fun testFindingIsQuickEnoughForTheBeat() {
        val text = "Superset, 3 rounds. First exercise: Bench Press, 10 reps. Second exercise: Dumbbell Row, 10 reps. Get ready."
        coach.pieces(text)
        val start = System.nanoTime()
        repeat(10) { coach.pieces(text) }
        assertTrue((System.nanoTime() - start) / 10 < 50_000_000)
    }

    // MARK: - Speaking

    @Test fun testWhoeverWaitsForTheVoiceHearsBackOnce() {
        var finished = 0
        AudioCueService.speakSequence(listOf(VoicePhrase.Line("Let's go!", VoiceCategory.MOTIVATIONAL), VoicePhrase.GetReady)) { finished += 1 }
        assertTrue(AudioCueService.isSpeaking)
        assertEquals(listOf(listOf("let's go", "get ready")), output.said)
        assertEquals(0, finished)
        output.finish()
        output.finish()
        assertEquals(1, finished)
        assertFalse(AudioCueService.isSpeaking)
    }

    /** Nothing but unrecorded words: silence, and the workout goes on. */
    @Test fun testWhatWasNeverRecordedIsSkippedAndReportsBack() {
        for (phrase in listOf(VoicePhrase.Line("Zorblax", VoiceCategory.INSTRUCTIONAL), VoicePhrase.Line("Keep your zorblax tight. Get ready.", VoiceCategory.FORM))) {
            var finished = false
            AudioCueService.speakSequence(listOf(phrase)) { finished = true }
            assertTrue(finished)
            assertFalse(AudioCueService.isSpeaking)
        }
        assertEquals(emptyList<List<String>>(), output.said)
        AudioCueService.speakSequence(
            listOf(VoicePhrase.Line("Let's go!", VoiceCategory.MOTIVATIONAL), VoicePhrase.Line("Zorblax", VoiceCategory.INSTRUCTIONAL), VoicePhrase.GetReady), null
        )
        assertEquals(listOf(listOf("let's go", "get ready")), output.said)
    }

    @Test fun testCuttingItOffReportsAtOnceAndNumbersNeverCut() {
        var finished = 0
        AudioCueService.speakSequence(listOf(VoicePhrase.UpNext("Bench Press", "10 reps"))) { finished += 1 }
        var dropped = false
        AudioCueService.speakSequence(listOf(VoicePhrase.Three)) { dropped = true }
        assertTrue(dropped)
        assertEquals(0, finished)
        AudioCueService.silenceVoice()
        assertEquals(1, finished)
        assertEquals(1, output.stops)
        assertFalse(AudioCueService.isSpeaking)
        output.finish()
        assertEquals("the player's own report comes too late to count", 1, finished)
    }

    @Test fun testARestWaitsForAShortWordAndCutsALongLine() {
        val order = mutableListOf<String>()
        AudioCueService.speakSequence(listOf(VoicePhrase.Done)) { order.add("done") }
        AudioCueService.speakSequence(listOf(VoicePhrase.RestFor(30, null))) { order.add("rest") }
        assertEquals("it wasn't cut", emptyList<String>(), order)
        output.finish()
        assertEquals(listOf("done"), order)
        assertEquals(listOf("rest for 30 seconds"), output.said.last())
        output.finish()
        assertEquals(listOf("done", "rest"), order)

        AudioCueService.speakSequence(listOf(VoicePhrase.UpNext("Bench Press", "10 reps"))) { order.add("cut") }
        AudioCueService.speak(VoicePhrase.RestFor(30, null))
        assertEquals("cut", order.last())
        assertTrue(AudioCueService.isSpeaking)
    }

    @Test fun testTheIntervalCoachDropsWhatMattersLess() {
        AudioCueService.speakCoach(listOf(EmomCue("Round 1. Burpee.", 2)))
        AudioCueService.speakCoach(listOf(EmomCue(listOf("Find your rhythm."), 5, VoiceCategory.MOTIVATIONAL)))
        assertEquals(1, output.said.size)
        AudioCueService.speakCoach(listOf(EmomCue("Time! Recover.", 1)))
        assertEquals(2, output.said.size)
        output.finish()
        AudioCueService.speakCoach(listOf(EmomCue(listOf("Find your rhythm."), 5, VoiceCategory.MOTIVATIONAL)))
        assertEquals("nothing is in flight any more", 3, output.said.size)
    }

    @Test fun testMuteSaysNothingAndReportsBack() {
        AudioCueService.isMasterMuted = true
        try {
            var finished = false
            AudioCueService.speakSequence(listOf(VoicePhrase.GetReady)) { finished = true }
            assertTrue(finished)
            assertEquals(emptyList<List<String>>(), output.said)
        } finally {
            AudioCueService.isMasterMuted = false
        }
    }

    /** Skipping fast through exercises. */
    @Test fun testTheVoiceSurvivesBeingCutOffAgainAndAgain() {
        var finished = 0
        for (n in 1..30) AudioCueService.speakSequence(listOf(VoicePhrase.UpNext("Zorblax", "$n reps"))) { finished += 1 }
        assertEquals(29, finished)
        output.finish()
        assertEquals(30, finished)
        assertFalse(AudioCueService.isSpeaking)
    }
}
