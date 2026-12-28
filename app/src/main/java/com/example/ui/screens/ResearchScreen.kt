package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.local.ResearchItemEntity
import com.example.ui.ArenaViewModel
import com.example.ui.components.*
import com.example.ui.theme.*

@Composable
fun ResearchScreen(
    viewModel: ArenaViewModel,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val isOnline by viewModel.isOnline.collectAsStateWithLifecycle()
    val researchItems by viewModel.researchItems.collectAsStateWithLifecycle()
    val projects by viewModel.projects.collectAsStateWithLifecycle()

    val categories = listOf("Technology", "Fashion", "Business", "Finance", "Science", "Education", "General")
    var query by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf("Technology") }
    var selectedProjectId by remember { mutableStateOf<String?>(null) }
    var filterCategory by remember { mutableStateOf("All") }

    val filtered = remember(researchItems, filterCategory) {
        if (filterCategory == "All") researchItems else researchItems.filter { it.category == filterCategory }
    }

    LazyColumn(
        modifier = modifier.fillMaxSize().background(ArenaBackground),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            ArenaCard {
                Text("Research Intelligence Centre", style = MaterialTheme.typography.titleMedium, color = ArenaTextPrimary)
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    "Search public reference sources or paste a direct HTTPS URL. Citations, URLs, and retrieval dates persist locally for offline access.",
                    style = MaterialTheme.typography.bodySmall,
                    color = ArenaTextSecondary
                )
                Spacer(modifier = Modifier.height(10.dp))
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    modifier = Modifier.fillMaxWidth().testTag("research_query_input"),
                    placeholder = { Text("Enter topic or https:// URL…") },
                    singleLine = true,
                    shape = RoundedCornerShape(8.dp)
                )
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    categories.forEach { cat ->
                        FilterChip(
                            selected = selectedCategory == cat,
                            onClick = { selectedCategory = cat },
                            label = { Text(cat) }
                        )
                    }
                }
                if (projects.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Project:", style = MaterialTheme.typography.labelSmall, color = ArenaTextSecondary)
                        FilterChip(
                            selected = selectedProjectId == null,
                            onClick = { selectedProjectId = null },
                            label = { Text("None") }
                        )
                        projects.forEach { p ->
                            FilterChip(
                                selected = selectedProjectId == p.id,
                                onClick = { selectedProjectId = p.id },
                                label = { Text(p.name) }
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.height(10.dp))
                Button(
                    onClick = {
                        if (query.isNotBlank()) {
                            viewModel.runWebResearch(query, selectedCategory, selectedProjectId)
                        }
                    },
                    enabled = query.isNotBlank() && !uiState.isResearching,
                    colors = ButtonDefaults.buttonColors(containerColor = ArenaAccent, contentColor = ArenaOnAccent),
                    modifier = Modifier.fillMaxWidth().testTag("research_run_btn"),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    if (uiState.isResearching) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = ArenaOnAccent)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Collecting sources…")
                    } else {
                        Icon(if (isOnline) Icons.Rounded.TravelExplore else Icons.Rounded.WifiOff, null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(if (isOnline) "Fetch & Save Research" else "Offline (Saved history available)")
                    }
                }
            }
        }

        // Category Filter Row
        item {
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                (listOf("All") + categories).forEach { cat ->
                    FilterChip(
                        selected = filterCategory == cat,
                        onClick = { filterCategory = cat },
                        label = { Text(cat) }
                    )
                }
            }
        }

        if (filtered.isEmpty()) {
            item {
                EmptyStatePanel(
                    icon = Icons.Outlined.TravelExplore,
                    title = "No saved research yet",
                    description = "Run a query above or paste a URL to build a verified, offline-readable research archive."
                )
            }
        } else {
            items(filtered, key = { it.id }) { item ->
                ResearchCard(
                    item = item,
                    viewModel = viewModel,
                    onOpenUrl = { url ->
                        runCatching {
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                        }
                    }
                )
            }
        }
    }
}

@Composable
private fun ResearchCard(
    item: ResearchItemEntity,
    viewModel: ArenaViewModel,
    onOpenUrl: (String) -> Unit
) {
    val sources = remember(item.sourcesJson) { viewModel.webResearch.decodeSourcesJson(item.sourcesJson) }
    var expanded by remember { mutableStateOf(false) }

    val (statusColor, statusBg) = when (item.verificationStatus) {
        "VERIFIED" -> ArenaSuccess to ArenaSuccessContainer
        "MIXED" -> ArenaInfo to ArenaInfoContainer
        "ASSUMPTION" -> ArenaWarning to ArenaWarningContainer
        else -> ArenaTextSecondary to ArenaSecondarySurface
    }

    ArenaCard(onClick = { expanded = !expanded }) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Top
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(item.query, style = MaterialTheme.typography.titleMedium, color = ArenaTextPrimary)
                Text(
                    "${item.category} • ${sources.size} source(s) • ${formatTimestamp(item.retrievedAt)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = ArenaTextSecondary
                )
            }
            StatusPill(item.verificationStatus, statusColor, statusBg)
        }
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = item.summary,
            style = MaterialTheme.typography.bodySmall,
            color = ArenaTextSecondary,
            maxLines = if (expanded) 40 else 4,
            overflow = TextOverflow.Ellipsis
        )

        if (expanded) {
            Spacer(modifier = Modifier.height(10.dp))
            HorizontalDivider(color = ArenaBorder.copy(alpha = 0.6f))
            Spacer(modifier = Modifier.height(8.dp))
            Text("Verification status", style = MaterialTheme.typography.labelSmall, color = ArenaTextSecondary)
            Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("VERIFIED", "MIXED", "ASSUMPTION", "UNVERIFIED").forEach { st ->
                    FilterChip(
                        selected = item.verificationStatus == st,
                        onClick = { viewModel.updateResearchStatus(item, st) },
                        label = { Text(st) }
                    )
                }
            }
            if (sources.isNotEmpty()) {
                Spacer(modifier = Modifier.height(8.dp))
                Text("Sources & citations", style = MaterialTheme.typography.labelMedium, color = ArenaAccent)
                sources.forEach { src ->
                    Surface(
                        onClick = { onOpenUrl(src.url) },
                        color = ArenaSecondarySurface,
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.fillMaxWidth().padding(top = 6.dp)
                    ) {
                        Column(modifier = Modifier.padding(10.dp)) {
                            Text(src.title, style = MaterialTheme.typography.labelLarge, color = ArenaTextPrimary)
                            Text("${src.publishedDate} • ${src.url}", style = MaterialTheme.typography.labelSmall, color = ArenaInfo, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(src.snippet, style = MaterialTheme.typography.bodySmall, color = ArenaTextSecondary, maxLines = 3, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TextButton(onClick = { viewModel.saveResearchToMemory(item) }) {
                Text(if (item.savedToMemory) "Saved ✓" else "Save to Memory", color = ArenaSuccess)
            }
            TextButton(onClick = {
                val report = buildString {
                    appendLine("# Research Report: ${item.query}")
                    appendLine("Category: ${item.category} | Status: ${item.verificationStatus}")
                    appendLine("Retrieved: ${formatTimestamp(item.retrievedAt)}")
                    appendLine()
                    appendLine(item.summary)
                    appendLine()
                    appendLine("## Sources")
                    sources.forEach { appendLine("- ${it.title} (${it.publishedDate}): ${it.url}") }
                }
                viewModel.shareText(report, item.query)
            }) {
                Text("Export", color = ArenaAccent)
            }
            TextButton(onClick = {
                viewModel.createNewConversation(
                    title = "Research: ${item.query.take(30)}",
                    projectId = item.projectId,
                    initialPrompt = "Analyze and check for contradictions in the following research findings for \"${item.query}\":\n\n${item.summary.take(1500)}"
                )
            }) {
                Text("Analyze in Chat", color = ArenaInfo)
            }
            IconButton(onClick = { viewModel.deleteResearch(item.id) }) {
                Icon(Icons.Outlined.DeleteOutline, contentDescription = "Delete research", tint = ArenaError, modifier = Modifier.size(18.dp))
            }
        }
    }
}
