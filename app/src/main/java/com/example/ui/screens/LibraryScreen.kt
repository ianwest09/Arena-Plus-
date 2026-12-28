package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
    val documents by viewModel.documents.collectAsStateWithLifecycle()
    val prompts by viewModel.promptTemplates.collectAsStateWithLifecycle()

    var selectedTab by remember { mutableIntStateOf(0) } // 0=Documents, 1=Prompt Library
    var search by remember { mutableStateOf("") }
    var viewingDoc by remember { mutableStateOf<DocumentEntity?>(null) }
    var showPromptEditor by remember { mutableStateOf(false) }
    var editingPrompt by remember { mutableStateOf<PromptTemplateEntity?>(null) }

    val filteredDocs = remember(documents, search) {
        if (search.isBlank()) documents
        else documents.filter {
            it.title.contains(search, true) || it.extractedText.contains(search, true) || it.detectedDatesCsv.contains(search, true)
        }
    }

    Box(modifier = modifier.fillMaxSize().background(ArenaBackground)) {
        Column(modifier = Modifier.fillMaxSize()) {
            TabRow(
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
                        OutlinedTextField(
                            value = search,
                            onValueChange = { search = it },
                            placeholder = { Text("Search imported documents & extracted text…") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth().testTag("library_search_input"),
                            shape = RoundedCornerShape(8.dp)
                        )
                    }
                    if (filteredDocs.isEmpty()) {
                        item {
                            EmptyStatePanel(
                                icon = Icons.Outlined.Description,
                                title = "No documents imported",
                                description = "Import TXT, MD, CSV, DOCX, XLSX, PDF, or images via Android Storage Access Framework. Files are stored locally and indexed for offline search.",
                                actionLabel = "Import document",
                                onAction = onImportDocumentRequest
                            )
                        }
                    } else {
                        items(filteredDocs, key = { it.id }) { doc ->
                            ArenaCard(onClick = { viewingDoc = doc }) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.Top
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(doc.title, style = MaterialTheme.typography.titleSmall, color = ArenaTextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(
                                            "${doc.fileExtension.uppercase()} • ${formatBytes(doc.sizeBytes)} • ${formatTimestamp(doc.createdAt)}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = ArenaAccent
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
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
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
                                        Icon(Icons.Outlined.VolumeUp, contentDescription = "Read document", tint = ArenaTextSecondary, modifier = Modifier.size(18.dp))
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
        AlertDialog(
            onDismissRequest = { viewingDoc = null },
            containerColor = ArenaPrimarySurface,
            title = { Text(doc.title, color = ArenaTextPrimary) },
            text = {
                Column(
                    modifier = Modifier.heightIn(max = 380.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(doc.extractionNote, style = MaterialTheme.typography.labelSmall, color = ArenaInfo)
                    if (doc.detectedDatesCsv.isNotBlank()) {
                        Text("Detected dates: ${doc.detectedDatesCsv}", style = MaterialTheme.typography.labelSmall, color = ArenaWarning)
                    }
                    if (doc.extractedTablesText.isNotBlank()) {
                        Text("Extracted table preview:", style = MaterialTheme.typography.labelMedium, color = ArenaAccent)
                        Text(doc.extractedTablesText, style = MaterialTheme.typography.labelSmall, color = ArenaTextPrimary)
                    }
                    Text(
                        doc.extractedText.ifBlank { doc.summary },
                        style = MaterialTheme.typography.bodySmall,
                        color = ArenaTextSecondary
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.shareToSpeechify(doc.extractedText.ifBlank { doc.summary }, doc.title)
                    viewingDoc = null
                }) { Text("Speechify", color = ArenaAccent) }
            },
            dismissButton = { TextButton(onClick = { viewingDoc = null }) { Text("Close") } }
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
