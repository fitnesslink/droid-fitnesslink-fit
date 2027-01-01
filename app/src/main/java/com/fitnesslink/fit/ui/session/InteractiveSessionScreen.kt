package com.fitnesslink.fit.ui.session

import android.content.Context
import android.media.AudioManager
import android.os.Build
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.NonSkippableComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.viewmodel.compose.viewModel
import com.fitnesslink.fit.media.MediaRef
import com.fitnesslink.fit.model.ExerciseSide
import com.fitnesslink.fit.model.IntervalPhase
import com.fitnesslink.fit.model.MovementLibraryItem
import com.fitnesslink.fit.model.RestType
import com.fitnesslink.fit.model.WorkoutTask
import com.fitnesslink.fit.session.AudioCueService
import com.fitnesslink.fit.session.InteractiveCheckpointStore
import com.fitnesslink.fit.session.SessionSettings
import com.fitnesslink.fit.session.SummaryRPEMode
import com.fitnesslink.fit.ui.components.FLImageView
import com.fitnesslink.fit.ui.navigation.AppRouter
import com.fitnesslink.fit.ui.theme.FLPrimary
import com.fitnesslink.fit.ui.theme.OrangeTheme
import com.fitnesslink.fit.ui.workout.CreateExerciseSheet
import com.fitnesslink.fit.ui.workout.ExerciseBrowserSheet
import com.fitnesslink.fit.viewmodel.InteractiveSessionViewModel
import com.fitnesslink.fit.viewmodel.SessionEditAction
import com.fitnesslink.fit.viewmodel.SessionWorkoutEditor
import java.util.Locale

// theme-exempt: always-dark player. Interactive Mode is dark in both modes (as on iOS): black
// stage, video / rest image, white chrome. Sheets and dialogs it opens (SetLogSheet, sets editor,
// movement info, confirmations) live in their own files and follow the app theme.

/**
 * Interactive Mode (port of iOS `InteractiveSessionView`): full-bleed demo video with the prep /
 * rest overlay, the info strip or interval strip, the transport bar and the dock. The completion
 * screen renders exclusively once the workout ends so the player unmounts.
 */
@Composable
fun InteractiveSessionScreen(
    workoutId: String,
    onBack: () -> Unit,
    programId: String? = null,
    viewModel: InteractiveSessionViewModel = viewModel()
) {
    val context = LocalContext.current
    val view = LocalView.current
    val lifecycleOwner = LocalLifecycleOwner.current
    @Suppress("UNUSED_VARIABLE") val tick = viewModel.tick

    var showMovementInfo by remember { mutableStateOf(false) }
    var editAction by remember { mutableStateOf<SessionEditAction?>(null) }
    var createAction by remember { mutableStateOf<SessionEditAction?>(null) }
    var showSetsSheet by remember { mutableStateOf(false) }
    var showRemoveConfirm by remember { mutableStateOf(false) }
    var showSaveVersionConfirm by remember { mutableStateOf(false) }
    var showDiscardConfirm by remember { mutableStateOf(false) }
    var showVoiceSettings by remember { mutableStateOf(false) }
    var savedVersionMessage by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(workoutId) {
        AudioCueService.attach(context)
        SessionSettings.attach(context)
        InteractiveCheckpointStore.attach(context)
        viewModel.loadData(workoutId, programId)
    }
    LaunchedEffect(viewModel.workoutNotFound) { if (viewModel.workoutNotFound) onBack() }

    // Keep the screen awake while the workout runs; paused sessions may auto-lock.
    DisposableEffect(viewModel.isVideoPaused, viewModel.isWorkoutComplete) {
        view.keepScreenOn = !viewModel.isVideoPaused && !viewModel.isWorkoutComplete
        onDispose { view.keepScreenOn = false }
    }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> if (!viewModel.isWorkoutComplete) viewModel.resyncClocks()
                Lifecycle.Event.ON_PAUSE -> {
                    if (isInCall(context)) viewModel.pauseSession()
                    viewModel.saveCheckpoint()
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer); viewModel.stop() }
    }

    // A call: hold the workout until the user resumes. (The session holds no audio focus between cues,
    // so there is no focus loss to listen for; before Android 12 the check on leaving the screen covers it.)
    DisposableEffect(Unit) {
        val audio = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && audio != null) {
            val listener = AudioManager.OnModeChangedListener { if (it != AudioManager.MODE_NORMAL) viewModel.pauseSession() }
            audio.addOnModeChangedListener(context.mainExecutor, listener)
            onDispose { audio.removeOnModeChangedListener(listener) }
        } else onDispose { }
    }

    fun goHome() { if (AppRouter.resetStackHandler != null) AppRouter.resetStack(AppRouter.HOME_TAB) else onBack() }

    fun movementPicked(movement: MovementLibraryItem, action: SessionEditAction) {
        if (action == SessionEditAction.Swap) viewModel.swapCurrentMovement(movement, viewModel.editScope)
    }

    if (viewModel.isWorkoutComplete) {
        WorkoutCompletedScreen(
            sessionId = viewModel.sessionId,
            workoutName = viewModel.workoutName,
            stats = viewModel.summaryStats,
            achievements = viewModel.summaryAchievements,
            rpeMode = SummaryRPEMode.Editable,
            onComplete = { rpe -> viewModel.saveSession(rpe); goHome() },
            onDismiss = { viewModel.saveSession(null); goHome() },
            ending = when {
                viewModel.endedEarly -> WorkoutEnding.ENDED_EARLY
                viewModel.celebratesCompletion -> WorkoutEnding.CELEBRATED
                else -> WorkoutEnding.ALREADY_CELEBRATED
            }
        )
        return
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        val topBar: @Composable () -> Unit = {
            SessionTopBar(
                workoutName = viewModel.workoutName,
                timerText = viewModel.timerText,
                onPlaylist = onBack,
                isMuted = viewModel.isMuted,
                onToggleMute = { viewModel.setMasterMuted(!viewModel.isMuted) },
                audioChannels = listOf(
                    SessionAudioChannel("video", "Exercise Video Audio", viewModel.isVideoAudioEnabled) { viewModel.setVideoAudioEnabled(!viewModel.isVideoAudioEnabled) },
                    SessionAudioChannel("voice", "Voice Cues", SessionSettings.intervalVoiceCuesEnabled) { SessionSettings.intervalVoiceCuesEnabled = !SessionSettings.intervalVoiceCuesEnabled },
                    SessionAudioChannel("beeps", "Countdown Beeps", SessionSettings.intervalCuesEnabled) { SessionSettings.intervalCuesEnabled = !SessionSettings.intervalCuesEnabled }
                ),
                onVoiceSettings = { showVoiceSettings = true },
                onEndWorkout = { viewModel.requestEndWorkout() },
                onDiscard = { showDiscardConfirm = true },
                progressPercent = if (viewModel.showsProgress) viewModel.completionPercent else null
            )
        }
        if (viewModel.isLoadingWorkout && viewModel.workoutTask.id.isEmpty()) {
            Box(Modifier.statusBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp)) { topBar() }
            Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                CircularProgressIndicator(color = Color.White)
                Text("Loading workout…", color = Color.White.copy(alpha = 0.8f), fontSize = 14.sp, modifier = Modifier.padding(top = 12.dp))
            }
        } else {
            SessionContent(viewModel, topBar, onInfo = { showMovementInfo = true }, onEdit = { action ->
                // Editing holds the workout; it stays held until the user resumes.
                viewModel.pauseSession()
                when (action) {
                    SessionEditAction.EditSets -> showSetsSheet = true
                    SessionEditAction.Remove -> showRemoveConfirm = true
                    SessionEditAction.SaveMyVersion -> showSaveVersionConfirm = true
                    else -> editAction = action
                }
            })
        }
    }

    // Universal Workout Logging (PRD v2.0 §2.3): opens over the guided workout; the workout + set timers keep running.
    if (viewModel.showLogSheet) key(viewModel.workoutTask.id) {
        UniversalLogSheet(viewModel.workoutTask, UniversalLogMode.INTERACTIVE, viewModel.logSheetSetNumber,
            doneHelper = viewModel.logHelperText, onDone = { viewModel.loggerDoneTapped() }) { viewModel.showLogSheet = false }
    }
    // Not keyed: the next exercise of the queue replaces this one inside the same sheet.
    viewModel.reviewLogTarget?.let { target ->
        UniversalLogSheet(target.task, UniversalLogMode.INTERACTIVE, target.setNumber,
            doneHelper = viewModel.logHelperText, onDone = { viewModel.loggerDoneTapped() }, onlySets = target.sets,
            header = if (viewModel.isRest && target.continues) { { LoggerRestBar(viewModel) } } else null) { viewModel.reviewLogTarget = null }
    }
    if (showVoiceSettings) VoiceCoachingSettingsSheet { showVoiceSettings = false }
    // Workout-end unconfirmed sets (Universal Logging §11.3).
    if (viewModel.showUnconfirmedSets) {
        UnconfirmedSetsSheet(
            items = viewModel.unconfirmedSetItems,
            onReview = { viewModel.reviewUnconfirmedSets() },
            onFinish = { viewModel.finishWithoutCompleting() },
            onDismiss = { viewModel.showUnconfirmedSets = false },
            onConfirm = { viewModel.confirmUnconfirmed(it) },
            onAllConfirmed = { viewModel.continueFinishAfterConfirming() }
        )
    }
    if (showMovementInfo) MovementInfoSheet(viewModel.intervalRunner?.currentExercise ?: viewModel.workoutTask) { showMovementInfo = false }
    editAction?.let { action ->
        ExerciseBrowserSheet(
            onSelect = { movement -> editAction = null; movementPicked(movement, action) },
            onCreateNew = { editAction = null; createAction = action },
            onDismiss = { editAction = null },
            pendingGroupType = null, pendingCount = 0,
            swapMode = action == SessionEditAction.Swap
        )
    }
    createAction?.let { action ->
        CreateExerciseSheet(onCreated = { movement -> createAction = null; movementPicked(movement, action) }, onDismiss = { createAction = null })
    }
    if (showSetsSheet) {
        // Sets × reps, or sets × time for a timed exercise (FTNSSLNK-512) — the new duration drives the set timer.
        val scope = viewModel.editScope
        SessionSetsEditorSheet(
            task = viewModel.workoutTask,
            minimumSets = viewModel.minimumSetCount,
            onSaveReps = { s, r -> viewModel.updateCurrentSets(s, r, scope) },
            onSaveDuration = { s, seconds, weight -> viewModel.updateCurrentDuration(s, seconds, weight, scope) },
            onDismiss = { showSetsSheet = false }
        )
    }
    if (showRemoveConfirm) {
        ConfirmDialog("Remove this exercise?",
            if (viewModel.editScope == SessionWorkoutEditor.Scope.PERMANENT) "${viewModel.workoutTask.name} will be removed from this workout."
            else "${viewModel.workoutTask.name} will be removed from this session. Your workout stays as it was.",
            "Remove", destructive = true,
            onConfirm = { showRemoveConfirm = false; viewModel.removeCurrentExercise(viewModel.editScope) },
            onDismiss = { showRemoveConfirm = false })
    }
    // Skipping more than one set asks first.
    viewModel.pendingSkip?.let { pending ->
        ConfirmDialog("${pending.action.title}?", pending.message, pending.action.title, destructive = true,
            onConfirm = { viewModel.confirmSkip(pending) }, onDismiss = { viewModel.pendingSkip = null })
    }
    if (viewModel.showEndConfirmation) {
        ConfirmDialog("End Workout?",
            "Your completed exercises and logged performance will be saved. Any remaining exercises will not be marked as completed.",
            "End Workout", destructive = true, cancelLabel = "Continue Workout",
            onConfirm = { viewModel.endWorkout() }, onDismiss = { viewModel.showEndConfirmation = false })
    }
    if (showSaveVersionConfirm) {
        ConfirmDialog("Save as my workout?", "Creates a personal copy of ${viewModel.workoutName} with your session changes.", "Save",
            onConfirm = { showSaveVersionConfirm = false; if (viewModel.saveMyVersion() != null) savedVersionMessage = "Saved to My Workouts. This session keeps running on the original." },
            onDismiss = { showSaveVersionConfirm = false })
    }
    savedVersionMessage?.let { msg -> ConfirmDialog("Saved", msg, "OK", onConfirm = { savedVersionMessage = null }, onDismiss = { savedVersionMessage = null }) }
    if (viewModel.showFinishConfirmation) FinishConfirmationDialog(viewModel.finishConfirmationMessage, onFinishAnyway = { viewModel.finishAnyway() }, onContinue = { viewModel.continueWorkout() })
    if (showDiscardConfirm) SessionDiscardDialog(viewModel.workoutName, onConfirm = { showDiscardConfirm = false; viewModel.discardSession { goHome() } }, onDismiss = { showDiscardConfirm = false })
}

@Composable
private fun SessionContent(viewModel: InteractiveSessionViewModel, topBar: @Composable () -> Unit, onInfo: () -> Unit, onEdit: (SessionEditAction) -> Unit) {
    @Suppress("UNUSED_VARIABLE") val tick = viewModel.tick
    val completion = viewModel.blockCompletion
    // A preparation or a recovery owns the screen; otherwise the video does.
    val showsCountdown = viewModel.isRest || viewModel.isIntervalRecovery
    Box(Modifier.fillMaxSize()) {
        VideoLayer(viewModel)
        if (viewModel.shouldHoldVideo && !viewModel.isRest) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.35f)))
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxWidth().height(160.dp).background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.55f), Color.Transparent))))
            Spacer(Modifier.weight(1f))
            Box(Modifier.fillMaxWidth().height(420.dp).background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.75f)))))
        }
        // Recoveries and preparation dim the upcoming exercise's video enough to read over, never enough to hide it.
        if (showsCountdown || completion != null) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = if (completion == null) 0.4f else 0.72f)))

        // Header → (countdown | completion | video) → exercise panel → what's waiting to be logged →
        // transport bar → the main action.
        Column(
            Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            topBar()
            if (viewModel.isVideoPaused) PausedBadge(Modifier.padding(top = 10.dp))
            if (completion != null) {
                IntervalCompletionView(completion, onLogMetrics = { viewModel.logBlockMetrics() }, onContinue = { viewModel.continueAfterBlock() })
                return@Column
            }
            if (showsCountdown) SessionCountdownStage(viewModel, Modifier.fillMaxWidth().weight(1f).padding(vertical = 10.dp)) else Spacer(Modifier.weight(1f))
            BottomStack(viewModel, showsCountdown, onInfo, onEdit)
        }

        // Celebrates over a screen that stays usable.
        if (completion != null && !completion.isSkipped) ConfettiView(listOf(ConfettiGold, ConfettiGold.copy(alpha = 0.7f), Color.White))
    }
}

@Composable
private fun BottomStack(viewModel: InteractiveSessionViewModel, showsCountdown: Boolean, onInfo: () -> Unit, onEdit: (SessionEditAction) -> Unit) {
    @Suppress("UNUSED_VARIABLE") val tick = viewModel.tick
    val runner = viewModel.intervalRunner
    // Hidden when the menu would open empty (FTNSSLNK-515).
    val menu: (@Composable () -> Unit)? = if (!viewModel.hasEditMenuItems) null else ({
        SessionEditMenu(viewModel.workoutTask.isMovement, viewModel.canSwapCurrentMovement, viewModel.canEditCurrentSets, viewModel.editCurrentSetsTitle,
            viewModel.canRemoveCurrentExercise, viewModel.isWorkoutEditable, viewModel.hasSessionOnlyEdits,
            isSessionOnly = viewModel.editScope == SessionWorkoutEditor.Scope.SESSION_ONLY, onAction = onEdit)
    })
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        when {
            showsCountdown -> SessionUpNextPanel(viewModel)
            runner != null -> IntervalOverlayView(runner, viewModel.tick, viewModel.currentSideLabel, viewModel.phaseLabelText, viewModel.isPanelCollapsed,
                onTogglePanel = { viewModel.togglePanel() }, onInfo = onInfo, menu = menu) { viewModel.resyncClocks() }
            else -> SessionInfoStrip(viewModel, onInfo, menu)
        }
        val pending = viewModel.pendingRestLogs
        if (pending.isNotEmpty()) PendingLogCard(pending) { viewModel.logPendingRestSets() }
        SessionTransportBar(viewModel)
        if (runner == null) SessionDockView(viewModel)
    }
}

/** Full-bleed background: the demo video (held per `shouldHoldVideo`), the rest thumbnail, or the recovery movement. */
@Composable
private fun VideoLayer(viewModel: InteractiveSessionViewModel) {
    @Suppress("UNUSED_VARIABLE") val tick = viewModel.tick
    val runner = viewModel.intervalRunner
    val task = viewModel.workoutTask
    if (runner != null) {
        val lead = runner.leadTask
        val recovery = runner.phase == IntervalPhase.REST && runner.emomPlan == null && lead?.restType == RestType.ACTIVE_RECOVERY
        val recoveryVideo = lead?.effectiveRestMovementVideoId
        // Work shows its own exercise, a recovery the one coming up; the final recovery stays on the last exercise.
        val isRecovering = runner.phase == IntervalPhase.REST || runner.phase == IntervalPhase.BETWEEN_SETS_REST
        val exercise = if (isRecovering) runner.nextExercise ?: runner.currentExercise else runner.currentExercise
        when {
            recovery && lead != null && recoveryVideo != null && lead.isEffectiveRestMovementVideoReady ->
                MovementPlayer(recoveryVideo, lead.effectiveRestMovementVideoStatus, lead.restMovementThumbnailId, paused = viewModel.isVideoPaused, muted = viewModel.isVideoMuted)
            recovery && lead?.restMovementThumbnailId != null -> FLImageView(ref = MediaRef.MovementThumbnail(lead.restMovementThumbnailId), modifier = Modifier.fillMaxSize())
            exercise?.effectiveMovementVideoId != null ->
                MovementPlayer(exercise.effectiveMovementVideoId!!, exercise.effectiveMovementVideoStatus, exercise.movementThumbnailId, paused = viewModel.shouldHoldVideo, muted = viewModel.isVideoMuted)
            else -> Box(Modifier.fillMaxSize().background(Color(0xFF1F2937)))
        }
        return
    }
    if (viewModel.isRest && !viewModel.isPreparing) {
        // Recovery plays the exercise coming up; active recovery shows its own movement.
        val next = viewModel.restVideoTask?.takeUnless { task.isRest && task.restType == RestType.ACTIVE_RECOVERY }
        val nextVideo = next?.effectiveMovementVideoId
        if (next != null && nextVideo != null) {
            MovementPlayer(nextVideo, next.effectiveMovementVideoStatus, next.movementThumbnailId, paused = viewModel.shouldHoldVideo, muted = viewModel.isVideoMuted)
            return
        }
        // Without a picture the stage stays dark: the placeholder is a light grey, too bright for the white text.
        val picture = viewModel.restBackgroundMediaId
        if (picture != null) FLImageView(ref = MediaRef.MovementThumbnail(picture), modifier = Modifier.fillMaxSize())
        else Box(Modifier.fillMaxSize().background(Color(0xFF1F2937)))
        return
    }
    val videoId = task.effectiveMovementVideoId
    if (videoId != null) MovementPlayer(videoId, task.effectiveMovementVideoStatus, task.movementThumbnailId, paused = viewModel.shouldHoldVideo, muted = viewModel.isVideoMuted)
    else Box(Modifier.fillMaxSize().background(Color(0xFF1F2937)))
}

@Composable
private fun MovementPlayer(videoId: String, status: com.fitnesslink.fit.model.api.MuxStatus?, thumbnailId: String?, paused: Boolean, muted: Boolean) {
    MuxVideoPlayer(
        ref = MediaRef.MovementVideo(videoId),
        modifier = Modifier.fillMaxSize(),
        loop = true, fill = true, muted = muted, paused = paused,
        videoStatus = status?.let { com.fitnesslink.fit.media.MuxStatus.valueOf(it.name) },
        posterRef = thumbnailId?.let { MediaRef.MovementThumbnail(it) }
    )
}

/** A phone or VoIP call is ringing or under way. */
private fun isInCall(context: Context): Boolean =
    ((context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager)?.mode ?: AudioManager.MODE_NORMAL) != AudioManager.MODE_NORMAL

/**
 * Translucent exercise panel above the transport bar (port of iOS `SessionInfoStrip`).
 *
 * Expanded, top to bottom: phase and the collapse chevron; SUPERSET / CIRCUIT; the exercise name with
 * its info button; set / round and side, stopwatch and the exercise menu; the target; the programmed
 * weight and last time, when there are any; the coach note.
 *
 * Collapsed, only what is needed mid-set: set / round, side, reps or countdown, and the chevron to
 * open it again.
 */
@Composable
private fun SessionInfoStrip(viewModel: InteractiveSessionViewModel, onInfo: () -> Unit, menu: (@Composable () -> Unit)?) {
    @Suppress("UNUSED_VARIABLE") val tick = viewModel.tick
    val task = viewModel.workoutTask
    Column(Modifier.fillMaxWidth().sessionPanel().animateContentSize().padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (viewModel.isPanelCollapsed) {
            CollapsedStrip(viewModel)
            return@Column
        }
        PanelPhaseRow(viewModel.phaseLabelText) { viewModel.togglePanel() }
        SessionDivider()
        if (!task.isMovement) return@Column

        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            groupName(task)?.let { FitText(it, FLPrimary, 14.sp, FontWeight.ExtraBold, letterSpacing = 0.5.sp) }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FitText(task.name, Color.White, 22.sp, FontWeight.Bold, Modifier.weight(1f, fill = false), maxLines = 2, minScale = 0.75f)
                if (task.movementId != null) SessionInfoButton(onInfo)
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val side = viewModel.currentSide?.let { if (it == ExerciseSide.RIGHT) "RIGHT" else "LEFT" }
            Box(Modifier.weight(1f)) { SetHeadline(listOfNotNull(viewModel.panelPositionText, side).joinToString(" · "), viewModel.currentSetNumber) }
            val setTimer = viewModel.setTimerText
            Row(Modifier.clearAndSetSemantics { contentDescription = "Set timer $setTimer" }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                Icon(Icons.Outlined.Timer, contentDescription = null, tint = Color.White, modifier = Modifier.size(20.dp))
                Text(setTimer, color = Color.White, fontSize = 18.sp, lineHeight = 22.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false, style = TabularFigures)
            }
            menu?.invoke()
        }
        // Last session's weight (FTNSSLNK-408 / -430): what the user needs mid-set.
        val previous = remember(task.id, viewModel.actualSetLogs[task.id]?.size) { viewModel.previousWeight }
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            viewModel.currentWorkTarget?.let { FitText(it, OrangeTheme, 28.sp, FontWeight.ExtraBold) }
            viewModel.currentProgrammedWeight?.let { Text("$it · Programmed", color = OrangeTheme, fontSize = 15.sp, lineHeight = 19.sp, fontWeight = FontWeight.Bold) }
            previous?.let { Text(it.lastTimeLine, color = Color.White.copy(alpha = 0.8f), fontSize = 13.sp, lineHeight = 17.sp, fontWeight = FontWeight.Medium) }
        }
        if (!task.instructions.isNullOrBlank()) {
            SessionDivider()
            SessionNoteCard(task.instructions, label = "NOTES", maxLines = 2, isBordered = false)
        }
    }
}

/** `SUPERSET` / `CIRCUIT`, or the name the coach gave the group. */
private fun groupName(task: WorkoutTask): String? {
    if (!task.isSuperset && !task.isCircuit) return null
    return task.advancedMovement.trim().uppercase(Locale.US).ifEmpty { if (task.isSuperset) "SUPERSET" else "CIRCUIT" }
}

@Composable
@NonSkippableComposable
private fun CollapsedStrip(viewModel: InteractiveSessionViewModel) {
    val side = viewModel.currentSideLabel
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        if (side != null) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                CollapsedPosition(viewModel)
                CollapsedTarget(viewModel, side)
            }
        } else {
            Row(Modifier.weight(1f).heightIn(min = 28.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                CollapsedPosition(viewModel)
                Box(Modifier.width(1.dp).height(22.dp).background(Color.White.copy(alpha = 0.35f)))
                CollapsedTarget(viewModel, null)
            }
        }
        PanelChevron(isCollapsed = true) { viewModel.togglePanel() }
    }
}

@Composable
@NonSkippableComposable
private fun CollapsedPosition(viewModel: InteractiveSessionViewModel) =
    Text(viewModel.panelPositionText, color = Color.White, fontSize = 18.sp, lineHeight = 22.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, softWrap = false, style = TabularFigures)

/** A timed set shows what is left of it; a rep set its target. */
@Composable
@NonSkippableComposable
private fun CollapsedTarget(viewModel: InteractiveSessionViewModel, side: String?) {
    val target = viewModel.currentWorkTarget
    val isTimed = viewModel.setTimerCountsDown || target == null
    val text = listOfNotNull(side?.uppercase(Locale.US), if (isTimed) viewModel.setTimerText else target).joinToString(" · ")
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        if (isTimed) {
            Icon(Icons.Outlined.Timer, contentDescription = null, tint = Color.White, modifier = Modifier.size(21.dp))
            Text(text, color = OrangeTheme, fontSize = 20.sp, lineHeight = 24.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, softWrap = false, style = TabularFigures)
        } else FitText(text, OrangeTheme, 20.sp, FontWeight.ExtraBold)
    }
}

/** Scales up briefly when the set number changes, so a no-rest advance is unmistakable (FTNSSLNK-423). */
@Composable
private fun SetHeadline(text: String, setNumber: Int) {
    val pulse = remember { Animatable(1f) }
    var shown by remember { mutableStateOf(setNumber) }
    LaunchedEffect(setNumber) {
        if (shown == setNumber) return@LaunchedEffect
        shown = setNumber
        pulse.animateTo(1.12f, spring(dampingRatio = 0.6f))
        pulse.animateTo(1f)
    }
    FitText(text, Color.White, 16.sp, FontWeight.ExtraBold, style = TabularFigures,
        modifier = Modifier.graphicsLayer { scaleX = pulse.value; scaleY = pulse.value; transformOrigin = TransformOrigin(0f, 0.5f) })
}
