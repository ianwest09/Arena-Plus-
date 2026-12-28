package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.local.MessageEntity
import com.example.ui.ArenaViewModel
import com.example.ui.components.*
import com.example.ui.theme.*

@Composable
fun ChatScreen(
    viewModel: ArenaViewModel,
    onVoiceInputRequest: ((String) -> Unit) -> Unit,
    onImportDocumentRequest: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val isOnline by viewModel.isOnline.collectAsStateWithLifecycle()
    val conversations by viewModel.conversations.collectAsStateWithLifecycle()
    val messages by viewModel.activeMessages.collectAsStateWithLifecycle()
    val providers by viewModel.providers.collectAsStateWithLifecycle()
    val projects by viewModel.projects.collectAsStateWithLifecycle()
    val documents by viewModel.documents.collectAsStateWithLifecycle()
    val pendingMemories by viewModel.pendingMemories.collectAsStateWithLifecycle()
    val isSpeaking by viewModel.isSpeaking.collectAsStateWithLifecycle()

    val currentConvo = conversations.firstOrNull { it.id == uiState.selectedConversationId }
    val activeProvider = providers.firstOrNull { it.id == currentConvo?.providerId }
        ?: providers.firstOrNull { it.isActive }
        ?: providers.firstOrNull()
    val currentProject = projects.firstOrNull { it.id == currentConvo?.projectId }

    var inputText by remember { mutableStateOf("") }
    var showConversationsDialog by remember { mutableStateOf(false) }
    var showModelDialog by remember { mutableStateOf(false) }
    var showInspectorDialog by remember { mutableStateOf(false) }
    var showAttachDialog by remember { mutableStateOf(false) }
    var showRenameDialog by remember { mutableStateOf(false) }
    var showProjectAssignDialog by remember { mutableStateOf(false) }
    var showChatMenu by remember { mutableStateOf(false) }
    var editingMessage by remember { mutableStateOf<MessageEntity?>(null) }
    var inspectOverrideJson by remember { mutableStateOf<String?>(null) }

    val listState = rememberLazyListState()
    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) {
            listState.animateScrollToItem(messages.lastIndex)
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(ArenaBackground)
    ) {
        // Compact Workspace Header Strip
        Surface(
            color = ArenaPrimarySurface,
            border = BorderStroke(1.dp, ArenaBorder),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = { showConversationsDialog = true }, modifier = Modifier.testTag("chat_history_btn")) {
                            Icon(Icons.Outlined.Forum, contentDescription = "Conversations", tint = ArenaAccent)
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = currentConvo?.title ?: "Arena Studio Chat",
                                style = MaterialTheme.typography.titleSmall,
                                color = ArenaTextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = buildString {
                                    append(currentConvo?.modelId ?: activeProvider?.modelId ?: "No model")
                                    if (currentProject != null) append(" • ${currentProject.name}")
                                    if (currentConvo?.isPrivate == true) append(" • PRIVATE")
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = if (currentConvo?.isPrivate == true) ArenaPurple else ArenaTextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (isSpeaking) {
                            IconButton(onClick = viewModel::stopSpeaking) {
                                Icon(Icons.Rounded.StopCircle, contentDescription = "Stop reading", tint = ArenaWarning)
                            }
                        }
                        IconButton(onClick = { viewModel.createNewConversation() }, modifier = Modifier.testTag("chat_new_btn")) {
                            Icon(Icons.Outlined.AddComment, contentDescription = "New chat", tint = ArenaTextPrimary)
                        }
                        Box {
                            IconButton(onClick = { showChatMenu = true }) {
                                Icon(Icons.Rounded.MoreVert, contentDescription = "Chat options", tint = ArenaTextSecondary)
                            }
                            DropdownMenu(expanded = showChatMenu, onDismissRequest = { showChatMenu = false }) {
                                DropdownMenuItem(
                                    text = { Text("Provider & Model") },
                                    leadingIcon = { Icon(Icons.Outlined.Tune, null) },
                                    onClick = { showChatMenu = false; showModelDialog = true }
                                )
                                DropdownMenuItem(
                                    text = { Text("Context Inspector") },
                                    leadingIcon = { Icon(Icons.Outlined.Visibility, null) },
                                    onClick = {
                                        showChatMenu = false
                                        inspectOverrideJson = null
                                        showInspectorDialog = true
                                    }
                                )
                                if (currentConvo != null) {
                                    DropdownMenuItem(
                                        text = { Text(if (currentConvo.isPrivate) "Disable Private Mode" else "Enable Private Mode") },
                                        leadingIcon = { Icon(Icons.Outlined.VisibilityOff, null) },
                                        onClick = { showChatMenu = false; viewModel.togglePrivateConversation(currentConvo.id) }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Assign to Project") },
                                        leadingIcon = { Icon(Icons.Outlined.FolderOpen, null) },
                                        onClick = { showChatMenu = false; showProjectAssignDialog = true }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Rename Chat") },
                                        leadingIcon = { Icon(Icons.Outlined.Edit, null) },
                                        onClick = { showChatMenu = false; showRenameDialog = true }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Regenerate Last") },
                                        leadingIcon = { Icon(Icons.Outlined.Refresh, null) },
                                        onClick = { showChatMenu = false; viewModel.regenerateLastResponse(currentConvo.id) }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Export Conversation") },
                                        leadingIcon = { Icon(Icons.Outlined.Share, null) },
                                        onClick = {
                                            showChatMenu = false
                                            val exported = buildString {
                                                appendLine("# ${currentConvo.title}")
                                                appendLine()
                                                messages.forEach { m ->
                                                    appendLine("### ${m.role.uppercase()} (${m.modelId})")
                                                    appendLine(m.content)
                                                    appendLine()
                                                }
                                            }
                                            viewModel.shareText(exported, currentConvo.title)
                                        }
                                    )
                                }
                            }
                        }
                    }
                }

                // Quick indicator strip
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    AssistChip(
                        onClick = { showModelDialog = true },
                        label = { Text(activeProvider?.name ?: "Provider", style = MaterialTheme.typography.labelSmall) },
                        leadingIcon = { Icon(Icons.Outlined.Memory, null, modifier = Modifier.size(14.dp)) }
                    )
                    AssistChip(
                        onClick = { inspectOverrideJson = null; showInspectorDialog = true },
                        label = {
                            Text(
                                uiState.lastContextSummary.ifBlank { "Context" },
                                style = MaterialTheme.typography.labelSmall
                            )
                        },
                        leadingIcon = { Icon(Icons.Outlined.Psychology, null, modifier = Modifier.size(14.dp)) }
                    )
                    if (currentConvo?.isPrivate == true) {
                        StatusPill("Private isolated", ArenaPurple, ArenaPurpleContainer, Icons.Outlined.VisibilityOff)
                    }
                    if (!isOnline) {
                        StatusPill("Offline queue", ArenaWarning, ArenaWarningContainer, Icons.Rounded.WifiOff)
                    }
                }
            }
        }

        // Pending memory candidate quick bar
        val latestCandidate = pendingMemories.firstOrNull { it.sourceConversationId == currentConvo?.id }
        if (latestCandidate != null) {
            Surface(
                color = ArenaPurpleContainer.copy(alpha = 0.65f),
                border = BorderStroke(1.dp, ArenaPurple.copy(alpha = 0.35f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Outlined.AutoAwesome, null, tint = ArenaPurple, modifier = Modifier.size(16.dp))
                    Text(
                        text = "Memory candidate: ${latestCandidate.title}",
                        style = MaterialTheme.typography.bodySmall,
                        color = ArenaTextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = { viewModel.approveMemory(latestCandidate) }) {
                        Text("Save", color = ArenaSuccess)
                    }
                    TextButton(onClick = { viewModel.deleteMemory(latestCandidate.id) }) {
                        Text("Skip", color = ArenaTextSecondary)
                    }
                }
            }
        }

        // Messages list
        if (messages.isEmpty()) {
            Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                EmptyStatePanel(
                    icon = Icons.Outlined.ChatBubbleOutline,
                    title = "Independent AI Workspace",
                    description = "Configure Arena.ai or any OpenAI-compatible endpoint in Settings. Conversations, memories, and document context stay strictly local in SQLite.",
                    actionLabel = "Provider settings",
                    onAction = { viewModel.navigateTo(com.example.ui.navigation.ArenaDestination.SETTINGS) }
                )
            }
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(messages, key = { it.id }) { msg ->
                    ChatMessageItem(
                        message = msg,
                        isOnline = isOnline,
                        onCopy = {
                            copyToClipboard(context, "Message", msg.content)
                            viewModel.postMessage("Copied to clipboard")
                        },
                        onSpeak = { viewModel.speakText(msg.content, msg.modelId.ifBlank { "Response" }) },
                        onSpeechify = { viewModel.shareToSpeechify(msg.content, currentConvo?.title ?: "Arena Studio") },
                        onShare = { viewModel.shareText(msg.content, currentConvo?.title ?: "Arena Studio") },
                        onEdit = { editingMessage = msg },
                        onBranch = { viewModel.branchConversation(msg) },
                        onInspectContext = {
                            inspectOverrideJson = msg.contextSnapshotJson
                            showInspectorDialog = true
                        },
                        onSendQueued = { viewModel.sendQueuedMessageNow(msg) },
                        onNotify = viewModel::postMessage
                    )
                }
            }
        }

        // Attached docs chips
        if (uiState.attachedDocIds.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(ArenaPrimarySurface)
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                documents.filter { it.id in uiState.attachedDocIds }.forEach { doc ->
                    InputChip(
                        selected = true,
                        onClick = { viewModel.toggleAttachDoc(doc.id) },
                        label = { Text(doc.title.take(20), maxLines = 1) },
                        trailingIcon = { Icon(Icons.Outlined.Close, null, modifier = Modifier.size(14.dp)) }
                    )
                }
            }
        }

        // Composer Bar
        Surface(
            color = ArenaPrimarySurface,
            border = BorderStroke(1.dp, ArenaBorder),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 6.dp, vertical = 6.dp),
                verticalAlignment = Alignment.Bottom
            ) {
                IconButton(onClick = { showAttachDialog = true }, modifier = Modifier.testTag("chat_attach_btn")) {
                    Icon(Icons.Outlined.AttachFile, contentDescription = "Attach document", tint = ArenaTextSecondary)
                }
                IconButton(
                    onClick = {
                        onVoiceInputRequest { spoken ->
                            inputText = if (inputText.isBlank()) spoken else "$inputText $spoken"
                        }
                    },
                    modifier = Modifier.testTag("chat_voice_btn")
                ) {
                    Icon(Icons.Outlined.Mic, contentDescription = "Voice input", tint = ArenaTextSecondary)
                }
                OutlinedTextField(
                    value = inputText,
                    onValueChange = { inputText = it },
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(max = 128.dp)
                        .testTag("chat_message_input"),
                    placeholder = { Text(if (isOnline) "Ask anything…" else "Draft or queue offline…") },
                    shape = RoundedCornerShape(10.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = ArenaSecondarySurface,
                        unfocusedContainerColor = ArenaSecondarySurface,
                        focusedBorderColor = ArenaAccent,
                        unfocusedBorderColor = ArenaBorder
                    )
                )
                Spacer(modifier = Modifier.width(4.dp))
                if (uiState.isGenerating) {
                    IconButton(onClick = viewModel::stopGeneration, modifier = Modifier.testTag("chat_stop_btn")) {
                        Icon(Icons.Rounded.Stop, contentDescription = "Stop generation", tint = ArenaError)
                    }
                } else {
                    IconButton(
                        onClick = {
                            if (inputText.isNotBlank()) {
                                val text = inputText
                                inputText = ""
                                viewModel.sendUserMessage(text)
                            }
                        },
                        enabled = inputText.isNotBlank(),
                        modifier = Modifier.testTag("chat_send_btn")
                    ) {
                        Icon(
                            Icons.AutoMirrored.Rounded.Send,
                            contentDescription = "Send",
                            tint = if (inputText.isNotBlank()) ArenaAccent else ArenaTextTertiary
                        )
                    }
                }
            }
        }
    }

    if (showConversationsDialog) {
        ConversationListDialog(
            conversations = conversations,
            projects = projects,
            selectedConversationId = currentConvo?.id,
            onSelect = viewModel::openConversation,
            onNewChat = { viewModel.createNewConversation() },
            onDelete = viewModel::deleteConversation,
            onTogglePin = viewModel::togglePinConversation,
            onToggleArchive = viewModel::toggleArchiveConversation,
            onMergeIntoCurrent = { sourceId ->
                currentConvo?.id?.let { viewModel.mergeConversations(it, sourceId) }
            },
            onDismiss = { showConversationsDialog = false }
        )
    }

    if (showModelDialog) {
        ModelProviderPickerDialog(
            providers = providers,
            currentProviderId = currentConvo?.providerId,
            currentModelId = currentConvo?.modelId,
            onSelect = { provId, model ->
                val targetId = currentConvo?.id
                if (targetId != null) viewModel.updateConversationProviderModel(targetId, provId, model)
                else viewModel.activateProvider(provId)
            },
            onDismiss = { showModelDialog = false }
        )
    }

    if (showInspectorDialog) {
        ContextInspectorDialog(
            contextJson = inspectOverrideJson ?: uiState.lastContextSnapshotJson,
            summary = uiState.lastContextSummary,
            onDismiss = { showInspectorDialog = false }
        )
    }

    if (showAttachDialog) {
        AttachDocumentDialog(
            documents = documents,
            attachedIds = uiState.attachedDocIds,
            onToggle = viewModel::toggleAttachDoc,
            onImportNew = onImportDocumentRequest,
            onDismiss = { showAttachDialog = false }
        )
    }

    if (showRenameDialog && currentConvo != null) {
        var newTitle by remember(currentConvo.id) { mutableStateOf(currentConvo.title) }
        AlertDialog(
            onDismissRequest = { showRenameDialog = false },
            containerColor = ArenaPrimarySurface,
            title = { Text("Rename conversation", color = ArenaTextPrimary) },
            text = {
                OutlinedTextField(value = newTitle, onValueChange = { newTitle = it }, singleLine = true, modifier = Modifier.fillMaxWidth())
            },
            confirmButton = {
                TextButton(onClick = { viewModel.renameConversation(currentConvo.id, newTitle); showRenameDialog = false }) {
                    Text("Save", color = ArenaAccent)
                }
            },
            dismissButton = { TextButton(onClick = { showRenameDialog = false }) { Text("Cancel") } }
        )
    }

    if (showProjectAssignDialog && currentConvo != null) {
        AlertDialog(
            onDismissRequest = { showProjectAssignDialog = false },
            containerColor = ArenaPrimarySurface,
            title = { Text("Assign to project", color = ArenaTextPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    TextButton(onClick = { viewModel.assignConversationProject(currentConvo.id, null); showProjectAssignDialog = false }) {
                        Text("None (global context)", color = ArenaTextSecondary)
                    }
                    projects.forEach { p ->
                        TextButton(onClick = { viewModel.assignConversationProject(currentConvo.id, p.id); showProjectAssignDialog = false }) {
                            Text(p.name, color = if (p.id == currentConvo.projectId) ArenaAccent else ArenaTextPrimary)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showProjectAssignDialog = false }) { Text("Close") } }
        )
    }

    editingMessage?.let { target ->
        var edited by remember(target.id) { mutableStateOf(target.content) }
        AlertDialog(
            onDismissRequest = { editingMessage = null },
            containerColor = ArenaPrimarySurface,
            title = { Text("Edit prompt & re-run", color = ArenaTextPrimary) },
            text = {
                OutlinedTextField(value = edited, onValueChange = { edited = it }, minLines = 3, maxLines = 8, modifier = Modifier.fillMaxWidth())
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.editAndResendPrompt(target, edited)
                        editingMessage = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = ArenaAccent, contentColor = ArenaOnAccent)
                ) { Text("Update & send") }
            },
            dismissButton = { TextButton(onClick = { editingMessage = null }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun ChatMessageItem(
    message: MessageEntity,
    isOnline: Boolean,
    onCopy: () -> Unit,
    onSpeak: () -> Unit,
    onSpeechify: () -> Unit,
    onShare: () -> Unit,
    onEdit: () -> Unit,
    onBranch: () -> Unit,
    onInspectContext: () -> Unit,
    onSendQueued: () -> Unit,
    onNotify: (String) -> Unit
) {
    val isUser = message.role == "user"
    val isSystem = message.role == "system"

    if (isSystem) {
        Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Text(
                text = message.content,
                style = MaterialTheme.typography.labelSmall,
                color = ArenaTextTertiary,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(ArenaSecondarySurface)
                    .padding(horizontal = 10.dp, vertical = 4.dp)
            )
        }
        return
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = if (isUser) Alignment.End else Alignment.Start
    ) {
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = when {
                message.status == "ERROR" -> ArenaErrorContainer.copy(alpha = 0.7f)
                isUser -> ArenaSecondarySurface
                else -> ArenaPrimarySurface
            },
            border = BorderStroke(
                1.dp,
                when {
                    message.status == "ERROR" -> ArenaError.copy(alpha = 0.5f)
                    message.status == "QUEUED" -> ArenaWarning.copy(alpha = 0.5f)
                    isUser -> ArenaBorder
                    else -> ArenaBorder.copy(alpha = 0.8f)
                }
            ),
            modifier = Modifier.widthIn(max = 560.dp)
        ) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (isUser) "YOU" else message.modelId.ifBlank { message.providerName.ifBlank { "ASSISTANT" } },
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isUser) ArenaTextSecondary else ArenaAccent
                    )
                    if (message.status == "QUEUED") {
                        StatusPill("Queued offline", ArenaWarning, ArenaWarningContainer)
                    } else if (message.status == "STREAMING") {
                        StatusPill("Streaming…", ArenaInfo, ArenaInfoContainer)
                    } else if (message.latencyMs > 0L) {
                        Text(
                            "${message.inputTokens + message.outputTokens} tok • ${message.latencyMs}ms",
                            style = MaterialTheme.typography.labelSmall,
                            color = ArenaTextTertiary
                        )
                    }
                }

                if (message.attachmentsSummary.isNotBlank()) {
                    Text(
                        "Attached: ${message.attachmentsSummary}",
                        style = MaterialTheme.typography.labelSmall,
                        color = ArenaSuccess
                    )
                }

                if (isUser) {
                    Text(message.content, style = MaterialTheme.typography.bodyLarge, color = ArenaTextPrimary)
                } else {
                    MarkdownBlockView(
                        text = message.content.ifBlank { if (message.status == "STREAMING") "…" else "" },
                        onNotify = onNotify
                    )
                }

                // Actions row (full 48.dp touch targets on IconButtons)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onCopy) {
                        Icon(Icons.Outlined.ContentCopy, contentDescription = "Copy", tint = ArenaTextSecondary, modifier = Modifier.size(16.dp))
                    }
                    if (isUser) {
                        IconButton(onClick = onEdit) {
                            Icon(Icons.Outlined.Edit, contentDescription = "Edit prompt", tint = ArenaTextSecondary, modifier = Modifier.size(16.dp))
                        }
                        if (message.status == "QUEUED" && isOnline) {
                            TextButton(onClick = onSendQueued) {
                                Text("Send now", color = ArenaWarning, style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    } else {
                        IconButton(onClick = onSpeak) {
                            Icon(Icons.Outlined.VolumeUp, contentDescription = "Read aloud", tint = ArenaTextSecondary, modifier = Modifier.size(16.dp))
                        }
                        IconButton(onClick = onSpeechify) {
                            Icon(Icons.Outlined.RecordVoiceOver, contentDescription = "Share to Speechify", tint = ArenaAccent, modifier = Modifier.size(16.dp))
                        }
                        IconButton(onClick = onBranch) {
                            Icon(Icons.Outlined.CallSplit, contentDescription = "Branch conversation", tint = ArenaTextSecondary, modifier = Modifier.size(16.dp))
                        }
                        if (message.contextSnapshotJson.isNotBlank()) {
                            IconButton(onClick = onInspectContext) {
                                Icon(Icons.Outlined.Visibility, contentDescription = "Inspect context", tint = ArenaTextSecondary, modifier = Modifier.size(16.dp))
                            }
                        }
                        IconButton(onClick = onShare) {
                            Icon(Icons.Outlined.Share, contentDescription = "Share", tint = ArenaTextSecondary, modifier = Modifier.size(16.dp))
                        }
                    }
                }
            }
        }
    }
}
