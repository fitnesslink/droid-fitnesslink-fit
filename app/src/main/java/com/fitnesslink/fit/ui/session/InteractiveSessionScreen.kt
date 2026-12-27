package com.fitnesslink.fit.ui.session

import android.content.Context
import android.media.AudioManager
import android.os.Build
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.viewmodel.compose.viewModel
import com.fitnesslink.fit.media.MediaRef
import com.fitnesslink.fit.model.IntervalPhase
import com.fitnesslink.fit.model.MovementLibraryItem
import com.fitnesslink.fit.model.RestType
import com.fitnesslink.fit.model.WorkoutTask
import com.fitnesslink.fit.session.AudioCueService
import com.fitnesslink.fit.session.InteractiveCheckpointStore
import com.fitnesslink.fit.session.SessionTransitionEngine.RestKind
import com.fitnesslink.fit.session.SessionSettings
import com.fitnesslink.fit.session.SummaryRPEMode
import com.fitnesslink.fit.ui.components.FLImageView
import com.fitnesslink.fit.ui.navigation.AppRouter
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
        if (viewModel.isLoadingWorkout && viewModel.workoutTask.id.isEmpty()) {
            Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                CircularProgressIndicator(color = Color.White)
                Text("Loading workout…", color = Color.White.copy(alpha = 0.8f), fontSize = 14.sp, modifier = Modifier.padding(top = 12.dp))
            }
        } else {
            SessionContent(viewModel, onInfo = { showMovementInfo = true }, onEdit = { action ->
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

        SessionTopBar(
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
            progressPercent = if (viewModel.showsProgress) viewModel.completionPercent else null,
            modifier = Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(horizontal = 20.dp, vertical = 8.dp)
        )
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
    if (showMovementInfo) MovementInfoSheet(viewModel.workoutTask) { showMovementInfo = false }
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
private fun SessionContent(viewModel: InteractiveSessionViewModel, onInfo: () -> Unit, onEdit: (SessionEditAction) -> Unit) {
    @Suppress("UNUSED_VARIABLE") val tick = viewModel.tick
    val pausedInset = if (viewModel.isVideoPaused) 34.dp else 0.dp
    Box(Modifier.fillMaxSize()) {
        VideoLayer(viewModel)
        // White text over whatever is behind the countdown screens, a missing picture included.
        if (viewModel.isRest) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.8f)))
        if (viewModel.shouldHoldVideo && !viewModel.isRest) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.35f)))
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxWidth().height(160.dp).background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.55f), Color.Transparent))))
            Spacer(Modifier.weight(1f))
            Box(Modifier.fillMaxWidth().height(420.dp).background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.75f)))))
        }
        if (viewModel.isVideoPaused) PausedBadge(Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 98.dp))

        if (viewModel.isRest) {
            Box(Modifier.fillMaxSize().statusBarsPadding().padding(top = 104.dp + pausedInset, bottom = 176.dp).verticalScroll(rememberScrollState()), contentAlignment = Alignment.TopCenter) {
                RestTextView(
                    task = viewModel.workoutTask,
                    isTransientRest = viewModel.activeRestKind != null,
                    isGetReady = viewModel.isPreparing,
                    upNext = viewModel.upNext,
                    prescription = if (viewModel.isPreparing) viewModel.preparationPrescription else null,
                    coachingCue = if (viewModel.isPreparing) viewModel.workoutTask.instructions else null,
                    phaseChange = if (viewModel.isPreparing) viewModel.pendingPhaseChange else viewModel.restPhaseChange,
                    block = viewModel.preparationBlock,
                    secondsRemaining = viewModel.countdownSecondsRemaining,
                    totalSeconds = viewModel.countdownTotalSeconds,
                    phaseName = if (viewModel.isPreparing) viewModel.currentPhaseName else null,
                    upNextStructureLabel = if (viewModel.isPreparing) null else viewModel.restUpNextStructureLabel,
                    upNextPrescription = if (viewModel.isPreparing) null else viewModel.restUpNextPrescription,
                    upNextNote = if (viewModel.isPreparing) null else viewModel.restUpNextNote,
                    upNextPosition = if (viewModel.isPreparing) null else viewModel.restUpNextPosition,
                    upNextWeight = if (viewModel.isPreparing) null else viewModel.restUpNextWeight,
                    isSwitchingSides = viewModel.activeRestKind == RestKind.BETWEEN_SIDES
                )
            }
        }

        val completion = viewModel.blockCompletion
        if (completion != null) {
            IntervalCompletionView(completion, onLogMetrics = { viewModel.logBlockMetrics() }, onContinue = { viewModel.continueAfterBlock() })
            return@Box
        }

        // Bottom chrome: the exercise or interval panel (which carries the phase) → what's next / what's
        // waiting to be logged → transport bar → the main action. Preparation and rest name the exercise
        // on their own screens.
        Column(Modifier.align(Alignment.BottomCenter).padding(horizontal = 16.dp).padding(bottom = 34.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            val runner = viewModel.intervalRunner
            if (!viewModel.isPreparing) {
                if (runner != null) {
                    IntervalOverlayView(runner, viewModel.tick, viewModel.currentSideLabel, viewModel.phaseLabelText, viewModel.isPanelCollapsed,
                        onTogglePanel = { viewModel.togglePanel() }) { viewModel.resyncClocks() }
                } else if (!viewModel.isRest) SessionInfoStrip(viewModel, onInfo, onEdit)
            }
            val upNext = viewModel.upNext
            if (viewModel.showsUpNextCard && upNext != null) UpNextCard(upNext) { viewModel.getNextExercise() }
            val pending = viewModel.pendingRestLogs
            if (pending.isNotEmpty()) PendingLogCard(pending) { viewModel.logPendingRestSets() }
            SessionTransportBar(viewModel)
            if (runner == null) SessionDockView(viewModel)
        }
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
        FLImageView(ref = viewModel.restBackgroundMediaId?.let { MediaRef.MovementThumbnail(it) }, modifier = Modifier.fillMaxSize())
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
 * Expanded, top to bottom: phase and the collapse chevron; the group badge; the exercise name with
 * its info button; set / round, side, stopwatch and the edit menu; the target; the programmed weight,
 * when there is one; last time, when there is history; the coach note.
 *
 * Collapsed, only what is needed mid-set: set / round, reps or countdown, side, and the chevron to
 * open it again.
 */
@Composable
private fun SessionInfoStrip(viewModel: InteractiveSessionViewModel, onInfo: () -> Unit, onEdit: (SessionEditAction) -> Unit) {
    @Suppress("UNUSED_VARIABLE") val tick = viewModel.tick
    val task = viewModel.workoutTask
    val side = viewModel.currentSideLabel?.uppercase(Locale.US)
    val target = viewModel.currentWorkTarget
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Color.Black.copy(alpha = 0.5f)).animateContentSize().padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        if (viewModel.isPanelCollapsed) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(viewModel.collapsedPositionText, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Black, maxLines = 1)
                // A timed set shows what is left of it; a rep set its target.
                Text(if (viewModel.setTimerCountsDown) viewModel.setTimerText else target ?: viewModel.setTimerText,
                    color = OrangeTheme, fontSize = 17.sp, fontWeight = FontWeight.Black, maxLines = 1)
                side?.let { Text(it, color = Color.White.copy(alpha = 0.85f), fontSize = 13.sp, fontWeight = FontWeight.Black, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                Spacer(Modifier.weight(1f))
                PanelChevron(isCollapsed = true) { viewModel.togglePanel() }
            }
            return@Column
        }
        val previous = remember(task.id, viewModel.actualSetLogs[task.id]?.size) { if (task.isMovement) viewModel.previousWeight else null }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(viewModel.phaseLabelText ?: "", color = Color.White.copy(alpha = 0.75f), fontSize = 11.sp, fontWeight = FontWeight.Black, letterSpacing = 1.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            PanelChevron(isCollapsed = false) { viewModel.togglePanel() }
        }
        if (task.isSuperset || task.isCircuit) WorkoutControlTopView(task, viewModel.currentRound)
        if (!task.isMovement) return@Column

        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(task.name, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Black, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
            if (task.movementId != null) Icon(Icons.Filled.Info, contentDescription = "Movement info", tint = Color.White.copy(alpha = 0.9f), modifier = Modifier.size(20.dp).clickable { onInfo() })
        }
        // A group's round is in its badge and a single set has no counter; then the target takes the
        // counter's place beside the timer.
        val headline = viewModel.setHeadlineText ?: side
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.weight(1f)) {
                if (headline != null) SetHeadline(headline, viewModel.currentSetNumber) else target?.let { TargetText(it) }
            }
            SetTimerLabel(viewModel.setTimerText, viewModel.setTimerCountsDown)
            // Hidden when the menu would open empty (FTNSSLNK-515).
            if (viewModel.hasEditMenuItems) {
                SessionEditMenu(task.isMovement, viewModel.canSwapCurrentMovement, viewModel.canEditCurrentSets, viewModel.editCurrentSetsTitle,
                    viewModel.canRemoveCurrentExercise, viewModel.isWorkoutEditable, viewModel.hasSessionOnlyEdits,
                    isSessionOnly = viewModel.editScope == SessionWorkoutEditor.Scope.SESSION_ONLY, onAction = onEdit)
            }
        }
        if (headline != null) target?.let { TargetText(it) }
        viewModel.currentProgrammedWeight?.let { weight ->
            Text(buildAnnotatedString {
                withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(weight) }
                withStyle(SpanStyle(color = Color.White.copy(alpha = 0.75f), fontSize = 13.sp)) { append(" · Programmed") }
            }, color = Color.White, fontSize = 14.sp)
        }
        previous?.let { Text(it.lastTimeLine, color = Color.White.copy(alpha = 0.85f), fontSize = 12.sp, fontWeight = FontWeight.SemiBold) }
        if (!task.instructions.isNullOrBlank()) {
            HorizontalDivider(color = Color.White.copy(alpha = 0.2f))
            SessionNoteCard(task.instructions, label = "NOTES", maxLines = 2, isBordered = false)
        }
    }
}

@Composable
private fun TargetText(text: String) =
    Text(text, color = OrangeTheme, fontSize = 20.sp, fontWeight = FontWeight.Black, letterSpacing = 0.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)

/** Scales up briefly when the set number changes, so a no-rest advance is unmistakable (FTNSSLNK-423). */
@Composable
private fun SetHeadline(text: String, setNumber: Int) {
    val pulse = remember { Animatable(1f) }
    var shown by remember { mutableStateOf(setNumber) }
    LaunchedEffect(setNumber) {
        if (shown == setNumber) return@LaunchedEffect
        shown = setNumber
        pulse.animateTo(1.15f, spring(dampingRatio = 0.6f))
        pulse.animateTo(1f)
    }
    Text(text, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Black, maxLines = 1, overflow = TextOverflow.Ellipsis,
        modifier = Modifier.graphicsLayer { scaleX = pulse.value; scaleY = pulse.value; transformOrigin = TransformOrigin(0f, 0.5f) })
}
