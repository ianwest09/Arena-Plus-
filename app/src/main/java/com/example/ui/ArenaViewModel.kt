package com.example.ui

import android.app.ActivityManager
import android.app.Application
import android.content.Context
import android.net.Uri
import android.os.Build
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.ArenaStudioApp
import com.example.data.local.*
import com.example.data.preferences.StudioPreferences
import com.example.domain.ContextPackage
import com.example.network.ChatPayloadMessage
import com.example.network.StreamEvent
import com.example.ui.navigation.ArenaDestination
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import java.util.UUID

data class ArenaContender(
    val providerId: String,
    val providerName: String,
    val modelId: String
) {
    val key: String get() = "$providerId::$modelId"
}

data class DeviceHealth(
    val modelName: String,
    val androidVersion: String,
    val totalRamMb: Long,
    val availableRamMb: Long,
    val isLowRam: Boolean
)

data class ArenaUiState(
    val currentDestination: ArenaDestination = ArenaDestination.HOME,
    val selectedConversationId: String? = null,
    val selectedProjectId: String? = null,
    val attachedDocIds: Set<String> = emptySet(),
    val isGenerating: Boolean = false,
    val isArenaMode: Boolean = false,
    val arenaContenders: List<ArenaContender> = emptyList(),
    val inChatSearchQuery: String = "",
    val isResearching: Boolean = false,
    val isTestingProvider: Boolean = false,
    val providerTestMessage: String = "",
    val lastContextSnapshotJson: String = "",
    val lastContextSummary: String = "",
    val searchQuery: String = "",
    val searchResults: List<UniversalSearchResult> = emptyList(),
    val storageMetrics: StorageMetrics = StorageMetrics(0L, 0L, 0L, 0L),
    val deviceHealth: DeviceHealth = DeviceHealth("Android Device", "13", 0L, 0L, false),
    val statusMessage: String? = null,
    val speechifyInstalled: Boolean = false
)

class ArenaViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as ArenaStudioApp
    private val container = app.container
    val repo = container.repository
    val vault = container.vault
    val speechManager = container.speechManager
    val webResearch = container.webResearch

    private val _uiState = MutableStateFlow(ArenaUiState())
    val uiState: StateFlow<ArenaUiState> = _uiState.asStateFlow()

    val isOnline: StateFlow<Boolean> = container.connectivity.isOnline
    val preferences: StateFlow<StudioPreferences> = container.preferences.preferences
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), StudioPreferences())

    val providers = repo.providers.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val projects = repo.projects.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val conversations = repo.conversations.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val queuedMessages = repo.queuedMessages.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val memories = repo.memories.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val pendingMemories = repo.pendingMemories.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val documents = repo.documents.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val researchItems = repo.researchItems.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val agents = repo.agents.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val tasks = repo.tasks.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val decisions = repo.decisions.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val activities = repo.activities.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val promptTemplates = repo.promptTemplates.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val knowledgeEdges = repo.knowledgeEdges.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val localModelCatalog = repo.localModelCatalog.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val conversationStats: StateFlow<Map<String, ConversationStatsRow>> = repo.conversationStats
        .map { rows -> rows.associateBy { it.conversationId } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())

    val isSpeaking: StateFlow<Boolean> = speechManager.isSpeaking
    val speakingLabel: StateFlow<String> = speechManager.speakingLabel

    private val _activeMessages = MutableStateFlow<List<MessageEntity>>(emptyList())
    val activeMessages: StateFlow<List<MessageEntity>> = _activeMessages.asStateFlow()

    private var messageObserverJob: Job? = null
    private var streamJob: Job? = null

    init {
        viewModelScope.launch {
            repo.ensureDefaultsSeeded()
            refreshDiagnostics()
            val seededProviders = repo.db.providerDao().getAll()
            if (_uiState.value.arenaContenders.isEmpty()) {
                _uiState.update { it.copy(arenaContenders = buildDefaultArenaContenders(seededProviders)) }
            }
        }
    }

    private fun buildDefaultArenaContenders(allProviders: List<ProviderEntity>): List<ArenaContender> {
        val candidates = mutableListOf<ArenaContender>()
        val readyProviders = allProviders.filter {
            it.providerType == "FIREBASE_AI_LOGIC" || it.providerType == "LOCAL_NETWORK" || it.encryptedApiKey.isNotBlank()
        }
        val pool = if (readyProviders.isNotEmpty()) readyProviders else allProviders
        for (prov in pool) {
            val models = prov.availableModelsCsv.split(",")
                .map { it.trim() }
                .filter { it.isNotBlank() }
                .ifEmpty { listOf(prov.modelId) }
            for (model in models) {
                val item = ArenaContender(prov.id, prov.name, model)
                if (candidates.none { it.key == item.key }) {
                    candidates.add(item)
                }
                if (candidates.size >= 2) return candidates
            }
        }
        return candidates
    }

    fun toggleArenaMode(enabled: Boolean? = null) {
        viewModelScope.launch {
            val next = enabled ?: !_uiState.value.isArenaMode
            val currentContenders = _uiState.value.arenaContenders
            val updatedContenders = if (next && currentContenders.size < 2) {
                buildDefaultArenaContenders(repo.db.providerDao().getAll())
            } else currentContenders
            _uiState.update {
                it.copy(
                    isArenaMode = next,
                    arenaContenders = updatedContenders
                )
            }
            if (next) {
                postMessage("Arena Mode ON (${updatedContenders.size} models streaming side-by-side)")
            }
        }
    }

    fun toggleArenaContender(provider: ProviderEntity, modelId: String) {
        val cleanModel = modelId.trim().ifBlank { provider.modelId }
        val contender = ArenaContender(provider.id, provider.name, cleanModel)
        _uiState.update { state ->
            val existing = state.arenaContenders
            val already = existing.any { it.key == contender.key }
            val updated = when {
                already && existing.size <= 2 -> {
                    postMessage("Keep at least 2 models selected for Arena comparison")
                    existing
                }
                already -> existing.filterNot { it.key == contender.key }
                existing.size >= 3 -> {
                    postMessage("Maximum 3 concurrent Arena models supported")
                    existing
                }
                else -> existing + contender
            }
            state.copy(arenaContenders = updated)
        }
    }

    fun voteArenaWinner(winnerMessage: MessageEntity) {
        val groupId = winnerMessage.arenaGroupId ?: return
        viewModelScope.launch {
            val siblings = repo.db.messageDao().getForArenaGroup(groupId)
            val updated = siblings.map { msg ->
                if (msg.id == winnerMessage.id) {
                    msg.copy(arenaVote = "WINNER")
                } else {
                    msg.copy(arenaVote = "RUNNER_UP")
                }
            }
            repo.db.messageDao().upsertAll(updated)
            postMessage("Selected ${winnerMessage.modelId.ifBlank { winnerMessage.providerName }} as winner")
        }
    }

    fun updateInChatSearch(query: String) {
        _uiState.update { it.copy(inChatSearchQuery = query) }
    }

    fun navigateTo(destination: ArenaDestination) {
        _uiState.update { it.copy(currentDestination = destination) }
        if (destination == ArenaDestination.HOME || destination == ArenaDestination.SETTINGS) {
            refreshDiagnostics()
        }
    }

    fun clearStatusMessage() {
        _uiState.update { it.copy(statusMessage = null) }
    }

    fun postMessage(text: String) {
        _uiState.update { it.copy(statusMessage = text) }
    }

    fun refreshDiagnostics() {
        viewModelScope.launch {
            val metrics = repo.computeStorageMetrics()
            val health = readDeviceHealth(app)
            _uiState.update {
                it.copy(
                    storageMetrics = metrics,
                    deviceHealth = health,
                    speechifyInstalled = speechManager.isSpeechifyInstalled()
                )
            }
        }
    }

    private fun readDeviceHealth(context: Context): DeviceHealth {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val mi = ActivityManager.MemoryInfo()
        am.getMemoryInfo(mi)
        return DeviceHealth(
            modelName = "${Build.MANUFACTURER.replaceFirstChar { it.uppercase() }} ${Build.MODEL}",
            androidVersion = Build.VERSION.RELEASE ?: "13",
            totalRamMb = mi.totalMem / (1024L * 1024L),
            availableRamMb = mi.availMem / (1024L * 1024L),
            isLowRam = mi.lowMemory
        )
    }

    // ---- Universal Search ----
    fun updateUniversalSearch(query: String) {
        _uiState.update { it.copy(searchQuery = query) }
        viewModelScope.launch {
            val results = repo.universalSearch(query)
            _uiState.update { it.copy(searchResults = results) }
        }
    }

    // ---- Conversations & Chat ----
    fun openConversation(conversationId: String) {
        _uiState.update {
            it.copy(
                selectedConversationId = conversationId,
                currentDestination = ArenaDestination.CHAT,
                inChatSearchQuery = ""
            )
        }
        messageObserverJob?.cancel()
        messageObserverJob = viewModelScope.launch {
            repo.observeMessages(conversationId).collect { list ->
                _activeMessages.value = list
            }
        }
    }

    fun createNewConversation(
        title: String = "New conversation",
        projectId: String? = null,
        agentId: String? = null,
        isPrivate: Boolean? = null,
        initialPrompt: String? = null
    ) {
        viewModelScope.launch {
            val activeProv = repo.db.providerDao().getActive()
            val agent = agentId?.let { repo.db.agentDao().getById(it) }
            val resolvedProjectId = projectId ?: agent?.projectId
            val id = "conv_${UUID.randomUUID()}"
            val convo = ConversationEntity(
                id = id,
                title = title,
                projectId = resolvedProjectId,
                agentId = agentId,
                providerId = agent?.preferredProviderId ?: activeProv?.id,
                modelId = agent?.preferredModelId?.ifBlank { null } ?: activeProv?.modelId,
                isPrivate = isPrivate ?: preferences.value.defaultPrivateMode
            )
            repo.db.conversationDao().upsert(convo)
            repo.logActivity("CHAT", "Started conversation", title, resolvedProjectId)
            if (resolvedProjectId != null) {
                val proj = repo.db.projectDao().getById(resolvedProjectId)
                if (proj != null) {
                    repo.addEdge("PROJECT", proj.id, proj.name, "CONVERSATION", id, title, "contains")
                }
            }
            openConversation(id)
            if (!initialPrompt.isNullOrBlank()) {
                sendUserMessage(initialPrompt)
            }
        }
    }

    fun renameConversation(id: String, newTitle: String) {
        viewModelScope.launch {
            val convo = repo.db.conversationDao().getById(id) ?: return@launch
            repo.db.conversationDao().upsert(convo.copy(title = newTitle.trim().ifBlank { convo.title }, updatedAt = System.currentTimeMillis()))
        }
    }

    fun togglePinConversation(id: String) {
        viewModelScope.launch {
            val convo = repo.db.conversationDao().getById(id) ?: return@launch
            repo.db.conversationDao().upsert(convo.copy(isPinned = !convo.isPinned))
        }
    }

    fun toggleArchiveConversation(id: String) {
        viewModelScope.launch {
            val convo = repo.db.conversationDao().getById(id) ?: return@launch
            repo.db.conversationDao().upsert(convo.copy(isArchived = !convo.isArchived))
            postMessage(if (!convo.isArchived) "Conversation archived" else "Conversation unarchived")
        }
    }

    fun togglePrivateConversation(id: String) {
        viewModelScope.launch {
            val convo = repo.db.conversationDao().getById(id) ?: return@launch
            repo.db.conversationDao().upsert(convo.copy(isPrivate = !convo.isPrivate))
            postMessage(if (!convo.isPrivate) "Private Mode ON — memories isolated" else "Private Mode OFF")
        }
    }

    fun assignConversationProject(conversationId: String, projectId: String?) {
        viewModelScope.launch {
            val convo = repo.db.conversationDao().getById(conversationId) ?: return@launch
            repo.db.conversationDao().upsert(convo.copy(projectId = projectId, updatedAt = System.currentTimeMillis()))
            if (projectId != null) {
                repo.db.projectDao().getById(projectId)?.let { proj ->
                    repo.addEdge("PROJECT", proj.id, proj.name, "CONVERSATION", convo.id, convo.title, "linked_chat")
                }
            }
            postMessage("Conversation moved")
        }
    }

    fun updateConversationTags(conversationId: String, tagsCsv: String) {
        viewModelScope.launch {
            val convo = repo.db.conversationDao().getById(conversationId) ?: return@launch
            repo.db.conversationDao().upsert(convo.copy(tagsCsv = tagsCsv.trim()))
        }
    }

    fun updateConversationProviderModel(conversationId: String, providerId: String, modelId: String) {
        viewModelScope.launch {
            val convo = repo.db.conversationDao().getById(conversationId) ?: return@launch
            repo.db.conversationDao().upsert(convo.copy(providerId = providerId, modelId = modelId))
            repo.db.providerDao().setActive(providerId)
            postMessage("Switched to $modelId")
        }
    }

    fun deleteConversation(id: String) {
        viewModelScope.launch {
            repo.db.conversationDao().deleteById(id)
            repo.db.knowledgeEdgeDao().deleteEdgesForEntity(id)
            if (_uiState.value.selectedConversationId == id) {
                _uiState.update { it.copy(selectedConversationId = null) }
                _activeMessages.value = emptyList()
            }
            postMessage("Conversation deleted")
        }
    }

    fun clearPrivateSessions() {
        viewModelScope.launch {
            repo.db.conversationDao().clearPrivateConversations()
            postMessage("All private temporary chats cleared")
        }
    }

    fun branchConversation(fromMessage: MessageEntity) {
        viewModelScope.launch {
            val sourceConvo = repo.db.conversationDao().getById(fromMessage.conversationId) ?: return@launch
            val existingMsgs = repo.db.messageDao().getForConversation(sourceConvo.id)
                .filter { it.createdAt <= fromMessage.createdAt }
            val newId = "conv_${UUID.randomUUID()}"
            val branched = sourceConvo.copy(
                id = newId,
                title = "${sourceConvo.title} (branch)",
                parentConversationId = sourceConvo.id,
                branchedFromMessageId = fromMessage.id,
                createdAt = System.currentTimeMillis(),
                updatedAt = System.currentTimeMillis()
            )
            repo.db.conversationDao().upsert(branched)
            repo.db.messageDao().upsertAll(existingMsgs.map {
                it.copy(id = "msg_${UUID.randomUUID()}", conversationId = newId)
            })
            repo.addEdge("CONVERSATION", sourceConvo.id, sourceConvo.title, "CONVERSATION", newId, branched.title, "branched_to")
            openConversation(newId)
            postMessage("Branched conversation from message")
        }
    }

    fun mergeConversations(targetId: String, sourceId: String) {
        if (targetId == sourceId) return
        viewModelScope.launch {
            val target = repo.db.conversationDao().getById(targetId) ?: return@launch
            val source = repo.db.conversationDao().getById(sourceId) ?: return@launch
            val sourceMsgs = repo.db.messageDao().getForConversation(sourceId)
            val marker = MessageEntity(
                id = "msg_${UUID.randomUUID()}",
                conversationId = targetId,
                role = "system",
                content = "Merged from \"${source.title}\" (${sourceMsgs.size} messages)",
                status = "SENT"
            )
            repo.db.messageDao().upsert(marker)
            val baseTime = System.currentTimeMillis()
            repo.db.messageDao().upsertAll(sourceMsgs.mapIndexed { idx, m ->
                m.copy(
                    id = "msg_${UUID.randomUUID()}",
                    conversationId = targetId,
                    createdAt = baseTime + idx + 1
                )
            })
            repo.db.conversationDao().upsert(target.copy(updatedAt = System.currentTimeMillis()))
            repo.addEdge("CONVERSATION", source.id, source.title, "CONVERSATION", target.id, target.title, "merged_into")
            postMessage("Merged \"${source.title}\" into \"${target.title}\"")
        }
    }

    fun toggleAttachDoc(docId: String) {
        _uiState.update { state ->
            val updated = if (docId in state.attachedDocIds) state.attachedDocIds - docId else state.attachedDocIds + docId
            state.copy(attachedDocIds = updated)
        }
    }

    fun clearAttachedDocs() {
        _uiState.update { it.copy(attachedDocIds = emptySet()) }
    }

    fun sendUserMessage(rawText: String, overrideConversationId: String? = null) {
        val text = rawText.trim()
        if (text.isEmpty()) return
        viewModelScope.launch {
            val convId = overrideConversationId ?: _uiState.value.selectedConversationId ?: run {
                val activeProv = repo.db.providerDao().getActive()
                val newId = "conv_${UUID.randomUUID()}"
                val newConvo = ConversationEntity(
                    id = newId,
                    title = text.take(42) + if (text.length > 42) "…" else "",
                    providerId = activeProv?.id,
                    modelId = activeProv?.modelId,
                    isPrivate = preferences.value.defaultPrivateMode
                )
                repo.db.conversationDao().upsert(newConvo)
                openConversation(newId)
                newId
            }

            val convo = repo.db.conversationDao().getById(convId) ?: return@launch
            val updatedTitle = if (convo.title == "New conversation") {
                text.take(42) + if (text.length > 42) "…" else ""
            } else convo.title

            val attachedIds = _uiState.value.attachedDocIds
            val attachedSummary = if (attachedIds.isNotEmpty()) {
                repo.db.documentDao().getAll().filter { it.id in attachedIds }.joinToString(", ") { it.title }
            } else ""

            val userMsg = MessageEntity(
                id = "msg_${UUID.randomUUID()}",
                conversationId = convId,
                role = "user",
                content = text,
                attachmentsSummary = attachedSummary,
                status = if (isOnline.value) "SENT" else "QUEUED"
            )
            repo.db.messageDao().upsert(userMsg)
            repo.db.conversationDao().upsert(convo.copy(title = updatedTitle, updatedAt = System.currentTimeMillis()))

            // Extract candidate memory only when NOT in private mode & preference enabled
            if (!convo.isPrivate && preferences.value.autoExtractMemoryCandidates) {
                container.memoryEngine.suggestMemoryCandidateIfRelevant(text, convId, updatedTitle, convo.projectId)
            }

            if (!isOnline.value) {
                postMessage("Offline: message queued locally. Send when reconnected.")
                _uiState.update { it.copy(attachedDocIds = emptySet()) }
                return@launch
            }

            executeCompletionForConversation(convo.copy(title = updatedTitle), userMsg, attachedIds)
            _uiState.update { it.copy(attachedDocIds = emptySet()) }
        }
    }

    fun editAndResendPrompt(message: MessageEntity, newContent: String) {
        viewModelScope.launch {
            val convo = repo.db.conversationDao().getById(message.conversationId) ?: return@launch
            repo.db.messageDao().deleteAfter(convo.id, message.createdAt)
            val updated = message.copy(
                content = newContent.trim(),
                version = message.version + 1,
                status = if (isOnline.value) "SENT" else "QUEUED"
            )
            repo.db.messageDao().upsert(updated)
            if (isOnline.value) {
                executeCompletionForConversation(convo, updated, emptySet())
            } else {
                postMessage("Offline: edited prompt queued locally.")
            }
        }
    }

    fun regenerateLastResponse(conversationId: String) {
        viewModelScope.launch {
            if (!isOnline.value) {
                postMessage("Cannot regenerate while offline.")
                return@launch
            }
            val convo = repo.db.conversationDao().getById(conversationId) ?: return@launch
            val msgs = repo.db.messageDao().getForConversation(conversationId)
            val lastUser = msgs.lastOrNull { it.role == "user" } ?: return@launch
            repo.db.messageDao().deleteAfter(conversationId, lastUser.createdAt)
            executeCompletionForConversation(convo, lastUser, emptySet())
        }
    }

    fun sendQueuedMessageNow(message: MessageEntity) {
        viewModelScope.launch {
            if (!isOnline.value) {
                postMessage("Still offline. Connect to internet before sending queued messages.")
                return@launch
            }
            val convo = repo.db.conversationDao().getById(message.conversationId) ?: return@launch
            repo.db.messageDao().upsert(message.copy(status = "SENT"))
            openConversation(convo.id)
            executeCompletionForConversation(convo, message.copy(status = "SENT"), emptySet())
        }
    }

    fun stopGeneration() {
        container.aiService.cancelActiveStream()
        streamJob?.cancel()
        _uiState.update { it.copy(isGenerating = false) }
        viewModelScope.launch {
            val convId = _uiState.value.selectedConversationId ?: return@launch
            val streamingMsgs = repo.db.messageDao().getForConversation(convId)
                .filter { it.status == "STREAMING" }
            if (streamingMsgs.isNotEmpty()) {
                repo.db.messageDao().upsertAll(
                    streamingMsgs.map { msg ->
                        if (msg.content.isNotBlank()) msg.copy(status = "SENT")
                        else msg.copy(status = "ERROR", content = "Generation stopped by user.", errorMessage = "Stopped by user")
                    }
                )
            }
        }
    }

    private suspend fun buildHistoryPayload(
        conversationId: String,
        excludeIds: Set<String>
    ): List<ChatPayloadMessage> {
        val raw = repo.db.messageDao().getForConversation(conversationId)
            .filter { it.id !in excludeIds && (it.role == "user" || it.role == "assistant") && it.status == "SENT" }
        val collapsed = mutableListOf<MessageEntity>()
        val seenGroups = mutableSetOf<String>()
        for (msg in raw) {
            val gid = msg.arenaGroupId
            if (gid == null) {
                collapsed.add(msg)
            } else if (seenGroups.add(gid)) {
                val groupMsgs = raw.filter { it.arenaGroupId == gid }
                val winner = groupMsgs.firstOrNull { it.arenaVote == "WINNER" } ?: groupMsgs.firstOrNull()
                if (winner != null) collapsed.add(winner)
            }
        }
        return collapsed.takeLast(20).map { ChatPayloadMessage(it.role, it.content) }
    }

    private fun executeCompletionForConversation(
        convo: ConversationEntity,
        triggerUserMsg: MessageEntity,
        attachedDocIds: Set<String>
    ) {
        streamJob?.cancel()
        val stateSnapshot = _uiState.value
        if (stateSnapshot.isArenaMode && stateSnapshot.arenaContenders.size >= 2) {
            executeArenaCompletion(convo, triggerUserMsg, attachedDocIds, stateSnapshot.arenaContenders)
            return
        }

        streamJob = viewModelScope.launch {
            val provider = convo.providerId?.let { repo.db.providerDao().getById(it) }
                ?: repo.db.providerDao().getActive()
            if (provider == null) {
                postMessage("No AI provider configured.")
                return@launch
            }

            val project = convo.projectId?.let { repo.db.projectDao().getById(it) }
            val agent = convo.agentId?.let { repo.db.agentDao().getById(it) }
            val prefs = preferences.value

            val contextPkg = container.memoryEngine.buildContextPackage(
                userQuery = triggerUserMsg.content,
                conversationId = convo.id,
                project = project,
                agent = agent,
                includeGlobalMemories = prefs.includeGlobalMemoriesInContext,
                includeDocuments = prefs.includeDocumentsInContext,
                attachedDocIds = attachedDocIds,
                isPrivateMode = convo.isPrivate
            )

            val summary = buildString {
                append("${contextPkg.selectedMemoryTitles.size} mem")
                append(" • ${contextPkg.selectedDocTitles.size} doc")
                if (contextPkg.conflictWarnings.isNotEmpty()) append(" • ${contextPkg.conflictWarnings.size} conflict!")
                append(" • ~${contextPkg.estimatedTokens} ctx tok")
            }
            _uiState.update {
                it.copy(
                    isGenerating = true,
                    lastContextSnapshotJson = contextPkg.inspectableJson,
                    lastContextSummary = summary
                )
            }

            val assistantMsgId = "msg_${UUID.randomUUID()}"
            val modelToUse = convo.modelId?.ifBlank { null } ?: provider.modelId
            val assistantMsg = MessageEntity(
                id = assistantMsgId,
                conversationId = convo.id,
                role = "assistant",
                content = "",
                contextSnapshotJson = contextPkg.inspectableJson,
                providerName = provider.name,
                modelId = modelToUse,
                status = "STREAMING"
            )
            repo.db.messageDao().upsert(assistantMsg)

            val history = buildHistoryPayload(convo.id, setOf(assistantMsgId))
            val payload = listOf(ChatPayloadMessage("system", contextPkg.systemPrompt)) + history
            val apiKey = vault.decryptSecret(provider.encryptedApiKey)
            val streamText = StringBuilder()

            val streamFlow = if (provider.providerType == "FIREBASE_AI_LOGIC") {
                container.firebaseAiService.streamChatCompletion(
                    modelId = modelToUse,
                    messages = payload,
                    temperature = provider.temperature,
                    topP = provider.topP,
                    maxOutputTokens = provider.maxOutputTokens,
                    streaming = provider.streamingEnabled
                )
            } else {
                container.aiService.streamChatCompletion(
                    baseUrl = provider.baseUrl,
                    apiKey = apiKey,
                    providerType = provider.providerType,
                    modelId = modelToUse,
                    messages = payload,
                    temperature = provider.temperature,
                    topP = provider.topP,
                    maxOutputTokens = provider.maxOutputTokens,
                    streaming = provider.streamingEnabled
                )
            }

            var lastFlushMs = 0L
            streamFlow.collect { event ->
                when (event) {
                    is StreamEvent.Reset -> {
                        streamText.clear()
                        repo.db.messageDao().upsert(assistantMsg.copy(content = "", status = "STREAMING"))
                    }
                    is StreamEvent.Delta -> {
                        streamText.append(event.text)
                        val now = System.currentTimeMillis()
                        if (now - lastFlushMs >= 45L) {
                            lastFlushMs = now
                            repo.db.messageDao().upsert(assistantMsg.copy(content = streamText.toString(), status = "STREAMING"))
                        }
                    }
                    is StreamEvent.Completed -> {
                        repo.db.messageDao().upsert(
                            assistantMsg.copy(
                                content = event.fullText,
                                modelId = event.resolvedModel,
                                inputTokens = event.inputTokens,
                                outputTokens = event.outputTokens,
                                latencyMs = event.latencyMs,
                                status = "SENT"
                            )
                        )
                        repo.db.providerDao().upsert(
                            provider.copy(
                                lastStatus = "Connected (${event.latencyMs} ms)",
                                lastLatencyMs = event.latencyMs,
                                totalInputTokens = provider.totalInputTokens + event.inputTokens,
                                totalOutputTokens = provider.totalOutputTokens + event.outputTokens,
                                requestCount = provider.requestCount + 1,
                                updatedAt = System.currentTimeMillis()
                            )
                        )
                        _uiState.update { it.copy(isGenerating = false) }
                    }
                    is StreamEvent.Failure -> {
                        repo.db.messageDao().upsert(
                            assistantMsg.copy(
                                content = if (streamText.isNotEmpty()) streamText.toString() else event.message,
                                status = "ERROR",
                                errorMessage = event.message
                            )
                        )
                        repo.db.providerDao().upsert(
                            provider.copy(
                                lastStatus = event.message.take(60),
                                errorCount = provider.errorCount + 1,
                                updatedAt = System.currentTimeMillis()
                            )
                        )
                        _uiState.update { it.copy(isGenerating = false, statusMessage = event.message) }
                    }
                }
            }
        }
    }

    private fun executeArenaCompletion(
        convo: ConversationEntity,
        triggerUserMsg: MessageEntity,
        attachedDocIds: Set<String>,
        contenders: List<ArenaContender>
    ) {
        streamJob = viewModelScope.launch {
            val allProviders = repo.db.providerDao().getAll().associateBy { it.id }
            val resolvedPairs = contenders.mapNotNull { c ->
                allProviders[c.providerId]?.let { p -> c to p }
            }
            if (resolvedPairs.isEmpty()) {
                postMessage("No valid providers configured for Arena mode.")
                return@launch
            }

            val project = convo.projectId?.let { repo.db.projectDao().getById(it) }
            val agent = convo.agentId?.let { repo.db.agentDao().getById(it) }
            val prefs = preferences.value

            val contextPkg = container.memoryEngine.buildContextPackage(
                userQuery = triggerUserMsg.content,
                conversationId = convo.id,
                project = project,
                agent = agent,
                includeGlobalMemories = prefs.includeGlobalMemoriesInContext,
                includeDocuments = prefs.includeDocumentsInContext,
                attachedDocIds = attachedDocIds,
                isPrivateMode = convo.isPrivate
            )

            val summary = buildString {
                append("Arena (${resolvedPairs.size} models)")
                append(" • ${contextPkg.selectedMemoryTitles.size} mem")
                append(" • ${contextPkg.selectedDocTitles.size} doc")
                append(" • ~${contextPkg.estimatedTokens} ctx tok")
            }
            _uiState.update {
                it.copy(
                    isGenerating = true,
                    lastContextSnapshotJson = contextPkg.inspectableJson,
                    lastContextSummary = summary
                )
            }

            val arenaGroupId = "arena_${UUID.randomUUID()}"
            val batchTimestamp = System.currentTimeMillis()
            val slotMessages = resolvedPairs.mapIndexed { idx, (contender, provider) ->
                MessageEntity(
                    id = "msg_${UUID.randomUUID()}",
                    conversationId = convo.id,
                    role = "assistant",
                    content = "",
                    contextSnapshotJson = contextPkg.inspectableJson,
                    providerName = provider.name,
                    modelId = contender.modelId,
                    status = "STREAMING",
                    arenaGroupId = arenaGroupId,
                    arenaSlotIndex = idx,
                    createdAt = batchTimestamp + idx
                )
            }
            repo.db.messageDao().upsertAll(slotMessages)

            val excludeIds = slotMessages.map { it.id }.toSet()
            val history = buildHistoryPayload(convo.id, excludeIds)
            val payload = listOf(ChatPayloadMessage("system", contextPkg.systemPrompt)) + history

            val jobs = resolvedPairs.mapIndexed { idx, (contender, provider) ->
                val msg = slotMessages[idx]
                launch {
                    val apiKey = vault.decryptSecret(provider.encryptedApiKey)
                    val streamText = StringBuilder()
                    var lastFlushMs = 0L

                    val streamFlow = if (provider.providerType == "FIREBASE_AI_LOGIC") {
                        container.firebaseAiService.streamChatCompletion(
                            modelId = contender.modelId,
                            messages = payload,
                            temperature = provider.temperature,
                            topP = provider.topP,
                            maxOutputTokens = provider.maxOutputTokens,
                            streaming = provider.streamingEnabled
                        )
                    } else {
                        container.aiService.streamChatCompletion(
                            baseUrl = provider.baseUrl,
                            apiKey = apiKey,
                            providerType = provider.providerType,
                            modelId = contender.modelId,
                            messages = payload,
                            temperature = provider.temperature,
                            topP = provider.topP,
                            maxOutputTokens = provider.maxOutputTokens,
                            streaming = provider.streamingEnabled
                        )
                    }

                    streamFlow.collect { event ->
                        when (event) {
                            is StreamEvent.Reset -> {
                                streamText.clear()
                                repo.db.messageDao().upsert(msg.copy(content = "", status = "STREAMING"))
                            }
                            is StreamEvent.Delta -> {
                                streamText.append(event.text)
                                val now = System.currentTimeMillis()
                                if (now - lastFlushMs >= 50L) {
                                    lastFlushMs = now
                                    repo.db.messageDao().upsert(msg.copy(content = streamText.toString(), status = "STREAMING"))
                                }
                            }
                            is StreamEvent.Completed -> {
                                repo.db.messageDao().upsert(
                                    msg.copy(
                                        content = event.fullText,
                                        modelId = event.resolvedModel,
                                        inputTokens = event.inputTokens,
                                        outputTokens = event.outputTokens,
                                        latencyMs = event.latencyMs,
                                        status = "SENT"
                                    )
                                )
                                val freshProv = repo.db.providerDao().getById(provider.id) ?: provider
                                repo.db.providerDao().upsert(
                                    freshProv.copy(
                                        lastStatus = "Connected (${event.latencyMs} ms)",
                                        lastLatencyMs = event.latencyMs,
                                        totalInputTokens = freshProv.totalInputTokens + event.inputTokens,
                                        totalOutputTokens = freshProv.totalOutputTokens + event.outputTokens,
                                        requestCount = freshProv.requestCount + 1,
                                        updatedAt = System.currentTimeMillis()
                                    )
                                )
                            }
                            is StreamEvent.Failure -> {
                                repo.db.messageDao().upsert(
                                    msg.copy(
                                        content = if (streamText.isNotEmpty()) streamText.toString() else event.message,
                                        status = "ERROR",
                                        errorMessage = event.message
                                    )
                                )
                                val freshProv = repo.db.providerDao().getById(provider.id) ?: provider
                                repo.db.providerDao().upsert(
                                    freshProv.copy(
                                        lastStatus = event.message.take(60),
                                        errorCount = freshProv.errorCount + 1,
                                        updatedAt = System.currentTimeMillis()
                                    )
                                )
                            }
                        }
                    }
                }
            }
            jobs.joinAll()
            _uiState.update { it.copy(isGenerating = false) }
        }
    }

    // ---- Providers ----
    fun saveProvider(
        existing: ProviderEntity?,
        name: String,
        providerType: String,
        baseUrl: String,
        plainApiKeyInput: String,
        modelId: String,
        contextWindow: Int,
        maxOutputTokens: Int,
        temperature: Float,
        topP: Float,
        streamingEnabled: Boolean,
        setActive: Boolean
    ) {
        viewModelScope.launch {
            val id = existing?.id ?: "prov_${UUID.randomUUID()}"
            val encrypted = when {
                plainApiKeyInput == "__CLEAR__" -> ""
                plainApiKeyInput.isNotBlank() -> vault.encryptSecret(plainApiKeyInput.trim())
                else -> existing?.encryptedApiKey.orEmpty()
            }
            val entity = (existing ?: ProviderEntity(id = id, name = name, providerType = providerType, baseUrl = baseUrl, modelId = modelId)).copy(
                name = name.trim(),
                providerType = providerType,
                baseUrl = baseUrl.trim(),
                encryptedApiKey = encrypted,
                modelId = modelId.trim(),
                contextWindow = contextWindow.coerceIn(1024, 2_000_000),
                maxOutputTokens = maxOutputTokens.coerceIn(64, 65536),
                temperature = temperature.coerceIn(0f, 2f),
                topP = topP.coerceIn(0.05f, 1f),
                streamingEnabled = streamingEnabled,
                isActive = setActive || existing?.isActive == true,
                lastStatus = when {
                    providerType == "FIREBASE_AI_LOGIC" -> "App Check ready (no key required)"
                    encrypted.isNotBlank() || providerType == "LOCAL_NETWORK" -> "Configured"
                    else -> "API key required"
                },
                updatedAt = System.currentTimeMillis()
            )
            repo.db.providerDao().upsert(entity)
            if (setActive) repo.db.providerDao().setActive(id)
            repo.logActivity("PROVIDER", "Saved provider", entity.name)
            postMessage(
                if (providerType == "FIREBASE_AI_LOGIC") "Provider \"${entity.name}\" saved (App Check authenticated)"
                else "Provider \"${entity.name}\" saved (key encrypted via Keystore)"
            )
        }
    }

    fun activateProvider(providerId: String) {
        viewModelScope.launch {
            repo.db.providerDao().setActive(providerId)
            postMessage("Active provider updated")
        }
    }

    fun deleteProvider(provider: ProviderEntity) {
        viewModelScope.launch {
            repo.db.providerDao().delete(provider)
            postMessage("Removed ${provider.name}")
        }
    }

    fun testProviderConnection(provider: ProviderEntity) {
        viewModelScope.launch {
            _uiState.update { it.copy(isTestingProvider = true, providerTestMessage = "Contacting ${provider.baseUrl}…") }
            val result = if (provider.providerType == "FIREBASE_AI_LOGIC") {
                container.firebaseAiService.testConnection(provider.modelId)
            } else {
                val key = vault.decryptSecret(provider.encryptedApiKey)
                container.aiService.fetchModels(provider.baseUrl, key, provider.providerType)
            }
            val updatedModels = if (result.models.isNotEmpty()) result.models.joinToString(",") else provider.availableModelsCsv
            repo.db.providerDao().upsert(
                provider.copy(
                    availableModelsCsv = updatedModels,
                    lastStatus = if (result.success) "Verified (${result.latencyMs} ms)" else result.message.take(64),
                    lastLatencyMs = result.latencyMs,
                    updatedAt = System.currentTimeMillis()
                )
            )
            _uiState.update { it.copy(isTestingProvider = false, providerTestMessage = result.message, statusMessage = result.message) }
        }
    }

    // ---- Projects ----
    fun selectProject(projectId: String?) {
        _uiState.update { it.copy(selectedProjectId = projectId) }
    }

    fun saveProject(existing: ProjectEntity?, name: String, description: String, instructions: String, category: String, deadlineAt: Long?) {
        viewModelScope.launch {
            val id = existing?.id ?: "proj_${UUID.randomUUID()}"
            val entity = (existing ?: ProjectEntity(id = id, name = name)).copy(
                name = name.trim(),
                description = description.trim(),
                instructions = instructions.trim(),
                category = category.trim().ifBlank { "General" },
                deadlineAt = deadlineAt,
                updatedAt = System.currentTimeMillis()
            )
            repo.db.projectDao().upsert(entity)
            repo.logActivity("PROJECT", if (existing == null) "Created project" else "Updated project", entity.name, id)
            postMessage("Project \"${entity.name}\" saved")
        }
    }

    fun deleteProject(projectId: String) {
        viewModelScope.launch {
            repo.db.projectDao().deleteById(projectId)
            repo.db.knowledgeEdgeDao().deleteEdgesForEntity(projectId)
            if (_uiState.value.selectedProjectId == projectId) _uiState.update { it.copy(selectedProjectId = null) }
            postMessage("Project removed")
        }
    }

    fun saveTask(projectId: String?, title: String, notes: String) {
        viewModelScope.launch {
            val task = TaskEntity(id = "task_${UUID.randomUUID()}", projectId = projectId, title = title.trim(), notes = notes.trim())
            repo.db.taskDao().upsert(task)
            if (projectId != null) {
                repo.db.projectDao().getById(projectId)?.let { p ->
                    repo.addEdge("PROJECT", p.id, p.name, "TASK", task.id, task.title, "has_task")
                }
            }
            repo.logActivity("PROJECT", "Added task", task.title, projectId)
        }
    }

    fun toggleTask(task: TaskEntity) {
        viewModelScope.launch {
            repo.db.taskDao().upsert(task.copy(isCompleted = !task.isCompleted))
        }
    }

    fun deleteTask(taskId: String) {
        viewModelScope.launch {
            repo.db.taskDao().deleteById(taskId)
        }
    }

    fun saveDecision(projectId: String?, title: String, rationale: String, status: String) {
        viewModelScope.launch {
            val d = DecisionEntity(id = "dec_${UUID.randomUUID()}", projectId = projectId, title = title.trim(), rationale = rationale.trim(), status = status)
            repo.db.decisionDao().upsert(d)
            if (projectId != null) {
                repo.db.projectDao().getById(projectId)?.let { p ->
                    repo.addEdge("PROJECT", p.id, p.name, "DECISION", d.id, d.title, "recorded_decision")
                }
            }
            repo.logActivity("PROJECT", "Logged decision", d.title, projectId)
            postMessage("Decision recorded")
        }
    }

    fun deleteDecision(id: String) {
        viewModelScope.launch { repo.db.decisionDao().deleteById(id) }
    }

    suspend fun previewProjectContext(projectId: String, sampleQuery: String): ContextPackage {
        val project = repo.db.projectDao().getById(projectId)
        val prefs = preferences.value
        val query = sampleQuery.trim().ifBlank { "project goals documents memories decisions" }
        return container.memoryEngine.buildContextPackage(
            userQuery = query,
            conversationId = _uiState.value.selectedConversationId ?: "",
            project = project,
            agent = null,
            includeGlobalMemories = prefs.includeGlobalMemoriesInContext,
            includeDocuments = prefs.includeDocumentsInContext,
            attachedDocIds = _uiState.value.attachedDocIds,
            isPrivateMode = false
        )
    }

    // ---- Memory Engine ----
    fun saveMemory(
        existing: MemoryEntity?,
        title: String,
        content: String,
        category: String,
        classification: String,
        tagsCsv: String,
        projectId: String?,
        onSaved: ((MemoryEntity) -> Unit)? = null
    ) {
        viewModelScope.launch {
            val all = repo.db.memoryDao().getAll()
            val duplicate = if (existing == null) container.memoryEngine.findDuplicate(content, all) else null
            val id = existing?.id ?: "mem_${UUID.randomUUID()}"
            val entity = MemoryEntity(
                id = id,
                title = title.trim(),
                content = content.trim(),
                category = category,
                classification = classification,
                tagsCsv = tagsCsv.trim(),
                projectId = projectId,
                sourceConversationId = existing?.sourceConversationId,
                sourceLabel = existing?.sourceLabel ?: "Manual entry",
                status = "APPROVED",
                version = (existing?.version ?: 0) + 1,
                parentMemoryId = existing?.id,
                conflictWithId = duplicate?.id,
                createdAt = existing?.createdAt ?: System.currentTimeMillis(),
                lastAccessedAt = System.currentTimeMillis()
            )
            repo.db.memoryDao().upsert(entity)
            if (projectId != null) {
                repo.db.projectDao().getById(projectId)?.let { p ->
                    repo.addEdge("PROJECT", p.id, p.name, "MEMORY", id, entity.title, "has_memory")
                }
            }
            repo.logActivity("MEMORY", if (existing == null) "Added memory" else "Updated memory v${entity.version}", entity.title, projectId)
            postMessage(if (duplicate != null) "Memory saved (possible overlap with \"${duplicate.title}\")" else "Memory saved")
            onSaved?.invoke(entity)
        }
    }

    fun approveMemory(mem: MemoryEntity, onApproved: ((MemoryEntity) -> Unit)? = null) {
        viewModelScope.launch {
            val updated = mem.copy(status = "APPROVED", lastAccessedAt = System.currentTimeMillis())
            repo.db.memoryDao().upsert(updated)
            postMessage("Approved memory: ${mem.title}")
            onApproved?.invoke(updated)
        }
    }

    fun deleteMemory(id: String) {
        viewModelScope.launch {
            repo.db.memoryDao().deleteById(id)
            repo.db.knowledgeEdgeDao().deleteEdgesForEntity(id)
            postMessage("Memory deleted")
        }
    }

    fun addKnowledgeLink(
        sourceType: String, sourceId: String, sourceLabel: String,
        targetType: String, targetId: String, targetLabel: String,
        relation: String
    ) {
        viewModelScope.launch {
            repo.addEdge(sourceType, sourceId, sourceLabel, targetType, targetId, targetLabel, relation)
            postMessage("Link added to Knowledge Graph")
        }
    }

    // ---- Documents & Prompt Library ----
    fun importDocument(uri: Uri, projectId: String? = null) {
        viewModelScope.launch {
            val result = container.documentProcessor.importFromUri(uri, projectId)
            result.onSuccess { doc ->
                repo.db.documentDao().upsert(doc)
                if (projectId != null) {
                    repo.db.projectDao().getById(projectId)?.let { p ->
                        repo.addEdge("PROJECT", p.id, p.name, "DOCUMENT", doc.id, doc.title, "contains_doc")
                    }
                }
                repo.logActivity("DOCUMENT", "Imported document", doc.title, projectId)
                refreshDiagnostics()
                postMessage("Imported ${doc.title}")
            }.onFailure { err ->
                postMessage("Import failed: ${err.message}")
            }
        }
    }

    fun createTextDocument(title: String, rawText: String, extension: String = "md", projectId: String? = null) {
        viewModelScope.launch {
            val result = container.documentProcessor.createTextDocument(title, rawText, extension, projectId)
            result.onSuccess { doc ->
                repo.db.documentDao().upsert(doc)
                if (projectId != null) {
                    repo.db.projectDao().getById(projectId)?.let { p ->
                        repo.addEdge("PROJECT", p.id, p.name, "DOCUMENT", doc.id, doc.title, "contains_doc")
                    }
                }
                repo.logActivity("DOCUMENT", "Created text document", doc.title, projectId)
                refreshDiagnostics()
                postMessage("Indexed ${doc.title}")
            }.onFailure { err ->
                postMessage("Failed to create document: ${err.message}")
            }
        }
    }

    fun assignDocumentProject(doc: DocumentEntity, projectId: String?) {
        viewModelScope.launch {
            val updated = doc.copy(projectId = projectId, lastAccessedAt = System.currentTimeMillis())
            repo.db.documentDao().upsert(updated)
            repo.db.knowledgeEdgeDao().deleteEdgesForEntity(doc.id)
            if (projectId != null) {
                repo.db.projectDao().getById(projectId)?.let { p ->
                    repo.addEdge("PROJECT", p.id, p.name, "DOCUMENT", doc.id, doc.title, "contains_doc")
                }
                postMessage("Linked \"${doc.title}\" to project")
            } else {
                postMessage("Unlinked \"${doc.title}\" from project")
            }
        }
    }

    fun updateDocumentExtractedText(doc: DocumentEntity, updatedText: String) {
        viewModelScope.launch {
            val updated = container.documentProcessor.reindexDocument(doc, updatedText)
            repo.db.documentDao().upsert(updated)
            repo.logActivity("DOCUMENT", "Re-indexed extracted text", doc.title, doc.projectId)
            postMessage("Re-indexed \"${doc.title}\"")
        }
    }

    fun deleteDocument(doc: DocumentEntity) {
        viewModelScope.launch {
            if (doc.localPath.isNotBlank()) runCatching { java.io.File(doc.localPath).delete() }
            repo.db.documentDao().deleteById(doc.id)
            repo.db.knowledgeEdgeDao().deleteEdgesForEntity(doc.id)
            _uiState.update { it.copy(attachedDocIds = it.attachedDocIds - doc.id) }
            refreshDiagnostics()
            postMessage("Deleted ${doc.title}")
        }
    }

    fun saveDocumentToMemory(doc: DocumentEntity, onSaved: ((MemoryEntity) -> Unit)? = null) {
        viewModelScope.launch {
            val mem = MemoryEntity(
                id = "mem_${UUID.randomUUID()}",
                title = "Doc: ${doc.title.take(40)}",
                content = doc.summary.ifBlank { doc.extractedText.take(400) },
                category = if (doc.projectId != null) "PROJECT" else "KNOWLEDGE",
                classification = "CONFIRMED_FACT",
                tagsCsv = "document,${doc.fileExtension}",
                projectId = doc.projectId,
                sourceLabel = "Document: ${doc.title}",
                status = "APPROVED"
            )
            repo.db.memoryDao().upsert(mem)
            repo.db.documentDao().upsert(doc.copy(memorySaved = true))
            repo.addEdge("DOCUMENT", doc.id, doc.title, "MEMORY", mem.id, mem.title, "extracted_to")
            postMessage("Saved document findings to Memory")
            onSaved?.invoke(mem)
        }
    }

    fun savePromptTemplate(existing: PromptTemplateEntity?, title: String, category: String, body: String, tagsCsv: String) {
        viewModelScope.launch {
            val entity = PromptTemplateEntity(
                id = existing?.id ?: "tpl_${UUID.randomUUID()}",
                title = title.trim(),
                category = category.trim().ifBlank { "General" },
                body = body.trim(),
                version = (existing?.version ?: 0) + 1,
                tagsCsv = tagsCsv.trim()
            )
            repo.db.promptTemplateDao().upsert(entity)
            postMessage("Prompt template v${entity.version} saved")
        }
    }

    fun deletePromptTemplate(id: String) {
        viewModelScope.launch { repo.db.promptTemplateDao().deleteById(id) }
    }

    // ---- Research ----
    fun runWebResearch(query: String, category: String, projectId: String?) {
        val clean = query.trim()
        if (clean.isEmpty()) return
        viewModelScope.launch {
            if (!isOnline.value) {
                postMessage("Offline: cannot run live web research. Saved research remains accessible offline.")
                return@launch
            }
            _uiState.update { it.copy(isResearching = true) }
            val result = webResearch.searchPublicSources(clean)
            if (result.success) {
                val item = ResearchItemEntity(
                    id = "res_${UUID.randomUUID()}",
                    query = clean,
                    category = category,
                    summary = result.rawSummary,
                    keyFindings = result.sources.joinToString("\n") { "• ${it.title}: ${it.snippet}" },
                    contradictions = "Review fetched sources below for differing dates or claims.",
                    sourcesJson = webResearch.encodeSourcesJson(result.sources),
                    verificationStatus = if (result.sources.size >= 2) "MIXED" else "UNVERIFIED",
                    projectId = projectId
                )
                repo.db.researchDao().upsert(item)
                if (projectId != null) {
                    repo.db.projectDao().getById(projectId)?.let { p ->
                        repo.addEdge("PROJECT", p.id, p.name, "RESEARCH", item.id, item.query, "researched")
                    }
                }
                repo.logActivity("RESEARCH", "Saved research", "${result.sources.size} source(s) for \"$clean\"", projectId)
                postMessage("Saved ${result.sources.size} source(s) for offline access")
            } else {
                postMessage(result.errorMessage)
            }
            _uiState.update { it.copy(isResearching = false) }
        }
    }

    fun saveResearchToMemory(item: ResearchItemEntity) {
        viewModelScope.launch {
            val mem = MemoryEntity(
                id = "mem_${UUID.randomUUID()}",
                title = "Research: ${item.query.take(38)}",
                content = item.summary.take(500),
                category = "KNOWLEDGE",
                classification = if (item.verificationStatus == "VERIFIED") "CONFIRMED_FACT" else "UNVERIFIED",
                tagsCsv = "research,${item.category.lowercase()}",
                projectId = item.projectId,
                sourceLabel = "Research: ${item.query}",
                status = "APPROVED"
            )
            repo.db.memoryDao().upsert(mem)
            repo.db.researchDao().upsert(item.copy(savedToMemory = true))
            repo.addEdge("RESEARCH", item.id, item.query, "MEMORY", mem.id, mem.title, "saved_finding")
            postMessage("Research saved to Memory")
        }
    }

    fun updateResearchStatus(item: ResearchItemEntity, status: String) {
        viewModelScope.launch {
            repo.db.researchDao().upsert(item.copy(verificationStatus = status))
        }
    }

    fun deleteResearch(id: String) {
        viewModelScope.launch {
            repo.db.researchDao().deleteById(id)
            repo.db.knowledgeEdgeDao().deleteEdgesForEntity(id)
        }
    }

    // ---- Agents ----
    fun saveAgent(existing: AgentEntity?, name: String, roleTag: String, description: String, instructions: String, preferredModel: String, projectId: String?, toolsCsv: String, requireApproval: Boolean) {
        viewModelScope.launch {
            val entity = AgentEntity(
                id = existing?.id ?: "agent_${UUID.randomUUID()}",
                name = name.trim(),
                roleTag = roleTag.trim().ifBlank { "Custom" },
                description = description.trim(),
                instructions = instructions.trim(),
                preferredProviderId = existing?.preferredProviderId,
                preferredModelId = preferredModel.trim(),
                selectedMemoryIdsCsv = existing?.selectedMemoryIdsCsv.orEmpty(),
                projectId = projectId,
                toolsCsv = toolsCsv.trim(),
                requireApprovalForActions = requireApproval,
                isCustom = existing?.isCustom ?: true
            )
            repo.db.agentDao().upsert(entity)
            repo.logActivity("AGENT", if (existing == null) "Created agent" else "Updated agent", entity.name, projectId)
            postMessage("Agent \"${entity.name}\" saved")
        }
    }

    fun deleteAgent(agent: AgentEntity) {
        viewModelScope.launch {
            repo.db.agentDao().deleteById(agent.id)
            postMessage("Removed agent ${agent.name}")
        }
    }

    // ---- Voice & Speechify ----
    fun speakText(text: String, label: String = "Arena Studio") {
        speechManager.speak(text, preferences.value.speechRate, label)
    }

    fun stopSpeaking() {
        speechManager.stop()
    }

    fun shareToSpeechify(text: String, title: String = "Arena Studio") {
        postMessage(speechManager.shareToSpeechify(text, title))
    }

    fun shareText(text: String, title: String = "Arena Studio") {
        speechManager.shareViaChooser(text, title)
    }

    // ---- Backup, Integrity, Preferences ----
    fun exportBackup(uri: Uri, passphrase: String?) {
        viewModelScope.launch {
            val result = container.backupManager.exportToUri(uri, passphrase)
            if (result.success) {
                container.preferences.recordBackup(System.currentTimeMillis())
                repo.logActivity("BACKUP", "Exported backup", result.message)
            }
            postMessage(result.message)
        }
    }

    fun importBackup(uri: Uri, passphrase: String?) {
        viewModelScope.launch {
            val result = container.backupManager.importFromUri(uri, passphrase)
            if (result.success) {
                repo.logActivity("BACKUP", "Restored backup", result.message)
                refreshDiagnostics()
            }
            postMessage(result.message)
        }
    }

    fun exportProjectSummary(projectId: String) {
        viewModelScope.launch {
            val json = container.backupManager.exportProjectJsonToString(projectId)
            speechManager.shareViaChooser(json, "Arena Studio Project Export", "Export Project JSON")
        }
    }

    fun runIntegrityCheck() {
        viewModelScope.launch {
            val result = repo.runIntegrityCheck()
            container.preferences.recordIntegrityCheck(System.currentTimeMillis(), result)
            refreshDiagnostics()
            postMessage(result)
        }
    }

    fun setAutoExtractMemory(enabled: Boolean) { viewModelScope.launch { container.preferences.setAutoExtractMemory(enabled) } }
    fun setAutoQueueOffline(enabled: Boolean) { viewModelScope.launch { container.preferences.setAutoQueueOffline(enabled) } }
    fun setAutoSendQueue(enabled: Boolean) { viewModelScope.launch { container.preferences.setAutoSendQueue(enabled) } }
    fun setDefaultPrivateMode(enabled: Boolean) { viewModelScope.launch { container.preferences.setDefaultPrivateMode(enabled) } }
    fun setIncludeGlobalMemories(enabled: Boolean) { viewModelScope.launch { container.preferences.setIncludeGlobalMemories(enabled) } }
    fun setIncludeDocuments(enabled: Boolean) { viewModelScope.launch { container.preferences.setIncludeDocuments(enabled) } }
    fun setSpeechRate(rate: Float) { viewModelScope.launch { container.preferences.setSpeechRate(rate) } }

    fun clearAllUserData() {
        viewModelScope.launch {
            repo.clearAllUserData()
            _uiState.update { it.copy(selectedConversationId = null, selectedProjectId = null) }
            _activeMessages.value = emptyList()
            refreshDiagnostics()
            postMessage("All local user data deleted")
        }
    }

    override fun onCleared() {
        container.aiService.cancelActiveStream()
        container.connectivity.unregister()
        speechManager.release()
        super.onCleared()
    }
}
