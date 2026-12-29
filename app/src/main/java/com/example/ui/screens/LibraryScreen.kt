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
import com.example.domain.DocumentSearchUtils
import com.example.domain.PromptTemplateEngine
import com.example.ui.ArenaViewModel
import com.example.ui.components.*
import com.example.ui.theme.*
import kotlinx.coroutines.launch

@Composable
fun LibraryScreen(
    viewModel: ArenaViewModel,
    onImportDocumentRequest: () -> Unit,
    onExportDocumentMarkdown: (com.example.domain.DocumentExportBundle) -> Unit,
    onExportComparisonMarkdown: (com.example.domain.DocumentComparisonReport) -> Unit = {},
    modifier: Modifier = Modifier,
    syncViewModel: com.example.firebase.FirestoreSyncViewModel? = null
) {
    val context = LocalContext.current
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val preferences by viewModel.preferences.collectAsStateWithLifecycle()
    val documents by viewModel.documents.collectAsStateWithLifecycle()
    val searchResults by viewModel.documentSearchResults.collectAsStateWithLifecycle()
    val projects by viewModel.projects.collectAsStateWithLifecycle()
    val prompts by viewModel.promptTemplates.collectAsStateWithLifecycle()
    val providers by viewModel.providers.collectAsStateWithLifecycle()
    val isOnline by viewModel.isOnline.collectAsStateWithLifecycle()
    val memories by viewModel.memories.collectAsStateWithLifecycle()
    val docEmbeddingStats by viewModel.docEmbeddingStats.collectAsStateWithLifecycle()
    val docEmbeddingSnapshot by viewModel.docEmbeddingSnapshot.collectAsStateWithLifecycle()

    val scope = rememberCoroutineScope()
    var selectedTab by remember { mutableIntStateOf(0) } // 0=Documents, 1=Prompt Library
    var viewingDocId by remember { mutableStateOf<String?>(null) }
    var showCreateTextDoc by remember { mutableStateOf(false) }
    var showComparisonDialog by remember { mutableStateOf(false) }
    var showCloudVault by remember { mutableStateOf(false) }
    var showPromptEditor by remember { mutableStateOf(false) }
    var editingPrompt by remember { mutableStateOf<PromptTemplateEntity?>(null) }
    var runningPrompt by remember { mutableStateOf<PromptTemplateEntity?>(null) }
    var promptSearch by remember { mutableStateOf("") }
    var promptCategoryFilter by remember { mutableStateOf("ALL") }

    val search = uiState.documentSearchQuery
    val projectFilter = uiState.documentProjectFilter
    val formatFilter = uiState.documentFormatFilter
    val searchTokens = remember(search) { DocumentSearchUtils.extractSearchTokens(search) }

    val projectMap = remember(projects) { projects.associateBy { it.id } }
    val viewingDoc = remember(documents, viewingDocId) {
        viewingDocId?.let { id -> documents.firstOrNull { it.id == id } }
    }

    val totalIndexedBytes = remember(documents) { documents.sumOf { it.sizeBytes } }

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
                                    Text("Offline Extraction & Embedding Index", style = MaterialTheme.typography.titleSmall, color = ArenaTextPrimary)
                                    Text(
                                        "${uiState.ftsIndexedCount}/${documents.size} FTS4 • ${docEmbeddingStats.documentCount}/${documents.size} embedded (${docEmbeddingStats.chunkCount} chunks, ${docEmbeddingStats.dimensions}d)",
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
                                    "Auto-context ON: matching PDF, TXT & MD excerpts inject into AI prompts."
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
                            Spacer(modifier = Modifier.height(6.dp))
                            OutlinedButton(
                                onClick = { showComparisonDialog = true },
                                enabled = documents.size >= 2,
                                modifier = Modifier.fillMaxWidth().testTag("library_compare_docs_btn")
                            ) {
                                Icon(Icons.Outlined.CompareArrows, contentDescription = null, modifier = Modifier.size(16.dp), tint = ArenaAccent)
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Multi-Document Comparative Analysis (${documents.size} docs)")
                            }
                            Spacer(modifier = Modifier.height(6.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                val isAllSynced = uiState.ftsIndexedCount == documents.size &&
                                    docEmbeddingStats.documentCount == documents.size
                                StatusPill(
                                    label = if (isAllSynced) "FTS4 + ${docEmbeddingStats.dimensions}d Synced" else "Index Needs Rebuild",
                                    color = if (isAllSynced) ArenaSuccess else ArenaWarning,
                                    backgroundColor = if (isAllSynced) ArenaSuccessContainer else ArenaWarningContainer,
                                    icon = Icons.Outlined.Hub
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) {
                                    if (syncViewModel != null) {
                                        TextButton(
                                            onClick = { showCloudVault = true },
                                            modifier = Modifier.heightIn(min = 48.dp).testTag("library_cloud_vault_btn")
                                        ) {
                                            Icon(Icons.Rounded.EnhancedEncryption, contentDescription = null, modifier = Modifier.size(16.dp), tint = ArenaAccent)
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text("Vault", color = ArenaAccent)
                                        }
                                    }
                                    TextButton(
                                        onClick = { viewModel.rebuildDocumentSearchIndex() },
                                        enabled = !uiState.isReindexingDocs,
                                        modifier = Modifier.heightIn(min = 48.dp).testTag("library_reindex_btn")
                                    ) {
                                        if (uiState.isReindexingDocs) {
                                            CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp, color = ArenaAccent)
                                            Spacer(modifier = Modifier.width(6.dp))
                                        } else {
                                            Icon(Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.size(16.dp), tint = ArenaInfo)
                                            Spacer(modifier = Modifier.width(4.dp))
                                        }
                                        Text(if (uiState.isReindexingDocs) "Indexing…" else "Re-index", color = ArenaInfo)
                                    }
                                }
                            }
                        }
                    }
                    if (uiState.attachedDocIds.isNotEmpty() || uiState.pinnedChunkKeys.isNotEmpty()) {
                        item {
                            ArenaCard(
                                containerColor = ArenaAccentContainer.copy(alpha = 0.55f),
                                borderColor = ArenaAccent.copy(alpha = 0.65f)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            "Grounded Multi-Provider Context Ready",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = ArenaAccent
                                        )
                                        Text(
                                            "${uiState.attachedDocIds.size} pinned doc(s) • ${uiState.pinnedChunkKeys.size} exact chunk(s) will ground Gemini, OpenAI & Anthropic prompts.",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = ArenaTextPrimary
                                        )
                                    }
                                    StatusPill(
                                        "${uiState.attachedDocIds.size + uiState.pinnedChunkKeys.size}",
                                        ArenaOnAccent,
                                        ArenaAccent
                                    )
                                }
                                Spacer(modifier = Modifier.height(6.dp))
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    OutlinedButton(
                                        onClick = { viewModel.clearPinnedContext() },
                                        modifier = Modifier.weight(1f).testTag("library_clear_pinned_btn")
                                    ) {
                                        Text("Clear")
                                    }
                                    Button(
                                        onClick = {
                                            viewModel.createNewConversation(
                                                title = "Grounded Q&A (${uiState.pinnedChunkKeys.size} chunks)",
                                                initialPrompt = "Answer based on the pinned document chunks and highlight key citations."
                                            )
                                        },
                                        colors = ButtonDefaults.buttonColors(containerColor = ArenaAccent, contentColor = ArenaOnAccent),
                                        modifier = Modifier.weight(1f).testTag("library_ask_grounded_btn")
                                    ) {
                                        Text("Ask AI")
                                    }
                                }
                            }
                        }
                    }
                    item {
                        OutlinedTextField(
                            value = search,
                            onValueChange = { viewModel.updateDocumentSearchQuery(it) },
                            placeholder = { Text("Search PDF, TXT, MD text, dates, tables…") },
                            leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null, tint = ArenaAccent) },
                            trailingIcon = {
                                if (search.isNotEmpty()) {
                                    IconButton(
                                        onClick = { viewModel.updateDocumentSearchQuery("") },
                                        modifier = Modifier.testTag("library_search_clear_btn")
                                    ) {
                                        Icon(Icons.Outlined.Close, contentDescription = "Clear search", tint = ArenaTextSecondary)
                                    }
                                }
                            },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth().testTag("library_search_input"),
                            shape = RoundedCornerShape(8.dp)
                        )
                    }
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                FilterChip(
                                    selected = uiState.useHybridDocSearch,
                                    onClick = { viewModel.toggleHybridDocSearch() },
                                    label = { Text(if (uiState.useHybridDocSearch) "Hybrid Embeddings ✓" else "FTS4 Only") },
                                    leadingIcon = {
                                        Icon(
                                            Icons.Outlined.Hub,
                                            contentDescription = null,
                                            modifier = Modifier.size(15.dp)
                                        )
                                    },
                                    modifier = Modifier.testTag("library_hybrid_search_chip")
                                )
                                listOf("ALL" to "All Formats", "PDF" to "PDF", "TXT" to "TXT", "MD" to "MD", "OTHER" to "Other").forEach { (key, label) ->
                                    val count = when (key) {
                                        "ALL" -> documents.size
                                        "PDF" -> documents.count { it.fileExtension.equals("pdf", true) }
                                        "TXT" -> documents.count { it.fileExtension.equals("txt", true) }
                                        "MD" -> documents.count { it.fileExtension.equals("md", true) || it.fileExtension.equals("markdown", true) }
                                        else -> documents.count { it.fileExtension.lowercase() !in setOf("pdf", "txt", "md", "markdown") }
                                    }
                                    FilterChip(
                                        selected = formatFilter == key,
                                        onClick = { viewModel.updateDocumentFormatFilter(key) },
                                        label = { Text("$label ($count)") },
                                        modifier = Modifier.testTag("library_format_chip_${key.lowercase()}")
                                    )
                                }
                            }
                            if (projects.isNotEmpty()) {
                                Row(
                                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    FilterChip(
                                        selected = projectFilter == "ALL",
                                        onClick = { viewModel.updateDocumentProjectFilter("ALL") },
                                        label = { Text("All Projects") }
                                    )
                                    FilterChip(
                                        selected = projectFilter == "UNASSIGNED",
                                        onClick = { viewModel.updateDocumentProjectFilter("UNASSIGNED") },
                                        label = { Text("Global (${documents.count { it.projectId == null }})") }
                                    )
                                    projects.forEach { proj ->
                                        val count = documents.count { it.projectId == proj.id }
                                        FilterChip(
                                            selected = projectFilter == proj.id,
                                            onClick = { viewModel.updateDocumentProjectFilter(proj.id) },
                                            label = { Text("${proj.name} ($count)") }
                                        )
                                    }
                                }
                            }
                        }
                    }
                    if (search.isNotBlank()) {
                        item {
                            val modeLabel = if (uiState.useHybridDocSearch) "Hybrid FTS4 + 128d embeddings" else "FTS4"
                            Text(
                                text = "${searchResults.size} offline $modeLabel match(es) for \"${search.trim()}\"",
                                style = MaterialTheme.typography.labelSmall,
                                color = ArenaAccent,
                                modifier = Modifier.padding(horizontal = 4.dp)
                            )
                        }
                    }
                    if (searchResults.isEmpty()) {
                        item {
                            EmptyStatePanel(
                                icon = Icons.Outlined.Description,
                                title = if (search.isNotBlank()) "No offline matches" else "No matching documents",
                                description = if (search.isNotBlank()) {
                                    "Try fewer words, check the selected format chip, or tap Re-index to rebuild the offline FTS4 search index."
                                } else {
                                    "Upload PDF, TXT, MD, CSV, JSON, DOCX, or XLSX files via Android Storage Access Framework, or paste notes directly."
                                },
                                actionLabel = if (search.isNotBlank()) "Clear search" else "Upload document",
                                onAction = {
                                    if (search.isNotBlank()) viewModel.updateDocumentSearchQuery("")
                                    else onImportDocumentRequest()
                                }
                            )
                        }
                    } else {
                        items(searchResults, key = { it.document.id }) { result ->
                            val doc = result.document
                            val isAttached = doc.id in uiState.attachedDocIds
                            val pinnedChunkCount = uiState.pinnedChunkKeys.count { it.startsWith("${doc.id}::") }
                            val linkedProject = doc.projectId?.let { projectMap[it]?.name }
                            val wordCount = doc.extractedText.split(Regex("\\s+")).count { it.isNotBlank() }
                            val embeddedChunks = docEmbeddingSnapshot.chunkCountFor(doc.id)
                            val isEmbedded = doc.id in docEmbeddingStats.indexedDocIds

                            ArenaCard(
                                onClick = { viewingDocId = doc.id },
                                borderColor = if (isAttached || pinnedChunkCount > 0) ArenaAccent else ArenaBorder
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
                                                if (embeddedChunks > 0) append(" • $embeddedChunks vec")
                                                if (pinnedChunkCount > 0) append(" • $pinnedChunkCount pinned")
                                                if (linkedProject != null) append(" • $linkedProject")
                                            },
                                            style = MaterialTheme.typography.labelSmall,
                                            color = ArenaAccent,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    StatusPill(
                                        when {
                                            doc.extractedText.isNotBlank() && isEmbedded -> "Embedded"
                                            doc.extractedText.isNotBlank() -> "Indexed"
                                            else -> "Stored"
                                        },
                                        if (doc.extractedText.isNotBlank()) ArenaSuccess else ArenaWarning,
                                        if (doc.extractedText.isNotBlank()) ArenaSuccessContainer else ArenaWarningContainer
                                    )
                                }
                                if (search.isNotBlank() && result.snippet.isNotBlank()) {
                                    Spacer(modifier = Modifier.height(6.dp))
                                    Surface(
                                        color = ArenaBackground,
                                        shape = RoundedCornerShape(6.dp),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Column(modifier = Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                            val vecPct = (result.semanticScore * 100f).toInt().coerceIn(0, 100)
                                            Text(
                                                buildString {
                                                    append(result.retrievalSource)
                                                    if (result.matchCount > 0) append(" • ${result.matchCount} hit(s)")
                                                    if (vecPct > 0) append(" • $vecPct% vec")
                                                    if (result.matchedField.isNotBlank()) append(" • ${result.matchedField}")
                                                },
                                                style = MaterialTheme.typography.labelSmall,
                                                color = ArenaInfo
                                            )
                                            Text(
                                                text = highlightSearchSnippet(result.snippet, searchTokens),
                                                style = MaterialTheme.typography.bodySmall,
                                                color = ArenaTextSecondary,
                                                maxLines = 3,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                } else {
                                    Spacer(modifier = Modifier.height(6.dp))
                                    Text(doc.extractionNote, style = MaterialTheme.typography.labelSmall, color = ArenaTextTertiary)
                                }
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
                val categories = remember(prompts) {
                    listOf("ALL") + prompts.map { it.category }.distinct().sorted()
                }
                val filteredPrompts = remember(prompts, promptSearch, promptCategoryFilter) {
                    prompts.filter { tpl ->
                        val catOk = promptCategoryFilter == "ALL" || tpl.category.equals(promptCategoryFilter, true)
                        val qOk = promptSearch.isBlank() ||
                            tpl.title.contains(promptSearch, true) ||
                            tpl.body.contains(promptSearch, true) ||
                            tpl.tagsCsv.contains(promptSearch, true)
                        catOk && qOk
                    }
                }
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
                                    Text("Benchmark Prompt Templates", style = MaterialTheme.typography.titleSmall, color = ArenaTextPrimary)
                                    Text("Insert {{variables}} and launch side-by-side across Gemini, OpenAI & Anthropic.", style = MaterialTheme.typography.labelSmall, color = ArenaTextSecondary)
                                }
                                TextButton(
                                    onClick = { viewModel.restoreStarterTemplates() },
                                    modifier = Modifier.testTag("tpl_load_starters_btn")
                                ) { Text("Starters", color = ArenaInfo) }
                            }
                            Spacer(modifier = Modifier.height(6.dp))
                            OutlinedTextField(
                                value = promptSearch,
                                onValueChange = { promptSearch = it },
                                placeholder = { Text("Filter templates & {{variables}}…") },
                                leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null, tint = ArenaAccent) },
                                singleLine = true,
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier.fillMaxWidth().testTag("tpl_search_input")
                            )
                        }
                    }
                    if (categories.size > 1) {
                        item {
                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                categories.forEach { cat ->
                                    FilterChip(
                                        selected = promptCategoryFilter == cat,
                                        onClick = { promptCategoryFilter = cat },
                                        label = { Text(if (cat == "ALL") "All" else cat) }
                                    )
                                }
                            }
                        }
                    }
                    if (filteredPrompts.isEmpty()) {
                        item {
                            EmptyStatePanel(
                                icon = Icons.Outlined.AutoStories,
                                title = "No matching templates",
                                description = "Create customizable prompts with {{variable}} placeholders for quick multi-provider benchmarking, or load starter templates.",
                                actionLabel = "Load starters",
                                onAction = { viewModel.restoreStarterTemplates() }
                            )
                        }
                    } else {
                        items(filteredPrompts, key = { it.id }) { tpl ->
                            val vars = remember(tpl.body) { PromptTemplateEngine.extractVariables(tpl.body) }
                            ArenaCard(onClick = { runningPrompt = tpl }) {
                                Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                                    Text(tpl.title, style = MaterialTheme.typography.titleSmall, color = ArenaTextPrimary, modifier = Modifier.weight(1f))
                                    StatusPill("v${tpl.version}", ArenaInfo, ArenaInfoContainer)
                                }
                                Text(tpl.category, style = MaterialTheme.typography.labelSmall, color = ArenaAccent)
                                if (vars.isNotEmpty()) {
                                    Spacer(modifier = Modifier.height(6.dp))
                                    Row(
                                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        vars.forEach { v ->
                                            StatusPill("{{${v.name}}}", ArenaPurple, ArenaPurpleContainer)
                                        }
                                    }
                                }
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(tpl.body, style = MaterialTheme.typography.bodySmall, color = ArenaTextSecondary, maxLines = 3, overflow = TextOverflow.Ellipsis)
                                Spacer(modifier = Modifier.height(4.dp))
                                Row(
                                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    FilledTonalButton(
                                        onClick = { runningPrompt = tpl },
                                        modifier = Modifier.heightIn(min = 48.dp).testTag("tpl_benchmark_btn_${tpl.id}")
                                    ) {
                                        Icon(Icons.Rounded.ViewColumn, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text(if (vars.isNotEmpty()) "Fill & Benchmark" else "Benchmark")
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
            onDismiss = { viewingDocId = null },
            initialSearchQuery = search,
            pinnedChunkKeys = uiState.pinnedChunkKeys,
            onTogglePinChunk = { key -> viewModel.togglePinChunk(key) },
            onSaveChunkToMemory = { chunk -> viewModel.saveDocumentChunkToMemory(doc, chunk) },
            onExportMarkdown = {
                scope.launch {
                    val bundle = viewModel.buildDocumentExportBundle(doc.id)
                    if (bundle != null) {
                        onExportDocumentMarkdown(bundle)
                        viewingDocId = null
                    }
                }
            }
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
        PromptTemplateEditorDialog(
            editingPrompt = editingPrompt,
            onSave = { title, cat, body, tags ->
                viewModel.savePromptTemplate(editingPrompt, title, cat, body, tags)
                showPromptEditor = false
            },
            onDismiss = { showPromptEditor = false }
        )
    }

    runningPrompt?.let { tpl ->
        PromptTemplateRunnerDialog(
            template = tpl,
            providers = providers,
            initialContenders = uiState.arenaContenders,
            onRunSingle = { title, rendered ->
                viewModel.createNewConversation(title = title, initialPrompt = rendered)
                runningPrompt = null
            },
            onRunArenaBenchmark = { title, rendered, contenders ->
                viewModel.launchArenaBenchmark(title, rendered, contenders)
                runningPrompt = null
            },
            onDismiss = { runningPrompt = null }
        )
    }

    if (showCloudVault && syncViewModel != null) {
        EncryptedCloudVaultDialog(
            syncViewModel = syncViewModel,
            isOnline = isOnline,
            localMemoryCount = memories.size,
            localDocumentCount = documents.size,
            initialScope = com.example.domain.VaultExportScope.DOCUMENT_INDEX,
            initialTab = 0,
            onRestored = { viewModel.refreshAfterVaultRestore() },
            onPostMessage = { viewModel.postMessage(it) },
            onDismiss = { showCloudVault = false }
        )
    }

    if (showComparisonDialog) {
        MultiDocumentComparisonDialog(
            allDocuments = documents,
            onAnalyzeInChat = { selectedDocs, prompt ->
                selectedDocs.forEach { doc ->
                    if (doc.id !in uiState.attachedDocIds) {
                        viewModel.toggleAttachDoc(doc.id)
                    }
                }
                viewModel.createNewConversation(
                    title = "Compare: ${selectedDocs.take(2).joinToString(" vs ") { it.title.take(12) }}",
                    initialPrompt = prompt
                )
                showComparisonDialog = false
            },
            onExportMarkdown = { report ->
                onExportComparisonMarkdown(report)
                showComparisonDialog = false
            },
            onNotify = { viewModel.postMessage(it) },
            onDismiss = { showComparisonDialog = false }
        )
    }
}
