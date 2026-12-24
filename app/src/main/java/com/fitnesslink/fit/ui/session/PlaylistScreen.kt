package com.fitnesslink.fit.ui.session

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Save
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.outlined.Info
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.viewmodel.compose.viewModel
import com.fitnesslink.fit.R
import com.fitnesslink.fit.media.MediaRef
import com.fitnesslink.fit.model.MovementLibraryItem
import com.fitnesslink.fit.model.WorkoutTask
import com.fitnesslink.fit.session.AudioCueService
import com.fitnesslink.fit.session.PlaylistGuidance
import com.fitnesslink.fit.session.SessionSettings
import com.fitnesslink.fit.session.SummaryRPEMode
import com.fitnesslink.fit.session.VoicePhrase
import com.fitnesslink.fit.ui.components.BackCircleButton
import com.fitnesslink.fit.ui.components.FLImageView
import com.fitnesslink.fit.ui.components.TimeInfoView
import com.fitnesslink.fit.ui.components.TrainingLevelInfoView
import com.fitnesslink.fit.ui.navigation.AppRouter
import com.fitnesslink.fit.ui.theme.FLPrimary
import com.fitnesslink.fit.ui.theme.FLTheme
import com.fitnesslink.fit.ui.workout.CreateExerciseSheet
import com.fitnesslink.fit.ui.workout.ExerciseBrowserSheet
import com.fitnesslink.fit.viewmodel.PlaylistEditRequest
import com.fitnesslink.fit.viewmodel.PlaylistViewModel
import com.fitnesslink.fit.viewmodel.SessionWorkoutEditor
import com.fitnesslink.fit.workouts.WorkoutStructure
import com.fitnesslink.fit.workouts.programming.PhaseCatalog
import kotlinx.coroutines.delay

/**
 * Playlist mode (port of iOS `PlaylistView`): starts / resumes the shared session, whole-workout
 * timer, per-set rings, log sheet, group containers, row menu (Do → Build), footer add, Interactive
 * hand-off, Finish with the finish rule, ⋯ Discard, completion overlay with RPE.
 */
@Composable
fun PlaylistScreen(
    workoutId: String,
    onBack: () -> Unit,
    onNavigateToInteractive: (String) -> Unit = {},
    programId: String? = null,
    viewModel: PlaylistViewModel = viewModel()
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    @Suppress("UNUSED_VARIABLE") val tick = viewModel.tick
    var pickerRequest by remember { mutableStateOf<PlaylistEditRequest?>(null) }
    var createRequest by remember { mutableStateOf<PlaylistEditRequest?>(null) }
    var setsTarget by remember { mutableStateOf<WorkoutTask?>(null) }
    var removeTarget by remember { mutableStateOf<WorkoutTask?>(null) }
    /** Replace Exercise on an exercise holding user-entered, unconfirmed metrics: warn before discarding (PRD §25.6). */
    var replaceWarningTarget by remember { mutableStateOf<WorkoutTask?>(null) }
    /** Replace / Remove on an exercise with confirmed activity: explain it's kept. */
    var performedTarget by remember { mutableStateOf<WorkoutTask?>(null) }
    var showSaveVersionConfirm by remember { mutableStateOf(false) }
    var showDiscardConfirm by remember { mutableStateOf(false) }
    var pendingScope by remember { mutableStateOf<Pair<PlaylistEditRequest, MovementLibraryItem?>?>(null) }
    var savedVersionMessage by remember { mutableStateOf<String?>(null) }
    var videoTask by remember { mutableStateOf<WorkoutTask?>(null) }
    var infoTask by remember { mutableStateOf<WorkoutTask?>(null) }
    var highlightInteractive by remember { mutableStateOf(false) }
    // iOS `didAutoOpen`: resuming into Interactive happens only on the first
    // open. Saveable because this screen is rebuilt whenever Interactive's
    // "Playlist" button pops back here; by then the session's last mode is
    // Interactive, and re-running the auto-open would bounce straight back.
    var didAutoOpen by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(workoutId) {
        AudioCueService.attach(context)
        SessionSettings.attach(context)
        viewModel.loadData(workoutId, programId)
        val firstOpen = !didAutoOpen
        didAutoOpen = true
        if (viewModel.shouldReopenInteractive && firstOpen) {
            viewModel.shouldReopenInteractive = false
            delay(50)
            onNavigateToInteractive(workoutId)
        } else if (!SessionSettings.didAnnounceInteractiveModeHint) {
            SessionSettings.didAnnounceInteractiveModeHint = true
            delay(800)
            highlightInteractive = true
            AudioCueService.speak(VoicePhrase.InteractiveModeHint)
            delay(9_000)
            highlightInteractive = false
        }
    }
    // Cut the first-session tip if the user leaves mid-sentence (iOS 23ef55d onDisappear).
    val hintPlaying by rememberUpdatedState(highlightInteractive)
    DisposableEffect(Unit) { onDispose { if (hintPlaying) AudioCueService.silenceVoice() } }
    // Coming back from Interactive: re-read the cache (edits made there) and record the playlist mode.
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) { viewModel.reload(workoutId); viewModel.recordPlaylistMode() }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(Unit) {
        viewModel.onEditRequest = { request ->
            handlePlaylistEdit(request, viewModel, onPicker = { pickerRequest = it }, onSets = { setsTarget = it }, onRemove = { removeTarget = it },
                onSaveVersion = { showSaveVersionConfirm = true }, onReplaceWarning = { replaceWarningTarget = it }, onPerformed = { performedTarget = it })
        }
    }

    fun goHome() { if (AppRouter.resetStackHandler != null) AppRouter.resetStack(AppRouter.HOME_TAB) else onBack() }

    fun apply(request: PlaylistEditRequest, movement: MovementLibraryItem?, scope: SessionWorkoutEditor.Scope) {
        when (request) {
            is PlaylistEditRequest.Add -> movement?.let { viewModel.addExercise(it, request.afterTaskId, scope) }
            is PlaylistEditRequest.AddToPhase -> movement?.let { viewModel.addExerciseToPhase(it, toPhaseId = request.phaseId, scope = scope) }
            is PlaylistEditRequest.Swap -> movement?.let {
                // Nothing typed or prefilled on the old exercise carries over (PRD §25.6).
                viewModel.discardUnperformedEntries(request.taskId)
                viewModel.swapMovement(request.taskId, it, scope)
            }
            is PlaylistEditRequest.Remove -> { viewModel.discardUnperformedEntries(request.taskId); viewModel.removeExercise(request.taskId, scope) }
            is PlaylistEditRequest.EditSets, PlaylistEditRequest.SaveMyVersion -> Unit
        }
    }

    fun movementPicked(movement: MovementLibraryItem, request: PlaylistEditRequest) {
        if (viewModel.isWorkoutEditable) apply(request, movement, SessionWorkoutEditor.Scope.PERMANENT) else pendingScope = request to movement
    }

    if (viewModel.isWorkoutComplete) {
        WorkoutCompletedScreen(
            sessionId = viewModel.sessionId, workoutName = viewModel.workout.name, stats = viewModel.summaryStats,
            achievements = viewModel.summaryAchievements, rpeMode = SummaryRPEMode.Editable,
            onComplete = { rpe -> viewModel.finish(rpe); goHome() },
            onDismiss = { viewModel.finish(null); goHome() }
        )
        return
    }

    // Master Workout PRD §25.2: no cover image while the workout runs — a compact header pinned above
    // the list keeps the name, status, timer, progress and the mode switch in view. Unilateral Exercise
    // PRD UE-07: Finish Workout + ⋯ follow the final item and scroll with the list — no sticky footer.
    Box(Modifier.fillMaxSize()) {
    Column(Modifier.fillMaxSize().background(FLTheme.colors.background)) {
        ActiveHeader(viewModel, highlightInteractive, onBack) { onNavigateToInteractive(workoutId) }
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (viewModel.isLoadingWorkout && viewModel.workout.phases.isEmpty()) {
                Column(Modifier.fillMaxWidth().padding(top = 60.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(color = FLPrimary); Text("Loading workout…", color = FLTheme.colors.textSecondary, fontSize = 14.sp)
                }
            } else {
                PlaylistTasks(viewModel, onPlayVideo = { videoTask = it }, onInfo = { infoTask = it })
            }
            FinishBar(viewModel, Modifier.padding(top = 10.dp)) { showDiscardConfirm = true }
            Spacer(Modifier.navigationBarsPadding().height(12.dp))
        }
    }
    ReplacementBanner(viewModel, Modifier.align(Alignment.TopCenter))
    }

    videoTask?.let { task -> MovementVideoCover(task) { videoTask = null } }
    infoTask?.let { task -> MovementInfoSheet(task) { infoTask = null } }
    viewModel.logTargetTaskId?.let { id ->
        val task = viewModel.workout.allTasks.firstOrNull { it.id == id }
        // Universal Workout Logging (PRD v2.0 §2.2): targets show, actuals auto-save, circles complete sets.
        if (task != null) key(id, viewModel.logTargetSetNumber) {
            UniversalLogSheet(task, UniversalLogMode.PLAYLIST, viewModel.logTargetSetNumber) { viewModel.closeLogSheet() }
        } else viewModel.closeLogSheet()
    }
    // Workout-end unconfirmed sets (Universal Logging §11.3).
    if (viewModel.showUnconfirmedSets) {
        UnconfirmedSetsSheet(
            items = viewModel.unconfirmedSetItems,
            kind = viewModel.unconfirmedKind,
            onReview = { viewModel.reviewUnconfirmedSet(it) },
            onFinish = { viewModel.finishWithoutCompleting() },
            onDismiss = { viewModel.showUnconfirmedSets = false },
            onConfirm = { viewModel.confirmUnconfirmed(it) },
            onAllConfirmed = { viewModel.showUnconfirmedSets = false; viewModel.requestFinish() }
        )
    }
    pickerRequest?.let { request ->
        ExerciseBrowserSheet(
            onSelect = { movement -> pickerRequest = null; movementPicked(movement, request) },
            onCreateNew = { pickerRequest = null; createRequest = request },
            onDismiss = { pickerRequest = null }, pendingGroupType = null, pendingCount = 0,
            swapMode = request is PlaylistEditRequest.Swap
        )
    }
    createRequest?.let { request -> CreateExerciseSheet(onCreated = { movement -> createRequest = null; movementPicked(movement, request) }, onDismiss = { createRequest = null }) }
    setsTarget?.let { task ->
        SessionSetsEditorSheet(
            task = task,
            onSaveReps = { s, r -> viewModel.updateSets(task.id, s, r) },
            onSaveDuration = { s, seconds, weight -> viewModel.updateDuration(task.id, s, seconds, weight) },
            onDismiss = { setsTarget = null }
        )
    }
    replaceWarningTarget?.let { task ->
        ConfirmDialog("Discard Entered Metrics?", "You entered metrics for ${task.name} that haven't been confirmed. Replacing the exercise discards them.", "Replace Exercise", destructive = true,
            onConfirm = { replaceWarningTarget = null; pickerRequest = PlaylistEditRequest.Swap(task.id) },
            onDismiss = { replaceWarningTarget = null })
    }
    performedTarget?.let { task ->
        ConfirmDialog("Exercise Already Performed", "${task.name} has completed entries in this workout, so it stays to keep your logged data. Use Add Exercise After to do something different next.", "OK",
            onConfirm = { performedTarget = null }, onDismiss = { performedTarget = null })
    }
    removeTarget?.let { task ->
        val unconfirmed = if (viewModel.activity(task.id) == PlaylistGuidance.ExerciseActivity.UNCONFIRMED_METRICS) "The metrics you entered haven't been confirmed and will be discarded. " else ""
        ConfirmDialog("Remove Exercise?", unconfirmed + if (viewModel.isWorkoutEditable) "${task.name} will be removed from this workout." else "${task.name} will be skipped for this session.", "Remove", destructive = true,
            onConfirm = { removeTarget = null; if (viewModel.isWorkoutEditable) viewModel.removeExercise(task.id) else pendingScope = PlaylistEditRequest.Remove(task.id) to null },
            onDismiss = { removeTarget = null })
    }
    pendingScope?.let { (request, movement) ->
        EditScopeDialog(
            onSessionOnly = { apply(request, movement, SessionWorkoutEditor.Scope.SESSION_ONLY); pendingScope = null },
            onSessionAndSave = { apply(request, movement, SessionWorkoutEditor.Scope.SESSION_ONLY); pendingScope = null; if (viewModel.saveMyVersion() != null) savedVersionMessage = "Saved to My Workouts. This session keeps running on the original." },
            onDismiss = { pendingScope = null }
        )
    }
    if (showSaveVersionConfirm) ConfirmDialog("Save as my workout?", "Creates a personal copy of ${viewModel.workout.name} with your session changes.", "Save",
        onConfirm = { showSaveVersionConfirm = false; if (viewModel.saveMyVersion() != null) savedVersionMessage = "Saved to My Workouts. This session keeps running on the original." }, onDismiss = { showSaveVersionConfirm = false })
    savedVersionMessage?.let { msg -> ConfirmDialog("Saved", msg, "OK", onConfirm = { savedVersionMessage = null }, onDismiss = { savedVersionMessage = null }) }
    if (viewModel.showFinishConfirmation) FinishConfirmationDialog(viewModel.finishConfirmationMessage, onFinishAnyway = { viewModel.finishAnyway() }, onContinue = { viewModel.continueWorkout() })
    if (showDiscardConfirm) SessionDiscardDialog(viewModel.workout.name, onConfirm = { showDiscardConfirm = false; viewModel.discardSession { goHome() } }, onDismiss = { showDiscardConfirm = false })
}

private fun handlePlaylistEdit(
    request: PlaylistEditRequest, viewModel: PlaylistViewModel,
    onPicker: (PlaylistEditRequest) -> Unit, onSets: (WorkoutTask) -> Unit, onRemove: (WorkoutTask) -> Unit, onSaveVersion: () -> Unit,
    onReplaceWarning: (WorkoutTask) -> Unit, onPerformed: (WorkoutTask) -> Unit
) {
    fun task(id: String) = viewModel.workout.allTasks.firstOrNull { it.id == id }
    when (request) {
        is PlaylistEditRequest.Add, is PlaylistEditRequest.AddToPhase -> onPicker(request)
        // Replace what has not been performed (PRD §25.6); typed but unconfirmed metrics are discarded only after a warning.
        is PlaylistEditRequest.Swap -> when (viewModel.activity(request.taskId)) {
            PlaylistGuidance.ExerciseActivity.NONE -> onPicker(request)
            PlaylistGuidance.ExerciseActivity.UNCONFIRMED_METRICS -> task(request.taskId)?.let(onReplaceWarning)
            PlaylistGuidance.ExerciseActivity.PERFORMED -> task(request.taskId)?.let(onPerformed)
        }
        is PlaylistEditRequest.EditSets -> task(request.taskId)?.let(onSets)
        is PlaylistEditRequest.Remove -> task(request.taskId)?.let { t ->
            if (viewModel.activity(t.id) == PlaylistGuidance.ExerciseActivity.PERFORMED) onPerformed(t) else onRemove(t)
        }
        PlaylistEditRequest.SaveMyVersion -> onSaveVersion()
    }
}

/** PRD §25.2–25.3: name, "Workout in Progress", elapsed timer, labeled Switch to Interactive Mode, Workout Progress bar + %. */
@Composable
private fun ActiveHeader(viewModel: PlaylistViewModel, highlightInteractive: Boolean, onBack: () -> Unit, onInteractive: () -> Unit) {
    val tally = viewModel.progressTally
    val fraction by animateFloatAsState(tally.fraction, label = "progress")
    Column(Modifier.fillMaxWidth().background(FLTheme.colors.background).statusBarsPadding().padding(horizontal = 20.dp).padding(top = 8.dp, bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            BackCircleButton(onClick = onBack)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(viewModel.workout.name, fontSize = 17.sp, fontWeight = FontWeight.Bold, color = FLTheme.colors.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    Box(Modifier.size(6.dp).clip(CircleShape).background(FLPrimary))
                    Text("Workout in Progress", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = FLPrimary)
                }
            }
            Text(viewModel.timerText, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, fontFamily = FontFamily.Monospace, color = FLTheme.colors.textPrimary)
        }
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(FLTheme.colors.surface)
                .then(if (highlightInteractive) Modifier.border(2.dp, FLPrimary, RoundedCornerShape(12.dp)) else Modifier)
                .clickable { onInteractive() }.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(Modifier.size(32.dp).clip(CircleShape).background(FLPrimary.copy(alpha = 0.12f)), contentAlignment = Alignment.Center) {
                Image(painterResource(R.drawable.interactive), contentDescription = null, modifier = Modifier.size(14.dp))
            }
            Text("Switch to Interactive Mode", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = FLTheme.colors.textPrimary, modifier = Modifier.weight(1f))
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = FLTheme.colors.textSecondary, modifier = Modifier.size(18.dp))
        }
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Workout Progress", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = FLTheme.colors.textSecondary, modifier = Modifier.weight(1f))
                Text("${tally.percent}%", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = FLPrimary)
            }
            LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)),
                color = FLPrimary, trackColor = FLTheme.colors.surface)
        }
    }
    HorizontalDivider(color = FLTheme.colors.textPrimary.copy(alpha = 0.08f))
}

@Composable
private fun PlaylistTasks(viewModel: PlaylistViewModel, onPlayVideo: (WorkoutTask) -> Unit, onInfo: (WorkoutTask) -> Unit) {
    val workout = viewModel.workout
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        workout.phases.forEachIndexed { index, phase ->
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val name = WorkoutStructure.displayName(phase, index)
                Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val key = PhaseCatalog.iconKey(name)
                    Box(Modifier.size(26.dp).clip(RoundedCornerShape(7.dp)).background(key.tint.copy(alpha = 0.15f)), contentAlignment = Alignment.Center) {
                        Icon(key.icon, contentDescription = null, tint = key.tint, modifier = Modifier.size(15.dp))
                    }
                    Text(name, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = FLTheme.colors.textPrimary)
                }
                phase.taskRows.forEach { row ->
                    val task = row.task
                    when {
                        row.isInterval || row.advancedTasks.isNotEmpty() -> PlaylistGroupContainer(row, viewModel, onPlayVideo, onInfo)
                        task?.isMovement == true -> PlaylistMovementRow(task, viewModel, onPlayVideo = onPlayVideo, onInfo = onInfo)
                        task?.isRest == true -> PlaylistRestRow(task)
                    }
                }
            }
        }
        // PRD §25.5: no bottom Add Exercise — insertion is contextual (⋯ → Add Exercise After [Block]).
        if (viewModel.onEditRequest != null && !viewModel.isWorkoutEditable) {
            Row(Modifier.fillMaxWidth().padding(top = 12.dp).clickable { viewModel.requestEdit(PlaylistEditRequest.SaveMyVersion) }.padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Filled.Save, contentDescription = null, tint = FLTheme.colors.textSecondary, modifier = Modifier.size(18.dp))
                Text(if (viewModel.hasSessionOnlyEdits) "Save my changes as my workout" else "Save as my workout", color = FLTheme.colors.textSecondary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            }
            Text("Changes to a coach's workout apply to this session only.", color = FLTheme.colors.textSecondary, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 14.dp))
        }
    }
}

@Composable
private fun FinishBar(viewModel: PlaylistViewModel, modifier: Modifier, onDiscard: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        // Disabled until one activity is completed (PRD §29.2 FIN-01) — same brand fill, dimmed.
        val enabled = viewModel.canFinish
        Row(
            Modifier.weight(1f).alpha(if (enabled) 1f else 0.4f).clip(RoundedCornerShape(12.dp)).background(FLPrimary)
                .clickable(enabled = enabled) { viewModel.requestFinish() }.padding(vertical = 14.dp),
            horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Filled.Flag, contentDescription = null, tint = FLTheme.colors.onBrand, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("Finish Workout", color = FLTheme.colors.onBrand, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        }
        Box {
            Box(Modifier.size(48.dp).clip(RoundedCornerShape(12.dp)).background(FLTheme.colors.surface).clickable { menu = true }, contentAlignment = Alignment.Center) {
                Icon(Icons.Filled.MoreVert, contentDescription = "Session options", tint = FLTheme.colors.textPrimary)
            }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(text = { Text("Discard Session", color = sessionDestructive) }, onClick = { menu = false; onDiscard() })
            }
        }
    }
}

/** Fullscreen movement video (loop, no controls, audible) with the task name + metric. */
@Composable
private fun MovementVideoCover(task: WorkoutTask, onDismiss: () -> Unit) {
    androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss, properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) {
        // theme-exempt: over media (fullscreen video cover, black letterbox and white captions in both modes)
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            val videoId = task.effectiveMovementVideoId
            if (videoId != null) {
                MuxVideoPlayer(
                    ref = MediaRef.MovementVideo(videoId), modifier = Modifier.fillMaxSize(), loop = true, fill = true, muted = false,
                    videoStatus = task.effectiveMovementVideoStatus?.let { com.fitnesslink.fit.media.MuxStatus.valueOf(it.name) },
                    posterRef = task.movementThumbnailId?.let { MediaRef.MovementThumbnail(it) }
                )
            }
            Column(Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.6f), Color.Transparent))).statusBarsPadding().padding(20.dp)) {
                Text(task.name, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                if (!task.isInterval) Text(task.displayMetric, color = Color.White.copy(alpha = 0.85f), fontSize = 13.sp)
            }
            Icon(Icons.Filled.Close, contentDescription = "Close", tint = Color.White.copy(alpha = 0.9f),
                modifier = Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(16.dp).size(32.dp).clickable { onDismiss() })
        }
    }
}

/** UE-03.3 / UE-07: "Exercise replaced." plus the reset notice when a replacement's targets went back to the classification preset. */
@Composable
private fun ReplacementBanner(viewModel: PlaylistViewModel, modifier: Modifier = Modifier) {
    val notice = viewModel.replacementNotice ?: return
    LaunchedEffect(notice) {
        kotlinx.coroutines.delay(5_000)
        viewModel.replacementNotice = null
    }
    Column(
        modifier.padding(top = 96.dp, start = 20.dp, end = 20.dp).fillMaxWidth()
            .clickable { viewModel.replacementNotice = null },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            Modifier.clip(androidx.compose.foundation.shape.CircleShape).background(FLPrimary).padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = FLTheme.colors.onBrand, modifier = Modifier.size(16.dp))
            Text("Exercise replaced.", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = FLTheme.colors.onBrand)
        }
        val shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp)
        Row(
            Modifier.fillMaxWidth().shadow(8.dp, shape).clip(shape).background(FLTheme.colors.surface)
                .border(1.dp, FLPrimary.copy(alpha = 0.5f), shape).padding(12.dp),
            verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(Icons.Outlined.Info, contentDescription = null, tint = FLPrimary, modifier = Modifier.size(18.dp))
            Text(notice, fontSize = 13.sp, color = FLTheme.colors.textPrimary)
        }
    }
}
