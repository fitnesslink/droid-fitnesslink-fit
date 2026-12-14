package com.fitnesslink.fit.home

import android.content.Context
import android.content.SharedPreferences
import com.fitnesslink.fit.model.onboarding.FitnessGoal
import com.fitnesslink.fit.network.ApiClient
import com.fitnesslink.fit.network.ApiService
import com.fitnesslink.fit.onboarding.OnboardingDraftStore
import com.fitnesslink.fit.persistence.DatabaseManager
import com.fitnesslink.fit.persistence.fullSessionRows
import com.fitnesslink.fit.viewmodel.WeeklyWorkoutGoalPrefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.PUT
import java.util.Locale

/** `core/api/v1/home-dashboard/me` (platform `HomeDashboardController`). */
interface HomeDashboardApi {
    @GET("home-dashboard/me")
    suspend fun getMine(): HomeDashboardResponse

    @PUT("home-dashboard/me")
    suspend fun save(@Body body: SaveHomeDashboardRequest): HomeDashboardResponse
}

data class HomeDashboardResponse(val initialized: Boolean = false, val config: DashboardConfig? = null)

data class SaveHomeDashboardRequest(val config: DashboardConfig)

/**
 * The user's saved Home Dashboard (Home Dashboard PRD §14–§15; iOS
 * `HomeDashboardStore`).
 *
 * Account-level: the source of truth is `core/api/v1/home-dashboard/me`
 * (HD-AR-008), so a reinstall or a second device restores the saved cards.
 * A per-user local copy renders Home instantly and offline. The
 * configuration is only ever replaced by an explicit Save Dashboard,
 * first-time setup, or the server.
 *
 * `config == null` means "never configured" — distinct from a saved empty
 * dashboard (no cards), which must stay empty (HD-CU-027).
 */
object HomeDashboardStore {
    private const val PREFS = "home_dashboard"

    private val _config = MutableStateFlow<DashboardConfig?>(null)
    val config: StateFlow<DashboardConfig?> = _config.asStateFlow()

    /** The saved cards in display order (row-major, HD-CU-019). */
    val cards: List<DashboardCardID> get() = _config.value?.cardIDs ?: emptyList()

    @Volatile private var prefs: SharedPreferences? = null
    @Volatile private var appContext: Context? = null
    private var loadedUserId: String? = null
    private var pendingSync = false
    private val mutex = Mutex()

    /** Tests swap this for a fake. */
    @Volatile var api: HomeDashboardApi? = null
    private fun api(): HomeDashboardApi =
        api ?: ApiClient.retrofit(ApiService.CORE).create(HomeDashboardApi::class.java).also { api = it }

    fun initialize(context: Context) {
        if (prefs == null) {
            appContext = context.applicationContext
            prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        }
        restoreLocal()
    }

    // MARK: - Load

    /**
     * Reads the server configuration. A never-configured account gets its
     * first dashboard here: existing users keep the old four cards, new
     * users get goal-based defaults (§15.2, §15.6).
     */
    suspend fun refresh() = mutex.withLock {
        restoreLocal()
        try {
            val remote = api().getMine()
            val server = remote.config
            val local = _config.value
            when {
                remote.initialized && server != null && !pendingSync -> apply(server, pending = false)
                // Saved offline or before the endpoint existed — push it.
                local != null -> runCatching { push(local) }
                else -> {
                    val initial = DashboardConfig.of(initialCards())
                    apply(initial, pending = true)
                    runCatching { push(initial) }
                }
            }
        } catch (e: Exception) {
            // Offline / server error: keep the local copy; never leave Home
            // blank for an account that simply hasn't synced yet.
            if (_config.value == null) apply(DashboardConfig.of(initialCards()), pending = true)
        }
    }

    // MARK: - Save

    /**
     * Explicit Save Dashboard (HD-CU-034). Throws on failure so the editor
     * keeps its draft for a retry (HD-CU-028); the saved state is untouched.
     */
    suspend fun save(cards: List<DashboardCardID>) {
        push(DashboardConfig.of(cards, version = _config.value?.dashboardVersion ?: 1))
    }

    /** Recommended four cards for the user's current confirmed goals (§14.9). */
    suspend fun recommendedDefaults(): List<DashboardCardID> {
        val (primary, secondary) = onboardingGoals()
        return DashboardDefaults.personalized(primary, secondary)
    }

    // MARK: - Private

    private suspend fun push(next: DashboardConfig) {
        val response = api().save(SaveHomeDashboardRequest(next))
        apply(response.config ?: next, pending = false)
    }

    private fun apply(next: DashboardConfig, pending: Boolean) {
        _config.value = next
        pendingSync = pending
        prefs?.edit()?.putString(key(currentUserId), ApiClient.gson.toJson(LocalState(next, pending)))?.apply()
    }

    /** Swap in the signed-in user's cached configuration (account switches). */
    private fun restoreLocal() {
        val userId = currentUserId
        if (userId == loadedUserId) return
        val p = prefs ?: return
        loadedUserId = userId
        val state = p.getString(key(userId), null)?.let {
            runCatching { ApiClient.gson.fromJson(it, LocalState::class.java) }.getOrNull()
        }
        _config.value = state?.config
        pendingSync = state?.pendingSync ?: false
    }

    /**
     * Existing users (any training or food history, or the old weekly-goal
     * tile configured) keep their four upgraded cards; new users get the
     * goal-based recommendation.
     */
    private suspend fun initialCards(): List<DashboardCardID> {
        val hasHistory = withContext(Dispatchers.IO) {
            runCatching { DatabaseManager.fullSessionRows(currentUserId, 0L).isNotEmpty() }.getOrDefault(false) ||
                runCatching { DatabaseManager.allFoodEntries().isNotEmpty() }.getOrDefault(false) ||
                WeeklyWorkoutGoalPrefs.get() != null
        }
        return if (hasHistory) DashboardDefaults.migrated else recommendedDefaults()
    }

    private suspend fun onboardingGoals(): Pair<FitnessGoal?, FitnessGoal?> {
        appContext?.let { context ->
            OnboardingDraftStore.load(context, currentUserId)?.let { return it.answers.primaryGoal to it.answers.secondaryGoal }
        }
        val answers = runCatching { ApiClient.onboardingApi.getMine().answers }.getOrNull() ?: return null to null
        return answers.primaryGoal to answers.secondaryGoal
    }

    private val currentUserId: String get() = runCatching { DatabaseManager.user()?.id }.getOrNull() ?: "local"

    private fun key(userId: String) = "config_${userId.lowercase(Locale.US)}"

    private data class LocalState(val config: DashboardConfig? = null, val pendingSync: Boolean = false)
}
