package com.example.ui.screens

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.domain.BackendFamily
import com.example.domain.BackendUsageStat
import com.example.domain.DailyTokenPoint
import com.example.domain.ModelUsageStat
import com.example.domain.TokenCostEngine
import com.example.domain.UsageTimeWindow
import com.example.ui.ArenaViewModel
import com.example.ui.components.*
import com.example.ui.navigation.ArenaDestination
import com.example.ui.theme.*

private fun familyAccent(family: BackendFamily): Color = when (family) {
    BackendFamily.GEMINI -> ArenaAccent
    BackendFamily.OPENAI -> ArenaSuccess
    BackendFamily.ANTHROPIC -> ArenaPurple
    BackendFamily.OTHER -> ArenaInfo
}

@Composable
fun UsageCostDashboardScreen(
    viewModel: ArenaViewModel,
    modifier: Modifier = Modifier
) {
    val providers by viewModel.providers.collectAsStateWithLifecycle()
    val assistantTelemetry by viewModel.assistantTelemetry.collectAsStateWithLifecycle()
    val haptics = LocalHapticFeedback.current

    var selectedWindow by remember { mutableStateOf(UsageTimeWindow.ALL_TIME) }
    var showResetConfirm by remember { mutableStateOf(false) }

    val summary = remember(providers, assistantTelemetry, selectedWindow) {
        TokenCostEngine.computeUsageSummary(
            providers = providers,
            assistantMessages = assistantTelemetry,
            window = selectedWindow
        )
    }

    val promptShareTarget = if (summary.totalTokens > 0L) {
        summary.totalPromptTokens.toFloat() / summary.totalTokens.toFloat()
    } else 0.5f
    val animatedPromptShare by animateFloatAsState(
        targetValue = promptShareTarget,
        animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow),
        label = "prompt_share"
    )

    LazyColumn(
        modifier = modifier.fillMaxSize().background(ArenaBackground),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            SectionHeader(
                title = "Token Usage & Cost",
                subtitle = "Prompt & completion estimates across Gemini, OpenAI, and Anthropic",
                actionLabel = "Routing",
                onAction = { viewModel.navigateTo(ArenaDestination.ROUTING) }
            )
        }

        // Time range filter strip
        item {
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                UsageTimeWindow.entries.forEach { win ->
                    FilterChip(
                        selected = selectedWindow == win,
                        onClick = {
                            if (selectedWindow != win) {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                selectedWindow = win
                            }
                        },
                        label = { Text(win.label) },
                        modifier = Modifier.testTag("usage_window_${win.label.lowercase()}")
                    )
                }
            }
        }

        // Hero Spend & Token Split Card
        item {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = ArenaPrimarySurface,
                border = androidx.compose.foundation.BorderStroke(1.dp, ArenaAccent.copy(alpha = 0.45f)),
                tonalElevation = 4.dp,
                modifier = Modifier.fillMaxWidth().testTag("usage_hero_card")
            ) {
                Column(
                    modifier = Modifier
                        .background(
                            Brush.linearGradient(
                                colors = listOf(
                                    ArenaAccentContainer.copy(alpha = 0.35f),
                                    ArenaPrimarySurface,
                                    ArenaPurpleContainer.copy(alpha = 0.22f)
                                )
                            )
                        )
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.Top
                    ) {
                        Column {
                            Text(
                                "ESTIMATED SPEND (${selectedWindow.label.uppercase()})",
                                style = MaterialTheme.typography.labelSmall,
                                color = ArenaTextSecondary
                            )
                            Text(
                                TokenCostEngine.formatUsd(summary.totalEstimatedCostUsd),
                                style = MaterialTheme.typography.headlineLarge.copy(fontFamily = JetBrainsMonoFontFamily),
                                fontWeight = FontWeight.Bold,
                                color = ArenaTextPrimary
                            )
                        }
                        StatusPill(
                            label = "${TokenCostEngine.formatTokensCompact(summary.totalTokens)} tok",
                            color = ArenaAccent,
                            backgroundColor = ArenaAccentContainer,
                            icon = Icons.Rounded.DataUsage
                        )
                    }

                    // Stacked prompt vs completion ratio bar
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(10.dp)
                            .clip(RoundedCornerShape(5.dp))
                            .background(ArenaSecondarySurface)
                    ) {
                        Row(modifier = Modifier.fillMaxSize()) {
                            Box(
                                modifier = Modifier
                                    .fillMaxHeight()
                                    .weight(animatedPromptShare.coerceIn(0.02f, 0.98f))
                                    .background(ArenaAccent)
                            )
                            Box(
                                modifier = Modifier
                                    .fillMaxHeight()
                                    .weight((1f - animatedPromptShare).coerceIn(0.02f, 0.98f))
                                    .background(ArenaPurple)
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        UsageLegendDot("Prompt", TokenCostEngine.formatTokensCompact(summary.totalPromptTokens), ArenaAccent)
                        UsageLegendDot("Completion", TokenCostEngine.formatTokensCompact(summary.totalCompletionTokens), ArenaPurple)
                        UsageLegendDot("Requests", summary.totalRequests.toString(), ArenaSuccess)
                        UsageLegendDot("Avg Latency", if (summary.avgLatencyMs > 0) "${summary.avgLatencyMs}ms" else "—", ArenaInfo)
                    }

                    if (summary.totalErrors > 0 && selectedWindow == UsageTimeWindow.ALL_TIME) {
                        StatusPill(
                            label = "${summary.totalErrors} provider error(s) recorded",
                            color = ArenaWarning,
                            backgroundColor = ArenaWarningContainer,
                            icon = Icons.Outlined.WarningAmber
                        )
                    }
                }
            }
        }

        // Backend Breakdown Cards (Gemini / OpenAI / Anthropic)
        item {
            Text(
                "Backend Comparison",
                style = MaterialTheme.typography.titleSmall,
                color = ArenaTextPrimary,
                modifier = Modifier.padding(top = 2.dp)
            )
        }
        items(summary.backendStats, key = { it.family.name }) { stat ->
            val maxTok = (summary.backendStats.maxOfOrNull { it.totalTokens } ?: 1L).coerceAtLeast(1L)
            BackendUsageCard(
                stat = stat,
                shareFraction = if (summary.totalTokens > 0L) stat.totalTokens.toFloat() / maxTok.toFloat() else 0f
            )
        }

        // Prompt vs Completion Stacked Bar Chart across backends
        item {
            ArenaCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text("Prompt vs Completion Split", style = MaterialTheme.typography.titleSmall, color = ArenaTextPrimary)
                        Text("Stacked token volume by backend", style = MaterialTheme.typography.labelSmall, color = ArenaTextSecondary)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        LegendSwatch("Prompt", ArenaAccent)
                        LegendSwatch("Output", ArenaPurple)
                    }
                }
                Spacer(modifier = Modifier.height(10.dp))
                BackendStackedTokenChart(
                    stats = summary.backendStats,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(160.dp)
                )
            }
        }

        // 7-Day Daily Trend Chart
        item {
            ArenaCard {
                Text("7-Day Token Activity", style = MaterialTheme.typography.titleSmall, color = ArenaTextPrimary)
                Text("Computed locally from saved assistant responses", style = MaterialTheme.typography.labelSmall, color = ArenaTextSecondary)
                Spacer(modifier = Modifier.height(10.dp))
                DailyTrendBarChart(
                    points = summary.dailyTrend,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(140.dp)
                )
            }
        }

        // Model-level Cost & Rate Table
        item {
            SectionHeader(
                title = "Model Cost Breakdown",
                subtitle = if (summary.modelStats.isEmpty()) "Send chats to populate per-model rows" else "Estimated USD rates per 1M tokens"
            )
        }
        if (summary.modelStats.isEmpty()) {
            item {
                ArenaCard {
                    EmptyStatePanel(
                        icon = Icons.Outlined.Analytics,
                        title = "No model usage in ${selectedWindow.label}",
                        description = "Run prompts across Gemini, OpenAI, or Anthropic (or benchmark templates in Arena Mode) to track prompt tokens, completion tokens, latency, and estimated cost.",
                        actionLabel = "Open Chat",
                        onAction = { viewModel.navigateTo(ArenaDestination.CHAT) }
                    )
                }
            }
        } else {
            items(summary.modelStats, key = { "${it.family.name}::${it.modelId}" }) { ms ->
                ModelUsageRowCard(ms)
            }
        }

        // Actions / Disclaimer
        item {
            ArenaCard(containerColor = ArenaSecondarySurface) {
                Text(
                    "Pricing note: Costs are local estimates based on published per-million-token rates and device-recorded token counts. Firebase AI Logic / App Check billing follows your Google Cloud / Firebase project quota.",
                    style = MaterialTheme.typography.labelSmall,
                    color = ArenaTextSecondary
                )
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = { viewModel.navigateTo(ArenaDestination.LIBRARY) },
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                    ) {
                        Text("Templates")
                    }
                    OutlinedButton(
                        onClick = { showResetConfirm = true },
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = ArenaError),
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("usage_reset_counters_btn")
                    ) {
                        Text("Reset Counters")
                    }
                }
            }
        }
        item { Spacer(modifier = Modifier.height(20.dp)) }
    }

    if (showResetConfirm) {
        AlertDialog(
            onDismissRequest = { showResetConfirm = false },
            containerColor = ArenaPrimarySurface,
            title = { Text("Reset provider counters?", color = ArenaTextPrimary) },
            text = {
                Text(
                    "This resets cumulative token and request counters stored on provider profiles to zero. Your saved chat history stays intact.",
                    style = MaterialTheme.typography.bodySmall,
                    color = ArenaTextSecondary
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.resetProviderTelemetry()
                        showResetConfirm = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = ArenaError, contentColor = ArenaOnAccent)
                ) { Text("Reset") }
            },
            dismissButton = {
                TextButton(onClick = { showResetConfirm = false }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun BackendUsageCard(
    stat: BackendUsageStat,
    shareFraction: Float
) {
    val accent = familyAccent(stat.family)
    val animatedBar by animateFloatAsState(
        targetValue = shareFraction.coerceIn(0f, 1f),
        animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow),
        label = "backend_bar_${stat.family.name}"
    )

    ArenaCard(borderColor = if (stat.totalTokens > 0L) accent.copy(alpha = 0.5f) else ArenaBorder) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(
                    modifier = Modifier
                        .size(10.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(accent)
                )
                Text(stat.family.displayName, style = MaterialTheme.typography.titleSmall, color = ArenaTextPrimary)
                StatusPill("${stat.requestCount} req", accent, accent.copy(alpha = 0.14f))
            }
            Text(
                TokenCostEngine.formatUsd(stat.estimatedCostUsd),
                style = MaterialTheme.typography.titleSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                fontWeight = FontWeight.SemiBold,
                color = ArenaTextPrimary
            )
        }
        Spacer(modifier = Modifier.height(6.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(ArenaBackground)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .fillMaxWidth(animatedBar)
                    .background(accent)
            )
        }
        Spacer(modifier = Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                "Prompt: ${TokenCostEngine.formatTokensCompact(stat.promptTokens)}",
                style = MaterialTheme.typography.labelSmall,
                color = ArenaTextSecondary
            )
            Text(
                "Output: ${TokenCostEngine.formatTokensCompact(stat.completionTokens)}",
                style = MaterialTheme.typography.labelSmall,
                color = ArenaTextSecondary
            )
            Text(
                if (stat.avgLatencyMs > 0L) "${stat.avgLatencyMs}ms" else "—",
                style = MaterialTheme.typography.labelSmall,
                color = ArenaInfo
            )
        }
    }
}

@Composable
private fun ModelUsageRowCard(ms: ModelUsageStat) {
    val accent = familyAccent(ms.family)
    ArenaCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Top
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    ms.modelId,
                    style = MaterialTheme.typography.titleSmall,
                    color = ArenaTextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    "${ms.family.displayName} • ${ms.pricing.rateLabel}",
                    style = MaterialTheme.typography.labelSmall,
                    color = accent,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                TokenCostEngine.formatUsd(ms.estimatedCostUsd),
                style = MaterialTheme.typography.titleSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                color = ArenaTextPrimary
            )
        }
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            "In ${TokenCostEngine.formatTokensCompact(ms.promptTokens)} • Out ${TokenCostEngine.formatTokensCompact(ms.completionTokens)} • ${ms.requestCount} call(s)" +
                if (ms.avgLatencyMs > 0L) " • ${ms.avgLatencyMs}ms avg" else "",
            style = MaterialTheme.typography.labelSmall,
            color = ArenaTextSecondary
        )
    }
}

@Composable
private fun BackendStackedTokenChart(
    stats: List<BackendUsageStat>,
    modifier: Modifier = Modifier
) {
    val maxTotal = (stats.maxOfOrNull { it.totalTokens } ?: 1L).coerceAtLeast(1L)
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Canvas(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .background(ArenaBackground)
                .border(1.dp, ArenaBorder.copy(alpha = 0.5f), RoundedCornerShape(8.dp))
                .padding(horizontal = 16.dp, vertical = 12.dp)
        ) {
            if (stats.isEmpty()) return@Canvas
            val slotWidth = size.width / stats.size.toFloat()
            val barWidth = (slotWidth * 0.46f).coerceAtMost(48.dp.toPx())
            val baselineY = size.height

            // Subtle horizontal guide lines
            listOf(0.25f, 0.5f, 0.75f).forEach { frac ->
                val y = size.height * frac
                drawLine(
                    color = ArenaBorder.copy(alpha = 0.35f),
                    start = Offset(0f, y),
                    end = Offset(size.width, y),
                    strokeWidth = 1f
                )
            }

            stats.forEachIndexed { idx, stat ->
                val cx = slotWidth * idx + slotWidth / 2f
                val left = cx - barWidth / 2f
                val totalH = (stat.totalTokens.toFloat() / maxTotal.toFloat()) * (size.height - 6.dp.toPx())
                val promptH = if (stat.totalTokens > 0L) totalH * (stat.promptTokens.toFloat() / stat.totalTokens.toFloat()) else 0f
                val compH = (totalH - promptH).coerceAtLeast(0f)

                if (stat.totalTokens == 0L) {
                    drawRoundRect(
                        color = ArenaBorder.copy(alpha = 0.5f),
                        topLeft = Offset(left, baselineY - 3.dp.toPx()),
                        size = Size(barWidth, 3.dp.toPx()),
                        cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx())
                    )
                } else {
                    if (promptH > 0f) {
                        drawRoundRect(
                            color = ArenaAccent,
                            topLeft = Offset(left, baselineY - promptH),
                            size = Size(barWidth, promptH),
                            cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx())
                        )
                    }
                    if (compH > 0f) {
                        drawRoundRect(
                            color = ArenaPurple,
                            topLeft = Offset(left, baselineY - promptH - compH),
                            size = Size(barWidth, compH),
                            cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx())
                        )
                    }
                }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
            horizontalArrangement = Arrangement.SpaceEvenly
        ) {
            stats.forEach { stat ->
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.weight(1f)) {
                    Text(stat.family.displayName, style = MaterialTheme.typography.labelSmall, color = ArenaTextPrimary, maxLines = 1)
                    Text(TokenCostEngine.formatTokensCompact(stat.totalTokens), style = MaterialTheme.typography.labelSmall, color = ArenaTextTertiary, maxLines = 1)
                }
            }
        }
    }
}

@Composable
private fun DailyTrendBarChart(
    points: List<DailyTokenPoint>,
    modifier: Modifier = Modifier
) {
    val maxTotal = (points.maxOfOrNull { it.promptTokens + it.completionTokens } ?: 1L).coerceAtLeast(1L)
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Canvas(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .background(ArenaBackground)
                .border(1.dp, ArenaBorder.copy(alpha = 0.5f), RoundedCornerShape(8.dp))
                .padding(horizontal = 12.dp, vertical = 10.dp)
        ) {
            if (points.isEmpty()) return@Canvas
            val slotWidth = size.width / points.size.toFloat()
            val barWidth = (slotWidth * 0.52f).coerceAtMost(28.dp.toPx())
            points.forEachIndexed { idx, pt ->
                val total = pt.promptTokens + pt.completionTokens
                val cx = slotWidth * idx + slotWidth / 2f
                val left = cx - barWidth / 2f
                val h = if (total > 0L) (total.toFloat() / maxTotal.toFloat()) * (size.height - 4.dp.toPx()) else 3.dp.toPx()
                val promptH = if (total > 0L) h * (pt.promptTokens.toFloat() / total.toFloat()) else 0f
                val compH = (h - promptH).coerceAtLeast(0f)
                if (total == 0L) {
                    drawRoundRect(
                        color = ArenaBorder.copy(alpha = 0.5f),
                        topLeft = Offset(left, size.height - h),
                        size = Size(barWidth, h),
                        cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx())
                    )
                } else {
                    drawRoundRect(
                        color = ArenaAccent,
                        topLeft = Offset(left, size.height - promptH),
                        size = Size(barWidth, promptH.coerceAtLeast(2f)),
                        cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx())
                    )
                    if (compH > 0f) {
                        drawRoundRect(
                            color = ArenaPurple,
                            topLeft = Offset(left, size.height - promptH - compH),
                            size = Size(barWidth, compH.coerceAtLeast(2f)),
                            cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx())
                        )
                    }
                }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp),
            horizontalArrangement = Arrangement.SpaceEvenly
        ) {
            points.forEach { pt ->
                Text(
                    pt.dayLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = ArenaTextSecondary,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun UsageLegendDot(label: String, value: String, color: Color) {
    Column(horizontalAlignment = Alignment.Start) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Box(modifier = Modifier.size(7.dp).clip(RoundedCornerShape(2.dp)).background(color))
            Text(label, style = MaterialTheme.typography.labelSmall, color = ArenaTextSecondary)
        }
        Text(value, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, color = ArenaTextPrimary)
    }
}

@Composable
private fun LegendSwatch(label: String, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(modifier = Modifier.size(8.dp).clip(RoundedCornerShape(2.dp)).background(color))
        Text(label, style = MaterialTheme.typography.labelSmall, color = ArenaTextSecondary)
    }
}
