package com.fitnesslink.fit.goals

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.fitnesslink.fit.MainActivity
import com.fitnesslink.fit.R
import com.fitnesslink.fit.model.GoalDay
import com.fitnesslink.fit.persistence.DatabaseManager
import com.fitnesslink.fit.persistence.habitLogsBetween
import com.fitnesslink.fit.push.PushNotificationManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Duration
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit

/**
 * Supporting-habit reminders (Goals PRD 2.0 HAB-03, contract §6.2): a
 * rolling 7-day window of one-time WorkManager jobs, rebuilt from scratch
 * on every call — remove every pending `habit-reminder` job, then enqueue
 * one per (habit, fire time) from [HabitReminderPlanner]. Nothing is
 * scheduled without notification permission. Re-run on app foreground and
 * after any check / uncheck, link edit, goal status change or delete
 * (`GoalStore` calls [reschedule]). Android schedules the whole window
 * (iOS caps at the 40 soonest for its 64-request limit).
 */
object HabitReminderScheduler {
    private const val TAG = "HabitReminders"
    internal const val WORK_TAG = "habit-reminder"
    internal const val KEY_HABIT_ID = "habitId"
    internal const val KEY_FIRE_AT = "fireAt"
    /** Deep link the notification opens: Home → Today's Habits → All Habits. */
    const val DEEP_LINK = "habits"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex = Mutex()
    @Volatile private var appContext: Context? = null

    fun attach(context: Context) {
        if (appContext == null) appContext = context.applicationContext
    }

    /** Fire-and-forget rebuild of the window; serialized so overlapping calls don't interleave. */
    fun reschedule() {
        val ctx = appContext ?: return
        scope.launch { mutex.withLock { runCatching { rescheduleNow(ctx) }.onFailure { Log.w(TAG, "reschedule failed: ${it.message}") } } }
    }

    private fun rescheduleNow(ctx: Context) {
        val manager = runCatching { WorkManager.getInstance(ctx) }.getOrNull() ?: return
        manager.cancelAllWorkByTag(WORK_TAG)
        if (!PushNotificationManager.isPermissionGranted(ctx)) return
        val now = LocalDateTime.now()
        val plan = plan(now)
        val zone = ZoneId.systemDefault()
        for (reminder in plan) {
            val delay = Duration.between(now.atZone(zone), reminder.fireAt.atZone(zone)).toMillis().coerceAtLeast(0)
            val request = OneTimeWorkRequestBuilder<HabitReminderWorker>()
                .setInitialDelay(delay, TimeUnit.MILLISECONDS)
                .setInputData(workDataOf(KEY_HABIT_ID to reminder.habitId, KEY_FIRE_AT to reminder.fireAt.format(FIRE_FORMAT)))
                .addTag(WORK_TAG)
                .build()
            runCatching {
                manager.enqueueUniqueWork(uniqueName(reminder.habitId, reminder.fireAt), ExistingWorkPolicy.REPLACE, request)
            }.onFailure { Log.w(TAG, "enqueue failed: ${it.message}") }
        }
    }

    /** The planner over the local cache (also used by the worker to re-check at fire time). */
    internal fun plan(now: LocalDateTime): List<PlannedHabitReminder> {
        val habits = GoalStore.habits(null).filter { it.isActive }
        val index = HabitAssociationIndex(GoalStore.goals(), habits)
        val today = GoalDay.today()
        val completed = runCatching {
            DatabaseManager.habitLogsBetween(GoalDay.startOfDayMillis(today), GoalDay.startOfDayMillis(today.plusDays(1))).keys
        }.getOrDefault(emptySet())
        return HabitReminderPlanner.plan(now, habits, index, completed)
    }

    private fun uniqueName(habitId: String, fireAt: LocalDateTime) = "$WORK_TAG-$habitId-${fireAt.format(FIRE_FORMAT)}"

    internal val FIRE_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm")
}

/**
 * Posts one habit reminder. Re-plans at fire time so a habit completed,
 * unlinked, paused or edited since scheduling stays quiet.
 */
class HabitReminderWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val habitId = inputData.getString(HabitReminderScheduler.KEY_HABIT_ID) ?: return Result.success()
        val fireAt = inputData.getString(HabitReminderScheduler.KEY_FIRE_AT)
            ?.let { runCatching { LocalDateTime.parse(it, HabitReminderScheduler.FIRE_FORMAT) }.getOrNull() } ?: return Result.success()
        val ctx = applicationContext
        HabitReminderScheduler.attach(ctx)
        if (!PushNotificationManager.isPermissionGranted(ctx)) return Result.success()
        val reminder = runCatching { HabitReminderScheduler.plan(fireAt.minusMinutes(1)) }.getOrDefault(emptyList())
            .firstOrNull { it.habitId == habitId && it.fireAt == fireAt } ?: return Result.success()
        val requestCode = "$habitId-${reminder.fireAt}".hashCode()
        val tap = Intent(ctx, MainActivity::class.java).apply {
            action = Intent.ACTION_VIEW
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(PushNotificationManager.EXTRA_DEEP_LINK, HabitReminderScheduler.DEEP_LINK)
        }
        val pending = PendingIntent.getActivity(ctx, requestCode, tap, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val notification = NotificationCompat.Builder(ctx, PushNotificationManager.CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_fitnesslink)
            .setContentTitle(reminder.title)
            .setContentText(reminder.body)
            .setAutoCancel(true)
            .setContentIntent(pending)
            .build()
        try {
            NotificationManagerCompat.from(ctx).notify(requestCode, notification)
        } catch (_: SecurityException) { /* permission revoked since scheduling */ }
        return Result.success()
    }
}
