package com.example.ui.screens

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.FactCheck
import androidx.compose.material.icons.automirrored.rounded.ManageSearch
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.local.DocumentEntity
import com.example.data.local.MemoryEntity
import com.example.data.local.ProjectEntity
import com.example.data.preferences.StudioPreferences
import com.example.domain.DocumentChunker
import com.example.domain.DocumentEmbeddingStats
import com.example.domain.SystemPersonaPresets
import com.example.ui.components.ArenaCard
import com.example.ui.components.EmptyStatePanel
import com.example.ui.components.StatusPill
import com.example.ui.theme.*

/**
 * Unified cross-conversation context inspector showing every active signal injected into AI prompts:
 * global persona instructions, pinned documents/chunks, document embedding coverage,
 * detected fact conflicts, and extracted user facts grouped by origin (Chats / Documents / Manual).
 */
@Composable
fun ContextItemsTab(
    memories: List<MemoryEntity>,
    documents: List<DocumentEntity>,
    projects: List<ProjectEntity>,
    attachedDocIds: Set<String>,
    pinnedChunkKeys: Set<String>,
    docEmbeddingStats: DocumentEmbeddingStats,
    preferences: StudioPreferences,
    conflictWarnings: List<String>,
    isScanningFacts: Boolean,
    onToggleGlobalMemories: (Boolean) -> Unit,
    onToggleDocumentsInContext: (Boolean) -> Unit,
    onToggleGlobalInstructions: (Boolean) -> Unit,
    onUnpinDoc: (String) -> Unit,
    onUnpinChunk: (String) -> Unit,
    onClearPinnedContext: () -> Unit,
    onScanChatsForFacts: () -> Unit,
    onPromoteToGlobal: (MemoryEntity) -> Unit,
    onEditMemory: (MemoryEntity) -> Unit,
    onDeleteMemory: (MemoryEntity) -> Unit,
    modifier: Modifier = Modifier
) {
    var sourceFilter by remember { mutableStateOf("ALL") } // ALL, CHAT, DOCUMENT, MANUAL

    val approved = remember(memories) { memories.filter { it.status == "APPROVED" } }
    val pendingCount = remember(memories) { memories.count { it.status == "PENDING_REVIEW" } }
    val projectMap = remember(projects) { projects.associateBy { it.id } }
    val docsById = remember(documents) { documents.associateBy { it.id } }

    val customPersonas = remember(preferences.customPersonaPresetsJson) {
        SystemPersonaPresets.parseCustomPresets(preferences.customPersonaPresetsJson)
    }
    val (personaName, effectiveInstructions) = remember(
        preferences.globalInstructionsEnabled,
        preferences.activePersonaPresetId,
        preferences.globalSystemInstructions,
        customPersonas
    ) {
        SystemPersonaPresets.resolveEffectiveInstructions(
            enabled = preferences.globalInstructionsEnabled,
            activePresetId = preferences.activePersonaPresetId,
            customInstructions = preferences.globalSystemInstructions,
            customPresets = customPersonas
        )
    }

    val attachedDocs = remember(attachedDocIds, docsById) {
        attachedDocIds.mapNotNull { docsById[it] }
    }

    val estimatedGlobalTokens = remember(approved, effectiveInstructions, attachedDocs, pinnedChunkKeys, preferences.includeGlobalMemoriesInContext) {
        val memChars = if (preferences.includeGlobalMemoriesInContext) {
            approved.filter { it.projectId == null }.take(8).sumOf { it.title.length + it.content.length }
        } else 0
        val docChars = attachedDocs.sumOf { minOf(it.extractedText.length, 1600) }
        val chunkChars = pinnedChunkKeys.size * 750
        ((effectiveInstructions.length + memChars + docChars + chunkChars) / 4).coerceAtLeast(0)
    }

    val groupedBySource = remember(approved, sourceFilter) {
        approved.filter { mem ->
            when (sourceFilter) {
                "CHAT" -> mem.sourceLabel.startsWith("Chat:", true) || !mem.sourceConversationId.isNullOrBlank()
                "DOCUMENT" -> mem.sourceLabel.startsWith("Doc", true)
                "MANUAL" -> mem.sourceLabel.contains("Manual", true)
                else -> true
            }
        }.sortedByDescending { it.lastAccessedAt }
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Overview & Token Budget card
        item {
            ArenaCard(containerColor = ArenaSecondarySurface, borderColor = ArenaAccent.copy(alpha = 0.4f)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Active Context Items", style = MaterialTheme.typography.titleSmall, color = ArenaTextPrimary)
                        Text(
                            "Inspect every persistent fact, instruction, and document chunk wired into prompts.",
                            style = MaterialTheme.typography.labelSmall,
                            color = ArenaTextSecondary
                        )
                    }
                    StatusPill("~$estimatedGlobalTokens tok", ArenaAccent, ArenaAccentContainer)
                }
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    StatusPill("${approved.size} active facts", ArenaSuccess, ArenaSuccessContainer)
                    StatusPill("$pendingCount pending", ArenaPurple, ArenaPurpleContainer)
                    StatusPill("${attachedDocs.size} pinned doc(s)", ArenaInfo, ArenaInfoContainer)
                    StatusPill("${pinnedChunkKeys.size} pinned chunk(s)", ArenaInfo, ArenaInfoContainer)
                    StatusPill("${docEmbeddingStats.chunkCount} embedded chunks", ArenaAccent, ArenaAccentContainer)
                }
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Global persona instructions", style = MaterialTheme.typography.bodySmall, color = ArenaTextPrimary)
                        Text(
                            if (preferences.globalInstructionsEnabled && personaName.isNotBlank()) "Active: $personaName"
                            else if (preferences.globalInstructionsEnabled) "Balanced (no extra framing)"
                            else "Disabled",
                            style = MaterialTheme.typography.labelSmall,
                            color = ArenaTextSecondary
                        )
                    }
                    Switch(
                        checked = preferences.globalInstructionsEnabled,
                        onCheckedChange = onToggleGlobalInstructions,
                        modifier = Modifier.testTag("context_toggle_global_instr")
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Inject global facts across chats", style = MaterialTheme.typography.bodySmall, color = ArenaTextPrimary)
                    Switch(
                        checked = preferences.includeGlobalMemoriesInContext,
                        onCheckedChange = onToggleGlobalMemories,
                        modifier = Modifier.testTag("context_toggle_global_facts")
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Auto-retrieve embedded docs", style = MaterialTheme.typography.bodySmall, color = ArenaTextPrimary)
                    Switch(
                        checked = preferences.includeDocumentsInContext,
                        onCheckedChange = onToggleDocumentsInContext,
                        modifier = Modifier.testTag("context_toggle_auto_docs")
                    )
                }
                Spacer(modifier = Modifier.height(6.dp))
                Button(
                    onClick = onScanChatsForFacts,
                    enabled = !isScanningFacts,
                    colors = ButtonDefaults.buttonColors(containerColor = ArenaAccent, contentColor = ArenaOnAccent),
                    modifier = Modifier.fillMaxWidth().testTag("context_scan_chats_btn")
                ) {
                    if (isScanningFacts) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = ArenaOnAccent)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Scanning conversations…")
                    } else {
                        Icon(Icons.AutoMirrored.Rounded.ManageSearch, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Scan Chats for New Facts")
                    }
                }
            }
        }

        // Conflicts warning banner
        if (conflictWarnings.isNotEmpty()) {
            item {
                ArenaCard(containerColor = ArenaWarningContainer.copy(alpha = 0.45f), borderColor = ArenaWarning) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(Icons.Outlined.WarningAmber, contentDescription = null, tint = ArenaWarning, modifier = Modifier.size(18.dp))
                        Text("Detected Fact Conflicts (${conflictWarnings.size})", style = MaterialTheme.typography.titleSmall, color = ArenaWarning)
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    conflictWarnings.forEach { warning ->
                        Text("• $warning", style = MaterialTheme.typography.bodySmall, color = ArenaTextPrimary)
                    }
                }
            }
        }

        // Pinned Documents & Chunks
        if (attachedDocs.isNotEmpty() || pinnedChunkKeys.isNotEmpty()) {
            item {
                ArenaCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Pinned Document Context", style = MaterialTheme.typography.titleSmall, color = ArenaTextPrimary)
                        TextButton(
                            onClick = onClearPinnedContext,
                            modifier = Modifier.heightIn(min = 48.dp).testTag("context_clear_pinned_btn")
                        ) {
                            Text("Clear All", color = ArenaError)
                        }
                    }
                    if (attachedDocs.isNotEmpty()) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            attachedDocs.forEach { doc ->
                                Surface(color = ArenaBackground, shape = RoundedCornerShape(8.dp), modifier = Modifier.fillMaxWidth()) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(doc.title, style = MaterialTheme.typography.bodySmall, color = ArenaTextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            Text("${doc.fileExtension.uppercase()} • Full doc pinned", style = MaterialTheme.typography.labelSmall, color = ArenaInfo)
                                        }
                                        IconButton(onClick = { onUnpinDoc(doc.id) }) {
                                            Icon(Icons.Outlined.Close, contentDescription = "Unpin ${doc.title}", tint = ArenaTextSecondary, modifier = Modifier.size(18.dp))
                                        }
                                    }
                                }
                            }
                        }
                    }
                    if (pinnedChunkKeys.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(6.dp))
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            pinnedChunkKeys.forEach { key ->
                                val spec = DocumentChunker.parseChunkKeySpec(key)
                                val title = spec?.let { docsById[it.documentId]?.title } ?: "Document"
                                val chunkLabel = spec?.let { "Chunk #${it.index + 1}" } ?: key
                                Surface(color = ArenaBackground, shape = RoundedCornerShape(8.dp), modifier = Modifier.fillMaxWidth()) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text("$title ($chunkLabel)", style = MaterialTheme.typography.bodySmall, color = ArenaTextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            Text("Pinned excerpt injected verbatim", style = MaterialTheme.typography.labelSmall, color = ArenaAccent)
                                        }
                                        IconButton(onClick = { onUnpinChunk(key) }) {
                                            Icon(Icons.Outlined.Close, contentDescription = "Unpin chunk", tint = ArenaTextSecondary, modifier = Modifier.size(18.dp))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Source filter chips for extracted user facts
        item {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Extracted User Facts by Source", style = MaterialTheme.typography.titleSmall, color = ArenaTextPrimary)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf("ALL" to "All (${approved.size})", "CHAT" to "Chats", "DOCUMENT" to "Documents", "MANUAL" to "Manual").forEach { (key, label) ->
                        FilterChip(
                            selected = sourceFilter == key,
                            onClick = { sourceFilter = key },
                            label = { Text(label) },
                            modifier = Modifier.testTag("context_source_chip_${key.lowercase()}")
                        )
                    }
                }
            }
        }

        if (groupedBySource.isEmpty()) {
            item {
                EmptyStatePanel(
                    icon = Icons.AutoMirrored.Outlined.FactCheck,
                    title = "No context items for this filter",
                    description = "Scan recent chats for user facts, save chunks from Library documents, or switch to All."
                )
            }
        } else {
            items(groupedBySource, key = { it.id }) { mem ->
                val projName = mem.projectId?.let { projectMap[it]?.name }
                ArenaCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.Top
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(mem.title, style = MaterialTheme.typography.titleSmall, color = ArenaTextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                buildString {
                                    append(mem.sourceLabel.ifBlank { "Manual entry" })
                                    append(if (projName != null) " • $projName" else " • Global")
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = ArenaInfo,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        StatusPill(mem.classification, ArenaPurple, ArenaPurpleContainer)
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(mem.content, style = MaterialTheme.typography.bodySmall, color = ArenaTextSecondary, maxLines = 3, overflow = TextOverflow.Ellipsis)
                    Spacer(modifier = Modifier.height(4.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (mem.projectId != null) {
                            TextButton(
                                onClick = { onPromoteToGlobal(mem) },
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) {
                                Text("Make Global", color = ArenaAccent)
                            }
                        }
                        IconButton(onClick = { onEditMemory(mem) }) {
                            Icon(Icons.Outlined.Edit, contentDescription = "Edit fact", tint = ArenaTextSecondary, modifier = Modifier.size(18.dp))
                        }
                        IconButton(onClick = { onDeleteMemory(mem) }) {
                            Icon(Icons.Outlined.DeleteOutline, contentDescription = "Delete fact", tint = ArenaError, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        }
        item { Spacer(modifier = Modifier.height(24.dp)) }
    }
}
