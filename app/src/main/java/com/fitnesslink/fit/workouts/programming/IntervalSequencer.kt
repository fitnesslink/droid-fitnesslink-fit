package com.fitnesslink.fit.workouts.programming

import com.fitnesslink.fit.model.IntervalSequence

/**
 * Master Workout PRD §6 (§15.4) — which exercise runs in each work interval
 * of a Tabata / HIIT cycle. Pure; 1:1 port of iOS `IntervalSequencer`.
 *
 * N = rounds per cycle (TOTAL work intervals, the lead's `rounds`), E =
 * exercises in the block (≤ 0 is treated as 1). The sequence restarts at the
 * first exercise every cycle, so one cycle's order is the whole story.
 * - alternate: round i → exercise `i % E`.
 * - sequential: exercise k gets `N / E` consecutive intervals, the first
 *   `N % E` exercises one more.
 */
object IntervalSequencer {

    /** Exercise index (0-based) for every work interval of ONE cycle; a runner uses `order(...)[roundIndexWithinCycle]`. */
    fun order(exerciseCount: Int, roundsPerCycle: Int, sequence: IntervalSequence?): List<Int> {
        val e = maxOf(1, exerciseCount)
        val n = maxOf(0, roundsPerCycle)
        return when (IntervalSequence.resolved(sequence)) {
            IntervalSequence.ALTERNATE -> List(n) { it % e }
            IntervalSequence.SEQUENTIAL -> distribution(e, n).flatMapIndexed { k, count -> List(count) { k } }
        }
    }

    /** Exercise index for 0-based round [round] (rounds past N wrap with the cycle restart). */
    fun exerciseIndex(round: Int, exerciseCount: Int, roundsPerCycle: Int, sequence: IntervalSequence?): Int {
        val o = order(exerciseCount, roundsPerCycle, sequence)
        if (o.isEmpty()) return 0
        return o[((round % o.size) + o.size) % o.size]
    }

    /** Work intervals per exercise in one cycle: base `N / E`, the first `N % E` exercises +1. Same counts for both sequences. */
    fun distribution(exerciseCount: Int, roundsPerCycle: Int): List<Int> {
        val e = maxOf(1, exerciseCount)
        val n = maxOf(0, roundsPerCycle)
        val base = n / e
        val extra = n % e
        return List(e) { k -> base + if (k < extra) 1 else 0 }
    }

    fun isEven(exerciseCount: Int, roundsPerCycle: Int): Boolean = roundsPerCycle % maxOf(1, exerciseCount) == 0

    /**
     * One-tap corrections for an uneven distribution: the nearest multiples
     * of E below (only if ≥ E) and above. Empty when even.
     * N=5, E=2 → [4, 6]; N=1, E=3 → [3].
     */
    fun adjustments(exerciseCount: Int, rounds: Int): List<Int> {
        val e = maxOf(1, exerciseCount)
        if (rounds % e == 0) return emptyList()
        val down = (rounds / e) * e
        val up = down + e
        return if (down >= e) listOf(down, up) else listOf(up)
    }

    /** "Squat 3 intervals, Push-Up 2 intervals" for the uneven banner (iOS `distributionText`). */
    fun distributionText(names: List<String>, roundsPerCycle: Int): String {
        val counts = distribution(names.size, roundsPerCycle)
        return names.zip(counts).joinToString(", ") { (name, c) -> "$name $c ${if (c == 1) "interval" else "intervals"}" }
    }

    /**
     * Full banner line (PRD §6): "Even exercise distribution" or
     * "Uneven exercise distribution: Squat 3 intervals, Push-Up 2 intervals."
     */
    fun distributionMessage(names: List<String>, roundsPerCycle: Int): String =
        if (isEven(names.size, roundsPerCycle)) "Even exercise distribution"
        else "Uneven exercise distribution: ${distributionText(names, roundsPerCycle)}."

    /** Letter label for a member index (A, B, … Z, AA …) used by the sequence preview chips ("A R1"). */
    fun letter(index: Int): String {
        var i = maxOf(0, index)
        val sb = StringBuilder()
        do {
            sb.insert(0, 'A' + (i % 26))
            i = i / 26 - 1
        } while (i >= 0)
        return sb.toString()
    }
}
