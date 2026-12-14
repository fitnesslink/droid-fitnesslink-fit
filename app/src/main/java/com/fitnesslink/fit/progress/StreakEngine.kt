package com.fitnesslink.fit.progress

import com.fitnesslink.fit.model.DashboardCalendar
import java.util.TimeZone

// Shared streak framework (Home Dashboard PRD Appendix A.3; iOS `StreakEngine`).

/** How one evaluation period (a day or a Sunday–Saturday week) stands. */
enum class StreakPeriodStatus {
    /** The period met its target (≥1 workout, weekly goal met, step goal met…). */
    QUALIFIED,
    /** A completed period that did not meet its target — resets the streak. */
    MISSED,
    /**
     * Data needed to judge the period is missing (e.g. no health sync). It
     * never counts as achieved and never bridges a gap (AC-SS-011).
     */
    UNVERIFIED
}

enum class StreakUnit {
    DAY, WEEK;

    fun label(count: Int): String = when (this) {
        DAY -> if (count == 1) "1 day" else "$count days"
        WEEK -> if (count == 1) "1 week" else "$count weeks"
    }
}

data class StreakResult(
    val current: Int,
    val longest: Int,
    /** Whether the in-progress period (today / this week) has qualified yet. */
    val currentPeriodQualified: Boolean
) {
    companion object {
        val ZERO = StreakResult(0, 0, false)
    }
}

/**
 * One streak calculator for Workout, Consistency, Food Logging, Step Goal
 * and Habit streaks. Rules shared by all of them (PRD §8.11–§13.8):
 * - each period counts once, however much activity it holds;
 * - the unfinished current period never resets the streak — it only adds to
 *   it once it qualifies (TP-WS-003, TP-CS-005, NT-FS-008, AC-SS-009);
 * - a completed missed or unverified period ends the run;
 * - calendar week/month boundaries never reset a daily streak.
 */
object StreakEngine {

    /**
     * @param earliest first period that can be judged (feature activation,
     *   first record or goal creation), epoch ms. Earlier periods are never
     *   fabricated (TP-CS-017, AC-SS-017).
     * @param status the status of the period starting at the given epoch ms.
     */
    fun evaluate(
        unit: StreakUnit,
        earliest: Long?,
        nowMs: Long = System.currentTimeMillis(),
        timeZone: TimeZone = TimeZone.getDefault(),
        status: (Long) -> StreakPeriodStatus
    ): StreakResult {
        earliest ?: return StreakResult.ZERO
        val currentStart = periodStart(nowMs, unit, timeZone)
        val firstStart = periodStart(earliest, unit, timeZone)
        if (firstStart > currentStart) return StreakResult.ZERO

        // Walk oldest → newest once, tracking the open run.
        var longest = 0
        var run = 0
        var cursor = firstStart
        var guard = 0
        while (cursor < currentStart && guard < 5000) {
            if (status(cursor) == StreakPeriodStatus.QUALIFIED) {
                run += 1
                longest = maxOf(longest, run)
            } else {
                run = 0
            }
            cursor = DashboardCalendar.addDays(cursor, if (unit == StreakUnit.DAY) 1 else 7, timeZone)
            guard += 1
        }
        // `run` is now the streak through the last COMPLETED period.
        val currentQualified = status(currentStart) == StreakPeriodStatus.QUALIFIED
        val current = run + if (currentQualified) 1 else 0
        return StreakResult(current, maxOf(longest, current), currentQualified)
    }

    /**
     * "At least one qualifying event per day" streaks (Workout Streak, Food
     * Logging Streak). Days with no event are missed.
     */
    fun daily(eventMillis: List<Long>, nowMs: Long = System.currentTimeMillis(), timeZone: TimeZone = TimeZone.getDefault()): StreakResult {
        val days = eventMillis.map { DashboardCalendar.startOfDay(it, timeZone) }.toSet()
        return evaluate(StreakUnit.DAY, days.minOrNull(), nowMs, timeZone) {
            if (it in days) StreakPeriodStatus.QUALIFIED else StreakPeriodStatus.MISSED
        }
    }

    /**
     * Weekly goal streak (Consistency Streak): a Sunday week qualifies once
     * its completed-workout count reaches that week's applicable goal.
     * [goalForWeek] returns null when no goal applied that week — such weeks
     * are unverified, so history is never fabricated (TP-CS-017).
     */
    fun weekly(
        eventMillis: List<Long>,
        goalForWeek: (Long) -> Int?,
        earliest: Long?,
        nowMs: Long = System.currentTimeMillis(),
        timeZone: TimeZone = TimeZone.getDefault()
    ): StreakResult {
        val counts = eventMillis.groupingBy { DashboardCalendar.startOfWeek(it, timeZone) }.eachCount()
        return evaluate(StreakUnit.WEEK, earliest, nowMs, timeZone) { week ->
            val goal = goalForWeek(week)
            when {
                goal == null || goal <= 0 -> StreakPeriodStatus.UNVERIFIED
                (counts[week] ?: 0) >= goal -> StreakPeriodStatus.QUALIFIED
                else -> StreakPeriodStatus.MISSED
            }
        }
    }

    fun periodStart(ms: Long, unit: StreakUnit, timeZone: TimeZone = TimeZone.getDefault()): Long =
        if (unit == StreakUnit.DAY) DashboardCalendar.startOfDay(ms, timeZone) else DashboardCalendar.startOfWeek(ms, timeZone)
}
