package com.fitnesslink.fit.home

import com.fitnesslink.fit.goals.GoalStore
import com.fitnesslink.fit.goals.SupportingHabitStore
import com.fitnesslink.fit.health.HealthConnectService
import com.fitnesslink.fit.model.BodyPart
import com.fitnesslink.fit.model.CompactFormat
import com.fitnesslink.fit.model.DashboardCalendar
import com.fitnesslink.fit.model.GoalStatus
import com.fitnesslink.fit.model.MeasurementUnit
import com.fitnesslink.fit.model.MetricAvailability
import com.fitnesslink.fit.model.MetricChange
import com.fitnesslink.fit.model.MetricResult
import com.fitnesslink.fit.model.NutritionGoal
import com.fitnesslink.fit.model.ProgressMetric
import com.fitnesslink.fit.model.ReportTimeRange
import com.fitnesslink.fit.model.SessionRow
import com.fitnesslink.fit.model.WeightUnit
import com.fitnesslink.fit.persistence.DatabaseManager
import com.fitnesslink.fit.persistence.fullSessionRows
import com.fitnesslink.fit.persistence.goalsCached
import com.fitnesslink.fit.persistence.measurementEntriesCached
import com.fitnesslink.fit.persistence.weightEntriesCached
import com.fitnesslink.fit.progress.ProgressMetricsEngine
import com.fitnesslink.fit.progress.StreakEngine
import com.fitnesslink.fit.progress.StreakUnit
import com.fitnesslink.fit.session.SummaryRPE
import com.fitnesslink.fit.viewmodel.WeeklyWorkoutGoalPrefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.time.Instant
import java.time.ZoneId
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

// MARK: - Card content (Home Dashboard PRD §16.1 anatomy, §16.4 states)

/**
 * Everything one dashboard card shows, independent of layout. Every card
 * renders through the same container (§16.2); which optional parts are set
 * decides its pattern — goal progress, comparison, streak, ring,
 * consolidated cells or a quick action.
 */
data class DashboardCardContent(
    val status: Status = Status.LOADING,
    /** Primary value; null renders the unavailable dash. */
    val value: String? = null,
    val progress: Double? = null,
    /** Completion ring (pattern E). */
    val ring: Ring? = null,
    val change: Change? = null,
    /** Supporting lines under the value (≤ 2 shown). */
    val lines: List<String> = emptyList(),
    /** Consolidated cards' internal metrics (2×2 or 2×3, §16.2 G/H). */
    val cells: List<Cell> = emptyList(),
    /** Independent tap target (HD-BR-015); never triggers card navigation. */
    val action: DashboardCardAction? = null
) {
    enum class Status {
        LOADING,
        READY,
        /** Nothing recorded — shown as "—", never as zero (HD-BR-006). */
        UNAVAILABLE,
        /** Needs Health Connect (§16.4 "Health not connected"). */
        NOT_CONNECTED
    }

    data class Change(val direction: Direction, val text: String) {
        enum class Direction { UP, DOWN, FLAT }
    }

    data class Cell(val value: String, val label: String, val detail: String? = null)

    data class Ring(val completed: Int, val total: Int) {
        val fraction: Double get() = if (total > 0) minOf(1.0, completed.toDouble() / total) else 0.0
    }

    companion object {
        val LOADING = DashboardCardContent()
    }
}

enum class DashboardCardAction(val title: String) {
    SET_WEEKLY_GOAL("Set weekly goal"),
    SET_CALORIE_GOAL("Set calorie goal"),
    CONNECT_HEALTH("Connect Health Connect"),
    LOG_WEIGHT("Log Weight"),
    LOG_MEASUREMENTS("Log Measurements"),
    SET_GOAL("Set Goal"),
    CREATE_HABIT("Create Habit")
}

// MARK: - Provider

/**
 * Computes card content from the same sources Progress uses — the metric
 * engine, the Workout Report's session rows, the food log, Health Connect,
 * the Weight Log, Measurements, Goals and Habits — so a metric and period
 * show the same value on Home and in its report (HD-BR-001/002). Port of
 * iOS `DashboardCardProvider`.
 */
object DashboardCardProvider {

    suspend fun content(cards: Collection<DashboardCardID>, nowMs: Long = System.currentTimeMillis()): Map<DashboardCardID, DashboardCardContent> {
        val wanted = cards.toSet()
        if (wanted.isEmpty()) return emptyMap()
        val ctx = Context(nowMs)
        ctx.load(wanted)
        return withContext(Dispatchers.IO) { wanted.associateWith { runCatching { ctx.content(it) }.getOrElse { unavailableFallback() } } }
    }

    private fun unavailableFallback() = DashboardCardContent(status = DashboardCardContent.Status.UNAVAILABLE)

    private class Context(val nowMs: Long) {
        var week: Map<ProgressMetric, MetricResult> = emptyMap()
        var sevenDays: Map<ProgressMetric, MetricResult> = emptyMap()
        var today: Map<ProgressMetric, MetricResult> = emptyMap()
        var todaySessions: List<SessionRow> = emptyList()
        var workoutDates: List<Long> = emptyList()
        var habitRows: List<Pair<String, Boolean>>? = null
        var lastNightSleep: Pair<Double, Long>? = null
        var latestRhr: Pair<Double, Long>? = null
        var latestHrv: Pair<Double, Long>? = null
        var latestBodyFat: Pair<Double, Long>? = null
        var healthConnected = false

        private val userId: String get() = runCatching { DatabaseManager.user()?.id }.getOrNull() ?: "user1"
        private val zone: ZoneId = ZoneId.systemDefault()

        suspend fun load(cards: Set<DashboardCardID>) {
            fun needs(vararg ids: DashboardCardID) = ids.any { it in cards }
            // Pick up Health Connect grants changed since the last check.
            healthConnected = runCatching { HealthConnectService.refresh() }.getOrDefault(HealthConnectService.isConnected)

            if (needs(DashboardCardID.WORKOUTS, DashboardCardID.TRAINING_TIME, DashboardCardID.TRAINING_VOLUME,
                    DashboardCardID.TOTAL_SETS, DashboardCardID.TOTAL_REPS, DashboardCardID.PERSONAL_RECORDS)) {
                week = ProgressMetricsEngine.load(WEEK_METRICS, ReportTimeRange.THIS_WEEK, nowMs)
            }
            val seven = mutableSetOf<ProgressMetric>()
            if (DashboardCardID.AVG_WORKOUT_DURATION in cards) seven += ProgressMetric.AVG_WORKOUT_DURATION
            if (DashboardCardID.WORKOUT_RPE in cards) seven += ProgressMetric.AVERAGE_RPE
            if (DashboardCardID.AVG_CALORIE_INTAKE in cards) seven += ProgressMetric.AVG_CALORIES_CONSUMED
            if (DashboardCardID.AVG_DAILY_STEPS in cards) seven += ProgressMetric.AVERAGE_STEPS
            if (DashboardCardID.AVERAGE_SLEEP in cards) seven += ProgressMetric.AVERAGE_SLEEP
            if (needs(DashboardCardID.RESTING_HEART_RATE, DashboardCardID.TODAYS_RECOVERY)) seven += ProgressMetric.RESTING_HEART_RATE
            if (needs(DashboardCardID.HEART_RATE_VARIABILITY, DashboardCardID.TODAYS_RECOVERY)) seven += ProgressMetric.HRV
            if (seven.isNotEmpty()) sevenDays = ProgressMetricsEngine.load(seven, ReportTimeRange.SEVEN_DAYS, nowMs)

            val day = mutableSetOf<ProgressMetric>()
            if (needs(DashboardCardID.STEPS, DashboardCardID.TODAYS_ACTIVITY)) day += ProgressMetric.TOTAL_STEPS
            if (needs(DashboardCardID.ACTIVE_ENERGY, DashboardCardID.TODAYS_ACTIVITY)) day += ProgressMetric.ACTIVE_CALORIES
            if (needs(DashboardCardID.ACTIVE_MINUTES, DashboardCardID.TODAYS_ACTIVITY)) day += ProgressMetric.ACTIVE_MINUTES
            if (DashboardCardID.WORKOUT_CALORIES_BURNED in cards) day += ProgressMetric.CALORIES_BURNED
            if (day.isNotEmpty()) today = ProgressMetricsEngine.load(day, ReportTimeRange.TODAY, nowMs)

            withContext(Dispatchers.IO) {
                if (DashboardCardID.TODAYS_TRAINING in cards) {
                    val start = DashboardCalendar.startOfDay(nowMs)
                    todaySessions = runCatching { DatabaseManager.fullSessionRows(userId, start) }.getOrDefault(emptyList())
                        .filter { it.isCompleted && it.date.time in start..nowMs }
                }
                if (DashboardCardID.WORKOUT_STREAK in cards) {
                    workoutDates = runCatching { DatabaseManager.workoutDates(userId, 0L) }.getOrDefault(emptyList()).map { it.time }
                }
                if (DashboardCardID.HABIT_COMPLETION in cards) {
                    // Every active habit scheduled today, including ones hidden
                    // from Home, counted once across goals (GH-HC-001/008/009).
                    habitRows = runCatching { SupportingHabitStore.today().all }.getOrNull()
                        ?.map { it.habitId to it.isCompletedToday }
                }
            }

            if (!healthConnected) return
            val now = Instant.ofEpochMilli(nowMs)
            if (needs(DashboardCardID.SLEEP, DashboardCardID.TODAYS_RECOVERY)) {
                // Nights are keyed by the morning they ended; the newest
                // within the last 36 h is "last night".
                val nights = runCatching {
                    HealthConnectService.daily(HealthConnectService.Daily.SLEEP_SECONDS, now.minusSeconds(36 * 3600), now, zone)
                }.getOrDefault(emptyMap())
                nights.maxByOrNull { it.key }?.takeIf { it.value > 0 }?.let {
                    lastNightSleep = it.value to it.key.atStartOfDay(zone).toInstant().toEpochMilli()
                }
            }
            suspend fun latestDaily(kind: HealthConnectService.Daily): Pair<Double, Long>? = runCatching {
                HealthConnectService.daily(kind, now.minusSeconds(30L * 86_400), now, zone)
            }.getOrDefault(emptyMap()).maxByOrNull { it.key }?.let { it.value to it.key.atStartOfDay(zone).toInstant().toEpochMilli() }
            if (needs(DashboardCardID.RESTING_HEART_RATE, DashboardCardID.TODAYS_RECOVERY)) {
                latestRhr = latestDaily(HealthConnectService.Daily.RESTING_HEART_RATE)
            }
            if (needs(DashboardCardID.HEART_RATE_VARIABILITY, DashboardCardID.TODAYS_RECOVERY)) {
                latestHrv = latestDaily(HealthConnectService.Daily.HRV)
            }
            if (needs(DashboardCardID.BODY_FAT, DashboardCardID.BODY_METRICS)) {
                latestBodyFat = runCatching { HealthConnectService.latestBodyFat(now) }.getOrNull()
                    ?.let { it.first to it.second.toEpochMilli() }
            }
        }

        // MARK: Card switch

        fun content(card: DashboardCardID): DashboardCardContent = when (card) {
            DashboardCardID.WORKOUTS -> workouts()
            DashboardCardID.TRAINING_TIME -> comparison(week[ProgressMetric.TOTAL_TIME], "previous week")
            DashboardCardID.TRAINING_VOLUME -> comparison(week[ProgressMetric.TRAINING_VOLUME], "previous week")
            DashboardCardID.AVG_WORKOUT_DURATION -> comparison(sevenDays[ProgressMetric.AVG_WORKOUT_DURATION], "previous 7 days")
            DashboardCardID.WORKOUT_RPE -> rpe()
            DashboardCardID.TOTAL_SETS -> comparison(week[ProgressMetric.TOTAL_SETS], "previous week")
            DashboardCardID.TOTAL_REPS -> comparison(week[ProgressMetric.TOTAL_REPS], "previous week")
            DashboardCardID.PERSONAL_RECORDS -> personalRecords()
            DashboardCardID.WORKOUT_STREAK -> workoutStreak()
            DashboardCardID.TODAYS_TRAINING -> todaysTraining()
            DashboardCardID.CALORIES -> calories()
            DashboardCardID.PROTEIN -> macro({ it.protein }, { it.proteinTarget })
            DashboardCardID.CARBOHYDRATES -> macro({ it.carbs }, { it.carbsTarget })
            DashboardCardID.FAT -> macro({ it.fat }, { it.fatTarget })
            DashboardCardID.TODAYS_NUTRITION -> todaysNutrition()
            DashboardCardID.AVG_CALORIE_INTAKE -> averageCalories()
            DashboardCardID.FOOD_LOGGING_STREAK -> foodStreak()
            DashboardCardID.STEPS -> health(today[ProgressMetric.TOTAL_STEPS])
            DashboardCardID.AVG_DAILY_STEPS -> averageSteps()
            DashboardCardID.ACTIVE_ENERGY -> health(today[ProgressMetric.ACTIVE_CALORIES])
            DashboardCardID.WORKOUT_CALORIES_BURNED -> workoutCalories()
            DashboardCardID.ACTIVE_MINUTES -> health(today[ProgressMetric.ACTIVE_MINUTES])
            DashboardCardID.TODAYS_ACTIVITY -> todaysActivity()
            DashboardCardID.SLEEP -> sleep()
            DashboardCardID.AVERAGE_SLEEP -> averageSleep()
            DashboardCardID.RESTING_HEART_RATE -> latestWithAverage(latestRhr, sevenDays[ProgressMetric.RESTING_HEART_RATE], "bpm")
            DashboardCardID.HEART_RATE_VARIABILITY -> latestWithAverage(latestHrv, sevenDays[ProgressMetric.HRV], "ms")
            DashboardCardID.TODAYS_RECOVERY -> todaysRecovery()
            DashboardCardID.BODY_WEIGHT -> bodyWeight()
            DashboardCardID.WEIGHT_CHANGE -> weightChange()
            DashboardCardID.BODY_FAT -> bodyFat()
            DashboardCardID.WAIST -> measurement(BodyPart.WAIST)
            DashboardCardID.HIPS -> measurement(BodyPart.HIPS)
            DashboardCardID.BODY_MEASUREMENTS -> bodyMeasurements()
            DashboardCardID.BODY_METRICS -> bodyMetrics()
            DashboardCardID.ACTIVE_GOALS -> activeGoals()
            DashboardCardID.GOALS_COMPLETED -> goalsCompleted()
            DashboardCardID.HABIT_COMPLETION -> habitCompletion()
            DashboardCardID.CONSISTENCY_STREAK, DashboardCardID.WATER_INTAKE, DashboardCardID.STEP_GOAL_STREAK,
            DashboardCardID.SLEEP_GOAL_STREAK, DashboardCardID.GOAL_WEIGHT, DashboardCardID.HABIT_CONSISTENCY,
            DashboardCardID.LONGEST_HABIT_STREAK, DashboardCardID.HABIT_STREAK, DashboardCardID.GOALS_AND_HABITS ->
                // Not yet released — never placed on a dashboard.
                unavailable("Coming soon")
        }

        // MARK: Shared builders

        private fun ready(value: String?, lines: List<String> = emptyList()) =
            DashboardCardContent(status = DashboardCardContent.Status.READY, value = value, lines = lines)

        private fun unavailable(message: String, action: DashboardCardAction? = null) =
            DashboardCardContent(status = DashboardCardContent.Status.UNAVAILABLE, lines = listOf(message), action = action)

        private fun notConnected() = DashboardCardContent(
            status = DashboardCardContent.Status.NOT_CONNECTED,
            lines = listOf("Health Connect not connected"),
            action = DashboardCardAction.CONNECT_HEALTH
        )

        /** Neutral arrow + percentage; suppressed for a zero or missing baseline (HD-CMP-004/005/006). */
        private fun percentChange(result: MetricResult, phrase: String): DashboardCardContent.Change? =
            when (val change = result.change) {
                null -> null
                is MetricChange.Up -> DashboardCardContent.Change(DashboardCardContent.Change.Direction.UP, "${change.percent.roundToInt()}% vs. $phrase")
                is MetricChange.Down -> DashboardCardContent.Change(DashboardCardContent.Change.Direction.DOWN, "${change.percent.roundToInt()}% vs. $phrase")
                MetricChange.Steady -> DashboardCardContent.Change(DashboardCardContent.Change.Direction.FLAT, "0% vs. $phrase")
            }

        private fun comparison(result: MetricResult?, phrase: String): DashboardCardContent {
            result ?: return DashboardCardContent.LOADING
            return when (result.availability) {
                MetricAvailability.NOT_CONNECTED -> notConnected()
                MetricAvailability.NO_DATA -> unavailable(result.metric.emptyMessage)
                MetricAvailability.AVAILABLE -> {
                    val change = percentChange(result, phrase)
                    val noBaseline = change == null && (result.previous ?: 0.0) <= 0.0
                    ready(result.displayValue, if (noBaseline) listOf("No comparison yet") else emptyList()).copy(change = change)
                }
            }
        }

        private fun health(result: MetricResult?): DashboardCardContent {
            if (!healthConnected) return notConnected()
            result ?: return DashboardCardContent.LOADING
            if (result.availability != MetricAvailability.AVAILABLE) return unavailable("No data today")
            return ready(result.displayValue, listOf("Health Connect"))
        }

        private val shortDateFormat = SimpleDateFormat("MMM d", Locale.getDefault())

        private fun shortDate(ms: Long): String {
            val day = DashboardCalendar.startOfDay(ms)
            val todayStart = DashboardCalendar.startOfDay(nowMs)
            return when (day) {
                todayStart -> "Today"
                DashboardCalendar.addDays(todayStart, -1) -> "Yesterday"
                else -> shortDateFormat.format(java.util.Date(ms))
            }
        }

        // MARK: Training & Performance

        private fun workouts(): DashboardCardContent {
            val result = week[ProgressMetric.TOTAL_WORKOUTS] ?: return DashboardCardContent.LOADING
            val count = (result.current ?: 0.0).toInt()
            val goal = WeeklyWorkoutGoalPrefs.get()
            if (goal == null || goal <= 0) {
                return ready("$count", listOf(if (count == 1) "1 workout completed" else "$count workouts completed"))
                    .copy(action = DashboardCardAction.SET_WEEKLY_GOAL)
            }
            val remaining = goal - count
            val line = when {
                remaining == 1 -> "1 workout remaining"
                remaining > 0 -> "$remaining workouts remaining"
                count > goal -> "Weekly goal exceeded"
                else -> "Weekly goal reached"
            }
            return ready("$count/$goal", listOf(line)).copy(progress = minOf(1.0, count.toDouble() / goal))
        }

        private fun rpe(): DashboardCardContent {
            val result = sevenDays[ProgressMetric.AVERAGE_RPE] ?: return DashboardCardContent.LOADING
            val value = result.current
            if (result.availability != MetricAvailability.AVAILABLE || value == null) return unavailable("No workout RPE logged")
            return ready(CompactFormat.rpe(value), listOf(SummaryRPE.label(value.roundToInt())))
        }

        private fun personalRecords(): DashboardCardContent {
            val result = week[ProgressMetric.PERSONAL_RECORDS] ?: return DashboardCardContent.LOADING
            val count = (result.current ?: 0.0).toInt()
            val line = when {
                count == 1 -> "New personal record"
                count > 1 -> "New personal records"
                else -> "None yet this week"
            }
            return ready("$count", listOf(line))
        }

        private fun workoutStreak(): DashboardCardContent {
            val streak = StreakEngine.daily(workoutDates, nowMs)
            val lines = mutableListOf("Longest: ${StreakUnit.DAY.label(streak.longest)}")
            if (streak.current > 0 && !streak.currentPeriodQualified) lines.add(0, "Work out today to extend")
            return ready(StreakUnit.DAY.label(streak.current), lines)
        }

        private fun todaysTraining(): DashboardCardContent {
            val s = todaySessions
            val calories = s.sumOf { it.totalCaloriesBurned }
            val partial = calories > 0 && s.any { it.totalCaloriesBurned <= 0 }
            return ready(null).copy(cells = listOf(
                DashboardCardContent.Cell(CompactFormat.duration(s.sumOf { it.durationSeconds }.toDouble()), "Duration"),
                DashboardCardContent.Cell(CompactFormat.grouped(s.sumOf { it.exerciseCount }.toDouble()), "Exercises"),
                DashboardCardContent.Cell(CompactFormat.grouped(s.sumOf { it.totalSets }.toDouble()), "Sets"),
                DashboardCardContent.Cell(CompactFormat.grouped(s.sumOf { it.totalReps }.toDouble()), "Reps"),
                DashboardCardContent.Cell(CompactFormat.weight(s.sumOf { it.totalWeightLifted }), "Volume"),
                DashboardCardContent.Cell(
                    if (calories > 0) "${CompactFormat.grouped(calories)} kcal" else "—",
                    if (partial) "Calories (partial)" else "Calories"
                )
            ))
        }

        // MARK: Nutrition

        private data class FoodTotals(val calories: Int, val protein: Double, val carbs: Double, val fat: Double)

        private val todaysFood: FoodTotals by lazy {
            val entries = runCatching { DatabaseManager.foodEntries(nowMs) }.getOrDefault(emptyList())
            FoodTotals(entries.sumOf { it.calories }, entries.sumOf { it.protein }, entries.sumOf { it.carbs }, entries.sumOf { it.fat })
        }

        private val nutritionGoal: NutritionGoal by lazy { runCatching { DatabaseManager.nutritionGoal() }.getOrDefault(NutritionGoal()) }

        private fun calories(): DashboardCardContent {
            val goal = nutritionGoal.calorieGoal
            val eaten = todaysFood.calories
            if (goal <= 0) {
                return ready("${CompactFormat.grouped(eaten.toDouble())} kcal", listOf("Consumed today"))
                    .copy(action = DashboardCardAction.SET_CALORIE_GOAL)
            }
            val remaining = goal - eaten
            // Above target reads neutrally, never as a negative allowance (NT-CA-007).
            return ready(
                "${CompactFormat.grouped(abs(remaining).toDouble())} kcal",
                listOf(
                    if (remaining >= 0) "Remaining today" else "Above target today",
                    "${CompactFormat.grouped(eaten.toDouble())} / ${CompactFormat.grouped(goal.toDouble())} kcal"
                )
            ).copy(progress = minOf(1.0, eaten.toDouble() / goal))
        }

        private fun macro(consumed: (FoodTotals) -> Double, target: (NutritionGoal) -> Int): DashboardCardContent {
            val eaten = consumed(todaysFood)
            val goal = target(nutritionGoal)
            if (goal <= 0) return ready("${eaten.roundToInt()}g", listOf("Consumed today"))
            val left = goal - eaten
            val line = if (left >= 0) "${left.roundToInt()}g remaining · Goal ${goal}g" else "${(-left).roundToInt()}g above · Goal ${goal}g"
            return ready("${eaten.roundToInt()}g", listOf(line)).copy(progress = minOf(1.0, eaten / goal))
        }

        private fun todaysNutrition(): DashboardCardContent {
            val food = todaysFood
            val goal = nutritionGoal
            val base = calories()
            fun cell(label: String, eaten: Double, target: Int): DashboardCardContent.Cell {
                val left = target - eaten
                val detail = if (target > 0) {
                    if (left >= 0) "${left.roundToInt()}g left" else "${(-left).roundToInt()}g over"
                } else null
                return DashboardCardContent.Cell("${eaten.roundToInt()}g", label, detail)
            }
            val lines = if (goal.calorieGoal > 0) listOf(base.lines.firstOrNull().orEmpty()) else base.lines
            return base.copy(
                lines = lines,
                cells = listOf(
                    cell("Protein", food.protein, goal.proteinTarget),
                    cell("Carbs", food.carbs, goal.carbsTarget),
                    cell("Fat", food.fat, goal.fatTarget)
                )
            )
        }

        private fun averageCalories(): DashboardCardContent {
            val result = sevenDays[ProgressMetric.AVG_CALORIES_CONSUMED] ?: return DashboardCardContent.LOADING
            val value = result.current
            if (result.availability != MetricAvailability.AVAILABLE || value == null) return unavailable("No food logged")
            val since = ReportTimeRange.SEVEN_DAYS.sinceMillis(nowMs)
            val logged = runCatching { DatabaseManager.dailyNutritionRows(since) }.getOrDefault(emptyList()).count { it.date.time <= nowMs }
            return ready(
                "${CompactFormat.grouped(value)} kcal",
                listOf("${minOf(logged, 7)} of 7 days logged", "Daily goal: ${CompactFormat.grouped(nutritionGoal.calorieGoal.toDouble())} kcal")
            )
        }

        private fun foodStreak(): DashboardCardContent {
            val days = runCatching { DatabaseManager.dailyNutritionRows(0L) }.getOrDefault(emptyList())
                .filter { it.calories > 0 || it.protein > 0 || it.carbs > 0 || it.fat > 0 }
                .map { it.date.time }
            val streak = StreakEngine.daily(days, nowMs)
            return ready(
                StreakUnit.DAY.label(streak.current),
                listOf(if (streak.currentPeriodQualified) "Food logged today" else "Log food to extend", "Longest: ${StreakUnit.DAY.label(streak.longest)}")
            )
        }

        // MARK: Activity & Cardio

        private fun averageSteps(): DashboardCardContent {
            if (!healthConnected) return notConnected()
            val result = sevenDays[ProgressMetric.AVERAGE_STEPS] ?: return DashboardCardContent.LOADING
            if (result.availability != MetricAvailability.AVAILABLE) return unavailable("No step data")
            return ready(result.displayValue, listOf("${minOf(result.series.size, 7)} of 7 days"))
                .copy(change = percentChange(result, "previous 7 days"))
        }

        private fun workoutCalories(): DashboardCardContent {
            val result = today[ProgressMetric.CALORIES_BURNED] ?: return DashboardCardContent.LOADING
            if (result.availability != MetricAvailability.AVAILABLE) return unavailable("No workout calories today")
            return ready(result.displayValue, listOf("Completed workouts"))
        }

        private fun todaysActivity(): DashboardCardContent {
            if (!healthConnected) return notConnected()
            fun shown(metric: ProgressMetric) = today[metric]?.takeIf { it.availability == MetricAvailability.AVAILABLE }?.displayValue
            val steps = shown(ProgressMetric.TOTAL_STEPS)
            return ready(steps?.let { "$it steps" }, if (steps == null) listOf("No step data today") else emptyList()).copy(
                cells = listOf(
                    DashboardCardContent.Cell(shown(ProgressMetric.ACTIVE_CALORIES) ?: "—", "Active Energy"),
                    DashboardCardContent.Cell(shown(ProgressMetric.ACTIVE_MINUTES) ?: "—", "Active Minutes")
                )
            )
        }

        // MARK: Recovery & Wellness

        private fun sleep(): DashboardCardContent {
            if (!healthConnected) return notConnected()
            val night = lastNightSleep ?: return unavailable("No sleep recorded")
            return ready(CompactFormat.duration(night.first), listOf("Health Connect"))
        }

        private fun averageSleep(): DashboardCardContent {
            if (!healthConnected) return notConnected()
            val result = sevenDays[ProgressMetric.AVERAGE_SLEEP] ?: return DashboardCardContent.LOADING
            val current = result.current
            if (result.availability != MetricAvailability.AVAILABLE || current == null) return unavailable("No sleep data")
            // Absolute duration difference, not a percentage (HD-CMP-007).
            val change = result.previous?.takeIf { it > 0 }?.let { previous ->
                val minutes = ((current - previous) / 60).roundToInt()
                val direction = when {
                    minutes > 0 -> DashboardCardContent.Change.Direction.UP
                    minutes < 0 -> DashboardCardContent.Change.Direction.DOWN
                    else -> DashboardCardContent.Change.Direction.FLAT
                }
                DashboardCardContent.Change(direction, "${abs(minutes)} min vs. previous 7 days")
            }
            return ready(CompactFormat.duration(current), listOf("${minOf(result.series.size, 7)} nights available")).copy(change = change)
        }

        private fun latestWithAverage(latest: Pair<Double, Long>?, average: MetricResult?, unit: String): DashboardCardContent {
            if (!healthConnected) return notConnected()
            latest ?: return unavailable("No recent reading")
            val lines = mutableListOf("Latest · ${shortDate(latest.second)}")
            val avg = average?.takeIf { it.availability == MetricAvailability.AVAILABLE }?.current
            if (avg != null) lines += "${avg.roundToInt()} $unit 7-day average"
            return ready("${latest.first.roundToInt()} $unit", lines)
        }

        private fun todaysRecovery(): DashboardCardContent {
            if (!healthConnected) return notConnected()
            val sleep = lastNightSleep
            return ready(
                sleep?.let { CompactFormat.duration(it.first) },
                listOf(if (sleep == null) "No sleep recorded" else "Sleep · Last night")
            ).copy(cells = listOf(
                DashboardCardContent.Cell(latestRhr?.let { "${it.first.roundToInt()} bpm" } ?: "—", "Resting HR", latestRhr?.let { shortDate(it.second) }),
                DashboardCardContent.Cell(latestHrv?.let { "${it.first.roundToInt()} ms" } ?: "—", "HRV", latestHrv?.let { shortDate(it.second) })
            ))
        }

        // MARK: Body Metrics

        private val weights: List<Pair<Long, Double>> by lazy {
            runCatching { DatabaseManager.weightEntriesCached() }.getOrDefault(emptyList())
                .map { it.date.time to it.unit.convert(it.weight, WeightUnit.LBS) }
                .sortedBy { it.first }
        }

        private fun bodyWeight(): DashboardCardContent {
            val latest = weights.lastOrNull() ?: return unavailable("No weight logged", DashboardCardAction.LOG_WEIGHT)
            return ready(WeightUnit.displayString(latest.second), listOf("Latest · ${shortDate(latest.first)}"))
                .copy(action = DashboardCardAction.LOG_WEIGHT)
        }

        private fun weightChange(): DashboardCardContent {
            val since = ReportTimeRange.SEVEN_DAYS.sinceMillis(nowMs)
            val inPeriod = weights.filter { it.first in since..nowMs }
            if (inPeriod.size < 2) return unavailable("Needs 2 weigh-ins this week")
            val first = inPeriod.first()
            val last = inPeriod.last()
            val delta = WeightUnit.displayValue(last.second) - WeightUnit.displayValue(first.second)
            val sign = when {
                delta > 0.05 -> "+"
                delta < -0.05 -> "−"
                else -> ""
            }
            return ready(
                "$sign${String.format(Locale.US, "%.1f", abs(delta))} ${WeightUnit.current.label}",
                listOf("Starting: ${WeightUnit.displayString(first.second)}", "Latest: ${WeightUnit.displayString(last.second)}")
            )
        }

        private fun bodyFat(): DashboardCardContent {
            if (!healthConnected) return notConnected()
            val latest = latestBodyFat ?: return unavailable("No body fat reading")
            return ready(String.format(Locale.US, "%.1f%%", latest.first), listOf("Latest · ${shortDate(latest.second)}", "Health Connect"))
        }

        private val measurements by lazy {
            runCatching { DatabaseManager.measurementEntriesCached() }.getOrDefault(emptyList()).sortedBy { it.date.time }
        }

        private fun history(part: BodyPart): List<Pair<Long, Double>> = measurements.mapNotNull { entry ->
            entry.measurement(part)?.let { entry.date.time to it.unit.convert(it.value, MeasurementUnit.INCHES) }
        }

        private fun lengthString(inches: Double): String {
            val unit = MeasurementUnit.defaultUnit
            val text = String.format(Locale.US, "%.1f", MeasurementUnit.INCHES.convert(inches, unit)).removeSuffix(".0")
            return "$text ${unit.label}"
        }

        /** Change vs. the previous valid measurement of the same region — no seven-day window (BM-MC-004/008). */
        private fun delta(history: List<Pair<Long, Double>>): String? {
            if (history.size < 2) return null
            val d = history[history.lastIndex].second - history[history.lastIndex - 1].second
            val unit = MeasurementUnit.defaultUnit
            val sign = when {
                d > 0.01 -> "+"
                d < -0.01 -> "−"
                else -> ""
            }
            return "$sign${String.format(Locale.US, "%.1f", MeasurementUnit.INCHES.convert(abs(d), unit))} ${unit.label}"
        }

        private fun measurement(part: BodyPart): DashboardCardContent {
            val h = history(part)
            val latest = h.lastOrNull() ?: return unavailable("No measurement logged", DashboardCardAction.LOG_MEASUREMENTS)
            val lines = mutableListOf("Latest · ${shortDate(latest.first)}")
            delta(h)?.let { lines += "$it vs. previous" }
            return ready(lengthString(latest.second), lines)
        }

        private fun bodyMeasurements(): DashboardCardContent {
            fun cell(label: String, h: List<Pair<Long, Double>>): DashboardCardContent.Cell {
                val latest = h.lastOrNull() ?: return DashboardCardContent.Cell("—", label)
                return DashboardCardContent.Cell(lengthString(latest.second), label, listOfNotNull(delta(h), shortDate(latest.first)).joinToString(" · "))
            }
            return ready(null).copy(
                cells = listOf(cell("Waist", history(BodyPart.WAIST)), cell("Hips", history(BodyPart.HIPS))),
                action = DashboardCardAction.LOG_MEASUREMENTS
            )
        }

        private fun bodyMetrics(): DashboardCardContent {
            val weight = weights.lastOrNull()
            val waist = history(BodyPart.WAIST).lastOrNull()
            val hips = history(BodyPart.HIPS).lastOrNull()
            return ready(null).copy(cells = listOf(
                DashboardCardContent.Cell(weight?.let { WeightUnit.displayString(it.second) } ?: "—", "Weight", weight?.let { shortDate(it.first) }),
                DashboardCardContent.Cell(latestBodyFat?.let { String.format(Locale.US, "%.1f%%", it.first) } ?: "—", "Body Fat", latestBodyFat?.let { shortDate(it.second) }),
                DashboardCardContent.Cell(waist?.let { lengthString(it.second) } ?: "—", "Waist", waist?.let { shortDate(it.first) }),
                DashboardCardContent.Cell(hips?.let { lengthString(it.second) } ?: "—", "Hips", hips?.let { shortDate(it.first) })
            ))
        }

        // MARK: Goals & Habits

        private val goals by lazy { runCatching { DatabaseManager.goalsCached() }.getOrDefault(emptyList()) }

        private fun activeGoals(): DashboardCardContent {
            val active = goals.filter { it.status == GoalStatus.Active }
            if (active.isEmpty()) return unavailable("No active goals", DashboardCardAction.SET_GOAL)
            val pinned = active.count { it.isPinned }
            return ready("${active.size}", listOf(if (pinned == 1) "1 goal pinned to Home" else "$pinned goals pinned to Home"))
        }

        private fun goalsCompleted(): DashboardCardContent {
            val completed = goals.filter { it.status == GoalStatus.Completed }
            val recent = completed.maxByOrNull { it.completedDate ?: Long.MIN_VALUE }
            val lines = if (recent == null) listOf("None completed yet")
            else listOfNotNull("Most recent: ${recent.title}", recent.completedDate?.let { shortDate(it) })
            return ready("${completed.size}", lines)
        }

        private fun habitCompletion(): DashboardCardContent {
            val rows = habitRows ?: emptyList()
            if (rows.isEmpty()) {
                val hasHabits = runCatching { GoalStore.habits(null).isNotEmpty() }.getOrDefault(false)
                return unavailable("No habits scheduled", if (hasHabits) null else DashboardCardAction.CREATE_HABIT)
            }
            val done = rows.count { it.second }
            val left = rows.size - done
            val line = when (left) {
                0 -> "All done today"
                1 -> "1 habit remaining"
                else -> "$left habits remaining"
            }
            return ready("$done/${rows.size}", listOf(line)).copy(ring = DashboardCardContent.Ring(done, rows.size))
        }
    }

    private val WEEK_METRICS = setOf(
        ProgressMetric.TOTAL_WORKOUTS, ProgressMetric.TOTAL_TIME, ProgressMetric.TRAINING_VOLUME,
        ProgressMetric.TOTAL_SETS, ProgressMetric.TOTAL_REPS, ProgressMetric.PERSONAL_RECORDS
    )
}
