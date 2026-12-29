package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.CallSplit
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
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
import com.example.data.local.ConversationEntity
import com.example.data.local.MessageEntity
import com.example.domain.ChatExportBundle
import com.example.domain.ConversationTaxonomy
import com.example.domain.DictationState
import com.example.domain.SystemPersonaPresets
import com.example.domain.VoiceDictationManager
import com.example.ui.ArenaViewModel
import com.example.ui.components.*
import com.example.ui.navigation.ArenaDestination
import com.example.ui.theme.*
import kotlinx.coroutines.launch

internal sealed class ChatFeedEntry {
    abstract val stableKey: String

    data class Single(val message: MessageEntity) : ChatFeedEntry() {
        override val stableKey: String get() = message.id
    }

    data class ArenaGroup(val groupId: String, val contenders: List<MessageEntity>) : ChatFeedEntry() {
        override val stableKey: String get() = groupId
    }
}

internal fun buildChatFeedEntries(messages: List<MessageEntity>, searchQuery: String): List<ChatFeedEntry> {
    val q = searchQuery.trim().lowercase()
    val grouped = mutableListOf<ChatFeedEntry>()
    val seenGroups = mutableSetOf<String>()

    for (msg in messages) {
        val gid = msg.arenaGroupId
        if (gid == null) {
            if (q.isEmpty() || msg.content.lowercase().contains(q) || msg.modelId.lowercase().contains(q)) {
                grouped.add(ChatFeedEntry.Single(msg))
            }
        } else if (seenGroups.add(gid)) {
            val siblings = messages.filter { it.arenaGroupId == gid }
                .sortedBy { it.arenaSlotIndex }
            val matches = q.isEmpty() || siblings.any {
                it.content.lowercase().contains(q) || it.modelId.lowercase().contains(q)
            }
            if (matches && siblings.isNotEmpty()) {
                grouped.add(ChatFeedEntry.ArenaGroup(gid, siblings))
            }
        }
    }
    return grouped
}

@Composable
fun ChatScreen(
    viewModel: ArenaViewModel,
    onVoiceInputRequest: (onPartial: (String) -> Unit, onFinal: (String) -> Unit) -> Unit,
    onVoiceFallbackDialog: (onFinal: (String) -> Unit) -> Unit,
    onImportDocumentRequest: () -> Unit,
    onExportChatRequest: (ChatExportBundle) -> Unit = {},
    onOpenTtsSettings: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val preferences by viewModel.preferences.collectAsStateWithLifecycle()
    val isOnline by viewModel.isOnline.collectAsStateWithLifecycle()
    val conversations by viewModel.conversations.collectAsStateWithLifecycle()
    val conversationStats by viewModel.conversationStats.collectAsStateWithLifecycle()
    val messages by viewModel.activeMessages.collectAsStateWithLifecycle()
    val providers by viewModel.providers.collectAsStateWithLifecycle()
    val projects by viewModel.projects.collectAsStateWithLifecycle()
    val documents by viewModel.documents.collectAsStateWithLifecycle()
    val pendingMemories by viewModel.pendingMemories.collectAsStateWithLifecycle()
    val isSpeaking by viewModel.isSpeaking.collectAsStateWithLifecycle()
    val dictationState by viewModel.dictationState.collectAsStateWithLifecycle()
    val speechEngines by viewModel.speechEngines.collectAsStateWithLifecycle()

    val currentConvo = conversations.firstOrNull { it.id == uiState.selectedConversationId }
    val activeProvider = providers.firstOrNull { it.id == currentConvo?.providerId }
        ?: providers.firstOrNull { it.isActive }
        ?: providers.firstOrNull()
    val currentProject = projects.firstOrNull { it.id == currentConvo?.projectId }

    var inputText by remember { mutableStateOf("") }
    var preDictationInput by remember { mutableStateOf("") }
    var showSpeechEngineDialog by remember { mutableStateOf(false) }
    var showInChatSearch by remember { mutableStateOf(false) }
    var showConversationsDialog by remember { mutableStateOf(false) }
    var showModelDialog by remember { mutableStateOf(false) }
    var showArenaContendersDialog by remember { mutableStateOf(false) }
    var showInspectorDialog by remember { mutableStateOf(false) }
    var showAttachDialog by remember { mutableStateOf(false) }
    var showRenameDialog by remember { mutableStateOf(false) }
    var showProjectAssignDialog by remember { mutableStateOf(false) }
    var showExportDialog by remember { mutableStateOf(false) }
    var showChatMenu by remember { mutableStateOf(false) }
    var labelingConversation by remember { mutableStateOf<ConversationEntity?>(null) }
    var editingMessage by remember { mutableStateOf<MessageEntity?>(null) }
    var showLiveVoiceDialog by remember { mutableStateOf(false) }
    var inspectOverrideJson by remember { mutableStateOf<String?>(null) }

    val feedEntries = remember(messages, uiState.inChatSearchQuery) {
        buildChatFeedEntries(messages, uiState.inChatSearchQuery)
    }

    val listState = rememberLazyListState()
    val isAtBottom by remember(feedEntries.size) {
        derivedStateOf {
            if (feedEntries.isEmpty()) true
            else {
                val lastVisible = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
                lastVisible >= feedEntries.lastIndex - 1
            }
        }
    }

    LaunchedEffect(feedEntries.size, messages.lastOrNull()?.content?.length) {
        if (feedEntries.isNotEmpty() && isAtBottom && uiState.inChatSearchQuery.isBlank()) {
            listState.scrollToItem(feedEntries.lastIndex)
        }
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(ArenaBackground)
    ) {
        val showHistorySidebar = maxWidth >= 840.dp

        Row(modifier = Modifier.fillMaxSize()) {
            if (showHistorySidebar) {
                ChatHistorySidebar(
                    conversations = conversations,
                    projects = projects,
                    conversationStats = conversationStats,
                    selectedConversationId = currentConvo?.id,
                    onSelectConversation = viewModel::openConversation,
                    onNewConversation = { viewModel.createNewConversation() },
                    onTogglePin = viewModel::togglePinConversation,
                    onEditLabels = { labelingConversation = it },
                    modifier = Modifier.width(268.dp)
                )
            }

            Column(modifier = Modifier.weight(1f).fillMaxHeight()) {
                // Workspace Header Strip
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
                                if (!showHistorySidebar) {
                                    IconButton(
                                        onClick = { showConversationsDialog = true },
                                        modifier = Modifier.testTag("chat_history_btn")
                                    ) {
                                        Icon(Icons.Outlined.Forum, contentDescription = "Message history", tint = ArenaAccent)
                                    }
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        if (currentConvo?.colorLabelHex?.isNotBlank() == true) {
                                            Box(
                                                modifier = Modifier
                                                    .size(9.dp)
                                                    .clip(androidx.compose.foundation.shape.CircleShape)
                                                    .background(parseSafeColor(currentConvo.colorLabelHex))
                                            )
                                        }
                                        Text(
                                            text = currentConvo?.title ?: "Arena Studio Chat",
                                            style = MaterialTheme.typography.titleSmall,
                                            color = ArenaTextPrimary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Text(
                                        text = buildString {
                                            if (uiState.isArenaMode) {
                                                append("Arena (${uiState.arenaContenders.size} models)")
                                            } else {
                                                append(currentConvo?.modelId ?: activeProvider?.modelId ?: "No model")
                                            }
                                            if (currentProject != null) append(" • ${currentProject.name}")
                                            if (currentConvo?.isPrivate == true) append(" • PRIVATE")
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = when {
                                            currentConvo?.isPrivate == true -> ArenaPurple
                                            uiState.isArenaMode -> ArenaAccent
                                            else -> ArenaTextSecondary
                                        },
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    val parentConvo = remember(conversations, currentConvo?.parentConversationId) {
                                        conversations.firstOrNull { it.id == currentConvo?.parentConversationId }
                                    }
                                    if (parentConvo != null) {
                                        Surface(
                                            shape = RoundedCornerShape(6.dp),
                                            color = ArenaAccentContainer.copy(alpha = 0.5f),
                                            border = BorderStroke(1.dp, ArenaAccent.copy(alpha = 0.35f)),
                                            onClick = { viewModel.openConversation(parentConvo.id) },
                                            modifier = Modifier.padding(top = 2.dp).testTag("chat_parent_branch_chip")
                                        ) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                            ) {
                                                Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = null, modifier = Modifier.size(11.dp), tint = ArenaAccent)
                                                Text("Branch of: ${parentConvo.title.take(18)}", style = MaterialTheme.typography.labelSmall, color = ArenaAccent)
                                            }
                                        }
                                    }
                                }
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                IconButton(
                                    onClick = { showLiveVoiceDialog = true },
                                    modifier = Modifier.testTag("chat_live_voice_mode_btn")
                                ) {
                                    Icon(Icons.Rounded.GraphicEq, contentDescription = "Live Voice Mode", tint = ArenaAccent)
                                }
                                if (isSpeaking) {
                                    IconButton(onClick = viewModel::stopSpeaking) {
                                        Icon(Icons.Rounded.StopCircle, contentDescription = "Stop reading", tint = ArenaWarning)
                                    }
                                }
                                IconButton(
                                    onClick = onOpenTtsSettings,
                                    modifier = Modifier.testTag("chat_tts_settings_btn")
                                ) {
                                    Icon(Icons.Rounded.RecordVoiceOver, contentDescription = "TTS voice & speed settings", tint = ArenaInfo)
                                }
                                IconButton(
                                    onClick = {
                                        showInChatSearch = !showInChatSearch
                                        if (!showInChatSearch) viewModel.updateInChatSearch("")
                                    },
                                    modifier = Modifier.testTag("in_chat_search_toggle")
                                ) {
                                    Icon(
                                        Icons.Outlined.Search,
                                        contentDescription = "Search conversation messages",
                                        tint = if (showInChatSearch) ArenaAccent else ArenaTextSecondary
                                    )
                                }
                                if (currentConvo != null && messages.isNotEmpty()) {
                                    IconButton(
                                        onClick = { showExportDialog = true },
                                        modifier = Modifier.testTag("chat_export_btn")
                                    ) {
                                        Icon(
                                            Icons.Outlined.FileDownload,
                                            contentDescription = "Export chat history",
                                            tint = ArenaTextSecondary
                                        )
                                    }
                                }
                                IconButton(
                                    onClick = { viewModel.createNewConversation() },
                                    modifier = Modifier.testTag("chat_new_btn")
                                ) {
                                    Icon(Icons.Outlined.AddComment, contentDescription = "New chat", tint = ArenaTextPrimary)
                                }
                                Box {
                                    IconButton(onClick = { showChatMenu = true }) {
                                        Icon(Icons.Rounded.MoreVert, contentDescription = "Chat options", tint = ArenaTextSecondary)
                                    }
                                    DropdownMenu(expanded = showChatMenu, onDismissRequest = { showChatMenu = false }) {
                                        DropdownMenuItem(
                                            text = { Text(if (uiState.isArenaMode) "Switch to Single Model" else "Enable Multi-Model Arena") },
                                            leadingIcon = { Icon(Icons.Rounded.AutoAwesome, null) },
                                            onClick = { showChatMenu = false; viewModel.toggleArenaMode() }
                                        )
                                        DropdownMenuItem(
                                            text = { Text("Configure Arena Contenders") },
                                            leadingIcon = { Icon(Icons.Rounded.ViewColumn, null) },
                                            onClick = { showChatMenu = false; showArenaContendersDialog = true }
                                        )
                                        DropdownMenuItem(
                                            text = { Text("Single Provider & Model") },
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
                                                text = { Text("Tags & Color Label") },
                                                leadingIcon = { Icon(Icons.Outlined.Label, null) },
                                                onClick = {
                                                    showChatMenu = false
                                                    labelingConversation = currentConvo
                                                }
                                            )
                                            DropdownMenuItem(
                                                text = { Text("Export Chat & Summaries") },
                                                leadingIcon = { Icon(Icons.Outlined.FileDownload, null) },
                                                onClick = {
                                                    showChatMenu = false
                                                    showExportDialog = true
                                                }
                                            )
                                            DropdownMenuItem(
                                                text = { Text("Open Free Arena.ai Hub") },
                                                leadingIcon = { Icon(Icons.Rounded.Public, null) },
                                                onClick = {
                                                    showChatMenu = false
                                                    viewModel.navigateTo(ArenaDestination.ARENA_WEB)
                                                }
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        // Quick indicator + Arena Mode strip
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            FilterChip(
                                selected = uiState.isArenaMode,
                                onClick = { viewModel.toggleArenaMode() },
                                label = {
                                    Text(
                                        text = if (uiState.isArenaMode) "Arena (${uiState.arenaContenders.size})" else "Arena Mode",
                                        style = MaterialTheme.typography.labelSmall
                                    )
                                },
                                leadingIcon = {
                                    Icon(
                                        Icons.Rounded.ViewColumn,
                                        contentDescription = null,
                                        modifier = Modifier.size(15.dp)
                                    )
                                },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = ArenaAccentContainer,
                                    selectedLabelColor = ArenaAccent,
                                    selectedLeadingIconColor = ArenaAccent
                                ),
                                modifier = Modifier.testTag("arena_mode_toggle")
                            )
                            if (uiState.isArenaMode) {
                                AssistChip(
                                    onClick = { showArenaContendersDialog = true },
                                    label = {
                                        Text(
                                            text = uiState.arenaContenders.joinToString(" vs ") { it.modelId.take(18) },
                                            style = MaterialTheme.typography.labelSmall,
                                            maxLines = 1
                                        )
                                    },
                                    leadingIcon = { Icon(Icons.Outlined.Tune, null, modifier = Modifier.size(14.dp)) },
                                    modifier = Modifier.testTag("arena_models_btn")
                                )
                            } else {
                                AssistChip(
                                    onClick = { showModelDialog = true },
                                    label = { Text(activeProvider?.name ?: "Provider", style = MaterialTheme.typography.labelSmall) },
                                    leadingIcon = { Icon(Icons.Outlined.Memory, null, modifier = Modifier.size(14.dp)) }
                                )
                            }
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
                            if (currentConvo?.categoryLabel?.isNotBlank() == true) {
                                val catTint = if (currentConvo.colorLabelHex.isNotBlank()) parseSafeColor(currentConvo.colorLabelHex) else ArenaAccent
                                StatusPill(currentConvo.categoryLabel, catTint, catTint.copy(alpha = 0.16f), Icons.Outlined.Label)
                            }
                            val customPersonas = remember(preferences.customPersonaPresetsJson) {
                                SystemPersonaPresets.parseCustomPresets(preferences.customPersonaPresetsJson)
                            }
                            val activePersonaPair = remember(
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
                            if (activePersonaPair.first.isNotBlank()) {
                                AssistChip(
                                    onClick = { viewModel.navigateTo(ArenaDestination.ROUTING) },
                                    label = { Text(activePersonaPair.first, style = MaterialTheme.typography.labelSmall) },
                                    leadingIcon = { Icon(Icons.Outlined.RecordVoiceOver, null, modifier = Modifier.size(14.dp)) },
                                    modifier = Modifier.testTag("chat_active_persona_chip")
                                )
                            }
                            if (currentConvo?.isPrivate == true) {
                                StatusPill("Private isolated", ArenaPurple, ArenaPurpleContainer, Icons.Outlined.VisibilityOff)
                            }
                            if (!isOnline) {
                                StatusPill("Offline queue", ArenaWarning, ArenaWarningContainer, Icons.Rounded.WifiOff)
                            }
                        }

                        AnimatedVisibility(visible = showInChatSearch) {
                            OutlinedTextField(
                                value = uiState.inChatSearchQuery,
                                onValueChange = viewModel::updateInChatSearch,
                                placeholder = { Text("Search messages in this chat…") },
                                leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null, modifier = Modifier.size(16.dp)) },
                                trailingIcon = {
                                    if (uiState.inChatSearchQuery.isNotEmpty()) {
                                        IconButton(onClick = { viewModel.updateInChatSearch("") }) {
                                            Icon(Icons.Outlined.Close, contentDescription = "Clear message search")
                                        }
                                    }
                                },
                                singleLine = true,
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 6.dp)
                                    .testTag("in_chat_search_input")
                            )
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

                // Message History Feed
                Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    if (feedEntries.isEmpty()) {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            if (uiState.inChatSearchQuery.isNotBlank()) {
                                EmptyStatePanel(
                                    icon = Icons.Outlined.SearchOff,
                                    title = "No matching messages",
                                    description = "No messages in this conversation matched \"${uiState.inChatSearchQuery}\".",
                                    actionLabel = "Clear search",
                                    onAction = { viewModel.updateInChatSearch("") }
                                )
                            } else {
                                EmptyStatePanel(
                                    icon = if (uiState.isArenaMode) Icons.Rounded.ViewColumn else Icons.Outlined.ChatBubbleOutline,
                                    title = if (uiState.isArenaMode) "Multi-Model Arena Ready" else "Arena Studio Workspace",
                                    description = if (uiState.isArenaMode) {
                                        "Send one prompt to stream responses from ${uiState.arenaContenders.size} models concurrently with Markdown rendering and side-by-side winner voting."
                                    } else {
                                        "Chat with Gemini via Firebase AI Logic or your configured providers. Toggle Arena Mode above to compare models side-by-side."
                                    },
                                    actionLabel = if (uiState.isArenaMode) "Pick contenders" else "Try Multi-Model Arena",
                                    onAction = {
                                        if (uiState.isArenaMode) showArenaContendersDialog = true
                                        else viewModel.toggleArenaMode(true)
                                    }
                                )
                            }
                        }
                    } else {
                        LazyColumn(
                            state = listState,
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(14.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            items(feedEntries, key = { it.stableKey }) { entry ->
                                when (entry) {
                                    is ChatFeedEntry.Single -> {
                                        val msg = entry.message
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
                                            onForkAlternate = { viewModel.forkConversationWithAlternateAssistant(msg) },
                                            onInspectContext = {
                                                inspectOverrideJson = msg.contextSnapshotJson
                                                showInspectorDialog = true
                                            },
                                            onSendQueued = { viewModel.sendQueuedMessageNow(msg) },
                                            onNotify = viewModel::postMessage
                                        )
                                    }
                                    is ChatFeedEntry.ArenaGroup -> {
                                        ArenaBattleGroupView(
                                            contenders = entry.contenders,
                                            onVoteWinner = viewModel::voteArenaWinner,
                                            onCopy = { msg ->
                                                copyToClipboard(context, "Arena Response", msg.content)
                                                viewModel.postMessage("Copied ${msg.modelId} response")
                                            },
                                            onSpeak = { msg -> viewModel.speakText(msg.content, msg.modelId.ifBlank { "Arena" }) },
                                            onSpeechify = { msg -> viewModel.shareToSpeechify(msg.content, currentConvo?.title ?: "Arena Studio") },
                                            onShare = { msg -> viewModel.shareText(msg.content, currentConvo?.title ?: "Arena Studio") },
                                            onBranch = { msg -> viewModel.branchConversation(msg) },
                                            onInspectContext = { msg ->
                                                inspectOverrideJson = msg.contextSnapshotJson
                                                showInspectorDialog = true
                                            },
                                            onNotify = viewModel::postMessage
                                        )
                                    }
                                }
                            }
                        }

                        if (!isAtBottom) {
                            SmallFloatingActionButton(
                                onClick = {
                                    scope.launch {
                                        if (feedEntries.isNotEmpty()) {
                                            listState.animateScrollToItem(feedEntries.lastIndex)
                                        }
                                    }
                                },
                                containerColor = ArenaElevatedSurface,
                                contentColor = ArenaAccent,
                                modifier = Modifier
                                    .align(Alignment.BottomEnd)
                                    .padding(14.dp)
                                    .testTag("jump_to_latest_btn")
                            ) {
                                Icon(Icons.Rounded.ArrowDownward, contentDescription = "Jump to latest message")
                            }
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

                // Live Whisper / Speech Dictation Strip
                AnimatedVisibility(visible = dictationState !is DictationState.Idle) {
                    when (val ds = dictationState) {
                        is DictationState.Listening -> {
                            Surface(
                                color = if (ds.isWhisper) ArenaAccentContainer else ArenaSecondarySurface,
                                border = BorderStroke(1.dp, if (ds.isWhisper) ArenaAccent else ArenaBorder),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("dictation_listening_strip")
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        Icons.Rounded.GraphicEq,
                                        contentDescription = null,
                                        tint = ArenaAccent,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Text(
                                                text = if (ds.isWhisper) "Whisper Listening" else "Listening",
                                                style = MaterialTheme.typography.labelMedium,
                                                color = ArenaAccent
                                            )
                                            Text(
                                                text = ds.engineLabel,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = ArenaTextSecondary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        LinearProgressIndicator(
                                            progress = { (ds.rmsDb / 10f).coerceIn(0.08f, 1f) },
                                            color = ArenaAccent,
                                            trackColor = ArenaBackground,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(4.dp)
                                                .clip(RoundedCornerShape(2.dp))
                                        )
                                    }
                                    TextButton(
                                        onClick = { viewModel.stopVoiceDictation() },
                                        modifier = Modifier.testTag("dictation_stop_btn")
                                    ) {
                                        Text("Done", color = ArenaSuccess)
                                    }
                                    IconButton(
                                        onClick = {
                                            viewModel.cancelVoiceDictation()
                                            inputText = preDictationInput
                                        },
                                        modifier = Modifier.testTag("dictation_cancel_btn")
                                    ) {
                                        Icon(Icons.Outlined.Close, contentDescription = "Cancel dictation", tint = ArenaTextSecondary)
                                    }
                                }
                            }
                        }
                        is DictationState.Processing -> {
                            Surface(
                                color = ArenaSecondarySurface,
                                border = BorderStroke(1.dp, ArenaBorder),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = ArenaAccent)
                                    Text(
                                        "Transcribing with ${ds.engineLabel}…",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = ArenaTextPrimary,
                                        modifier = Modifier.weight(1f)
                                    )
                                    IconButton(onClick = { viewModel.cancelVoiceDictation() }) {
                                        Icon(Icons.Outlined.Close, contentDescription = "Cancel transcription", tint = ArenaTextSecondary)
                                    }
                                }
                            }
                        }
                        is DictationState.Error -> {
                            Surface(
                                color = ArenaErrorContainer,
                                border = BorderStroke(1.dp, ArenaError.copy(alpha = 0.5f)),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("dictation_error_strip")
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        ds.message,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = ArenaError,
                                        modifier = Modifier.weight(1f)
                                    )
                                    if (ds.canFallbackToIntent) {
                                        TextButton(
                                            onClick = {
                                                viewModel.clearDictationError()
                                                onVoiceFallbackDialog { spoken ->
                                                    inputText = VoiceDictationManager.mergeDictatedText(inputText, spoken)
                                                }
                                            },
                                            modifier = Modifier.testTag("dictation_dialog_fallback_btn")
                                        ) {
                                            Text("Use App", color = ArenaAccent)
                                        }
                                    }
                                    IconButton(onClick = { viewModel.clearDictationError() }) {
                                        Icon(Icons.Outlined.Close, contentDescription = "Dismiss error", tint = ArenaError)
                                    }
                                }
                            }
                        }
                        DictationState.Idle -> Unit
                    }
                }

                // Composer Bar
                val isListening = dictationState is DictationState.Listening
                val isProcessingSpeech = dictationState is DictationState.Processing
                Surface(
                    color = ArenaPrimarySurface,
                    border = BorderStroke(1.dp, ArenaBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            TextButton(
                                onClick = {
                                    viewModel.refreshSpeechEngines()
                                    showSpeechEngineDialog = true
                                },
                                modifier = Modifier.testTag("chat_speech_engine_btn")
                            ) {
                                Icon(
                                    Icons.Outlined.RecordVoiceOver,
                                    contentDescription = null,
                                    tint = if (uiState.whisperInstalled) ArenaSuccess else ArenaTextSecondary,
                                    modifier = Modifier.size(14.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = if (uiState.whisperInstalled) {
                                        "Dictation: ${uiState.activeSpeechEngineLabel}"
                                    } else {
                                        "Dictation: ${uiState.activeSpeechEngineLabel} (tap to pick)"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (uiState.whisperInstalled) ArenaSuccess else ArenaTextSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (uiState.whisperInstalled && preferences.preferOfflineSpeech) {
                                Text(
                                    "Offline",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = ArenaAccent
                                )
                            }
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 6.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.Bottom
                        ) {
                            IconButton(onClick = { showAttachDialog = true }, modifier = Modifier.testTag("chat_attach_btn")) {
                                Icon(Icons.Outlined.AttachFile, contentDescription = "Attach document", tint = ArenaTextSecondary)
                            }
                            IconButton(
                                onClick = {
                                    when {
                                        isListening -> viewModel.stopVoiceDictation()
                                        isProcessingSpeech -> viewModel.cancelVoiceDictation()
                                        else -> {
                                            preDictationInput = inputText
                                            viewModel.clearDictationError()
                                            onVoiceInputRequest(
                                                { partial ->
                                                    inputText = VoiceDictationManager.mergeDictatedText(preDictationInput, partial)
                                                },
                                                { spoken ->
                                                    inputText = VoiceDictationManager.mergeDictatedText(preDictationInput, spoken)
                                                    preDictationInput = inputText
                                                }
                                            )
                                        }
                                    }
                                },
                                modifier = Modifier.testTag("chat_voice_btn")
                            ) {
                                Icon(
                                    imageVector = if (isListening) Icons.Rounded.StopCircle else Icons.Outlined.Mic,
                                    contentDescription = if (isListening) "Stop voice dictation" else "Start voice dictation",
                                    tint = when {
                                        isListening -> ArenaError
                                        uiState.whisperInstalled -> ArenaAccent
                                        else -> ArenaTextSecondary
                                    }
                                )
                            }
                            OutlinedTextField(
                                value = inputText,
                                onValueChange = { inputText = it },
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(max = 128.dp)
                                    .testTag("chat_message_input"),
                                placeholder = {
                                    Text(
                                        when {
                                            isListening -> "Listening… speak now"
                                            !isOnline -> "Draft or queue offline…"
                                            uiState.isArenaMode -> "Ask ${uiState.arenaContenders.size} Arena models…"
                                            else -> "Ask anything…"
                                        }
                                    )
                                },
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
                                            if (isListening) viewModel.cancelVoiceDictation()
                                            val text = inputText
                                            inputText = ""
                                            preDictationInput = ""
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
            }
        }
    }

    if (showSpeechEngineDialog) {
        AlertDialog(
            onDismissRequest = { showSpeechEngineDialog = false },
            containerColor = ArenaPrimarySurface,
            title = { Text("Voice Dictation Engine", color = ArenaTextPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        if (uiState.whisperInstalled) {
                            "Whisper is installed on this phone and prioritized automatically in Auto mode."
                        } else {
                            "Select an installed speech recognition app. If you have Whisper installed, tap Rescan."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = ArenaTextSecondary
                    )
                    Surface(
                        color = if (preferences.preferredSpeechEngineKey.isBlank()) ArenaAccentContainer else ArenaSecondarySurface,
                        shape = RoundedCornerShape(8.dp),
                        onClick = {
                            viewModel.setPreferredSpeechEngine("")
                            showSpeechEngineDialog = false
                        },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Auto (Prefer Whisper)", style = MaterialTheme.typography.bodyMedium, color = ArenaTextPrimary)
                                Text("Uses Whisper RecognitionService or Activity when installed", style = MaterialTheme.typography.labelSmall, color = ArenaTextSecondary)
                            }
                            if (preferences.preferredSpeechEngineKey.isBlank()) {
                                Icon(Icons.Rounded.Check, contentDescription = "Selected", tint = ArenaAccent)
                            }
                        }
                    }
                    speechEngines.forEach { engine ->
                        val selected = preferences.preferredSpeechEngineKey == engine.key
                        Surface(
                            color = if (selected) ArenaAccentContainer else ArenaSecondarySurface,
                            shape = RoundedCornerShape(8.dp),
                            onClick = {
                                viewModel.setPreferredSpeechEngine(engine.key)
                                showSpeechEngineDialog = false
                            },
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        if (engine.isWhisper) "${engine.label} (Whisper)" else engine.label,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = ArenaTextPrimary
                                    )
                                    Text(
                                        "${engine.packageName} • ${if (engine.kind == com.example.domain.SpeechEngineKind.RECOGNITION_SERVICE) "Inline service" else "App dialog"}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = ArenaTextSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                if (selected) {
                                    Icon(Icons.Rounded.Check, contentDescription = "Selected", tint = ArenaAccent)
                                }
                            }
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Prefer offline speech", style = MaterialTheme.typography.bodySmall, color = ArenaTextPrimary)
                        Switch(
                            checked = preferences.preferOfflineSpeech,
                            onCheckedChange = viewModel::setPreferOfflineSpeech
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { viewModel.refreshSpeechEngines() }) { Text("Rescan", color = ArenaInfo) }
            },
            dismissButton = {
                TextButton(onClick = { showSpeechEngineDialog = false }) { Text("Close") }
            }
        )
    }

    if (showConversationsDialog) {
        ConversationListDialog(
            conversations = conversations,
            projects = projects,
            conversationStats = conversationStats,
            selectedConversationId = currentConvo?.id,
            onSelect = viewModel::openConversation,
            onNewChat = { viewModel.createNewConversation() },
            onDelete = viewModel::deleteConversation,
            onTogglePin = viewModel::togglePinConversation,
            onToggleArchive = viewModel::toggleArchiveConversation,
            onMergeIntoCurrent = { sourceId ->
                currentConvo?.id?.let { viewModel.mergeConversations(it, sourceId) }
            },
            onEditLabels = { labelingConversation = it },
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

    if (showArenaContendersDialog) {
        ArenaContendersDialog(
            providers = providers,
            selectedContenders = uiState.arenaContenders,
            onToggleContender = viewModel::toggleArenaContender,
            onDismiss = { showArenaContendersDialog = false }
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
        var forkMode by remember(target.id) { mutableStateOf(true) }
        AlertDialog(
            onDismissRequest = { editingMessage = null },
            containerColor = ArenaPrimarySurface,
            title = { Text(if (forkMode) "Fork prompt into new branch" else "Edit prompt & overwrite", color = ArenaTextPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        if (forkMode) "Creates a new branched conversation preserving the original thread intact."
                        else "Replaces this message and truncates all subsequent messages in this thread.",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (forkMode) ArenaAccent else ArenaWarning
                    )
                    OutlinedTextField(
                        value = edited,
                        onValueChange = { edited = it },
                        minLines = 3,
                        maxLines = 8,
                        modifier = Modifier.fillMaxWidth().testTag("edit_message_input")
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Branching Action:", style = MaterialTheme.typography.labelMedium, color = ArenaTextSecondary)
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            FilterChip(
                                selected = forkMode,
                                onClick = { forkMode = true },
                                label = { Text("Fork Branch") },
                                modifier = Modifier.testTag("edit_prompt_mode_fork")
                            )
                            FilterChip(
                                selected = !forkMode,
                                onClick = { forkMode = false },
                                label = { Text("Overwrite") },
                                modifier = Modifier.testTag("edit_prompt_mode_overwrite")
                            )
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (forkMode) {
                            viewModel.forkConversationWithEditedPrompt(target, edited)
                        } else {
                            viewModel.editAndResendPrompt(target, edited)
                        }
                        editingMessage = null
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (forkMode) ArenaAccent else ArenaWarning,
                        contentColor = ArenaOnAccent
                    ),
                    modifier = Modifier.testTag("edit_message_confirm_btn")
                ) { Text(if (forkMode) "Fork & Send" else "Update & Send") }
            },
            dismissButton = { TextButton(onClick = { editingMessage = null }) { Text("Cancel") } }
        )
    }

    if (showLiveVoiceDialog) {
        val ttsProgressVal by viewModel.ttsProgress.collectAsStateWithLifecycle()
        val ttsRateVal by viewModel.ttsRate.collectAsStateWithLifecycle()
        LiveVoiceChatDialog(
            dictationState = dictationState,
            isSpeaking = isSpeaking,
            isGenerating = uiState.isGenerating,
            ttsProgress = ttsProgressVal,
            ttsRate = ttsRateVal,
            latestAssistantMessage = messages.lastOrNull { it.role == "assistant" && it.isActive },
            activeModelLabel = activeProvider?.let { "${it.name} (${it.modelId})" } ?: "Arena Model",
            onStartListening = {
                onVoiceInputRequest({ /* partial */ }, { spoken ->
                    if (spoken.isNotBlank()) {
                        viewModel.sendUserMessage(spoken)
                    }
                })
            },
            onStopListening = { viewModel.cancelVoiceDictation() },
            onStopSpeaking = { viewModel.stopSpeaking() },
            onCycleRate = { viewModel.cycleSpeechRate() },
            onDismiss = {
                showLiveVoiceDialog = false
                viewModel.cancelVoiceDictation()
                viewModel.stopSpeaking()
            }
        )
    }

    if (showExportDialog && currentConvo != null) {
        ChatExportDialog(
            conversationId = currentConvo.id,
            conversationTitle = currentConvo.title,
            messageCount = messages.count { it.isActive },
            totalThreadCount = conversations.size,
            onBuildBundle = viewModel::buildChatExportBundle,
            onSaveLocally = onExportChatRequest,
            onShare = { bundle ->
                viewModel.shareText(bundle.content, bundle.fileName)
            },
            onDismiss = { showExportDialog = false }
        )
    }

    labelingConversation?.let { target ->
        val existingTags = remember(conversations) { ConversationTaxonomy.collectAllTags(conversations) }
        val existingCategories = remember(conversations) { ConversationTaxonomy.collectCategories(conversations) }
        ConversationLabelDialog(
            conversation = target,
            existingTags = existingTags,
            existingCategories = existingCategories,
            onSave = { category, colorHex, tagsCsv ->
                viewModel.updateConversationOrganization(target.id, category, colorHex, tagsCsv)
            },
            onDismiss = { labelingConversation = null }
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
    onForkAlternate: () -> Unit = {},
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
            modifier = Modifier.widthIn(max = 580.dp)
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
                        text = message.content,
                        isStreaming = message.status == "STREAMING",
                        onNotify = onNotify
                    )
                }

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
                            Icon(Icons.AutoMirrored.Outlined.VolumeUp, contentDescription = "Read aloud", tint = ArenaTextSecondary, modifier = Modifier.size(16.dp))
                        }
                        IconButton(onClick = onSpeechify) {
                            Icon(Icons.Outlined.RecordVoiceOver, contentDescription = "Share to Speechify", tint = ArenaAccent, modifier = Modifier.size(16.dp))
                        }
                        IconButton(onClick = onBranch) {
                            Icon(Icons.AutoMirrored.Outlined.CallSplit, contentDescription = "Branch conversation", tint = ArenaTextSecondary, modifier = Modifier.size(16.dp))
                        }
                        IconButton(onClick = onForkAlternate) {
                            Icon(Icons.Outlined.AltRoute, contentDescription = "Fork alternate response", tint = ArenaAccent, modifier = Modifier.size(16.dp))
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
