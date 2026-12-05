package com.fitnesslink.fit.goals

import com.fitnesslink.fit.model.CompletionType
import com.fitnesslink.fit.model.Goal
import com.fitnesslink.fit.model.GoalDay
import com.fitnesslink.fit.model.Habit
import com.fitnesslink.fit.model.HabitAutoSource
import com.fitnesslink.fit.model.HabitDraft
import com.fitnesslink.fit.model.HabitIdentity
import com.fitnesslink.fit.model.HabitSchedule
import com.fitnesslink.fit.model.HabitTodayItem
import com.fitnesslink.fit.model.InheritedTarget
import com.fitnesslink.fit.model.Streak
import com.fitnesslink.fit.model.SupportingHabitLink
import com.fitnesslink.fit.nutrition.HydrationStore
import com.fitnesslink.fit.persistence.DatabaseManager
import com.fitnesslink.fit.persistence.habitLogTimes
import com.fitnesslink.fit.persistence.habitLogsBetween
import java.time.LocalDate
import java.util.Locale

/** One day's Today lists (contract §5, §7.7, §7.9). [home] ⊆ [all]; both hold each habit identity once. */
data class TodayHabits(val all: List<HabitTodayItem> = emptyList(), val home: List<HabitTodayItem> = emptyList())

/** A habit row on goal detail / Manage Habits. */
data class LinkedHabitRow(
    val habit: Habit,
    val link: SupportingHabitLink,
    val streak: Int,
    val scheduledToday: Boolean,
    val completedToday: Boolean,
    val autoCompleted: Boolean
)

/** A habit on Manage (all habits): its goals, or none for an orphan. */
data class ManagedHabitRow(val habit: Habit, val goals: List<Goal>, val streak: Int)

/**
 * Goals PRD 2.0 supporting habits over the local cache (contract §1–§5).
 * Reads build a [HabitAssociationIndex] from the cached goals and habits;
 * association writes go through the goal's config (`GoalStore.update`,
 * which queues `PUT /goals/{id}`), habit rows and logs through
 * [GoalStore]. Blocking reads — call them off the main thread.
 */
object SupportingHabitStore {

    fun index(): HabitAssociationIndex = HabitAssociationIndex(GoalStore.goals(), GoalStore.habits(null))

    // MARK: - Today lists

    /**
     * Habits scheduled on [day] (each identity once), with completion,
     * auto-completion and computed streaks. For today, habits with an
     * `autoCompleteSource` and no log get an Auto log when a qualifying
     * record exists (§3).
     */
    suspend fun today(day: LocalDate = GoalDay.today()): TodayHabits {
        val habits = GoalStore.habits(null).filter { it.isActive }
        val index = HabitAssociationIndex(GoalStore.goals(), habits)
        val scheduled = habits.filter { index.isScheduled(it.id, day) }
        if (scheduled.isEmpty()) return TodayHabits()

        var logs = dayLogs(day)
        if (day == GoalDay.today()) {
            val candidates = scheduled.filter { HabitAutoSource.fromWire(it.autoCompleteSource) != null && logs[key(it.id)].isNullOrEmpty() }
            if (candidates.isNotEmpty()) {
                val facts = autoFacts(day)
                var inserted = false
                for (habit in candidates) {
                    val source = HabitAutoSource.fromWire(habit.autoCompleteSource) ?: continue
                    if (HabitAutoCompletion.qualifies(source, facts)) {
                        GoalStore.logHabit(habit.id, completed = true, type = CompletionType.Auto, day = day)
                        inserted = true
                    }
                }
                if (inserted) logs = dayLogs(day)
            }
        }

        val unique = uniqueHabitRows(
            scheduled, id = { it.id }, title = { it.title },
            preferred = compareByDescending<Habit> { !logs[key(it.id)].isNullOrEmpty() }
                .thenByDescending { index.links(it.id).any { l -> !l.derived } }
                .thenBy { it.createdAt }
        )
        val items = unique.map { habit ->
            val dayLogs = logs[key(habit.id)].orEmpty()
            val auto = dayLogs.isNotEmpty() && dayLogs.all { it.completionType == CompletionType.Auto }
            val primary = index.activeLinks(habit.id).firstOrNull()
            HabitTodayItem(
                id = habit.id, habitId = habit.id, title = habit.title, habitType = habit.habitType, tier = habit.tier,
                isCompletedToday = dayLogs.isNotEmpty(),
                streak = Streak(habitId = habit.id, currentCount = streak(habit, index, day)),
                anchorBehavior = if (auto) HabitAutoSource.fromWire(habit.autoCompleteSource)?.completedText ?: habit.anchorBehavior
                else habit.anchorBehavior?.takeIf { it.isNotBlank() } ?: habit.description.takeIf { it.isNotBlank() },
                targetValue = habit.targetValue, targetUnit = habit.targetUnit,
                goalTitle = primary?.goal?.title,
                sortOrder = habit.sortOrder,
                catalogKey = primary?.link?.catalogKey,
                isAutoCompleted = auto
            )
        }
        return TodayHabits(all = items, home = items.filter { index.isOnHome(it.habitId, day) })
    }

    /** Check / un-check from any list. Auto-completed rows can't be un-checked (they'd re-complete). */
    suspend fun setCompleted(habitId: String, completed: Boolean) {
        if (!completed) {
            val log = GoalStore.habitLog(habitId)
            if (log != null && log.completionType == CompletionType.Auto) return
        }
        GoalStore.logHabit(habitId, completed)
    }

    private fun key(id: String) = id.lowercase(Locale.US)

    private fun dayLogs(day: LocalDate) = runCatching {
        DatabaseManager.habitLogsBetween(GoalDay.startOfDayMillis(day), GoalDay.startOfDayMillis(day.plusDays(1)))
    }.getOrDefault(emptyMap())

    private fun autoFacts(day: LocalDate): HabitAutoFacts {
        val source = LocalGoalDataSource()
        val hydration = source.hydrationGoal()
        val food = source.foodItems(day)
        return HabitAutoFacts(
            foodEntries = food.size,
            waterTotal = source.waterTotal(day, hydration.unit),
            waterGoal = hydration.dailyGoal,
            completedWorkouts = source.completedSessions(day).count { GoalDay.localDate(it.date) == day },
            protein = food.sumOf { it.protein },
            proteinTarget = source.nutritionTargets().protein.toDouble()
        )
    }

    // MARK: - Streaks

    /** Contract §4 streak from local logs, over the habit's current active-link weekdays. */
    fun streak(habit: Habit, index: HabitAssociationIndex, today: LocalDate = GoalDay.today()): Int {
        val start = GoalDay.localDate(habit.createdAt)
        val floor = maxOf(start, today.minusDays(HabitStreaks.MAX_LOOKBACK_DAYS))
        val times = runCatching { DatabaseManager.habitLogTimes(habit.id, GoalDay.startOfDayMillis(floor)) }.getOrDefault(emptyList())
        return HabitStreaks.current(HabitStreaks.days(times), index.scheduledWeekdays(habit.id), today, start)
    }

    // MARK: - Goal detail / Manage Habits

    fun rowsForGoal(goalId: String, index: HabitAssociationIndex = index()): List<LinkedHabitRow> {
        val today = GoalDay.today()
        val logs = dayLogs(today)
        return index.habitsForGoal(goalId).map { (habit, link) ->
            val dayLogs = logs[key(habit.id)].orEmpty()
            LinkedHabitRow(
                habit = habit, link = link, streak = streak(habit, index, today),
                scheduledToday = index.isScheduled(habit.id, today),
                completedToday = dayLogs.isNotEmpty(),
                autoCompleted = dayLogs.isNotEmpty() && dayLogs.all { it.completionType == CompletionType.Auto }
            )
        }
    }

    /** Manage (all habits): every linked habit once with its goals, and the orphans separately. */
    fun managedHabits(): Pair<List<ManagedHabitRow>, List<ManagedHabitRow>> {
        val index = index()
        val habits = GoalStore.habits(null)
        val rows = habits.distinctBy { key(it.id) }.map { ManagedHabitRow(it, index.goals(it.id), streak(it, index)) }
        return rows.filter { it.goals.isNotEmpty() } to rows.filter { it.goals.isEmpty() }
    }

    /** "Your hydration target: 80 fl oz daily" / "Your protein target: 150 g daily", or null when no target is set. */
    fun inheritedTargetText(target: InheritedTarget?): String? = when (target) {
        null -> null
        InheritedTarget.HYDRATION -> runCatching {
            val amount = HydrationStore.dailyGoalDisplay
            if (amount > 0) "Your hydration target: ${GoalFormat.number(amount, 0)} ${HydrationStore.displayUnit.rawValue} daily" else null
        }.getOrNull()
        InheritedTarget.PROTEIN -> runCatching {
            val grams = LocalGoalDataSource().nutritionTargets().protein
            if (grams > 0) "Your protein target: $grams g daily" else null
        }.getOrNull()
    }

    // MARK: - Writes

    /**
     * Applies [transform] to the goal's links. A legacy goal's derived links
     * are materialized into its config first (contract §1.4), so the change
     * never drops an association the user didn't touch.
     */
    suspend fun updateLinks(goalId: String, transform: (List<SupportingHabitLink>) -> List<SupportingHabitLink>) {
        val goal = GoalStore.goal(goalId) ?: return
        val current = HabitAssociations.linksFor(goal, GoalStore.habits(null))
        val updated = HabitAssociations.normalizeLinks(transform(current))
        GoalStore.update(goal.withSettings(goal.settings.copy(supportingHabits = updated)))
    }

    /** Replace one link's schedule / reminders / Show on Home. */
    suspend fun updateLink(goalId: String, link: SupportingHabitLink) =
        updateLinks(goalId) { links -> links.map { if (it.habitId == key(link.habitId)) link.copy(addedAt = it.addedAt ?: link.addedAt) else it } }

    /** Remove this goal's association only; other goals' links and the habit's history stay (HAB-05). */
    suspend fun removeLink(goalId: String, habitId: String) =
        updateLinks(goalId) { links -> links.filterNot { it.habitId == key(habitId) } }

    /**
     * Resolves [drafts] against existing habits by normalized title (an
     * orphan is re-linked with its history) and returns the goal config
     * links plus the new habit rows to create (contract §1.2). Drafts the
     * goal already links are skipped, so a retry never duplicates a link.
     */
    fun resolveDrafts(goalId: String, drafts: List<HabitDraft>, existingLinks: List<SupportingHabitLink>):
        Pair<List<SupportingHabitLink>, List<Habit>> {
        val linked = existingLinks.mapTo(HashSet()) { key(it.habitId) }
        val resolved = HabitIdentity.resolve(drafts, GoalStore.habits(null))
        val links = ArrayList<SupportingHabitLink>()
        val newHabits = ArrayList<Habit>()
        for (r in resolved) {
            if (r.habitId in linked) continue
            linked.add(r.habitId)
            links.add(r.draft.link(r.habitId))
            if (r.isNew) newHabits.add(r.draft.habit(goalId).copy(id = r.habitId))
        }
        return links to newHabits
    }

    /** Setup flow save: the goal with its links in config, plus any new habit rows, in one create. */
    suspend fun createGoal(goal: Goal, drafts: List<HabitDraft>) {
        val (links, newHabits) = resolveDrafts(goal.id, drafts, emptyList())
        val withLinks = if (drafts.isEmpty()) goal else goal.withSettings(goal.settings.copy(supportingHabits = links))
        GoalStore.create(withLinks, newHabits)
    }

    /** Manage Habits' add flow: new rows first (so the drain creates them before any log), then the links. */
    suspend fun addHabits(goalId: String, drafts: List<HabitDraft>) {
        val goal = GoalStore.goal(goalId) ?: return
        val current = HabitAssociations.linksFor(goal, GoalStore.habits(null))
        val (links, newHabits) = resolveDrafts(goal.id, drafts, current)
        GoalStore.createHabits(newHabits)
        if (links.isNotEmpty()) updateLinks(goalId) { it + links }
    }

    /** Remove an unlinked habit and its history (only offered for orphans). */
    suspend fun deleteOrphan(habitId: String) {
        if (!index().isOrphan(habitId)) return
        GoalStore.deleteHabit(habitId)
    }

    /** Re-exported for screens that only need the schedule copy. */
    fun summary(link: SupportingHabitLink): String = HabitSchedule.linkSummary(link)
}
