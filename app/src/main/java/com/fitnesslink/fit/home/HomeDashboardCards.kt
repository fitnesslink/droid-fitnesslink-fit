package com.fitnesslink.fit.home

import com.fitnesslink.fit.model.ProgressCategory
import com.fitnesslink.fit.model.ProgressMetric
import com.fitnesslink.fit.model.ProgressReport
import com.fitnesslink.fit.model.ReportMetric
import com.fitnesslink.fit.model.ReportTimeRange
import com.fitnesslink.fit.model.onboarding.FitnessGoal
import com.fitnesslink.fit.ui.navigation.AppRoute
import com.fitnesslink.fit.ui.navigation.AppRouter

// MARK: - Home Dashboard card registry (Home Dashboard PRD v1.0 §8–§13; iOS `HomeDashboardCards.swift`)
//
// One definition per dashboard card: stable id (the PRD card id, stored in
// the account configuration — never a display label), title, category,
// predefined reporting period, icon, accent, release status and the screen
// it opens. Values come from `DashboardCardProvider`, which reuses the
// Progress metric engine so Home and Progress never disagree (HD-BR-002).

/** The predefined reporting context printed on every card (HD-RP-008). */
enum class DashboardPeriod(val label: String) {
    TODAY("Today"),
    THIS_WEEK("This week"),
    LAST_7_DAYS("Last 7 days"),
    LATEST("Latest"),
    CURRENT("Current"),
    ALL_TIME("All time"),
    LAST_NIGHT("Last night"),
    MIXED("Mixed");

    /**
     * The matching Progress filter applied when the card opens a report
     * (PRD §6.2 step 3). Latest / current values open history unfiltered.
     */
    val reportRange: ReportTimeRange?
        get() = when (this) {
            TODAY, LAST_NIGHT -> ReportTimeRange.TODAY
            THIS_WEEK -> ReportTimeRange.THIS_WEEK
            LAST_7_DAYS -> ReportTimeRange.SEVEN_DAYS
            ALL_TIME -> ReportTimeRange.ALL_TIME
            LATEST, CURRENT, MIXED -> null
        }
}

/**
 * Release gating (HD-BR-018 / HD-CU-029): only released cards appear in the
 * Add Cards library, defaults and saved dashboards.
 */
enum class DashboardCardRelease {
    RELEASED,
    /** Approved for January but its data or quick action isn't built yet. */
    PENDING,
    /** PRD conditional card (RW-06, GH-04) — excluded until verified. */
    CONDITIONAL
}

enum class DashboardCardID(val rawValue: String, val title: String) {
    // Training & Performance (§8)
    WORKOUTS("TP-01", "Workouts"),
    TRAINING_TIME("TP-02", "Training Time"),
    TRAINING_VOLUME("TP-03", "Training Volume"),
    AVG_WORKOUT_DURATION("TP-04", "Avg Workout Duration"),
    WORKOUT_RPE("TP-05", "Workout RPE"),
    TOTAL_SETS("TP-06", "Total Sets"),
    TOTAL_REPS("TP-07", "Total Reps"),
    PERSONAL_RECORDS("TP-08", "Personal Records"),
    WORKOUT_STREAK("TP-09", "Workout Streak"),
    CONSISTENCY_STREAK("TP-10", "Consistency Streak"),
    TODAYS_TRAINING("TP-11", "Today's Training"),
    // Nutrition (§9)
    CALORIES("NT-01", "Calories"),
    PROTEIN("NT-02", "Protein"),
    CARBOHYDRATES("NT-03", "Carbohydrates"),
    FAT("NT-04", "Fat"),
    TODAYS_NUTRITION("NT-05", "Today's Nutrition"),
    WATER_INTAKE("NT-06", "Water Intake"),
    AVG_CALORIE_INTAKE("NT-07", "Average Calorie Intake"),
    FOOD_LOGGING_STREAK("NT-08", "Food Logging Streak"),
    // Activity & Cardio (§10)
    STEPS("AC-01", "Steps"),
    AVG_DAILY_STEPS("AC-02", "Average Daily Steps"),
    ACTIVE_ENERGY("AC-03", "Active Energy"),
    WORKOUT_CALORIES_BURNED("AC-04", "Workout Calories Burned"),
    ACTIVE_MINUTES("AC-05", "Active Minutes"),
    TODAYS_ACTIVITY("AC-06", "Today's Activity"),
    STEP_GOAL_STREAK("AC-07", "Step Goal Streak"),
    // Recovery & Wellness (§11)
    SLEEP("RW-01", "Sleep"),
    AVERAGE_SLEEP("RW-02", "Average Sleep"),
    RESTING_HEART_RATE("RW-03", "Resting Heart Rate"),
    HEART_RATE_VARIABILITY("RW-04", "Heart Rate Variability"),
    TODAYS_RECOVERY("RW-05", "Today's Recovery"),
    SLEEP_GOAL_STREAK("RW-06", "Sleep Goal Streak"),
    // Body Metrics (§12)
    BODY_WEIGHT("BM-01", "Body Weight"),
    WEIGHT_CHANGE("BM-02", "Weight Change"),
    GOAL_WEIGHT("BM-03", "Goal Weight"),
    BODY_FAT("BM-04", "Body Fat"),
    WAIST("BM-05", "Waist"),
    HIPS("BM-06", "Hips"),
    BODY_MEASUREMENTS("BM-07", "Body Measurements"),
    BODY_METRICS("BM-08", "Body Metrics"),
    // Goals & Habits (§13)
    ACTIVE_GOALS("GH-01", "Active Goals"),
    GOALS_COMPLETED("GH-02", "Goals Completed"),
    HABIT_COMPLETION("GH-03", "Habit Completion"),
    HABIT_CONSISTENCY("GH-04", "Habit Consistency"),
    LONGEST_HABIT_STREAK("GH-05", "Longest Habit Streak"),
    HABIT_STREAK("GH-06", "Habit Streak"),
    GOALS_AND_HABITS("GH-07", "Goals & Habits");

    val category: ProgressCategory
        get() = when (rawValue.take(2)) {
            "TP" -> ProgressCategory.TRAINING
            "NT" -> ProgressCategory.NUTRITION
            "AC" -> ProgressCategory.ACTIVITY
            "RW" -> ProgressCategory.RECOVERY
            "BM" -> ProgressCategory.BODY
            else -> ProgressCategory.GOALS
        }

    val period: DashboardPeriod
        get() = when (this) {
            WORKOUTS, TRAINING_TIME, TRAINING_VOLUME, TOTAL_SETS, TOTAL_REPS, PERSONAL_RECORDS -> DashboardPeriod.THIS_WEEK
            AVG_WORKOUT_DURATION, WORKOUT_RPE, AVG_CALORIE_INTAKE, AVG_DAILY_STEPS, AVERAGE_SLEEP,
            WEIGHT_CHANGE, HABIT_CONSISTENCY -> DashboardPeriod.LAST_7_DAYS
            WORKOUT_STREAK, CONSISTENCY_STREAK, FOOD_LOGGING_STREAK, STEP_GOAL_STREAK, SLEEP_GOAL_STREAK,
            GOAL_WEIGHT, ACTIVE_GOALS, HABIT_STREAK -> DashboardPeriod.CURRENT
            TODAYS_TRAINING, CALORIES, PROTEIN, CARBOHYDRATES, FAT, TODAYS_NUTRITION, WATER_INTAKE,
            STEPS, ACTIVE_ENERGY, WORKOUT_CALORIES_BURNED, ACTIVE_MINUTES, TODAYS_ACTIVITY, HABIT_COMPLETION -> DashboardPeriod.TODAY
            SLEEP -> DashboardPeriod.LAST_NIGHT
            TODAYS_RECOVERY, GOALS_AND_HABITS -> DashboardPeriod.MIXED
            RESTING_HEART_RATE, HEART_RATE_VARIABILITY, BODY_WEIGHT, BODY_FAT, WAIST, HIPS,
            BODY_MEASUREMENTS, BODY_METRICS -> DashboardPeriod.LATEST
            GOALS_COMPLETED, LONGEST_HABIT_STREAK -> DashboardPeriod.ALL_TIME
        }

    /** Short label printed on the card; consolidated cards say how their metrics are scoped (§5.1). */
    val periodLabel: String get() = if (this == TODAYS_RECOVERY) "Today / Latest" else period.label

    /**
     * iOS SF Symbol name (mapped to Material by `progressIcon`) — the same
     * glyph Progress uses for the matching statistic (§16.3).
     */
    val icon: String
        get() = when (this) {
            WORKOUTS -> ProgressMetric.TOTAL_WORKOUTS.icon
            TRAINING_TIME -> ProgressMetric.TOTAL_TIME.icon
            TRAINING_VOLUME -> ProgressMetric.TRAINING_VOLUME.icon
            AVG_WORKOUT_DURATION -> ProgressMetric.AVG_WORKOUT_DURATION.icon
            WORKOUT_RPE -> ProgressMetric.AVERAGE_RPE.icon
            TOTAL_SETS -> ProgressMetric.TOTAL_SETS.icon
            TOTAL_REPS -> ProgressMetric.TOTAL_REPS.icon
            PERSONAL_RECORDS -> ProgressMetric.PERSONAL_RECORDS.icon
            WORKOUT_STREAK, FOOD_LOGGING_STREAK, WORKOUT_CALORIES_BURNED, STEP_GOAL_STREAK,
            LONGEST_HABIT_STREAK, HABIT_STREAK -> "flame.fill"
            CONSISTENCY_STREAK -> "calendar.badge.checkmark"
            TODAYS_TRAINING -> "dumbbell.fill"
            CALORIES, TODAYS_NUTRITION, AVG_CALORIE_INTAKE -> "fork.knife"
            PROTEIN -> ProgressMetric.AVG_PROTEIN.icon
            CARBOHYDRATES -> ProgressMetric.AVG_CARBS.icon
            FAT -> ProgressMetric.AVG_FAT.icon
            WATER_INTAKE -> "drop.fill"
            STEPS, AVG_DAILY_STEPS, TODAYS_ACTIVITY -> "shoeprints.fill"
            ACTIVE_ENERGY -> ProgressMetric.ACTIVE_CALORIES.icon
            ACTIVE_MINUTES -> ProgressMetric.ACTIVE_MINUTES.icon
            SLEEP, AVERAGE_SLEEP, TODAYS_RECOVERY, SLEEP_GOAL_STREAK -> "moon.fill"
            RESTING_HEART_RATE -> ProgressMetric.RESTING_HEART_RATE.icon
            HEART_RATE_VARIABILITY -> ProgressMetric.HRV.icon
            BODY_WEIGHT, GOAL_WEIGHT -> "scalemass.fill"
            WEIGHT_CHANGE -> ProgressMetric.WEIGHT_CHANGE.icon
            BODY_FAT -> ProgressMetric.BODY_FAT.icon
            WAIST, HIPS, BODY_MEASUREMENTS -> "ruler"
            BODY_METRICS -> "figure.stand"
            ACTIVE_GOALS, GOALS_AND_HABITS -> "scope"
            GOALS_COMPLETED -> ProgressMetric.GOALS_COMPLETED.icon
            HABIT_COMPLETION, HABIT_CONSISTENCY -> "checkmark.seal.fill"
        }

    /** Theme accent name (`reportThemeColor`): purple performance, blue duration/body, orange energy & streaks. */
    val color: String
        get() = when (this) {
            WORKOUTS, TRAINING_VOLUME, WORKOUT_RPE, TOTAL_SETS, TOTAL_REPS, TODAYS_TRAINING,
            SLEEP, AVERAGE_SLEEP, TODAYS_RECOVERY, SLEEP_GOAL_STREAK, HEART_RATE_VARIABILITY -> "PurpleTheme"
            TRAINING_TIME, AVG_WORKOUT_DURATION, BODY_WEIGHT, WEIGHT_CHANGE, GOAL_WEIGHT, BODY_FAT,
            WAIST, HIPS, BODY_MEASUREMENTS, BODY_METRICS, WATER_INTAKE -> "BlueTheme"
            PERSONAL_RECORDS, WORKOUT_STREAK, CONSISTENCY_STREAK, CALORIES, TODAYS_NUTRITION,
            AVG_CALORIE_INTAKE, FAT, FOOD_LOGGING_STREAK, ACTIVE_ENERGY, WORKOUT_CALORIES_BURNED,
            STEP_GOAL_STREAK, LONGEST_HABIT_STREAK, HABIT_STREAK -> "OrangeTheme"
            else -> "FLPrimary"
        }

    val release: DashboardCardRelease
        get() = when (this) {
            SLEEP_GOAL_STREAK, HABIT_CONSISTENCY -> DashboardCardRelease.CONDITIONAL
            // Built in later waves (streak history, quick actions, goal setup).
            CONSISTENCY_STREAK, WATER_INTAKE, STEP_GOAL_STREAK, GOAL_WEIGHT, HABIT_STREAK,
            LONGEST_HABIT_STREAK, GOALS_AND_HABITS -> DashboardCardRelease.PENDING
            else -> DashboardCardRelease.RELEASED
        }

    val isReleased: Boolean get() = release == DashboardCardRelease.RELEASED

    /** Extra words the Add Cards search matches on (HD-CU-010). */
    val searchTerms: String
        get() = listOf(title, category.title, periodLabel, rawValue, keywords).joinToString(" ").lowercase()

    private val keywords: String
        get() = when (this) {
            WORKOUT_RPE -> "effort intensity perceived exertion"
            TRAINING_VOLUME -> "weight lifted load tonnage"
            CALORIES, AVG_CALORIE_INTAKE -> "food kcal intake energy"
            PROTEIN, CARBOHYDRATES, FAT, TODAYS_NUTRITION -> "macros macronutrients carbs"
            WATER_INTAKE -> "hydration"
            ACTIVE_ENERGY, WORKOUT_CALORIES_BURNED -> "calories kcal burned"
            RESTING_HEART_RATE -> "rhr heart bpm"
            HEART_RATE_VARIABILITY -> "hrv heart"
            BODY_FAT -> "composition"
            WAIST, HIPS, BODY_MEASUREMENTS -> "measurements circumference"
            HABIT_COMPLETION, HABIT_STREAK, LONGEST_HABIT_STREAK -> "habits routine"
            else -> ""
        }

    /**
     * Where tapping the card goes (Appendix C). The card's period is applied
     * to the shared Progress filter first ([DashboardPeriod.reportRange]).
     */
    val route: String
        get() = when (this) {
            WORKOUTS -> AppRoute.ReportDetail.createRoute(ReportMetric.WORKOUTS_COMPLETED.name)
            TRAINING_TIME, AVG_WORKOUT_DURATION -> AppRoute.ReportDetail.createRoute(ReportMetric.TOTAL_TIME.name)
            TRAINING_VOLUME -> AppRoute.ReportDetail.createRoute(ReportMetric.TOTAL_WEIGHT_LIFTED.name)
            WORKOUT_RPE -> AppRoute.ReportDetail.createRoute(ReportMetric.AVERAGE_RPE.name)
            TOTAL_SETS, TOTAL_REPS -> AppRoute.ReportDetail.createRoute(ReportMetric.VOLUME_TRACKING.name)
            PERSONAL_RECORDS -> AppRoute.ReportDetail.createRoute(ReportMetric.PERSONAL_RECORDS.name)
            WORKOUT_STREAK, CONSISTENCY_STREAK -> AppRoute.ReportDetail.createRoute(ReportMetric.STREAKS_FREQUENCY.name)
            TODAYS_TRAINING -> AppRoute.WorkoutReport.route
            CALORIES, PROTEIN, CARBOHYDRATES, FAT, TODAYS_NUTRITION, FOOD_LOGGING_STREAK -> "calorieTracking"
            WATER_INTAKE -> AppRoute.LogWater.route
            AVG_CALORIE_INTAKE -> AppRoute.NutritionReport.route
            STEPS, AVG_DAILY_STEPS, ACTIVE_ENERGY, WORKOUT_CALORIES_BURNED, ACTIVE_MINUTES,
            TODAYS_ACTIVITY, STEP_GOAL_STREAK -> AppRoute.ProgressReportRoute.createRoute(ProgressReport.ACTIVITY.rawValue)
            SLEEP, AVERAGE_SLEEP, RESTING_HEART_RATE, HEART_RATE_VARIABILITY, TODAYS_RECOVERY, SLEEP_GOAL_STREAK ->
                AppRoute.ProgressReportRoute.createRoute(ProgressReport.RECOVERY.rawValue)
            BODY_WEIGHT, WEIGHT_CHANGE -> AppRoute.WeightLog.route
            GOAL_WEIGHT, ACTIVE_GOALS, GOALS_COMPLETED, GOALS_AND_HABITS -> AppRoute.Goals.route
            BODY_FAT, BODY_METRICS -> AppRoute.ProgressReportRoute.createRoute(ProgressReport.BODY.rawValue)
            WAIST, HIPS, BODY_MEASUREMENTS -> AppRoute.Measurements.route
            HABIT_COMPLETION, HABIT_CONSISTENCY, LONGEST_HABIT_STREAK, HABIT_STREAK -> AppRoute.AllHabits.route
        }

    companion object {
        const val MAX_SELECTED = 8

        val released: List<DashboardCardID> get() = entries.filter { it.isReleased }

        fun fromRaw(raw: String?): DashboardCardID? = entries.firstOrNull { it.rawValue == raw }
    }
}

// MARK: - Saved configuration (Appendix A.4)
//
// Gson builds these without running Kotlin constructors, so every field is
// nullable and read through a safe accessor — a document from another client
// (extra keys, missing version) still loads.

data class DashboardCardEntry(
    val cardId: String? = null,
    val position: Int? = null,
    /** Per-card settings, e.g. `{"habitId": …}` for the Habit Streak card. */
    val configuration: Map<String, String>? = null
)

data class DashboardConfig(
    val dashboardVersion: Int? = 1,
    val cards: List<DashboardCardEntry>? = emptyList()
) {
    /**
     * Released, de-duplicated cards in saved row-major order. Unknown ids
     * (from a newer app) and unreleased cards are skipped, never shown.
     */
    val cardIDs: List<DashboardCardID>
        get() = (cards ?: emptyList())
            .sortedBy { it.position ?: Int.MAX_VALUE }
            .mapNotNull { DashboardCardID.fromRaw(it.cardId) }
            .filter { it.isReleased }
            .distinct()
            .take(DashboardCardID.MAX_SELECTED)

    companion object {
        fun of(cards: List<DashboardCardID>, version: Int = 1) = DashboardConfig(
            dashboardVersion = version,
            cards = cards.mapIndexed { index, card -> DashboardCardEntry(cardId = card.rawValue, position = index) }
        )
    }
}

// MARK: - Default configurations (§15)

/** The PRD's eight personalization profiles (§15.3). */
enum class DashboardProfile(val priorities: List<DashboardCardID>) {
    LOSE_WEIGHT(listOf(DashboardCardID.CALORIES, DashboardCardID.BODY_WEIGHT, DashboardCardID.WORKOUTS, DashboardCardID.STEPS)),
    BUILD_MUSCLE(listOf(DashboardCardID.WORKOUTS, DashboardCardID.TRAINING_VOLUME, DashboardCardID.PROTEIN, DashboardCardID.PERSONAL_RECORDS)),
    GET_STRONGER(listOf(DashboardCardID.WORKOUTS, DashboardCardID.TRAINING_VOLUME, DashboardCardID.PERSONAL_RECORDS, DashboardCardID.CONSISTENCY_STREAK)),
    BODY_RECOMPOSITION(listOf(DashboardCardID.TRAINING_VOLUME, DashboardCardID.TODAYS_NUTRITION, DashboardCardID.BODY_METRICS, DashboardCardID.WORKOUTS)),
    IMPROVE_FITNESS(listOf(DashboardCardID.WORKOUTS, DashboardCardID.TODAYS_ACTIVITY, DashboardCardID.TRAINING_TIME, DashboardCardID.CONSISTENCY_STREAK)),
    BUILD_ROUTINE(listOf(DashboardCardID.HABIT_COMPLETION, DashboardCardID.WORKOUTS, DashboardCardID.CONSISTENCY_STREAK, DashboardCardID.HABIT_STREAK)),
    SLEEP_RECOVER(listOf(DashboardCardID.SLEEP, DashboardCardID.AVERAGE_SLEEP, DashboardCardID.TODAYS_RECOVERY, DashboardCardID.HABIT_COMPLETION)),
    OVERALL_HEALTH(listOf(DashboardCardID.WORKOUTS, DashboardCardID.TODAYS_NUTRITION, DashboardCardID.TODAYS_ACTIVITY, DashboardCardID.SLEEP));

    companion object {
        /**
         * Maps onboarding goals onto the PRD profiles (TV-036). FitnessLink
         * onboarding has no "Build a Routine" or "Sleep & Recover" goal;
         * goals without a PRD profile use Improve Fitness / Overall Health.
         */
        fun of(goal: FitnessGoal): DashboardProfile = when (goal) {
            FitnessGoal.LOSE_WEIGHT -> LOSE_WEIGHT
            FitnessGoal.BUILD_MUSCLE -> BUILD_MUSCLE
            FitnessGoal.BUILD_STRENGTH -> GET_STRONGER
            FitnessGoal.BODY_RECOMPOSITION -> BODY_RECOMPOSITION
            FitnessGoal.ENDURANCE, FitnessGoal.ATHLETIC_PERFORMANCE -> IMPROVE_FITNESS
            FitnessGoal.GENERAL_FITNESS, FitnessGoal.MOBILITY, FitnessGoal.MAINTAIN_FITNESS -> OVERALL_HEALTH
        }
    }
}

object DashboardDefaults {
    /**
     * Cards an existing user had on the fixed four-tile dashboard (§15.6):
     * Workouts, Volume → Training Volume, Calories, Streak → Workout Streak.
     */
    val migrated: List<DashboardCardID> = listOf(
        DashboardCardID.WORKOUTS, DashboardCardID.TRAINING_VOLUME, DashboardCardID.CALORIES, DashboardCardID.WORKOUT_STREAK
    )

    /**
     * Three cards from the primary goal + one from the secondary, skipping
     * duplicates and unreleased cards, topping up from the primary profile,
     * then the Overall Health fallback (HD-DF-003…007, HD-DF-018).
     */
    fun personalized(primary: FitnessGoal?, secondary: FitnessGoal?): List<DashboardCardID> {
        val primaryCards = (primary?.let { DashboardProfile.of(it) } ?: DashboardProfile.OVERALL_HEALTH).priorities
        val secondaryCards = secondary?.let { DashboardProfile.of(it).priorities } ?: emptyList()
        val picked = mutableListOf<DashboardCardID>()
        fun take(candidates: List<DashboardCardID>, limit: Int) {
            for (card in candidates) {
                if (picked.size >= limit) break
                if (card.isReleased && card !in picked) picked += card
            }
        }
        take(primaryCards, if (secondaryCards.isEmpty()) 4 else 3)
        take(secondaryCards, 4)
        take(primaryCards, 4)
        take(DashboardProfile.OVERALL_HEALTH.priorities, 4)
        take(DashboardCardID.released, 4)
        return picked
    }
}

/** Opens a card's screen with its period applied to the shared Progress filter (§6.2, HD-RP-009). */
fun DashboardCardID.open(onNavigate: (String) -> Unit = { AppRouter.push(it) }) {
    period.reportRange?.let { ReportTimeRange.current = it }
    onNavigate(route)
}
