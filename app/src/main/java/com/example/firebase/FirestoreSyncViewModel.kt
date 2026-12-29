package com.example.firebase

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.local.MemoryEntity
import com.example.domain.PersistentVectorStore
import com.example.domain.VaultExportScope
import com.example.domain.VaultImportMode
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

sealed interface CloudUiState<out T> {
    data object Loading : CloudUiState<Nothing>
    data class Success<T>(val data: T) : CloudUiState<T>
    data class Error(val message: String) : CloudUiState<Nothing>
}

class FirestoreSyncViewModel(
    private val repository: FirestoreSyncRepository,
    private val currentUserId: String,
    private val displayName: String,
    private val vectorStore: PersistentVectorStore? = null
) : ViewModel() {

    private companion object {
        const val TAG = "FirestoreSyncVM"
        const val STOP_TIMEOUT_MILLIS = 5000L
    }

    private val _isSyncing = MutableStateFlow(false)
    val isSyncing: StateFlow<Boolean> = _isSyncing.asStateFlow()

    private val _isVaultBusy = MutableStateFlow(false)
    val isVaultBusy: StateFlow<Boolean> = _isVaultBusy.asStateFlow()

    private val _lastSyncMessage = MutableStateFlow<String?>(null)
    val lastSyncMessage: StateFlow<String?> = _lastSyncMessage.asStateFlow()

    val encryptedVaults: StateFlow<List<EncryptedVaultManifest>> = repository.observeEncryptedVaults(currentUserId)
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            Log.w(TAG, "Error observing encrypted Firestore vaults", firestoreError ?: error)
            emit(emptyList())
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
            initialValue = emptyList()
        )

    val cloudMemories: StateFlow<List<CloudMemory>> = repository.observeCloudMemories(currentUserId)
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            Log.w(TAG, "Error observing Firestore memories", firestoreError ?: error)
            emit(emptyList())
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
            initialValue = emptyList()
        )

    val syncState: StateFlow<CloudUiState<CloudSyncCounts>> = combine(
        repository.observeProfile(currentUserId),
        repository.observeCloudProjects(currentUserId),
        repository.observeCloudMemories(currentUserId),
        repository.observeCloudConversations(currentUserId)
    ) { profile, projects, memories, convos ->
        CloudUiState.Success(
            CloudSyncCounts(
                projects = projects.size,
                memories = memories.size,
                conversations = convos.size,
                lastSyncNote = profile?.lastSyncNote.orEmpty()
            )
        ) as CloudUiState<CloudSyncCounts>
    }.catch { error ->
        val firestoreError = generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
        if (firestoreError == null && error is CancellationException) throw error
        val rootError = firestoreError ?: error
        Log.w(TAG, "Error observing Firestore workspace", rootError)
        emit(CloudUiState.Error(rootError.message ?: "Failed to observe cloud workspace"))
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
        initialValue = CloudUiState.Loading
    )

    init {
        viewModelScope.launch {
            repository.ensureUserProfile(displayName)
        }
    }

    fun cloudDocIdFor(localId: String): String = repository.sanitizeDocId(localId)

    fun syncMemory(memory: MemoryEntity, onMessage: (String) -> Unit = {}) {
        viewModelScope.launch {
            val result = repository.upsertCloudMemory(memory)
            result.onFailure { err ->
                val msg = "Cloud memory sync failed: ${err.localizedMessage ?: "Permission or network error"}"
                _lastSyncMessage.value = msg
                onMessage(msg)
            }
        }
    }

    fun deleteCloudMemory(memoryId: String, onMessage: (String) -> Unit = {}) {
        viewModelScope.launch {
            val result = repository.deleteCloudMemory(memoryId)
            result.onFailure { err ->
                val msg = "Cloud memory delete failed: ${err.localizedMessage ?: "Permission or network error"}"
                _lastSyncMessage.value = msg
                onMessage(msg)
            }
        }
    }

    fun syncMemoriesBidirectional(onMessage: (String) -> Unit = {}) {
        if (_isSyncing.value) return
        viewModelScope.launch {
            _isSyncing.value = true
            val result = repository.syncMemoriesBidirectional()
            val msg = result.fold(
                onSuccess = { it },
                onFailure = { err -> "Memory sync failed: ${err.localizedMessage ?: "Permission or network error"}" }
            )
            _lastSyncMessage.value = msg
            _isSyncing.value = false
            onMessage(msg)
        }
    }

    fun pushToCloud(onMessage: (String) -> Unit = {}) {
        if (_isSyncing.value) return
        viewModelScope.launch {
            _isSyncing.value = true
            val result = repository.pushLocalWorkspaceToCloud(displayName)
            val msg = result.fold(
                onSuccess = { it },
                onFailure = { err -> "Cloud push failed: ${err.localizedMessage ?: "Permission or network error"}" }
            )
            _lastSyncMessage.value = msg
            _isSyncing.value = false
            onMessage(msg)
        }
    }

    fun pullFromCloud(onMessage: (String) -> Unit = {}) {
        if (_isSyncing.value) return
        viewModelScope.launch {
            _isSyncing.value = true
            val result = repository.pullCloudWorkspaceToLocal()
            val msg = result.fold(
                onSuccess = { it },
                onFailure = { err -> "Cloud pull failed: ${err.localizedMessage ?: "Permission or network error"}" }
            )
            _lastSyncMessage.value = msg
            _isSyncing.value = false
            onMessage(msg)
        }
    }

    fun exportEncryptedVault(
        label: String,
        scope: VaultExportScope,
        passphrase: String,
        onComplete: (Boolean, String) -> Unit
    ) {
        if (_isVaultBusy.value) return
        val store = vectorStore ?: run {
            onComplete(false, "Local vector store is not initialized.")
            return
        }
        viewModelScope.launch {
            _isVaultBusy.value = true
            val result = repository.exportEncryptedVaultToCloud(
                label = label,
                scope = scope,
                passphrase = passphrase,
                vectorStore = store
            )
            _isVaultBusy.value = false
            result.fold(
                onSuccess = { msg ->
                    _lastSyncMessage.value = msg
                    onComplete(true, msg)
                },
                onFailure = { err ->
                    val msg = err.localizedMessage ?: "Encrypted export failed."
                    _lastSyncMessage.value = msg
                    onComplete(false, msg)
                }
            )
        }
    }

    fun importEncryptedVault(
        vaultId: String,
        passphrase: String,
        mode: VaultImportMode,
        onRestored: () -> Unit = {},
        onComplete: (Boolean, String) -> Unit
    ) {
        if (_isVaultBusy.value) return
        val store = vectorStore ?: run {
            onComplete(false, "Local vector store is not initialized.")
            return
        }
        viewModelScope.launch {
            _isVaultBusy.value = true
            val result = repository.importEncryptedVaultFromCloud(
                vaultId = vaultId,
                passphrase = passphrase,
                mode = mode,
                vectorStore = store
            )
            _isVaultBusy.value = false
            result.fold(
                onSuccess = { msg ->
                    _lastSyncMessage.value = msg
                    onRestored()
                    onComplete(true, msg)
                },
                onFailure = { err ->
                    val msg = err.localizedMessage ?: "Encrypted import failed."
                    _lastSyncMessage.value = msg
                    onComplete(false, msg)
                }
            )
        }
    }

    fun renameEncryptedVault(
        vaultId: String,
        newLabel: String,
        onComplete: (Boolean, String) -> Unit = { _, _ -> }
    ) {
        viewModelScope.launch {
            val result = repository.renameEncryptedVault(vaultId, newLabel)
            result.fold(
                onSuccess = { onComplete(true, "Snapshot renamed") },
                onFailure = { err -> onComplete(false, err.localizedMessage ?: "Rename failed.") }
            )
        }
    }

    fun deleteEncryptedVault(
        vaultId: String,
        onComplete: (Boolean, String) -> Unit = { _, _ -> }
    ) {
        if (_isVaultBusy.value) return
        viewModelScope.launch {
            _isVaultBusy.value = true
            val result = repository.deleteEncryptedVault(vaultId)
            _isVaultBusy.value = false
            result.fold(
                onSuccess = { onComplete(true, "Encrypted snapshot deleted from Firestore") },
                onFailure = { err -> onComplete(false, err.localizedMessage ?: "Delete failed.") }
            )
        }
    }
}
