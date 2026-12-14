package com.fitnesslink.fit.ui.home

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fitnesslink.fit.home.DashboardCardAction
import com.fitnesslink.fit.home.DashboardCardContent
import com.fitnesslink.fit.home.DashboardCardID
import com.fitnesslink.fit.home.DashboardCardProvider
import com.fitnesslink.fit.home.HomeDashboardStore
import com.fitnesslink.fit.home.open
import com.fitnesslink.fit.ui.navigation.AppRoute
import com.fitnesslink.fit.ui.profile.charts.reportThemeColor
import com.fitnesslink.fit.ui.progress.progressIcon
import com.fitnesslink.fit.ui.theme.FLPrimary
import com.fitnesslink.fit.ui.theme.FLTheme

/** Uniform card height for the January grid (HD-AR-006 / HD-BR-010). */
private val CardHeight: Dp = 156.dp
private val CardCorner: Dp = 12.dp
private val CardSpacing: Dp = 12.dp

/** Edit Dashboard route; `library=1` opens straight into Add Cards (§14.6). */
object HomeDashboardRoutes {
    const val EDIT = "editDashboard?library={library}"
    fun edit(library: Boolean = false) = "editDashboard?library=${if (library) 1 else 0}"
}

/**
 * The personalized Home Dashboard (Home Dashboard PRD v1.0 §4; iOS
 * `HomeDashboardView`): the user's saved cards (0–8) in a two-column grid of
 * equal cards beneath Today's Habits, an Add Card placeholder for odd
 * counts, the empty state for a deliberately empty dashboard, and Edit.
 *
 * @param revision changes whenever the data behind the cards may have changed.
 * @param onAction quick actions the card can't perform itself (sheets owned by Home).
 */
@Composable
fun HomeDashboardView(
    revision: Int,
    onNavigate: (String) -> Unit,
    onAction: (DashboardCardAction) -> Unit
) {
    val config by HomeDashboardStore.config.collectAsState()
    val cards = config?.cardIDs ?: emptyList()
    var contents by remember { mutableStateOf<Map<DashboardCardID, DashboardCardContent>>(emptyMap()) }
    LaunchedEffect(cards, revision) {
        contents = DashboardCardProvider.content(cards)
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(horizontal = 20.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Text(
                "Dashboard",
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
                color = FLTheme.colors.textPrimary,
                modifier = Modifier.semantics { heading() }
            )
            Spacer(Modifier.weight(1f))
            Text(
                "Edit",
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
                color = if (config != null) FLPrimary else FLTheme.colors.textTertiary,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .clickable(enabled = config != null) { onNavigate(HomeDashboardRoutes.edit()) }
                    .padding(horizontal = 4.dp, vertical = 4.dp)
                    .semantics { contentDescription = "Edit dashboard" }
            )
        }

        when {
            // First sync for this account — skeleton cards.
            config == null -> Grid(List(4) { null }) { SkeletonCard(Modifier.weight(1f)) }
            cards.isEmpty() -> DashboardEmptyState { onNavigate(HomeDashboardRoutes.edit(library = true)) }
            else -> {
                val slots: List<DashboardCardID?> = if (cards.size % 2 == 1) cards + null else cards
                Grid(slots) { card ->
                    if (card == null) {
                        DashboardAddCardPlaceholder(Modifier.weight(1f)) { onNavigate(HomeDashboardRoutes.edit(library = true)) }
                    } else {
                        val content = contents[card] ?: DashboardCardContent.LOADING
                        DashboardCardView(
                            card = card,
                            content = content,
                            onClick = {
                                if (content.status == DashboardCardContent.Status.NOT_CONNECTED) onNavigate(AppRoute.ConnectedApps.route)
                                else card.open(onNavigate)
                            },
                            onAction = onAction,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun <T> Grid(items: List<T>, cell: @Composable androidx.compose.foundation.layout.RowScope.(T) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(CardSpacing)) {
        items.chunked(2).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(CardSpacing), modifier = Modifier.fillMaxWidth()) {
                row.forEach { cell(it) }
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

/**
 * One shared card container for every card design (§16.2): header (metric
 * icon + muted title), bold primary value, reporting period, then whichever
 * of progress bar / ring / comparison / supporting lines / consolidated
 * cells / quick action the content provides. No navigation arrow (HD-AR-015).
 */
@Composable
fun DashboardCardView(
    card: DashboardCardID,
    content: DashboardCardContent,
    onClick: () -> Unit,
    onAction: ((DashboardCardAction) -> Unit)?,
    modifier: Modifier = Modifier
) {
    val accent = reportThemeColor(card.color)
    val description = buildString {
        append(card.title).append(", ").append(card.periodLabel).append(", ")
        append(content.value ?: content.cells.joinToString { "${it.label} ${it.value}" }.ifEmpty { "unavailable" })
    }
    Column(
        modifier = modifier
            .height(CardHeight)
            .clip(RoundedCornerShape(CardCorner))
            .background(FLTheme.colors.surface)
            .clickable(onClick = onClick)
            .semantics { contentDescription = description }
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(progressIcon(card.icon), contentDescription = null, tint = accent, modifier = Modifier.size(16.dp))
            Text(card.title, fontSize = 12.sp, fontWeight = FontWeight.Medium, color = FLTheme.colors.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        when {
            content.status == DashboardCardContent.Status.LOADING -> SkeletonLines()
            content.cells.isNotEmpty() -> Consolidated(content, accent)
            else -> Standard(card, content, accent)
        }
        Spacer(Modifier.weight(1f))
        Footer(content, accent, onAction)
    }
}

@Composable
private fun Standard(card: DashboardCardID, content: DashboardCardContent, accent: Color) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            PrimaryValue(content.value, 22.sp)
            Text(card.periodLabel, fontSize = 11.sp, color = FLTheme.colors.textSecondary, maxLines = 1)
        }
        content.ring?.let { ring ->
            CompletionRing(ring.fraction, accent, Modifier.size(40.dp).semantics { contentDescription = "${ring.completed} of ${ring.total} completed" })
        }
    }
    content.progress?.let { DashboardProgressBar(it, accent, Modifier.padding(top = 4.dp)) }
}

@Composable
private fun Consolidated(content: DashboardCardContent, accent: Color) {
    if (content.value != null) PrimaryValue(content.value, 17.sp)
    content.lines.firstOrNull()?.let {
        Text(it, fontSize = 10.sp, color = FLTheme.colors.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    content.progress?.let { DashboardProgressBar(it, accent) }
    val columns = if (content.cells.size == 3) 3 else 2
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        content.cells.chunked(columns).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                row.forEach { cell ->
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            cell.value,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (cell.value == "—") FLTheme.colors.textSecondary else FLTheme.colors.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(cell.label, fontSize = 9.sp, color = FLTheme.colors.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        cell.detail?.takeIf { it.isNotEmpty() }?.let {
                            Text(it, fontSize = 9.sp, color = FLTheme.colors.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
                repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun PrimaryValue(value: String?, size: TextUnit) {
    Text(
        value ?: "—",
        fontSize = size,
        fontWeight = FontWeight.Bold,
        color = if (value == null) FLTheme.colors.textSecondary else FLTheme.colors.textPrimary,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis
    )
}

@Composable
private fun Footer(content: DashboardCardContent, accent: Color, onAction: ((DashboardCardAction) -> Unit)?) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        if (content.cells.isEmpty()) {
            content.change?.let { change ->
                // Neutral indicator in the metric accent — never green/red (HD-CMP-004).
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                    when (change.direction) {
                        DashboardCardContent.Change.Direction.UP -> Icon(Icons.Filled.ArrowUpward, "Up", tint = accent, modifier = Modifier.size(11.dp))
                        DashboardCardContent.Change.Direction.DOWN -> Icon(Icons.Filled.ArrowDownward, "Down", tint = accent, modifier = Modifier.size(11.dp))
                        DashboardCardContent.Change.Direction.FLAT -> Unit
                    }
                    Text(change.text, fontSize = 11.sp, fontWeight = FontWeight.Medium, color = accent, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            content.lines.take(if (content.change == null) 2 else 1).forEach {
                Text(it, fontSize = 11.sp, color = FLTheme.colors.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        val action = content.action
        if (action != null && onAction != null) {
            // Independent hit area: never fires the card's navigation (HD-BR-015, HD-UX-008).
            Text(
                action.title,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                color = FLPrimary,
                modifier = Modifier
                    .clip(RoundedCornerShape(4.dp))
                    .clickable { onAction(action) }
                    .padding(vertical = 4.dp)
            )
        }
    }
}

@Composable
private fun SkeletonLines() {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 4.dp).semantics { contentDescription = "Loading" }) {
        Box(Modifier.width(70.dp).height(20.dp).clip(RoundedCornerShape(4.dp)).background(FLTheme.colors.progressTrack))
        Box(Modifier.width(50.dp).height(10.dp).clip(RoundedCornerShape(3.dp)).background(FLTheme.colors.progressTrack))
    }
}

@Composable
private fun SkeletonCard(modifier: Modifier) {
    Box(
        modifier
            .height(CardHeight)
            .clip(RoundedCornerShape(CardCorner))
            .background(FLTheme.colors.surface)
            .semantics { contentDescription = "Loading" }
    )
}

@Composable
fun DashboardProgressBar(fraction: Double, color: Color, modifier: Modifier = Modifier) {
    val clamped = fraction.coerceIn(0.0, 1.0).toFloat()
    Box(
        modifier
            .fillMaxWidth()
            .height(5.dp)
            .clip(CircleShape)
            .background(FLTheme.colors.progressTrack)
            .semantics { contentDescription = "${(clamped * 100).toInt()} percent of goal" }
    ) {
        // Capped at 100% visually; the value itself is never capped.
        Box(Modifier.fillMaxWidth(clamped).height(5.dp).clip(CircleShape).background(color))
    }
}

@Composable
private fun CompletionRing(fraction: Double, color: Color, modifier: Modifier) {
    val track = FLTheme.colors.progressTrack
    Canvas(modifier) {
        val stroke = 5.dp.toPx()
        val inset = stroke / 2
        val arcSize = Size(size.width - stroke, size.height - stroke)
        drawArc(track, 0f, 360f, false, Offset(inset, inset), arcSize, style = Stroke(stroke))
        drawArc(color, -90f, 360f * fraction.coerceIn(0.0, 1.0).toFloat(), false, Offset(inset, inset), arcSize, style = Stroke(stroke, cap = StrokeCap.Round))
    }
}

// MARK: - Placeholder + empty state (§14.6, §14.7)

/**
 * Fills the open slot when an odd number of cards is saved. Not a saved
 * card: doesn't count toward eight and can't be reordered (HD-UI-019).
 */
@Composable
private fun DashboardAddCardPlaceholder(modifier: Modifier, onClick: () -> Unit) {
    val dash = FLPrimary.copy(alpha = 0.6f)
    Box(
        modifier = modifier
            .height(CardHeight)
            .clip(RoundedCornerShape(CardCorner))
            .clickable(onClick = onClick)
            .semantics { contentDescription = "Add Card" },
        contentAlignment = Alignment.Center
    ) {
        Canvas(Modifier.matchParentSize()) {
            val stroke = 1.5.dp.toPx()
            drawRoundRect(
                color = dash,
                topLeft = Offset(stroke / 2, stroke / 2),
                size = Size(size.width - stroke, size.height - stroke),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(CardCorner.toPx()),
                style = Stroke(stroke, pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx())))
            )
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Filled.Add, contentDescription = null, tint = FLPrimary, modifier = Modifier.size(24.dp))
            Text("Add Card", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = FLPrimary)
        }
    }
}

/** Intentionally empty dashboard (HD-UI-018). */
@Composable
private fun DashboardEmptyState(onAdd: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(CardCorner))
            .background(FLTheme.colors.surface)
            .padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Icon(Icons.Filled.GridView, contentDescription = null, tint = FLPrimary, modifier = Modifier.size(28.dp))
        Text("Make it yours", fontSize = 17.sp, fontWeight = FontWeight.Bold, color = FLTheme.colors.textPrimary)
        Text(
            "Choose the health and fitness metrics that matter most to you. Build a dashboard that supports your goals.",
            fontSize = 13.sp,
            color = FLTheme.colors.textSecondary,
            textAlign = TextAlign.Center
        )
        Text(
            "Add Cards",
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            color = FLTheme.colors.onBrand,
            modifier = Modifier
                .padding(top = 4.dp)
                .clip(CircleShape)
                .background(FLPrimary)
                .clickable(onClick = onAdd)
                .padding(horizontal = 24.dp, vertical = 10.dp)
        )
    }
}
