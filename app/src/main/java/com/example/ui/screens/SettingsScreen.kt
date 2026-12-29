package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.local.ProviderEntity
import com.example.firebase.CloudUiState
import com.example.firebase.FirestoreSyncViewModel
import com.example.ui.ArenaViewModel
import com.example.ui.components.*
import com.example.ui.navigation.ArenaDestination
import com.example.ui.theme.*

@Composable
fun SettingsScreen(
    viewModel: ArenaViewModel,
    onExportBackupRequest: (encryptedPassphrase: String?) -> Unit,
    onImportBackupRequest: (passphrase: String?) -> Unit,
    onOpenTtsSettings: () -> Unit = {},
    modifier: Modifier = Modifier,
    syncViewModel: FirestoreSyncViewModel? = null,
    signedInDisplayName: String? = null,
    signedInEmail: String? = null,
    onSignOutClick: (() -> Unit)? = null
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val isOnline by viewModel.isOnline.collectAsStateWithLifecycle()
    val prefs by viewModel.preferences.collectAsStateWithLifecycle()
    val providers by viewModel.providers.collectAsStateWithLifecycle()
    val queuedMessages by viewModel.queuedMessages.collectAsStateWithLifecycle()
    val localModels by viewModel.localModelCatalog.collectAsStateWithLifecycle()
    val cloudState by (syncViewModel?.syncState?.collectAsStateWithLifecycle() ?: remember { mutableStateOf(CloudUiState.Loading) })
    val isSyncing by (syncViewModel?.isSyncing?.collectAsStateWithLifecycle() ?: remember { mutableStateOf(false) })
    val memories by viewModel.memories.collectAsStateWithLifecycle()
    val documents by viewModel.documents.collectAsStateWithLifecycle()
    val emptyVaultsFlow = remember { kotlinx.coroutines.flow.MutableStateFlow(emptyList<com.example.firebase.EncryptedVaultManifest>()) }
    val encryptedVaults by (syncViewModel?.encryptedVaults ?: emptyVaultsFlow).collectAsStateWithLifecycle()

    var editingProvider by remember { mutableStateOf<ProviderEntity?>(null) }
    var showProviderDialog by remember { mutableStateOf(false) }
    var showExportPassDialog by remember { mutableStateOf(false) }
    var showImportPassDialog by remember { mutableStateOf(false) }
    var showCloudVault by remember { mutableStateOf(false) }
    var showClearConfirm by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = modifier.fillMaxSize().background(ArenaBackground),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (syncViewModel != null) {
            item {
                SectionHeader(
                    title = "Firebase Cloud Sync",
                    subtitle = signedInEmail?.takeIf { it.isNotBlank() } ?: "Google account connected"
                )
                Spacer(modifier = Modifier.height(6.dp))
                ArenaCard(borderColor = ArenaAccent.copy(alpha = 0.45f)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                signedInDisplayName ?: "Arena Studio Account",
                                style = MaterialTheme.typography.titleSmall,
                                color = ArenaTextPrimary
                            )
                            Text(
                                signedInEmail ?: "Authenticated via Google",
                                style = MaterialTheme.typography.labelSmall,
                                color = ArenaTextSecondary
                            )
                        }
                        if (onSignOutClick != null) {
                            OutlinedButton(
                                onClick = onSignOutClick,
                                modifier = Modifier.testTag("sign_out_btn"),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = ArenaError)
                            ) {
                                Text("Sign Out")
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    when (val state = cloudState) {
                        is CloudUiState.Loading -> {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = ArenaAccent)
                                Text("Connecting to Firestore…", style = MaterialTheme.typography.bodySmall, color = ArenaTextSecondary)
                            }
                        }
                        is CloudUiState.Success -> {
                            val counts = state.data
                            Text(
                                "Cloud workspace: ${counts.projects} project(s) • ${counts.memories} memor(ies) • ${counts.conversations} chat(s)",
                                style = MaterialTheme.typography.bodySmall,
                                color = ArenaTextPrimary
                            )
                            if (counts.lastSyncNote.isNotBlank()) {
                                Text(
                                    "Last sync: ${counts.lastSyncNote}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = ArenaAccent
                                )
                            }
                        }
                        is CloudUiState.Error -> {
                            Text(
                                state.message,
                                style = MaterialTheme.typography.bodySmall,
                                color = ArenaError
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        Button(
                            onClick = { syncViewModel.pushToCloud { msg -> viewModel.postMessage(msg) } },
                            enabled = !isSyncing && isOnline,
                            modifier = Modifier.weight(1f).testTag("push_to_cloud_btn"),
                            colors = ButtonDefaults.buttonColors(containerColor = ArenaAccent, contentColor = ArenaOnAccent)
                        ) {
                            Text(if (isSyncing) "Syncing…" else "Push to Cloud")
                        }
                        OutlinedButton(
                            onClick = { syncViewModel.pullFromCloud { msg -> viewModel.postMessage(msg) } },
                            enabled = !isSyncing && isOnline,
                            modifier = Modifier.weight(1f).testTag("pull_from_cloud_btn")
                        ) {
                            Text("Pull to Local")
                        }
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = { showCloudVault = true },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("settings_encrypted_vault_btn")
                    ) {
                        Icon(Icons.Rounded.EnhancedEncryption, contentDescription = null, modifier = Modifier.size(18.dp), tint = ArenaAccent)
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Encrypted Vectors & Doc Index (${encryptedVaults.size})")
                    }
                }
            }
        }

        // Phase 1 Technical Feasibility Summary
        item {
            ArenaCard(borderColor = ArenaAccent.copy(alpha = 0.4f)) {
                Text("Phase 1 Technical Feasibility Summary", style = MaterialTheme.typography.titleMedium, color = ArenaAccent)
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    "• Arena.ai Official API: Verified public OpenAI-compatible gateway at https://api.arena.ai/v1 (/models, /chat/completions, SSE streaming, Bearer auth from platform.arena.ai, model arena-auto). Rate limits reported up to 4,800 RPM / 4M TPM with 429 Retry-After.\n" +
                        "• Speechify Android: Direct ACTION_SEND intent targeting com.cliffweitzman.speechify2 with automatic Android Sharesheet fallback + built-in offline TextToSpeech.\n" +
                        "• Target Device (Redmi Note 10 Pro / Android 13): Snapdragon 732G, 6/8GB RAM, Adreno 618. Cloud APIs or LAN Ollama/LM Studio are recommended; on-device models should stay at 1B–1.5B INT4/Q4_K_M.\n" +
                        "• Build Environment: Native Kotlin/Compose/Room project with encrypted Keystore credential storage and zero hardcoded API keys.",
                    style = MaterialTheme.typography.bodySmall,
                    color = ArenaTextSecondary
                )
            }
        }

        // AI Providers
        item {
            SectionHeader(
                title = "AI Providers",
                subtitle = "Keys encrypted via Android Keystore (AES-256-GCM)",
                actionLabel = "+ Add",
                onAction = { editingProvider = null; showProviderDialog = true }
            )
            Spacer(modifier = Modifier.height(6.dp))
            OutlinedButton(
                onClick = { viewModel.navigateTo(ArenaDestination.ROUTING) },
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("settings_open_routing_btn")
            ) {
                Icon(Icons.Rounded.AltRoute, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Open Multi-Provider Routing (Gemini / OpenAI / Anthropic)")
            }
        }
        items(providers, key = { it.id }) { p ->
            val hasKey = p.providerType == "LOCAL_NETWORK" || p.providerType == "FIREBASE_AI_LOGIC" || p.encryptedApiKey.isNotBlank()
            ArenaCard(
                borderColor = if (p.isActive) ArenaAccent else ArenaBorder
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Top
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(p.name, style = MaterialTheme.typography.titleSmall, color = ArenaTextPrimary)
                        Text(p.baseUrl, style = MaterialTheme.typography.labelSmall, color = ArenaTextSecondary)
                        Text("Model: ${p.modelId} • Temp ${String.format("%.2f", p.temperature)}", style = MaterialTheme.typography.labelSmall, color = ArenaAccent)
                    }
                    StatusPill(
                        if (p.isActive) "Active" else if (hasKey) "Ready" else "No key",
                        if (p.isActive) ArenaSuccess else if (hasKey) ArenaInfo else ArenaWarning,
                        if (p.isActive) ArenaSuccessContainer else if (hasKey) ArenaInfoContainer else ArenaWarningContainer
                    )
                }
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    "Status: ${p.lastStatus} • ${p.requestCount} req • ${p.totalInputTokens + p.totalOutputTokens} tok",
                    style = MaterialTheme.typography.labelSmall,
                    color = ArenaTextTertiary
                )
                Spacer(modifier = Modifier.height(6.dp))
                Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (!p.isActive) {
                        TextButton(onClick = { viewModel.activateProvider(p.id) }) { Text("Activate", color = ArenaSuccess) }
                    }
                    TextButton(
                        onClick = { viewModel.testProviderConnection(p) },
                        enabled = !uiState.isTestingProvider
                    ) { Text(if (uiState.isTestingProvider) "Testing…" else "Test & fetch models", color = ArenaInfo) }
                    TextButton(onClick = { editingProvider = p; showProviderDialog = true }) { Text("Configure", color = ArenaAccent) }
                    if (p.id != "prov_arena_api" && p.id != "prov_firebase_ai" && p.id != "prov_anthropic") {
                        IconButton(onClick = { viewModel.deleteProvider(p) }) {
                            Icon(Icons.Outlined.DeleteOutline, contentDescription = "Delete provider", tint = ArenaError, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        }

        // Offline Queue
        item {
            SectionHeader(title = "Offline Queue (${queuedMessages.size})", subtitle = "Saved locally; never auto-sent without permission")
        }
        if (queuedMessages.isEmpty()) {
            item {
                ArenaCard {
                    Text("No queued offline messages.", style = MaterialTheme.typography.bodySmall, color = ArenaTextSecondary)
                }
            }
        } else {
            items(queuedMessages, key = { it.id }) { qm ->
                ArenaCard(borderColor = ArenaWarning.copy(alpha = 0.45f)) {
                    Text(qm.content, style = MaterialTheme.typography.bodySmall, color = ArenaTextPrimary, maxLines = 3)
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { viewModel.sendQueuedMessageNow(qm) },
                            enabled = isOnline,
                            colors = ButtonDefaults.buttonColors(containerColor = ArenaWarning, contentColor = ArenaOnAccent)
                        ) { Text(if (isOnline) "Send now" else "Offline") }
                        TextButton(onClick = { viewModel.openConversation(qm.conversationId) }) { Text("Open chat") }
                    }
                }
            }
        }

        // Local AI Feasibility Catalog
        item {
            SectionHeader(
                title = "Local AI Model Catalog",
                subtitle = "Resource-aware guide — no automatic downloads"
            )
        }
        items(localModels, key = { it.id }) { m ->
            val (color, bg) = when (m.compatibilityStatus) {
                "USABLE_6GB" -> ArenaSuccess to ArenaSuccessContainer
                "RECOMMENDED_8GB" -> ArenaWarning to ArenaWarningContainer
                else -> ArenaError to ArenaErrorContainer
            }
            ArenaCard {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Top) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("${m.name} (${m.parameterSize})", style = MaterialTheme.typography.titleSmall, color = ArenaTextPrimary)
                        Text("${m.runtime} • ${m.quantization} • ~${m.fileSizeMb} MB • ≥${m.minRamGb} GB RAM", style = MaterialTheme.typography.labelSmall, color = ArenaAccent)
                    }
                    StatusPill(m.compatibilityStatus.replace('_', ' '), color, bg)
                }
                Spacer(modifier = Modifier.height(4.dp))
                Text(m.notes, style = MaterialTheme.typography.bodySmall, color = ArenaTextSecondary)
            }
        }

        // Memory, Privacy & Voice Toggles
        item {
            SectionHeader(title = "Memory, Privacy & Voice")
            Spacer(modifier = Modifier.height(6.dp))
            ArenaCard {
                Text("App Color Theme", style = MaterialTheme.typography.labelMedium, color = ArenaTextPrimary)
                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    val themes = listOf(
                        "arena_dark" to "Arena Dark",
                        "emerald" to "Emerald Mint",
                        "sunset" to "Sunset Purple",
                        "ocean" to "Ocean Blue"
                    )
                    themes.forEach { (key, label) ->
                        FilterChip(
                            selected = prefs.colorTheme == key,
                            onClick = { viewModel.setColorTheme(key) },
                            label = { Text(label) },
                            modifier = Modifier.testTag("settings_theme_$key")
                        )
                    }
                }
                Spacer(modifier = Modifier.height(10.dp))
                HorizontalDivider(color = ArenaBorder.copy(alpha = 0.5f))
                Spacer(modifier = Modifier.height(6.dp))
                SettingToggleRow("Extract memory candidates", "Suggests preferences/decisions for review", prefs.autoExtractMemoryCandidates, viewModel::setAutoExtractMemory)
                HorizontalDivider(color = ArenaBorder.copy(alpha = 0.5f))
                SettingToggleRow("Include global memories", "Inject personal/professional memories in chats", prefs.includeGlobalMemoriesInContext, viewModel::setIncludeGlobalMemories)
                HorizontalDivider(color = ArenaBorder.copy(alpha = 0.5f))
                SettingToggleRow("Auto-include matched documents", "Inject relevant document excerpts automatically", prefs.includeDocumentsInContext, viewModel::setIncludeDocuments)
                HorizontalDivider(color = ArenaBorder.copy(alpha = 0.5f))
                SettingToggleRow("Default Private Mode", "Isolate new conversations from memory", prefs.defaultPrivateMode, viewModel::setDefaultPrivateMode)
                HorizontalDivider(color = ArenaBorder.copy(alpha = 0.5f))
                SettingToggleRow("Queue prompts when offline", "Store unsent messages locally until online", prefs.autoQueueWhenOffline, viewModel::setAutoQueueOffline)
                HorizontalDivider(color = ArenaBorder.copy(alpha = 0.5f))
                Spacer(modifier = Modifier.height(8.dp))
                Text("TTS Speech Rate: ${String.format("%.2f", prefs.speechRate)}x", style = MaterialTheme.typography.labelMedium, color = ArenaTextPrimary)
                Slider(value = prefs.speechRate.coerceIn(0.5f, 2.5f), onValueChange = viewModel::setSpeechRate, valueRange = 0.5f..2.5f)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (prefs.preferredTtsVoiceName.isBlank()) {
                            "Voice: System default"
                        } else {
                            "Voice: ${prefs.preferredTtsVoiceName.substringAfterLast('-').substringAfterLast('#')}"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = ArenaInfo,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(
                        onClick = onOpenTtsSettings,
                        modifier = Modifier.testTag("settings_choose_tts_voice_btn")
                    ) {
                        Icon(Icons.Rounded.RecordVoiceOver, contentDescription = null, modifier = Modifier.size(16.dp), tint = ArenaAccent)
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Choose Voice", color = ArenaAccent)
                    }
                }
                Text(
                    "Speechify app status: ${if (uiState.speechifyInstalled) "Installed (direct intent enabled)" else "Not detected (Android Sharesheet fallback active)"}",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (uiState.speechifyInstalled) ArenaSuccess else ArenaTextSecondary
                )
                Spacer(modifier = Modifier.height(10.dp))
                HorizontalDivider(color = ArenaBorder.copy(alpha = 0.5f))
                Spacer(modifier = Modifier.height(8.dp))
                val speechEngines by viewModel.speechEngines.collectAsStateWithLifecycle()
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Voice Dictation (Whisper)", style = MaterialTheme.typography.labelMedium, color = ArenaTextPrimary)
                    TextButton(onClick = { viewModel.refreshSpeechEngines() }) {
                        Text("Rescan", color = ArenaInfo)
                    }
                }
                Text(
                    text = if (uiState.whisperInstalled) {
                        "Whisper detected on device • Active engine: ${uiState.activeSpeechEngineLabel}"
                    } else {
                        "Whisper app not detected yet • Using: ${uiState.activeSpeechEngineLabel}"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = if (uiState.whisperInstalled) ArenaSuccess else ArenaTextSecondary
                )
                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    FilterChip(
                        selected = prefs.preferredSpeechEngineKey.isBlank(),
                        onClick = { viewModel.setPreferredSpeechEngine("") },
                        label = { Text("Auto (Prefer Whisper)") },
                        modifier = Modifier.testTag("settings_speech_engine_auto")
                    )
                    speechEngines.forEach { engine ->
                        FilterChip(
                            selected = prefs.preferredSpeechEngineKey == engine.key,
                            onClick = { viewModel.setPreferredSpeechEngine(engine.key) },
                            label = {
                                Text(if (engine.isWhisper) "★ ${engine.label}" else engine.label)
                            }
                        )
                    }
                }
                SettingToggleRow(
                    "Prefer offline speech / Whisper",
                    "Passes EXTRA_PREFER_OFFLINE when dictating into chat",
                    prefs.preferOfflineSpeech,
                    viewModel::setPreferOfflineSpeech
                )
            }
        }

        // Backup, Restore & Integrity
        item {
            SectionHeader(title = "Backup, Restore & Security")
            Spacer(modifier = Modifier.height(6.dp))
            ArenaCard {
                Text("Last backup: ${formatTimestamp(prefs.lastBackupTimestamp)}", style = MaterialTheme.typography.labelSmall, color = ArenaTextSecondary)
                Text("Integrity check: ${prefs.lastIntegrityCheckResult}", style = MaterialTheme.typography.labelSmall, color = ArenaInfo)
                Spacer(modifier = Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    Button(
                        onClick = { onExportBackupRequest(null) },
                        modifier = Modifier.weight(1f).testTag("export_json_btn"),
                        colors = ButtonDefaults.buttonColors(containerColor = ArenaSecondarySurface, contentColor = ArenaTextPrimary)
                    ) { Text("Export JSON") }
                    Button(
                        onClick = { showExportPassDialog = true },
                        modifier = Modifier.weight(1f).testTag("export_encrypted_btn"),
                        colors = ButtonDefaults.buttonColors(containerColor = ArenaAccent, contentColor = ArenaOnAccent)
                    ) { Text("Encrypted .bak") }
                }
                Spacer(modifier = Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(onClick = { showImportPassDialog = true }, modifier = Modifier.weight(1f)) { Text("Restore backup") }
                    OutlinedButton(onClick = viewModel::runIntegrityCheck, modifier = Modifier.weight(1f)) { Text("Verify SQLite") }
                }
                Spacer(modifier = Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(onClick = viewModel::clearPrivateSessions, modifier = Modifier.weight(1f)) { Text("Clear private chats") }
                    OutlinedButton(
                        onClick = { showClearConfirm = true },
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = ArenaError)
                    ) { Text("Delete all data") }
                }
            }
        }

        // Device Diagnostics
        item {
            ArenaCard {
                Text("Device & Storage Diagnostics", style = MaterialTheme.typography.titleSmall, color = ArenaTextPrimary)
                Spacer(modifier = Modifier.height(6.dp))
                val dh = uiState.deviceHealth
                val sm = uiState.storageMetrics
                Text(
                    "Device: ${dh.modelName} (Android ${dh.androidVersion})\n" +
                        "RAM: ${dh.availableRamMb} MB free / ${dh.totalRamMb} MB total${if (dh.isLowRam) " (LOW RAM)" else ""}\n" +
                        "SQLite DB: ${formatBytes(sm.databaseBytes)} • Documents: ${formatBytes(sm.documentsBytes)}\n" +
                        "Device free storage: ${formatBytes(sm.deviceFreeBytes)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = ArenaTextSecondary
                )
            }
        }
        item { Spacer(modifier = Modifier.height(16.dp)) }
    }

    if (showProviderDialog) {
        val masked = editingProvider?.let { viewModel.vault.maskKey(viewModel.vault.decryptSecret(it.encryptedApiKey)) } ?: "Not configured"
        ProviderEditorDialog(
            existing = editingProvider,
            maskedCurrentKey = masked,
            onSave = { name, type, url, key, model, ctx, maxOut, temp, topP, stream, active ->
                viewModel.saveProvider(editingProvider, name, type, url, key, model, ctx, maxOut, temp, topP, stream, active)
            },
            onDismiss = { showProviderDialog = false }
        )
    }

    if (showExportPassDialog) {
        PassphraseDialog(
            title = "Encrypt Backup Archive",
            description = "Creates an AES-256-GCM encrypted .arenabak file (PBKDF2-SHA256) including your API keys. Minimum 6 characters.",
            confirmLabel = "Export Encrypted",
            allowBlank = false,
            onConfirm = { phrase -> onExportBackupRequest(phrase) },
            onDismiss = { showExportPassDialog = false }
        )
    }

    if (showImportPassDialog) {
        PassphraseDialog(
            title = "Restore Backup",
            description = "Leave passphrase blank for plain JSON backups, or enter your passphrase for encrypted .arenabak archives.",
            confirmLabel = "Choose File",
            allowBlank = true,
            onConfirm = { phrase -> onImportBackupRequest(phrase) },
            onDismiss = { showImportPassDialog = false }
        )
    }

    if (showClearConfirm) {
        AlertDialog(
            onDismissRequest = { showClearConfirm = false },
            containerColor = ArenaPrimarySurface,
            title = { Text("Delete all local data?", color = ArenaError) },
            text = { Text("This permanently deletes all conversations, memories, projects, documents, research, tasks, and decisions. Provider presets remain intact.", style = MaterialTheme.typography.bodySmall, color = ArenaTextSecondary) },
            confirmButton = {
                Button(
                    onClick = { viewModel.clearAllUserData(); showClearConfirm = false },
                    colors = ButtonDefaults.buttonColors(containerColor = ArenaError, contentColor = ArenaOnAccent)
                ) { Text("Delete everything") }
            },
            dismissButton = { TextButton(onClick = { showClearConfirm = false }) { Text("Cancel") } }
        )
    }

    if (showCloudVault && syncViewModel != null) {
        EncryptedCloudVaultDialog(
            syncViewModel = syncViewModel,
            isOnline = isOnline,
            localMemoryCount = memories.size,
            localDocumentCount = documents.size,
            initialScope = com.example.domain.VaultExportScope.BOTH,
            initialTab = if (encryptedVaults.isNotEmpty() && memories.isEmpty() && documents.isEmpty()) 1 else 0,
            onRestored = { viewModel.refreshAfterVaultRestore() },
            onPostMessage = { viewModel.postMessage(it) },
            onDismiss = { showCloudVault = false }
        )
    }
}

@Composable
private fun SettingToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, color = ArenaTextPrimary)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = ArenaTextSecondary)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
