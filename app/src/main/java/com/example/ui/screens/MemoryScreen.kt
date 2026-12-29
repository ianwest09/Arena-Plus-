package com.example.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ManageSearch
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.local.*
import com.example.domain.SemanticVectorEngine
import com.example.firebase.CloudSyncCounts
import com.example.firebase.CloudUiState
import com.example.firebase.FirestoreSyncViewModel
import com.example.ui.ArenaViewModel
import com.example.ui.components.*
import com.example.ui.theme.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

@Composable
fun MemoryScreen(
    viewModel: ArenaViewModel,
    syncViewModel: FirestoreSyncViewModel? = null,
    modifier: Modifier = Modifier
) {
    val memories by viewModel.memories.collectAsStateWithLifecycle()
    val pending by viewModel.pendingMemories.collectAsStateWithLifecycle()
    val documents by viewModel.documents.collectAsStateWithLifecycle()
    val projects by viewModel.projects.collectAsStateWithLifecycle()
    val edges by viewModel.knowledgeEdges.collectAsStateWithLifecycle()
    val preferences by viewModel.preferences.collectAsStateWithLifecycle()
    val isOnline by viewModel.isOnline.collectAsStateWithLifecycle()
    val memoryVectors by viewModel.memoryVectors.collectAsStateWithLifecycle()
    val vectorIndexStats by viewModel.vectorIndexStats.collectAsStateWithLifecycle()
    val docEmbeddingStats by viewModel.docEmbeddingStats.collectAsStateWithLifecycle()
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    val emptyCloudMemFlow = remember { MutableStateFlow(emptyList<com.example.firebase.CloudMemory>()) }
    val defaultSyncStateFlow = remember { MutableStateFlow<CloudUiState<CloudSyncCounts>>(CloudUiState.Loading) }
    val falseFlow = remember { MutableStateFlow(false) }

    val cloudMemories by (syncViewModel?.cloudMemories ?: emptyCloudMemFlow).collectAsStateWithLifecycle()
    val syncState by (syncViewModel?.syncState ?: defaultSyncStateFlow).collectAsStateWithLifecycle()
    val isSyncing by (syncViewModel?.isSyncing ?: falseFlow).collectAsStateWithLifecycle()

    val cloudMemoryIds = remember(cloudMemories) { cloudMemories.map { it.id }.toSet() }
    val conflictWarnings = remember(memories) { viewModel.detectMemoryConflicts(memories) }

    var selectedTab by remember { mutableIntStateOf(0) } // 0=Facts, 1=Context, 2=Vectors, 3=Review, 4=Graph
    var search by remember { mutableStateOf("") }
    var categoryFilter by remember { mutableStateOf("ALL") }
    var showEditor by remember { mutableStateOf(false) }
    var showCloudVault by remember { mutableStateOf(false) }
    var editingMemory by remember { mutableStateOf<MemoryEntity?>(null) }
    var defaultNewCategory by remember { mutableStateOf("PERSONAL") }
    var defaultNewClassification by remember { mutableStateOf("CONFIRMED_FACT") }

    val filters = listOf("ALL", "PREFERENCES", "PERSONAL", "PROFESSIONAL", "PROJECT", "CONVERSATIONAL", "KNOWLEDGE")
    val projectMap = remember(projects) { projects.associateBy { it.id } }

    val filteredApproved = remember(memories, search, categoryFilter) {
        memories.filter { m ->
            val filterMatch = when (categoryFilter) {
                "ALL" -> true
                "PREFERENCES" -> m.classification == "PREFERENCE"
                else -> m.category == categoryFilter
            }
            m.status == "APPROVED" &&
                filterMatch &&
                (search.isBlank() || m.title.contains(search, true) || m.content.contains(search, true) || m.tagsCsv.contains(search, true))
        }
    }

    val openNewPreferenceEditor = {
        editingMemory = null
        defaultNewCategory = "PERSONAL"
        defaultNewClassification = "PREFERENCE"
        showEditor = true
    }

    val openNewMemoryEditor = {
        editingMemory = null
        defaultNewCategory = "PERSONAL"
        defaultNewClassification = "CONFIRMED_FACT"
        showEditor = true
    }

    Box(modifier = modifier.fillMaxSize().background(ArenaBackground)) {
        Column(modifier = Modifier.fillMaxSize()) {
            PrimaryScrollableTabRow(
                selectedTabIndex = selectedTab,
                containerColor = ArenaPrimarySurface,
                contentColor = ArenaAccent,
                edgePadding = 8.dp
            ) {
                Tab(selected = selectedTab == 0, onClick = { selectedTab = 0 }, text = { Text("Facts", maxLines = 1) }, modifier = Modifier.testTag("memory_tab_list"))
                Tab(selected = selectedTab == 1, onClick = { selectedTab = 1 }, text = { Text("Context", maxLines = 1) }, modifier = Modifier.testTag("memory_tab_context"))
                Tab(selected = selectedTab == 2, onClick = { selectedTab = 2 }, text = { Text("Vectors", maxLines = 1) }, modifier = Modifier.testTag("memory_tab_vectors"))
                Tab(selected = selectedTab == 3, onClick = { selectedTab = 3 }, text = { Text("Review (${pending.size})", maxLines = 1) }, modifier = Modifier.testTag("memory_tab_review"))
                Tab(selected = selectedTab == 4, onClick = { selectedTab = 4 }, text = { Text("Graph", maxLines = 1) }, modifier = Modifier.testTag("memory_tab_graph"))
            }

            when (selectedTab) {
                0 -> {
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
                                        Text("Cross-Conversation Memory & Sync", style = MaterialTheme.typography.titleSmall, color = ArenaTextPrimary)
                                        val cloudSubtitle = when (val st = syncState) {
                                            is CloudUiState.Success -> "Room local + Firestore (${st.data.memories} synced)"
                                            is CloudUiState.Error -> "Room local (Firestore error: ${st.message.take(40)})"
                                            CloudUiState.Loading -> if (syncViewModel != null) "Connecting Firestore…" else "Room local storage active"
                                        }
                                        Text(cloudSubtitle, style = MaterialTheme.typography.labelSmall, color = ArenaInfo)
                                    }
                                    StatusPill(
                                        label = if (isOnline && syncViewModel != null) "Cloud Ready" else "Local Only",
                                        color = if (isOnline && syncViewModel != null) ArenaSuccess else ArenaWarning,
                                        backgroundColor = if (isOnline && syncViewModel != null) ArenaSuccessContainer else ArenaWarningContainer
                                    )
                                }
                                Spacer(modifier = Modifier.height(8.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text("Remember preferences across chats", style = MaterialTheme.typography.bodySmall, color = ArenaTextPrimary)
                                        Text("Injects global preferences into new conversations.", style = MaterialTheme.typography.labelSmall, color = ArenaTextSecondary)
                                    }
                                    Switch(
                                        checked = preferences.includeGlobalMemoriesInContext,
                                        onCheckedChange = { viewModel.setIncludeGlobalMemories(it) },
                                        modifier = Modifier.testTag("memory_global_pref_switch")
                                    )
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text("Auto-detect preference candidates", style = MaterialTheme.typography.bodySmall, color = ArenaTextPrimary)
                                        Text("Queues phrases like \"I prefer…\" in Review tab.", style = MaterialTheme.typography.labelSmall, color = ArenaTextSecondary)
                                    }
                                    Switch(
                                        checked = preferences.autoExtractMemoryCandidates,
                                        onCheckedChange = { viewModel.setAutoExtractMemory(it) },
                                        modifier = Modifier.testTag("memory_auto_extract_switch")
                                    )
                                }
                                Spacer(modifier = Modifier.height(8.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                    Button(
                                        onClick = {
                                            syncViewModel?.syncMemoriesBidirectional { msg ->
                                                viewModel.postMessage(msg)
                                            }
                                        },
                                        enabled = syncViewModel != null && isOnline && !isSyncing,
                                        colors = ButtonDefaults.buttonColors(containerColor = ArenaAccent, contentColor = ArenaOnAccent),
                                        modifier = Modifier.weight(1f).testTag("memory_sync_firestore_btn")
                                    ) {
                                        Icon(Icons.Rounded.CloudSync, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(if (isSyncing) "Syncing…" else "Sync Firestore")
                                    }
                                    OutlinedButton(
                                        onClick = openNewPreferenceEditor,
                                        modifier = Modifier.weight(1f).testTag("memory_add_preference_btn")
                                    ) {
                                        Icon(Icons.Outlined.Tune, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("+ Preference")
                                    }
                                }
                            }
                        }
                        item {
                            OutlinedTextField(
                                value = search,
                                onValueChange = { search = it },
                                placeholder = { Text("Search persistent memories, preferences & tags…") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth().testTag("memory_search_input"),
                                shape = RoundedCornerShape(8.dp)
                            )
                        }
                        item {
                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                filters.forEach { cat ->
                                    FilterChip(
                                        selected = categoryFilter == cat,
                                        onClick = { categoryFilter = cat },
                                        label = { Text(cat) },
                                        modifier = Modifier.testTag("memory_filter_${cat.lowercase()}")
                                    )
                                }
                            }
                        }
                        if (filteredApproved.isEmpty()) {
                            item {
                                EmptyStatePanel(
                                    icon = Icons.Outlined.Psychology,
                                    title = if (categoryFilter == "PREFERENCES") "No saved user preferences" else "No approved memories",
                                    description = "Save persistent facts, style preferences, or project decisions in Room and sync them across devices via Firestore.",
                                    actionLabel = if (categoryFilter == "PREFERENCES") "Add preference" else "Add memory",
                                    onAction = if (categoryFilter == "PREFERENCES") openNewPreferenceEditor else openNewMemoryEditor
                                )
                            }
                        } else {
                            items(filteredApproved, key = { it.id }) { mem ->
                                val cloudDocId = syncViewModel?.cloudDocIdFor(mem.id) ?: mem.id
                                val isSyncedToCloud = cloudDocId in cloudMemoryIds || mem.id in cloudMemoryIds
                                MemoryCard(
                                    memory = mem,
                                    projectName = mem.projectId?.let { projectMap[it]?.name },
                                    isSyncedToCloud = isSyncedToCloud,
                                    onEdit = { editingMemory = mem; showEditor = true },
                                    onDelete = {
                                        viewModel.deleteMemory(mem.id)
                                        if (isOnline) syncViewModel?.deleteCloudMemory(mem.id)
                                    }
                                )
                            }
                        }
                        item { Spacer(modifier = Modifier.height(72.dp)) }
                    }
                }
                1 -> {
                    ContextItemsTab(
                        memories = memories,
                        documents = documents,
                        projects = projects,
                        attachedDocIds = uiState.attachedDocIds,
                        pinnedChunkKeys = uiState.pinnedChunkKeys,
                        docEmbeddingStats = docEmbeddingStats,
                        preferences = preferences,
                        conflictWarnings = conflictWarnings,
                        isScanningFacts = uiState.isScanningFacts,
                        onToggleGlobalMemories = { viewModel.setIncludeGlobalMemories(it) },
                        onToggleDocumentsInContext = { viewModel.setIncludeDocuments(it) },
                        onToggleGlobalInstructions = { viewModel.setGlobalInstructionsEnabled(it) },
                        onUnpinDoc = { viewModel.toggleAttachDoc(it) },
                        onUnpinChunk = { viewModel.togglePinChunk(it) },
                        onClearPinnedContext = { viewModel.clearPinnedContext() },
                        onScanChatsForFacts = { viewModel.scanConversationsForFacts() },
                        onPromoteToGlobal = { mem ->
                            viewModel.promoteMemoryToGlobal(mem) { saved ->
                                if (isOnline) syncViewModel?.syncMemory(saved)
                            }
                        },
                        onEditMemory = { mem -> editingMemory = mem; showEditor = true },
                        onDeleteMemory = { mem ->
                            viewModel.deleteMemory(mem.id)
                            if (isOnline) syncViewModel?.deleteCloudMemory(mem.id)
                        },
                        modifier = Modifier.weight(1f).fillMaxWidth()
                    )
                }
                2 -> {
                    VectorMemoryViewerTab(
                        memories = memories,
                        projects = projects,
                        vectors = memoryVectors,
                        indexStats = vectorIndexStats,
                        onReindexVectors = { viewModel.rebuildMemoryVectors() },
                        onToggleTag = { mem, tag ->
                            viewModel.toggleMemoryTag(mem, tag) { saved ->
                                if (isOnline) syncViewModel?.syncMemory(saved)
                            }
                        },
                        onAddTag = { mem, tag ->
                            viewModel.addMemoryTag(mem, tag) { saved ->
                                if (isOnline) syncViewModel?.syncMemory(saved)
                            }
                        },
                        onEditMemory = { mem -> editingMemory = mem; showEditor = true },
                        onOpenCloudVault = syncViewModel?.let { { showCloudVault = true } },
                        modifier = Modifier.weight(1f).fillMaxWidth()
                    )
                }
                3 -> {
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
                                        Text("Extracted Fact Review Queue", style = MaterialTheme.typography.titleSmall, color = ArenaTextPrimary)
                                        Text(
                                            "Scan saved conversations offline or review detected preferences before promoting them to memory.",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = ArenaTextSecondary
                                        )
                                    }
                                    StatusPill("${pending.size}", ArenaPurple, ArenaPurpleContainer)
                                }
                                Spacer(modifier = Modifier.height(8.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                    Button(
                                        onClick = { viewModel.scanConversationsForFacts() },
                                        enabled = !uiState.isScanningFacts,
                                        colors = ButtonDefaults.buttonColors(containerColor = ArenaAccent, contentColor = ArenaOnAccent),
                                        modifier = Modifier.weight(1f).testTag("review_scan_chats_btn")
                                    ) {
                                        Icon(Icons.AutoMirrored.Rounded.ManageSearch, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(if (uiState.isScanningFacts) "Scanning…" else "Scan Chats")
                                    }
                                    if (pending.isNotEmpty()) {
                                        OutlinedButton(
                                            onClick = {
                                                viewModel.approveAllPendingMemories { approved ->
                                                    if (isOnline) syncViewModel?.syncMemory(approved)
                                                }
                                            },
                                            modifier = Modifier.weight(1f).testTag("review_approve_all_btn")
                                        ) {
                                            Text("Approve All")
                                        }
                                    }
                                }
                                if (pending.isNotEmpty()) {
                                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                        TextButton(
                                            onClick = {
                                                viewModel.discardAllPendingMemories { id ->
                                                    if (isOnline) syncViewModel?.deleteCloudMemory(id)
                                                }
                                            },
                                            modifier = Modifier.heightIn(min = 48.dp).testTag("review_discard_all_btn")
                                        ) {
                                            Text("Discard All", color = ArenaError)
                                        }
                                    }
                                }
                            }
                        }
                        if (pending.isEmpty()) {
                            item {
                                EmptyStatePanel(
                                    icon = Icons.Outlined.RateReview,
                                    title = "No candidates pending",
                                    description = "Arena Studio never turns every message into permanent memory. When a preference, decision, or key fact appears in chat, it waits here for your approval."
                                )
                            }
                        } else {
                            items(pending, key = { it.id }) { mem ->
                                ArenaCard(borderColor = ArenaPurple.copy(alpha = 0.45f)) {
                                    Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                                        Text(mem.title, style = MaterialTheme.typography.titleSmall, color = ArenaTextPrimary, modifier = Modifier.weight(1f))
                                        StatusPill(mem.classification, ArenaPurple, ArenaPurpleContainer)
                                    }
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Text(mem.content, style = MaterialTheme.typography.bodySmall, color = ArenaTextSecondary)
                                    Text("Source: ${mem.sourceLabel}", style = MaterialTheme.typography.labelSmall, color = ArenaTextTertiary)
                                    Spacer(modifier = Modifier.height(8.dp))
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Button(
                                            onClick = {
                                                viewModel.approveMemory(mem) { approved ->
                                                    if (isOnline) syncViewModel?.syncMemory(approved)
                                                }
                                            },
                                            colors = ButtonDefaults.buttonColors(containerColor = ArenaSuccess, contentColor = ArenaOnAccent)
                                        ) { Text("Approve") }
                                        OutlinedButton(onClick = { editingMemory = mem; showEditor = true }) { Text("Edit") }
                                        TextButton(onClick = {
                                            viewModel.deleteMemory(mem.id)
                                            if (isOnline) syncViewModel?.deleteCloudMemory(mem.id)
                                        }) { Text("Discard", color = ArenaError) }
                                    }
                                }
                            }
                        }
                    }
                }
                4 -> {
                    KnowledgeGraphTab(edges = edges, memories = memories, projects = projects)
                }
            }
        }

        if (selectedTab == 0) {
            FloatingActionButton(
                onClick = openNewMemoryEditor,
                containerColor = ArenaAccent,
                contentColor = ArenaOnAccent,
                modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp).testTag("memory_add_fab")
            ) {
                Icon(Icons.Rounded.Add, contentDescription = "Add memory")
            }
        }
    }

    if (showEditor) {
        MemoryEditorDialog(
            existing = editingMemory,
            defaultCategory = defaultNewCategory,
            defaultClassification = defaultNewClassification,
            projects = projects,
            onSave = { title, content, cat, cls, tags, projId ->
                viewModel.saveMemory(editingMemory, title, content, cat, cls, tags, projId) { saved ->
                    if (isOnline) syncViewModel?.syncMemory(saved)
                }
                showEditor = false
            },
            onDismiss = { showEditor = false }
        )
    }

    if (showCloudVault && syncViewModel != null) {
        EncryptedCloudVaultDialog(
            syncViewModel = syncViewModel,
            isOnline = isOnline,
            localMemoryCount = memories.size,
            localDocumentCount = documents.size,
            initialScope = com.example.domain.VaultExportScope.VECTORS,
            initialTab = 0,
            onRestored = { viewModel.refreshAfterVaultRestore() },
            onPostMessage = { viewModel.postMessage(it) },
            onDismiss = { showCloudVault = false }
        )
    }
}

@Composable
private fun MemoryCard(
    memory: MemoryEntity,
    projectName: String?,
    isSyncedToCloud: Boolean,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    ArenaCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Top
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(memory.title, style = MaterialTheme.typography.titleSmall, color = ArenaTextPrimary)
                Text(
                    buildString {
                        append(memory.category)
                        append(" • v${memory.version}")
                        if (projectName != null) append(" • $projectName")
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = ArenaAccent
                )
            }
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                StatusPill(memory.classification, ArenaPurple, ArenaPurpleContainer)
                StatusPill(
                    label = if (isSyncedToCloud) "Firestore ✓" else "Local Room",
                    color = if (isSyncedToCloud) ArenaInfo else ArenaTextSecondary,
                    backgroundColor = if (isSyncedToCloud) ArenaInfoContainer else ArenaSecondarySurface
                )
            }
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(memory.content, style = MaterialTheme.typography.bodySmall, color = ArenaTextSecondary)
        val parsedTags = remember(memory.tagsCsv) { SemanticVectorEngine.parseTagsCsv(memory.tagsCsv) }
        if (parsedTags.isNotEmpty()) {
            Spacer(modifier = Modifier.height(6.dp))
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                parsedTags.forEach { tag ->
                    StatusPill("#$tag", ArenaInfo, ArenaInfoContainer)
                }
            }
        }
        if (memory.conflictWithId != null) {
            Spacer(modifier = Modifier.height(4.dp))
            StatusPill("Possible overlap detected", ArenaWarning, ArenaWarningContainer, Icons.Outlined.WarningAmber)
        }
        Spacer(modifier = Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                "${memory.sourceLabel} • ${formatTimestamp(memory.lastAccessedAt)}",
                style = MaterialTheme.typography.labelSmall,
                color = ArenaTextTertiary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Row {
                IconButton(onClick = onEdit) {
                    Icon(Icons.Outlined.Edit, contentDescription = "Edit memory", tint = ArenaTextSecondary, modifier = Modifier.size(18.dp))
                }
                IconButton(onClick = onDelete) {
                    Icon(Icons.Outlined.DeleteOutline, contentDescription = "Delete memory", tint = ArenaError, modifier = Modifier.size(18.dp))
                }
            }
        }
    }
}

@Composable
private fun KnowledgeGraphTab(
    edges: List<KnowledgeEdgeEntity>,
    memories: List<MemoryEntity>,
    projects: List<ProjectEntity>
) {
    var filter by remember { mutableStateOf("") }
    val filteredEdges = remember(edges, filter) {
        if (filter.isBlank()) edges
        else edges.filter {
            it.sourceLabel.contains(filter, true) ||
                it.targetLabel.contains(filter, true) ||
                it.relation.contains(filter, true)
        }
    }

    val nodes = remember(filteredEdges) {
        val map = linkedMapOf<String, Pair<String, String>>()
        filteredEdges.forEach { e ->
            map[e.sourceId] = e.sourceType to e.sourceLabel
            map[e.targetId] = e.targetType to e.targetLabel
        }
        map.entries.take(18).toList()
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            OutlinedTextField(
                value = filter,
                onValueChange = { filter = it },
                placeholder = { Text("Filter graph nodes & relationships offline…") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(8.dp)
            )
        }
        item {
            ArenaCard {
                Text("Offline Knowledge Graph Explorer", style = MaterialTheme.typography.titleSmall, color = ArenaTextPrimary)
                Text(
                    "${nodes.size} connected entity node(s) • ${filteredEdges.size} relationship(s)",
                    style = MaterialTheme.typography.labelSmall,
                    color = ArenaTextSecondary
                )
                Spacer(modifier = Modifier.height(10.dp))
                if (nodes.isEmpty()) {
                    Text(
                        "Create projects (${projects.size}), memories (${memories.size}), docs, tasks, or decisions to populate relationship links automatically.",
                        style = MaterialTheme.typography.bodySmall,
                        color = ArenaTextSecondary
                    )
                } else {
                    val nodeIndex = nodes.mapIndexed { idx, entry -> entry.key to idx }.toMap()
                    Canvas(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(220.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(ArenaBackground)
                            .border(1.dp, ArenaBorder, RoundedCornerShape(8.dp))
                    ) {
                        val cx = size.width / 2f
                        val cy = size.height / 2f
                        val radius = minOf(size.width, size.height) * 0.36f
                        val positions = nodes.indices.map { i ->
                            val angle = (2.0 * PI * i / nodes.size.coerceAtLeast(1)) - PI / 2.0
                            Offset(
                                x = cx + (radius * cos(angle)).toFloat(),
                                y = cy + (radius * sin(angle)).toFloat()
                            )
                        }
                        filteredEdges.forEach { edge ->
                            val si = nodeIndex[edge.sourceId]
                            val ti = nodeIndex[edge.targetId]
                            if (si != null && ti != null) {
                                drawLine(
                                    color = ArenaBorder,
                                    start = positions[si],
                                    end = positions[ti],
                                    strokeWidth = 2.5f
                                )
                            }
                        }
                        nodes.forEachIndexed { idx, entry ->
                            val color = nodeColor(entry.value.first)
                            drawCircle(color = color.copy(alpha = 0.25f), radius = 18f, center = positions[idx])
                            drawCircle(color = color, radius = 9f, center = positions[idx])
                        }
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("PROJECT", "CONVERSATION", "MEMORY", "DOCUMENT", "RESEARCH", "TASK", "DECISION").forEach { t ->
                            StatusPill(t, nodeColor(t), ArenaSecondarySurface)
                        }
                    }
                }
            }
        }
        items(filteredEdges, key = { it.id }) { e ->
            ArenaCard {
                Text("${e.sourceLabel}  →  ${e.targetLabel}", style = MaterialTheme.typography.titleSmall, color = ArenaTextPrimary)
                Text("${e.sourceType} —[${e.relation}]→ ${e.targetType}", style = MaterialTheme.typography.labelSmall, color = ArenaAccent)
            }
        }
    }
}

private fun nodeColor(type: String): Color = when (type) {
    "PROJECT" -> ArenaAccent
    "CONVERSATION" -> ArenaInfo
    "MEMORY" -> ArenaPurple
    "DOCUMENT" -> ArenaSuccess
    "RESEARCH" -> ArenaWarning
    "DECISION" -> ArenaError
    else -> ArenaTextSecondary
}

@Composable
private fun MemoryEditorDialog(
    existing: MemoryEntity?,
    defaultCategory: String = "PERSONAL",
    defaultClassification: String = "CONFIRMED_FACT",
    projects: List<ProjectEntity>,
    onSave: (title: String, content: String, category: String, classification: String, tagsCsv: String, projectId: String?) -> Unit,
    onDismiss: () -> Unit
) {
    var title by remember { mutableStateOf(existing?.title.orEmpty()) }
    var content by remember { mutableStateOf(existing?.content.orEmpty()) }
    var category by remember { mutableStateOf(existing?.category ?: defaultCategory) }
    var classification by remember { mutableStateOf(existing?.classification ?: defaultClassification) }
    var tags by remember { mutableStateOf(existing?.tagsCsv.orEmpty()) }
    var projectId by remember { mutableStateOf(existing?.projectId) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ArenaPrimarySurface,
        title = { Text(if (existing == null) "Add Memory / Preference" else "Edit Memory (new version)", color = ArenaTextPrimary) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Title") }, singleLine = true, modifier = Modifier.fillMaxWidth().testTag("memory_editor_title"))
                OutlinedTextField(value = content, onValueChange = { content = it }, label = { Text("Memory or preference content") }, minLines = 3, modifier = Modifier.fillMaxWidth().testTag("memory_editor_content"))
                Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("PERSONAL", "PROFESSIONAL", "PROJECT", "CONVERSATIONAL", "KNOWLEDGE").forEach { c ->
                        FilterChip(selected = category == c, onClick = { category = c }, label = { Text(c) })
                    }
                }
                Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("CONFIRMED_FACT", "PREFERENCE", "PROJECT_DECISION", "TEMPORARY", "UNVERIFIED", "HISTORICAL").forEach { cls ->
                        FilterChip(selected = classification == cls, onClick = { classification = cls }, label = { Text(cls) })
                    }
                }
                OutlinedTextField(value = tags, onValueChange = { tags = it }, label = { Text("Tags (comma separated)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                if (projects.isNotEmpty()) {
                    Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(selected = projectId == null, onClick = { projectId = null }, label = { Text("Global") })
                        projects.forEach { p ->
                            FilterChip(selected = projectId == p.id, onClick = { projectId = p.id }, label = { Text(p.name) })
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { if (title.isNotBlank() && content.isNotBlank()) onSave(title, content, category, classification, tags, projectId) },
                enabled = title.isNotBlank() && content.isNotBlank(),
                colors = ButtonDefaults.buttonColors(containerColor = ArenaAccent, contentColor = ArenaOnAccent),
                modifier = Modifier.testTag("memory_editor_save")
            ) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
