package com.fitnesslink.fit.session

import com.fitnesslink.fit.model.EmomMath
import com.fitnesslink.fit.model.IntervalMath
import com.fitnesslink.fit.model.IntervalMode
import com.fitnesslink.fit.model.WorkoutTask
import com.fitnesslink.fit.workouts.programming.IntervalSequencer
import kotlin.math.roundToInt

/**
 * Workout progress (Master Workout PRD §26): completed progress units ÷ the current total
 * programmed units of the active session. 1:1 port of iOS `WorkoutProgressUnits`.
 *
 * One unit per (PRD §26.3, contract §11):
 * - individual exercise → one set (session-added / deleted sets included);
 * - superset / circuit → one exercise entry within a round;
 * - Tabata / HIIT → one work interval (N × C per block, each member owning the intervals the
 *   sequence assigns it);
 * - EMOM → one round;
 * - AMRAP → the whole block (1);
 * - rest / recovery → excluded.
 *
 * Pure: reads the session's task list (session adds / removes are just a different list), its
 * [SessionProgress] and the per-task required iterations. Manual completion (the playlist
 * checkbox) records completed entries, so it counts like logging does; every entry is counted once.
 */
object WorkoutProgressUnits {
    enum class Kind { INDIVIDUAL, SUPERSET, CIRCUIT, TABATA, HIIT, EMOM, AMRAP }

    /** One training structure of the workout and its units. */
    data class Block(val kind: Kind, val taskIds: List<String>, val completed: Int, val total: Int)

    data class Tally(val completed: Int, val total: Int) {
        /** Whole percentage. Never 100 until every unit is done, so "100%" always means the whole programmed workout. */
        val percent: Int
            get() {
                if (total <= 0) return 0
                if (completed >= total) return 100
                val raw = (completed.toDouble() * 100 / total.toDouble()).roundToInt()
                return raw.coerceIn(0, 99)
            }

        val fraction: Float get() = if (total <= 0) 0f else minOf(1f, completed.toFloat() / total.toFloat())

        /** At least one completed activity — the Finish Workout gate (PRD §29.2 FIN-01, §23.10). Elapsed time alone never counts. */
        val hasCompletedActivity: Boolean get() = completed > 0
        val isComplete: Boolean get() = total > 0 && completed >= total

        companion object {
            val EMPTY = Tally(0, 0)
        }
    }

    fun tally(tasks: List<WorkoutTask>, progress: SessionProgress, required: Map<String, Int>): Tally {
        val all = blocks(tasks, progress, required)
        return Tally(all.sumOf { it.completed }, all.sumOf { it.total })
    }

    /**
     * Every block of the workout (individual exercises are one block each), in workout order.
     * Rests and other non-movement tasks are left out — they contribute nothing.
     */
    fun blocks(tasks: List<WorkoutTask>, progress: SessionProgress, required: Map<String, Int>): List<Block> {
        val out = mutableListOf<Block>()
        var i = 0
        while (i < tasks.size) {
            val gid = tasks[i].groupId
            var end = i + 1
            if (gid.isNotEmpty()) while (end < tasks.size && tasks[end].groupId == gid) end += 1
            val slice = tasks.subList(i, end)
            i = end
            val members = slice.filter { it.isMovement }
            if (members.isEmpty()) continue

            if (gid.isEmpty()) {
                for (task in members) {
                    val n = required[task.id] ?: maxOf(task.sets, 1)
                    out.add(Block(Kind.INDIVIDUAL, listOf(task.id), completedCount(progress, task.id, n), n))
                }
                continue
            }

            val lead = slice[0]
            when (kind(lead, members.size)) {
                Kind.AMRAP -> {
                    val done = members.all { progress.isExerciseCompleted(it.id, required[it.id] ?: 1) }
                    out.add(Block(Kind.AMRAP, members.map { it.id }, if (done) 1 else 0, 1))
                }
                Kind.EMOM -> {
                    val plan = EmomMath.plan(lead, members.size, lead.totalRounds)
                    var completed = 0
                    members.forEachIndexed { k, m ->
                        val occ = plan.occurrences(k)
                        completed += minOf(occ, completedCount(progress, m.id, maxOf(occ, required[m.id] ?: occ)))
                    }
                    out.add(Block(Kind.EMOM, members.map { it.id }, completed, maxOf(plan.totalRounds, 0)))
                }
                Kind.TABATA, Kind.HIIT -> {
                    val mode = if (lead.intervalMode == IntervalMode.TABATA) IntervalMode.TABATA else IntervalMode.HIIT
                    val plan = IntervalMath.plan(lead, rowTotalRounds = lead.totalRounds, mode = mode)
                    val occ = IntervalOccurrences.occurrences(members.size, plan.roundsPerSet, plan.sets)
                    var completed = 0
                    members.forEachIndexed { k, m ->
                        val o = occ.getOrElse(k) { 0 }
                        completed += minOf(o, completedCount(progress, m.id, maxOf(o, required[m.id] ?: o)))
                    }
                    out.add(Block(if (mode == IntervalMode.TABATA) Kind.TABATA else Kind.HIIT, members.map { it.id }, completed, occ.sum()))
                }
                Kind.SUPERSET, Kind.CIRCUIT, Kind.INDIVIDUAL -> {
                    var completed = 0
                    var total = 0
                    for (m in members) {
                        val n = required[m.id] ?: maxOf(m.rounds ?: m.totalRounds, 1)
                        total += n
                        completed += completedCount(progress, m.id, n)
                    }
                    out.add(Block(if (members.size == 2) Kind.SUPERSET else Kind.CIRCUIT, members.map { it.id }, completed, total))
                }
            }
        }
        return out
    }

    /**
     * Structure of a grouped block from its lead. Interval leads carry the mode; a mode-less legacy
     * interval is counted per entry like a circuit (its members' required rounds), never guessed.
     */
    fun kind(lead: WorkoutTask, memberCount: Int): Kind = when (lead.intervalMode) {
        IntervalMode.EMOM -> Kind.EMOM
        IntervalMode.AMRAP -> Kind.AMRAP
        IntervalMode.TABATA -> Kind.TABATA
        IntervalMode.HIIT -> Kind.HIIT
        null -> if (memberCount == 2) Kind.SUPERSET else Kind.CIRCUIT
    }

    private fun completedCount(progress: SessionProgress, taskId: String, n: Int): Int {
        if (n <= 0) return 0
        return progress.states(taskId, n).count { it == SetState.COMPLETED }
    }
}

/** Tabata / HIIT work-interval ownership (PRD §15 + §26.3). Port of the iOS `IntervalSequencer` extension. */
object IntervalOccurrences {
    /** Work intervals each member plays over the whole block: its per-cycle share × cycles. Sums to N × C. */
    fun occurrences(exerciseCount: Int, roundsPerCycle: Int, cycles: Int): List<Int> {
        val c = maxOf(1, cycles)
        return IntervalSequencer.distribution(exerciseCount, roundsPerCycle).map { it * c }
    }

    /**
     * How many work intervals each member has played once [played] intervals of the block are
     * done, following the per-cycle [order] (restarting every cycle). Keyed by member id.
     */
    fun playedByMember(memberIds: List<String>, order: List<Int>, played: Int): Map<String, Int> {
        val out = LinkedHashMap<String, Int>()
        memberIds.forEach { out[it] = 0 }
        if (memberIds.isEmpty() || order.isEmpty() || played <= 0) return out
        for (j in 0 until played) {
            val k = order[j % order.size]
            if (k < 0 || k >= memberIds.size) continue
            out[memberIds[k]] = (out[memberIds[k]] ?: 0) + 1
        }
        return out
    }
}
