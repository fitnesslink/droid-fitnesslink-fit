package com.fitnesslink.fit.model

import java.time.Instant
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.util.Locale
import java.util.UUID

// Goals & Progress Tools PRD 2.0 — supporting habits (contract:
// docs/parity/GOALS_PRD_V2.md §1–§6). Everything in this file is pure
// Kotlin so the rules are unit-testable; the Android-side store, reminder
// scheduler and screens sit on top of it. Weekdays are 1 = Sunday … 7 =
// Saturday everywhere, matching iOS `Calendar.weekday` and `GoalReminder`.

// MARK: - Shared JSON (GoalConfig.supportingHabits)

/** One reminder time of a habit link. Keys are the shared JSON keys. */
data class HabitReminderTime(val hour: Int = 9, val minute: Int = 0) : Comparable<HabitReminderTime> {
    val minuteOfDay: Int get() = hour * 60 + minute

    override fun compareTo(other: HabitReminderTime): Int = minuteOfDay.compareTo(other.minuteOfDay)
}

/**
 * A goal ↔ habit association, stored in the goal's `config` JSON (contract
 * §1.1). Fields are declared in sorted-key order so Gson writes them the way
 * iOS's sorted-keys encoder does. Missing keys decode to the contract
 * defaults; [weekdays] / [reminderTimes] are nullable because a JSON `null`
 * would otherwise slip past Kotlin's non-null types — read them through
 * [days] / [times].
 */
data class SupportingHabitLink(
    val addedAt: String? = null,
    val catalogKey: String? = null,
    val habitId: String = "",
    val reminderTimes: List<HabitReminderTime>? = null,
    val remindersEnabled: Boolean = false,
    val showOnHome: Boolean = true,
    val stopRemindersAfterCompletion: Boolean = true,
    val weekdays: List<Int>? = null
) {
    /** Sorted, de-duplicated, 1…7; all seven when missing or empty. */
    val days: List<Int> get() = HabitSchedule.normalizeWeekdays(weekdays)

    /** Sorted, de-duplicated, at most six. */
    val times: List<HabitReminderTime> get() = HabitSchedule.normalizeTimes(reminderTimes)

    /** Reminder times that actually fire (none while reminders are off). */
    val activeTimes: List<HabitReminderTime> get() = if (remindersEnabled) times else emptyList()

    fun isScheduledOn(weekday: Int): Boolean = weekday in days

    /** Canonical form written back to the config (lowercase id, every list normalized). */
    fun normalized(): SupportingHabitLink = copy(
        habitId = habitId.lowercase(Locale.US),
        weekdays = days,
        reminderTimes = times,
        addedAt = addedAt ?: HabitSchedule.isoNow()
    )
}

/**
 * A supporting habit being configured in the setup flow or Manage Habits'
 * add flow — not yet saved. [id] is minted once per selection so repeated
 * saves can't create duplicate habit rows (QA-NEW-17).
 */
data class HabitDraft(
    val id: String = UUID.randomUUID().toString().lowercase(Locale.US),
    val catalogKey: String? = null,
    val title: String = "",
    val description: String = "",
    val weekdays: List<Int> = HabitSchedule.ALL_DAYS,
    val remindersEnabled: Boolean = false,
    val reminderTimes: List<HabitReminderTime> = emptyList(),
    val stopRemindersAfterCompletion: Boolean = true,
    val showOnHome: Boolean = true,
    /** Display order: catalog position, or 100+ for custom habits. */
    val order: Int = 0
) {
    val catalog: HabitCatalogEntry? get() = HabitCatalog.entry(catalogKey)

    /** The link this draft becomes once [habitId] is known. */
    fun link(habitId: String, addedAt: String = HabitSchedule.isoNow()): SupportingHabitLink = SupportingHabitLink(
        addedAt = addedAt,
        catalogKey = catalogKey,
        habitId = habitId.lowercase(Locale.US),
        reminderTimes = HabitSchedule.normalizeTimes(reminderTimes),
        remindersEnabled = remindersEnabled,
        showOnHome = showOnHome,
        stopRemindersAfterCompletion = stopRemindersAfterCompletion,
        weekdays = HabitSchedule.normalizeWeekdays(weekdays)
    )

    /** A new `Habit` row for this draft (contract §1.2). */
    fun habit(goalId: String): Habit {
        val days = HabitSchedule.normalizeWeekdays(weekdays)
        val entry = catalog
        return Habit(
            id = id,
            goalId = goalId.lowercase(Locale.US),
            title = title.trim(),
            description = description.trim(),
            habitType = entry?.habitType ?: HabitType.ActionBased,
            frequencyType = when (HabitSchedule.presetFor(days)) {
                WeekdayPreset.DAILY -> FrequencyType.Daily
                WeekdayPreset.WEEKDAYS -> FrequencyType.WeekDays
                else -> FrequencyType.Custom
            },
            frequencyDays = days,
            autoCompleteSource = entry?.autoSource?.wire
        )
    }

    companion object {
        fun fromCatalog(entry: HabitCatalogEntry, order: Int): HabitDraft =
            HabitDraft(catalogKey = entry.key, title = entry.title, description = entry.description, order = order)

        /** Editable draft of an existing link (Manage Habits' schedule / reminder editors). */
        fun fromLink(link: SupportingHabitLink, habit: Habit?): HabitDraft = HabitDraft(
            id = link.habitId,
            catalogKey = link.catalogKey,
            title = habit?.title ?: HabitCatalog.entry(link.catalogKey)?.title ?: "",
            description = habit?.description ?: "",
            weekdays = link.days,
            remindersEnabled = link.remindersEnabled,
            reminderTimes = link.times,
            stopRemindersAfterCompletion = link.stopRemindersAfterCompletion,
            showOnHome = link.showOnHome
        )
    }
}

// MARK: - Catalog (HAB-01)

/** `Habit.autoCompleteSource` values the app can complete from a FitnessLink record (§3). */
enum class HabitAutoSource(val wire: String, val completedText: String) {
    FOOD_LOG("FoodLog", "Completed from your food log"),
    WATER("Water", "Completed from your water log"),
    WORKOUT("Workout", "Completed from your workout"),
    PROTEIN("Protein", "Completed from your protein");

    companion object {
        fun fromWire(raw: String?): HabitAutoSource? = raw?.let { r -> entries.firstOrNull { it.wire.equals(r, ignoreCase = true) } }
    }
}

/** Primary-goal targets a catalog habit displays instead of asking for its own (HAB-02). */
enum class InheritedTarget { HYDRATION, PROTEIN }

/**
 * One recommended supporting habit. [iconKey] is the Material icon name the
 * UI maps to a vector (iOS uses [sfSymbol]).
 */
data class HabitCatalogEntry(
    val key: String,
    val title: String,
    val description: String,
    val sfSymbol: String,
    val iconKey: String,
    val autoSource: HabitAutoSource? = null,
    val inheritedTarget: InheritedTarget? = null
) {
    val habitType: HabitType get() = if (key in HabitCatalog.NUTRITION_KEYS) HabitType.Nutrition else HabitType.ActionBased
}

object HabitCatalog {
    internal val NUTRITION_KEYS = setOf("log_meals", "water_goal", "protein_target", "fruits_veg", "plan_meals", "limit_sugary")

    val all: List<HabitCatalogEntry> = listOf(
        HabitCatalogEntry("log_meals", "Log Your Meals", "Track your meals to stay consistent with your plan.", "fork.knife", "Restaurant", HabitAutoSource.FOOD_LOG),
        HabitCatalogEntry("water_goal", "Meet Your Water Goal", "Stay hydrated to support your metabolism and energy.", "drop", "WaterDrop", HabitAutoSource.WATER, InheritedTarget.HYDRATION),
        HabitCatalogEntry("daily_steps", "Increase Daily Steps", "Be more active and burn more calories throughout the day.", "figure.walk", "DirectionsWalk"),
        HabitCatalogEntry("strength_train", "Strength Train Consistently", "Build muscle, boost metabolism, and improve body composition.", "dumbbell", "FitnessCenter", HabitAutoSource.WORKOUT),
        HabitCatalogEntry("improve_sleep", "Improve Sleep", "Get quality rest to support recovery, hormones, and weight management.", "moon.zzz", "Bedtime"),
        HabitCatalogEntry("manage_stress", "Manage Stress", "Reduce stress to support hormonal balance and overall progress.", "leaf", "Spa"),
        HabitCatalogEntry("protein_target", "Hit Your Protein Target", "Fuel muscle repair and growth with enough protein.", "fork.knife.circle", "EggAlt", HabitAutoSource.PROTEIN, InheritedTarget.PROTEIN),
        HabitCatalogEntry("warm_up", "Warm Up Before Training", "Prepare your body to train safely and perform better.", "flame", "LocalFireDepartment"),
        HabitCatalogEntry("mobility", "Stretch or Mobility Work", "Loosen up to recover faster and move better.", "figure.flexibility", "SelfImprovement"),
        HabitCatalogEntry("consistent_bedtime", "Keep a Consistent Bedtime", "Go to bed at the same time to steady your sleep rhythm.", "bed.double", "Hotel"),
        HabitCatalogEntry("no_screens", "No Screens Before Bed", "Power down 30 minutes before bed to wind down.", "iphone.slash", "PhonelinkOff"),
        HabitCatalogEntry("limit_caffeine", "Limit Late Caffeine", "Skip afternoon caffeine to protect your sleep.", "cup.and.saucer", "Coffee"),
        HabitCatalogEntry("meditate", "5-Minute Meditation", "Take a few quiet minutes to reset and recover.", "figure.mind.and.body", "SelfImprovement"),
        HabitCatalogEntry("fruits_veg", "Eat Fruits and Vegetables", "Add produce to your meals for fiber and nutrients.", "carrot", "Eco"),
        HabitCatalogEntry("plan_meals", "Plan Your Meals Ahead", "Decide what you'll eat so healthy choices are easy.", "calendar", "EventNote"),
        HabitCatalogEntry("limit_sugary", "Limit Sugary Drinks", "Swap soda and juice for water or unsweetened drinks.", "takeoutbag.and.cup.and.straw", "LocalDrink"),
        HabitCatalogEntry("schedule_workouts", "Schedule Your Workouts", "Put workouts on your calendar so they happen.", "calendar.badge.plus", "EditCalendar"),
        HabitCatalogEntry("daily_checkin", "Daily Check-In", "Take a moment each day to review your progress.", "square.and.pencil", "EditNote")
    )

    private val byCategory: Map<GoalType, List<String>> = mapOf(
        GoalType.BodyComposition to listOf("log_meals", "water_goal", "daily_steps", "strength_train", "improve_sleep", "manage_stress"),
        GoalType.Performance to listOf("strength_train", "protein_target", "improve_sleep", "warm_up", "mobility", "water_goal"),
        GoalType.RecoveryWellness to listOf("consistent_bedtime", "no_screens", "limit_caffeine", "meditate", "mobility", "manage_stress"),
        GoalType.Nutrition to listOf("log_meals", "water_goal", "protein_target", "fruits_veg", "plan_meals", "limit_sugary"),
        GoalType.Consistency to listOf("schedule_workouts", "strength_train", "mobility", "daily_steps", "improve_sleep", "water_goal"),
        GoalType.Custom to listOf("daily_checkin", "water_goal", "improve_sleep", "manage_stress", "daily_steps", "log_meals")
    )

    fun entry(key: String?): HabitCatalogEntry? = key?.let { k -> all.firstOrNull { it.key == k } }

    /** The 6 recommendations for a category, in display order. Nothing is pre-selected. */
    fun recommendations(category: GoalType): List<HabitCatalogEntry> =
        (byCategory[category] ?: emptyList()).mapNotNull { entry(it) }

    const val CUSTOM_NAME_MAX = 40

    /** Custom habit name rule: 1–40 characters after trimming. */
    fun isValidCustomName(name: String): Boolean = name.trim().length in 1..CUSTOM_NAME_MAX
}

// MARK: - Identity (HAB-05 / HAB-06)

object HabitIdentity {
    private val whitespace = Regex("\\s+")

    /** trim, lowercase, collapse internal whitespace (contract §1.2). */
    fun normalizedTitle(title: String): String = title.trim().lowercase(Locale.ROOT).replace(whitespace, " ")

    /** A draft after identity resolution: [habitId] is either an existing habit's id or the draft's own new id. */
    data class Resolved(val draft: HabitDraft, val habitId: String, val existing: Habit?) {
        val isNew: Boolean get() = existing == null
    }

    /**
     * Resolve each draft to a habit identity: an existing habit (any,
     * including orphans) with the same normalized title is linked instead of
     * creating a new row; two drafts with the same title share one identity.
     * When several existing rows match (legacy duplicates) the oldest wins.
     */
    fun resolve(drafts: List<HabitDraft>, existing: List<Habit>): List<Resolved> {
        val byTitle = existing.sortedWith(compareBy<Habit> { it.createdAt }.thenBy { it.id.lowercase(Locale.US) })
            .groupBy { normalizedTitle(it.title) }
            .mapValues { it.value.first() }
        val seen = HashMap<String, Resolved>()
        val out = ArrayList<Resolved>()
        for (draft in drafts) {
            val key = normalizedTitle(draft.title)
            if (key.isEmpty()) continue
            val prior = seen[key]
            if (prior != null) {
                out.add(Resolved(draft, prior.habitId, prior.existing))
                continue
            }
            val match = byTitle[key]
            val resolved = Resolved(draft, (match?.id ?: draft.id).lowercase(Locale.US), match)
            seen[key] = resolved
            out.add(resolved)
        }
        return out
    }
}

// MARK: - Schedules, presets and labels (GOAL-REM-01 / HAB-02 / HAB-03)

/** Schedule chips shared by habit frequency and the primary-goal reminder. */
enum class WeekdayPreset(val label: String) {
    DAILY("Daily"),
    WEEKDAYS("Mon – Fri"),
    WEEKENDS("Weekends"),
    CUSTOM("Custom")
}

/** Morning / Midday / Evening reminder chips (HAB-03). */
enum class ReminderTimePreset(val label: String, val time: HabitReminderTime) {
    MORNING("Morning", HabitReminderTime(9, 0)),
    MIDDAY("Midday", HabitReminderTime(12, 30)),
    EVENING("Evening", HabitReminderTime(18, 0));

    companion object {
        fun matching(time: HabitReminderTime): ReminderTimePreset? = entries.firstOrNull { it.time == time }

        /** Chip label: the preset name when the time matches one, else "Custom". */
        fun label(time: HabitReminderTime): String = matching(time)?.label ?: "Custom"
    }
}

object HabitSchedule {
    val ALL_DAYS: List<Int> = (1..7).toList()
    val MON_FRI: List<Int> = listOf(2, 3, 4, 5, 6)
    val WEEKENDS: List<Int> = listOf(1, 7)
    const val MAX_REMINDER_TIMES = 6

    private val shortNames = listOf("Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat")

    /** 1 = Sunday … 7 = Saturday for a calendar day. */
    fun weekday(day: LocalDate): Int = day.dayOfWeek.value % 7 + 1

    fun shortName(weekday: Int): String = shortNames.getOrElse(weekday - 1) { "" }

    fun normalizeWeekdays(days: List<Int>?): List<Int> {
        val clean = days.orEmpty().filter { it in 1..7 }.distinct().sorted()
        return clean.ifEmpty { ALL_DAYS }
    }

    fun normalizeTimes(times: List<HabitReminderTime>?): List<HabitReminderTime> =
        times.orEmpty()
            .map { HabitReminderTime(it.hour.coerceIn(0, 23), it.minute.coerceIn(0, 59)) }
            .distinct().sorted().take(MAX_REMINDER_TIMES)

    /** Preset for a weekday set; null / empty / all seven = Daily. */
    fun presetFor(days: List<Int>?): WeekdayPreset {
        val clean = days.orEmpty().filter { it in 1..7 }.distinct().sorted()
        return when (clean) {
            emptyList<Int>(), ALL_DAYS -> WeekdayPreset.DAILY
            MON_FRI -> WeekdayPreset.WEEKDAYS
            WEEKENDS -> WeekdayPreset.WEEKENDS
            else -> WeekdayPreset.CUSTOM
        }
    }

    /** Habit link weekdays for a preset — never empty. Custom uses [custom] (all days when empty). */
    fun habitWeekdays(preset: WeekdayPreset, custom: List<Int>): List<Int> = when (preset) {
        WeekdayPreset.DAILY -> ALL_DAYS
        WeekdayPreset.WEEKDAYS -> MON_FRI
        WeekdayPreset.WEEKENDS -> WEEKENDS
        WeekdayPreset.CUSTOM -> normalizeWeekdays(custom)
    }

    /**
     * `GoalReminder.weekdays` for a preset (contract §6.1): Daily = null,
     * Mon–Fri = [2…6], Weekends = [1, 7], Custom = the chosen set (null
     * when it would be invalid — callers block saving on an empty custom set).
     */
    fun goalReminderWeekdays(preset: WeekdayPreset, custom: List<Int>): List<Int>? = when (preset) {
        WeekdayPreset.DAILY -> null
        WeekdayPreset.WEEKDAYS -> MON_FRI
        WeekdayPreset.WEEKENDS -> WEEKENDS
        WeekdayPreset.CUSTOM -> custom.filter { it in 1..7 }.distinct().sorted().ifEmpty { null }
    }

    /** Enabled + Custom needs at least one day (GOAL-REM-01). */
    fun isValidReminderSchedule(enabled: Boolean, preset: WeekdayPreset, custom: List<Int>): Boolean =
        !enabled || preset != WeekdayPreset.CUSTOM || custom.any { it in 1..7 }

    /** "Daily", "Mon – Fri", "Weekends" or "Mon, Wed, Fri". */
    fun scheduleLabel(days: List<Int>?): String = when (presetFor(days)) {
        WeekdayPreset.DAILY -> "Daily"
        WeekdayPreset.WEEKDAYS -> "Mon – Fri"
        WeekdayPreset.WEEKENDS -> "Weekends"
        WeekdayPreset.CUSTOM -> normalizeWeekdays(days).joinToString(", ") { shortName(it) }
    }

    fun formatTime(hour: Int, minute: Int): String {
        val h = ((hour % 12) + 12) % 12
        return String.format(Locale.US, "%d:%02d %s", if (h == 0) 12 else h, minute, if (hour < 12) "AM" else "PM")
    }

    fun formatTime(time: HabitReminderTime): String = formatTime(time.hour, time.minute)

    /** Primary-goal reminder caption (contract §6.1). */
    fun reminderCaption(weekdays: List<Int>?, hour: Int, minute: Int): String {
        val time = formatTime(hour, minute)
        return when (presetFor(weekdays)) {
            WeekdayPreset.DAILY -> "You'll get a reminder daily at $time."
            WeekdayPreset.WEEKDAYS -> "You'll get a reminder Mon – Fri at $time."
            WeekdayPreset.WEEKENDS -> "You'll get a reminder Weekends at $time."
            WeekdayPreset.CUSTOM -> "You'll get a reminder on ${scheduleLabel(weekdays)} at $time."
        }
    }

    /** "3 reminders" / "1 reminder" / "No reminders". */
    fun remindersLabel(count: Int): String = when {
        count <= 0 -> "No reminders"
        count == 1 -> "1 reminder"
        else -> "$count reminders"
    }

    /** Manage Habits' Reminders row value: "3 times per day" / "Once per day" / "Off". */
    fun remindersPerDayLabel(count: Int): String = when {
        count <= 0 -> "Off"
        count == 1 -> "Once per day"
        else -> "$count times per day"
    }

    /** "<schedule> · <N reminders>" for habit rows. */
    fun linkSummary(link: SupportingHabitLink): String = "${scheduleLabel(link.days)} · ${remindersLabel(link.activeTimes.size)}"

    /** Review row (contract §7.3): "<title> · <schedule> · <N reminders | No reminders> · <Shown on Home | Hidden from Home>". */
    fun reviewSummary(draft: HabitDraft): String {
        val count = if (draft.remindersEnabled) normalizeTimes(draft.reminderTimes).size else 0
        return listOf(
            draft.title.trim(),
            scheduleLabel(draft.weekdays),
            remindersLabel(count),
            if (draft.showOnHome) "Shown on Home" else "Hidden from Home"
        ).joinToString(" · ")
    }

    /** "2 supporting habits added" (contract §7.4). */
    fun addedCountLabel(count: Int): String = if (count == 1) "1 supporting habit added" else "$count supporting habits added"

    /** "4-day streak". */
    fun streakLabel(days: Int): String = "$days-day streak"

    /** ISO-8601 instant at second precision, e.g. 2026-12-05T14:00:00Z. */
    fun isoNow(nowMillis: Long = System.currentTimeMillis()): String =
        Instant.ofEpochMilli(nowMillis).truncatedTo(ChronoUnit.SECONDS).toString()

    /** `<habitId>:<yyyy-MM-dd>` — one completion record per habit per local day (contract §1.3). */
    fun idempotencyKey(habitId: String, day: LocalDate): String = "${habitId.lowercase(Locale.US)}:${GoalDay.key(day)}"
}
