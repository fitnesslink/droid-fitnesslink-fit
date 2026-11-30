package com.fitnesslink.fit.ui.workout.builder

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.FitnessCenter
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fitnesslink.fit.ui.theme.FLPrimary
import com.fitnesslink.fit.ui.theme.FLTheme
import com.fitnesslink.fit.ui.theme.PurpleTheme
import com.fitnesslink.fit.viewmodel.WorkoutEditorViewModel

/** Step 1 — Create a Workout (PRD §5.3 WB-01..03, mock p1): name, Training Focus row, Generate with AI. */
@Composable
fun CreateWorkoutStepContent(viewModel: WorkoutEditorViewModel, onOpenFocus: () -> Unit, onGenerate: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(FLTheme.colors.surface).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Icon(Icons.Filled.FitnessCenter, contentDescription = null, tint = FLPrimary, modifier = Modifier.size(32.dp))
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Create a Workout", fontSize = 24.sp, fontWeight = FontWeight.Bold, color = FLTheme.colors.textPrimary)
            Text("Build a custom workout tailored to your goals, equipment and training style.", fontSize = 14.sp, color = FLTheme.colors.textSecondary)
        }
        WorkoutNameAndFocusFields(viewModel, onOpenFocus)
        GenerateWithAiRow(onGenerate)
    }
}

/** Existing AI generator entry (accent tint only — not a primary call to action). */
@Composable
fun GenerateWithAiRow(onClick: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().height(50.dp).clip(RoundedCornerShape(10.dp)).background(PurpleTheme.copy(alpha = 0.12f))
            .clickable(onClick = onClick).padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Icon(Icons.Filled.AutoAwesome, contentDescription = null, tint = PurpleTheme, modifier = Modifier.size(18.dp))
        Text("Generate with AI", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = PurpleTheme, modifier = Modifier.weight(1f))
        Icon(Icons.Filled.KeyboardArrowRight, contentDescription = null, tint = PurpleTheme.copy(alpha = 0.7f))
    }
}

/** Build-step empty state (mock p2 right): "Build Your Workout" card + "Start Building" with Add Phase. */
@Composable
fun BuildEmptyState(onAddPhase: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Column(
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(FLTheme.colors.surface).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(Icons.Filled.FitnessCenter, contentDescription = null, tint = FLPrimary, modifier = Modifier.size(28.dp))
            Text("Build Your Workout", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = FLTheme.colors.textPrimary)
            Text("Add your training phases, exercises, and programming to create your workout.", fontSize = 13.sp, color = FLTheme.colors.textSecondary)
        }
        Column(
            modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(modifier = Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                Icon(Icons.Filled.Layers, contentDescription = null, tint = FLTheme.colors.textSecondary, modifier = Modifier.size(40.dp))
            }
            Text("Start Building", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = FLTheme.colors.textPrimary)
            Text(
                "Add a training phase to organize your workout (e.g., Warm-Up, Strength, Conditioning).",
                fontSize = 13.sp, color = FLTheme.colors.textSecondary, textAlign = TextAlign.Center
            )
        }
    }
}
