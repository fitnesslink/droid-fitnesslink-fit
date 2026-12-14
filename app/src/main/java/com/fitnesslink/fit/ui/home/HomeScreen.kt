package com.fitnesslink.fit.ui.home

import com.fitnesslink.fit.ui.theme.FLTheme
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.viewmodel.compose.viewModel
import com.fitnesslink.fit.home.DashboardCardAction
import com.fitnesslink.fit.home.HomeDashboardStore
import com.fitnesslink.fit.ui.components.HeaderView
import com.fitnesslink.fit.ui.navigation.AppRoute
import com.fitnesslink.fit.ui.navigation.AppRouter
import com.fitnesslink.fit.goals.HabitReminderScheduler
import com.fitnesslink.fit.ui.programs.MyProgramHomeCard
import com.fitnesslink.fit.ui.session.ResumeSessionBanner
import com.fitnesslink.fit.ui.theme.FLPrimary
import com.fitnesslink.fit.viewmodel.HomeViewModel
import com.fitnesslink.fit.viewmodel.WeeklyWorkoutGoalPrefs
import com.fitnesslink.fit.onboarding.HomeRecommendationsStore
import com.fitnesslink.fit.persistence.DatabaseManager
import com.fitnesslink.fit.programs.UserProgramStore
import java.util.Calendar

/**
 * Home tab (port of iOS `HomeView`). Section order matches iOS: date strip,
 * Today's Workout, My Program card, quick actions, Continue Where You Left
 * Off, goal cards, Today's Habits + daily footer, customizable dashboard.
 *
 * Navigation: the two original callbacks are kept for `AppNavigation.kt`;
 * every other destination goes through [onNavigate] (a Navigation-Compose
 * route string), which defaults to `AppRouter.push` so the screen works
 * before the integrator wires a dedicated callback.
 */
@Composable
fun HomeScreen(
    onNavigateToNotifications: () -> Unit = {},
    onNavigateToWorkout: (String) -> Unit = {},
    onNavigate: (String) -> Unit = { AppRouter.push(it) }
) {
    val viewModel: HomeViewModel = viewModel()
    val context = LocalContext.current
    var showWeeklyGoalEditor by remember { mutableStateOf(false) }

    // `onAppear` runs on every (re)entry into composition — first load, tab
    // re-selection, pop back from a pushed screen — so Home always re-reads
    // the local DB and re-centres on today.
    LaunchedEffect(Unit) {
        WeeklyWorkoutGoalPrefs.initialize(context)
        HomeDashboardStore.initialize(context)
        viewModel.onAppear()
        HomeDashboardStore.refresh()
    }
    // Onboarding PRD v1.1 §25: first-run "Recommended for You".
    val recs = HomeRecommendationsStore
    LaunchedEffect(Unit) {
        recs.loadCache(context)
        recs.refresh(context)
    }
    // True when training is on the books — an active program or any workout
    // scheduled from today on. Only evaluated while the first-run section is live.
    fun hasPlannedTraining(): Boolean {
        if (UserProgramStore.active() != null || viewModel.todayWorkouts.isNotEmpty()) return true
        val startOfToday = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        return runCatching { DatabaseManager.calendarContent() }.getOrDefault(emptyList())
            .any { it.workoutId.isNotEmpty() && (it.scheduledDate ?: 0L) >= startOfToday }
    }
    val firstRunActive = recs.isFirstRunActive
    val plannedTraining = firstRunActive && hasPlannedTraining()
    // §25.5: starting a program or scheduling a workout (anywhere) ends the
    // first-run section and restores Today's Workout.
    LaunchedEffect(firstRunActive, plannedTraining) {
        if (firstRunActive && plannedTraining) recs.endFirstRun("Graduated")
    }
    val showsRecommendations = firstRunActive && viewModel.isSelectedDateToday && !plannedTraining
    // App returning to the foreground (also covers the day rolling over).
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.selectToday()
                viewModel.hydrateFromCache()
                // Goals PRD 2.0 §6.2: rebuild the rolling habit-reminder window on foreground.
                HabitReminderScheduler.reschedule()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(FLTheme.colors.background)
    ) {
        HeaderView(onNotificationsTap = onNavigateToNotifications)

        Column(
            verticalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(top = 10.dp, bottom = 24.dp)
        ) {
            DateScrollView(
                items = viewModel.dateItems,
                scrollTo = viewModel.scrollToDay,
                recenter = viewModel.recenterToken,
                onSelect = viewModel::selectDay
            )

            // Onboarding PRD v1.1 §25.2: for first-run users the recommendations
            // take Today's Workout's slot (today only); the rest of Home is unchanged.
            if (showsRecommendations) {
                HomeRecommendationsSection(onNavigate = onNavigate)
            } else {
                TodayWorkoutView(
                    workouts = viewModel.todayWorkouts,
                    title = viewModel.workoutSectionTitle,
                    isRestDay = viewModel.isProgramRestDay,
                    tomorrowWorkout = viewModel.tomorrowWorkout,
                    onNavigate = onNavigate
                )
            }

            // Programs agent: renders nothing when no program is active.
            MyProgramHomeCard(
                onViewAll = { onNavigate("myProgram") },
                onViewProgress = { onNavigate("programProgress") },
                onOpenWorkout = { workoutId -> onNavigateToWorkout(workoutId) }
            )

            HomeQuickActionsView(onNavigate = onNavigate, onSetGoal = { onNavigate("goalCreation") })

            // Session agent: "Continue Where You Left Off" (renders nothing without in-progress sessions).
            ResumeSessionBanner(onResume = { entry -> onNavigate(entry.resumeRoute) })

            // My Goals (Goals PRD 2.0 HOME-GOAL-01): every pinned Active / Paused goal.
            MyGoalsSection(onCreate = { onNavigate("goalCreation") }, onNavigate = onNavigate)

            if (viewModel.todayHabits.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(horizontal = 20.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Text(text = "Today's Habits", fontSize = 18.sp, fontWeight = FontWeight.Bold)
                        Spacer(modifier = Modifier.weight(1f))
                        Text(
                            text = "See All",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            color = FLPrimary,
                            // HOME-HAB-02: See All opens All Habits, not the goals list.
                            modifier = Modifier.clickable { onNavigate(AppRoute.AllHabits.route) }
                        )
                    }
                    viewModel.todayHabits.forEach { habit ->
                        HabitCard(
                            habit = habit,
                            onComplete = { viewModel.completeHabit(habit.habitId) },
                            onTap = { onNavigate("habitDetail/${habit.habitId}") },
                            onUncomplete = if (habit.isAutoCompleted) null else ({ viewModel.uncompleteHabit(habit.habitId) })
                        )
                    }
                    DailySummaryFooter(progress = viewModel.dailyProgress)
                }
            }

            // Home Dashboard PRD v1.0: customizable cards beneath Today's Habits (HD-AR-001).
            HomeDashboardView(
                revision = viewModel.dashboardRevision,
                onNavigate = onNavigate,
                onAction = { action ->
                    // Quick actions (§16.2 F) — separate from card navigation (HD-BR-015).
                    when (action) {
                        DashboardCardAction.SET_WEEKLY_GOAL -> showWeeklyGoalEditor = true
                        DashboardCardAction.SET_CALORIE_GOAL -> onNavigate("nutritionGoalSettings")
                        DashboardCardAction.CONNECT_HEALTH -> onNavigate(AppRoute.ConnectedApps.route)
                        DashboardCardAction.LOG_WEIGHT -> onNavigate(AppRoute.WeightLog.route)
                        DashboardCardAction.LOG_MEASUREMENTS -> onNavigate(AppRoute.MeasurementsLog.route)
                        DashboardCardAction.SET_GOAL, DashboardCardAction.CREATE_HABIT -> onNavigate(AppRoute.GoalCreation.route)
                    }
                }
            )
            Spacer(modifier = Modifier.height(4.dp))
        }
    }

    if (showWeeklyGoalEditor) {
        WeeklyGoalSheet(
            current = viewModel.weeklyWorkoutGoal ?: 5,
            onSave = { goal ->
                viewModel.setWeeklyWorkoutGoal(goal)
                showWeeklyGoalEditor = false
            },
            onCancel = { showWeeklyGoalEditor = false }
        )
    }
}
