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
import com.example.domain.AgentRunStatus
import com.example.domain.AgentTaskRun
import com.example.domain.ChatExportBundle
import com.example.domain.ChatExportFormat
import com.example.domain.ChatExportOptions
import com.example.domain.ChatTranscriptExporter
import com.example.domain.ContextPackage
import com.example.domain.DictationState
import com.example.domain.DocumentChunk
import com.example.domain.DocumentComparativeEngine
import com.example.domain.DocumentComparisonReport
import com.example.domain.DocumentExportBundle
import com.example.domain.DocumentMarkdownExporter
import com.example.domain.DocumentEmbeddingIndex
import com.example.domain.DocumentEmbeddingSnapshot
import com.example.domain.DocumentEmbeddingStats
import com.example.domain.DocumentSearchResult
import com.example.domain.LlmCompletionOutcome
import com.example.domain.SemanticVectorEngine
import com.example.domain.SpeechEngineOption
import com.example.domain.SystemPersonaPreset
import com.example.domain.SystemPersonaPresets
import com.example.domain.TtsVoiceOption
import com.example.domain.VectorIndexStats
import com.example.network.ChatPayloadMessage
import com.example.network.StreamEvent
import com.example.ui.navigation.ArenaDestination
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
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
    val pinnedChunkKeys: Set<String> = emptySet(),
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
    val speechifyInstalled: Boolean = false,
    val whisperInstalled: Boolean = false,
    val activeSpeechEngineLabel: String = "Auto",
    val documentSearchQuery: String = "",
    val documentFormatFilter: String = "ALL",
    val documentProjectFilter: String = "ALL",
    val ftsIndexedCount: Int = 0,
    val isReindexingDocs: Boolean = false,
    val useHybridDocSearch: Boolean = true,
    val isScanningFacts: Boolean = false
)

internal fun assembleChatPayload(
    systemPrompt: String,
    historyMessages: List<ChatPayloadMessage>,
    latestUserText: String
): List<ChatPayloadMessage> {
    val cleanUserText = latestUserText.trim()
    require(cleanUserText.isNotEmpty()) { "User message cannot be blank." }
    val payload = mutableListOf<ChatPayloadMessage>()
    if (systemPrompt.isNotBlank()) {
        payload.add(ChatPayloadMessage("system", systemPrompt.trim()))
    }
    payload.addAll(
        historyMessages.filter {
            val role = it.role.lowercase()
            (role == "user" || role == "assistant") && it.content.isNotBlank()
        }
    )
    payload.add(ChatPayloadMessage("user", cleanUserText))
    return payload
}

class ArenaViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as ArenaStudioApp
    private val container = app.container
    val repo = container.repository
    val vault = container.vault
    val speechManager = container.speechManager
    val dictationManager = container.dictationManager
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
    val assistantTelemetry: StateFlow<List<MessageEntity>> = repo.assistantTelemetry
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val isSpeaking: StateFlow<Boolean> = speechManager.isSpeaking
    val isTtsPaused: StateFlow<Boolean> = speechManager.isPaused
    val speakingLabel: StateFlow<String> = speechManager.speakingLabel
    val ttsProgress: StateFlow<Float> = speechManager.progressFraction
    val ttsRate: StateFlow<Float> = speechManager.currentRate
    val ttsSelectedVoiceName: StateFlow<String> = speechManager.selectedVoiceName
    val ttsAvailableVoices: StateFlow<List<TtsVoiceOption>> = speechManager.availableVoices
    val dictationState: StateFlow<DictationState> = dictationManager.dictationState
    val speechEngines: StateFlow<List<SpeechEngineOption>> = dictationManager.availableEngines

    private val _memoryVectors = MutableStateFlow<Map<String, FloatArray>>(emptyMap())
    val memoryVectors: StateFlow<Map<String, FloatArray>> = _memoryVectors.asStateFlow()

    private val _vectorIndexStats = MutableStateFlow(
        VectorIndexStats(0, SemanticVectorEngine.EMBEDDING_DIM, 0L, 0)
    )
    val vectorIndexStats: StateFlow<VectorIndexStats> = _vectorIndexStats.asStateFlow()

    private val _docEmbeddingSnapshot = MutableStateFlow(DocumentEmbeddingSnapshot())
    val docEmbeddingSnapshot: StateFlow<DocumentEmbeddingSnapshot> = _docEmbeddingSnapshot.asStateFlow()

    private val _docEmbeddingStats = MutableStateFlow(DocumentEmbeddingStats())
    val docEmbeddingStats: StateFlow<DocumentEmbeddingStats> = _docEmbeddingStats.asStateFlow()

    private val _documentSearchResults = MutableStateFlow<List<DocumentSearchResult>>(emptyList())
    val documentSearchResults: StateFlow<List<DocumentSearchResult>> = _documentSearchResults.asStateFlow()

    private val _activeMessages = MutableStateFlow<List<MessageEntity>>(emptyList())
    val activeMessages: StateFlow<List<MessageEntity>> = _activeMessages.asStateFlow()

    private val _agentTaskRun = MutableStateFlow<AgentTaskRun?>(null)
    val agentTaskRun: StateFlow<AgentTaskRun?> = _agentTaskRun.asStateFlow()

    private val _recentAgentRuns = MutableStateFlow<List<AgentTaskRun>>(emptyList())
    val recentAgentRuns: StateFlow<List<AgentTaskRun>> = _recentAgentRuns.asStateFlow()

    private val _selectedTaskAgentId = MutableStateFlow("agent_research")
    val selectedTaskAgentId: StateFlow<String> = _selectedTaskAgentId.asStateFlow()

    private var messageObserverJob: Job? = null
    private var streamJob: Job? = null
    private var docSearchJob: Job? = null
    private var agentTaskJob: Job? = null
    private var pendingApprovalDeferred: CompletableDeferred<Boolean>? = null
    private var lastVectorSignature: Int = 0
    private var lastDocEmbeddingSignature: Int = 0

    init {
        viewModelScope.launch {
            repo.ensureDefaultsSeeded()
            refreshDiagnostics()
            val prefsNow = container.preferences.preferences.first()
            speechManager.warmUpVoices(prefsNow.preferredTtsVoiceName, prefsNow.speechRate)
            val cached = container.vectorStore.loadVectors()
            val allMems = repo.db.memoryDao().getAll()
            if (cached.isNotEmpty() && allMems.all { it.id in cached.keys }) {
                _memoryVectors.value = cached
                _vectorIndexStats.value = container.vectorStore.readStats(cached.size)
                lastVectorSignature = computeMemoriesSignature(allMems)
            } else {
                val (vecs, stats) = container.vectorStore.rebuildAndPersist(allMems)
                _memoryVectors.value = vecs
                _vectorIndexStats.value = stats
                lastVectorSignature = computeMemoriesSignature(allMems)
            }
            val allDocs = repo.db.documentDao().getAll()
            val cachedDocs = container.documentEmbeddingIndex.loadSnapshot()
            if (cachedDocs.docVectors.isNotEmpty() && allDocs.all { it.id in cachedDocs.docVectors.keys }) {
                _docEmbeddingSnapshot.value = cachedDocs
                _docEmbeddingStats.value = container.documentEmbeddingIndex.snapshotToStats(cachedDocs)
                lastDocEmbeddingSignature = computeDocsSignature(allDocs)
            } else {
                val (snap, stats) = container.documentEmbeddingIndex.rebuildAndPersist(allDocs)
                _docEmbeddingSnapshot.value = snap
                _docEmbeddingStats.value = stats
                lastDocEmbeddingSignature = computeDocsSignature(allDocs)
            }
            refreshDocumentSearch()
            val seededProviders = repo.db.providerDao().getAll()
            if (_uiState.value.arenaContenders.isEmpty()) {
                _uiState.update { it.copy(arenaContenders = buildDefaultArenaContenders(seededProviders)) }
            }
        }
        viewModelScope.launch {
            repo.documents.collect { docs ->
                val sig = computeDocsSignature(docs)
                if (sig != lastDocEmbeddingSignature) {
                    lastDocEmbeddingSignature = sig
                    val (snap, stats) = container.documentEmbeddingIndex.rebuildAndPersist(docs)
                    _docEmbeddingSnapshot.value = snap
                    _docEmbeddingStats.value = stats
                }
                refreshDocumentSearch()
            }
        }
        viewModelScope.launch {
            repo.memories.collect { memList ->
                val sig = computeMemoriesSignature(memList)
                if (sig != lastVectorSignature) {
                    lastVectorSignature = sig
                    val (vecs, stats) = container.vectorStore.rebuildAndPersist(memList)
                    _memoryVectors.value = vecs
                    _vectorIndexStats.value = stats
                }
            }
        }
    }

    private fun computeMemoriesSignature(mems: List<MemoryEntity>): Int {
        var h = mems.size
        mems.forEach { m ->
            h = 31 * h + m.id.hashCode()
            h = 31 * h + m.title.hashCode()
            h = 31 * h + m.content.hashCode()
            h = 31 * h + m.tagsCsv.hashCode()
            h = 31 * h + m.version
        }
        return h
    }

    private fun computeDocsSignature(docs: List<DocumentEntity>): Int {
        var h = docs.size
        docs.forEach { d ->
            h = 31 * h + d.id.hashCode()
            h = 31 * h + d.title.hashCode()
            h = 31 * h + d.extractedText.length
            h = 31 * h + d.summary.hashCode()
            h = 31 * h + (d.projectId?.hashCode() ?: 0)
        }
        return h
    }

    private fun buildDefaultArenaContenders(allProviders: List<ProviderEntity>): List<ArenaContender> {
        val candidates = mutableListOf<ArenaContender>()
        val readyProviders = allProviders.filter { isProviderReady(it) }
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
            val engines = dictationManager.refreshEngines()
            val resolvedEngine = com.example.domain.VoiceDictationManager.resolvePreferredEngine(
                engines,
                preferences.value.preferredSpeechEngineKey
            )
            val ftsCount = repo.getDocumentFtsCount()
            _uiState.update {
                it.copy(
                    storageMetrics = metrics,
                    deviceHealth = health,
                    speechifyInstalled = speechManager.isSpeechifyInstalled(),
                    whisperInstalled = engines.any { e -> e.isWhisper },
                    activeSpeechEngineLabel = resolvedEngine?.label ?: "System Speech",
                    ftsIndexedCount = ftsCount
                )
            }
        }
    }

    fun updateDocumentSearchQuery(query: String) {
        _uiState.update { it.copy(documentSearchQuery = query) }
        refreshDocumentSearch()
    }

    fun updateDocumentFormatFilter(format: String) {
        _uiState.update { it.copy(documentFormatFilter = format) }
        refreshDocumentSearch()
    }

    fun updateDocumentProjectFilter(projectFilter: String) {
        _uiState.update { it.copy(documentProjectFilter = projectFilter) }
        refreshDocumentSearch()
    }

    fun toggleHybridDocSearch() {
        _uiState.update { it.copy(useHybridDocSearch = !it.useHybridDocSearch) }
        refreshDocumentSearch()
    }

    fun refreshDocumentSearch() {
        docSearchJob?.cancel()
        val snap = _uiState.value
        docSearchJob = viewModelScope.launch {
            val ftsResults = repo.searchDocumentsOffline(
                rawQuery = snap.documentSearchQuery,
                projectFilter = snap.documentProjectFilter,
                formatFilter = snap.documentFormatFilter
            )
            val finalResults = if (snap.useHybridDocSearch && snap.documentSearchQuery.isNotBlank()) {
                val filteredDocs = repo.db.documentDao().getAll().filter { doc ->
                    val projectMatch = when (snap.documentProjectFilter) {
                        "ALL" -> true
                        "UNASSIGNED" -> doc.projectId == null
                        else -> doc.projectId == snap.documentProjectFilter
                    }
                    val ext = doc.fileExtension.lowercase()
                    val formatMatch = when (snap.documentFormatFilter.uppercase()) {
                        "ALL" -> true
                        "PDF" -> ext == "pdf"
                        "TXT" -> ext == "txt"
                        "MD" -> ext == "md" || ext == "markdown"
                        "OTHER" -> ext !in setOf("pdf", "txt", "md", "markdown")
                        else -> ext == snap.documentFormatFilter.lowercase()
                    }
                    projectMatch && formatMatch
                }
                DocumentEmbeddingIndex.mergeHybridResults(
                    query = snap.documentSearchQuery,
                    filteredDocs = filteredDocs,
                    ftsResults = ftsResults,
                    snapshot = _docEmbeddingSnapshot.value
                )
            } else {
                ftsResults
            }
            val ftsCount = repo.getDocumentFtsCount()
            _documentSearchResults.value = finalResults
            _uiState.update { it.copy(ftsIndexedCount = ftsCount) }
        }
    }

    fun rebuildDocumentSearchIndex() {
        viewModelScope.launch {
            _uiState.update { it.copy(isReindexingDocs = true) }
            val count = repo.rebuildDocumentFtsIndex()
            val allDocs = repo.db.documentDao().getAll()
            val (embSnap, embStats) = container.documentEmbeddingIndex.rebuildAndPersist(allDocs)
            _docEmbeddingSnapshot.value = embSnap
            _docEmbeddingStats.value = embStats
            lastDocEmbeddingSignature = computeDocsSignature(allDocs)
            _uiState.update { it.copy(isReindexingDocs = false, ftsIndexedCount = count) }
            refreshDocumentSearch()
            postMessage("Indexed $count doc(s) offline (FTS4 + ${embStats.chunkCount} embedded chunks)")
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

    fun updateConversationOrganization(
        conversationId: String,
        categoryLabel: String,
        colorLabelHex: String,
        tagsCsv: String
    ) {
        viewModelScope.launch {
            val convo = repo.db.conversationDao().getById(conversationId) ?: return@launch
            repo.db.conversationDao().upsert(
                convo.copy(
                    categoryLabel = categoryLabel.trim().take(28),
                    colorLabelHex = colorLabelHex.trim(),
                    tagsCsv = tagsCsv.trim()
                )
            )
            postMessage("Updated chat labels")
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

    fun forkConversationWithEditedPrompt(originalMessage: MessageEntity, newPrompt: String) {
        viewModelScope.launch {
            val sourceConvo = repo.db.conversationDao().getById(originalMessage.conversationId) ?: return@launch
            val existingMsgs = repo.db.messageDao().getForConversation(sourceConvo.id)
                .filter { it.createdAt < originalMessage.createdAt }
            val newConvoId = "conv_${UUID.randomUUID()}"
            val forkedConvo = sourceConvo.copy(
                id = newConvoId,
                title = "${sourceConvo.title} (fork)",
                parentConversationId = sourceConvo.id,
                branchedFromMessageId = originalMessage.id,
                createdAt = System.currentTimeMillis(),
                updatedAt = System.currentTimeMillis()
            )
            repo.db.conversationDao().upsert(forkedConvo)
            repo.db.messageDao().upsertAll(existingMsgs.map {
                it.copy(id = "msg_${UUID.randomUUID()}", conversationId = newConvoId)
            })
            val newMsg = MessageEntity(
                id = "msg_${UUID.randomUUID()}",
                conversationId = newConvoId,
                role = "user",
                content = newPrompt.trim(),
                status = if (isOnline.value) "SENT" else "QUEUED",
                createdAt = System.currentTimeMillis()
            )
            repo.db.messageDao().upsert(newMsg)
            repo.addEdge("CONVERSATION", sourceConvo.id, sourceConvo.title, "CONVERSATION", newConvoId, forkedConvo.title, "forked_to")
            openConversation(newConvoId)
            if (isOnline.value) {
                executeCompletionForConversation(forkedConvo, newMsg, emptySet())
                postMessage("Forked into new branch and generated response")
            } else {
                postMessage("Offline: forked conversation queued locally.")
            }
        }
    }

    fun forkConversationWithAlternateAssistant(
        assistantMessage: MessageEntity,
        alternateProviderId: String? = null,
        alternateModelId: String? = null
    ) {
        viewModelScope.launch {
            val sourceConvo = repo.db.conversationDao().getById(assistantMessage.conversationId) ?: return@launch
            val existingMsgs = repo.db.messageDao().getForConversation(sourceConvo.id)
            val precedingUserMsg = existingMsgs
                .filter { it.role == "user" && it.createdAt <= assistantMessage.createdAt }
                .maxByOrNull { it.createdAt } ?: return@launch

            val priorMsgs = existingMsgs.filter { it.createdAt < precedingUserMsg.createdAt }
            val newConvoId = "conv_${UUID.randomUUID()}"
            val forkedConvo = sourceConvo.copy(
                id = newConvoId,
                title = "${sourceConvo.title} (alternate)",
                parentConversationId = sourceConvo.id,
                branchedFromMessageId = assistantMessage.id,
                providerId = alternateProviderId ?: sourceConvo.providerId,
                modelId = alternateModelId ?: sourceConvo.modelId,
                createdAt = System.currentTimeMillis(),
                updatedAt = System.currentTimeMillis()
            )
            repo.db.conversationDao().upsert(forkedConvo)
            repo.db.messageDao().upsertAll(priorMsgs.map {
                it.copy(id = "msg_${UUID.randomUUID()}", conversationId = newConvoId)
            })
            val clonedUserMsg = precedingUserMsg.copy(
                id = "msg_${UUID.randomUUID()}",
                conversationId = newConvoId,
                createdAt = System.currentTimeMillis()
            )
            repo.db.messageDao().upsert(clonedUserMsg)
            repo.addEdge("CONVERSATION", sourceConvo.id, sourceConvo.title, "CONVERSATION", newConvoId, forkedConvo.title, "forked_to")
            openConversation(newConvoId)
            if (isOnline.value) {
                executeCompletionForConversation(forkedConvo, clonedUserMsg, emptySet())
                postMessage("Forked alternate response in new branch")
            } else {
                postMessage("Offline: forked alternate response queued.")
            }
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

    fun togglePinChunk(chunkKey: String) {
        _uiState.update { state ->
            val updated = if (chunkKey in state.pinnedChunkKeys) state.pinnedChunkKeys - chunkKey else state.pinnedChunkKeys + chunkKey
            state.copy(pinnedChunkKeys = updated)
        }
    }

    fun clearAttachedDocs() {
        _uiState.update { it.copy(attachedDocIds = emptySet()) }
    }

    fun clearPinnedContext() {
        _uiState.update { it.copy(attachedDocIds = emptySet(), pinnedChunkKeys = emptySet()) }
        postMessage("Cleared pinned documents and chunks")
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
            val updatedConvo = convo.copy(title = updatedTitle, updatedAt = System.currentTimeMillis())
            repo.db.conversationDao().upsert(updatedConvo)
            repo.db.messageDao().upsert(userMsg)

            // Extract candidate memory only when NOT in private mode & preference enabled
            if (!updatedConvo.isPrivate && preferences.value.autoExtractMemoryCandidates) {
                container.memoryEngine.suggestMemoryCandidateIfRelevant(text, convId, updatedTitle, updatedConvo.projectId)
            }

            if (!isOnline.value) {
                postMessage("Offline: message queued locally. Send when reconnected.")
                _uiState.update { it.copy(attachedDocIds = emptySet()) }
                return@launch
            }

            executeCompletionForConversation(updatedConvo, userMsg, attachedIds)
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
            .filter { msg ->
                val normalizedRole = msg.role.lowercase()
                msg.id !in excludeIds &&
                    (normalizedRole == "user" || normalizedRole == "assistant") &&
                    msg.status == "SENT" &&
                    msg.content.isNotBlank()
            }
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
        return collapsed.takeLast(19).map { ChatPayloadMessage(it.role.lowercase(), it.content) }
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
            val customPersonas = SystemPersonaPresets.parseCustomPresets(prefs.customPersonaPresetsJson)
            val (personaName, globalInstr) = SystemPersonaPresets.resolveEffectiveInstructions(
                enabled = prefs.globalInstructionsEnabled,
                activePresetId = prefs.activePersonaPresetId,
                customInstructions = prefs.globalSystemInstructions,
                customPresets = customPersonas
            )

            val contextPkg = container.memoryEngine.buildContextPackage(
                userQuery = triggerUserMsg.content,
                conversationId = convo.id,
                project = project,
                agent = agent,
                includeGlobalMemories = prefs.includeGlobalMemoriesInContext,
                includeDocuments = prefs.includeDocumentsInContext,
                attachedDocIds = attachedDocIds,
                isPrivateMode = convo.isPrivate,
                pinnedChunkKeys = stateSnapshot.pinnedChunkKeys,
                vectorMap = _memoryVectors.value,
                globalSystemInstructions = globalInstr,
                activePersonaName = personaName,
                docEmbeddings = _docEmbeddingSnapshot.value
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

            val history = buildHistoryPayload(convo.id, setOf(assistantMsgId, triggerUserMsg.id))
            val payload = assembleChatPayload(contextPkg.systemPrompt, history, triggerUserMsg.content)
            val apiKey = vault.decryptSecret(provider.encryptedApiKey)
            val streamText = StringBuilder()

            val streamFlow = createProviderStreamFlow(
                provider = provider,
                modelId = modelToUse,
                apiKey = apiKey,
                payload = payload
            )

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
            val customPersonas = SystemPersonaPresets.parseCustomPresets(prefs.customPersonaPresetsJson)
            val (personaName, globalInstr) = SystemPersonaPresets.resolveEffectiveInstructions(
                enabled = prefs.globalInstructionsEnabled,
                activePresetId = prefs.activePersonaPresetId,
                customInstructions = prefs.globalSystemInstructions,
                customPresets = customPersonas
            )

            val contextPkg = container.memoryEngine.buildContextPackage(
                userQuery = triggerUserMsg.content,
                conversationId = convo.id,
                project = project,
                agent = agent,
                includeGlobalMemories = prefs.includeGlobalMemoriesInContext,
                includeDocuments = prefs.includeDocumentsInContext,
                attachedDocIds = attachedDocIds,
                isPrivateMode = convo.isPrivate,
                pinnedChunkKeys = _uiState.value.pinnedChunkKeys,
                vectorMap = _memoryVectors.value,
                globalSystemInstructions = globalInstr,
                activePersonaName = personaName,
                docEmbeddings = _docEmbeddingSnapshot.value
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

            val excludeIds = slotMessages.map { it.id }.toSet() + triggerUserMsg.id
            val history = buildHistoryPayload(convo.id, excludeIds)
            val payload = assembleChatPayload(contextPkg.systemPrompt, history, triggerUserMsg.content)

            val jobs = resolvedPairs.mapIndexed { idx, (contender, provider) ->
                val msg = slotMessages[idx]
                launch {
                    val apiKey = vault.decryptSecret(provider.encryptedApiKey)
                    val streamText = StringBuilder()
                    var lastFlushMs = 0L

                    val streamFlow = createProviderStreamFlow(
                        provider = provider,
                        modelId = contender.modelId,
                        apiKey = apiKey,
                        payload = payload
                    )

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
            val clampedTemp = if (providerType == "ANTHROPIC") temperature.coerceIn(0f, 1f) else temperature.coerceIn(0f, 2f)
            val entity = (existing ?: ProviderEntity(id = id, name = name, providerType = providerType, baseUrl = baseUrl, modelId = modelId)).copy(
                name = name.trim(),
                providerType = providerType,
                baseUrl = baseUrl.trim(),
                encryptedApiKey = encrypted,
                modelId = modelId.trim(),
                contextWindow = contextWindow.coerceIn(1024, 2_000_000),
                maxOutputTokens = maxOutputTokens.coerceIn(64, 65536),
                temperature = clampedTemp,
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

    fun isProviderReady(provider: ProviderEntity): Boolean =
        provider.providerType == "FIREBASE_AI_LOGIC" ||
            provider.providerType == "LOCAL_NETWORK" ||
            provider.encryptedApiKey.isNotBlank()

    fun updateRoutingConfig(
        provider: ProviderEntity,
        baseUrl: String,
        plainApiKeyInput: String,
        modelId: String,
        contextWindow: Int,
        maxOutputTokens: Int,
        temperature: Float,
        topP: Float,
        streamingEnabled: Boolean,
        activateRoute: Boolean
    ) {
        viewModelScope.launch {
            val encrypted = when {
                plainApiKeyInput == "__CLEAR__" -> ""
                plainApiKeyInput.isNotBlank() -> vault.encryptSecret(plainApiKeyInput.trim())
                else -> provider.encryptedApiKey
            }
            val cleanModel = modelId.trim().ifBlank { provider.modelId }
            val existingModels = provider.availableModelsCsv
                .split(",")
                .map { it.trim() }
                .filter { it.isNotBlank() }
            val updatedModelsCsv = (listOf(cleanModel) + existingModels)
                .distinct()
                .joinToString(",")
            val clampedTemp = if (provider.providerType == "ANTHROPIC") {
                temperature.coerceIn(0f, 1f)
            } else {
                temperature.coerceIn(0f, 2f)
            }
            val updated = provider.copy(
                baseUrl = baseUrl.trim().ifBlank { provider.baseUrl },
                encryptedApiKey = encrypted,
                modelId = cleanModel,
                availableModelsCsv = updatedModelsCsv,
                contextWindow = contextWindow.coerceIn(1024, 2_000_000),
                maxOutputTokens = maxOutputTokens.coerceIn(64, 32768),
                temperature = clampedTemp,
                topP = topP.coerceIn(0.05f, 1f),
                streamingEnabled = streamingEnabled,
                isActive = activateRoute || provider.isActive,
                lastStatus = when {
                    provider.providerType == "FIREBASE_AI_LOGIC" -> "App Check ready (no key required)"
                    encrypted.isNotBlank() || provider.providerType == "LOCAL_NETWORK" -> "Route configured"
                    else -> "API key required"
                },
                updatedAt = System.currentTimeMillis()
            )
            repo.db.providerDao().upsert(updated)
            if (activateRoute) {
                repo.db.providerDao().setActive(updated.id)
            }
            repo.logActivity("PROVIDER", "Updated routing", "${updated.name} → $cleanModel")
            postMessage(
                if (activateRoute) "Activated ${updated.name} ($cleanModel)"
                else "Saved ${updated.name} routing settings"
            )
        }
    }

    private fun createProviderStreamFlow(
        provider: ProviderEntity,
        modelId: String,
        apiKey: String,
        payload: List<ChatPayloadMessage>
    ): Flow<StreamEvent> {
        return if (provider.providerType == "FIREBASE_AI_LOGIC") {
            container.firebaseAiService.streamChatCompletion(
                modelId = modelId,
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
                modelId = modelId,
                messages = payload,
                temperature = provider.temperature,
                topP = provider.topP,
                maxOutputTokens = provider.maxOutputTokens,
                streaming = provider.streamingEnabled
            )
        }
    }

    private suspend fun collectSingleCompletion(
        provider: ProviderEntity,
        messages: List<ChatPayloadMessage>
    ): LlmCompletionOutcome {
        val apiKey = vault.decryptSecret(provider.encryptedApiKey)
        val buffer = StringBuilder()
        var finalText = ""
        var totalTokens = 0
        var resolvedModel = provider.modelId
        var failureMessage: String? = null

        createProviderStreamFlow(provider, provider.modelId, apiKey, messages).collect { event ->
            when (event) {
                is StreamEvent.Reset -> buffer.clear()
                is StreamEvent.Delta -> buffer.append(event.text)
                is StreamEvent.Completed -> {
                    finalText = event.fullText.ifBlank { buffer.toString() }
                    totalTokens = event.inputTokens + event.outputTokens
                    resolvedModel = event.resolvedModel.ifBlank { provider.modelId }
                }
                is StreamEvent.Failure -> {
                    failureMessage = event.message
                }
            }
        }

        return if (failureMessage == null && finalText.isNotBlank()) {
            repo.db.providerDao().upsert(
                provider.copy(
                    totalInputTokens = provider.totalInputTokens + (totalTokens / 2),
                    totalOutputTokens = provider.totalOutputTokens + (totalTokens - totalTokens / 2),
                    requestCount = provider.requestCount + 1,
                    lastStatus = "Agent task ok",
                    updatedAt = System.currentTimeMillis()
                )
            )
            LlmCompletionOutcome(
                success = true,
                text = finalText,
                tokensUsed = totalTokens,
                resolvedBackendLabel = provider.name,
                resolvedModelId = resolvedModel
            )
        } else {
            val errMsg = failureMessage ?: "Empty response from ${provider.name}."
            repo.db.providerDao().upsert(
                provider.copy(
                    errorCount = provider.errorCount + 1,
                    lastStatus = errMsg.take(60),
                    updatedAt = System.currentTimeMillis()
                )
            )
            LlmCompletionOutcome(
                success = false,
                resolvedBackendLabel = provider.name,
                resolvedModelId = provider.modelId,
                errorMessage = errMsg
            )
        }
    }

    private suspend fun resolveTaskRunnerProvider(): ProviderEntity? {
        val dedicatedId = preferences.value.agentTaskProviderId
        if (dedicatedId.isNotBlank()) {
            repo.db.providerDao().getById(dedicatedId)?.let { return it }
        }
        return repo.db.providerDao().getActive() ?: repo.db.providerDao().getAll().firstOrNull()
    }

    private suspend fun completeWithRoutingFallback(
        primary: ProviderEntity,
        messages: List<ChatPayloadMessage>
    ): LlmCompletionOutcome {
        val first = collectSingleCompletion(primary, messages)
        if (first.success) return first

        val allowFallback = preferences.value.routingAutoFallbackGemini
        if (allowFallback && primary.providerType != "FIREBASE_AI_LOGIC") {
            val geminiFallback = repo.db.providerDao().getAll()
                .firstOrNull { it.providerType == "FIREBASE_AI_LOGIC" }
            if (geminiFallback != null) {
                val second = collectSingleCompletion(geminiFallback, messages)
                if (second.success) {
                    return second.copy(resolvedBackendLabel = "${geminiFallback.name} (fallback)")
                }
            }
        }
        return first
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
        val customPersonas = SystemPersonaPresets.parseCustomPresets(prefs.customPersonaPresetsJson)
        val (personaName, globalInstr) = SystemPersonaPresets.resolveEffectiveInstructions(
            enabled = prefs.globalInstructionsEnabled,
            activePresetId = prefs.activePersonaPresetId,
            customInstructions = prefs.globalSystemInstructions,
            customPresets = customPersonas
        )
        val query = sampleQuery.trim().ifBlank { "project goals documents memories decisions" }
        return container.memoryEngine.buildContextPackage(
            userQuery = query,
            conversationId = _uiState.value.selectedConversationId ?: "",
            project = project,
            agent = null,
            includeGlobalMemories = prefs.includeGlobalMemoriesInContext,
            includeDocuments = prefs.includeDocumentsInContext,
            attachedDocIds = _uiState.value.attachedDocIds,
            isPrivateMode = false,
            pinnedChunkKeys = _uiState.value.pinnedChunkKeys,
            vectorMap = _memoryVectors.value,
            globalSystemInstructions = globalInstr,
            activePersonaName = personaName,
            docEmbeddings = _docEmbeddingSnapshot.value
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

    fun rebuildMemoryVectors() {
        viewModelScope.launch {
            val allMems = repo.db.memoryDao().getAll()
            val (vecs, stats) = container.vectorStore.rebuildAndPersist(allMems)
            _memoryVectors.value = vecs
            _vectorIndexStats.value = stats
            lastVectorSignature = computeMemoriesSignature(allMems)
            postMessage("Indexed ${stats.memoryCount} memory vector(s) (${stats.dimensions}d, ${stats.vocabTermsIndexed} terms)")
        }
    }

    fun scanConversationsForFacts() {
        viewModelScope.launch {
            _uiState.update { it.copy(isScanningFacts = true) }
            val found = container.memoryEngine.scanConversationsForFacts()
            _uiState.update { it.copy(isScanningFacts = false) }
            postMessage(
                if (found.isEmpty()) "No new unreviewed facts detected in recent chats"
                else "Queued ${found.size} extracted fact candidate(s) for review"
            )
        }
    }

    fun approveAllPendingMemories(onApprovedEach: ((MemoryEntity) -> Unit)? = null) {
        viewModelScope.launch {
            val pending = repo.db.memoryDao().getAll().filter { it.status == "PENDING_REVIEW" }
            if (pending.isEmpty()) return@launch
            val now = System.currentTimeMillis()
            pending.forEach { mem ->
                val updated = mem.copy(status = "APPROVED", lastAccessedAt = now)
                repo.db.memoryDao().upsert(updated)
                onApprovedEach?.invoke(updated)
            }
            postMessage("Approved ${pending.size} pending fact(s)")
        }
    }

    fun discardAllPendingMemories(onDeletedId: ((String) -> Unit)? = null) {
        viewModelScope.launch {
            val pending = repo.db.memoryDao().getAll().filter { it.status == "PENDING_REVIEW" }
            pending.forEach { mem ->
                repo.db.memoryDao().deleteById(mem.id)
                repo.db.knowledgeEdgeDao().deleteEdgesForEntity(mem.id)
                onDeletedId?.invoke(mem.id)
            }
            postMessage("Discarded ${pending.size} pending candidate(s)")
        }
    }

    fun promoteMemoryToGlobal(mem: MemoryEntity, onSaved: ((MemoryEntity) -> Unit)? = null) {
        val nextCat = if (mem.category == "PROJECT") "PROFESSIONAL" else mem.category
        saveMemory(
            existing = mem,
            title = mem.title,
            content = mem.content,
            category = nextCat,
            classification = mem.classification,
            tagsCsv = mem.tagsCsv,
            projectId = null,
            onSaved = onSaved
        )
    }

    fun detectMemoryConflicts(mems: List<MemoryEntity>): List<String> =
        container.memoryEngine.detectContradictions(mems.filter { it.status == "APPROVED" })

    fun toggleMemoryTag(mem: MemoryEntity, tag: String, onSaved: ((MemoryEntity) -> Unit)? = null) {
        val nextTags = SemanticVectorEngine.toggleTag(mem.tagsCsv, tag)
        saveMemory(
            existing = mem,
            title = mem.title,
            content = mem.content,
            category = mem.category,
            classification = mem.classification,
            tagsCsv = nextTags,
            projectId = mem.projectId,
            onSaved = onSaved
        )
    }

    fun addMemoryTag(mem: MemoryEntity, tag: String, onSaved: ((MemoryEntity) -> Unit)? = null) {
        val nextTags = SemanticVectorEngine.addTag(mem.tagsCsv, tag)
        if (nextTags == mem.tagsCsv) return
        saveMemory(
            existing = mem,
            title = mem.title,
            content = mem.content,
            category = mem.category,
            classification = mem.classification,
            tagsCsv = nextTags,
            projectId = mem.projectId,
            onSaved = onSaved
        )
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
                repo.upsertDocumentAndIndex(doc)
                if (projectId != null) {
                    repo.db.projectDao().getById(projectId)?.let { p ->
                        repo.addEdge("PROJECT", p.id, p.name, "DOCUMENT", doc.id, doc.title, "contains_doc")
                    }
                }
                repo.logActivity("DOCUMENT", "Imported document", doc.title, projectId)
                refreshDiagnostics()
                refreshDocumentSearch()
                postMessage("Imported & indexed ${doc.title}")
            }.onFailure { err ->
                postMessage("Import failed: ${err.message}")
            }
        }
    }

    fun createTextDocument(title: String, rawText: String, extension: String = "md", projectId: String? = null) {
        viewModelScope.launch {
            val result = container.documentProcessor.createTextDocument(title, rawText, extension, projectId)
            result.onSuccess { doc ->
                repo.upsertDocumentAndIndex(doc)
                if (projectId != null) {
                    repo.db.projectDao().getById(projectId)?.let { p ->
                        repo.addEdge("PROJECT", p.id, p.name, "DOCUMENT", doc.id, doc.title, "contains_doc")
                    }
                }
                repo.logActivity("DOCUMENT", "Created text document", doc.title, projectId)
                refreshDiagnostics()
                refreshDocumentSearch()
                postMessage("Indexed ${doc.title}")
            }.onFailure { err ->
                postMessage("Failed to create document: ${err.message}")
            }
        }
    }

    fun assignDocumentProject(doc: DocumentEntity, projectId: String?) {
        viewModelScope.launch {
            val updated = doc.copy(projectId = projectId, lastAccessedAt = System.currentTimeMillis())
            repo.upsertDocumentAndIndex(updated)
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
            repo.upsertDocumentAndIndex(updated)
            repo.logActivity("DOCUMENT", "Re-indexed extracted text", doc.title, doc.projectId)
            refreshDocumentSearch()
            postMessage("Re-indexed \"${doc.title}\"")
        }
    }

    fun deleteDocument(doc: DocumentEntity) {
        viewModelScope.launch {
            if (doc.localPath.isNotBlank()) runCatching { java.io.File(doc.localPath).delete() }
            repo.deleteDocumentAndIndex(doc.id)
            repo.db.knowledgeEdgeDao().deleteEdgesForEntity(doc.id)
            _uiState.update { state ->
                state.copy(
                    attachedDocIds = state.attachedDocIds - doc.id,
                    pinnedChunkKeys = state.pinnedChunkKeys.filterNot { it.startsWith("${doc.id}::") }.toSet()
                )
            }
            refreshDiagnostics()
            refreshDocumentSearch()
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
            repo.upsertDocumentAndIndex(doc.copy(memorySaved = true))
            repo.addEdge("DOCUMENT", doc.id, doc.title, "MEMORY", mem.id, mem.title, "extracted_to")
            postMessage("Saved document findings to Memory")
            onSaved?.invoke(mem)
        }
    }

    fun saveDocumentChunkToMemory(
        doc: DocumentEntity,
        chunk: DocumentChunk,
        onSaved: ((MemoryEntity) -> Unit)? = null
    ) {
        viewModelScope.launch {
            val headingSuffix = chunk.headingHint?.let { " ($it)" }.orEmpty()
            val mem = MemoryEntity(
                id = "mem_${UUID.randomUUID()}",
                title = "${doc.title.take(28)} #${chunk.index + 1}$headingSuffix".take(64),
                content = chunk.text.take(1200),
                category = if (doc.projectId != null) "PROJECT" else "KNOWLEDGE",
                classification = "CONFIRMED_FACT",
                tagsCsv = "chunk,document,${doc.fileExtension}",
                projectId = doc.projectId,
                sourceLabel = "Doc Chunk: ${doc.title} #${chunk.index + 1}",
                status = "APPROVED"
            )
            repo.db.memoryDao().upsert(mem)
            repo.addEdge("DOCUMENT", doc.id, doc.title, "MEMORY", mem.id, mem.title, "chunk_to_memory")
            postMessage("Saved chunk #${chunk.index + 1} to Memory")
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

    fun restoreStarterTemplates() {
        viewModelScope.launch {
            repo.restoreStarterTemplates()
            postMessage("Starter benchmark templates loaded")
        }
    }

    fun launchArenaBenchmark(
        title: String,
        promptText: String,
        contenders: List<ArenaContender>
    ) {
        val cleanPrompt = promptText.trim()
        if (cleanPrompt.isEmpty()) {
            postMessage("Prompt cannot be empty.")
            return
        }
        viewModelScope.launch {
            val resolved = if (contenders.size >= 2) {
                contenders.take(3)
            } else {
                buildDefaultArenaContenders(repo.db.providerDao().getAll())
            }
            if (resolved.size < 2) {
                postMessage("Configure at least 2 models to run an Arena benchmark.")
                return@launch
            }
            _uiState.update {
                it.copy(
                    isArenaMode = true,
                    arenaContenders = resolved
                )
            }
            createNewConversation(
                title = "Bench: ${title.take(34)}",
                initialPrompt = cleanPrompt
            )
            postMessage("Benchmarking ${resolved.size} model(s) side-by-side")
        }
    }

    fun resetProviderTelemetry() {
        viewModelScope.launch {
            repo.resetProviderTelemetry()
            postMessage("Provider token counters reset")
        }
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

    // ---- Autonomous Agent Task Runner ----
    fun selectTaskAgent(agentId: String) {
        _selectedTaskAgentId.value = agentId
    }

    fun openTaskRunnerForAgent(agentId: String) {
        _selectedTaskAgentId.value = agentId
        navigateTo(ArenaDestination.TASK_RUNNER)
    }

    fun startAgentTaskRun(
        goal: String,
        agentId: String,
        allowWeb: Boolean,
        allowDocs: Boolean,
        maxSteps: Int,
        requireApproval: Boolean
    ) {
        val cleanGoal = goal.trim()
        if (cleanGoal.isEmpty()) {
            postMessage("Enter a research task goal first.")
            return
        }
        if (allowWeb && !isOnline.value && !allowDocs) {
            postMessage("Offline: enable Local Docs to run offline document research.")
            return
        }

        agentTaskJob?.cancel()
        pendingApprovalDeferred?.cancel()
        pendingApprovalDeferred = null

        agentTaskJob = viewModelScope.launch {
            val provider = resolveTaskRunnerProvider()
            if (provider == null) {
                postMessage("No AI provider configured. Configure one in Routing.")
                return@launch
            }
            val agent = repo.db.agentDao().getById(agentId)
                ?: repo.db.agentDao().getAll().firstOrNull()
            val resolvedAgentName = agent?.name ?: "Research Agent"
            val resolvedInstructions = agent?.instructions
                ?: "Gather verified facts from web sources and local documents, citing URLs and titles."

            val effectiveAllowWeb = allowWeb && isOnline.value
            if (allowWeb && !isOnline.value) {
                postMessage("Offline mode: running with Local Docs only.")
            }

            val completedRun = container.agentRunner.runTask(
                goal = cleanGoal,
                agentId = agent?.id ?: agentId,
                agentName = resolvedAgentName,
                agentInstructions = resolvedInstructions,
                backendLabel = provider.name,
                modelId = provider.modelId,
                allowWeb = effectiveAllowWeb,
                allowDocs = allowDocs,
                maxSteps = maxSteps,
                requireApproval = requireApproval,
                llmComplete = { messages ->
                    val freshProvider = resolveTaskRunnerProvider() ?: provider
                    completeWithRoutingFallback(freshProvider, messages)
                },
                onRequestApproval = {
                    val deferred = CompletableDeferred<Boolean>()
                    pendingApprovalDeferred = deferred
                    try {
                        deferred.await()
                    } finally {
                        if (pendingApprovalDeferred === deferred) {
                            pendingApprovalDeferred = null
                        }
                    }
                },
                onProgress = { snapshot ->
                    _agentTaskRun.value = snapshot
                }
            )

            _recentAgentRuns.update { existing ->
                (listOf(completedRun) + existing.filterNot { it.id == completedRun.id }).take(8)
            }
            if (completedRun.status == AgentRunStatus.COMPLETED) {
                repo.logActivity("AGENT", "Completed autonomous task", cleanGoal.take(60))
                postMessage("Task completed with ${completedRun.sources.size} web source(s) and ${completedRun.matchedDocTitles.size} doc(s)")
            } else if (completedRun.status == AgentRunStatus.FAILED) {
                postMessage(completedRun.errorMessage ?: "Autonomous task failed.")
            }
        }
    }

    fun approveCurrentAgentStep() {
        pendingApprovalDeferred?.complete(true)
    }

    fun skipCurrentAgentStep() {
        pendingApprovalDeferred?.complete(false)
    }

    fun cancelAgentTaskRun() {
        container.aiService.cancelActiveStream()
        pendingApprovalDeferred?.cancel()
        pendingApprovalDeferred = null
        agentTaskJob?.cancel()
        agentTaskJob = null
        _agentTaskRun.update { current ->
            if (current != null && current.status in setOf(
                    AgentRunStatus.PLANNING,
                    AgentRunStatus.RUNNING,
                    AgentRunStatus.PAUSED_APPROVAL,
                    AgentRunStatus.SYNTHESIZING
                )
            ) {
                current.copy(
                    status = AgentRunStatus.CANCELLED,
                    errorMessage = "Run stopped by user.",
                    completedAt = System.currentTimeMillis()
                )
            } else current
        }
        postMessage("Autonomous task stopped")
    }

    fun loadAgentRunSnapshot(run: AgentTaskRun) {
        _agentTaskRun.value = run
    }

    fun saveAgentRunToResearch(run: AgentTaskRun) {
        if (run.finalReport.isBlank()) return
        viewModelScope.launch {
            val item = ResearchItemEntity(
                id = "res_${UUID.randomUUID()}",
                query = run.goal,
                category = "Agent Report",
                summary = run.finalReport,
                keyFindings = buildString {
                    if (run.matchedDocTitles.isNotEmpty()) {
                        append("Local documents: ${run.matchedDocTitles.joinToString(", ")}\n")
                    }
                    if (run.sources.isNotEmpty()) {
                        append(run.sources.joinToString("\n") { "• ${it.title}: ${it.url}" })
                    }
                }.trim(),
                contradictions = "Synthesized by ${run.agentName} via ${run.backendLabel} (${run.modelId}). Verify citations before acting.",
                sourcesJson = webResearch.encodeSourcesJson(run.sources),
                verificationStatus = if (run.sources.size >= 2 || run.matchedDocTitles.isNotEmpty()) "MIXED" else "UNVERIFIED",
                projectId = null
            )
            repo.db.researchDao().upsert(item)
            repo.logActivity("RESEARCH", "Saved agent report", run.goal.take(60))
            _agentTaskRun.update { cur -> if (cur?.id == run.id) cur.copy(savedToResearch = true) else cur }
            _recentAgentRuns.update { list -> list.map { if (it.id == run.id) it.copy(savedToResearch = true) else it } }
            postMessage("Saved report to Research tab")
        }
    }

    fun saveAgentRunToMemory(run: AgentTaskRun) {
        if (run.finalReport.isBlank()) return
        viewModelScope.launch {
            val mem = MemoryEntity(
                id = "mem_${UUID.randomUUID()}",
                title = "Task: ${run.goal.take(40)}",
                content = run.finalReport.take(900),
                category = "KNOWLEDGE",
                classification = "UNVERIFIED",
                tagsCsv = "agent,research",
                sourceLabel = "${run.agentName} (${run.modelId})",
                status = "APPROVED"
            )
            repo.db.memoryDao().upsert(mem)
            repo.logActivity("MEMORY", "Saved agent findings", run.goal.take(60))
            postMessage("Saved report summary to Memory")
        }
    }

    // ---- Voice & Speechify ----
    fun speakText(text: String, label: String = "Arena Studio") {
        speechManager.speak(
            text = text,
            rate = preferences.value.speechRate,
            label = label,
            voiceName = preferences.value.preferredTtsVoiceName
        )
    }

    fun pauseSpeaking() = speechManager.pause()
    fun resumeSpeaking() = speechManager.resume()
    fun togglePlayPauseSpeaking() = speechManager.togglePlayPause()
    fun rewindSpeaking() = speechManager.rewindChars(220)
    fun forwardSpeaking() = speechManager.forwardChars(220)

    fun cycleSpeechRate() {
        val presets = listOf(0.75f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f)
        val cur = preferences.value.speechRate
        val next = presets.firstOrNull { it > cur + 0.04f } ?: presets.first()
        setSpeechRate(next)
    }

    fun selectTtsVoice(voiceName: String) {
        speechManager.selectVoice(voiceName, replayIfActive = true)
        viewModelScope.launch {
            container.preferences.setPreferredTtsVoiceName(voiceName)
        }
    }

    fun previewTtsVoice(voiceName: String, rate: Float) {
        speechManager.previewVoice(voiceName, rate)
    }

    fun refreshTtsVoices() {
        val voices = speechManager.refreshVoices()
        postMessage("Found ${voices.size} installed TTS voice(s)")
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
                repo.rebuildDocumentFtsIndex()
                repo.logActivity("BACKUP", "Restored backup", result.message)
                refreshDiagnostics()
                refreshDocumentSearch()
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

    suspend fun buildChatExportBundle(
        conversationId: String,
        format: ChatExportFormat,
        options: ChatExportOptions
    ): ChatExportBundle? = withContext(Dispatchers.IO) {
        val conversation = repo.db.conversationDao().getById(conversationId) ?: return@withContext null
        val messages = repo.db.messageDao().getForConversation(conversationId)
        val projectMap = repo.db.projectDao().getAll().associateBy { it.id }
        val projectName = conversation.projectId?.let { projectMap[it]?.name }

        val allSummaries = if (options.includeAllThreadSummaries) {
            val allConvos = repo.db.conversationDao().getAll()
            val msgsByConvo = repo.db.messageDao().getAll().groupBy { it.conversationId }
            allConvos.map { c ->
                ChatTranscriptExporter.buildThreadSummary(
                    conversation = c,
                    messages = msgsByConvo[c.id].orEmpty(),
                    projectName = c.projectId?.let { projectMap[it]?.name }
                )
            }
        } else {
            emptyList()
        }

        ChatTranscriptExporter.buildBundle(
            conversation = conversation,
            messages = messages,
            format = format,
            options = options,
            projectName = projectName,
            allThreadSummaries = allSummaries
        )
    }

    fun saveChatExportToUri(uri: Uri, bundle: ChatExportBundle) {
        viewModelScope.launch {
            val outcome = withContext(Dispatchers.IO) {
                runCatching {
                    val bytes = bundle.content.toByteArray(Charsets.UTF_8)
                    val stream = getApplication<Application>().contentResolver.openOutputStream(uri)
                        ?: error("Unable to open destination file.")
                    stream.use { it.write(bytes) }
                    bytes.size
                }
            }
            outcome.onSuccess { byteCount ->
                val sizeLabel = if (byteCount < 1024) "$byteCount B" else "${byteCount / 1024} KB"
                repo.logActivity(
                    "CHAT",
                    "Exported chat transcript",
                    "${bundle.fileName} (${bundle.format.label}, $sizeLabel)"
                )
                postMessage("Saved ${bundle.format.label} export (${bundle.fileName}, $sizeLabel)")
            }.onFailure { err ->
                postMessage("Export failed: ${err.message ?: "unable to save file"}")
            }
        }
    }

    suspend fun buildDocumentExportBundle(docId: String): DocumentExportBundle? = withContext(Dispatchers.IO) {
        val doc = repo.db.documentDao().getAll().firstOrNull { it.id == docId } ?: return@withContext null
        DocumentMarkdownExporter.buildBundle(doc)
    }

    fun saveDocumentExportToUri(uri: Uri, bundle: DocumentExportBundle) {
        viewModelScope.launch {
            val outcome = withContext(Dispatchers.IO) {
                runCatching {
                    val bytes = bundle.content.toByteArray(Charsets.UTF_8)
                    val stream = getApplication<Application>().contentResolver.openOutputStream(uri)
                        ?: error("Unable to open destination file.")
                    stream.use { it.write(bytes) }
                    bytes.size
                }
            }
            outcome.onSuccess { byteCount ->
                val sizeLabel = if (byteCount < 1024) "$byteCount B" else "${byteCount / 1024} KB"
                repo.logActivity("DOCUMENT", "Exported document as Markdown", "${bundle.fileName} ($sizeLabel)")
                postMessage("Saved Markdown export (${bundle.fileName}, $sizeLabel)")
            }.onFailure { err ->
                postMessage("Export failed: ${err.message ?: "unable to save file"}")
            }
        }
    }

    suspend fun compareDocuments(docIds: List<String>): DocumentComparisonReport? = withContext(Dispatchers.IO) {
        val allDocs = repo.db.documentDao().getAll()
        val selected = allDocs.filter { it.id in docIds }
        if (selected.isEmpty()) return@withContext null
        DocumentComparativeEngine.compare(selected)
    }

    fun saveDocumentComparisonToUri(uri: Uri, report: DocumentComparisonReport) {
        viewModelScope.launch {
            val outcome = withContext(Dispatchers.IO) {
                runCatching {
                    val bytes = report.fullMarkdown.toByteArray(Charsets.UTF_8)
                    val stream = getApplication<Application>().contentResolver.openOutputStream(uri)
                        ?: error("Unable to open destination file.")
                    stream.use { it.write(bytes) }
                    bytes.size
                }
            }
            outcome.onSuccess { byteCount ->
                val sizeLabel = if (byteCount < 1024) "$byteCount B" else "${byteCount / 1024} KB"
                repo.logActivity("DOCUMENT", "Exported comparative synthesis report", "${report.title} ($sizeLabel)")
                postMessage("Saved comparative report ($sizeLabel)")
            }.onFailure { err ->
                postMessage("Export failed: ${err.message ?: "unable to save file"}")
            }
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
    fun setSpeechRate(rate: Float) {
        val clamped = rate.coerceIn(0.5f, 2.5f)
        speechManager.updateSpeechRate(clamped, replayIfActive = true)
        viewModelScope.launch { container.preferences.setSpeechRate(clamped) }
    }
    fun setPreferOfflineSpeech(enabled: Boolean) { viewModelScope.launch { container.preferences.setPreferOfflineSpeech(enabled) } }
    fun setColorTheme(theme: String) { viewModelScope.launch { container.preferences.setColorTheme(theme) } }
    fun setRoutingAutoFallbackGemini(enabled: Boolean) { viewModelScope.launch { container.preferences.setRoutingAutoFallbackGemini(enabled) } }
    fun setAgentTaskProviderId(providerId: String) { viewModelScope.launch { container.preferences.setAgentTaskProviderId(providerId) } }

    fun setGlobalInstructionsEnabled(enabled: Boolean) {
        viewModelScope.launch {
            container.preferences.setGlobalInstructionsEnabled(enabled)
            postMessage(if (enabled) "Global system instructions enabled" else "Global system instructions paused")
        }
    }

    fun selectPersonaPreset(presetId: String) {
        viewModelScope.launch {
            val prefs = preferences.value
            val customPersonas = SystemPersonaPresets.parseCustomPresets(prefs.customPersonaPresetsJson)
            val chosen = SystemPersonaPresets.findPreset(presetId, customPersonas)
            container.preferences.setGlobalInstructionsConfig(
                enabled = prefs.globalInstructionsEnabled,
                activePresetId = chosen.id,
                instructions = prefs.globalSystemInstructions
            )
            postMessage("Active persona: ${chosen.name}")
        }
    }

    fun saveGlobalInstructions(presetId: String, instructions: String) {
        viewModelScope.launch {
            val prefs = preferences.value
            container.preferences.setGlobalInstructionsConfig(
                enabled = prefs.globalInstructionsEnabled,
                activePresetId = presetId,
                instructions = instructions
            )
            postMessage("Global instructions saved for all providers")
        }
    }

    fun createCustomPersonaPreset(name: String, instruction: String, shortTag: String) {
        viewModelScope.launch {
            val prefs = preferences.value
            val existing = SystemPersonaPresets.parseCustomPresets(prefs.customPersonaPresetsJson)
            val created = SystemPersonaPresets.createCustomPreset(
                name = name,
                instruction = instruction,
                shortTag = shortTag
            )
            val updated = existing + created
            container.preferences.setCustomPersonaPresetsJson(SystemPersonaPresets.serializeCustomPresets(updated))
            container.preferences.setGlobalInstructionsConfig(
                enabled = true,
                activePresetId = created.id,
                instructions = ""
            )
            postMessage("Saved custom persona: ${created.name}")
        }
    }

    fun deleteCustomPersonaPreset(presetId: String) {
        viewModelScope.launch {
            val prefs = preferences.value
            val remaining = SystemPersonaPresets.parseCustomPresets(prefs.customPersonaPresetsJson)
                .filterNot { it.id == presetId }
            container.preferences.setCustomPersonaPresetsJson(SystemPersonaPresets.serializeCustomPresets(remaining))
            if (prefs.activePersonaPresetId == presetId) {
                container.preferences.setGlobalInstructionsConfig(
                    enabled = prefs.globalInstructionsEnabled,
                    activePresetId = SystemPersonaPresets.DEFAULT_PRESET_ID,
                    instructions = prefs.globalSystemInstructions
                )
            }
            postMessage("Removed custom persona preset")
        }
    }
    fun setPreferredSpeechEngine(key: String) {
        viewModelScope.launch {
            container.preferences.setPreferredSpeechEngine(key)
            val engines = dictationManager.refreshEngines()
            val chosen = com.example.domain.VoiceDictationManager.resolvePreferredEngine(engines, key)
            _uiState.update {
                it.copy(
                    whisperInstalled = engines.any { e -> e.isWhisper },
                    activeSpeechEngineLabel = chosen?.label ?: "System Speech"
                )
            }
        }
    }

    fun refreshSpeechEngines() {
        val engines = dictationManager.refreshEngines()
        val chosen = com.example.domain.VoiceDictationManager.resolvePreferredEngine(
            engines,
            preferences.value.preferredSpeechEngineKey
        )
        _uiState.update {
            it.copy(
                whisperInstalled = engines.any { e -> e.isWhisper },
                activeSpeechEngineLabel = chosen?.label ?: "System Speech"
            )
        }
    }

    fun stopVoiceDictation() = dictationManager.stopListening()
    fun cancelVoiceDictation() = dictationManager.cancel()
    fun clearDictationError() = dictationManager.clearError()

    fun clearAllUserData() {
        viewModelScope.launch {
            repo.clearAllUserData()
            _uiState.update {
                it.copy(
                    selectedConversationId = null,
                    selectedProjectId = null,
                    attachedDocIds = emptySet(),
                    pinnedChunkKeys = emptySet()
                )
            }
            _activeMessages.value = emptyList()
            _documentSearchResults.value = emptyList()
            val (vecs, stats) = container.vectorStore.rebuildAndPersist(emptyList())
            _memoryVectors.value = vecs
            _vectorIndexStats.value = stats
            lastVectorSignature = 0
            val (docSnap, docStats) = container.documentEmbeddingIndex.rebuildAndPersist(emptyList())
            _docEmbeddingSnapshot.value = docSnap
            _docEmbeddingStats.value = docStats
            lastDocEmbeddingSignature = 0
            refreshDiagnostics()
            postMessage("All local user data deleted")
        }
    }

    fun refreshAfterVaultRestore() {
        viewModelScope.launch {
            val allMems = repo.db.memoryDao().getAll()
            val cached = container.vectorStore.loadVectors()
            if (cached.isNotEmpty() && allMems.all { it.id in cached.keys }) {
                _memoryVectors.value = cached
                _vectorIndexStats.value = container.vectorStore.readStats(cached.size)
            } else {
                val (vecs, stats) = container.vectorStore.rebuildAndPersist(allMems)
                _memoryVectors.value = vecs
                _vectorIndexStats.value = stats
            }
            lastVectorSignature = computeMemoriesSignature(allMems)
            val allDocs = repo.db.documentDao().getAll()
            val (docSnap, docStats) = container.documentEmbeddingIndex.rebuildAndPersist(allDocs)
            _docEmbeddingSnapshot.value = docSnap
            _docEmbeddingStats.value = docStats
            lastDocEmbeddingSignature = computeDocsSignature(allDocs)
            refreshDocumentSearch()
            refreshDiagnostics()
        }
    }

    override fun onCleared() {
        pendingApprovalDeferred?.cancel()
        agentTaskJob?.cancel()
        container.aiService.cancelActiveStream()
        container.connectivity.unregister()
        dictationManager.release()
        speechManager.release()
        super.onCleared()
    }
}
