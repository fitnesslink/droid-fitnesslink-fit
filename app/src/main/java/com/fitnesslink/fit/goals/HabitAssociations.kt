package com.fitnesslink.fit.goals

import com.fitnesslink.fit.model.Goal
import com.fitnesslink.fit.model.GoalDay
import com.fitnesslink.fit.model.GoalStatus
import com.fitnesslink.fit.model.Habit
import com.fitnesslink.fit.model.HabitAutoSource
import com.fitnesslink.fit.model.HabitIdentity
import com.fitnesslink.fit.model.HabitReminderTime
import com.fitnesslink.fit.model.HabitSchedule
import com.fitnesslink.fit.model.SupportingHabitLink
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.Locale

// Pure read model + rules for supporting habits (contract §1.4, §3, §4,
// §6.2). No Android or database access, so every rule is unit-tested.

/** A link together with the goal that owns it. [derived] = a legacy link computed from `habit.goalId`. */
data class EffectiveHabitLink(val goal: Goal, val link: SupportingHabitLink, val derived: Boolean) {
    /** Paused / Completed / Archived goals' links don't schedule, remind or show on Today lists. */
    val isActive: Boolean get() = goal.status == GoalStatus.Active
}

object HabitAssociations {
    private fun lc(s: String) = s.lowercase(Locale.US)

    /**
     * Legacy (pre-v2) links for [goal]: one per habit whose `goalId` is the
     * goal, weekdays from `frequencyDays` (all seven when empty), no
     * reminders, shown on Home, no catalog key.
     */
    fun derivedLinks(goal: Goal, habits: List<Habit>): List<SupportingHabitLink> =
        habits.filter { h -> h.goalId?.let { lc(it) == lc(goal.id) } == true }
            .map { h ->
                SupportingHabitLink(
                    addedAt = HabitSchedule.isoNow(h.createdAt),
                    catalogKey = null,
                    habitId = lc(h.id),
                    reminderTimes = emptyList(),
                    remindersEnabled = false,
                    showOnHome = true,
                    stopRemindersAfterCompletion = true,
                    weekdays = HabitSchedule.normalizeWeekdays(h.frequencyDays)
                )
            }

    /** The goal's links: its config when `supportingHabits` is present, else the legacy derivation. */
    fun linksFor(goal: Goal, habits: List<Habit>): List<SupportingHabitLink> {
        val configured = goal.settings.supportingHabits
        return if (configured != null) normalizeLinks(configured) else derivedLinks(goal, habits)
    }

    /** Lower-cased ids, normalized lists, one link per habit (first wins). */
    fun normalizeLinks(links: List<SupportingHabitLink>): List<SupportingHabitLink> =
        links.filter { it.habitId.isNotBlank() }.map { it.normalized() }.distinctBy { it.habitId }
}

/**
 * Every goal's effective links indexed by habit (contract §1.4). Build one
 * per screen pass from the cached goals and habits.
 */
class HabitAssociationIndex(goals: List<Goal>, habits: List<Habit>) {
    private val linksByHabit: Map<String, List<EffectiveHabitLink>>
    private val linksByGoal: Map<String, List<EffectiveHabitLink>>
    private val habitsById: Map<String, Habit> = habits.associateBy { it.id.lowercase(Locale.US) }

    init {
        val all = goals.flatMap { goal ->
            val configured = goal.settings.supportingHabits
            HabitAssociations.linksFor(goal, habits).map { EffectiveHabitLink(goal, it, configured == null) }
        }
        linksByHabit = all.groupBy { it.link.habitId }
        linksByGoal = all.groupBy { it.goal.id.lowercase(Locale.US) }
    }

    private fun key(id: String) = id.lowercase(Locale.US)

    fun habit(id: String): Habit? = habitsById[key(id)]

    /** Every link to the habit, any goal status. */
    fun links(habitId: String): List<EffectiveHabitLink> = linksByHabit[key(habitId)].orEmpty()

    fun activeLinks(habitId: String): List<EffectiveHabitLink> = links(habitId).filter { it.isActive }

    /** Links of one goal (any status) — what goal detail and Manage Habits show. */
    fun linksForGoal(goalId: String): List<EffectiveHabitLink> = linksByGoal[key(goalId)].orEmpty()

    /** Habits the goal links, in link order, skipping links to habits not in the cache. */
    fun habitsForGoal(goalId: String): List<Pair<Habit, SupportingHabitLink>> =
        linksForGoal(goalId).mapNotNull { l -> habit(l.link.habitId)?.let { it to l.link } }

    /** No existing goal (any status) links the habit. */
    fun isOrphan(habitId: String): Boolean = links(habitId).isEmpty()

    fun isScheduled(habitId: String, day: LocalDate): Boolean {
        val weekday = HabitSchedule.weekday(day)
        return activeLinks(habitId).any { it.link.isScheduledOn(weekday) }
    }

    fun isOnHome(habitId: String, day: LocalDate): Boolean {
        val weekday = HabitSchedule.weekday(day)
        return activeLinks(habitId).any { it.link.isScheduledOn(weekday) && it.link.showOnHome }
    }

    /** Current active-link weekday union; all seven when the habit has no active links (contract §4). */
    fun scheduledWeekdays(habitId: String): Set<Int> {
        val days = activeLinks(habitId).flatMapTo(HashSet()) { it.link.days }
        return if (days.isEmpty()) HabitSchedule.ALL_DAYS.toSet() else days
    }

    /** The first active link's goal — the "Supports your … goal" line and reminder body. */
    fun primaryGoal(habitId: String): Goal? = activeLinks(habitId).firstOrNull()?.goal ?: links(habitId).firstOrNull()?.goal

    /** Distinct goals linking the habit (Manage → all habits lists them). */
    fun goals(habitId: String): List<Goal> = links(habitId).map { it.goal }.distinctBy { key(it.id) }
}

/**
 * Collapse rows that are the same habit identity (contract §5 / HAB-06):
 * by id first, then by normalized title, so a legacy duplicate row never
 * shows (or counts) twice. [preferred] picks the row kept for a title.
 */
fun <T> uniqueHabitRows(items: List<T>, id: (T) -> String, title: (T) -> String, preferred: Comparator<T>): List<T> {
    val byId = items.distinctBy { id(it).lowercase(Locale.US) }
    val keep = byId.groupBy { HabitIdentity.normalizedTitle(title(it)) }
        .mapValues { (_, group) -> group.sortedWith(preferred).first() }
    val kept = keep.values.toSet()
    return byId.filter { it in kept }
}

// MARK: - Streak (contract §4)

object HabitStreaks {
    const val MAX_LOOKBACK_DAYS = 400L

    /**
     * Consecutive completed scheduled days ending today. A pending (not yet
     * completed) today never breaks the streak; unscheduled days neither add
     * nor break; the walk stops at the habit's first day or after 400 days.
     */
    fun current(completedDays: Set<LocalDate>, scheduledWeekdays: Set<Int>, today: LocalDate, startDay: LocalDate): Int {
        fun scheduled(day: LocalDate) = HabitSchedule.weekday(day) in scheduledWeekdays
        var streak = 0
        if (scheduled(today) && today in completedDays) streak += 1
        val floor = maxOf(startDay, today.minusDays(MAX_LOOKBACK_DAYS))
        var day = today.minusDays(1)
        while (!day.isBefore(floor)) {
            if (scheduled(day)) {
                if (day in completedDays) streak += 1 else break
            }
            day = day.minusDays(1)
        }
        return streak
    }

    /** Local days with at least one completion, from completion timestamps. */
    fun days(completedAtMillis: Collection<Long>): Set<LocalDate> = completedAtMillis.mapTo(HashSet()) { GoalDay.localDate(it) }
}

// MARK: - Auto completion (contract §3)

/** Today's qualifying records, read once per Today-list pass. */
data class HabitAutoFacts(
    val foodEntries: Int = 0,
    val waterTotal: Double = 0.0,
    val waterGoal: Double = 0.0,
    val completedWorkouts: Int = 0,
    val protein: Double = 0.0,
    val proteinTarget: Double = 0.0
)

object HabitAutoCompletion {
    fun qualifies(source: HabitAutoSource, facts: HabitAutoFacts): Boolean = when (source) {
        HabitAutoSource.FOOD_LOG -> facts.foodEntries >= 1
        HabitAutoSource.WATER -> facts.waterGoal > 0 && facts.waterTotal >= facts.waterGoal
        HabitAutoSource.WORKOUT -> facts.completedWorkouts >= 1
        HabitAutoSource.PROTEIN -> facts.proteinTarget > 0 && facts.protein >= facts.proteinTarget
    }
}

// MARK: - Reminders (contract §6.2)

data class PlannedHabitReminder(
    val habitId: String,
    val title: String,
    val body: String,
    val fireAt: LocalDateTime
)

object HabitReminderPlanner {
    const val WINDOW_DAYS = 7

    fun body(goalTitle: String?): String = if (goalTitle.isNullOrBlank()) "Supports your goal." else "Supports your $goalTitle goal."

    /**
     * Rolling window of habit reminders from [now] through the next
     * [days] local days. Per habit and day: the de-duplicated union of
     * reminder times from active links scheduled that day with reminders on.
     * Times already past are skipped; today's times are skipped when the
     * habit is completed today and every link contributing that time stops
     * after completion. Orphans, unscheduled days and links of inactive goals
     * contribute nothing. A legacy duplicate row (same normalized title)
     * never produces a second notification at the same minute.
     */
    fun plan(
        now: LocalDateTime,
        habits: List<Habit>,
        index: HabitAssociationIndex,
        completedToday: Set<String>,
        days: Int = WINDOW_DAYS
    ): List<PlannedHabitReminder> {
        val today = now.toLocalDate()
        val out = ArrayList<PlannedHabitReminder>()
        val seen = HashSet<Pair<String, LocalDateTime>>()
        val done = completedToday.mapTo(HashSet()) { it.lowercase(Locale.US) }
        for (habit in habits.distinctBy { it.id.lowercase(Locale.US) }) {
            val links = index.activeLinks(habit.id)
            if (links.isEmpty()) continue
            val goalTitle = links.first().goal.title
            val identity = HabitIdentity.normalizedTitle(habit.title)
            for (offset in 0 until days) {
                val day = today.plusDays(offset.toLong())
                val weekday = HabitSchedule.weekday(day)
                val contributing = links.filter { it.link.isScheduledOn(weekday) && it.link.remindersEnabled }
                val times: Map<HabitReminderTime, List<EffectiveHabitLink>> = contributing
                    .flatMap { l -> l.link.times.map { it to l } }
                    .groupBy({ it.first }, { it.second })
                for ((time, owners) in times.toSortedMap()) {
                    val fireAt = day.atTime(time.hour, time.minute)
                    if (!fireAt.isAfter(now)) continue
                    if (offset == 0 && habit.id.lowercase(Locale.US) in done && owners.all { it.link.stopRemindersAfterCompletion }) continue
                    if (!seen.add(identity to fireAt)) continue
                    out.add(PlannedHabitReminder(habit.id.lowercase(Locale.US), habit.title, body(goalTitle), fireAt))
                }
            }
        }
        return out.sortedBy { it.fireAt }
    }
}
