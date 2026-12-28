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
import androidx.compose.material.icons.Icons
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
import com.example.ui.ArenaViewModel
import com.example.ui.components.*
import com.example.ui.theme.*
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

@Composable
fun MemoryScreen(
    viewModel: ArenaViewModel,
    modifier: Modifier = Modifier
) {
    val memories by viewModel.memories.collectAsStateWithLifecycle()
    val pending by viewModel.pendingMemories.collectAsStateWithLifecycle()
    val projects by viewModel.projects.collectAsStateWithLifecycle()
    val edges by viewModel.knowledgeEdges.collectAsStateWithLifecycle()

    var selectedTab by remember { mutableIntStateOf(0) } // 0=Memories, 1=Review, 2=Graph
    var search by remember { mutableStateOf("") }
    var categoryFilter by remember { mutableStateOf("ALL") }
    var showEditor by remember { mutableStateOf(false) }
    var editingMemory by remember { mutableStateOf<MemoryEntity?>(null) }

    val categories = listOf("ALL", "PERSONAL", "PROFESSIONAL", "PROJECT", "CONVERSATIONAL", "KNOWLEDGE")
    val projectMap = remember(projects) { projects.associateBy { it.id } }

    val filteredApproved = remember(memories, search, categoryFilter) {
        memories.filter { m ->
            m.status == "APPROVED" &&
                (categoryFilter == "ALL" || m.category == categoryFilter) &&
                (search.isBlank() || m.title.contains(search, true) || m.content.contains(search, true) || m.tagsCsv.contains(search, true))
        }
    }

    Box(modifier = modifier.fillMaxSize().background(ArenaBackground)) {
        Column(modifier = Modifier.fillMaxSize()) {
            TabRow(
                selectedTabIndex = selectedTab,
                containerColor = ArenaPrimarySurface,
                contentColor = ArenaAccent
            ) {
                Tab(selected = selectedTab == 0, onClick = { selectedTab = 0 }, text = { Text("Memories (${memories.count { it.status == "APPROVED" }})") })
                Tab(selected = selectedTab == 1, onClick = { selectedTab = 1 }, text = { Text("Review (${pending.size})") })
                Tab(selected = selectedTab == 2, onClick = { selectedTab = 2 }, text = { Text("Graph (${edges.size})") })
            }

            when (selectedTab) {
                0 -> {
                    LazyColumn(
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        item {
                            OutlinedTextField(
                                value = search,
                                onValueChange = { search = it },
                                placeholder = { Text("Search persistent memories & tags…") },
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
                                categories.forEach { cat ->
                                    FilterChip(selected = categoryFilter == cat, onClick = { categoryFilter = cat }, label = { Text(cat) })
                                }
                            }
                        }
                        if (filteredApproved.isEmpty()) {
                            item {
                                EmptyStatePanel(
                                    icon = Icons.Outlined.Psychology,
                                    title = "No approved memories",
                                    description = "Add persistent facts, preferences, or project decisions manually or approve candidates extracted from chats.",
                                    actionLabel = "Add memory",
                                    onAction = { editingMemory = null; showEditor = true }
                                )
                            }
                        } else {
                            items(filteredApproved, key = { it.id }) { mem ->
                                MemoryCard(
                                    memory = mem,
                                    projectName = mem.projectId?.let { projectMap[it]?.name },
                                    onEdit = { editingMemory = mem; showEditor = true },
                                    onDelete = { viewModel.deleteMemory(mem.id) }
                                )
                            }
                        }
                        item { Spacer(modifier = Modifier.height(72.dp)) }
                    }
                }
                1 -> {
                    LazyColumn(
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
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
                                            onClick = { viewModel.approveMemory(mem) },
                                            colors = ButtonDefaults.buttonColors(containerColor = ArenaSuccess, contentColor = ArenaOnAccent)
                                        ) { Text("Approve") }
                                        OutlinedButton(onClick = { editingMemory = mem; showEditor = true }) { Text("Edit") }
                                        TextButton(onClick = { viewModel.deleteMemory(mem.id) }) { Text("Discard", color = ArenaError) }
                                    }
                                }
                            }
                        }
                    }
                }
                2 -> {
                    KnowledgeGraphTab(edges = edges, memories = memories, projects = projects)
                }
            }
        }

        if (selectedTab == 0) {
            FloatingActionButton(
                onClick = { editingMemory = null; showEditor = true },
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
            projects = projects,
            onSave = { title, content, cat, cls, tags, projId ->
                viewModel.saveMemory(editingMemory, title, content, cat, cls, tags, projId)
                showEditor = false
            },
            onDismiss = { showEditor = false }
        )
    }
}

@Composable
private fun MemoryCard(
    memory: MemoryEntity,
    projectName: String?,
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
            StatusPill(memory.classification, ArenaPurple, ArenaPurpleContainer)
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(memory.content, style = MaterialTheme.typography.bodySmall, color = ArenaTextSecondary)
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
    projects: List<ProjectEntity>,
    onSave: (title: String, content: String, category: String, classification: String, tagsCsv: String, projectId: String?) -> Unit,
    onDismiss: () -> Unit
) {
    var title by remember { mutableStateOf(existing?.title.orEmpty()) }
    var content by remember { mutableStateOf(existing?.content.orEmpty()) }
    var category by remember { mutableStateOf(existing?.category ?: "PERSONAL") }
    var classification by remember { mutableStateOf(existing?.classification ?: "CONFIRMED_FACT") }
    var tags by remember { mutableStateOf(existing?.tagsCsv.orEmpty()) }
    var projectId by remember { mutableStateOf(existing?.projectId) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ArenaPrimarySurface,
        title = { Text(if (existing == null) "Add Memory" else "Edit Memory (new version)", color = ArenaTextPrimary) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Title") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = content, onValueChange = { content = it }, label = { Text("Memory content") }, minLines = 3, modifier = Modifier.fillMaxWidth())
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
                colors = ButtonDefaults.buttonColors(containerColor = ArenaAccent, contentColor = ArenaOnAccent)
            ) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
