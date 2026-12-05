package com.fitnesslink.fit.goals

import com.fitnesslink.fit.model.Goal
import com.fitnesslink.fit.model.GoalConfig
import com.fitnesslink.fit.model.GoalDay
import com.fitnesslink.fit.model.GoalJson
import com.fitnesslink.fit.model.GoalReminder
import com.fitnesslink.fit.model.GoalStatus
import com.fitnesslink.fit.model.GoalType
import com.fitnesslink.fit.model.Habit
import com.fitnesslink.fit.model.HabitCatalog
import com.fitnesslink.fit.model.HabitDraft
import com.fitnesslink.fit.model.HabitIdentity
import com.fitnesslink.fit.model.HabitReminderTime
import com.fitnesslink.fit.model.HabitSchedule
import com.fitnesslink.fit.model.ReminderTimePreset
import com.fitnesslink.fit.model.SupportingHabitLink
import com.fitnesslink.fit.model.WeekdayPreset
import com.fitnesslink.fit.ui.goals.nextReminderTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * Goals & Progress Tools PRD 2.0 supporting-habit rules (contract
 * docs/parity/GOALS_PRD_V2.md §1–§6): streak, effective associations with
 * legacy links, identity dedup, reminder window, weekday presets and the
 * config JSON round-trip. 2026-12-06 is a Sunday.
 */
class SupportingHabitsTests {

    @Before
    fun fixCalendar() {
        GoalDay.zone = ZoneId.of("UTC")
        GoalDay.firstDayOfWeek = DayOfWeek.SUNDAY
    }

    private val sun = LocalDate.of(2026, 12, 6)
    private fun day(d: Int) = LocalDate.of(2026, 12, d)

    private fun goal(id: String, title: String = id, status: GoalStatus = GoalStatus.Active, links: List<SupportingHabitLink>? = null): Goal {
        val g = Goal(id = id, title = title, goalType = GoalType.BodyComposition, status = status)
        return if (links == null) g else g.withSettings(g.settings.copy(supportingHabits = links))
    }

    private fun habit(id: String, title: String = id, goalId: String? = null, days: List<Int>? = null, createdAt: Long = 0L) =
        Habit(id = id, title = title, goalId = goalId, frequencyDays = days, createdAt = createdAt)

    private fun link(habitId: String, days: List<Int>? = null, reminders: List<HabitReminderTime> = emptyList(),
                     enabled: Boolean = reminders.isNotEmpty(), stop: Boolean = true, home: Boolean = true) =
        SupportingHabitLink(addedAt = "2026-12-01T00:00:00Z", habitId = habitId, weekdays = days, reminderTimes = reminders,
            remindersEnabled = enabled, stopRemindersAfterCompletion = stop, showOnHome = home)

    // MARK: - Streak (§4)

    @Test
    fun streakCountsConsecutiveCompletedScheduledDays() {
        val done = setOf(day(4), day(5), sun)
        assertEquals(3, HabitStreaks.current(done, HabitSchedule.ALL_DAYS.toSet(), sun, day(1)))
    }

    @Test
    fun pendingTodayDoesNotBreakStreak() {
        val done = setOf(day(4), day(5))
        assertEquals(2, HabitStreaks.current(done, HabitSchedule.ALL_DAYS.toSet(), sun, day(1)))
    }

    @Test
    fun missedScheduledDayBreaksStreak() {
        val done = setOf(day(3), day(5))
        assertEquals(1, HabitStreaks.current(done, HabitSchedule.ALL_DAYS.toSet(), sun, day(1)))
    }

    @Test
    fun unscheduledDaysNeitherAddNorBreak() {
        // Mon–Fri habit, Sunday today: Sat / Sun are skipped, Fri + Thu count.
        val done = setOf(day(3), day(4), day(5))
        assertEquals(2, HabitStreaks.current(done, HabitSchedule.MON_FRI.toSet(), sun, day(1)))
    }

    @Test
    fun streakStopsAtHabitStartDay() {
        val done = (1..6).map(::day).toSet() + LocalDate.of(2026, 11, 30)
        assertEquals(3, HabitStreaks.current(done, HabitSchedule.ALL_DAYS.toSet(), sun, day(4)))
    }

    // MARK: - Effective associations (§1.4)

    @Test
    fun legacyGoalDerivesLinksFromHabitGoalId() {
        val g = goal("g1")
        val h = habit("H1", goalId = "G1", days = listOf(2, 4, 6))
        val index = HabitAssociationIndex(listOf(g), listOf(h))
        val links = index.links("h1")
        assertEquals(1, links.size)
        assertTrue(links.single().derived)
        assertEquals(listOf(2, 4, 6), links.single().link.days)
        assertTrue(links.single().link.showOnHome)
        assertFalse(links.single().link.remindersEnabled)
        assertTrue(index.isScheduled("h1", day(7)))      // Monday
        assertFalse(index.isScheduled("h1", day(8)))     // Tuesday
    }

    @Test
    fun configLinksReplaceLegacyDerivation() {
        // A config (even empty) means the legacy goalId no longer links the habit.
        val g = goal("g1", links = emptyList())
        val h = habit("h1", goalId = "g1")
        val index = HabitAssociationIndex(listOf(g), listOf(h))
        assertTrue(index.isOrphan("h1"))
        assertFalse(index.isScheduled("h1", sun))
    }

    @Test
    fun scheduledAndHomeAreUnionsOverActiveLinks() {
        val a = goal("a", links = listOf(link("h1", days = listOf(2), home = false)))
        val b = goal("b", links = listOf(link("h1", days = listOf(3), home = true)))
        val paused = goal("p", status = GoalStatus.Paused, links = listOf(link("h1", days = listOf(1))))
        val index = HabitAssociationIndex(listOf(a, b, paused), listOf(habit("h1")))
        assertTrue(index.isScheduled("h1", day(7)))   // Mon via a
        assertFalse(index.isOnHome("h1", day(7)))     // a hides it from Home
        assertTrue(index.isOnHome("h1", day(8)))      // Tue via b
        assertFalse(index.isScheduled("h1", sun))     // only the paused goal schedules Sunday
        assertEquals(setOf(2, 3), index.scheduledWeekdays("h1"))
        assertEquals(3, index.goals("h1").size)
        assertFalse(index.isOrphan("h1"))
    }

    @Test
    fun habitWithNoActiveLinksStreaksOverEveryDay() {
        val index = HabitAssociationIndex(listOf(goal("p", status = GoalStatus.Paused, links = listOf(link("h1", days = listOf(2))))), listOf(habit("h1")))
        assertEquals(HabitSchedule.ALL_DAYS.toSet(), index.scheduledWeekdays("h1"))
    }

    @Test
    fun habitsForGoalSkipsMissingRows() {
        val g = goal("g", links = listOf(link("h1"), link("missing")))
        val index = HabitAssociationIndex(listOf(g), listOf(habit("h1")))
        assertEquals(listOf("h1"), index.habitsForGoal("g").map { it.first.id })
    }

    // MARK: - Identity dedup (HAB-05 / HAB-06)

    @Test
    fun normalizedTitleTrimsLowercasesAndCollapsesWhitespace() {
        assertEquals("meet your water goal", HabitIdentity.normalizedTitle("  Meet   your\tWATER goal "))
    }

    @Test
    fun resolveLinksExistingHabitByTitleOldestFirst() {
        val older = habit("old", title = "Meet Your Water Goal", createdAt = 1)
        val newer = habit("new", title = "meet your water goal", createdAt = 2)
        val draft = HabitDraft.fromCatalog(HabitCatalog.entry("water_goal")!!, 0)
        val resolved = HabitIdentity.resolve(listOf(draft), listOf(newer, older)).single()
        assertEquals("old", resolved.habitId)
        assertFalse(resolved.isNew)
    }

    @Test
    fun sameTitleDraftsShareOneNewIdentity() {
        val a = HabitDraft(title = "Read 10 pages")
        val b = HabitDraft(title = "read  10 PAGES")
        val resolved = HabitIdentity.resolve(listOf(a, b), emptyList())
        assertEquals(2, resolved.size)
        assertEquals(resolved[0].habitId, resolved[1].habitId)
        assertEquals(a.id, resolved[0].habitId)
        assertTrue(resolved.all { it.isNew })
    }

    @Test
    fun uniqueRowsCollapseByIdThenTitle() {
        val rows = listOf(habit("A", "Log Your Meals", createdAt = 2), habit("a", "Log Your Meals"), habit("b", "log your  meals", createdAt = 1), habit("c", "Sleep"))
        val unique = uniqueHabitRows(rows, { it.id }, { it.title }, compareBy { it.createdAt })
        assertEquals(listOf("b", "c"), unique.map { it.id })
    }

    // MARK: - Reminder window (§6.2)

    private val sunMorning = LocalDateTime.of(2026, 12, 6, 10, 0)

    @Test
    fun plannerUnionsTimesAcrossLinksAndSkipsPast() {
        val nine = HabitReminderTime(9, 0)
        val noon = HabitReminderTime(12, 30)
        val a = goal("a", "Lose Weight", links = listOf(link("h1", reminders = listOf(nine, noon))))
        val b = goal("b", "Eat Better", links = listOf(link("h1", reminders = listOf(noon))))
        val h = habit("h1", "Log Your Meals")
        val plan = HabitReminderPlanner.plan(sunMorning, listOf(h), HabitAssociationIndex(listOf(a, b), listOf(h)), emptySet())
        // Today: 9:00 is past, 12:30 once; then 6 more days × 2 times.
        assertEquals(1 + 6 * 2, plan.size)
        assertEquals(LocalDateTime.of(2026, 12, 6, 12, 30), plan.first().fireAt)
        assertEquals("Supports your Lose Weight goal.", plan.first().body)
        assertEquals("Log Your Meals", plan.first().title)
        assertEquals(plan.size, plan.map { it.fireAt }.toSet().size)
    }

    @Test
    fun plannerSkipsUnscheduledDaysOrphansAndDisabledReminders() {
        val time = HabitReminderTime(18, 0)
        val g = goal("g", links = listOf(
            link("weekday", days = HabitSchedule.MON_FRI, reminders = listOf(time)),
            link("off", reminders = listOf(time), enabled = false)
        ))
        val habits = listOf(habit("weekday"), habit("off"), habit("orphan"))
        val plan = HabitReminderPlanner.plan(sunMorning, habits, HabitAssociationIndex(listOf(g), habits), emptySet())
        assertTrue(plan.all { it.habitId == "weekday" })
        assertEquals(5, plan.size) // Mon–Fri of the 7-day window starting Sunday
        assertTrue(plan.none { HabitSchedule.weekday(it.fireAt.toLocalDate()) in HabitSchedule.WEEKENDS })
    }

    @Test
    fun completedTodaySilencesOnlyStoppingLinks() {
        val evening = HabitReminderTime(18, 0)
        val night = HabitReminderTime(21, 0)
        val a = goal("a", links = listOf(link("h1", reminders = listOf(evening), stop = true)))
        val b = goal("b", links = listOf(link("h1", reminders = listOf(night), stop = false)))
        val h = habit("h1")
        val plan = HabitReminderPlanner.plan(sunMorning, listOf(h), HabitAssociationIndex(listOf(a, b), listOf(h)), setOf("H1"))
        val today = plan.filter { it.fireAt.toLocalDate() == sun }.map { it.fireAt.toLocalTime() }
        assertEquals(listOf(night.let { java.time.LocalTime.of(it.hour, it.minute) }), today)
        // Tomorrow is unaffected by today's completion.
        assertEquals(2, plan.count { it.fireAt.toLocalDate() == day(7) })
    }

    @Test
    fun pausedGoalLinksDoNotRemind() {
        val g = goal("g", status = GoalStatus.Paused, links = listOf(link("h1", reminders = listOf(HabitReminderTime(18, 0)))))
        val h = habit("h1")
        assertTrue(HabitReminderPlanner.plan(sunMorning, listOf(h), HabitAssociationIndex(listOf(g), listOf(h)), emptySet()).isEmpty())
    }

    @Test
    fun duplicateTitleRowsNeverNotifyTwiceAtTheSameMinute() {
        val time = HabitReminderTime(18, 0)
        val g = goal("g", links = listOf(link("h1", reminders = listOf(time)), link("h2", reminders = listOf(time))))
        val habits = listOf(habit("h1", "Improve Sleep"), habit("h2", "improve sleep"))
        val plan = HabitReminderPlanner.plan(sunMorning, habits, HabitAssociationIndex(listOf(g), habits), emptySet())
        assertEquals(7, plan.size)
    }

    // MARK: - Weekday presets + labels (GOAL-REM-01 / HAB-02 / HAB-03)

    @Test
    fun weekdayNumberingIsSundayOne() {
        assertEquals(1, HabitSchedule.weekday(sun))
        assertEquals(2, HabitSchedule.weekday(day(7)))
        assertEquals(7, HabitSchedule.weekday(day(5)))
    }

    @Test
    fun presetMapping() {
        assertEquals(WeekdayPreset.DAILY, HabitSchedule.presetFor(null))
        assertEquals(WeekdayPreset.DAILY, HabitSchedule.presetFor(listOf(7, 6, 5, 4, 3, 2, 1)))
        assertEquals(WeekdayPreset.WEEKDAYS, HabitSchedule.presetFor(listOf(6, 2, 3, 4, 5)))
        assertEquals(WeekdayPreset.WEEKENDS, HabitSchedule.presetFor(listOf(7, 1)))
        assertEquals(WeekdayPreset.CUSTOM, HabitSchedule.presetFor(listOf(2, 4, 6)))

        assertNull(HabitSchedule.goalReminderWeekdays(WeekdayPreset.DAILY, listOf(2)))
        assertEquals(listOf(2, 3, 4, 5, 6), HabitSchedule.goalReminderWeekdays(WeekdayPreset.WEEKDAYS, emptyList()))
        assertEquals(listOf(1, 7), HabitSchedule.goalReminderWeekdays(WeekdayPreset.WEEKENDS, emptyList()))
        assertEquals(listOf(2, 4, 6), HabitSchedule.goalReminderWeekdays(WeekdayPreset.CUSTOM, listOf(6, 2, 4, 4)))

        assertEquals(HabitSchedule.ALL_DAYS, HabitSchedule.habitWeekdays(WeekdayPreset.CUSTOM, emptyList()))
        assertFalse(HabitSchedule.isValidReminderSchedule(true, WeekdayPreset.CUSTOM, emptyList()))
        assertTrue(HabitSchedule.isValidReminderSchedule(false, WeekdayPreset.CUSTOM, emptyList()))
        assertTrue(HabitSchedule.isValidReminderSchedule(true, WeekdayPreset.DAILY, emptyList()))
    }

    @Test
    fun reminderCaptions() {
        assertEquals("You'll get a reminder daily at 9:00 AM.", HabitSchedule.reminderCaption(null, 9, 0))
        assertEquals("You'll get a reminder Mon – Fri at 7:00 PM.", HabitSchedule.reminderCaption(HabitSchedule.MON_FRI, 19, 0))
        assertEquals("You'll get a reminder Weekends at 12:30 PM.", HabitSchedule.reminderCaption(listOf(1, 7), 12, 30))
        assertEquals("You'll get a reminder on Mon, Wed, Fri at 12:05 AM.", HabitSchedule.reminderCaption(listOf(2, 4, 6), 0, 5))
        assertEquals("You'll get a reminder Mon – Fri at 7:00 PM.", GoalReminder(true, 19, 0, HabitSchedule.MON_FRI).caption)
    }

    @Test
    fun reminderTimeChipsAndSummaries() {
        assertEquals("Morning", ReminderTimePreset.label(HabitReminderTime(9, 0)))
        assertEquals("Midday", ReminderTimePreset.label(HabitReminderTime(12, 30)))
        assertEquals("Evening", ReminderTimePreset.label(HabitReminderTime(18, 0)))
        assertEquals("Custom", ReminderTimePreset.label(HabitReminderTime(7, 15)))

        assertEquals(HabitReminderTime(12, 30), nextReminderTime(listOf(HabitReminderTime(9, 0))))
        val presets = ReminderTimePreset.entries.map { it.time }
        assertEquals(HabitReminderTime(19, 0), nextReminderTime(presets))

        val draft = HabitDraft(title = "Log Your Meals", weekdays = HabitSchedule.MON_FRI, remindersEnabled = true,
            reminderTimes = listOf(HabitReminderTime(18, 0), HabitReminderTime(9, 0), HabitReminderTime(9, 0)), showOnHome = false)
        assertEquals("Log Your Meals · Mon – Fri · 2 reminders · Hidden from Home", HabitSchedule.reviewSummary(draft))
        assertEquals("Daily · No reminders", HabitSchedule.linkSummary(link("h", reminders = listOf(HabitReminderTime()), enabled = false)))
        assertEquals("3 times per day", HabitSchedule.remindersPerDayLabel(3))
        assertEquals("1 supporting habit added", HabitSchedule.addedCountLabel(1))
        assertEquals("2 supporting habits added", HabitSchedule.addedCountLabel(2))
        assertEquals(6, HabitSchedule.normalizeTimes((0..9).map { HabitReminderTime(it, 0) }).size)
    }

    @Test
    fun idempotencyKeyIsHabitIdAndLocalDay() {
        assertEquals("abc:2026-12-06", HabitSchedule.idempotencyKey("ABC", sun))
    }

    // MARK: - Catalog (HAB-01)

    @Test
    fun catalogHasSixRecommendationsPerCategoryAndValidatesCustomNames() {
        GoalType.entries.forEach { assertEquals(it.name, 6, HabitCatalog.recommendations(it).size) }
        assertEquals("log_meals", HabitCatalog.recommendations(GoalType.BodyComposition).first().key)
        assertTrue(HabitCatalog.isValidCustomName("a"))
        assertFalse(HabitCatalog.isValidCustomName("   "))
        assertFalse(HabitCatalog.isValidCustomName("x".repeat(41)))
    }

    // MARK: - Config JSON (§1.1)

    @Test
    fun configRoundTripsSupportingHabits() {
        val links = listOf(link("h1", days = listOf(2, 4), reminders = listOf(HabitReminderTime(9, 0), HabitReminderTime(18, 30)), home = false)
            .copy(catalogKey = "log_meals"))
        val config = GoalConfig(supportingHabits = links)
        val json = GoalJson.encodeConfig(config)
        assertTrue(json.contains("\"supportingHabits\""))
        assertTrue(json.contains("\"stopRemindersAfterCompletion\":true"))
        assertEquals(links, GoalJson.decodeConfig(json).supportingHabits)
    }

    @Test
    fun missingKeysDecodeToContractDefaults() {
        val decoded = GoalJson.decodeConfig("""{"supportingHabits":[{"habitId":"h1"}]}""").supportingHabits!!.single()
        assertEquals("h1", decoded.habitId)
        assertTrue(decoded.showOnHome)
        assertTrue(decoded.stopRemindersAfterCompletion)
        assertFalse(decoded.remindersEnabled)
        assertEquals(HabitSchedule.ALL_DAYS, decoded.days)
        assertTrue(decoded.times.isEmpty())
        val time = GoalJson.decodeConfig("""{"supportingHabits":[{"habitId":"h1","reminderTimes":[{"hour":7}]}]}""")
            .supportingHabits!!.single().times.single()
        assertEquals(HabitReminderTime(7, 0), time)
    }

    @Test
    fun configWithoutSupportingHabitsStaysLegacy() {
        assertNull(GoalJson.decodeConfig("""{"reminder":{"enabled":true,"hour":9,"minute":0}}""").supportingHabits)
        assertFalse(GoalJson.encodeConfig(GoalConfig()).contains("supportingHabits"))
    }

    @Test
    fun draftBecomesLinkAndHabitRow() {
        val draft = HabitDraft.fromCatalog(HabitCatalog.entry("water_goal")!!, 1).copy(weekdays = listOf(6, 2, 3, 4, 5))
        val l = draft.link("H-1")
        assertEquals("h-1", l.habitId)
        assertEquals("water_goal", l.catalogKey)
        assertEquals(HabitSchedule.MON_FRI, l.weekdays)
        val row = draft.habit("G-1")
        assertEquals("g-1", row.goalId)
        assertEquals("Water", row.autoCompleteSource)
        assertEquals(HabitSchedule.MON_FRI, row.frequencyDays)
    }
}
