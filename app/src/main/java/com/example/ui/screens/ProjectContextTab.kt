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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.local.*
import com.example.data.preferences.StudioPreferences
import com.example.domain.ContextPackage
import com.example.ui.ArenaViewModel
import com.example.ui.components.ArenaCard
import com.example.ui.components.StatusPill
import com.example.ui.components.formatBytes
import com.example.ui.theme.*
import kotlinx.coroutines.launch

@Composable
fun ProjectContextPanel(
    project: ProjectEntity,
    projectMemories: List<MemoryEntity>,
    projectDocs: List<DocumentEntity>,
    decisions: List<DecisionEntity>,
    attachedDocIds: Set<String>,
    preferences: StudioPreferences,
    viewModel: ArenaViewModel,
    onImportDoc: () -> Unit,
    onLinkExistingDoc: () -> Unit,
    modifier: Modifier = Modifier
) {
    val scope = rememberCoroutineScope()
    val docEmbeddingSnapshot by viewModel.docEmbeddingSnapshot.collectAsState()
    val uiState by viewModel.uiState.collectAsState()
    var sampleQuery by remember(project.id) { mutableStateOf("Summarize current project goals, docs, and key decisions") }
    var simulatedPackage by remember(project.id) { mutableStateOf<ContextPackage?>(null) }
    var showCompiledPrompt by remember(project.id) { mutableStateOf(false) }

    val instrTokens = (project.instructions.length / 4)
    val approvedMemories = projectMemories.filter { it.status == "APPROVED" }
    val indexedDocs = projectDocs.filter { it.extractedText.isNotBlank() }
    val embeddedDocs = projectDocs.count { it.id in docEmbeddingSnapshot.indexedDocIds }
    val embeddedChunks = projectDocs.sumOf { docEmbeddingSnapshot.chunkCountFor(it.id) }

    LaunchedEffect(project.id, projectMemories.size, projectDocs.size, attachedDocIds, preferences.includeDocumentsInContext, preferences.includeGlobalMemoriesInContext, docEmbeddingSnapshot.persistedAtMs) {
        simulatedPackage = viewModel.previewProjectContext(project.id, sampleQuery)
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            ArenaCard(containerColor = ArenaSecondarySurface) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Project Context Intelligence", style = MaterialTheme.typography.titleSmall, color = ArenaTextPrimary)
                    TextButton(
                        onClick = { viewModel.rebuildDocumentSearchIndex() },
                        enabled = !uiState.isReindexingDocs,
                        modifier = Modifier.heightIn(min = 48.dp).testTag("project_reindex_embeddings_btn")
                    ) {
                        if (uiState.isReindexingDocs) {
                            CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp, color = ArenaAccent)
                            Spacer(modifier = Modifier.width(6.dp))
                        } else {
                            Icon(Icons.Outlined.Hub, contentDescription = null, modifier = Modifier.size(16.dp), tint = ArenaInfo)
                            Spacer(modifier = Modifier.width(4.dp))
                        }
                        Text(if (uiState.isReindexingDocs) "Indexing…" else "Index Docs", color = ArenaInfo)
                    }
                }
                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    StatusPill("~$instrTokens instr tok", ArenaAccent, ArenaAccentContainer)
                    StatusPill("${approvedMemories.size} memories", ArenaPurple, ArenaPurpleContainer)
                    StatusPill("${indexedDocs.size}/${projectDocs.size} extracted", ArenaSuccess, ArenaSuccessContainer)
                    StatusPill("$embeddedDocs embedded • $embeddedChunks chunks", ArenaInfo, ArenaInfoContainer)
                    StatusPill("${decisions.size} decisions", ArenaWarning, ArenaWarningContainer)
                }
                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Auto-include project documents", style = MaterialTheme.typography.bodyMedium, color = ArenaTextPrimary)
                        Text("Retrieves relevant extracted text automatically by query.", style = MaterialTheme.typography.labelSmall, color = ArenaTextSecondary)
                    }
                    Switch(
                        checked = preferences.includeDocumentsInContext,
                        onCheckedChange = { viewModel.setIncludeDocuments(it) },
                        modifier = Modifier.testTag("project_include_docs_switch")
                    )
                }
                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Include global user preferences", style = MaterialTheme.typography.bodyMedium, color = ArenaTextPrimary)
                        Text("Blends PERSONAL & PROFESSIONAL preferences alongside project context.", style = MaterialTheme.typography.labelSmall, color = ArenaTextSecondary)
                    }
                    Switch(
                        checked = preferences.includeGlobalMemoriesInContext,
                        onCheckedChange = { viewModel.setIncludeGlobalMemories(it) },
                        modifier = Modifier.testTag("project_include_global_mem_switch")
                    )
                }
            }
        }

        item {
            ArenaCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Pin Project Docs to Next Prompt", style = MaterialTheme.typography.titleSmall, color = ArenaTextPrimary)
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        TextButton(onClick = onLinkExistingDoc) { Text("Link", color = ArenaInfo) }
                        TextButton(onClick = onImportDoc) { Text("Upload", color = ArenaAccent) }
                    }
                }
                if (projectDocs.isEmpty()) {
                    Text(
                        "No documents linked to this project yet. Upload or link library documents to pin them into prompt context.",
                        style = MaterialTheme.typography.bodySmall,
                        color = ArenaTextSecondary
                    )
                } else {
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        projectDocs.forEach { doc ->
                            val attached = doc.id in attachedDocIds
                            FilterChip(
                                selected = attached,
                                onClick = { viewModel.toggleAttachDoc(doc.id) },
                                label = { Text(if (attached) "${doc.title} ✓" else doc.title, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                            )
                        }
                    }
                }
            }
        }

        item {
            ArenaCard {
                Text("Live Context Package Simulator", style = MaterialTheme.typography.titleSmall, color = ArenaTextPrimary)
                Spacer(modifier = Modifier.height(6.dp))
                OutlinedTextField(
                    value = sampleQuery,
                    onValueChange = { sampleQuery = it },
                    label = { Text("Test query against project context") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("project_context_query_input")
                )
                Spacer(modifier = Modifier.height(8.dp))
                Button(
                    onClick = {
                        scope.launch {
                            simulatedPackage = viewModel.previewProjectContext(project.id, sampleQuery)
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = ArenaAccent, contentColor = ArenaOnAccent),
                    modifier = Modifier.fillMaxWidth().testTag("project_simulate_context_btn")
                ) {
                    Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Simulate Context Package")
                }

                simulatedPackage?.let { pkg ->
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        StatusPill("~${pkg.estimatedTokens} total tok", ArenaAccent, ArenaAccentContainer)
                        StatusPill("${pkg.selectedMemoryTitles.size} mem injected", ArenaPurple, ArenaPurpleContainer)
                        StatusPill("${pkg.selectedDocTitles.size} doc injected", ArenaSuccess, ArenaSuccessContainer)
                        if (pkg.conflictWarnings.isNotEmpty()) {
                            StatusPill("${pkg.conflictWarnings.size} conflict(s)", ArenaWarning, ArenaWarningContainer)
                        }
                    }
                    if (pkg.selectedMemoryTitles.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(6.dp))
                        Text("Selected memories: ${pkg.selectedMemoryTitles.joinToString(", ")}", style = MaterialTheme.typography.labelSmall, color = ArenaTextSecondary)
                    }
                    if (pkg.selectedDocTitles.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Text("Selected documents: ${pkg.selectedDocTitles.joinToString(", ")}", style = MaterialTheme.typography.labelSmall, color = ArenaInfo)
                    }
                    if (pkg.conflictWarnings.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(4.dp))
                        pkg.conflictWarnings.forEach { warn ->
                            Text("⚠ $warn", style = MaterialTheme.typography.labelSmall, color = ArenaWarning)
                        }
                    }
                    TextButton(onClick = { showCompiledPrompt = !showCompiledPrompt }) {
                        Text(if (showCompiledPrompt) "Hide compiled system prompt" else "View compiled system prompt", color = ArenaAccent)
                    }
                    if (showCompiledPrompt) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(ArenaBackground)
                                .border(1.dp, ArenaBorder, RoundedCornerShape(8.dp))
                                .padding(10.dp)
                        ) {
                            Text(
                                text = pkg.systemPrompt,
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                color = ArenaTextSecondary
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun LinkExistingDocumentDialog(
    project: ProjectEntity,
    availableDocs: List<DocumentEntity>,
    onLinkDocument: (DocumentEntity) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ArenaPrimarySurface,
        title = { Text("Link Library Document to ${project.name}", color = ArenaTextPrimary) },
        text = {
            if (availableDocs.isEmpty()) {
                Text("All imported documents are already linked to this project.", style = MaterialTheme.typography.bodySmall, color = ArenaTextSecondary)
            } else {
                LazyColumn(
                    modifier = Modifier.heightIn(max = 340.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(availableDocs, key = { it.id }) { doc ->
                        ArenaCard(
                            onClick = {
                                onLinkDocument(doc)
                                onDismiss()
                            }
                        ) {
                            Text(doc.title, style = MaterialTheme.typography.titleSmall, color = ArenaTextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                "${doc.fileExtension.uppercase()} • ${formatBytes(doc.sizeBytes)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = ArenaAccent
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Close") } }
    )
}
