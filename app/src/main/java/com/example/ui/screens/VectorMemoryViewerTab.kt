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
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.local.MemoryEntity
import com.example.data.local.ProjectEntity
import com.example.domain.SemanticMemoryMatch
import com.example.domain.SemanticVectorEngine
import com.example.domain.VectorIndexStats
import com.example.ui.components.*
import com.example.ui.theme.*
import kotlin.math.abs

private val QUICK_MEMORY_TAGS = listOf("important", "preference", "decision", "reference", "todo", "project")

@Composable
fun VectorMemoryViewerTab(
    memories: List<MemoryEntity>,
    projects: List<ProjectEntity>,
    vectors: Map<String, FloatArray>,
    indexStats: VectorIndexStats,
    onReindexVectors: () -> Unit,
    onToggleTag: (MemoryEntity, String) -> Unit,
    onAddTag: (MemoryEntity, String) -> Unit,
    onEditMemory: (MemoryEntity) -> Unit,
    onOpenCloudVault: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    var semanticQuery by remember { mutableStateOf("") }
    var selectedTagFilter by remember { mutableStateOf("ALL") }
    var expandedId by remember { mutableStateOf<String?>(null) }

    val projectMap = remember(projects) { projects.associateBy { it.id } }
    val approvedMemories = remember(memories) { memories.filter { it.status == "APPROVED" } }

    val allTags = remember(approvedMemories) {
        approvedMemories.flatMap { SemanticVectorEngine.parseTagsCsv(it.tagsCsv) }
            .distinct()
            .sorted()
    }

    val rankedMatches = remember(approvedMemories, semanticQuery, vectors, selectedTagFilter) {
        val tagScoped = if (selectedTagFilter == "ALL") {
            approvedMemories
        } else {
            approvedMemories.filter {
                selectedTagFilter in SemanticVectorEngine.parseTagsCsv(it.tagsCsv)
            }
        }
        SemanticVectorEngine.rankMemories(
            query = semanticQuery,
            memories = tagScoped,
            cachedVectors = vectors,
            minScore = 0.0f
        )
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            ArenaCard(containerColor = ArenaSecondarySurface, borderColor = ArenaAccent.copy(alpha = 0.35f)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            "Persistent Semantic Vector Store",
                            style = MaterialTheme.typography.titleSmall,
                            color = ArenaTextPrimary
                        )
                        Text(
                            "${indexStats.memoryCount} vectors • ${indexStats.dimensions}d L2-normalized • ${indexStats.vocabTermsIndexed} terms",
                            style = MaterialTheme.typography.labelSmall,
                            color = ArenaAccent
                        )
                    }
                    StatusPill(
                        label = "Offline Index",
                        color = ArenaSuccess,
                        backgroundColor = ArenaSuccessContainer,
                        icon = Icons.Outlined.Hub
                    )
                }
                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (indexStats.persistedAtMs > 0L) {
                            "Persisted: ${formatTimestamp(indexStats.persistedAtMs)}"
                        } else {
                            "Not yet persisted to disk"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = ArenaTextSecondary
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (onOpenCloudVault != null) {
                            TextButton(
                                onClick = onOpenCloudVault,
                                modifier = Modifier.heightIn(min = 48.dp).testTag("vector_cloud_vault_btn")
                            ) {
                                Icon(Icons.Rounded.EnhancedEncryption, contentDescription = null, modifier = Modifier.size(16.dp), tint = ArenaAccent)
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Cloud Vault", color = ArenaAccent)
                            }
                        }
                        TextButton(
                            onClick = onReindexVectors,
                            modifier = Modifier.heightIn(min = 48.dp).testTag("vector_reindex_btn")
                        ) {
                            Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp), tint = ArenaInfo)
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Re-index", color = ArenaInfo)
                        }
                    }
                }
            }
        }

        item {
            OutlinedTextField(
                value = semanticQuery,
                onValueChange = { semanticQuery = it },
                placeholder = { Text("Semantic vector search (e.g. \"pricing strategy\", \"deadlines\")…") },
                leadingIcon = { Icon(Icons.Rounded.Troubleshoot, contentDescription = null, tint = ArenaAccent) },
                trailingIcon = {
                    if (semanticQuery.isNotEmpty()) {
                        IconButton(
                            onClick = { semanticQuery = "" },
                            modifier = Modifier.testTag("vector_search_clear_btn")
                        ) {
                            Icon(Icons.Outlined.Close, contentDescription = "Clear semantic search", tint = ArenaTextSecondary)
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier.fillMaxWidth().testTag("vector_search_input")
            )
        }

        if (allTags.isNotEmpty()) {
            item {
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    FilterChip(
                        selected = selectedTagFilter == "ALL",
                        onClick = { selectedTagFilter = "ALL" },
                        label = { Text("All Tags") }
                    )
                    allTags.forEach { tag ->
                        FilterChip(
                            selected = selectedTagFilter == tag,
                            onClick = { selectedTagFilter = tag },
                            label = { Text("#$tag") },
                            modifier = Modifier.testTag("vector_tag_filter_$tag")
                        )
                    }
                }
            }
        }

        if (semanticQuery.isNotBlank()) {
            item {
                Text(
                    text = "${rankedMatches.size} ranked semantic match(es) for \"${semanticQuery.trim()}\"",
                    style = MaterialTheme.typography.labelSmall,
                    color = ArenaAccent,
                    modifier = Modifier.padding(horizontal = 4.dp)
                )
            }
        }

        if (rankedMatches.isEmpty()) {
            item {
                EmptyStatePanel(
                    icon = Icons.Outlined.Hub,
                    title = "No matching semantic vectors",
                    description = "Try a different query, clear the tag filter, or add memories in the Memories tab to populate the persistent 128-dim vector index."
                )
            }
        } else {
            items(rankedMatches, key = { it.memory.id }) { match ->
                val isExpanded = expandedId == match.memory.id
                val neighbors = remember(match.memory.id, approvedMemories, vectors, isExpanded) {
                    if (isExpanded) {
                        SemanticVectorEngine.findNearestNeighbors(match.memory, approvedMemories, vectors, topK = 3)
                    } else {
                        emptyList()
                    }
                }
                VectorMemoryCard(
                    match = match,
                    isQueryActive = semanticQuery.isNotBlank(),
                    projectName = match.memory.projectId?.let { projectMap[it]?.name },
                    isExpanded = isExpanded,
                    nearestNeighbors = neighbors,
                    onToggleExpand = {
                        expandedId = if (isExpanded) null else match.memory.id
                    },
                    onToggleTag = { tag -> onToggleTag(match.memory, tag) },
                    onAddTag = { tag -> onAddTag(match.memory, tag) },
                    onEdit = { onEditMemory(match.memory) }
                )
            }
        }
        item { Spacer(modifier = Modifier.height(24.dp)) }
    }
}

@Composable
private fun VectorMemoryCard(
    match: SemanticMemoryMatch,
    isQueryActive: Boolean,
    projectName: String?,
    isExpanded: Boolean,
    nearestNeighbors: List<SemanticMemoryMatch>,
    onToggleExpand: () -> Unit,
    onToggleTag: (String) -> Unit,
    onAddTag: (String) -> Unit,
    onEdit: () -> Unit
) {
    val mem = match.memory
    val fingerprint = remember(match.vector) { SemanticVectorEngine.vectorFingerprint(match.vector) }
    val topDims = remember(match.vector) { SemanticVectorEngine.topActiveDimensions(match.vector, 5) }
    val tags = remember(mem.tagsCsv) { SemanticVectorEngine.parseTagsCsv(mem.tagsCsv) }
    var newTagText by remember(mem.id) { mutableStateOf("") }

    val cosinePct = (match.cosineScore * 100f).toInt().coerceIn(0, 100)
    val lexPct = (match.lexicalOverlap * 100f).toInt().coerceIn(0, 100)
    val combinedPct = (match.combinedScore * 100f).toInt().coerceIn(0, 100)

    ArenaCard(
        onClick = onToggleExpand,
        borderColor = if (isExpanded) ArenaAccent else if (isQueryActive && cosinePct >= 30) ArenaInfo.copy(alpha = 0.6f) else ArenaBorder
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Top
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    mem.title,
                    style = MaterialTheme.typography.titleSmall,
                    color = ArenaTextPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    buildString {
                        append("vec:$fingerprint • ${mem.category}")
                        if (projectName != null) append(" • $projectName")
                    },
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                    color = ArenaTextTertiary
                )
            }
            if (isQueryActive) {
                StatusPill(
                    label = "$combinedPct% match",
                    color = when {
                        combinedPct >= 45 -> ArenaSuccess
                        combinedPct >= 20 -> ArenaInfo
                        else -> ArenaTextSecondary
                    },
                    backgroundColor = when {
                        combinedPct >= 45 -> ArenaSuccessContainer
                        combinedPct >= 20 -> ArenaInfoContainer
                        else -> ArenaSecondarySurface
                    }
                )
            } else {
                StatusPill(
                    label = mem.classification,
                    color = ArenaPurple,
                    backgroundColor = ArenaPurpleContainer
                )
            }
        }

        Spacer(modifier = Modifier.height(6.dp))
        Text(
            mem.content,
            style = MaterialTheme.typography.bodySmall,
            color = ArenaTextSecondary,
            maxLines = if (isExpanded) 10 else 2,
            overflow = TextOverflow.Ellipsis
        )

        Spacer(modifier = Modifier.height(8.dp))
        EmbeddingHeatmapStrip(
            vector = match.vector,
            modifier = Modifier
                .fillMaxWidth()
                .height(28.dp)
        )

        if (isQueryActive) {
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                buildString {
                    append("Cosine $cosinePct% • Lexical $lexPct%")
                    if (match.matchedTerms.isNotEmpty()) {
                        append(" • terms: ${match.matchedTerms.take(5).joinToString(", ")}")
                    }
                },
                style = MaterialTheme.typography.labelSmall,
                color = ArenaInfo
            )
        }

        if (tags.isNotEmpty()) {
            Spacer(modifier = Modifier.height(6.dp))
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                tags.forEach { tag ->
                    InputChip(
                        selected = true,
                        onClick = { onToggleTag(tag) },
                        label = { Text("#$tag", style = MaterialTheme.typography.labelSmall) },
                        trailingIcon = {
                            Icon(Icons.Outlined.Close, contentDescription = "Remove tag $tag", modifier = Modifier.size(14.dp))
                        }
                    )
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                mem.sourceLabel.ifBlank { "Memory store" },
                style = MaterialTheme.typography.labelSmall,
                color = ArenaTextTertiary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            TextButton(onClick = onToggleExpand) {
                Text(if (isExpanded) "Hide Inspector" else "Inspect & Tag", color = ArenaAccent)
            }
        }

        if (isExpanded) {
            HorizontalDivider(color = ArenaBorder.copy(alpha = 0.6f), modifier = Modifier.padding(vertical = 6.dp))

            Text("Top Active Dimensions (128d)", style = MaterialTheme.typography.labelSmall, color = ArenaAccent, fontWeight = FontWeight.SemiBold)
            Spacer(modifier = Modifier.height(4.dp))
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                topDims.forEach { (dimIdx, value) ->
                    val sign = if (value >= 0f) "+" else "-"
                    StatusPill(
                        label = "d$dimIdx: $sign${String.format(java.util.Locale.US, "%.2f", abs(value))}",
                        color = if (value >= 0f) ArenaSuccess else ArenaWarning,
                        backgroundColor = if (value >= 0f) ArenaSuccessContainer else ArenaWarningContainer
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))
            Text("Quick Tags", style = MaterialTheme.typography.labelSmall, color = ArenaTextPrimary)
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                QUICK_MEMORY_TAGS.forEach { qTag ->
                    FilterChip(
                        selected = qTag in tags,
                        onClick = { onToggleTag(qTag) },
                        label = { Text("#$qTag") }
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = newTagText,
                    onValueChange = { newTagText = it },
                    placeholder = { Text("Add custom tag…") },
                    singleLine = true,
                    modifier = Modifier.weight(1f).testTag("vector_add_tag_input_${mem.id}")
                )
                FilledTonalButton(
                    onClick = {
                        if (newTagText.isNotBlank()) {
                            onAddTag(newTagText)
                            newTagText = ""
                        }
                    },
                    enabled = newTagText.isNotBlank(),
                    modifier = Modifier.heightIn(min = 48.dp).testTag("vector_add_tag_btn_${mem.id}")
                ) {
                    Text("+ Tag")
                }
            }

            Spacer(modifier = Modifier.height(8.dp))
            Text("Nearest Cross-Conversation Neighbors", style = MaterialTheme.typography.labelSmall, color = ArenaInfo, fontWeight = FontWeight.SemiBold)
            if (nearestNeighbors.isEmpty()) {
                Text(
                    "No semantically close neighbor memories yet (threshold ≥ 8%).",
                    style = MaterialTheme.typography.bodySmall,
                    color = ArenaTextTertiary
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    nearestNeighbors.forEach { nb ->
                        val nbPct = (nb.cosineScore * 100f).toInt().coerceIn(0, 100)
                        Surface(
                            color = ArenaBackground,
                            shape = RoundedCornerShape(6.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        nb.memory.title,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = ArenaTextPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        nb.memory.sourceLabel.ifBlank { nb.memory.category },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = ArenaTextTertiary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                StatusPill("$nbPct%", ArenaInfo, ArenaInfoContainer)
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(6.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onEdit) {
                    Icon(Icons.Outlined.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Edit Full Memory")
                }
            }
        }
    }
}

@Composable
private fun EmbeddingHeatmapStrip(
    vector: FloatArray,
    modifier: Modifier = Modifier
) {
    val maxMag = remember(vector) {
        vector.maxOfOrNull { abs(it) }?.takeIf { it > 0.001f } ?: 1f
    }
    Canvas(
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .background(ArenaBackground)
            .border(1.dp, ArenaBorder.copy(alpha = 0.6f), RoundedCornerShape(6.dp))
    ) {
        if (vector.isEmpty()) return@Canvas
        val barWidth = size.width / vector.size.toFloat()
        val midY = size.height / 2f
        drawLine(
            color = ArenaBorder.copy(alpha = 0.4f),
            start = Offset(0f, midY),
            end = Offset(size.width, midY),
            strokeWidth = 1f
        )
        vector.forEachIndexed { idx, v ->
            val norm = (v / maxMag).coerceIn(-1f, 1f)
            val barH = abs(norm) * (size.height * 0.46f)
            val color = if (norm >= 0f) ArenaAccent.copy(alpha = 0.35f + 0.65f * abs(norm))
            else ArenaPurple.copy(alpha = 0.35f + 0.65f * abs(norm))
            val top = if (norm >= 0f) midY - barH else midY
            drawRect(
                color = color,
                topLeft = Offset(idx * barWidth, top),
                size = Size(maxOf(1f, barWidth - 0.5f), maxOf(1f, barH))
            )
        }
    }
}
