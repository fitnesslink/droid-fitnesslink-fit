package com.fitnesslink.fit.ui.workout

import com.fitnesslink.fit.ui.theme.FLTheme
import androidx.compose.foundation.Image
import com.fitnesslink.fit.workouts.programming.ProgrammingSummary
import com.fitnesslink.fit.workouts.programming.PhaseCatalog
import com.fitnesslink.fit.workouts.WorkoutInfoText
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.derivedStateOf
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material.icons.filled.TrackChanges
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.AccessibilityNew
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.animation.fadeOut
import androidx.compose.animation.fadeIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.DirectionsRun
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.PersonRemove
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.viewmodel.compose.viewModel
import com.fitnesslink.fit.R
import com.fitnesslink.fit.contributors.ContributorStore
import com.fitnesslink.fit.media.MediaRef
import com.fitnesslink.fit.model.FitnessContent
import com.fitnesslink.fit.model.IntervalMetrics
import com.fitnesslink.fit.model.RestType
import com.fitnesslink.fit.model.TaskRow
import com.fitnesslink.fit.model.TaskSetConfig
import com.fitnesslink.fit.model.WeightUnit
import com.fitnesslink.fit.model.WorkoutPhase
import com.fitnesslink.fit.model.WorkoutTask
import com.fitnesslink.fit.model.api.ProgramContributor
import com.fitnesslink.fit.model.api.ShareableContentKind
import com.fitnesslink.fit.network.ApiClient
import com.fitnesslink.fit.network.NetworkMonitor
import com.fitnesslink.fit.network.dto.toCreateRequest
import com.fitnesslink.fit.persistence.DatabaseManager
import com.fitnesslink.fit.session.SessionMode
import com.fitnesslink.fit.ui.components.BackCircleButton
import com.fitnesslink.fit.ui.components.ExercisesInfoView
import com.fitnesslink.fit.ui.components.FLImageView
import com.fitnesslink.fit.ui.components.LocationInfoView
import com.fitnesslink.fit.ui.components.PendingShareBanner
import com.fitnesslink.fit.ui.components.PrimaryButtonView
import com.fitnesslink.fit.ui.components.SecondaryButtonView
import com.fitnesslink.fit.ui.components.SeparatorView
import com.fitnesslink.fit.ui.components.ShareSheet
import com.fitnesslink.fit.ui.components.SharedBadge
import com.fitnesslink.fit.ui.components.TimeInfoView
import com.fitnesslink.fit.ui.components.TrainingLevelInfoView
import com.fitnesslink.fit.ui.navigation.AppRoute
import com.fitnesslink.fit.ui.navigation.AppRouter
import com.fitnesslink.fit.ui.session.SessionResumeCard
import com.fitnesslink.fit.ui.theme.BlueTheme
import com.fitnesslink.fit.ui.theme.FLPrimary
import com.fitnesslink.fit.ui.theme.OrangeTheme
import com.fitnesslink.fit.ui.theme.PurpleTheme
import com.fitnesslink.fit.viewmodel.WorkoutDetailViewModel
import com.fitnesslink.fit.workouts.WorkoutStore
import com.fitnesslink.fit.workouts.WorkoutStructure
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * Workout detail (iOS `WorkoutDetailView` + `WorkoutActionView`): owner
 * actions (share / edit / delete) for user-authored workouts, Customize
 * (fork-to-edit) for templates and shared-in content, pending-share banner,
 * tags, structure summary, tappable task rows → `MovementInfoSheet`,
 * interval metric grids, coach card, resume card, Start / Add to Calendar.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun WorkoutDetailScreen(
    workoutId: String,
    onBack: () -> Unit,
    onStartPlaylist: (String) -> Unit = {},
    onStartInteractive: (String) -> Unit = {},
    onNavigateToEditor: (String) -> Unit = { AppRouter.push(AppRoute.WorkoutEditor.createRoute(it)) }
) {
    val viewModel: WorkoutDetailViewModel = viewModel()
    val scope = rememberCoroutineScope()
    val workout = viewModel.workout

    var showDatePicker by remember { mutableStateOf(false) }
    var showDeleteAlert by remember { mutableStateOf(false) }
    var showRemoveAlert by remember { mutableStateOf(false) }
    var removeFailed by remember { mutableStateOf(false) }
    var shareResponseFailed by remember { mutableStateOf(false) }
    var selectedTask by remember { mutableStateOf<WorkoutTask?>(null) }
    var showShareSheet by remember { mutableStateOf(false) }
    var showCustomizeConfirm by remember { mutableStateOf(false) }
    var isForking by remember { mutableStateOf(false) }
    var forkErrorMessage by remember { mutableStateOf<String?>(null) }
    var showRestartConfirm by remember { mutableStateOf(false) }
    var showDiscardConfirm by remember { mutableStateOf(false) }

    val scrollState = rememberScrollState()
    val phaseOffsets = remember { mutableMapOf<String, Int>() }

    LaunchedEffect(workoutId) { viewModel.loadData(workoutId) }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, workoutId) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.refreshHasSession(workoutId)
                viewModel.reloadFromCache(workoutId)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    fun startSession(mode: SessionMode?) {
        when (mode) {
            SessionMode.INTERACTIVE -> onStartInteractive(workoutId)
            // A Quick Start session resumes on its canvas, not a player.
            SessionMode.QUICK_START -> AppRouter.push("quickStartCanvas/$workoutId")
            else -> onStartPlaylist(workoutId)
        }
    }

    // MARK: Dialogs

    if (showDatePicker) {
        val datePickerState = rememberDatePickerState(initialSelectedDateMillis = System.currentTimeMillis())
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(onClick = {
                    datePickerState.selectedDateMillis?.let { millis ->
                        val entry = FitnessContent(
                            id = java.util.UUID.randomUUID().toString(),
                            title = workout.name, programId = "", workoutId = workoutId, mealPlanId = "",
                            status = "scheduled", scheduledDate = millis,
                            workoutImageId = workout.imageId?.toString(), workoutThumbnailId = workout.thumbnailId?.toString()
                        )
                        DatabaseManager.insertCalendarContent(entry)
                        scope.launch {
                            if (NetworkMonitor.isConnected.value) {
                                try { ApiClient.calendarApi.create(entry.toCreateRequest()) } catch (_: Exception) {}
                            }
                        }
                    }
                    showDatePicker = false
                }) { Text("Schedule") }
            },
            dismissButton = { TextButton(onClick = { showDatePicker = false }) { Text("Cancel") } }
        ) { DatePicker(state = datePickerState) }
    }

    if (showDeleteAlert) {
        AlertDialog(
            onDismissRequest = { showDeleteAlert = false },
            title = { Text(WorkoutInfoText.deleteTitle(workout.name)) },
            text = { Text("This permanently deletes the workout from your library. Your workout history is kept.") },
            confirmButton = {
                TextButton(onClick = { showDeleteAlert = false; viewModel.deleteWorkout(workoutId); onBack() }) { Text("Delete", color = FLTheme.colors.danger) }
            },
            dismissButton = { TextButton(onClick = { showDeleteAlert = false }) { Text("Cancel") } }
        )
    }
    if (showRemoveAlert) {
        AlertDialog(
            onDismissRequest = { showRemoveAlert = false },
            title = { Text("Remove from your library?") },
            text = { Text("This removes the shared workout from your library. It won't delete the original or affect who shared it.") },
            confirmButton = {
                TextButton(onClick = {
                    showRemoveAlert = false
                    scope.launch { if (viewModel.removeFromLibrary(workoutId)) onBack() else removeFailed = true }
                }) { Text("Remove", color = FLTheme.colors.danger) }
            },
            dismissButton = { TextButton(onClick = { showRemoveAlert = false }) { Text("Cancel") } }
        )
    }
    if (removeFailed) {
        InfoAlert("Couldn't remove", "Something went wrong removing this workout. Please try again.") { removeFailed = false }
    }
    if (shareResponseFailed) {
        InfoAlert("Couldn't update", "Something went wrong responding to this share. Please try again.") { shareResponseFailed = false }
    }
    if (showCustomizeConfirm) {
        AlertDialog(
            onDismissRequest = { showCustomizeConfirm = false },
            title = { Text("Customize This Workout?") },
            text = { Text("We'll save your own editable copy — the original stays unchanged.") },
            confirmButton = {
                TextButton(onClick = {
                    showCustomizeConfirm = false
                    if (!isForking) scope.launch {
                        isForking = true
                        try {
                            val forked = viewModel.customize(workoutId)
                            onNavigateToEditor(forked.id)
                        } catch (e: Exception) {
                            forkErrorMessage = WorkoutStore.forkFailureMessage(e)
                        } finally {
                            isForking = false
                        }
                    }
                }) { Text("Create My Copy") }
            },
            dismissButton = { TextButton(onClick = { showCustomizeConfirm = false }) { Text("Cancel") } }
        )
    }
    forkErrorMessage?.let { msg -> InfoAlert("Couldn't Customize", msg) { forkErrorMessage = null } }
    if (showRestartConfirm) {
        AlertDialog(
            onDismissRequest = { showRestartConfirm = false },
            title = { Text("Restart from beginning?") },
            text = { Text("Your progress in the current session will be discarded and the workout starts over from the first set.") },
            confirmButton = {
                TextButton(onClick = {
                    showRestartConfirm = false
                    viewModel.restartFromBeginning(workoutId) { onStartPlaylist(workoutId) }
                }) { Text("Restart", color = FLTheme.colors.danger) }
            },
            dismissButton = { TextButton(onClick = { showRestartConfirm = false }) { Text("Cancel") } }
        )
    }
    if (showDiscardConfirm) {
        AlertDialog(
            onDismissRequest = { showDiscardConfirm = false },
            title = { Text("Discard this session?") },
            text = { Text("Your unfinished session of \"${workout.name}\" will be removed. The workout itself is kept.") },
            confirmButton = {
                TextButton(onClick = { showDiscardConfirm = false; viewModel.discardSession(workoutId) }) { Text("Discard Session", color = FLTheme.colors.danger) }
            },
            dismissButton = { TextButton(onClick = { showDiscardConfirm = false }) { Text("Keep Session") } }
        )
    }
    selectedTask?.let { task -> MovementInfoSheet(task = task, onDismiss = { selectedTask = null }) }
    if (showShareSheet) {
        ShareSheet(contentId = workoutId, kind = ShareableContentKind.WORKOUT, onDismiss = { showShareSheet = false })
    }

    // MARK: Body

    val density = LocalDensity.current
    val coverHeight = 250.dp
    val coverPx = with(density) { coverHeight.toPx() }
    val compactHeaderPx = with(density) { 64.dp.toPx() }
    val statusBarPx = WindowInsets.statusBars.getTop(density)
    // WI-10 / WI-11: phases are collapsible and all start expanded.
    var collapsedPhases by remember(workoutId) { mutableStateOf<Set<String>>(emptySet()) }
    val showCompactHeader by remember { derivedStateOf { scrollState.value > coverPx - compactHeaderPx } }

    @Composable
    fun headerActions(onMedia: Boolean) {
        if (viewModel.isEditable && workout.name.isNotEmpty()) {
            HeaderCircle(Icons.Filled.People, "Share", onMedia) { showShareSheet = true }
            HeaderCircle(Icons.Filled.Edit, "Edit", onMedia) { onNavigateToEditor(workoutId) }
            HeaderCircle(Icons.Filled.Delete, "Delete", onMedia) { showDeleteAlert = true }
        } else if (workout.name.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .height(36.dp)
                    .clip(CircleShape)
                    .background(if (onMedia) FLTheme.colors.scrim else FLTheme.colors.surface)
                    .clickable(enabled = !isForking && viewModel.pendingShare == null) { showCustomizeConfirm = true }
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                val tint = if (onMedia) Color.White else FLTheme.colors.textPrimary // theme-exempt: over media
                if (isForking) CircularProgressIndicator(color = tint, strokeWidth = 2.dp, modifier = Modifier.size(14.dp))
                else Icon(Icons.Filled.Edit, contentDescription = null, tint = tint, modifier = Modifier.size(14.dp))
                Text("Customize", color = tint, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            }
            if (workout.sharedByUserId != null && viewModel.pendingShare == null) {
                HeaderCircle(Icons.Filled.PersonRemove, "Remove from library", onMedia) { showRemoveAlert = true }
            }
        }
    }

    Box(modifier = Modifier.fillMaxSize().background(FLTheme.colors.background)) {
        Column(modifier = Modifier.fillMaxSize()) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(scrollState)
            ) {
                // WI-14: the cover is part of the content, so it scrolls away naturally.
                Box {
                    FLImageView(ref = (workout.thumbnailId ?: workout.imageId)?.let { MediaRef.WorkoutThumbnail(it.toString()) }, height = coverHeight)
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(100.dp)
                            .background(Brush.verticalGradient(colors = listOf(FLTheme.colors.scrim, Color.Transparent)))
                    )
                    BackCircleButton(onClick = onBack, modifier = Modifier.statusBarsPadding().padding(top = 12.dp, start = 20.dp))
                    Row(
                        modifier = Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(top = 12.dp, end = 20.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) { headerActions(onMedia = true) }
                }

                Column(
                    modifier = Modifier.padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    Text(text = workout.name, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                    if (workout.isSharedWithMe) SharedBadge(sharedByName = viewModel.pendingShare?.sharedByUserName)

                    viewModel.pendingShare?.let { share ->
                        PendingShareBanner(
                            share = share,
                            kindLabel = "workout",
                            onAccept = { scope.launch { if (!viewModel.respondToShare(workoutId, true)) shareResponseFailed = true } },
                            onDecline = { scope.launch { if (viewModel.respondToShare(workoutId, false)) onBack() else shareResponseFailed = true } }
                        )
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        // WI-02: "Beginner – Intermediate" with ONE training-level icon.
                        val levels = WorkoutInfoText.levels(workout.trainingLevels, workout.trainingLevel)
                        if (levels.isNotEmpty()) TrainingLevelInfoView(level = levels)
                        val meta = WorkoutInfoText.metaLine(workout.displayTime, viewModel.exerciseCount, workout.location)
                        if (meta.isNotEmpty()) Text(meta, fontSize = 14.sp, color = FLTheme.colors.textSecondary)
                        if (workout.trainingFocus.isNotBlank()) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Icon(Icons.Filled.TrackChanges, contentDescription = null, tint = FLPrimary, modifier = Modifier.size(14.dp))
                                Text("Training Focus · ${workout.trainingFocus}", fontSize = 13.sp, fontWeight = FontWeight.Medium, color = FLTheme.colors.textPrimary)
                            }
                        }
                    }

                    if (workout.description.isNotEmpty()) {
                        Text(text = workout.description, fontSize = 14.sp, color = FLTheme.colors.textSecondary)
                    }

                    ContentTagChipRow(title = "Equipment Needed", names = viewModel.equipmentNames)
                    ContentTagChipRow(title = "Muscles Worked", names = viewModel.anatomyNames, icon = Icons.Filled.AccessibilityNew)

                    // WI-13: a Structure row expands its phase, then scrolls to it.
                    WorkoutStructureView(phases = viewModel.phaseSummaries) { summary ->
                        collapsedPhases = collapsedPhases - summary.anchorId
                        scope.launch {
                            withFrameNanos { }
                            // Offsets are window positions, refreshed on every layout / scroll.
                            phaseOffsets[summary.anchorId]?.let { rootY ->
                                scrollState.animateScrollTo(maxOf(0, scrollState.value + (rootY - statusBarPx - compactHeaderPx).toInt()))
                            }
                        }
                    }

                    WorkoutTasksView(
                        phases = workout.phases,
                        onTaskTap = { selectedTask = it },
                        onPhasePositioned = { anchorId, y -> phaseOffsets[anchorId] = y },
                        collapsedPhaseIds = collapsedPhases,
                        onTogglePhase = { id -> collapsedPhases = if (collapsedPhases.contains(id)) collapsedPhases - id else collapsedPhases + id }
                    )

                    val contributor = workout.contributor
                    if (contributor != null && !ContributorStore.isHouse(workout.contributorId?.toString())) {
                        CoachCard(contributor)
                    }
                }
            }

            Column(modifier = Modifier.fillMaxWidth().background(FLTheme.colors.surface)) {
                SeparatorView()
                viewModel.inProgressSession?.let { entry ->
                    Box(modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp)) {
                        SessionResumeCard(
                            entry = entry,
                            onResume = { startSession(entry.lastMode) },
                            onRestart = { showRestartConfirm = true },
                            onDiscard = { showDiscardConfirm = true }
                        )
                    }
                }
                Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 16.dp)) {
                    Box(modifier = Modifier.weight(1f).clickable { showDatePicker = true }) {
                        SecondaryButtonView(text = "Add to Calendar")
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Box(modifier = Modifier.weight(1f).clickable(enabled = viewModel.pendingShare == null) {
                        startSession(viewModel.inProgressSession?.lastMode)
                    }) {
                        PrimaryButtonView(text = if (viewModel.hasSession) "Resume Workout" else "Start Now")
                    }
                }
            }
        }

        // WI-15: once the cover has scrolled away, a compact header keeps the name and controls.
        AnimatedVisibility(visible = showCompactHeader, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.align(Alignment.TopCenter)) {
            Column(Modifier.fillMaxWidth().background(FLTheme.colors.background)) {
                Row(
                    modifier = Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    BackCircleButton(onClick = onBack)
                    Text(workout.name, fontSize = 17.sp, fontWeight = FontWeight.Bold, color = FLTheme.colors.textPrimary,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) { headerActions(onMedia = false) }
                }
                HorizontalDivider(color = FLTheme.colors.textPrimary.copy(alpha = 0.08f))
            }
        }

        if (viewModel.isLoading && workout.name.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize().background(FLTheme.colors.background), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    CircularProgressIndicator(color = FLPrimary)
                    Text("Loading workout…", color = FLTheme.colors.textSecondary)
                }
            }
        }
    }
}

@Composable
private fun InfoAlert(title: String, message: String, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(message) },
        confirmButton = { TextButton(onClick = onDismiss) { Text("OK") } }
    )
}

@Composable
private fun HeaderCircle(icon: androidx.compose.ui.graphics.vector.ImageVector, description: String, onMedia: Boolean = true, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(36.dp)
            .clip(CircleShape)
            .background(if (onMedia) FLTheme.colors.scrim else FLTheme.colors.surface)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription = description, tint = if (onMedia) Color.White else FLTheme.colors.textPrimary, modifier = Modifier.size(16.dp)) // theme-exempt: over media
    }
}

/** "About the Coach" contributor card (iOS `ProgramContributorView`). Live-only payload. */
@Composable
private fun CoachCard(contributor: ProgramContributor) {
    Column(
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(FLTheme.colors.surface).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text("About the Coach", fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            FLImageView(
                ref = contributor.avatarMediaAssetId?.let { MediaRef.UserPhoto(it.toString()) },
                modifier = Modifier.size(52.dp).clip(CircleShape)
            )
            Column {
                Text(contributor.displayName ?: "Coach", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                contributor.headline?.takeIf { it.isNotBlank() }?.let { Text(it, fontSize = 13.sp, color = FLTheme.colors.textSecondary) }
            }
        }
        contributor.bio?.takeIf { it.isNotBlank() }?.let { Text(it, fontSize = 14.sp, color = FLTheme.colors.textPrimary) }
        contributor.credentials.sortedBy { it.sortOrder }.takeIf { it.isNotEmpty() }?.let { creds ->
            Text(creds.joinToString(" · ") { it.displayText }, fontSize = 12.sp, color = FLTheme.colors.textSecondary)
        }
    }
}

// MARK: - Task rows (iOS WorkoutTasksView / WorkoutMovementView / WorkoutRestView / AdvancedMovementsView)

/**
 * Every phase of the workout (WI-10 / WI-11): a collapsible header (PhaseCatalog icon tile, name,
 * "N exercises", chevron — expanded unless [collapsedPhaseIds] holds its anchor id) over its rows.
 * [onPhasePositioned] reports each phase header's window y (refreshed on layout / scroll).
 */
@Composable
fun WorkoutTasksView(
    phases: List<WorkoutPhase>,
    onTaskTap: ((WorkoutTask) -> Unit)? = null,
    onPhasePositioned: ((anchorId: String, y: Int) -> Unit)? = null,
    collapsedPhaseIds: Set<String> = emptySet(),
    onTogglePhase: ((String) -> Unit)? = null
) {
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        phases.forEachIndexed { index, phase ->
            val anchorId = WorkoutStructure.anchorId(phase.id.ifEmpty { "index-$index" })
            val name = WorkoutStructure.displayName(phase, index)
            val isCollapsed = collapsedPhaseIds.contains(anchorId)
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.onGloballyPositioned { coords ->
                    onPhasePositioned?.invoke(anchorId, coords.positionInRoot().y.toInt())
                }
            ) {
                val key = PhaseCatalog.iconKey(name)
                Row(
                    modifier = Modifier.fillMaxWidth().clickable(enabled = onTogglePhase != null) { onTogglePhase?.invoke(anchorId) }.padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(Modifier.size(32.dp).clip(RoundedCornerShape(8.dp)).background(key.tint.copy(alpha = 0.15f)), contentAlignment = Alignment.Center) {
                        Icon(key.icon, contentDescription = null, tint = key.tint, modifier = Modifier.size(17.dp))
                    }
                    Column(Modifier.weight(1f)) {
                        Text(text = name, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = FLTheme.colors.textPrimary)
                        Text(PhaseCatalog.exerciseCountLine(WorkoutStructure.exerciseCount(phase)), fontSize = 12.sp, color = FLTheme.colors.textSecondary)
                    }
                    if (onTogglePhase != null) Icon(
                        if (isCollapsed) Icons.Filled.ExpandMore else Icons.Filled.ExpandLess,
                        contentDescription = if (isCollapsed) "Expand $name" else "Collapse $name",
                        tint = FLTheme.colors.textSecondary, modifier = Modifier.size(24.dp)
                    )
                }
                if (!isCollapsed) phase.taskRows.forEach { row ->
                    val task = row.task ?: return@forEach
                    when {
                        task.isMovement && (row.isInterval || row.advancedTasks.isNotEmpty()) -> AdvancedMovementsView(row = row, onTaskTap = onTaskTap)
                        task.isMovement -> WorkoutMovementView(task = task, onClick = onTaskTap?.let { tap -> { tap(task) } })
                        task.isRest -> WorkoutRestView(task = task)
                    }
                }
            }
        }
    }
}

/**
 * One exercise (PRD §22.6): thumbnail, name, descriptive summary (`2 sets · 30 sec`), the rest
 * line (`15 sec rest between sets`), expandable per-set details when targets differ (WI-08) and
 * expandable Instructions (WI-09). [groupLine] replaces the summary inside a block
 * (`12 reps per round`); [emomTarget] is an EMOM member's target.
 */
@Composable
fun WorkoutMovementView(task: WorkoutTask, onClick: (() -> Unit)? = null, emomTarget: String? = null, groupLine: String? = null) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(FLTheme.colors.surface)
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            FLImageView(
                ref = (task.movementThumbnailId ?: task.movementImageId)?.let { MediaRef.MovementThumbnail(it) },
                modifier = Modifier.size(50.dp).clip(RoundedCornerShape(8.dp))
            )
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(text = task.name, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                val line = when {
                    emomTarget != null -> emomTarget
                    groupLine != null -> groupLine
                    task.isInterval -> ""
                    else -> ProgrammingSummary.exercise(task)
                }
                if (line.isNotEmpty()) Text(text = line, fontSize = 13.sp, color = FLTheme.colors.textSecondary)
                if (groupLine == null && emomTarget == null && !task.isInterval) {
                    ProgrammingSummary.restBetweenSets(task.restSeconds)?.let { Text(it, fontSize = 12.sp, color = FLTheme.colors.textSecondary) }
                }
            }
        }
        if (WorkoutInfoText.setsDiffer(task)) SetBreakdownView(task = task, collapseThreshold = 0)
        com.fitnesslink.fit.ui.session.InstructionsDisclosure(task.instructions)
    }
}

/** Collapsible per-set breakdown for individually-edited sets; renders nothing for uniform sets. */
@Composable
fun SetBreakdownView(task: WorkoutTask, collapseThreshold: Int = 4) {
    if (!task.hasPerSetBreakdown) return
    val configs = task.setConfigs.sortedBy { it.setNumber }
    val unit = if (task.groupId.isEmpty()) "set" else "round"
    var expanded by remember(task.id) { mutableStateOf<Boolean?>(null) }
    val isExpanded = expanded ?: (configs.size <= collapseThreshold)

    val weights = configs.mapNotNull { it.weightKg }.filter { it > 0 }
    val range = if (weights.isEmpty()) null else {
        val lo = weights.min(); val hi = weights.max()
        if (lo == hi) WeightUnit.displayString(fromLbs = lo) else "${WeightUnit.displayNumber(fromLbs = lo)}–${WeightUnit.displayString(fromLbs = hi)}"
    }
    val summary = "${configs.size} $unit${if (configs.size == 1) "" else "s"}" + (range?.let { " · $it" } ?: "")

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier.clickable { expanded = !isExpanded },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(
                if (isExpanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                contentDescription = null, tint = FLPrimary, modifier = Modifier.size(14.dp)
            )
            Text(text = if (isExpanded) "Hide $unit details" else "Show $unit details · $summary", fontSize = 12.sp, fontWeight = FontWeight.Medium, color = FLPrimary)
        }
        if (isExpanded) {
            Column(modifier = Modifier.padding(start = 14.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                configs.forEach { config ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "${unit.replaceFirstChar { it.uppercase() }} ${config.setNumber}",
                            fontSize = 11.sp, fontWeight = FontWeight.Medium, color = FLTheme.colors.textSecondary,
                            modifier = Modifier.width(58.dp)
                        )
                        Text(text = metricText(task, config), fontSize = 11.sp, color = FLTheme.colors.textSecondary)
                        config.weightKg?.takeIf { it > 0 }?.let {
                            Text(text = WeightUnit.displayString(fromLbs = it), fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }
    }
}

private fun metricText(task: WorkoutTask, config: TaskSetConfig): String {
    val parts = mutableListOf<String>()
    if (task.usesDuration) config.durationSeconds?.takeIf { it > 0 }?.let { parts.add(ProgrammingSummary.duration(it)) }
    if (config.reps > 0) parts.add(ProgrammingSummary.plural(config.reps, "rep"))
    config.targetRpe?.let { parts.add("RPE $it") }
    return parts.joinToString(ProgrammingSummary.SEPARATOR)
}

@Composable
fun WorkoutRestView(task: WorkoutTask, highlighted: Boolean = false, tint: Color = OrangeTheme) {
    // UE-07: a passive rest is the compact accented row (stopwatch, "Rest", duration) wherever a
    // standalone rest appears; active recovery keeps naming its exercise with a thumbnail.
    if (task.restType != RestType.ACTIVE_RECOVERY) {
        com.fitnesslink.fit.ui.session.PlaylistRestRow(task, tint)
        return
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(if (highlighted) tint.copy(alpha = 0.18f) else FLTheme.colors.surface)
            .then(if (highlighted) Modifier.border(1.dp, tint.copy(alpha = 0.35f), RoundedCornerShape(8.dp)) else Modifier)
            .padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        val restThumb = task.restMovementThumbnailId
        if (task.restType == RestType.ACTIVE_RECOVERY && restThumb != null) {
            FLImageView(ref = MediaRef.MovementThumbnail(restThumb), modifier = Modifier.size(50.dp).clip(RoundedCornerShape(8.dp)))
        } else {
            Box(
                modifier = Modifier.size(50.dp).clip(RoundedCornerShape(8.dp)).background(FLTheme.colors.imagePlaceholder),
                contentAlignment = Alignment.Center
            ) {
                Image(painter = painterResource(R.drawable.rest), contentDescription = "Rest", modifier = Modifier.size(30.dp))
            }
        }
        Column {
            val title = when (task.restType) {
                RestType.PASSIVE -> ProgrammingSummary.RestContext.BETWEEN_EXERCISES.title
                RestType.ACTIVE_RECOVERY -> task.restMovementName?.takeIf { it.isNotEmpty() }?.let { "Active Recovery: $it" } ?: "Active Recovery"
            }
            Text(text = title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            Text(text = ProgrammingSummary.duration(task.restSeconds), fontSize = 12.sp, color = FLTheme.colors.textSecondary)
        }
    }
}

/** Grouped row (superset / circuit / interval) with its color-coded container. */
@Composable
fun AdvancedMovementsView(row: TaskRow, onTaskTap: ((WorkoutTask) -> Unit)? = null) {
    val isInterval = (row.task?.isInterval ?: false) || row.isInterval
    val leadIsMovement = row.task?.isMovement ?: false
    val movementCount = (if (leadIsMovement) 1 else 0) + row.advancedTasks.count { it.isMovement }
    val flaggedSuperset = (row.task?.isSuperset ?: false) || row.isSuperset
    val flaggedCircuit = (row.task?.isCircuit ?: false) || row.isCircuit
    val isSuperset = !isInterval && (flaggedSuperset || (!flaggedCircuit && movementCount == 2))
    val isCircuit = !isInterval && (flaggedCircuit || (!flaggedSuperset && movementCount >= 3))
    val accent = when { isSuperset -> PurpleTheme; isCircuit -> OrangeTheme; isInterval -> BlueTheme; else -> FLPrimary }

    fun display(task: WorkoutTask) = task.copy(isInterval = task.isInterval || isInterval)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(accent.copy(alpha = 0.07f))
            .border(1.dp, accent.copy(alpha = 0.22f), RoundedCornerShape(10.dp))
    ) {
        Row(modifier = Modifier.height(IntrinsicSize.Min)) {
            Box(modifier = Modifier.width(4.dp).fillMaxHeight().background(accent))
            Column(modifier = Modifier.weight(1f).padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val metrics = if (isInterval) IntervalMetrics.from(row) else null
                if (metrics != null) {
                    IntervalMetricsGrid(metrics = metrics, accent = accent)
                } else {
                    val badge = when {
                        isSuperset -> "SUPERSET"
                        isCircuit -> "CIRCUIT"
                        row.advanced.isNotEmpty() -> row.advanced.uppercase(Locale.US)
                        else -> ""
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (badge.isNotEmpty()) {
                            Text(
                                text = badge, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, color = FLTheme.colors.onBrand,
                                modifier = Modifier.background(accent, CircleShape).padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                        // "3 rounds · 1 min rest between rounds" (PRD §22.7).
                        Text(ProgrammingSummary.blockSubtitle(row), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = FLTheme.colors.textSecondary)
                    }
                    // UE-07: Rest Between Exercises as its own duration.
                    ProgrammingSummary.blockExerciseRest(row)?.let { Text(it, fontSize = 12.sp, color = FLTheme.colors.textSecondary) }
                }
                // WI-05: the training block's educational description.
                ProgrammingSummary.blockDescription(row)?.let { Text(it, fontSize = 12.sp, color = FLTheme.colors.textSecondary) }
                // EMOM exercise cards show each member's target (PRD §5).
                val isEmom = metrics?.emom != null
                fun target(t: WorkoutTask) = if (isEmom && !t.isRest) com.fitnesslink.fit.model.EmomMath.targetText(t) else null
                val timedLines = com.fitnesslink.fit.ui.session.timedIntervalLines(row)
                // Superset / circuit members: "12 reps per round"; Tabata / HIIT members: their work intervals.
                // UE-07: interval members add their side execution ("Switch sides within interval").
                val blockMode = if (isInterval) row.intervalMode ?: row.task?.intervalMode else null
                fun line(t: WorkoutTask): String? = when {
                    isSuperset || isCircuit -> ProgrammingSummary.groupMemberPerRound(t)
                    else -> listOfNotNull(timedLines[t.id], ProgrammingSummary.intervalSideLine(t, blockMode))
                        .joinToString(ProgrammingSummary.SEPARATOR).ifEmpty { null }
                }
                row.task?.let { lead -> WorkoutMovementView(task = display(lead), onClick = onTaskTap?.let { tap -> { tap(display(lead)) } }, emomTarget = target(lead), groupLine = line(lead)) }
                row.advancedTasks.forEach { t ->
                    if (t.isRest) WorkoutRestView(task = t, tint = accent)
                    else WorkoutMovementView(task = display(t), onClick = onTaskTap?.let { tap -> { tap(display(t)) } }, emomTarget = target(t), groupLine = line(t))
                }
                val lead = row.task
                if (isInterval && !isEmom && lead != null && lead.restType == RestType.ACTIVE_RECOVERY && lead.restMovementId != null) {
                    Row(
                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(FLTheme.colors.surface).padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        val thumb = lead.restMovementThumbnailId
                        if (thumb != null) {
                            FLImageView(ref = MediaRef.MovementThumbnail(thumb), modifier = Modifier.size(50.dp).clip(RoundedCornerShape(8.dp)))
                        } else {
                            Box(modifier = Modifier.size(50.dp).clip(RoundedCornerShape(8.dp)).background(FLTheme.colors.background), contentAlignment = Alignment.Center) {
                                Icon(Icons.AutoMirrored.Filled.DirectionsRun, contentDescription = null, tint = FLTheme.colors.textTertiary)
                            }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = "RECOVERY", fontSize = 9.sp, fontWeight = FontWeight.ExtraBold, color = FLTheme.colors.onBrand,
                                modifier = Modifier.background(OrangeTheme, CircleShape).padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                            Text(lead.restMovementName ?: "Recovery", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }
    }
}
