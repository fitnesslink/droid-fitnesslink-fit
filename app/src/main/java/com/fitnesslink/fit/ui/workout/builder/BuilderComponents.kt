package com.fitnesslink.fit.ui.workout.builder

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AccessibilityNew
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FitnessCenter
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.SignalCellularAlt
import androidx.compose.material.icons.filled.TrackChanges
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.fitnesslink.fit.media.MediaRef
import com.fitnesslink.fit.ui.components.FLImageView
import com.fitnesslink.fit.ui.theme.FLPrimary
import com.fitnesslink.fit.ui.theme.FLTheme
import com.fitnesslink.fit.viewmodel.WorkoutBuilderStep
import com.fitnesslink.fit.viewmodel.WorkoutEditorViewModel
import com.fitnesslink.fit.viewmodel.summaryEquipmentText
import com.fitnesslink.fit.viewmodel.summaryFocusText
import com.fitnesslink.fit.viewmodel.summaryLevelText
import com.fitnesslink.fit.viewmodel.summaryLocationText
import com.fitnesslink.fit.viewmodel.summaryTimeText

// Shared building blocks for the Workout Builder flow (Master Workout PRD §9,
// mock p1–p3, p7, p11). Calls to action use the theme primary (user rule) —
// never the mocks' purple / cyan buttons.

/**
 * Flow header: leading ✕ (or ‹ on Review), centered title, optional Save on
 * the right, then "Step n of 4" + percentage + progress bar when [step] is set.
 */
@Composable
fun BuilderStepHeader(
    title: String,
    step: WorkoutBuilderStep?,
    showsBack: Boolean,
    onLeading: () -> Unit,
    saveState: BuilderSaveState?,
    onSave: () -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth().background(FLTheme.colors.background).padding(horizontal = 16.dp).padding(top = 10.dp, bottom = 8.dp)) {
        Box(modifier = Modifier.fillMaxWidth().height(36.dp)) {
            Icon(
                if (showsBack) Icons.AutoMirrored.Filled.ArrowBack else Icons.Filled.Close,
                contentDescription = if (showsBack) "Back" else "Close", tint = FLTheme.colors.textPrimary,
                modifier = Modifier.align(Alignment.CenterStart).size(36.dp).clip(CircleShape).clickable(onClick = onLeading).padding(6.dp)
            )
            Text(title, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = FLTheme.colors.textPrimary, modifier = Modifier.align(Alignment.Center))
            when (saveState) {
                null -> Unit
                BuilderSaveState.SAVING -> Row(modifier = Modifier.align(Alignment.CenterEnd), verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(color = FLPrimary, strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Saving…", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = FLPrimary.copy(alpha = 0.6f))
                }
                BuilderSaveState.IDLE -> Text(
                    "Save", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = FLTheme.colors.onBrand,
                    modifier = Modifier.align(Alignment.CenterEnd).clip(RoundedCornerShape(16.dp)).background(FLPrimary)
                        .clickable(onClick = onSave).padding(horizontal = 14.dp, vertical = 6.dp)
                )
            }
        }
        if (step != null) {
            Spacer(Modifier.height(6.dp))
            Row(modifier = Modifier.fillMaxWidth()) {
                Text(step.counterText, fontSize = 12.sp, fontWeight = FontWeight.Medium, color = FLTheme.colors.textSecondary, modifier = Modifier.weight(1f))
                Text(step.percentText, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = FLTheme.colors.textPrimary)
            }
            Spacer(Modifier.height(4.dp))
            Box(modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)).background(FLTheme.colors.progressTrack)) {
                Box(modifier = Modifier.fillMaxWidth(step.progress).height(6.dp).clip(RoundedCornerShape(3.dp)).background(FLPrimary))
            }
        }
    }
}

enum class BuilderSaveState { IDLE, SAVING }

/** Filled call to action in the theme primary. */
@Composable
fun BuilderPrimaryButton(label: String, modifier: Modifier = Modifier, enabled: Boolean = true, icon: ImageVector? = null, isBusy: Boolean = false, onClick: () -> Unit) {
    Row(
        modifier = modifier.height(50.dp).clip(RoundedCornerShape(14.dp))
            .background(if (enabled) FLPrimary else FLTheme.colors.disabled)
            .clickable(enabled = enabled && !isBusy, onClick = onClick).padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically
    ) {
        if (isBusy) {
            CircularProgressIndicator(color = FLTheme.colors.onBrand, strokeWidth = 2.dp, modifier = Modifier.size(20.dp))
        } else {
            if (icon != null) {
                Icon(icon, contentDescription = null, tint = FLTheme.colors.onBrand, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
            }
            Text(label, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = if (enabled) FLTheme.colors.onBrand else FLTheme.colors.textSecondary)
        }
    }
}

/** Neutral secondary button (Back / Skip). [outlined] draws a border instead of a fill. */
@Composable
fun BuilderSecondaryButton(label: String, modifier: Modifier = Modifier, outlined: Boolean = false, onClick: () -> Unit) {
    Box(
        modifier = modifier.height(50.dp).clip(RoundedCornerShape(14.dp))
            .then(if (outlined) Modifier.border(1.dp, FLTheme.colors.border, RoundedCornerShape(14.dp)) else Modifier.background(FLTheme.colors.surfaceMuted))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(label, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = FLTheme.colors.textPrimary)
    }
}

/** Outlined action tinted with [color] (phase actions: Add Rest, Superset / Circuit / Interval, Add Phase). */
@Composable
fun BuilderOutlinedAction(label: String, color: Color, modifier: Modifier = Modifier, icon: ImageVector? = null, filled: Boolean = false, onClick: () -> Unit) {
    val shape = RoundedCornerShape(10.dp)
    Row(
        modifier = modifier.height(40.dp).clip(shape)
            .background(if (filled) color else color.copy(alpha = 0.10f))
            .border(1.dp, color.copy(alpha = if (filled) 1f else 0.7f), shape)
            .clickable(onClick = onClick).padding(horizontal = 8.dp),
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically
    ) {
        val content = if (filled) FLTheme.colors.onBrand else color
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = content, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
        }
        Text(label, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = content, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Selectable quick-select chip (time / level / location). */
@Composable
fun BuilderChip(label: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Text(
        label, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1, textAlign = TextAlign.Center,
        color = if (selected) FLTheme.colors.onBrand else FLTheme.colors.textPrimary,
        modifier = modifier.clip(RoundedCornerShape(8.dp)).background(if (selected) FLPrimary else FLTheme.colors.surfaceMuted)
            .clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 8.dp)
    )
}

/** Brief bottom confirmation ("Moved to Strength"). */
@Composable
fun BuilderToast(message: String, modifier: Modifier = Modifier) {
    Text(
        message, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = FLTheme.colors.background,
        modifier = modifier.clip(RoundedCornerShape(20.dp)).background(FLTheme.colors.textPrimary.copy(alpha = 0.92f))
            .padding(horizontal = 16.dp, vertical = 10.dp)
    )
}

/** Save failure surface (SAVE-07/08): the draft stays; Retry re-runs the same save. */
@Composable
fun SaveErrorBanner(message: String, onRetry: () -> Unit, onDismiss: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier.clip(RoundedCornerShape(10.dp)).background(FLTheme.colors.danger.copy(alpha = 0.94f)).padding(start = 14.dp, end = 8.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Icon(Icons.Filled.Warning, contentDescription = null, tint = FLTheme.colors.onBrand, modifier = Modifier.size(18.dp))
        Text(message, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = FLTheme.colors.onBrand, modifier = Modifier.weight(1f))
        Text(
            "Retry", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = FLTheme.colors.onBrand,
            modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(FLTheme.colors.onBrand.copy(alpha = 0.18f)).clickable(onClick = onRetry)
                .padding(horizontal = 10.dp, vertical = 6.dp)
        )
        Icon(Icons.Filled.Close, contentDescription = "Dismiss", tint = FLTheme.colors.onBrand,
            modifier = Modifier.size(28.dp).clip(CircleShape).clickable(onClick = onDismiss).padding(5.dp))
    }
}

/** Small icon + text meta chip ("45 min", "Intermediate", "Home"). */
@Composable
fun BuilderMetaChip(icon: ImageVector, text: String) {
    Row(
        modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(FLTheme.colors.surfaceMuted).padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Icon(icon, contentDescription = null, tint = FLTheme.colors.textSecondary, modifier = Modifier.size(13.dp))
        Text(text, fontSize = 12.sp, fontWeight = FontWeight.Medium, color = FLTheme.colors.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Workout cover: picked local image, saved image, or a placeholder tile. */
@Composable
fun BuilderCoverImage(viewModel: WorkoutEditorViewModel, modifier: Modifier) {
    val localUri = viewModel.localImageUri
    val imageId = viewModel.workout.imageId
    Box(modifier = modifier.background(FLTheme.colors.imagePlaceholder)) {
        when {
            localUri != null -> AsyncImage(model = localUri, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.matchParentSize())
            imageId != null -> FLImageView(ref = MediaRef.WorkoutThumbnail(imageId.toString()), modifier = Modifier.matchParentSize())
            else -> Icon(Icons.Filled.FitnessCenter, contentDescription = null, tint = FLTheme.colors.textTertiary, modifier = Modifier.align(Alignment.Center).size(22.dp))
        }
    }
}

/**
 * Build-step summary card (mock p2 right / p7): thumbnail, name, meta chips
 * (time / level / location / equipment / focus) and Edit Details.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BuilderSummaryCard(viewModel: WorkoutEditorViewModel, onEditDetails: () -> Unit) {
    @Suppress("UNUSED_VARIABLE") val rev = viewModel.tagsRevision
    Row(
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(FLTheme.colors.surface).padding(12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        BuilderCoverImage(viewModel, Modifier.size(56.dp).clip(RoundedCornerShape(10.dp)))
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.Top) {
                Text(
                    viewModel.workout.name.ifBlank { "Untitled Workout" }, fontSize = 17.sp, fontWeight = FontWeight.Bold,
                    color = FLTheme.colors.textPrimary, modifier = Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis
                )
                Row(
                    modifier = Modifier.clip(RoundedCornerShape(6.dp)).clickable(onClick = onEditDetails).padding(horizontal = 4.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(Icons.Filled.Edit, contentDescription = null, tint = FLPrimary, modifier = Modifier.size(13.dp))
                    Text("Edit Details", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = FLPrimary)
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                viewModel.summaryTimeText?.let { BuilderMetaChip(Icons.Filled.Schedule, it) }
                viewModel.summaryLevelText?.let { BuilderMetaChip(Icons.Filled.SignalCellularAlt, it) }
                viewModel.summaryLocationText?.let { BuilderMetaChip(Icons.Filled.Home, it) }
                viewModel.summaryEquipmentText?.let { BuilderMetaChip(Icons.Filled.FitnessCenter, it) }
                viewModel.summaryFocusText?.let { BuilderMetaChip(Icons.Filled.TrackChanges, it) }
            }
        }
    }
}

/** Icon used for the anatomy / muscles chip on Review. */
val AnatomyIcon: ImageVector get() = Icons.Filled.AccessibilityNew
