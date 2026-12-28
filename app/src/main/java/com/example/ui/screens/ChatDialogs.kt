package com.example.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.local.*
import com.example.ui.components.ArenaCard
import com.example.ui.components.copyToClipboard
import com.example.ui.theme.*
import androidx.compose.ui.platform.LocalContext

@Composable
fun ContextInspectorDialog(
    contextJson: String,
    summary: String,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ArenaPrimarySurface,
        title = {
            Text("Context Inspector", color = ArenaTextPrimary)
        },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 360.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (summary.isNotBlank()) {
                    Text(summary, style = MaterialTheme.typography.labelMedium, color = ArenaAccent)
                }
                Text(
                    text = contextJson.ifBlank { "No request sent yet. Send a message to inspect the exact memory, project, and document context package supplied to the AI provider." },
                    style = MaterialTheme.typography.labelSmall,
                    color = ArenaTextSecondary
                )
            }
        },
        confirmButton = {
            TextButton(onClick = {
                copyToClipboard(context, "Context Snapshot", contextJson)
                onDismiss()
            }) {
                Text("Copy", color = ArenaAccent)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Close", color = ArenaTextSecondary)
            }
        }
    )
}

@Composable
fun ConversationListDialog(
    conversations: List<ConversationEntity>,
    projects: List<ProjectEntity>,
    selectedConversationId: String?,
    onSelect: (String) -> Unit,
    onNewChat: () -> Unit,
    onDelete: (String) -> Unit,
    onTogglePin: (String) -> Unit,
    onToggleArchive: (String) -> Unit,
    onMergeIntoCurrent: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var search by remember { mutableStateOf("") }
    var showArchived by remember { mutableStateOf(false) }

    val filtered = remember(conversations, search, showArchived) {
        conversations.filter { c ->
            (showArchived || !c.isArchived) &&
                (search.isBlank() || c.title.contains(search, ignoreCase = true) || c.tagsCsv.contains(search, ignoreCase = true))
        }
    }
    val projectMap = remember(projects) { projects.associateBy { it.id } }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ArenaPrimarySurface,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Conversations", color = ArenaTextPrimary)
                TextButton(onClick = {
                    onNewChat()
                    onDismiss()
                }) {
                    Text("+ New", color = ArenaAccent)
                }
            }
        },
        text = {
            Column(
                modifier = Modifier.heightIn(max = 420.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = search,
                    onValueChange = { search = it },
                    placeholder = { Text("Search chats…") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(8.dp)
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    FilterChip(
                        selected = showArchived,
                        onClick = { showArchived = !showArchived },
                        label = { Text(if (showArchived) "Showing archived" else "Include archived") }
                    )
                }
                if (filtered.isEmpty()) {
                    Text("No conversations match.", style = MaterialTheme.typography.bodySmall, color = ArenaTextSecondary)
                } else {
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(filtered, key = { it.id }) { convo ->
                            val isSelected = convo.id == selectedConversationId
                            ArenaCard(
                                containerColor = if (isSelected) ArenaAccentContainer.copy(alpha = 0.5f) else ArenaSecondarySurface,
                                borderColor = if (isSelected) ArenaAccent else ArenaBorder,
                                onClick = {
                                    onSelect(convo.id)
                                    onDismiss()
                                }
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = convo.title,
                                            style = MaterialTheme.typography.titleSmall,
                                            color = ArenaTextPrimary,
                                            fontWeight = if (convo.isPinned) FontWeight.SemiBold else FontWeight.Medium
                                        )
                                        val projLabel = convo.projectId?.let { projectMap[it]?.name }
                                        val meta = listOfNotNull(
                                            if (convo.isPrivate) "Private" else null,
                                            projLabel,
                                            convo.modelId
                                        ).joinToString(" • ")
                                        if (meta.isNotBlank()) {
                                            Text(meta, style = MaterialTheme.typography.labelSmall, color = ArenaTextSecondary)
                                        }
                                    }
                                    IconButton(onClick = { onTogglePin(convo.id) }) {
                                        Icon(
                                            Icons.Outlined.PushPin,
                                            contentDescription = "Pin",
                                            tint = if (convo.isPinned) ArenaAccent else ArenaTextTertiary,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                    IconButton(onClick = { onToggleArchive(convo.id) }) {
                                        Icon(
                                            Icons.Outlined.Archive,
                                            contentDescription = "Archive",
                                            tint = if (convo.isArchived) ArenaWarning else ArenaTextTertiary,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                    IconButton(onClick = { onDelete(convo.id) }) {
                                        Icon(
                                            Icons.Outlined.DeleteOutline,
                                            contentDescription = "Delete",
                                            tint = ArenaError,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                                if (selectedConversationId != null && !isSelected) {
                                    TextButton(onClick = {
                                        onMergeIntoCurrent(convo.id)
                                        onDismiss()
                                    }) {
                                        Text("Merge into current chat", color = ArenaInfo, style = MaterialTheme.typography.labelMedium)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Done", color = ArenaAccent) }
        }
    )
}

@Composable
fun ModelProviderPickerDialog(
    providers: List<ProviderEntity>,
    currentProviderId: String?,
    currentModelId: String?,
    onSelect: (providerId: String, modelId: String) -> Unit,
    onDismiss: () -> Unit
) {
    var selectedProvId by remember { mutableStateOf(currentProviderId ?: providers.firstOrNull { it.isActive }?.id ?: providers.firstOrNull()?.id.orEmpty()) }
    val selectedProvider = providers.firstOrNull { it.id == selectedProvId } ?: providers.firstOrNull()
    var modelInput by remember(selectedProvId) {
        mutableStateOf(
            if (selectedProvId == currentProviderId && !currentModelId.isNullOrBlank()) currentModelId
            else selectedProvider?.modelId.orEmpty()
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ArenaPrimarySurface,
        title = { Text("Provider & Model", color = ArenaTextPrimary) },
        text = {
            Column(
                modifier = Modifier.heightIn(max = 380.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("Select AI provider", style = MaterialTheme.typography.labelMedium, color = ArenaTextSecondary)
                providers.forEach { p ->
                    val active = p.id == selectedProvId
                    ArenaCard(
                        containerColor = if (active) ArenaAccentContainer else ArenaSecondarySurface,
                        borderColor = if (active) ArenaAccent else ArenaBorder,
                        onClick = { selectedProvId = p.id }
                    ) {
                        Text(p.name, style = MaterialTheme.typography.titleSmall, color = ArenaTextPrimary)
                        Text("${p.baseUrl} • ${p.lastStatus}", style = MaterialTheme.typography.labelSmall, color = ArenaTextSecondary)
                    }
                }
                OutlinedTextField(
                    value = modelInput,
                    onValueChange = { modelInput = it },
                    label = { Text("Model identifier") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                val suggestions = selectedProvider?.availableModelsCsv
                    ?.split(",")?.map { it.trim() }?.filter { it.isNotBlank() }.orEmpty()
                if (suggestions.isNotEmpty()) {
                    Text("Available / preset models", style = MaterialTheme.typography.labelSmall, color = ArenaTextSecondary)
                    suggestions.take(10).forEach { m ->
                        TextButton(onClick = { modelInput = m }) {
                            Text(m, color = if (m == modelInput) ArenaAccent else ArenaTextPrimary, style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (selectedProvId.isNotBlank() && modelInput.isNotBlank()) {
                        onSelect(selectedProvId, modelInput.trim())
                    }
                    onDismiss()
                },
                colors = ButtonDefaults.buttonColors(containerColor = ArenaAccent, contentColor = ArenaOnAccent)
            ) {
                Text("Apply")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel", color = ArenaTextSecondary) }
        }
    )
}

@Composable
fun AttachDocumentDialog(
    documents: List<DocumentEntity>,
    attachedIds: Set<String>,
    onToggle: (String) -> Unit,
    onImportNew: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ArenaPrimarySurface,
        title = { Text("Attach Documents", color = ArenaTextPrimary) },
        text = {
            Column(
                modifier = Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(onClick = { onDismiss(); onImportNew() }, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Outlined.UploadFile, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Import file from device")
                }
                if (documents.isEmpty()) {
                    Text("No saved documents yet.", style = MaterialTheme.typography.bodySmall, color = ArenaTextSecondary)
                } else {
                    documents.forEach { doc ->
                        val checked = doc.id in attachedIds
                        ArenaCard(
                            containerColor = if (checked) ArenaAccentContainer.copy(alpha = 0.5f) else ArenaSecondarySurface,
                            borderColor = if (checked) ArenaAccent else ArenaBorder,
                            onClick = { onToggle(doc.id) }
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(checked = checked, onCheckedChange = { onToggle(doc.id) })
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(doc.title, style = MaterialTheme.typography.titleSmall, color = ArenaTextPrimary)
                                    Text("${doc.fileExtension.uppercase()} • ${doc.extractionNote.take(45)}", style = MaterialTheme.typography.labelSmall, color = ArenaTextSecondary)
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done", color = ArenaAccent) } }
    )
}
