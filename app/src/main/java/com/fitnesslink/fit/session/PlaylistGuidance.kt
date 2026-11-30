package com.fitnesslink.fit.session

import com.fitnesslink.fit.model.TaskSetConfig

/**
 * Playlist Mode guidance (Master Workout PRD §25, §27, §29) — pure rules the screens and tests
 * share. 1:1 port of iOS `PlaylistGuidance`.
 */
object PlaylistGuidance {
    // MARK: - Flexible Up Next (PRD §27.2)

    data class Badges(
        /** CURRENT EXERCISE: the exercise the user last logged / selected, while it still has incomplete entries. */
        val currentTaskId: String?,
        /** UP NEXT: the first incomplete exercise in workout order, excluding the current one. Null once everything is done. */
        val upNextTaskId: String?
    )

    /**
     * [order] = movement task ids in workout (display) order; [isComplete] = every required entry
     * of a task is done; [focus] = the exercise last logged / selected (any mode).
     *
     * Up Next is a recommendation only: selecting an exercise out of order changes [focus], never
     * [order], and nothing auto-scrolls.
     */
    fun badges(order: List<String>, isComplete: (String) -> Boolean, focus: String?): Badges {
        val current = focus?.takeIf { order.contains(it) && !isComplete(it) }
        val next = order.firstOrNull { it != current && !isComplete(it) }
        return Badges(current, next)
    }

    // MARK: - Data protection (PRD §25.6)

    enum class ExerciseActivity {
        /** Nothing performed and nothing typed. */
        NONE,
        /** User-entered metrics that are not confirmed yet. */
        UNCONFIRMED_METRICS,
        /** At least one completed (or logged) entry. */
        PERFORMED
    }

    fun activity(taskId: String, progress: SessionProgress, required: Int, loggedSets: Map<Int, TaskSetConfig>?): ExerciseActivity {
        val n = maxOf(required, 1)
        if (!loggedSets.isNullOrEmpty()) return ExerciseActivity.PERFORMED
        if (progress.states(taskId, n).contains(SetState.COMPLETED)) return ExerciseActivity.PERFORMED
        val typed = progress.unconfirmedSets().any { it.taskId == taskId }
        return if (typed) ExerciseActivity.UNCONFIRMED_METRICS else ExerciseActivity.NONE
    }

    /** Replace Exercise is offered only for an exercise with no completed activity ("replace what has not been performed"). */
    fun canReplace(activity: ExerciseActivity): Boolean = activity != ExerciseActivity.PERFORMED

    // MARK: - Finish gate (PRD §29.2 FIN-01, §23.10)

    /** Finish Workout needs at least one completed activity — elapsed time alone is not a workout. */
    fun canFinish(tally: WorkoutProgressUnits.Tally): Boolean = tally.hasCompletedActivity

    /** "↑ Tap here to log metrics" (PRD §28.8) — the same wording in Quick Start and Playlist. */
    const val LOGGING_HELPER = "↑ Tap here to log metrics"
}

/** End-of-workout "You Have Unconfirmed …" wording (PRD §29.3): Sets for individual exercises, Rounds for grouped blocks, Entries when mixed. */
object UnconfirmedEntriesCopy {
    enum class Kind { SETS, ROUNDS, ENTRIES }

    fun kind(groupIds: List<String>): Kind {
        val grouped = groupIds.count { it.isNotEmpty() }
        if (grouped == 0) return Kind.SETS
        if (grouped == groupIds.size) return Kind.ROUNDS
        return Kind.ENTRIES
    }

    fun noun(kind: Kind): String = when (kind) {
        Kind.SETS -> "Sets"
        Kind.ROUNDS -> "Rounds"
        Kind.ENTRIES -> "Entries"
    }

    fun title(kind: Kind): String = "You Have Unconfirmed ${noun(kind)}"
    fun reviewLabel(kind: Kind): String = "Review ${noun(kind)}"
    const val FINISH_LABEL = "Finish Without Completing"
    const val MESSAGE = "You entered metrics that have not yet been confirmed. Review or confirm them before finishing."
}
