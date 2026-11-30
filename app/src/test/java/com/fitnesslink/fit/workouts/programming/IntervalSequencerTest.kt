package com.fitnesslink.fit.workouts.programming

import com.fitnesslink.fit.model.IntervalSequence
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Master Workout PRD §6 sequencing — must match iOS `IntervalSequencer` exactly. */
class IntervalSequencerTest {

    @Test fun `alternate cycles through exercises`() {
        assertEquals(listOf(0, 1, 0, 1, 0, 1, 0, 1), IntervalSequencer.order(2, 8, IntervalSequence.ALTERNATE))
        assertEquals(listOf(0, 1, 2, 0, 1, 2, 0, 1), IntervalSequencer.order(3, 8, IntervalSequence.ALTERNATE))
    }

    @Test fun `null sequence means alternate`() {
        assertEquals(IntervalSequencer.order(2, 5, IntervalSequence.ALTERNATE), IntervalSequencer.order(2, 5, null))
        assertEquals(listOf(0, 1, 0, 1, 0), IntervalSequencer.order(2, 5, null))
    }

    @Test fun `sequential runs consecutive intervals per exercise`() {
        assertEquals(listOf(0, 0, 0, 0, 1, 1, 1, 1), IntervalSequencer.order(2, 8, IntervalSequence.SEQUENTIAL))
        assertEquals(listOf(0, 0, 1, 1, 2, 2), IntervalSequencer.order(3, 6, IntervalSequence.SEQUENTIAL))
    }

    @Test fun `sequential uneven gives leftovers to the first exercises`() {
        assertEquals(listOf(0, 0, 0, 1, 1), IntervalSequencer.order(2, 5, IntervalSequence.SEQUENTIAL))
        assertEquals(listOf(0, 0, 0, 1, 1, 1, 2, 2), IntervalSequencer.order(3, 8, IntervalSequence.SEQUENTIAL))
    }

    @Test fun `single exercise and degenerate counts`() {
        assertEquals(listOf(0, 0, 0), IntervalSequencer.order(1, 3, IntervalSequence.SEQUENTIAL))
        // E ≤ 0 is treated as one exercise (iOS parity); N ≤ 0 is an empty cycle.
        assertEquals(List(8) { 0 }, IntervalSequencer.order(0, 8, null))
        assertEquals(emptyList<Int>(), IntervalSequencer.order(2, 0, null))
    }

    @Test fun `exercise index restarts every cycle`() {
        // N=5, E=2 alternate: cycle 1 = A B A B A, cycle 2 restarts at A.
        assertEquals(0, IntervalSequencer.exerciseIndex(4, 2, 5, null))
        assertEquals(0, IntervalSequencer.exerciseIndex(5, 2, 5, null))
        assertEquals(1, IntervalSequencer.exerciseIndex(6, 2, 5, null))
    }

    @Test fun `distribution is base plus leftovers`() {
        assertEquals(listOf(3, 2), IntervalSequencer.distribution(2, 5))
        assertEquals(listOf(4, 4), IntervalSequencer.distribution(2, 8))
        assertEquals(listOf(3, 3, 2), IntervalSequencer.distribution(3, 8))
        assertEquals(listOf(1, 0, 0), IntervalSequencer.distribution(3, 1))
        assertEquals(listOf(8), IntervalSequencer.distribution(0, 8))
    }

    @Test fun `distribution matches the actual order for both sequences`() {
        for (e in 1..4) for (n in 1..12) for (seq in IntervalSequence.entries) {
            val order = IntervalSequencer.order(e, n, seq)
            val counted = List(e) { k -> order.count { it == k } }
            assertEquals("E=$e N=$n $seq", IntervalSequencer.distribution(e, n), counted)
        }
    }

    @Test fun `adjustments offer nearest multiples`() {
        assertEquals(listOf(4, 6), IntervalSequencer.adjustments(2, 5))
        assertEquals(listOf(6, 9), IntervalSequencer.adjustments(3, 8))
        assertEquals(listOf(3), IntervalSequencer.adjustments(3, 1))
        assertEquals(listOf(3), IntervalSequencer.adjustments(3, 2))
        assertEquals(emptyList<Int>(), IntervalSequencer.adjustments(2, 8))
        assertEquals(emptyList<Int>(), IntervalSequencer.adjustments(1, 7))
    }

    @Test fun `even check`() {
        assertTrue(IntervalSequencer.isEven(2, 8))
        assertTrue(IntervalSequencer.isEven(1, 5))
        assertFalse(IntervalSequencer.isEven(2, 5))
    }

    @Test fun `banner and preview copy`() {
        assertEquals(
            "Uneven exercise distribution: Squat 3 intervals, Push-Up 2 intervals.",
            IntervalSequencer.distributionMessage(listOf("Squat", "Push-Up"), 5)
        )
        assertEquals("Uneven exercise distribution: Squat 1 interval, Push-Up 0 intervals, Lunge 0 intervals.",
            IntervalSequencer.distributionMessage(listOf("Squat", "Push-Up", "Lunge"), 1))
        assertEquals("Even exercise distribution", IntervalSequencer.distributionMessage(listOf("Squat", "Push-Up"), 8))
        assertEquals("Squat 3 intervals, Push-Up 2 intervals", IntervalSequencer.distributionText(listOf("Squat", "Push-Up"), 5))
        assertEquals("A", IntervalSequencer.letter(0))
        assertEquals("Z", IntervalSequencer.letter(25))
        assertEquals("AA", IntervalSequencer.letter(26))
    }
}
