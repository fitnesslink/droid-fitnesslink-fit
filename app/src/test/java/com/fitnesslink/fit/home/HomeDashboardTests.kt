package com.fitnesslink.fit.home

import com.fitnesslink.fit.model.CompactFormat
import com.fitnesslink.fit.model.DashboardCalendar
import com.fitnesslink.fit.model.ReportTimeRange
import com.fitnesslink.fit.model.onboarding.FitnessGoal
import com.fitnesslink.fit.network.ApiClient
import com.fitnesslink.fit.progress.StreakEngine
import com.fitnesslink.fit.progress.StreakPeriodStatus
import com.fitnesslink.fit.progress.StreakUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

/** Home Dashboard PRD v1.0 waves 1–3 (mirrors iOS `HomeDashboardTests`). */
class HomeDashboardTests {
    private val tz: TimeZone = TimeZone.getTimeZone("America/New_York")

    private fun date(y: Int, m: Int, d: Int, h: Int = 12, min: Int = 0): Long =
        Calendar.getInstance(tz).apply { clear(); set(y, m - 1, d, h, min) }.timeInMillis

    // MARK: Registry

    @Test fun registryHas47UniqueStableIds() {
        assertEquals(47, DashboardCardID.entries.size)
        assertEquals(47, DashboardCardID.entries.map { it.rawValue }.toSet().size)
        assertEquals(DashboardCardID.WORKOUTS, DashboardCardID.fromRaw("TP-01"))
        assertNull(DashboardCardID.fromRaw("ZZ-99"))
    }

    @Test fun unreleasedAndConditionalCardsAreHidden() {
        val released = DashboardCardID.released
        assertFalse(DashboardCardID.CONSISTENCY_STREAK in released)
        assertFalse(DashboardCardID.GOALS_AND_HABITS in released)
        assertFalse(DashboardCardID.HABIT_STREAK in released)
        assertTrue(DashboardCardID.WORKOUTS in released)
        assertTrue(released.all { it.isReleased })
    }

    @Test fun everyReleasedCardHasRouteAndSearchTerms() {
        DashboardCardID.released.forEach {
            assertTrue(it.rawValue, it.route.isNotBlank())
            assertTrue(it.rawValue, it.searchTerms.contains(it.title.lowercase().split(" ").first()))
        }
    }

    // MARK: Config

    @Test fun configRoundTripsInOrder() {
        val cards = listOf(DashboardCardID.SLEEP, DashboardCardID.WORKOUTS, DashboardCardID.PROTEIN)
        val json = ApiClient.gson.toJson(DashboardConfig.of(cards))
        val decoded = ApiClient.gson.fromJson(json, DashboardConfig::class.java)
        assertEquals(cards, decoded.cardIDs)
        assertTrue(json.contains("\"cardId\":\"RW-01\""))
        assertTrue(json.contains("\"dashboardVersion\":1"))
    }

    @Test fun configSortsByPositionDropsUnknownUnreleasedDuplicatesAndCapsAtEight() {
        val entries = listOf(
            DashboardCardEntry("NT-01", 2), DashboardCardEntry("TP-01", 0), DashboardCardEntry("ZZ-99", 1),
            DashboardCardEntry("TP-10", 3), DashboardCardEntry("TP-01", 4)
        ) + listOf("TP-02", "TP-03", "TP-04", "TP-05", "TP-06", "TP-07", "TP-08").mapIndexed { i, id -> DashboardCardEntry(id, 10 + i) }
        val ids = DashboardConfig(1, entries).cardIDs
        assertEquals(8, ids.size)
        assertEquals(DashboardCardID.WORKOUTS, ids[0])
        assertEquals(DashboardCardID.CALORIES, ids[1])
        assertFalse(DashboardCardID.CONSISTENCY_STREAK in ids)
        assertEquals(ids.size, ids.toSet().size)
    }

    @Test fun savedEmptyDashboardStaysEmpty() {
        val decoded = ApiClient.gson.fromJson("""{"dashboardVersion":1,"cards":[]}""", DashboardConfig::class.java)
        assertTrue(decoded.cardIDs.isEmpty())
        val missing = ApiClient.gson.fromJson("""{"dashboardVersion":1}""", DashboardConfig::class.java)
        assertTrue(missing.cardIDs.isEmpty())
    }

    // MARK: Defaults

    @Test fun migratedUsersKeepTheirFourCards() {
        assertEquals(
            listOf(DashboardCardID.WORKOUTS, DashboardCardID.TRAINING_VOLUME, DashboardCardID.CALORIES, DashboardCardID.WORKOUT_STREAK),
            DashboardDefaults.migrated
        )
    }

    @Test fun personalizedUsesThreePrimaryAndOneSecondary() {
        assertEquals(
            listOf(DashboardCardID.CALORIES, DashboardCardID.BODY_WEIGHT, DashboardCardID.WORKOUTS, DashboardCardID.TRAINING_VOLUME),
            DashboardDefaults.personalized(FitnessGoal.LOSE_WEIGHT, FitnessGoal.BUILD_MUSCLE)
        )
    }

    @Test fun personalizedSkipsUnreleasedAndDuplicates() {
        // Get Stronger lists Consistency Streak (unreleased) — topped up from fallbacks.
        val cards = DashboardDefaults.personalized(FitnessGoal.BUILD_STRENGTH, null)
        assertEquals(4, cards.size)
        assertEquals(cards.size, cards.toSet().size)
        assertTrue(cards.all { it.isReleased })
        assertEquals(listOf(DashboardCardID.WORKOUTS, DashboardCardID.TRAINING_VOLUME, DashboardCardID.PERSONAL_RECORDS), cards.take(3))
    }

    @Test fun noGoalFallsBackToOverallHealth() {
        assertEquals(
            listOf(DashboardCardID.WORKOUTS, DashboardCardID.TODAYS_NUTRITION, DashboardCardID.TODAYS_ACTIVITY, DashboardCardID.SLEEP),
            DashboardDefaults.personalized(null, null)
        )
    }

    @Test fun goalMappingMatchesAgreedProfiles() {
        assertEquals(DashboardProfile.IMPROVE_FITNESS, DashboardProfile.of(FitnessGoal.ENDURANCE))
        assertEquals(DashboardProfile.IMPROVE_FITNESS, DashboardProfile.of(FitnessGoal.ATHLETIC_PERFORMANCE))
        assertEquals(DashboardProfile.OVERALL_HEALTH, DashboardProfile.of(FitnessGoal.GENERAL_FITNESS))
        assertEquals(DashboardProfile.OVERALL_HEALTH, DashboardProfile.of(FitnessGoal.MOBILITY))
        assertEquals(DashboardProfile.OVERALL_HEALTH, DashboardProfile.of(FitnessGoal.MAINTAIN_FITNESS))
    }

    // MARK: Periods

    @Test fun thisWeekStartsSunday() {
        val wed = date(2026, 12, 16, 15)
        assertEquals(date(2026, 12, 13, 0), ReportTimeRange.THIS_WEEK.startMillis(wed, tz))
        val sun = date(2026, 12, 13, 8)
        assertEquals(date(2026, 12, 13, 0), DashboardCalendar.startOfWeek(sun, tz))
    }

    @Test fun todayComparesSameElapsedPortionOfYesterday() {
        val now = date(2026, 12, 16, 15, 30)
        val prev = ReportTimeRange.TODAY.previousInterval(now, tz)!!
        assertEquals(date(2026, 12, 15, 0), prev.first)
        assertEquals(date(2026, 12, 15, 15, 30), prev.last + 1)
    }

    @Test fun thisWeekComparesSameElapsedPortionOfPreviousWeek() {
        val now = date(2026, 12, 16, 15)
        val prev = ReportTimeRange.THIS_WEEK.previousInterval(now, tz)!!
        assertEquals(date(2026, 12, 6, 0), prev.first)
        assertEquals(date(2026, 12, 9, 15), prev.last + 1)
    }

    // MARK: Compact format

    @Test fun compactNumbers() {
        assertEquals("850", CompactFormat.number(850.0))
        assertEquals("3.1k", CompactFormat.number(3_100.0))
        assertEquals("3k", CompactFormat.number(3_000.0))
        assertEquals("12.5k", CompactFormat.number(12_479.0))
        assertEquals("1.25M", CompactFormat.number(1_250_000.0))
        assertEquals("1M", CompactFormat.number(999_950.0))
    }

    @Test fun compactDurationAndRpe() {
        assertEquals("25m", CompactFormat.duration(25 * 60.0))
        assertEquals("1h", CompactFormat.duration(60 * 60.0))
        assertEquals("2h 38m", CompactFormat.duration(158 * 60.0))
        assertEquals("6.1/10", CompactFormat.rpe(6.13))
    }

    // MARK: Streaks

    @Test fun dailyStreakDoesNotResetBeforeTodayEnds() {
        val now = date(2026, 12, 16, 9)
        val events = listOf(date(2026, 12, 13), date(2026, 12, 14), date(2026, 12, 15))
        val result = StreakEngine.daily(events, now, tz)
        assertEquals(3, result.current)
        assertFalse(result.currentPeriodQualified)
    }

    @Test fun dailyStreakCountsTodayOnceAndManyEventsOnce() {
        val now = date(2026, 12, 16, 20)
        val events = listOf(date(2026, 12, 15, 8), date(2026, 12, 15, 18), date(2026, 12, 16, 7))
        val result = StreakEngine.daily(events, now, tz)
        assertEquals(2, result.current)
        assertTrue(result.currentPeriodQualified)
    }

    @Test fun missedDayEndsRunButKeepsLongest() {
        val now = date(2026, 12, 16, 9)
        val events = listOf(date(2026, 12, 10), date(2026, 12, 11), date(2026, 12, 12), date(2026, 12, 14))
        val result = StreakEngine.daily(events, now, tz)
        assertEquals(0, result.current)
        assertEquals(3, result.longest)
    }

    @Test fun dailyStreakCrossesMonthBoundary() {
        val now = date(2027, 1, 2, 20)
        val events = listOf(date(2026, 12, 30), date(2026, 12, 31), date(2027, 1, 1), date(2027, 1, 2))
        assertEquals(4, StreakEngine.daily(events, now, tz).current)
    }

    @Test fun weeklyStreakSkipsUnverifiedWeeksWithoutFabricating() {
        val now = date(2026, 12, 16, 9)
        val week1 = date(2026, 11, 30)
        val events = listOf(date(2026, 12, 1), date(2026, 12, 2), date(2026, 12, 7), date(2026, 12, 9))
        val result = StreakEngine.weekly(events, { 2 }, earliest = week1, nowMs = now, timeZone = tz)
        assertEquals(2, result.current)
        assertFalse(result.currentPeriodQualified)
        val noGoal = StreakEngine.weekly(events, { null }, earliest = week1, nowMs = now, timeZone = tz)
        assertEquals(0, noGoal.current)
    }

    @Test fun evaluateWithoutHistoryIsZero() {
        assertEquals(0, StreakEngine.evaluate(StreakUnit.DAY, null, date(2026, 12, 16), tz) { StreakPeriodStatus.QUALIFIED }.current)
        assertEquals("1 day", StreakUnit.DAY.label(1))
        assertEquals("3 weeks", StreakUnit.WEEK.label(3))
    }

    // MARK: Card content

    @Test fun ringFractionCapsAtOne() {
        assertEquals(0.5, DashboardCardContent.Ring(2, 4).fraction, 0.0001)
        assertEquals(1.0, DashboardCardContent.Ring(5, 4).fraction, 0.0001)
        assertEquals(0.0, DashboardCardContent.Ring(0, 0).fraction, 0.0001)
    }

    @Test fun cardPeriodsAreFixed() {
        assertEquals("This week", DashboardCardID.WORKOUTS.periodLabel)
        assertEquals(ReportTimeRange.THIS_WEEK, DashboardCardID.WORKOUTS.period.reportRange)
        assertEquals(ReportTimeRange.TODAY, DashboardCardID.CALORIES.period.reportRange)
        assertEquals(ReportTimeRange.SEVEN_DAYS, DashboardCardID.AVERAGE_SLEEP.period.reportRange)
    }
}
