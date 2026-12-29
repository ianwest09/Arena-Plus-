package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.local.*
import com.example.domain.ConversationTaxonomy
import com.example.ui.ArenaContender
import com.example.ui.components.ArenaCard
import com.example.ui.components.StatusPill
import com.example.ui.components.copyToClipboard
import com.example.ui.components.formatTimestamp
import com.example.ui.theme.*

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
    conversationStats: Map<String, ConversationStatsRow>,
    selectedConversationId: String?,
    onSelect: (String) -> Unit,
    onNewChat: () -> Unit,
    onDelete: (String) -> Unit,
    onTogglePin: (String) -> Unit,
    onToggleArchive: (String) -> Unit,
    onMergeIntoCurrent: (String) -> Unit,
    onEditLabels: ((ConversationEntity) -> Unit)? = null,
    onDismiss: () -> Unit
) {
    var search by remember { mutableStateOf("") }
    var showArchived by remember { mutableStateOf(false) }
    var selectedCategory by remember { mutableStateOf<String?>(null) }
    var selectedTag by remember { mutableStateOf<String?>(null) }
    var selectedColorHex by remember { mutableStateOf<String?>(null) }

    val availableCategories = remember(conversations) { ConversationTaxonomy.collectCategories(conversations) }
    val availableTags = remember(conversations) { ConversationTaxonomy.collectAllTags(conversations) }
    val usedColors = remember(conversations) {
        conversations.map { it.colorLabelHex }.filter { it.isNotBlank() }.distinct()
    }

    val filtered = remember(conversations, search, showArchived, selectedCategory, selectedTag, selectedColorHex) {
        conversations.filter { c ->
            (showArchived || !c.isArchived) &&
                ConversationTaxonomy.matchesFilter(
                    conversation = c,
                    query = search,
                    selectedCategory = selectedCategory,
                    selectedTag = selectedTag,
                    selectedColorHex = selectedColorHex
                )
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
                modifier = Modifier.heightIn(max = 460.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = search,
                    onValueChange = { search = it },
                    placeholder = { Text("Search title, category, or tag…") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(8.dp)
                )
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    FilterChip(
                        selected = showArchived,
                        onClick = { showArchived = !showArchived },
                        label = { Text(if (showArchived) "Archived" else "Include archived") }
                    )
                    availableCategories.forEach { cat ->
                        val active = selectedCategory.equals(cat, ignoreCase = true)
                        FilterChip(
                            selected = active,
                            onClick = { selectedCategory = if (active) null else cat },
                            label = { Text(cat) }
                        )
                    }
                    availableTags.forEach { tag ->
                        val active = selectedTag.equals(tag, ignoreCase = true)
                        FilterChip(
                            selected = active,
                            onClick = { selectedTag = if (active) null else tag },
                            label = { Text("#$tag") }
                        )
                    }
                }
                if (usedColors.isNotEmpty()) {
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text("Color:", style = MaterialTheme.typography.labelSmall, color = ArenaTextTertiary)
                        FilterChip(
                            selected = selectedColorHex == null,
                            onClick = { selectedColorHex = null },
                            label = { Text("All") }
                        )
                        usedColors.forEach { hex ->
                            val swatch = ConversationTaxonomy.colorLabelForHex(hex)
                            val c = parseSafeColor(hex)
                            val active = selectedColorHex.equals(hex, ignoreCase = true)
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .size(36.dp)
                                    .clip(CircleShape)
                                    .clickable { selectedColorHex = if (active) null else hex }
                                    .semantics { contentDescription = "Filter color ${swatch.name}" }
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(20.dp)
                                        .clip(CircleShape)
                                        .background(c)
                                        .border(if (active) 2.5.dp else 1.dp, if (active) ArenaTextPrimary else ArenaBorder, CircleShape)
                                )
                            }
                        }
                    }
                }
                if (filtered.isEmpty()) {
                    Text("No conversations match.", style = MaterialTheme.typography.bodySmall, color = ArenaTextSecondary)
                } else {
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(filtered, key = { it.id }) { convo ->
                            val isSelected = convo.id == selectedConversationId
                            val labelColor = if (convo.colorLabelHex.isNotBlank()) parseSafeColor(convo.colorLabelHex) else null
                            val parsedTags = remember(convo.tagsCsv) { ConversationTaxonomy.parseTags(convo.tagsCsv) }
                            ArenaCard(
                                containerColor = if (isSelected) ArenaAccentContainer.copy(alpha = 0.5f) else ArenaSecondarySurface,
                                borderColor = when {
                                    isSelected -> ArenaAccent
                                    labelColor != null -> labelColor.copy(alpha = 0.5f)
                                    else -> ArenaBorder
                                },
                                onClick = {
                                    onSelect(convo.id)
                                    onDismiss()
                                }
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    if (labelColor != null) {
                                        Box(
                                            modifier = Modifier
                                                .width(4.dp)
                                                .fillMaxHeight()
                                                .clip(RoundedCornerShape(2.dp))
                                                .background(labelColor)
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                    }
                                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text(
                                            text = convo.title,
                                            style = MaterialTheme.typography.titleSmall,
                                            color = ArenaTextPrimary,
                                            fontWeight = if (convo.isPinned) FontWeight.SemiBold else FontWeight.Medium
                                        )
                                        if (convo.categoryLabel.isNotBlank() || parsedTags.isNotEmpty()) {
                                            Row(
                                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                modifier = Modifier.horizontalScroll(rememberScrollState())
                                            ) {
                                                if (convo.categoryLabel.isNotBlank()) {
                                                    val chipTint = labelColor ?: ArenaAccent
                                                    Text(
                                                        text = convo.categoryLabel,
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = chipTint,
                                                        modifier = Modifier
                                                            .clip(RoundedCornerShape(4.dp))
                                                            .background(chipTint.copy(alpha = 0.16f))
                                                            .padding(horizontal = 6.dp, vertical = 1.dp)
                                                    )
                                                }
                                                parsedTags.take(3).forEach { tag ->
                                                    Text(
                                                        text = "#$tag",
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = ArenaTextSecondary
                                                    )
                                                }
                                            }
                                        }
                                        val projLabel = convo.projectId?.let { projectMap[it]?.name }
                                        val stats = conversationStats[convo.id]
                                        val msgCountLabel = stats?.let { "${it.messageCount} msgs" }
                                        val updatedLabel = formatTimestamp(stats?.lastMessageAt ?: convo.updatedAt)
                                        val meta = listOfNotNull(
                                            if (convo.isPrivate) "Private" else null,
                                            projLabel,
                                            convo.modelId,
                                            msgCountLabel,
                                            updatedLabel
                                        ).joinToString(" • ")
                                        if (meta.isNotBlank()) {
                                            Text(meta, style = MaterialTheme.typography.labelSmall, color = ArenaTextSecondary)
                                        }
                                    }
                                    if (onEditLabels != null) {
                                        IconButton(
                                            onClick = { onEditLabels(convo) },
                                            modifier = Modifier.testTag("convo_label_btn_${convo.id}")
                                        ) {
                                            Icon(
                                                Icons.Outlined.Label,
                                                contentDescription = "Edit tags & color label",
                                                tint = labelColor ?: ArenaTextTertiary,
                                                modifier = Modifier.size(18.dp)
                                            )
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

@Composable
fun ArenaContendersDialog(
    providers: List<ProviderEntity>,
    selectedContenders: List<ArenaContender>,
    onToggleContender: (ProviderEntity, String) -> Unit,
    onDismiss: () -> Unit
) {
    val selectedKeys = remember(selectedContenders) { selectedContenders.map { it.key }.toSet() }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ArenaPrimarySurface,
        title = {
            Column {
                Text("Arena Contenders (${selectedContenders.size}/3)", color = ArenaTextPrimary)
                Text(
                    "Pick 2 to 3 models to stream concurrently side-by-side",
                    style = MaterialTheme.typography.bodySmall,
                    color = ArenaTextSecondary
                )
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                providers.forEach { provider ->
                    val isReady = provider.providerType == "FIREBASE_AI_LOGIC" ||
                        provider.providerType == "LOCAL_NETWORK" ||
                        provider.encryptedApiKey.isNotBlank()
                    val models = provider.availableModelsCsv
                        .split(",")
                        .map { it.trim() }
                        .filter { it.isNotBlank() }
                        .ifEmpty { listOf(provider.modelId) }

                    ArenaCard(
                        containerColor = ArenaSecondarySurface,
                        borderColor = if (isReady) ArenaBorder else ArenaWarning.copy(alpha = 0.45f)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = provider.name,
                                style = MaterialTheme.typography.titleSmall,
                                color = ArenaTextPrimary,
                                modifier = Modifier.weight(1f)
                            )
                            StatusPill(
                                label = when {
                                    provider.providerType == "FIREBASE_AI_LOGIC" -> "App Check"
                                    isReady -> "Ready"
                                    else -> "No key"
                                },
                                color = if (isReady) ArenaSuccess else ArenaWarning,
                                backgroundColor = if (isReady) ArenaSuccessContainer else ArenaWarningContainer
                            )
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        models.take(8).forEach { model ->
                            val key = "${provider.id}::$model"
                            val checked = key in selectedKeys
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(
                                    checked = checked,
                                    onCheckedChange = { onToggleContender(provider, model) }
                                )
                                Text(
                                    text = model,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (checked) ArenaAccent else ArenaTextPrimary
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onDismiss,
                colors = ButtonDefaults.buttonColors(containerColor = ArenaAccent, contentColor = ArenaOnAccent)
            ) {
                Text("Done")
            }
        }
    )
}
