package com.fitnesslink.fit.ui.goals

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CalendarToday
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.fitnesslink.fit.goals.GoalStore
import com.fitnesslink.fit.goals.HabitReminderScheduler
import com.fitnesslink.fit.goals.LinkedHabitRow
import com.fitnesslink.fit.goals.ManagedHabitRow
import com.fitnesslink.fit.goals.SupportingHabitStore
import com.fitnesslink.fit.goals.TodayHabits
import com.fitnesslink.fit.model.Goal
import com.fitnesslink.fit.model.GoalDay
import com.fitnesslink.fit.model.HabitDraft
import com.fitnesslink.fit.model.HabitIdentity
import com.fitnesslink.fit.model.HabitSchedule
import com.fitnesslink.fit.ui.navigation.AppRoute
import com.fitnesslink.fit.ui.theme.FLPrimary
import com.fitnesslink.fit.ui.theme.FLTheme
import com.fitnesslink.fit.viewmodel.SupportingHabitPicker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.format.DateTimeFormatter
import java.util.Locale

// Goals PRD 2.0 screens (contract §7.6–§7.8): Manage Habits for one goal,
// All Habits (Home → Today's Habits → See All) and Manage (all habits).

/** Bumps whenever the goal store changes or the screen resumes. */
@Composable
private fun rememberGoalStoreTick(): Int {
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { GoalStore.ensureRegistered(); GoalStore.changes.collect { tick++ } }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_RESUME) tick++ }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    return tick
}

@Composable
private fun HabitsTopBar(title: String, onBack: () -> Unit, action: @Composable (() -> Unit)? = null) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)) {
        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.clickable(onClick = onBack).padding(6.dp))
        Text(title, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
            color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.weight(1f).padding(horizontal = 8.dp))
        action?.invoke()
    }
}

// MARK: - Manage Habits (one goal, §7.6)

private sealed class ManageMode {
    object List : ManageMode()
    object Add : ManageMode()
    data class Configure(val index: Int) : ManageMode()
    data class Schedule(val draft: HabitDraft) : ManageMode()
    data class Reminders(val draft: HabitDraft) : ManageMode()
}

@Composable
fun ManageHabitsScreen(goalId: String, openAdd: Boolean, onBack: () -> Unit, onNavigate: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    val tick = rememberGoalStoreTick()
    var goal by remember { mutableStateOf<Goal?>(null) }
    var rows by remember { mutableStateOf<List<LinkedHabitRow>>(emptyList()) }
    var loaded by remember { mutableStateOf(false) }
    var mode by remember { mutableStateOf<ManageMode>(ManageMode.List) }
    var addOpened by rememberSaveable { mutableStateOf(false) }
    var confirmRemove by remember { mutableStateOf<LinkedHabitRow?>(null) }
    var picker by remember { mutableStateOf(SupportingHabitPicker()) }
    var saving by remember { mutableStateOf(false) }

    LaunchedEffect(goalId, tick) {
        val (g, r) = withContext(Dispatchers.IO) { GoalStore.goal(goalId) to SupportingHabitStore.rowsForGoal(goalId) }
        goal = g
        rows = r
        loaded = true
    }

    fun startAdd() {
        val current = goal ?: return
        picker = SupportingHabitPicker(current.goalType, rows.mapTo(HashSet()) { HabitIdentity.normalizedTitle(it.habit.title) })
        mode = ManageMode.Add
    }
    LaunchedEffect(loaded, goal) {
        if (loaded && openAdd && !addOpened && goal != null) { addOpened = true; startAdd() }
    }

    BackHandler(enabled = mode != ManageMode.List) {
        mode = when (val m = mode) {
            is ManageMode.Configure -> if (m.index == 0) ManageMode.Add else ManageMode.Configure(m.index - 1)
            else -> ManageMode.List
        }
    }

    val current = goal
    Column(Modifier.fillMaxSize().background(FLTheme.colors.background).imePadding()) {
        when (val m = mode) {
            ManageMode.List -> {
                HabitsTopBar("Manage Habits", onBack) {
                    if (current != null) {
                        Icon(Icons.Filled.Add, contentDescription = "Add Supporting Habit", tint = FLPrimary,
                            modifier = Modifier.clickable { startAdd() }.padding(6.dp))
                    }
                }
                if (current == null) {
                    if (loaded) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text("This goal is no longer available.", color = goalSecondaryText())
                    }
                    return@Column
                }
                Column(verticalArrangement = Arrangement.spacedBy(14.dp),
                    modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 12.dp)) {
                    ManageGoalHeader(current, rows.size)
                    if (rows.isEmpty() && loaded) {
                        GoalCard {
                            Text("No supporting habits yet.", fontSize = 15.sp, color = goalSecondaryText())
                            GoalSmallButton("Add Supporting Habit") { startAdd() }
                        }
                    }
                    rows.forEach { row ->
                        ManagedLinkCard(
                            row = row,
                            onSchedule = { mode = ManageMode.Schedule(HabitDraft.fromLink(row.link, row.habit)) },
                            onReminders = { mode = ManageMode.Reminders(HabitDraft.fromLink(row.link, row.habit)) },
                            onShowOnHome = { on -> scope.launch { SupportingHabitStore.updateLink(current.id, row.link.copy(showOnHome = on)) } },
                            onRemove = { confirmRemove = row },
                            onOpen = { onNavigate(AppRoute.HabitDetail.createRoute(row.habit.id)) }
                        )
                    }
                    if (rows.isNotEmpty()) {
                        GoalNote("Removing a habit will unlink it from your ${current.title} goal and delete its settings for this goal only. " +
                            "Your habit history is preserved, and other goals keep the habit.")
                    }
                    Spacer(Modifier.height(12.dp))
                }
            }
            ManageMode.Add -> {
                HabitsTopBar("Add Supporting Habits", { mode = ManageMode.List })
                Column(verticalArrangement = Arrangement.spacedBy(14.dp),
                    modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 12.dp)) {
                    Text("Choose habits that complement your goal and help you stay consistent.", fontSize = 14.sp, color = goalSecondaryText())
                    SupportingHabitSelection(picker, current?.title)
                }
                GoalPrimaryButton("Continue", enabled = picker.drafts.isNotEmpty(),
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp)) { mode = ManageMode.Configure(0) }
            }
            is ManageMode.Configure -> {
                val drafts = picker.drafts
                val draft = drafts.getOrNull(m.index)
                HabitsTopBar("Configure Habit ${m.index + 1} of ${drafts.size}", {
                    mode = if (m.index == 0) ManageMode.Add else ManageMode.Configure(m.index - 1)
                })
                if (draft == null) { LaunchedEffect(Unit) { mode = ManageMode.Add }; return@Column }
                var inherited by remember(draft.catalogKey) { mutableStateOf<String?>(null) }
                LaunchedEffect(draft.catalogKey) {
                    inherited = withContext(Dispatchers.IO) { SupportingHabitStore.inheritedTargetText(draft.catalog?.inheritedTarget) }
                }
                Column(verticalArrangement = Arrangement.spacedBy(14.dp),
                    modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 12.dp)) {
                    key(draft.id) { HabitConfigEditor(draft, current?.title, inherited) { picker.update(m.index, it) } }
                }
                val last = m.index == drafts.size - 1
                GoalPrimaryButton(if (last) (if (saving) "Saving…" else "Save Habits") else "Continue",
                    enabled = draft.weekdays.isNotEmpty() && !saving,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp)) {
                    if (!last) { mode = ManageMode.Configure(m.index + 1); return@GoalPrimaryButton }
                    val target = current ?: return@GoalPrimaryButton
                    saving = true
                    scope.launch {
                        try { SupportingHabitStore.addHabits(target.id, picker.drafts.toList()) } finally { saving = false }
                        picker.reset()
                        mode = ManageMode.List
                    }
                }
            }
            is ManageMode.Schedule -> {
                var draft by remember(m) { mutableStateOf(m.draft) }
                HabitsTopBar("Schedule", { mode = ManageMode.List })
                Column(verticalArrangement = Arrangement.spacedBy(14.dp),
                    modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 12.dp)) {
                    Text(draft.title, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    GoalCard(title = "Frequency") { HabitFrequencyEditor(draft.weekdays) { draft = draft.copy(weekdays = it) } }
                    GoalNote("Reminders follow this schedule.")
                }
                GoalPrimaryButton("Save", enabled = draft.weekdays.isNotEmpty(), modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp)) {
                    val target = current ?: return@GoalPrimaryButton
                    val existing = rows.firstOrNull { it.habit.id.equals(draft.id, ignoreCase = true) }?.link
                    scope.launch { SupportingHabitStore.updateLink(target.id, draft.link(draft.id, existing?.addedAt ?: HabitSchedule.isoNow())) }
                    mode = ManageMode.List
                }
            }
            is ManageMode.Reminders -> {
                var draft by remember(m) { mutableStateOf(m.draft) }
                HabitsTopBar("Reminders", { mode = ManageMode.List })
                Column(verticalArrangement = Arrangement.spacedBy(14.dp),
                    modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 12.dp)) {
                    Text(draft.title, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    GoalCard(title = "Reminders (optional)") { HabitRemindersEditor(draft) { draft = it } }
                    GoalNote("Reminders are sent on this habit's scheduled days: ${HabitSchedule.scheduleLabel(draft.weekdays)}.")
                }
                GoalPrimaryButton("Save", modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp)) {
                    val target = current ?: return@GoalPrimaryButton
                    val existing = rows.firstOrNull { it.habit.id.equals(draft.id, ignoreCase = true) }?.link
                    scope.launch { SupportingHabitStore.updateLink(target.id, draft.link(draft.id, existing?.addedAt ?: HabitSchedule.isoNow())) }
                    mode = ManageMode.List
                }
            }
        }
    }

    val removing = confirmRemove
    if (removing != null && current != null) {
        AlertDialog(
            onDismissRequest = { confirmRemove = null },
            title = { Text("Remove “${removing.habit.title}” from This Goal?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("This will remove the habit and its reminders from your ${current.title} goal.")
                    GoalNote("If this habit is linked to other goals, it will remain there with its existing settings. Your habit history will be preserved.")
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmRemove = null
                    scope.launch { SupportingHabitStore.removeLink(current.id, removing.habit.id) }
                }) { Text("Remove from This Goal", color = FLTheme.colors.danger) }
            },
            dismissButton = { TextButton(onClick = { confirmRemove = null }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun ManageGoalHeader(goal: Goal, count: Int) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(goalSurface()).padding(14.dp)
    ) {
        HabitIconTile(goal.subtype?.let { goalSubtypeIcon(it) } ?: goalTypeIcon(goal.goalType), size = 44)
        Column(verticalArrangement = Arrangement.spacedBy(2.dp), modifier = Modifier.weight(1f)) {
            Text(goal.title, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
            Text(if (count == 1) "1 supporting habit" else "$count supporting habits", fontSize = 13.sp, color = goalSecondaryText())
        }
    }
}

@Composable
private fun ManagedLinkCard(
    row: LinkedHabitRow,
    onSchedule: () -> Unit,
    onReminders: () -> Unit,
    onShowOnHome: (Boolean) -> Unit,
    onRemove: () -> Unit,
    onOpen: () -> Unit
) {
    GoalCard {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxWidth().clickable(onClick = onOpen)) {
            HabitIconTile(habitCatalogIcon(row.link.catalogKey, row.habit.habitType), size = 36)
            Column(verticalArrangement = Arrangement.spacedBy(2.dp), modifier = Modifier.weight(1f)) {
                Text(row.habit.title, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
                Text(HabitSchedule.linkSummary(row.link), fontSize = 12.sp, color = goalSecondaryText())
            }
            HabitStreakFlame(row.streak)
        }
        HorizontalDivider()
        ManageValueRow("Schedule", HabitSchedule.scheduleLabel(row.link.days), onSchedule)
        ManageValueRow("Reminders", HabitSchedule.remindersPerDayLabel(row.link.activeTimes.size), onReminders)
        GoalToggle("Show on Home", row.link.showOnHome, onShowOnHome)
        HorizontalDivider()
        Text("Remove from This Goal", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = FLTheme.colors.danger,
            modifier = Modifier.fillMaxWidth().clickable(onClick = onRemove).padding(vertical = 4.dp))
    }
}

@Composable
private fun ManageValueRow(label: String, value: String, onClick: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 4.dp)
            .semantics { contentDescription = "$label, $value" }) {
        Text(label, fontSize = 15.sp, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.weight(1f))
        Text(value, fontSize = 14.sp, color = goalSecondaryText())
        Icon(Icons.Filled.ChevronRight, contentDescription = null, tint = goalSecondaryText(), modifier = Modifier.size(18.dp))
    }
}

// MARK: - All Habits (§7.7)

@Composable
fun AllHabitsScreen(onBack: () -> Unit, onNavigate: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    val tick = rememberGoalStoreTick()
    var today by remember { mutableStateOf(TodayHabits()) }
    var loaded by remember { mutableStateOf(false) }
    LaunchedEffect(tick) {
        today = withContext(Dispatchers.IO) { runCatching { SupportingHabitStore.today() }.getOrDefault(TodayHabits()) }
        loaded = true
    }
    LaunchedEffect(Unit) { HabitReminderScheduler.reschedule() }

    val habits = today.all
    val done = habits.count { it.isCompletedToday }
    Column(Modifier.fillMaxSize().background(FLTheme.colors.background)) {
        HabitsTopBar("Today's Habits", onBack) {
            GoalLinkButton("Manage") { onNavigate(AppRoute.ManageAllHabits.route) }
        }
        Column(verticalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Filled.CalendarToday, contentDescription = null, tint = goalSecondaryText(), modifier = Modifier.size(16.dp))
                Text(GoalDay.today().format(DateTimeFormatter.ofPattern("EEEE, MMMM d", Locale.getDefault())),
                    fontSize = 14.sp, color = goalSecondaryText())
            }
            if (habits.isEmpty()) {
                if (loaded) GoalCard { Text("No habits scheduled today.", fontSize = 15.sp, color = goalSecondaryText()) }
            } else {
                HabitSummaryRing(done, habits.size)
                Text("Your Habits (${habits.size})", fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
                GoalCard {
                    habits.forEachIndexed { i, item ->
                        if (i > 0) HorizontalDivider()
                        SupportingHabitRow(
                            title = item.title,
                            catalogKey = item.catalogKey,
                            habitType = item.habitType,
                            summary = item.anchorBehavior?.takeIf { it.isNotBlank() }
                                ?: item.goalTitle?.let { "Supports $it" } ?: "Not linked to a goal",
                            streak = item.streak.currentCount,
                            scheduledToday = true,
                            completedToday = item.isCompletedToday,
                            autoCompleted = item.isAutoCompleted,
                            onToggle = {
                                scope.launch {
                                    SupportingHabitStore.setCompleted(item.habitId, !item.isCompletedToday)
                                    today = withContext(Dispatchers.IO) { runCatching { SupportingHabitStore.today() }.getOrDefault(today) }
                                }
                            },
                            onTap = { onNavigate(AppRoute.HabitDetail.createRoute(item.habitId)) }
                        )
                    }
                }
            }
            GoalNote("Check off habits as you complete them. Streaks build with daily consistency.")
            Spacer(Modifier.height(12.dp))
        }
    }
}

@Composable
private fun HabitSummaryRing(done: Int, total: Int) {
    val fraction = if (total > 0) done.toFloat() / total else 0f
    GoalCard {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Box(contentAlignment = Alignment.Center, modifier = Modifier.size(72.dp)) {
                CircularProgressIndicator(
                    progress = { fraction },
                    color = FLPrimary,
                    trackColor = FLTheme.colors.textTertiary.copy(alpha = 0.2f),
                    strokeWidth = 7.dp,
                    modifier = Modifier.size(72.dp)
                )
                Text("${Math.round(fraction * 100)}%", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
            }
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("$done of $total habits complete", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
                Text(if (done == total) "Nice work — everything's done today." else "Keep going — every check-in builds your streak.",
                    fontSize = 13.sp, color = goalSecondaryText())
            }
        }
    }
}

// MARK: - Manage (all habits, §7.8)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ManageAllHabitsScreen(onBack: () -> Unit, onNavigate: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    val tick = rememberGoalStoreTick()
    var linked by remember { mutableStateOf<List<ManagedHabitRow>>(emptyList()) }
    var orphans by remember { mutableStateOf<List<ManagedHabitRow>>(emptyList()) }
    var loaded by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf<ManagedHabitRow?>(null) }
    LaunchedEffect(tick) {
        val (l, o) = withContext(Dispatchers.IO) { runCatching { SupportingHabitStore.managedHabits() }.getOrDefault(emptyList<ManagedHabitRow>() to emptyList()) }
        linked = l
        orphans = o
        loaded = true
    }

    Column(Modifier.fillMaxSize().background(FLTheme.colors.background)) {
        HabitsTopBar("Manage Habits", onBack)
        Column(verticalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 12.dp)) {
            if (loaded && linked.isEmpty() && orphans.isEmpty()) {
                GoalCard { Text("No habits yet. Add supporting habits from a goal.", fontSize = 15.sp, color = goalSecondaryText()) }
            }
            if (linked.isNotEmpty()) {
                GoalCard(title = "Your Habits (${linked.size})") {
                    linked.forEachIndexed { i, row ->
                        if (i > 0) HorizontalDivider()
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                            HabitIconTile(habitCatalogIcon(null, row.habit.habitType), size = 36)
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.weight(1f)) {
                                Text(row.habit.title, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.clickable { onNavigate(AppRoute.HabitDetail.createRoute(row.habit.id)) })
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    row.goals.forEachIndexed { gi, goal ->
                                        if (gi > 0) Text("·", fontSize = 13.sp, color = goalSecondaryText())
                                        Text(goal.title, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = FLPrimary,
                                            modifier = Modifier.clickable { onNavigate(AppRoute.ManageHabits.createRoute(goal.id)) })
                                    }
                                }
                            }
                            HabitStreakFlame(row.streak)
                        }
                    }
                }
            }
            if (orphans.isNotEmpty()) {
                GoalCard(title = "Unlinked habits") {
                    Text("Not linked to any goal. History is kept until you remove it.", fontSize = 13.sp, color = goalSecondaryText())
                    orphans.forEach { row ->
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                            HabitIconTile(habitCatalogIcon(null, row.habit.habitType), size = 36)
                            Text(row.habit.title, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.weight(1f))
                            Text("Remove", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = FLTheme.colors.danger,
                                modifier = Modifier.clickable { confirmDelete = row }.padding(6.dp))
                        }
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
        }
    }

    val deleting = confirmDelete
    if (deleting != null) {
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            title = { Text("Remove “${deleting.habit.title}”?") },
            text = { Text("This habit isn't linked to any goal. Removing it deletes the habit and its history. This can't be undone.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = null
                    scope.launch { SupportingHabitStore.deleteOrphan(deleting.habit.id) }
                }) { Text("Remove", color = FLTheme.colors.danger) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = null }) { Text("Cancel") } }
        )
    }
}
