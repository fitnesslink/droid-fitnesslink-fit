package com.fitnesslink.fit.goals

import android.util.Log
import com.fitnesslink.fit.auth.AuthManager
import com.fitnesslink.fit.model.Achievement
import com.fitnesslink.fit.model.Goal
import com.fitnesslink.fit.model.GoalEntry
import com.fitnesslink.fit.model.GoalStatus
import com.fitnesslink.fit.model.GoalTargetChange
import com.fitnesslink.fit.network.dto.CreateGoalEntryRequest
import com.fitnesslink.fit.persistence.deleteGoalEntryRow
import com.fitnesslink.fit.persistence.goalEntriesFor
import com.fitnesslink.fit.persistence.insertGoalEntry
import com.fitnesslink.fit.persistence.replaceGoalEntries
import com.fitnesslink.fit.persistence.setGoalPinnedLocal
import com.fitnesslink.fit.persistence.upsertGoalFull
import com.fitnesslink.fit.model.Habit
import com.fitnesslink.fit.model.HabitLog
import com.fitnesslink.fit.model.Milestone
import com.fitnesslink.fit.model.ProgramDates
import com.fitnesslink.fit.model.Streak
import com.fitnesslink.fit.model.CompletionType
import com.fitnesslink.fit.model.GoalDay
import com.fitnesslink.fit.model.HabitSchedule
import com.fitnesslink.fit.network.ApiClient
import com.fitnesslink.fit.network.ApiError
import com.fitnesslink.fit.network.NetworkMonitor
import com.fitnesslink.fit.network.dto.AchievementDefinition
import com.fitnesslink.fit.network.dto.GoalProgressRequest
import com.fitnesslink.fit.persistence.DatabaseManager
import com.fitnesslink.fit.persistence.cancelPendingEntries
import com.fitnesslink.fit.persistence.deleteGoalLocal
import com.fitnesslink.fit.persistence.deleteHabitCascade
import com.fitnesslink.fit.persistence.deleteHabitLogsBetween
import com.fitnesslink.fit.persistence.ensureGoalsSchema
import com.fitnesslink.fit.persistence.firstHabitLogAt
import com.fitnesslink.fit.persistence.goalById
import com.fitnesslink.fit.persistence.goalsCached
import com.fitnesslink.fit.persistence.habitById
import com.fitnesslink.fit.persistence.habitLogOn
import com.fitnesslink.fit.persistence.habitLogsBetween
import com.fitnesslink.fit.persistence.habitLogsFor
import com.fitnesslink.fit.persistence.habitsCached
import com.fitnesslink.fit.persistence.milestonesForGoal
import com.fitnesslink.fit.persistence.pendingEntityIds
import com.fitnesslink.fit.persistence.replaceMilestones
import com.fitnesslink.fit.persistence.streakFull
import com.fitnesslink.fit.persistence.upsertHabitFull
import com.fitnesslink.fit.persistence.upsertMilestone
import com.fitnesslink.fit.persistence.upsertStreakFull
import com.fitnesslink.fit.sync.SyncDomain
import com.fitnesslink.fit.sync.SyncManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import retrofit2.HttpException
import java.time.LocalDate
import java.util.Locale
import java.util.UUID

/**
 * Goals / habits / habit-log pipeline — port of the iOS write paths spread
 * across `GoalCreationViewModel.save`, `GoalDetailViewModel.deleteGoal`,
 * `HomeViewModel.completeHabit` and the `SyncManager.drainGoals` /
 * `drainHabits` / `drainHabitLogs` drains.
 *
 * Every mutation is local row first (so screens redraw at once) → durable
 * `sync_queue` row → inline attempt. 2xx or a final 4xx marks the queue row
 * synced; offline / 5xx leaves it for the registered drain. Reads come from
 * the SQLite cache so the goal list renders offline; [refresh] pushes queued
 * writes before pulling so a stale `GET /goals` can't clobber a just-saved
 * goal (the race iOS fixed in `GoalListViewModel.refreshFromServer`).
 *
 * Home keeps its own `HomeDao` readers; everything it reads (`goals`,
 * `habits`, `habit_logs`, `streaks`) is what this store writes.
 */
object GoalStore {
    private const val TAG = "GoalStore"

    private const val ACTION_CREATE = "create"
    private const val ACTION_UPDATE = "update"
    private const val ACTION_DELETE = "delete"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _changes = MutableSharedFlow<Unit>(extraBufferCapacity = 16)
    /** Fires after any local goal / habit / log / streak change — screens re-read the cache. */
    val changes: SharedFlow<Unit> = _changes.asSharedFlow()

    @Volatile private var registered = false

    private val gson get() = ApiClient.gson

    private val userId: String
        get() = runCatching { AuthManager.currentUser.value?.id?.toString() }.getOrNull() ?: ""

    /** Register the three drains once per process and make sure the Wave 4 columns exist. Safe to call repeatedly. */
    fun ensureRegistered() {
        if (registered) return
        registered = true
        runCatching { DatabaseManager.ensureGoalsSchema() }
        // GOAL_ENTRIES drains right after GOALS in SyncManager.drainOrder (iOS
        // drainGoals → drainGoalEntries), so an entry never precedes its goal.
        SyncManager.registerDrain(SyncDomain.GOALS) { drainGoals() }
        SyncManager.registerDrain(SyncDomain.GOAL_ENTRIES) { drainGoalEntries() }
        SyncManager.registerDrain(SyncDomain.HABITS) { drainHabits() }
        SyncManager.registerDrain(SyncDomain.HABIT_LOGS) { drainHabitLogs() }
    }

    // MARK: - Reads (cache)

    fun goals(): List<Goal> = runCatching { DatabaseManager.goalsCached() }.getOrDefault(emptyList())

    fun goal(id: String): Goal? = runCatching { DatabaseManager.goalById(id) }.getOrNull()

    /** Habits linked to [goalId], or every habit when null. */
    fun habits(goalId: String?): List<Habit> = runCatching { DatabaseManager.habitsCached(goalId) }.getOrDefault(emptyList())

    fun habit(id: String): Habit? = runCatching { DatabaseManager.habitById(id) }.getOrNull()

    fun streak(habitId: String): Streak? = runCatching { DatabaseManager.streakFull(habitId) }.getOrNull()

    fun milestones(goalId: String): List<Milestone> = runCatching { DatabaseManager.milestonesForGoal(goalId) }.getOrDefault(emptyList())

    fun habitLogs(habitId: String, sinceMillis: Long? = null, limit: Int = 50): List<HabitLog> =
        runCatching { DatabaseManager.habitLogsFor(habitId, sinceMillis, limit) }.getOrDefault(emptyList())

    /** Local-day starts with at least one log, back to [sinceMillis]. */
    fun completedDays(habitId: String, sinceMillis: Long): Set<Long> =
        runCatching { DatabaseManager.habitLogDates(habitId, sinceMillis) }.getOrDefault(emptySet())

    fun isCompletedToday(habitId: String): Boolean =
        runCatching { DatabaseManager.habitLogOn(habitId) }.getOrNull() != null

    /** The habit's first tracked day: its `createdAt`, or the earliest log when that is older. */
    fun trackedFrom(habit: Habit): Long {
        val firstLog = runCatching { DatabaseManager.firstHabitLogAt(habit.id) }.getOrNull()
        return if (firstLog != null && firstLog < habit.createdAt) firstLog else habit.createdAt
    }

    // MARK: - Refresh

    /**
     * Drain queued goal / habit / log writes, then pull `GET /goals` and
     * `GET /habits/me` into the cache. Rows with a pending local mutation are
     * left alone; cached goals the server no longer has (and that aren't
     * pending) are removed — their habits stay (Goals PRD 2.0 §1.5: they
     * become orphans, never silently purged). Habit logs since 120 days ago
     * are restored from `GET /habits/logs` (404 until the backend deploys).
     */
    suspend fun refresh() {
        ensureRegistered()
        if (!NetworkMonitor.isConnected.value) return
        runCatching { SyncManager.drain(SyncDomain.GOALS) }
        runCatching { SyncManager.drain(SyncDomain.GOAL_ENTRIES) }
        runCatching { SyncManager.drain(SyncDomain.HABITS) }
        runCatching { SyncManager.drain(SyncDomain.HABIT_LOGS) }

        val remoteGoals = runCatching { ApiClient.goalApi.list() }
            .onFailure { Log.i(TAG, "goal list failed — using cache (${it.javaClass.simpleName})") }
            .getOrNull()
        if (remoteGoals != null) {
            withContext(Dispatchers.IO) {
                val pending = DatabaseManager.pendingEntityIds(SyncDomain.GOALS.wireName)
                val remoteIds = remoteGoals.mapTo(HashSet()) { it.id.lowercase(Locale.US) }
                remoteGoals.forEach { goal ->
                    if (goal.id.lowercase(Locale.US) !in pending) runCatching { DatabaseManager.upsertGoalFull(goal.normalized()) }
                }
                DatabaseManager.goalsCached()
                    .filter { it.id.lowercase(Locale.US) !in remoteIds && it.id.lowercase(Locale.US) !in pending }
                    .forEach { stale ->
                        runCatching { DatabaseManager.deleteGoalLocal(stale.id) }
                        GoalReminderScheduler.cancel(stale.id)
                    }
                goals().forEach { GoalReminderScheduler.sync(it) }
            }
        }

        runCatching { ApiClient.goalApi.entries() }.onSuccess { remote ->
            withContext(Dispatchers.IO) { runCatching { DatabaseManager.replaceGoalEntries(remote) } }
        }

        runCatching { ApiClient.goalApi.getMyHabits() }.onSuccess { remote ->
            withContext(Dispatchers.IO) {
                val pending = DatabaseManager.pendingEntityIds(SyncDomain.HABITS.wireName)
                remote.forEach { habit ->
                    if (habit.id.lowercase(Locale.US) !in pending) runCatching { DatabaseManager.upsertHabitFull(habit.normalized()) }
                }
            }
        }
        restoreHabitLogs()
        notifyChanged()
        HabitReminderScheduler.reschedule()
    }

    /**
     * `GET /habits/logs?since=` → local logs, one per habit per day: a day
     * that already has a local log, or whose un-check DELETE is still queued,
     * is left alone. Failures (404 before the backend deploys) are ignored.
     */
    private suspend fun restoreHabitLogs() {
        val since = GoalDay.today().minusDays(LOG_RESTORE_DAYS)
        val remote = runCatching { ApiClient.goalApi.habitLogs(GoalDay.key(since)) }.getOrNull() ?: return
        withContext(Dispatchers.IO) {
            val pendingDeletes = runCatching { DatabaseManager.pendingSyncEntries(SyncDomain.HABIT_LOGS.wireName) }.getOrDefault(emptyList())
                .filter { it.action == ACTION_DELETE }.mapTo(HashSet()) { it.entityId.lowercase(Locale.US) }
            val existing = runCatching {
                DatabaseManager.habitLogsBetween(GoalDay.startOfDayMillis(since), Long.MAX_VALUE)
            }.getOrDefault(emptyMap())
            val haveDays = existing.flatMapTo(HashSet()) { (habitId, logs) ->
                logs.map { HabitSchedule.idempotencyKey(habitId, GoalDay.localDate(it.completedAt)) }
            }
            for (log in remote) {
                val habitId = log.habitId.lowercase(Locale.US)
                if (habitId.isEmpty()) continue
                val key = HabitSchedule.idempotencyKey(habitId, GoalDay.localDate(log.completedAt))
                if (key in haveDays || key in pendingDeletes) continue
                haveDays.add(key)
                runCatching { DatabaseManager.insertHabitLog(log.copy(id = log.id.lowercase(Locale.US), habitId = habitId)) }
            }
        }
    }

    /** iOS `GoalDetailViewModel.refreshFromServer`: goal, its habits, milestones and each habit's streak. */
    suspend fun refreshGoalDetail(goalId: String) {
        ensureRegistered()
        if (!NetworkMonitor.isConnected.value) return
        val pendingGoals = DatabaseManager.pendingEntityIds(SyncDomain.GOALS.wireName)
        if (goalId.lowercase(Locale.US) !in pendingGoals) {
            runCatching { ApiClient.goalApi.get(goalId) }.onSuccess { goal ->
                withContext(Dispatchers.IO) { runCatching { DatabaseManager.upsertGoalFull(goal.normalized()) } }
            }
        }
        val habits = runCatching { ApiClient.goalApi.getHabitsForGoal(goalId) }.getOrNull()
        if (habits != null) {
            withContext(Dispatchers.IO) {
                val pending = DatabaseManager.pendingEntityIds(SyncDomain.HABITS.wireName)
                habits.forEach { if (it.id.lowercase(Locale.US) !in pending) runCatching { DatabaseManager.upsertHabitFull(it.normalized()) } }
            }
        }
        runCatching { ApiClient.goalApi.getMilestones(goalId) }.onSuccess { list ->
            withContext(Dispatchers.IO) { runCatching { DatabaseManager.replaceMilestones(goalId, list.map { it.copy(id = it.id.lowercase(Locale.US)) }) } }
        }
        for (habit in habits ?: habits(goalId)) refreshStreak(habit.id)
        notifyChanged()
    }

    /** iOS `HabitDetailViewModel.refreshFromServer`: the habit and its streak. */
    suspend fun refreshHabitDetail(habitId: String) {
        ensureRegistered()
        if (!NetworkMonitor.isConnected.value) return
        runCatching { ApiClient.goalApi.getMyHabits() }.onSuccess { remote ->
            remote.firstOrNull { it.id.equals(habitId, ignoreCase = true) }?.let { habit ->
                val pending = DatabaseManager.pendingEntityIds(SyncDomain.HABITS.wireName)
                if (habit.id.lowercase(Locale.US) !in pending) {
                    withContext(Dispatchers.IO) { runCatching { DatabaseManager.upsertHabitFull(habit.normalized()) } }
                }
            }
        }
        refreshStreak(habitId)
        notifyChanged()
    }

    private suspend fun refreshStreak(habitId: String) {
        // A completion logged offline hasn't reached the server yet; its local streak is ahead of the server's.
        val pendingLogs = runCatching { DatabaseManager.pendingSyncEntries(SyncDomain.HABIT_LOGS.wireName) }.getOrDefault(emptyList())
        val hasPendingLog = pendingLogs.any { entry ->
            SyncManager.decodePayload<HabitLog>(entry.payload)?.habitId?.equals(habitId, ignoreCase = true) == true
        }
        if (hasPendingLog) return
        runCatching { ApiClient.goalApi.getStreak(habitId) }.onSuccess { streak ->
            val keyed = streak.copy(
                id = streak.id.ifBlank { UUID.randomUUID().toString() }.lowercase(Locale.US),
                habitId = streak.habitId.ifBlank { habitId }.lowercase(Locale.US),
                userId = streak.userId.ifBlank { userId }
            )
            withContext(Dispatchers.IO) { runCatching { DatabaseManager.upsertStreakFull(keyed) } }
        }
    }

    // MARK: - Create

    /**
     * iOS `GoalCreationViewModel.save`: lowercase ids so the local row matches
     * the Guid the server echoes back, stamp each new habit with the goal id,
     * write + queue everything synchronously, then send without waiting.
     * Habit ids are kept (they're client-minted once per draft and already
     * referenced by the goal's `supportingHabits` links).
     *
     * `CreateGoalRequest` has no `currentValue`, so a non-zero starting value
     * is sent as a follow-up `PUT /goals/{id}/progress` (same queue row).
     */
    suspend fun create(goal: Goal, habits: List<Habit> = emptyList()) {
        ensureRegistered()
        val now = System.currentTimeMillis()
        val uid = userId
        val stored = goal.copy(
            id = goal.id.lowercase(Locale.US),
            userId = goal.userId.ifBlank { uid },
            startDate = goal.startDate,
            createdAt = now,
            updatedAt = now,
            trajectoryStatus = GoalMath.deriveTrajectory(goal, now)
        )
        val storedHabits = habits.mapIndexed { index, habit ->
            habit.copy(
                id = habit.id.ifBlank { UUID.randomUUID().toString() }.lowercase(Locale.US),
                goalId = stored.id,
                userId = habit.userId.ifBlank { uid },
                sortOrder = if (habit.sortOrder == 0) index else habit.sortOrder,
                createdAt = now,
                updatedAt = now
            )
        }
        withContext(Dispatchers.IO) {
            DatabaseManager.upsertGoalFull(stored)
            if (stored.isPinned) DatabaseManager.setGoalPinnedLocal(stored.id, true)
            storedHabits.forEach { DatabaseManager.upsertHabitFull(it) }
        }
        notifyChanged()
        GoalReminderScheduler.sync(stored)
        commit(SyncDomain.GOALS, ACTION_CREATE, stored.id, gson.toJson(stored)) { sendGoalCreate(stored) }
        storedHabits.forEach { habit ->
            commit(SyncDomain.HABITS, ACTION_CREATE, habit.id, gson.toJson(habit)) { ApiClient.goalApi.createHabit(habit) }
        }
        HabitReminderScheduler.reschedule()
    }

    /**
     * New supporting-habit rows (Manage Habits' add flow). Ids are the
     * drafts' client-minted ids, so a retried save upserts the same rows and
     * `POST /habits` is idempotent on the id server-side.
     */
    suspend fun createHabits(habits: List<Habit>) {
        if (habits.isEmpty()) return
        ensureRegistered()
        val now = System.currentTimeMillis()
        val uid = userId
        val stored = habits.map {
            it.copy(id = it.id.lowercase(Locale.US), goalId = it.goalId?.lowercase(Locale.US), userId = it.userId.ifBlank { uid },
                createdAt = now, updatedAt = now)
        }
        withContext(Dispatchers.IO) { stored.forEach { DatabaseManager.upsertHabitFull(it) } }
        notifyChanged()
        stored.forEach { habit ->
            commit(SyncDomain.HABITS, ACTION_CREATE, habit.id, gson.toJson(habit)) { ApiClient.goalApi.createHabit(habit) }
        }
    }

    /**
     * Removes an unlinked habit (Manage → Unlinked habits): the row, its
     * logs and streak locally, then `DELETE /habits/{id}` (which deletes its
     * logs server-side). Only offered for orphans — linked habits are
     * removed from a goal instead.
     */
    suspend fun deleteHabit(habitId: String) {
        ensureRegistered()
        val id = habitId.lowercase(Locale.US)
        val habit = habit(id)
        withContext(Dispatchers.IO) {
            DatabaseManager.deleteHabitCascade(id)
            DatabaseManager.cancelPendingEntries(SyncDomain.HABITS.wireName, id)
        }
        notifyChanged()
        HabitReminderScheduler.reschedule()
        commit(SyncDomain.HABITS, ACTION_DELETE, id, habit?.let { gson.toJson(it) } ?: "") { ApiClient.goalApi.deleteHabit(id) }
    }

    private suspend fun sendGoalCreate(goal: Goal) {
        ApiClient.goalApi.create(goal)
        if (goal.currentValue > 0) {
            runCatching { ApiClient.goalApi.updateProgress(goal.id, GoalProgressRequest(goal.currentValue)) }
                .onFailure { Log.w(TAG, "initial progress for ${goal.id} failed: ${it.message}") }
        }
    }

    // MARK: - Update

    /**
     * Saves an edited goal: local row first, then queued `PUT /goals/{id}`.
     * A target change against [previous] is recorded in the config's target
     * history so earlier configurations stay distinguishable (iOS `GoalStore.update`).
     */
    suspend fun update(goal: Goal, previous: Goal? = null) {
        ensureRegistered()
        var stored = goal.copy(id = goal.id.lowercase(Locale.US), updatedAt = System.currentTimeMillis())
        val old = previous?.targetValue
        if (old != null && old != stored.targetValue) {
            val settings = stored.settings
            val change = GoalTargetChange(old, com.fitnesslink.fit.model.FitnessContent.formatIsoDate(System.currentTimeMillis()))
            stored = stored.withSettings(settings.copy(targetHistory = (settings.targetHistory ?: emptyList()) + change))
        }
        withContext(Dispatchers.IO) { DatabaseManager.upsertGoalFull(stored) }
        notifyChanged()
        GoalReminderScheduler.sync(stored)
        // Links, statuses and titles all feed the habit reminder window.
        HabitReminderScheduler.reschedule()
        val payload = stored
        commit(SyncDomain.GOALS, ACTION_UPDATE, payload.id, gson.toJson(payload)) { ApiClient.goalApi.update(payload.id, payload) }
    }

    /** Pause / resume / complete / archive. */
    suspend fun setStatus(goal: Goal, status: GoalStatus) {
        val updated = goal.copy(status = status, completedDate = if (status == GoalStatus.Completed) System.currentTimeMillis() else goal.completedDate)
        update(updated)
    }

    /**
     * Goals PRD 2.0 HOME-GOAL-01: any number of goals can be pinned; pinning
     * never unpins another goal and unpinning never deletes. (Servers older
     * than the 2.0 backend still unpin siblings on PUT — the next refresh
     * reflects that until it deploys.)
     */
    suspend fun setPinned(goal: Goal, pinned: Boolean) {
        ensureRegistered()
        withContext(Dispatchers.IO) { DatabaseManager.setGoalPinnedLocal(goal.id, pinned) }
        val updated = (goal(goal.id) ?: goal).copy(id = goal.id.lowercase(Locale.US), isPinned = pinned, updatedAt = System.currentTimeMillis())
        withContext(Dispatchers.IO) { DatabaseManager.upsertGoalFull(updated) }
        notifyChanged()
        commit(SyncDomain.GOALS, ACTION_UPDATE, updated.id, gson.toJson(updated)) { ApiClient.goalApi.update(updated.id, updated) }
    }

    /** Every pinned goal Home's My Goals shows (Active or Paused), newest first. */
    fun pinnedGoals(): List<Goal> = goals().filter { it.isPinned && (it.status == GoalStatus.Active || it.status == GoalStatus.Paused) }

    /** Any pinned goal (setup defaults "Pin to My Goals" on when there is none). */
    fun pinnedGoal(): Goal? = goals().firstOrNull { it.isPinned && it.status != GoalStatus.Archived }

    // MARK: - Entries (Goals PRD check-ins)

    fun goalEntries(goalId: String): List<GoalEntry> = runCatching { DatabaseManager.goalEntriesFor(goalId) }.getOrDefault(emptyList())

    suspend fun addEntry(entry: GoalEntry) {
        ensureRegistered()
        val stored = entry.copy(id = entry.id.lowercase(Locale.US), goalId = entry.goalId.lowercase(Locale.US))
        withContext(Dispatchers.IO) { DatabaseManager.insertGoalEntry(stored) }
        notifyChanged()
        commit(SyncDomain.GOAL_ENTRIES, ACTION_CREATE, stored.id, gson.toJson(stored)) {
            ApiClient.goalApi.createEntry(stored.goalId, CreateGoalEntryRequest.from(stored))
        }
    }

    /** Corrects a mistaken check-in; progress recomputes from what remains. */
    suspend fun deleteEntry(entry: GoalEntry) {
        ensureRegistered()
        val id = entry.id.lowercase(Locale.US)
        withContext(Dispatchers.IO) { DatabaseManager.deleteGoalEntryRow(id) }
        notifyChanged()
        // A create that never left the device needs no DELETE.
        val pendingCreate = runCatching { DatabaseManager.pendingSyncEntries(SyncDomain.GOAL_ENTRIES.wireName) }.getOrDefault(emptyList())
            .firstOrNull { it.action == ACTION_CREATE && it.entityId.equals(id, ignoreCase = true) }
        if (pendingCreate != null) {
            DatabaseManager.markSyncEntrySynced(pendingCreate.id)
            return
        }
        commit(SyncDomain.GOAL_ENTRIES, ACTION_DELETE, id, gson.toJson(entry.copy(id = id))) { ApiClient.goalApi.deleteEntry(id) }
    }

    /** Local-first `PUT /goals/{id}/progress` (also keeps the cached ring current). */
    suspend fun updateProgress(goalId: String, currentValue: Double) {
        val goal = goal(goalId) ?: return
        update(goal.copy(currentValue = currentValue))
    }

    // MARK: - Delete

    /**
     * Deletes the goal only (Goals PRD 2.0 §1.5). Its habits lose this
     * goal's link; any habit left with no link becomes an orphan with its
     * history intact (Manage → Unlinked habits). Habit reminders are
     * rescheduled so an orphan stops reminding.
     */
    suspend fun delete(goalId: String) {
        ensureRegistered()
        val id = goalId.lowercase(Locale.US)
        val goal = goal(id)
        withContext(Dispatchers.IO) { DatabaseManager.deleteGoalLocal(id) }
        notifyChanged()
        DatabaseManager.cancelPendingEntries(SyncDomain.GOALS.wireName, id)
        GoalReminderScheduler.cancel(id)
        HabitReminderScheduler.reschedule()
        commit(SyncDomain.GOALS, ACTION_DELETE, id, goal?.let { gson.toJson(it) } ?: "") { ApiClient.goalApi.delete(id) }
    }

    // MARK: - Habit logs

    /** The local log recorded for [habitId] on [day], or null. */
    fun habitLog(habitId: String, day: LocalDate = GoalDay.today()): HabitLog? =
        runCatching { DatabaseManager.habitLogOn(habitId, GoalDay.startOfDayMillis(day)) }.getOrNull()

    /**
     * One completion record per habit per local day (contract §1.3).
     * [completed] true inserts a log keyed `"<habitId>:<yyyy-MM-dd>"` — a
     * no-op when that day already has one — and queues
     * `POST /habits/{id}/log` (the server de-dupes on the key). false deletes
     * the day's local logs, drops a not-yet-sent POST, and queues
     * `DELETE /habits/{id}/logs/{day}` (404 before the backend deploys is
     * treated as done). Streaks are computed from logs, so nothing else is
     * written. Returns whether the habit is now completed that day.
     */
    suspend fun logHabit(
        habitId: String,
        completed: Boolean,
        type: CompletionType = CompletionType.Manual,
        day: LocalDate = GoalDay.today()
    ): Boolean {
        ensureRegistered()
        val id = habitId.lowercase(Locale.US)
        val key = HabitSchedule.idempotencyKey(id, day)
        val start = GoalDay.startOfDayMillis(day)
        val end = GoalDay.startOfDayMillis(day.plusDays(1))
        if (completed) {
            if (habitLog(id, day) != null) return true
            val now = System.currentTimeMillis()
            val stamp = if (now in start until end) now else start + 12 * 3_600_000L
            val log = HabitLog(
                id = UUID.randomUUID().toString().lowercase(Locale.US), habitId = id, userId = userId,
                completedAt = stamp, completionType = type, idempotencyKey = key, deviceSource = "Android"
            )
            withContext(Dispatchers.IO) { DatabaseManager.insertHabitLog(log) }
            notifyChanged()
            HabitReminderScheduler.reschedule()
            commit(SyncDomain.HABIT_LOGS, ACTION_CREATE, log.id, gson.toJson(log)) { ApiClient.goalApi.logHabit(id, log) }
            return true
        }
        val removed = withContext(Dispatchers.IO) {
            val ids = DatabaseManager.deleteHabitLogsBetween(id, start, end)
            ids.forEach { DatabaseManager.cancelPendingEntries(SyncDomain.HABIT_LOGS.wireName, it) }
            ids
        }
        if (removed.isEmpty()) return false
        notifyChanged()
        HabitReminderScheduler.reschedule()
        val payload = gson.toJson(mapOf("habitId" to id, "day" to GoalDay.key(day), "idempotencyKey" to key))
        commit(SyncDomain.HABIT_LOGS, ACTION_DELETE, key, payload) { deleteRemoteLogs(key) }
        return false
    }

    /** `DELETE /habits/{id}/logs/{day}` for a `"<habitId>:<yyyy-MM-dd>"` key; 404 (endpoint not deployed yet) counts as done. */
    private suspend fun deleteRemoteLogs(key: String) {
        val habitId = key.substringBeforeLast(':')
        val day = key.substringAfterLast(':')
        try {
            ApiClient.goalApi.deleteHabitLogs(habitId, day)
        } catch (e: HttpException) {
            if (e.code() != 404) throw e
        } catch (e: ApiError.NotFound) {
            // Not deployed yet — nothing to delete server-side that we can reach.
        }
    }

    // MARK: - Milestones (Android extra — iOS milestones are read-only)

    /** Optimistic create: cached row now, `POST /milestones` when online (no queue domain exists for milestones). */
    suspend fun addMilestone(goalId: String, title: String, targetValue: Double): Milestone {
        val draft = Milestone(id = UUID.randomUUID().toString().lowercase(Locale.US), goalId = goalId.lowercase(Locale.US), title = title.trim(), targetValue = targetValue)
        withContext(Dispatchers.IO) { runCatching { DatabaseManager.upsertMilestone(draft) } }
        notifyChanged()
        if (NetworkMonitor.isConnected.value) {
            scope.launch { runCatching { ApiClient.goalApi.createMilestone(draft) }.onFailure { Log.w(TAG, "milestone create failed: ${it.message}") } }
        }
        return draft
    }

    suspend fun achieveMilestone(goalId: String, milestoneId: String) {
        val now = System.currentTimeMillis()
        withContext(Dispatchers.IO) {
            milestones(goalId).firstOrNull { it.id.equals(milestoneId, true) }?.let { runCatching { DatabaseManager.upsertMilestone(it.copy(achievedAt = now)) } }
        }
        notifyChanged()
        if (NetworkMonitor.isConnected.value) {
            scope.launch { runCatching { ApiClient.goalApi.achieveMilestone(milestoneId) }.onFailure { Log.w(TAG, "milestone achieve failed: ${it.message}") } }
        }
    }

    // MARK: - Achievements

    fun cachedAchievements(): List<Achievement> = runCatching { DatabaseManager.achievements() }.getOrDefault(emptyList())

    /** `GET /achievements/me`, cached into `achievements`; falls back to the cache offline / on failure. */
    suspend fun refreshAchievements(): List<Achievement> {
        if (!NetworkMonitor.isConnected.value) return cachedAchievements()
        return runCatching { ApiClient.goalApi.getMyAchievements() }
            .onSuccess { list -> withContext(Dispatchers.IO) { list.forEach { runCatching { DatabaseManager.insertAchievement(it) } } } }
            .getOrNull() ?: cachedAchievements()
    }

    /** `GET /achievements` definitions (what "Locked" renders); empty offline. */
    suspend fun achievementDefinitions(): List<AchievementDefinition> {
        if (!NetworkMonitor.isConnected.value) return emptyList()
        return runCatching { ApiClient.goalApi.getAchievementDefinitions() }.getOrDefault(emptyList())
    }

    // MARK: - Queue

    /**
     * Enqueue, then try inline. Success or a final 4xx marks the row synced;
     * offline / transient leaves it queued for the drain. Fire-and-forget so
     * the caller's UI returns at once (iOS `Task { … markSyncEntrySynced }`).
     */
    private fun commit(domain: SyncDomain, action: String, entityId: String, payload: String, call: suspend () -> Unit) {
        val queueId = runCatching { DatabaseManager.enqueueSyncEntry(domain.wireName, entityId, action, payload) }.getOrNull() ?: return
        if (!NetworkMonitor.isConnected.value) return
        scope.launch {
            try {
                call()
                DatabaseManager.markSyncEntrySynced(queueId)
            } catch (e: Exception) {
                if (isFinalFailure(e)) {
                    Log.w(TAG, "$action ${domain.wireName} $entityId: final ${e.javaClass.simpleName} — dropping")
                    DatabaseManager.markSyncEntrySynced(queueId)
                } else {
                    Log.i(TAG, "$action ${domain.wireName} $entityId: transient ${e.javaClass.simpleName} — left queued")
                }
            }
        }
    }

    /** iOS semantics: 404 / 403 / other 4xx are final; network, 5xx and 401 are transient. */
    internal fun isFinalFailure(e: Throwable): Boolean = when (e) {
        is HttpException -> e.code() in 400..499 && e.code() != 401
        is ApiError.Forbidden, is ApiError.NotFound -> true
        is ApiError.ServerError -> e.statusCode in 400..499 && e.statusCode != 401
        else -> false
    }

    /** iOS `drainGoals`: every row carries the full `Goal`; delete uses its id. */
    private suspend fun drainGoals() {
        SyncManager.drainQueue(SyncDomain.GOALS) { entry ->
            val goal = SyncManager.decodePayload<Goal>(entry.payload)
            when (entry.action) {
                ACTION_CREATE -> sendGoalCreate(goal ?: throw ApiError.NotFound)
                ACTION_UPDATE -> { val g = goal ?: throw ApiError.NotFound; ApiClient.goalApi.update(g.id, g) }
                ACTION_DELETE -> ApiClient.goalApi.delete(entry.entityId)
                else -> Log.w(TAG, "unknown goals queue action '${entry.action}' — dropping")
            }
        }
    }

    /**
     * iOS `drainGoalEntries`: `POST /goals/{id}/entries` / `DELETE
     * /goals/entries/{id}`. Runs after the goals drain so the parent goal
     * exists server-side; both calls are idempotent (client-minted ids, soft
     * delete → 404 on repeat, which the queue walk treats as final).
     */
    private suspend fun drainGoalEntries() {
        SyncManager.drainQueue(SyncDomain.GOAL_ENTRIES) { entry ->
            val goalEntry = SyncManager.decodePayload<GoalEntry>(entry.payload)
            when (entry.action) {
                ACTION_CREATE -> {
                    val e = goalEntry ?: throw ApiError.NotFound
                    ApiClient.goalApi.createEntry(e.goalId, CreateGoalEntryRequest.from(e))
                }
                ACTION_DELETE -> ApiClient.goalApi.deleteEntry(entry.entityId)
                else -> Log.w(TAG, "unknown goal-entries queue action '${entry.action}' — dropping")
            }
        }
    }

    /** iOS `drainHabits`: walked in created order so a habit never lands before its goal. */
    private suspend fun drainHabits() {
        SyncManager.drainQueue(SyncDomain.HABITS) { entry ->
            val habit = SyncManager.decodePayload<Habit>(entry.payload)
            when (entry.action) {
                ACTION_CREATE -> ApiClient.goalApi.createHabit(habit ?: throw ApiError.NotFound)
                ACTION_UPDATE -> { val h = habit ?: throw ApiError.NotFound; ApiClient.goalApi.updateHabit(h.id, h) }
                ACTION_DELETE -> ApiClient.goalApi.deleteHabit(entry.entityId)
                else -> Log.w(TAG, "unknown habits queue action '${entry.action}' — dropping")
            }
        }
    }

    /**
     * iOS `drainHabitLogs`: the endpoint is per habit, so the habit id comes
     * from the decoded payload. A delete row's entity id is the
     * `"<habitId>:<yyyy-MM-dd>"` key of the day being un-checked.
     */
    private suspend fun drainHabitLogs() {
        SyncManager.drainQueue(SyncDomain.HABIT_LOGS) { entry ->
            if (entry.action == ACTION_DELETE) {
                deleteRemoteLogs(entry.entityId)
                return@drainQueue
            }
            val log = SyncManager.decodePayload<HabitLog>(entry.payload) ?: throw ApiError.NotFound
            val keyed = if (log.idempotencyKey.isNullOrBlank())
                log.copy(idempotencyKey = HabitSchedule.idempotencyKey(log.habitId, GoalDay.localDate(log.completedAt))) else log
            ApiClient.goalApi.logHabit(keyed.habitId, keyed)
        }
    }

    private fun Goal.normalized(): Goal = copy(id = id.lowercase(Locale.US))
    private fun Habit.normalized(): Habit = copy(id = id.lowercase(Locale.US), goalId = goalId?.lowercase(Locale.US))

    private fun notifyChanged() { _changes.tryEmit(Unit) }

    private const val LOG_RESTORE_DAYS = 120L

    /** Local day start helper for screens (keeps `ProgramDates` out of the UI). */
    fun startOfDay(millis: Long): Long = ProgramDates.startOfDay(millis)
}
