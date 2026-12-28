package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.local.DocumentEntity
import com.example.data.local.ProjectEntity
import com.example.ui.components.StatusPill
import com.example.ui.components.copyToClipboard
import com.example.ui.components.formatBytes
import com.example.ui.theme.*

@Composable
fun DocumentExtractionDialog(
    doc: DocumentEntity,
    projects: List<ProjectEntity>,
    isAttachedToContext: Boolean,
    onToggleAttach: () -> Unit,
    onAssignProject: (String?) -> Unit,
    onUpdateExtractedText: (String) -> Unit,
    onSaveToMemory: () -> Unit,
    onAskAi: () -> Unit,
    onSpeechify: () -> Unit,
    onNotify: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var selectedTab by remember(doc.id) { mutableIntStateOf(0) } // 0=Text, 1=Dates & Tables, 2=Context
    var isEditingText by remember(doc.id) { mutableStateOf(false) }
    var draftText by remember(doc.id, doc.extractedText) { mutableStateOf(doc.extractedText) }

    val wordCount = remember(doc.extractedText) {
        doc.extractedText.split(Regex("\\s+")).count { it.isNotBlank() }
    }
    val estTokens = remember(doc.extractedText) {
        (doc.extractedText.length / 4).coerceAtLeast(if (doc.extractedText.isBlank()) 0 else 1)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ArenaPrimarySurface,
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(doc.title, color = ArenaTextPrimary, style = MaterialTheme.typography.titleMedium)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    StatusPill(doc.fileExtension.uppercase(), ArenaAccent, ArenaAccentContainer)
                    StatusPill(formatBytes(doc.sizeBytes), ArenaTextSecondary, ArenaSecondarySurface)
                    StatusPill("$wordCount words • ~$estTokens tok", ArenaInfo, ArenaInfoContainer)
                }
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                PrimaryTabRow(
                    selectedTabIndex = selectedTab,
                    containerColor = ArenaSecondarySurface,
                    contentColor = ArenaAccent,
                    modifier = Modifier.clip(RoundedCornerShape(8.dp))
                ) {
                    Tab(selected = selectedTab == 0, onClick = { selectedTab = 0 }, text = { Text("Text") })
                    Tab(selected = selectedTab == 1, onClick = { selectedTab = 1 }, text = { Text("Data") })
                    Tab(selected = selectedTab == 2, onClick = { selectedTab = 2 }, text = { Text("Context") })
                }

                when (selectedTab) {
                    0 -> {
                        Column(
                            modifier = Modifier
                                .weight(1f, fill = false)
                                .verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(doc.extractionNote, style = MaterialTheme.typography.labelSmall, color = ArenaInfo)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(
                                    onClick = {
                                        copyToClipboard(context, doc.title, doc.extractedText.ifBlank { doc.summary })
                                        onNotify("Extracted text copied")
                                    }
                                ) {
                                    Icon(Icons.Outlined.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Copy")
                                }
                                OutlinedButton(onClick = { isEditingText = !isEditingText }) {
                                    Icon(Icons.Outlined.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(if (isEditingText) "Preview" else "Edit / Paste OCR")
                                }
                            }
                            if (isEditingText) {
                                OutlinedTextField(
                                    value = draftText,
                                    onValueChange = { draftText = it },
                                    label = { Text("Extracted content (re-indexed on save)") },
                                    minLines = 6,
                                    maxLines = 12,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("doc_extracted_edit_input")
                                )
                                Button(
                                    onClick = {
                                        onUpdateExtractedText(draftText)
                                        isEditingText = false
                                    },
                                    colors = ButtonDefaults.buttonColors(containerColor = ArenaAccent, contentColor = ArenaOnAccent),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text("Save & Re-index")
                                }
                            } else {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(ArenaBackground)
                                        .border(1.dp, ArenaBorder, RoundedCornerShape(8.dp))
                                        .padding(10.dp)
                                ) {
                                    Text(
                                        text = doc.extractedText.ifBlank { doc.summary },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = ArenaTextSecondary
                                    )
                                }
                            }
                        }
                    }
                    1 -> {
                        Column(
                            modifier = Modifier
                                .weight(1f, fill = false)
                                .verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text("Detected Dates", style = MaterialTheme.typography.labelMedium, color = ArenaAccent)
                            val dates = doc.detectedDatesCsv.split(",").map { it.trim() }.filter { it.isNotBlank() }
                            if (dates.isEmpty()) {
                                Text("No dates detected in extracted text.", style = MaterialTheme.typography.bodySmall, color = ArenaTextSecondary)
                            } else {
                                Row(
                                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    dates.forEach { d ->
                                        StatusPill(d, ArenaWarning, ArenaWarningContainer, Icons.Outlined.Event)
                                    }
                                }
                            }
                            HorizontalDivider(color = ArenaBorder)
                            Text("Extracted Tables & Structured Rows", style = MaterialTheme.typography.labelMedium, color = ArenaAccent)
                            if (doc.extractedTablesText.isBlank()) {
                                Text("No CSV or pipe-delimited tables detected.", style = MaterialTheme.typography.bodySmall, color = ArenaTextSecondary)
                            } else {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(ArenaBackground)
                                        .border(1.dp, ArenaBorder, RoundedCornerShape(8.dp))
                                        .horizontalScroll(rememberScrollState())
                                        .padding(10.dp)
                                ) {
                                    Text(
                                        text = doc.extractedTablesText,
                                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                        color = ArenaTextPrimary
                                    )
                                }
                            }
                        }
                    }
                    2 -> {
                        Column(
                            modifier = Modifier
                                .weight(1f, fill = false)
                                .verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Active Chat Context", style = MaterialTheme.typography.titleSmall, color = ArenaTextPrimary)
                                    Text("Include this document explicitly in the next prompt.", style = MaterialTheme.typography.bodySmall, color = ArenaTextSecondary)
                                }
                                Switch(checked = isAttachedToContext, onCheckedChange = { onToggleAttach() })
                            }
                            HorizontalDivider(color = ArenaBorder)
                            Text("Project Assignment", style = MaterialTheme.typography.labelMedium, color = ArenaAccent)
                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                FilterChip(
                                    selected = doc.projectId == null,
                                    onClick = { onAssignProject(null) },
                                    label = { Text("Global Library") }
                                )
                                projects.forEach { proj ->
                                    FilterChip(
                                        selected = doc.projectId == proj.id,
                                        onClick = { onAssignProject(proj.id) },
                                        label = { Text(proj.name) }
                                    )
                                }
                            }
                            HorizontalDivider(color = ArenaBorder)
                            Text("Prompt Injection Preview (first 1,600 chars)", style = MaterialTheme.typography.labelMedium, color = ArenaAccent)
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(ArenaBackground)
                                    .border(1.dp, ArenaBorder, RoundedCornerShape(8.dp))
                                    .padding(10.dp)
                            ) {
                                Text(
                                    text = doc.extractedText.take(1600).ifBlank { doc.summary },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = ArenaTextSecondary
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                OutlinedButton(onClick = onSaveToMemory, modifier = Modifier.weight(1f)) {
                                    Text(if (doc.memorySaved) "Saved to Memory" else "To Memory")
                                }
                                Button(
                                    onClick = onAskAi,
                                    colors = ButtonDefaults.buttonColors(containerColor = ArenaAccent, contentColor = ArenaOnAccent),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text("Ask AI")
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onSpeechify) { Text("Speechify", color = ArenaAccent) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        }
    )
}

@Composable
fun CreateTextDocumentDialog(
    projects: List<ProjectEntity>,
    initialProjectId: String? = null,
    onCreate: (title: String, rawText: String, extension: String, projectId: String?) -> Unit,
    onDismiss: () -> Unit
) {
    var title by remember { mutableStateOf("") }
    var text by remember { mutableStateOf("") }
    var ext by remember { mutableStateOf("md") }
    var selectedProjectId by remember { mutableStateOf(initialProjectId) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ArenaPrimarySurface,
        title = { Text("Create / Paste Document", color = ArenaTextPrimary, fontWeight = FontWeight.SemiBold) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Document title") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("create_doc_title_input")
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("md", "txt", "csv", "json").forEach { format ->
                        FilterChip(
                            selected = ext == format,
                            onClick = { ext = format },
                            label = { Text(format.uppercase()) }
                        )
                    }
                }
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    label = { Text("Paste text, Markdown, CSV, or notes") },
                    minLines = 5,
                    maxLines = 10,
                    modifier = Modifier.fillMaxWidth().testTag("create_doc_body_input")
                )
                if (projects.isNotEmpty()) {
                    Text("Link to Project (optional)", style = MaterialTheme.typography.labelSmall, color = ArenaTextSecondary)
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        FilterChip(selected = selectedProjectId == null, onClick = { selectedProjectId = null }, label = { Text("Global") })
                        projects.forEach { p ->
                            FilterChip(selected = selectedProjectId == p.id, onClick = { selectedProjectId = p.id }, label = { Text(p.name) })
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (title.isNotBlank() && text.isNotBlank()) {
                        onCreate(title, text, ext, selectedProjectId)
                    }
                },
                enabled = title.isNotBlank() && text.isNotBlank(),
                colors = ButtonDefaults.buttonColors(containerColor = ArenaAccent, contentColor = ArenaOnAccent),
                modifier = Modifier.testTag("create_doc_save_btn")
            ) { Text("Index Document") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
