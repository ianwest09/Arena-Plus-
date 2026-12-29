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
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.local.DocumentEntity
import com.example.data.local.ProjectEntity
import com.example.domain.DocumentChunk
import com.example.domain.DocumentChunker
import com.example.domain.DocumentSearchUtils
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
    onDismiss: () -> Unit,
    initialSearchQuery: String = "",
    pinnedChunkKeys: Set<String> = emptySet(),
    onTogglePinChunk: (String) -> Unit = {},
    onSaveChunkToMemory: (DocumentChunk) -> Unit = {},
    onExportMarkdown: () -> Unit = {}
) {
    val context = LocalContext.current
    var selectedTab by remember(doc.id) { mutableIntStateOf(0) } // 0=Text, 1=Chunks, 2=Dates & Tables, 3=Context
    var isEditingText by remember(doc.id) { mutableStateOf(false) }
    var draftText by remember(doc.id, doc.extractedText) { mutableStateOf(doc.extractedText) }
    var showInDocSearch by remember(doc.id, initialSearchQuery) { mutableStateOf(initialSearchQuery.isNotBlank()) }
    var inDocSearch by remember(doc.id, initialSearchQuery) { mutableStateOf(initialSearchQuery) }
    var chunkSize by remember(doc.id) { mutableIntStateOf(800) }
    var chunkOverlap by remember(doc.id) { mutableIntStateOf(100) }
    var chunkQuery by remember(doc.id, initialSearchQuery) { mutableStateOf(initialSearchQuery) }
    val searchTokens = remember(inDocSearch) { DocumentSearchUtils.extractSearchTokens(inDocSearch) }
    val extractedChunks = remember(doc.id, doc.extractedText, doc.summary, chunkSize, chunkOverlap) {
        DocumentChunker.splitIntoChunks(
            documentId = doc.id,
            rawText = doc.extractedText.ifBlank { doc.summary },
            chunkSize = chunkSize,
            overlap = chunkOverlap
        )
    }
    val rankedChunks = remember(extractedChunks, chunkQuery) {
        if (chunkQuery.isBlank()) {
            extractedChunks.map { com.example.domain.ScoredDocumentChunk(it, 0f, emptyList()) }
        } else {
            DocumentChunker.rankChunksForQuery(chunkQuery, extractedChunks, topK = extractedChunks.size.coerceAtLeast(1))
        }
    }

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
                    Tab(selected = selectedTab == 0, onClick = { selectedTab = 0 }, text = { Text("Text", maxLines = 1) })
                    Tab(selected = selectedTab == 1, onClick = { selectedTab = 1 }, text = { Text("Chunks", maxLines = 1) }, modifier = Modifier.testTag("doc_tab_chunks"))
                    Tab(selected = selectedTab == 2, onClick = { selectedTab = 2 }, text = { Text("Data", maxLines = 1) })
                    Tab(selected = selectedTab == 3, onClick = { selectedTab = 3 }, text = { Text("Context", maxLines = 1) })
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
                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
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
                                OutlinedButton(onClick = onExportMarkdown) {
                                    Icon(Icons.Outlined.FileDownload, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Export .md")
                                }
                                OutlinedButton(onClick = { showInDocSearch = !showInDocSearch }) {
                                    Icon(Icons.Outlined.Search, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(if (showInDocSearch) "Hide Find" else "Find")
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
                                if (showInDocSearch) {
                                    OutlinedTextField(
                                        value = inDocSearch,
                                        onValueChange = { inDocSearch = it },
                                        placeholder = { Text("Highlight term in document…") },
                                        leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null, modifier = Modifier.size(18.dp), tint = ArenaAccent) },
                                        trailingIcon = {
                                            if (inDocSearch.isNotEmpty()) {
                                                IconButton(onClick = { inDocSearch = "" }) {
                                                    Icon(Icons.Outlined.Close, contentDescription = "Clear highlight", modifier = Modifier.size(18.dp))
                                                }
                                            }
                                        },
                                        singleLine = true,
                                        shape = RoundedCornerShape(8.dp),
                                        modifier = Modifier.fillMaxWidth().testTag("doc_in_text_search")
                                    )
                                }
                                val bodyText = doc.extractedText.ifBlank { doc.summary }
                                val matchCount = remember(bodyText, searchTokens) {
                                    if (searchTokens.isEmpty()) 0
                                    else {
                                        val lower = bodyText.lowercase()
                                        searchTokens.sumOf { token ->
                                            var c = 0
                                            var idx = 0
                                            while (idx >= 0) {
                                                val found = lower.indexOf(token, idx)
                                                if (found < 0) break
                                                c++
                                                idx = found + token.length
                                            }
                                            c
                                        }
                                    }
                                }
                                if (searchTokens.isNotEmpty()) {
                                    Text(
                                        "$matchCount highlight match(es) in preview",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (matchCount > 0) ArenaAccent else ArenaTextTertiary
                                    )
                                }
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(ArenaBackground)
                                        .border(1.dp, ArenaBorder, RoundedCornerShape(8.dp))
                                        .padding(10.dp)
                                ) {
                                    Text(
                                        text = highlightSearchSnippet(bodyText, searchTokens),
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
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            val pinnedForThisDoc = pinnedChunkKeys.count { it.startsWith("${doc.id}::") }
                            Text(
                                "${extractedChunks.size} chunk(s) • $pinnedForThisDoc pinned for multi-provider prompts",
                                style = MaterialTheme.typography.labelSmall,
                                color = ArenaAccent
                            )
                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("Size:", style = MaterialTheme.typography.labelSmall, color = ArenaTextSecondary)
                                listOf(400, 800, 1200, 1600).forEach { sz ->
                                    FilterChip(
                                        selected = chunkSize == sz,
                                        onClick = { chunkSize = sz },
                                        label = { Text("$sz") }
                                    )
                                }
                            }
                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("Overlap:", style = MaterialTheme.typography.labelSmall, color = ArenaTextSecondary)
                                listOf(0, 100, 200).forEach { ov ->
                                    FilterChip(
                                        selected = chunkOverlap == ov,
                                        onClick = { chunkOverlap = ov },
                                        label = { Text("$ov") }
                                    )
                                }
                            }
                            OutlinedTextField(
                                value = chunkQuery,
                                onValueChange = { chunkQuery = it },
                                placeholder = { Text("Rank chunks semantically by topic…") },
                                leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null, modifier = Modifier.size(18.dp), tint = ArenaAccent) },
                                trailingIcon = {
                                    if (chunkQuery.isNotEmpty()) {
                                        IconButton(onClick = { chunkQuery = "" }) {
                                            Icon(Icons.Outlined.Close, contentDescription = "Clear chunk search", modifier = Modifier.size(18.dp))
                                        }
                                    }
                                },
                                singleLine = true,
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier.fillMaxWidth().testTag("doc_chunk_search_input")
                            )
                            if (rankedChunks.isEmpty()) {
                                Text("No text extracted to chunk yet.", style = MaterialTheme.typography.bodySmall, color = ArenaTextSecondary)
                            } else {
                                rankedChunks.take(25).forEach { scored ->
                                    val chunk = scored.chunk
                                    val isPinned = chunk.key in pinnedChunkKeys
                                    val scorePct = (scored.semanticScore * 100f).toInt().coerceIn(0, 100)
                                    Surface(
                                        color = ArenaBackground,
                                        border = androidx.compose.foundation.BorderStroke(1.dp, if (isPinned) ArenaAccent else ArenaBorder),
                                        shape = RoundedCornerShape(8.dp),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text(
                                                    buildString {
                                                        append("Chunk #${chunk.index + 1} • ~${chunk.tokenEstimate} tok")
                                                        if (!chunk.headingHint.isNullOrBlank()) append(" • ${chunk.headingHint}")
                                                    },
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = ArenaAccent,
                                                    modifier = Modifier.weight(1f)
                                                )
                                                if (chunkQuery.isNotBlank()) {
                                                    StatusPill("$scorePct%", ArenaInfo, ArenaInfoContainer)
                                                }
                                            }
                                            Text(
                                                text = chunk.text.take(360) + if (chunk.text.length > 360) "…" else "",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = ArenaTextSecondary
                                            )
                                            Row(
                                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                FilterChip(
                                                    selected = isPinned,
                                                    onClick = { onTogglePinChunk(chunk.key) },
                                                    label = { Text(if (isPinned) "Pinned ✓" else "+ Context") },
                                                    modifier = Modifier.testTag("chunk_pin_chip_${chunk.index}")
                                                )
                                                TextButton(onClick = {
                                                    copyToClipboard(context, "${doc.title} #${chunk.index + 1}", chunk.text)
                                                    onNotify("Chunk #${chunk.index + 1} copied")
                                                }) { Text("Copy", color = ArenaTextSecondary) }
                                                TextButton(onClick = { onSaveChunkToMemory(chunk) }) {
                                                    Text("To Memory", color = ArenaSuccess)
                                                }
                                            }
                                        }
                                    }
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
                    3 -> {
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

@Composable
fun highlightSearchSnippet(text: String, tokens: List<String>): AnnotatedString {
    if (text.isEmpty() || tokens.isEmpty()) return AnnotatedString(text)
    return buildAnnotatedString {
        append(text)
        val lower = text.lowercase()
        for (token in tokens) {
            if (token.isEmpty()) continue
            var start = 0
            while (start < lower.length) {
                val idx = lower.indexOf(token, start)
                if (idx < 0) break
                val end = (idx + token.length).coerceAtMost(text.length)
                addStyle(
                    style = SpanStyle(
                        color = ArenaAccent,
                        background = ArenaAccentContainer,
                        fontWeight = FontWeight.SemiBold
                    ),
                    start = idx,
                    end = end
                )
                start = end
            }
        }
    }
}
