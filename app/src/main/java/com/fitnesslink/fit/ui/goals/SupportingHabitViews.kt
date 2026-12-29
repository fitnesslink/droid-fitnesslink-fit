package com.fitnesslink.fit.ui.goals

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.DirectionsWalk
import androidx.compose.material.icons.automirrored.filled.EventNote
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Coffee
import androidx.compose.material.icons.filled.Eco
import androidx.compose.material.icons.filled.EditCalendar
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.EggAlt
import androidx.compose.material.icons.filled.FitnessCenter
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.Hotel
import androidx.compose.material.icons.filled.LocalDrink
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material.icons.filled.PhonelinkOff
import androidx.compose.material.icons.filled.Restaurant
import androidx.compose.material.icons.filled.SelfImprovement
import androidx.compose.material.icons.filled.Spa
import androidx.compose.material.icons.filled.WaterDrop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fitnesslink.fit.model.HabitCatalog
import com.fitnesslink.fit.model.HabitDraft
import com.fitnesslink.fit.model.HabitReminderTime
import com.fitnesslink.fit.model.HabitSchedule
import com.fitnesslink.fit.model.HabitType
import com.fitnesslink.fit.model.ReminderTimePreset
import com.fitnesslink.fit.model.WeekdayPreset
import com.fitnesslink.fit.push.rememberPushPermissionRequester
import com.fitnesslink.fit.ui.theme.FLPrimary
import com.fitnesslink.fit.ui.theme.FLTheme
import com.fitnesslink.fit.ui.theme.OrangeTheme
import com.fitnesslink.fit.viewmodel.SupportingHabitPicker
import java.time.LocalTime

// Goals PRD 2.0 supporting-habit views (contract §6–§7), shared by the
// setup flow, goal detail, Manage Habits and All Habits.

/** Material glyph for a catalog `iconKey` (iOS uses the entry's SF Symbol). */
fun habitCatalogIcon(catalogKey: String?, fallback: HabitType = HabitType.ActionBased): ImageVector =
    when (HabitCatalog.entry(catalogKey)?.iconKey) {
        "Restaurant" -> Icons.Filled.Restaurant
        "WaterDrop" -> Icons.Filled.WaterDrop
        "DirectionsWalk" -> Icons.AutoMirrored.Filled.DirectionsWalk
        "FitnessCenter" -> Icons.Filled.FitnessCenter
        "Bedtime" -> Icons.Filled.Bedtime
        "Spa" -> Icons.Filled.Spa
        "EggAlt" -> Icons.Filled.EggAlt
        "LocalFireDepartment" -> Icons.Filled.LocalFireDepartment
        "SelfImprovement" -> Icons.Filled.SelfImprovement
        "Hotel" -> Icons.Filled.Hotel
        "PhonelinkOff" -> Icons.Filled.PhonelinkOff
        "Coffee" -> Icons.Filled.Coffee
        "Eco" -> Icons.Filled.Eco
        "EventNote" -> Icons.AutoMirrored.Filled.EventNote
        "LocalDrink" -> Icons.Filled.LocalDrink
        "EditCalendar" -> Icons.Filled.EditCalendar
        "EditNote" -> Icons.Filled.EditNote
        else -> habitTypeIcon(fallback)
    }

/** Rounded tinted icon tile used on every supporting-habit row. */
@Composable
fun HabitIconTile(icon: ImageVector, size: Int = 40) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier.size(size.dp).clip(RoundedCornerShape(10.dp)).background(FLPrimary.copy(alpha = 0.12f))
    ) { Icon(icon, contentDescription = null, tint = FLPrimary, modifier = Modifier.size((size / 2).dp)) }
}

/** Check circle that toggles completion. [locked] rows (auto-completed) show done but don't respond. */
@Composable
fun HabitCheckCircle(done: Boolean, title: String, locked: Boolean = false, onToggle: () -> Unit) {
    val description = if (done) "Mark $title not done" else "Mark $title done"
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(30.dp)
            .clip(CircleShape)
            .background(if (done) FLPrimary else Color.Transparent)
            .border(2.dp, if (done) FLPrimary else FLTheme.colors.textTertiary.copy(alpha = 0.6f), CircleShape)
            .clickable(enabled = !(done && locked), onClick = onToggle)
            .semantics { contentDescription = description }
    ) {
        if (done) Icon(Icons.Filled.Check, contentDescription = null, tint = FLTheme.colors.onBrand, modifier = Modifier.size(16.dp))
    }
}

/** Flame + day count; nothing when the streak is zero. */
@Composable
fun HabitStreakFlame(days: Int) {
    if (days <= 0) return
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp),
        modifier = Modifier.semantics { contentDescription = HabitSchedule.streakLabel(days) }) {
        Icon(Icons.Filled.LocalFireDepartment, contentDescription = null, tint = OrangeTheme, modifier = Modifier.size(16.dp))
        Text("$days", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
    }
}

// MARK: - Selection (§7.1)

/** "Your goal: <title>" card. */
@Composable
fun SupportingGoalCard(label: String, goalTitle: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(goalSurface()).padding(14.dp)
    ) {
        HabitIconTile(Icons.Filled.Flag, size = 36)
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(label, fontSize = 12.sp, color = goalSecondaryText())
            Text(goalTitle, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
        }
    }
}

/**
 * Catalog rows + inline custom habit (HAB-01). Nothing pre-selected; zero
 * selections is fine. Used by setup and Manage Habits' add flow.
 */
@Composable
fun SupportingHabitSelection(picker: SupportingHabitPicker, goalTitle: String?, showGoalCard: Boolean = true) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (showGoalCard && !goalTitle.isNullOrBlank()) SupportingGoalCard("Your goal:", goalTitle)
        picker.options.forEach { entry ->
            GoalOptionCard(
                icon = habitCatalogIcon(entry.key),
                title = entry.title,
                subtitle = entry.description,
                isSelected = picker.isSelected(entry),
                onClick = { picker.toggle(entry) }
            )
        }
        picker.customDrafts.forEach { draft ->
            GoalOptionCard(
                icon = habitCatalogIcon(null),
                title = draft.title,
                subtitle = draft.description.ifBlank { "Custom habit" },
                isSelected = true,
                badge = "CUSTOM",
                onClick = { picker.remove(draft) }
            )
        }
        if (picker.isAddingCustom) {
            GoalCard {
                OutlinedTextField(
                    value = picker.customName,
                    onValueChange = { picker.customName = it.take(HabitCatalog.CUSTOM_NAME_MAX) },
                    singleLine = true,
                    label = { Text("Habit name") },
                    supportingText = { Text("${picker.customName.trim().length}/${HabitCatalog.CUSTOM_NAME_MAX}") },
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = picker.customDescription,
                    onValueChange = { picker.customDescription = it },
                    singleLine = true,
                    label = { Text("Description (optional)") },
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    GoalSmallButton("Add Habit") { picker.addCustom() }
                    GoalLinkButton("Cancel") {
                        picker.isAddingCustom = false
                        picker.customName = ""
                        picker.customDescription = ""
                    }
                }
            }
        } else {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(goalSurface())
                    .clickable { picker.isAddingCustom = true }
                    .padding(14.dp)
            ) {
                Icon(Icons.Filled.Add, contentDescription = null, tint = FLPrimary, modifier = Modifier.size(20.dp))
                Text("Create a custom habit", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = FLPrimary)
            }
        }
        GoalNote("You can set specific schedules and additional reminders for each habit on the next step.")
    }
}

// MARK: - Configure (§7.2, HAB-02 / HAB-03)

/** Header + frequency + reminders + home toggle for one habit draft. */
@Composable
fun HabitConfigEditor(draft: HabitDraft, goalTitle: String?, inheritedTarget: String?, onChange: (HabitDraft) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            HabitIconTile(habitCatalogIcon(draft.catalogKey), size = 48)
            Column(verticalArrangement = Arrangement.spacedBy(2.dp), modifier = Modifier.weight(1f)) {
                Text(draft.title, fontSize = 18.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
                if (draft.description.isNotBlank()) Text(draft.description, fontSize = 13.sp, color = goalSecondaryText())
            }
        }
        if (!goalTitle.isNullOrBlank()) SupportingGoalCard("Supports your goal:", goalTitle)
        if (inheritedTarget != null) {
            Text(
                inheritedTarget,
                fontSize = 14.sp, fontWeight = FontWeight.Medium, color = FLPrimary,
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(FLPrimary.copy(alpha = 0.1f)).padding(12.dp)
            )
        }
        GoalCard(title = "Frequency") {
            HabitFrequencyEditor(draft.weekdays) { onChange(draft.copy(weekdays = it)) }
        }
        GoalCard(title = "Reminders (optional)") {
            HabitRemindersEditor(draft, onChange)
        }
        GoalCard {
            GoalToggle("Show on Home", draft.showOnHome, { onChange(draft.copy(showOnHome = it)) },
                subtitle = "Show this habit in Today's Habits on Home.")
        }
    }
}

/**
 * Daily | Mon – Fri | Weekends | Custom chips; Custom expands an inline
 * weekday row. [weekdays] may be empty mid-edit (callers block saving).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HabitFrequencyEditor(weekdays: List<Int>, onChange: (List<Int>) -> Unit) {
    var custom by rememberSaveable { mutableStateOf(weekdays.isNotEmpty() && HabitSchedule.presetFor(weekdays) == WeekdayPreset.CUSTOM) }
    val selected = if (custom || weekdays.isEmpty()) WeekdayPreset.CUSTOM else HabitSchedule.presetFor(weekdays)
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            WeekdayPreset.entries.forEach { preset ->
                GoalChip(preset.label, selected = preset == selected) {
                    custom = preset == WeekdayPreset.CUSTOM
                    if (preset != WeekdayPreset.CUSTOM) onChange(HabitSchedule.habitWeekdays(preset, emptyList()))
                }
            }
        }
        if (selected == WeekdayPreset.CUSTOM) {
            WeekdayPicker(weekdays) { day ->
                onChange(if (day in weekdays) weekdays - day else (weekdays + day).sorted())
            }
            if (weekdays.isEmpty()) GoalNote("Choose at least one day.")
        }
    }
}

/** Remind me, time chips (≤ 6), Stop reminders when completed (HAB-03). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HabitRemindersEditor(draft: HabitDraft, onChange: (HabitDraft) -> Unit) {
    val requestPermission = rememberPushPermissionRequester()
    val times = HabitSchedule.normalizeTimes(draft.reminderTimes)
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        GoalToggle("Remind me", draft.remindersEnabled, { on ->
            val next = if (on && times.isEmpty()) listOf(ReminderTimePreset.MORNING.time) else times
            onChange(draft.copy(remindersEnabled = on, reminderTimes = next))
            if (on) requestPermission()
        })
        if (draft.remindersEnabled) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                times.forEachIndexed { index, time ->
                    ReminderTimeChip(
                        time = time,
                        onChange = { new -> onChange(draft.copy(reminderTimes = HabitSchedule.normalizeTimes(times.toMutableList().also { it[index] = new }))) },
                        onRemove = { onChange(draft.copy(reminderTimes = times.filterIndexed { i, _ -> i != index })) }
                    )
                }
            }
            if (times.size < HabitSchedule.MAX_REMINDER_TIMES) {
                GoalLinkButton("+ Add Time (up to ${HabitSchedule.MAX_REMINDER_TIMES})") {
                    onChange(draft.copy(reminderTimes = HabitSchedule.normalizeTimes(times + nextReminderTime(times))))
                }
            }
            GoalToggle("Stop reminders when completed", draft.stopRemindersAfterCompletion,
                { onChange(draft.copy(stopRemindersAfterCompletion = it)) })
        }
    }
}

/** First unused preset (Morning, Midday, Evening), else an hour after the latest time. */
internal fun nextReminderTime(times: List<HabitReminderTime>): HabitReminderTime {
    ReminderTimePreset.entries.firstOrNull { it.time !in times }?.let { return it.time }
    var candidate = HabitReminderTime(((times.maxOrNull()?.hour ?: 8) + 1) % 24, 0)
    while (candidate in times) candidate = HabitReminderTime((candidate.hour + 1) % 24, 0)
    return candidate
}

/** "Morning 9:00 AM ×" — tap the chip to change the time. */
@Composable
private fun ReminderTimeChip(time: HabitReminderTime, onChange: (HabitReminderTime) -> Unit, onRemove: () -> Unit) {
    var editing by remember { mutableStateOf(false) }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier
            .clip(CircleShape)
            .background(FLPrimary.copy(alpha = 0.12f))
            .padding(start = 12.dp, end = 6.dp, top = 6.dp, bottom = 6.dp)
    ) {
        Text(
            "${ReminderTimePreset.label(time)} ${HabitSchedule.formatTime(time)}",
            fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = FLPrimary,
            modifier = Modifier.clickable { editing = true }
        )
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.size(24.dp).clip(CircleShape).clickable(onClick = onRemove)
                .semantics { contentDescription = "Remove ${HabitSchedule.formatTime(time)}" }
        ) { Icon(Icons.Filled.Close, contentDescription = null, tint = FLPrimary, modifier = Modifier.size(14.dp)) }
    }
    if (editing) {
        TimeDialog(LocalTime.of(time.hour, time.minute), onDismiss = { editing = false }) {
            onChange(HabitReminderTime(it.hour, it.minute))
            editing = false
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TimeDialog(initial: LocalTime, onDismiss: () -> Unit, onConfirm: (LocalTime) -> Unit) {
    val state = rememberTimePickerState(initialHour = initial.hour, initialMinute = initial.minute)
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = { onConfirm(LocalTime.of(state.hour, state.minute)) }) { Text("OK") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
        text = { TimePicker(state = state) }
    )
}

// MARK: - Primary goal reminder schedule (GOAL-REM-01, §6.1)

/**
 * Schedule chips + inline custom weekdays + one time row + caption, shown
 * under the goal's "Remind me" toggle in setup and Edit Goal.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun GoalReminderScheduleEditor(
    preset: WeekdayPreset,
    customDays: List<Int>,
    time: LocalTime,
    onPreset: (WeekdayPreset) -> Unit,
    onToggleDay: (Int) -> Unit,
    onTime: (LocalTime) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Schedule", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = goalSecondaryText())
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            WeekdayPreset.entries.forEach { p -> GoalChip(p.label, selected = p == preset) { onPreset(p) } }
        }
        if (preset == WeekdayPreset.CUSTOM) {
            WeekdayPicker(customDays, onToggleDay)
            if (customDays.isEmpty()) GoalNote("Choose at least one day.")
        }
        GoalTimeRow("Time", time, onTime)
        val weekdays = HabitSchedule.goalReminderWeekdays(preset, customDays)
        if (preset != WeekdayPreset.CUSTOM || customDays.isNotEmpty()) {
            Text(HabitSchedule.reminderCaption(weekdays, time.hour, time.minute), fontSize = 13.sp, color = goalSecondaryText())
        }
    }
}

// MARK: - Rows (§7.5)

/** Goal detail / Manage row: icon, title, "<schedule> · <N reminders>", flame, check or "Not scheduled today". */
@Composable
fun SupportingHabitRow(
    title: String,
    catalogKey: String?,
    habitType: HabitType,
    summary: String,
    streak: Int,
    scheduledToday: Boolean,
    completedToday: Boolean,
    autoCompleted: Boolean,
    onToggle: () -> Unit,
    onTap: () -> Unit
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(onClick = onTap).padding(vertical = 6.dp)
    ) {
        HabitIconTile(habitCatalogIcon(catalogKey, habitType), size = 36)
        Column(verticalArrangement = Arrangement.spacedBy(2.dp), modifier = Modifier.weight(1f)) {
            Text(title, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
            Text(summary, fontSize = 12.sp, color = goalSecondaryText())
        }
        HabitStreakFlame(streak)
        if (scheduledToday) {
            HabitCheckCircle(completedToday, title, locked = autoCompleted, onToggle = onToggle)
        } else {
            Text("Not scheduled today", fontSize = 11.sp, color = goalSecondaryText())
        }
    }
}

/** Checked bullet line for static summaries (Review, confirmation). */
@Composable
fun HabitBullet(text: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Top) {
        Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = FLPrimary, modifier = Modifier.size(16.dp).padding(top = 1.dp))
        Text(text, fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurface)
    }
}
