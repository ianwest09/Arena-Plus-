package com.example.ui.screens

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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.data.local.DocumentEntity
import com.example.domain.DocumentComparativeEngine
import com.example.domain.DocumentComparisonReport
import com.example.ui.components.ArenaCard
import com.example.ui.components.StatusPill
import com.example.ui.components.copyToClipboard
import com.example.ui.theme.*

@Composable
fun MultiDocumentComparisonDialog(
    allDocuments: List<DocumentEntity>,
    initialSelectedDocIds: Set<String> = emptySet(),
    onAnalyzeInChat: (List<DocumentEntity>, initialPrompt: String) -> Unit,
    onExportMarkdown: (DocumentComparisonReport) -> Unit,
    onNotify: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var selectedIds by remember {
        mutableStateOf(
            if (initialSelectedDocIds.size >= 2) initialSelectedDocIds
            else allDocuments.take(2).map { it.id }.toSet()
        )
    }

    val selectedDocs = remember(allDocuments, selectedIds) {
        allDocuments.filter { it.id in selectedIds }
    }

    val report = remember(selectedDocs) {
        DocumentComparativeEngine.compare(selectedDocs)
    }

    var selectedTab by remember { mutableIntStateOf(0) } // 0=Themes & Citations, 1=Matrix, 2=Unique Perspectives

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .background(ArenaBackground),
            color = ArenaBackground
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp, vertical = 20.dp)
            ) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            "Multi-Document Comparative Analysis",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = ArenaTextPrimary
                        )
                        Text(
                            "${selectedDocs.size} source(s) selected • ${report.commonThemes.size} cross-citation theme(s)",
                            style = MaterialTheme.typography.labelSmall,
                            color = ArenaAccent
                        )
                    }
                    IconButton(onClick = onDismiss, modifier = Modifier.testTag("multi_doc_close_btn")) {
                        Icon(Icons.Outlined.Close, contentDescription = "Close", tint = ArenaTextSecondary)
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                // Document Selection Strip
                Text("Select documents to compare:", style = MaterialTheme.typography.labelSmall, color = ArenaTextSecondary)
                Spacer(modifier = Modifier.height(4.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    allDocuments.forEach { doc ->
                        val isSelected = doc.id in selectedIds
                        FilterChip(
                            selected = isSelected,
                            onClick = {
                                selectedIds = if (isSelected) {
                                    if (selectedIds.size > 2) selectedIds - doc.id else selectedIds
                                } else {
                                    selectedIds + doc.id
                                }
                            },
                            label = { Text(doc.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            leadingIcon = if (isSelected) {
                                { Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(14.dp)) }
                            } else null
                        )
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                // Tabs
                PrimaryTabRow(
                    selectedTabIndex = selectedTab,
                    containerColor = ArenaPrimarySurface,
                    contentColor = ArenaAccent
                ) {
                    Tab(
                        selected = selectedTab == 0,
                        onClick = { selectedTab = 0 },
                        text = { Text("Shared Themes (${report.commonThemes.size})", maxLines = 1) }
                    )
                    Tab(
                        selected = selectedTab == 1,
                        onClick = { selectedTab = 1 },
                        text = { Text("Source Matrix (${report.matrix.size})", maxLines = 1) }
                    )
                    Tab(
                        selected = selectedTab == 2,
                        onClick = { selectedTab = 2 },
                        text = { Text("Unique Angles", maxLines = 1) }
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))

                // Content
                Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    when (selectedTab) {
                        0 -> {
                            LazyColumn(
                                modifier = Modifier.fillMaxSize(),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                item {
                                    ArenaCard(containerColor = ArenaSecondarySurface) {
                                        Text("Synthesis Summary", style = MaterialTheme.typography.titleSmall, color = ArenaTextPrimary)
                                        Spacer(modifier = Modifier.height(4.dp))
                                        Text(report.comparativeSummary, style = MaterialTheme.typography.bodySmall, color = ArenaTextSecondary)
                                    }
                                }

                                if (report.commonThemes.isEmpty()) {
                                    item {
                                        ArenaCard {
                                            Text(
                                                "No strong overlapping themes detected yet. Try selecting documents that share common subject matter or terminology.",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = ArenaTextTertiary
                                            )
                                        }
                                    }
                                } else {
                                    items(report.commonThemes, key = { it.topic }) { theme ->
                                        ArenaCard(borderColor = ArenaAccent.copy(alpha = 0.45f)) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text(theme.topic, style = MaterialTheme.typography.titleSmall, color = ArenaTextPrimary)
                                                StatusPill("${theme.citations.size} citations", ArenaAccent, ArenaAccentContainer)
                                            }
                                            Spacer(modifier = Modifier.height(8.dp))
                                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                                theme.citations.forEach { cit ->
                                                    Surface(
                                                        shape = RoundedCornerShape(8.dp),
                                                        color = ArenaPrimarySurface,
                                                        border = androidx.compose.foundation.BorderStroke(1.dp, ArenaBorder),
                                                        modifier = Modifier.fillMaxWidth()
                                                    ) {
                                                        Column(modifier = Modifier.padding(10.dp)) {
                                                            Row(
                                                                modifier = Modifier.fillMaxWidth(),
                                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                                verticalAlignment = Alignment.CenterVertically
                                                            ) {
                                                                Text(
                                                                    cit.docTitle,
                                                                    style = MaterialTheme.typography.labelSmall,
                                                                    fontWeight = FontWeight.SemiBold,
                                                                    color = ArenaInfo
                                                                )
                                                                Text(
                                                                    "Chunk #${cit.chunkIndex}",
                                                                    style = MaterialTheme.typography.labelSmall,
                                                                    color = ArenaTextTertiary
                                                                )
                                                            }
                                                            Spacer(modifier = Modifier.height(4.dp))
                                                            Text(
                                                                "\"${cit.excerpt}\"",
                                                                style = MaterialTheme.typography.bodySmall,
                                                                color = ArenaTextSecondary
                                                            )
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        1 -> {
                            LazyColumn(
                                modifier = Modifier.fillMaxSize(),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                items(report.matrix, key = { it.docId }) { row ->
                                    ArenaCard {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.Top
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(row.title, style = MaterialTheme.typography.titleSmall, color = ArenaTextPrimary)
                                                Text(
                                                    "${row.extension} • ${row.wordCount} words",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = ArenaTextSecondary
                                                )
                                            }
                                            StatusPill(row.extension, ArenaPurple, ArenaPurpleContainer)
                                        }

                                        Spacer(modifier = Modifier.height(6.dp))
                                        if (row.keyPhrases.isNotEmpty()) {
                                            Text("Key Topics:", style = MaterialTheme.typography.labelSmall, color = ArenaAccent)
                                            Row(
                                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                                            ) {
                                                row.keyPhrases.forEach { phrase ->
                                                    StatusPill("#$phrase", ArenaAccent, ArenaAccentContainer)
                                                }
                                            }
                                        }

                                        if (row.detectedDates.isNotEmpty()) {
                                            Spacer(modifier = Modifier.height(6.dp))
                                            Text("Chronology & Dates:", style = MaterialTheme.typography.labelSmall, color = ArenaInfo)
                                            Text(
                                                row.detectedDates.joinToString(", "),
                                                style = MaterialTheme.typography.bodySmall,
                                                color = ArenaTextSecondary
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        2 -> {
                            LazyColumn(
                                modifier = Modifier.fillMaxSize(),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                items(selectedDocs, key = { it.id }) { doc ->
                                    val unique = report.uniquePerspectives[doc.id] ?: emptyList()
                                    ArenaCard {
                                        Text(doc.title, style = MaterialTheme.typography.titleSmall, color = ArenaTextPrimary)
                                        Spacer(modifier = Modifier.height(4.dp))
                                        if (unique.isNotEmpty()) {
                                            Text("Distinctive Terminology:", style = MaterialTheme.typography.labelSmall, color = ArenaSuccess)
                                            Row(
                                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                                            ) {
                                                unique.forEach { term ->
                                                    StatusPill(term, ArenaSuccess, ArenaSuccessContainer)
                                                }
                                            }
                                        }
                                        if (doc.summary.isNotBlank()) {
                                            Spacer(modifier = Modifier.height(6.dp))
                                            Text("Summary:", style = MaterialTheme.typography.labelSmall, color = ArenaTextSecondary)
                                            Text(doc.summary, style = MaterialTheme.typography.bodySmall, color = ArenaTextSecondary)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                // Bottom Action Bar
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            copyToClipboard(context, "Comparative Analysis", report.fullMarkdown)
                            onNotify("Copied Markdown report to clipboard")
                        },
                        modifier = Modifier.weight(1f).testTag("multi_doc_copy_btn")
                    ) {
                        Icon(Icons.Outlined.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Copy .md")
                    }

                    OutlinedButton(
                        onClick = { onExportMarkdown(report) },
                        modifier = Modifier.weight(1f).testTag("multi_doc_export_btn")
                    ) {
                        Icon(Icons.Outlined.FileDownload, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Export .md")
                    }

                    Button(
                        onClick = {
                            val titles = selectedDocs.joinToString(", ") { "\"${it.title}\"" }
                            val prompt = "Provide a deep comparative synthesis, contrasting analysis, and timeline cross-check between the following attached documents: $titles."
                            onAnalyzeInChat(selectedDocs, prompt)
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = ArenaAccent, contentColor = ArenaOnAccent),
                        modifier = Modifier.weight(1.3f).testTag("multi_doc_analyze_chat_btn")
                    ) {
                        Icon(Icons.Rounded.ChatBubbleOutline, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Analyze in Chat")
                    }
                }
            }
        }
    }
}
