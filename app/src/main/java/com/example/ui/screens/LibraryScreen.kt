package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.NoteAdd
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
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
import com.example.data.local.DocumentEntity
import com.example.data.local.PromptTemplateEntity
import com.example.ui.ArenaViewModel
import com.example.ui.components.*
import com.example.ui.theme.*

@Composable
fun LibraryScreen(
    viewModel: ArenaViewModel,
    onImportDocumentRequest: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val preferences by viewModel.preferences.collectAsStateWithLifecycle()
    val documents by viewModel.documents.collectAsStateWithLifecycle()
    val projects by viewModel.projects.collectAsStateWithLifecycle()
    val prompts by viewModel.promptTemplates.collectAsStateWithLifecycle()

    var selectedTab by remember { mutableIntStateOf(0) } // 0=Documents, 1=Prompt Library
    var search by remember { mutableStateOf("") }
    var projectFilter by remember { mutableStateOf("ALL") } // "ALL", "UNASSIGNED", or projectId
    var viewingDocId by remember { mutableStateOf<String?>(null) }
    var showCreateTextDoc by remember { mutableStateOf(false) }
    var showPromptEditor by remember { mutableStateOf(false) }
    var editingPrompt by remember { mutableStateOf<PromptTemplateEntity?>(null) }

    val projectMap = remember(projects) { projects.associateBy { it.id } }
    val viewingDoc = remember(documents, viewingDocId) {
        viewingDocId?.let { id -> documents.firstOrNull { it.id == id } }
    }

    val totalIndexedBytes = remember(documents) { documents.sumOf { it.sizeBytes } }
    val filteredDocs = remember(documents, search, projectFilter) {
        documents.filter { doc ->
            val projectMatch = when (projectFilter) {
                "ALL" -> true
                "UNASSIGNED" -> doc.projectId == null
                else -> doc.projectId == projectFilter
            }
            val queryMatch = search.isBlank() ||
                doc.title.contains(search, true) ||
                doc.extractedText.contains(search, true) ||
                doc.detectedDatesCsv.contains(search, true) ||
                doc.extractedTablesText.contains(search, true)
            projectMatch && queryMatch
        }
    }

    Box(modifier = modifier.fillMaxSize().background(ArenaBackground)) {
        Column(modifier = Modifier.fillMaxSize()) {
            PrimaryTabRow(
                selectedTabIndex = selectedTab,
                containerColor = ArenaPrimarySurface,
                contentColor = ArenaAccent
            ) {
                Tab(selected = selectedTab == 0, onClick = { selectedTab = 0 }, text = { Text("Documents (${documents.size})") })
                Tab(selected = selectedTab == 1, onClick = { selectedTab = 1 }, text = { Text("Prompts (${prompts.size})") })
            }

            if (selectedTab == 0) {
                LazyColumn(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    item {
                        ArenaCard(containerColor = ArenaSecondarySurface) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Document Extraction & Context", style = MaterialTheme.typography.titleSmall, color = ArenaTextPrimary)
                                    Text(
                                        "${documents.size} indexed • ${formatBytes(totalIndexedBytes)} • ${uiState.attachedDocIds.size} pinned to chat",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = ArenaTextSecondary
                                    )
                                }
                                Switch(
                                    checked = preferences.includeDocumentsInContext,
                                    onCheckedChange = { viewModel.setIncludeDocuments(it) },
                                    modifier = Modifier.testTag("library_auto_context_switch")
                                )
                            }
                            Text(
                                text = if (preferences.includeDocumentsInContext) {
                                    "Auto-context ON: matching extracted docs inject into AI prompts automatically."
                                } else {
                                    "Auto-context OFF: only explicitly pinned documents are injected."
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = if (preferences.includeDocumentsInContext) ArenaSuccess else ArenaWarning
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                Button(
                                    onClick = onImportDocumentRequest,
                                    colors = ButtonDefaults.buttonColors(containerColor = ArenaAccent, contentColor = ArenaOnAccent),
                                    modifier = Modifier.weight(1f).testTag("library_upload_btn")
                                ) {
                                    Icon(Icons.Rounded.UploadFile, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Upload File")
                                }
                                OutlinedButton(
                                    onClick = { showCreateTextDoc = true },
                                    modifier = Modifier.weight(1f).testTag("library_paste_btn")
                                ) {
                                    Icon(Icons.AutoMirrored.Outlined.NoteAdd, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Paste Note")
                                }
                            }
                        }
                    }
                    item {
                        OutlinedTextField(
                            value = search,
                            onValueChange = { search = it },
                            placeholder = { Text("Search documents, extracted text, dates, tables…") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth().testTag("library_search_input"),
                            shape = RoundedCornerShape(8.dp)
                        )
                    }
                    if (projects.isNotEmpty() || documents.isNotEmpty()) {
                        item {
                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                FilterChip(
                                    selected = projectFilter == "ALL",
                                    onClick = { projectFilter = "ALL" },
                                    label = { Text("All (${documents.size})") }
                                )
                                FilterChip(
                                    selected = projectFilter == "UNASSIGNED",
                                    onClick = { projectFilter = "UNASSIGNED" },
                                    label = { Text("Global (${documents.count { it.projectId == null }})") }
                                )
                                projects.forEach { proj ->
                                    val count = documents.count { it.projectId == proj.id }
                                    FilterChip(
                                        selected = projectFilter == proj.id,
                                        onClick = { projectFilter = proj.id },
                                        label = { Text("${proj.name} ($count)") }
                                    )
                                }
                            }
                        }
                    }
                    if (filteredDocs.isEmpty()) {
                        item {
                            EmptyStatePanel(
                                icon = Icons.Outlined.Description,
                                title = "No matching documents",
                                description = "Upload TXT, MD, CSV, JSON, DOCX, XLSX, PDF, or images via Android Storage Access Framework, or paste structured notes directly.",
                                actionLabel = "Upload document",
                                onAction = onImportDocumentRequest
                            )
                        }
                    } else {
                        items(filteredDocs, key = { it.id }) { doc ->
                            val isAttached = doc.id in uiState.attachedDocIds
                            val linkedProject = doc.projectId?.let { projectMap[it]?.name }
                            val wordCount = doc.extractedText.split(Regex("\\s+")).count { it.isNotBlank() }

                            ArenaCard(
                                onClick = { viewingDocId = doc.id },
                                borderColor = if (isAttached) ArenaAccent else ArenaBorder
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.Top
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(doc.title, style = MaterialTheme.typography.titleSmall, color = ArenaTextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(
                                            buildString {
                                                append(doc.fileExtension.uppercase())
                                                append(" • ${formatBytes(doc.sizeBytes)}")
                                                if (wordCount > 0) append(" • $wordCount words")
                                                if (linkedProject != null) append(" • $linkedProject")
                                            },
                                            style = MaterialTheme.typography.labelSmall,
                                            color = ArenaAccent,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    StatusPill(
                                        if (doc.extractedText.isNotBlank()) "Indexed" else "Stored",
                                        if (doc.extractedText.isNotBlank()) ArenaSuccess else ArenaWarning,
                                        if (doc.extractedText.isNotBlank()) ArenaSuccessContainer else ArenaWarningContainer
                                    )
                                }
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(doc.extractionNote, style = MaterialTheme.typography.labelSmall, color = ArenaTextTertiary)
                                if (doc.detectedDatesCsv.isNotBlank()) {
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Text("Dates: ${doc.detectedDatesCsv}", style = MaterialTheme.typography.labelSmall, color = ArenaInfo, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                Spacer(modifier = Modifier.height(6.dp))
                                Row(
                                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    FilterChip(
                                        selected = isAttached,
                                        onClick = { viewModel.toggleAttachDoc(doc.id) },
                                        label = { Text(if (isAttached) "In Context ✓" else "+ Context") },
                                        modifier = Modifier.testTag("doc_context_chip_${doc.id}")
                                    )
                                    TextButton(onClick = { viewingDocId = doc.id }) { Text("Inspect", color = ArenaInfo) }
                                    TextButton(onClick = {
                                        viewModel.toggleAttachDoc(doc.id)
                                        viewModel.createNewConversation(
                                            title = "Doc Q&A: ${doc.title.take(26)}",
                                            projectId = doc.projectId,
                                            initialPrompt = "Summarize the key points, dates, and action items from the attached document \"${doc.title}\"."
                                        )
                                    }) { Text("Ask AI", color = ArenaAccent) }
                                    TextButton(onClick = { viewModel.saveDocumentToMemory(doc) }) {
                                        Text(if (doc.memorySaved) "Saved ✓" else "To Memory", color = ArenaSuccess)
                                    }
                                    IconButton(onClick = {
                                        viewModel.speakText(doc.extractedText.ifBlank { doc.summary }, doc.title)
                                    }) {
                                        Icon(Icons.AutoMirrored.Outlined.VolumeUp, contentDescription = "Read document", tint = ArenaTextSecondary, modifier = Modifier.size(18.dp))
                                    }
                                    IconButton(onClick = {
                                        viewModel.shareToSpeechify(doc.extractedText.ifBlank { doc.summary }, doc.title)
                                    }) {
                                        Icon(Icons.Outlined.RecordVoiceOver, contentDescription = "Share document to Speechify", tint = ArenaAccent, modifier = Modifier.size(18.dp))
                                    }
                                    IconButton(onClick = { viewModel.deleteDocument(doc) }) {
                                        Icon(Icons.Outlined.DeleteOutline, contentDescription = "Delete document", tint = ArenaError, modifier = Modifier.size(18.dp))
                                    }
                                }
                            }
                        }
                    }
                    item { Spacer(modifier = Modifier.height(72.dp)) }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (prompts.isEmpty()) {
                        item {
                            EmptyStatePanel(
                                icon = Icons.Outlined.AutoStories,
                                title = "Prompt Library is empty",
                                description = "Save reusable, versioned prompts for costing reviews, tech packs, research audits, or code reviews.",
                                actionLabel = "New prompt",
                                onAction = { editingPrompt = null; showPromptEditor = true }
                            )
                        }
                    } else {
                        items(prompts, key = { it.id }) { tpl ->
                            ArenaCard {
                                Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                                    Text(tpl.title, style = MaterialTheme.typography.titleSmall, color = ArenaTextPrimary, modifier = Modifier.weight(1f))
                                    StatusPill("v${tpl.version}", ArenaInfo, ArenaInfoContainer)
                                }
                                Text(tpl.category, style = MaterialTheme.typography.labelSmall, color = ArenaAccent)
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(tpl.body, style = MaterialTheme.typography.bodySmall, color = ArenaTextSecondary, maxLines = 4, overflow = TextOverflow.Ellipsis)
                                Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                                    TextButton(onClick = { viewModel.createNewConversation(title = tpl.title, initialPrompt = tpl.body) }) {
                                        Text("Use in Chat", color = ArenaAccent)
                                    }
                                    TextButton(onClick = {
                                        copyToClipboard(context, tpl.title, tpl.body)
                                        viewModel.postMessage("Prompt copied")
                                    }) { Text("Copy", color = ArenaTextSecondary) }
                                    IconButton(onClick = { editingPrompt = tpl; showPromptEditor = true }) {
                                        Icon(Icons.Outlined.Edit, contentDescription = "Edit prompt", tint = ArenaTextSecondary, modifier = Modifier.size(18.dp))
                                    }
                                    IconButton(onClick = { viewModel.deletePromptTemplate(tpl.id) }) {
                                        Icon(Icons.Outlined.DeleteOutline, contentDescription = "Delete prompt", tint = ArenaError, modifier = Modifier.size(18.dp))
                                    }
                                }
                            }
                        }
                    }
                    item { Spacer(modifier = Modifier.height(72.dp)) }
                }
            }
        }

        FloatingActionButton(
            onClick = {
                if (selectedTab == 0) onImportDocumentRequest()
                else { editingPrompt = null; showPromptEditor = true }
            },
            containerColor = ArenaAccent,
            contentColor = ArenaOnAccent,
            modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp).testTag("library_fab")
        ) {
            Icon(
                if (selectedTab == 0) Icons.Rounded.UploadFile else Icons.Rounded.Add,
                contentDescription = if (selectedTab == 0) "Import document" else "New prompt"
            )
        }
    }

    viewingDoc?.let { doc ->
        DocumentExtractionDialog(
            doc = doc,
            projects = projects,
            isAttachedToContext = doc.id in uiState.attachedDocIds,
            onToggleAttach = { viewModel.toggleAttachDoc(doc.id) },
            onAssignProject = { projId -> viewModel.assignDocumentProject(doc, projId) },
            onUpdateExtractedText = { updated -> viewModel.updateDocumentExtractedText(doc, updated) },
            onSaveToMemory = { viewModel.saveDocumentToMemory(doc) },
            onAskAi = {
                if (doc.id !in uiState.attachedDocIds) viewModel.toggleAttachDoc(doc.id)
                viewModel.createNewConversation(
                    title = "Doc Q&A: ${doc.title.take(26)}",
                    projectId = doc.projectId,
                    initialPrompt = "Summarize the key points, dates, and action items from \"${doc.title}\"."
                )
                viewingDocId = null
            },
            onSpeechify = {
                viewModel.shareToSpeechify(doc.extractedText.ifBlank { doc.summary }, doc.title)
                viewingDocId = null
            },
            onNotify = { viewModel.postMessage(it) },
            onDismiss = { viewingDocId = null }
        )
    }

    if (showCreateTextDoc) {
        CreateTextDocumentDialog(
            projects = projects,
            initialProjectId = projectFilter.takeIf { it != "ALL" && it != "UNASSIGNED" },
            onCreate = { title, body, ext, projId ->
                viewModel.createTextDocument(title, body, ext, projId)
                showCreateTextDoc = false
            },
            onDismiss = { showCreateTextDoc = false }
        )
    }

    if (showPromptEditor) {
        var title by remember { mutableStateOf(editingPrompt?.title.orEmpty()) }
        var cat by remember { mutableStateOf(editingPrompt?.category ?: "General") }
        var body by remember { mutableStateOf(editingPrompt?.body.orEmpty()) }
        var tags by remember { mutableStateOf(editingPrompt?.tagsCsv.orEmpty()) }

        AlertDialog(
            onDismissRequest = { showPromptEditor = false },
            containerColor = ArenaPrimarySurface,
            title = { Text(if (editingPrompt == null) "New Prompt Template" else "Edit Prompt (new version)", color = ArenaTextPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Title") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = cat, onValueChange = { cat = it }, label = { Text("Category") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = body, onValueChange = { body = it }, label = { Text("Prompt text") }, minLines = 4, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = tags, onValueChange = { tags = it }, label = { Text("Tags") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (title.isNotBlank() && body.isNotBlank()) viewModel.savePromptTemplate(editingPrompt, title, cat, body, tags)
                        showPromptEditor = false
                    },
                    enabled = title.isNotBlank() && body.isNotBlank(),
                    colors = ButtonDefaults.buttonColors(containerColor = ArenaAccent, contentColor = ArenaOnAccent)
                ) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { showPromptEditor = false }) { Text("Cancel") } }
        )
    }
}
