package com.fitnesslink.fit.ui.workout

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.FormatListBulleted
import androidx.compose.material.icons.filled.Save
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.fitnesslink.fit.ui.navigation.AppRoute
import com.fitnesslink.fit.ui.navigation.AppRouter
import com.fitnesslink.fit.ui.theme.FLPrimary
import com.fitnesslink.fit.ui.theme.FLTheme
import com.fitnesslink.fit.ui.workout.builder.BuildEmptyState
import com.fitnesslink.fit.ui.workout.builder.BuilderPrimaryButton
import com.fitnesslink.fit.ui.workout.builder.BuilderSaveState
import com.fitnesslink.fit.ui.workout.builder.BuilderSecondaryButton
import com.fitnesslink.fit.ui.workout.builder.BuilderStepHeader
import com.fitnesslink.fit.ui.workout.builder.BuilderSummaryCard
import com.fitnesslink.fit.ui.workout.builder.BuilderToast
import com.fitnesslink.fit.ui.workout.builder.BuilderWorkoutStructure
import com.fitnesslink.fit.ui.workout.builder.CreateWorkoutStepContent
import com.fitnesslink.fit.ui.workout.builder.GroupSelectionBar
import com.fitnesslink.fit.ui.workout.builder.MoveToPhaseSheet
import com.fitnesslink.fit.ui.workout.builder.RestProgrammingSheet
import com.fitnesslink.fit.ui.workout.builder.ReviewWorkoutContent
import com.fitnesslink.fit.ui.workout.builder.SaveErrorBanner
import com.fitnesslink.fit.ui.workout.builder.TrainingFocusSheet
import com.fitnesslink.fit.ui.workout.builder.WorkoutDetailsForm
import com.fitnesslink.fit.ui.workout.builder.WorkoutDetailsHeader
import com.fitnesslink.fit.ui.workout.builder.WorkoutDetailsSheet
import com.fitnesslink.fit.viewmodel.WorkoutBuilderStep
import com.fitnesslink.fit.viewmodel.WorkoutEditorViewModel
import com.fitnesslink.fit.viewmodel.addStandardPhase
import com.fitnesslink.fit.viewmodel.attachPhase
import com.fitnesslink.fit.viewmodel.cancelGrouping
import com.fitnesslink.fit.viewmodel.discardUnsavedChanges
import com.fitnesslink.fit.viewmodel.ensureExercisesPhase
import com.fitnesslink.fit.viewmodel.expandAllPhases
import com.fitnesslink.fit.viewmodel.saveBlockingMessage
import com.fitnesslink.fit.viewmodel.setTrainingFocus
import com.fitnesslink.fit.workouts.WorkoutStore
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Workout Builder (Master Workout PRD §5, §8, §9, §19–21; mock p1–p3, p7,
 * p11). ONE screen with a step state sharing one [WorkoutEditorViewModel]
 * draft: Create a Workout (name + Training Focus + Generate with AI) →
 * Workout Details (Optional) → Build (summary card, phase cards, Review
 * Full Workout) → Review Workout (same editable phase cards, Save & Close).
 * Editing an existing workout opens at Build titled "Edit Workout" with no
 * step counter (SAVE-11). Builder logic lives in WorkoutEditorViewModelBuilder.kt.
 *
 * @param seedPrompt opens the Generate sheet pre-filled (new workouts only)
 * @param initialMovementId drops this movement into an Exercises phase of a new workout
 * @param onSaved sheet presenters that need the saved workout's id (fires on Save & Close)
 */
@Composable
fun WorkoutEditorScreen(
    workoutId: String?,
    onBack: () -> Unit,
    seedPrompt: String? = null,
    initialMovementId: String? = null,
    onSaved: ((String) -> Unit)? = null
) {
    val viewModel: WorkoutEditorViewModel = viewModel()
    val scope = rememberCoroutineScope()
    val workout = viewModel.workout
    val startedAsNew = workoutId == null

    var step by rememberSaveable { mutableStateOf(if (startedAsNew) WorkoutBuilderStep.CREATE else WorkoutBuilderStep.BUILD) }
    var didLoad by rememberSaveable { mutableStateOf(false) }
    var showUnsavedAlert by remember { mutableStateOf(false) }
    var showAddPhase by remember { mutableStateOf(false) }
    var addRestPhaseIndex by remember { mutableStateOf<Int?>(null) }
    var showGenerate by remember { mutableStateOf(false) }
    var showFocusSheet by remember { mutableStateOf(false) }
    var showDetailsSheet by remember { mutableStateOf(false) }
    var validationMessage by remember { mutableStateOf<String?>(null) }
    var addPhaseError by remember { mutableStateOf<String?>(null) }
    var lastSaveClosed by remember { mutableStateOf(false) }
    var showForkPrompt by remember { mutableStateOf(false) }
    var forkFailedMessage by remember { mutableStateOf<String?>(null) }
    var isForking by remember { mutableStateOf(false) }

    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri: Uri? ->
        uri?.let { viewModel.pickImage(it) }
    }
    val pickImage = { photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }

    LaunchedEffect(workoutId) {
        if (didLoad) return@LaunchedEffect // configuration change: keep the in-memory draft
        didLoad = true
        if (workoutId != null) {
            viewModel.loadExistingWorkout(workoutId)
            if (viewModel.isReadOnlySource) showForkPrompt = true
        } else {
            viewModel.createNewWorkout()
            if (initialMovementId != null) {
                // New workouts have no phases (WB-06): attach Exercises for the starting exercise.
                viewModel.ensureExercisesPhase()
                viewModel.prefillInitialMovement(initialMovementId)
            }
            if (seedPrompt != null) showGenerate = true
        }
    }

    LaunchedEffect(viewModel.toastMessage) {
        if (viewModel.toastMessage != null) { delay(2_000); viewModel.toastMessage = null }
    }

    fun goTo(target: WorkoutBuilderStep) {
        if (target == WorkoutBuilderStep.REVIEW) viewModel.expandAllPhases()
        step = target
    }

    fun requestClose() {
        if (viewModel.isDirty) showUnsavedAlert = true else onBack()
    }

    /** Save (stay) / Save & Close (PRD §21): validate, persist, then toast or hand off; failures keep the draft + Retry. */
    fun performSave(closeAfter: Boolean) {
        if (viewModel.isSaving) return
        viewModel.saveBlockingMessage?.let { validationMessage = it; return }
        lastSaveClosed = closeAfter
        val previousSaved = viewModel.lastSavedWorkout
        val wasNew = viewModel.isNewWorkout
        val job = viewModel.save()
        scope.launch {
            job.join()
            if (viewModel.saveErrorIsFatal) {
                // Not persisted: keep the draft dirty and Discard pointing at the real last save.
                viewModel.lastSavedWorkout = previousSaved
                viewModel.isDirty = true
                return@launch
            }
            if (!closeAfter) {
                if (viewModel.saveErrorMessage == null) viewModel.toastMessage = "Workout saved"
                return@launch
            }
            val savedId = viewModel.workout.id
            when {
                onSaved != null -> { onSaved(savedId); onBack() }
                !wasNew -> onBack()
                !AppRouter.replaceTop(AppRoute.WorkoutDetail.createRoute(savedId)) -> onBack()
            }
        }
    }

    BackHandler {
        when {
            viewModel.groupingPhaseIndex != null -> viewModel.cancelGrouping()
            step == WorkoutBuilderStep.REVIEW -> step = WorkoutBuilderStep.BUILD
            step == WorkoutBuilderStep.DETAILS -> step = WorkoutBuilderStep.CREATE
            step == WorkoutBuilderStep.BUILD && startedAsNew -> step = WorkoutBuilderStep.DETAILS
            else -> requestClose()
        }
    }

    // MARK: Sheets

    if (viewModel.showExerciseBrowser) {
        ExerciseBrowserSheet(
            onSelect = { viewModel.addExerciseFromBrowser(it, viewModel.activePhaseIndex) },
            onCreateNew = { viewModel.showExerciseBrowser = false; viewModel.clearBrowserAdds(); viewModel.showCreateExercise = true },
            onDismiss = { viewModel.showExerciseBrowser = false; viewModel.finalizePendingGroup(); viewModel.clearBrowserAdds() },
            pendingGroupType = viewModel.pendingGroupType,
            pendingCount = viewModel.pendingGroupTaskIds.size,
            onDone = { viewModel.showExerciseBrowser = false; viewModel.finalizePendingGroup(); viewModel.clearBrowserAdds() },
            // FTNSSLNK-513: re-tapping a green-checked row takes the immediate add back out.
            onDeselect = { viewModel.undoBrowserAdd(it.id) }
        )
    }
    if (viewModel.showCreateExercise) {
        CreateExerciseSheet(
            onCreated = { viewModel.addExercise(it, viewModel.activePhaseIndex); viewModel.showCreateExercise = false },
            onDismiss = { viewModel.showCreateExercise = false }
        )
    }
    viewModel.replaceExerciseTaskId?.let { targetId ->
        ExerciseBrowserSheet(
            onSelect = { viewModel.replaceMovement(targetId, it); viewModel.replaceExerciseTaskId = null },
            onCreateNew = {},
            onDismiss = { viewModel.replaceExerciseTaskId = null },
            pendingGroupType = null, pendingCount = 0,
            mode = BrowserMode.Single("Replace Exercise"),
            swapMode = true
        )
    }
    // Recovery picker for loose rest rows (interval leads present it from inside IntervalEditSheet).
    viewModel.restMovementPickerTaskId?.let { targetId ->
        val isIntervalLead = workout.phases.any { p -> p.taskRows.any { it.isInterval && it.task?.id == targetId } }
        if (!isIntervalLead) {
            ExerciseBrowserSheet(
                onSelect = { viewModel.updateRestMovement(targetId, it); viewModel.restMovementPickerTaskId = null },
                onCreateNew = {},
                onDismiss = { viewModel.restMovementPickerTaskId = null },
                pendingGroupType = null, pendingCount = 0,
                mode = BrowserMode.Single("Recovery Exercise")
            )
        }
    }
    if (viewModel.showIntervalModePicker) {
        IntervalModePickerSheet(
            onPick = { viewModel.completeIntervalModePick(it) },
            onCancel = { viewModel.cancelPendingGroup() }
        )
    }
    if (showAddPhase) {
        PhasePickerSheet(
            alreadyAttachedIds = viewModel.attachedPhaseIds,
            attachedPhaseNames = workout.phases.map { it.name },
            onPickStandard = { entry -> scope.launch { viewModel.addStandardPhase(entry)?.let { addPhaseError = it } } },
            onPick = { viewModel.attachPhase(it) },
            onPickTemplate = { template -> scope.launch { viewModel.insertPhaseTemplate(template) } },
            onDismiss = { showAddPhase = false }
        )
    }
    addRestPhaseIndex?.let { phaseIndex ->
        RestProgrammingSheet(
            initialSeconds = 60, title = "Rest Between Exercises", confirmLabel = "Add",
            onConfirm = { viewModel.addRestToPhase(phaseIndex, it); addRestPhaseIndex = null },
            onDismiss = { addRestPhaseIndex = null }
        )
    }
    if (showGenerate) {
        GenerateWorkoutSheet(
            seedPrompt = seedPrompt,
            onApprove = {
                viewModel.applyGenerated(it)
                showGenerate = false
                // The generated structure is ready to review in Build.
                if (step.number < WorkoutBuilderStep.BUILD.number) step = WorkoutBuilderStep.BUILD
            },
            onDismiss = { showGenerate = false }
        )
    }
    if (showFocusSheet) {
        TrainingFocusSheet(initial = workout.trainingFocus, onApply = { viewModel.setTrainingFocus(it) }, onDismiss = { showFocusSheet = false })
    }
    if (showDetailsSheet) {
        WorkoutDetailsSheet(viewModel, onPickImage = pickImage, onDismiss = { showDetailsSheet = false })
    }
    viewModel.moveToPhaseContext?.let { context ->
        MoveToPhaseSheet(context, viewModel, onDismiss = { viewModel.moveToPhaseContext = null })
    }

    // MARK: Alerts

    if (showUnsavedAlert) {
        AlertDialog(
            onDismissRequest = { showUnsavedAlert = false },
            title = { Text("Unsaved Changes") },
            text = { Text("You have unsaved changes to your workout. Would you like to save your progress before leaving?") },
            confirmButton = {
                Column(horizontalAlignment = Alignment.End) {
                    TextButton(onClick = { showUnsavedAlert = false; performSave(closeAfter = true) }) {
                        Text("Save & Close", color = FLPrimary, fontWeight = FontWeight.SemiBold)
                    }
                    TextButton(onClick = { showUnsavedAlert = false }) { Text("Continue Editing", color = FLTheme.colors.textPrimary) }
                    TextButton(onClick = { showUnsavedAlert = false; viewModel.discardUnsavedChanges(); onBack() }) {
                        Text("Discard Changes", color = FLTheme.colors.danger)
                    }
                }
            }
        )
    }
    validationMessage?.let { msg ->
        AlertDialog(
            onDismissRequest = { validationMessage = null },
            title = { Text("Can't Save Yet") }, text = { Text(msg) },
            confirmButton = { TextButton(onClick = { validationMessage = null }) { Text("OK") } }
        )
    }
    addPhaseError?.let { msg ->
        AlertDialog(
            onDismissRequest = { addPhaseError = null },
            title = { Text("Couldn't Add Phase") }, text = { Text(msg) },
            confirmButton = { TextButton(onClick = { addPhaseError = null }) { Text("OK") } }
        )
    }
    if (showForkPrompt) {
        AlertDialog(
            onDismissRequest = { showForkPrompt = false; onBack() },
            title = { Text("Customize This Workout?") },
            text = { Text("This workout is read-only. We'll save your own editable copy — the original stays unchanged.") },
            confirmButton = {
                TextButton(onClick = {
                    showForkPrompt = false
                    val sourceId = workoutId ?: return@TextButton
                    scope.launch {
                        isForking = true
                        try {
                            val forked = WorkoutStore.customizeFork(sourceId)
                            viewModel.loadExistingWorkout(forked.id)
                        } catch (e: Exception) {
                            forkFailedMessage = WorkoutStore.forkFailureMessage(e)
                        } finally {
                            isForking = false
                        }
                    }
                }) { Text("Create My Copy") }
            },
            dismissButton = { TextButton(onClick = { showForkPrompt = false; onBack() }) { Text("Cancel") } }
        )
    }
    forkFailedMessage?.let { msg ->
        AlertDialog(
            onDismissRequest = { forkFailedMessage = null; onBack() },
            title = { Text("Couldn't Customize") }, text = { Text(msg) },
            confirmButton = { TextButton(onClick = { forkFailedMessage = null; onBack() }) { Text("OK") } }
        )
    }

    // MARK: Body

    val isReview = step == WorkoutBuilderStep.REVIEW
    val showsSave = step == WorkoutBuilderStep.BUILD || isReview
    val isGrouping = viewModel.groupingPhaseIndex != null

    Box(modifier = Modifier.fillMaxSize().background(FLTheme.colors.background)) {
        Column(modifier = Modifier.fillMaxSize().imePadding()) {
            BuilderStepHeader(
                title = when {
                    isReview -> "Review Workout"
                    startedAsNew -> "Create a Workout"
                    else -> "Edit Workout"
                },
                step = if (startedAsNew) step else null,
                showsBack = isReview,
                onLeading = { if (isReview) step = WorkoutBuilderStep.BUILD else requestClose() },
                saveState = when {
                    !showsSave -> null
                    viewModel.isSaving || isForking -> BuilderSaveState.SAVING
                    else -> BuilderSaveState.IDLE
                },
                onSave = { performSave(closeAfter = false) }
            )

            Column(
                modifier = Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(top = 8.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                when (step) {
                    WorkoutBuilderStep.CREATE -> CreateWorkoutStepContent(viewModel, onOpenFocus = { showFocusSheet = true }, onGenerate = { showGenerate = true })
                    WorkoutBuilderStep.DETAILS -> Column(
                        modifier = Modifier.fillMaxWidth().background(FLTheme.colors.surface, RoundedCornerShape(16.dp)).padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        WorkoutDetailsHeader()
                        WorkoutDetailsForm(viewModel, onPickImage = pickImage)
                    }
                    WorkoutBuilderStep.BUILD -> {
                        BuilderSummaryCard(viewModel, onEditDetails = { showDetailsSheet = true })
                        if (workout.phases.isEmpty()) BuildEmptyState(onAddPhase = { showAddPhase = true })
                        else Text("Workout Structure", fontSize = 17.sp, fontWeight = FontWeight.Bold, color = FLTheme.colors.textPrimary)
                        BuilderWorkoutStructure(viewModel, onAddPhase = { showAddPhase = true }, onAddRest = { addRestPhaseIndex = it })
                    }
                    WorkoutBuilderStep.REVIEW -> ReviewWorkoutContent(
                        viewModel, onEditCover = pickImage, onEditDetails = { showDetailsSheet = true },
                        onAddPhase = { showAddPhase = true }, onAddRest = { addRestPhaseIndex = it }
                    )
                }
            }

            if (isGrouping) {
                GroupSelectionBar(viewModel)
            } else {
                BottomActions(
                    step = step,
                    canAdvance = workout.name.isNotBlank(),
                    isSaving = viewModel.isSaving,
                    onNext = { goTo(if (step == WorkoutBuilderStep.CREATE) WorkoutBuilderStep.DETAILS else WorkoutBuilderStep.BUILD) },
                    onBack = { step = WorkoutBuilderStep.CREATE },
                    onSkip = { goTo(WorkoutBuilderStep.BUILD) },
                    onReview = { goTo(WorkoutBuilderStep.REVIEW) },
                    onSaveAndClose = { performSave(closeAfter = true) }
                )
            }
        }

        viewModel.saveErrorMessage?.let { message ->
            SaveErrorBanner(
                message = message,
                onRetry = { viewModel.saveErrorMessage = null; performSave(lastSaveClosed) },
                onDismiss = { viewModel.saveErrorMessage = null },
                modifier = Modifier.align(Alignment.TopCenter).padding(horizontal = 16.dp).padding(top = 96.dp)
            )
        }
        viewModel.toastMessage?.let { message ->
            BuilderToast(message, Modifier.align(Alignment.BottomCenter).padding(bottom = 96.dp))
        }
    }
}

@Composable
private fun BottomActions(
    step: WorkoutBuilderStep,
    canAdvance: Boolean,
    isSaving: Boolean,
    onNext: () -> Unit,
    onBack: () -> Unit,
    onSkip: () -> Unit,
    onReview: () -> Unit,
    onSaveAndClose: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth().background(FLTheme.colors.background).padding(horizontal = 16.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        when (step) {
            WorkoutBuilderStep.CREATE -> BuilderPrimaryButton("Next", Modifier.weight(1f), enabled = canAdvance, onClick = onNext)
            WorkoutBuilderStep.DETAILS -> {
                BuilderSecondaryButton("Back", Modifier.weight(1f), onClick = onBack)
                BuilderSecondaryButton("Skip", Modifier.weight(1f), outlined = true, onClick = onSkip)
                BuilderPrimaryButton("Next", Modifier.weight(1f), onClick = onNext)
            }
            WorkoutBuilderStep.BUILD -> BuilderPrimaryButton("Review Full Workout", Modifier.weight(1f), icon = Icons.AutoMirrored.Filled.FormatListBulleted, onClick = onReview)
            WorkoutBuilderStep.REVIEW -> BuilderPrimaryButton("Save & Close", Modifier.weight(1f), icon = Icons.Filled.Save, isBusy = isSaving, onClick = onSaveAndClose)
        }
    }
}
