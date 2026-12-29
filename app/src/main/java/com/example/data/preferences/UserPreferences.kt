package com.example.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.arenaDataStore: DataStore<Preferences> by preferencesDataStore(name = "arena_studio_prefs")

data class StudioPreferences(
    val autoExtractMemoryCandidates: Boolean = true,
    val autoQueueWhenOffline: Boolean = true,
    val autoSendQueueOnReconnect: Boolean = false,
    val defaultPrivateMode: Boolean = false,
    val speechRate: Float = 1.0f,
    val includeGlobalMemoriesInContext: Boolean = true,
    val includeDocumentsInContext: Boolean = true,
    val lastBackupTimestamp: Long = 0L,
    val lastIntegrityCheckTimestamp: Long = 0L,
    val lastIntegrityCheckResult: String = "Not yet run",
    val feasibilityBannerDismissed: Boolean = false,
    val preferredSpeechEngineKey: String = "",
    val preferOfflineSpeech: Boolean = true,
    val routingAutoFallbackGemini: Boolean = false,
    val agentTaskProviderId: String = "",
    val preferredTtsVoiceName: String = "",
    val globalInstructionsEnabled: Boolean = true,
    val activePersonaPresetId: String = "default",
    val globalSystemInstructions: String = "",
    val customPersonaPresetsJson: String = "",
    val colorTheme: String = "arena_dark"
)

class UserPreferencesRepository(private val context: Context) {

    private object Keys {
        val AUTO_EXTRACT_MEMORY = booleanPreferencesKey("auto_extract_memory")
        val AUTO_QUEUE_OFFLINE = booleanPreferencesKey("auto_queue_offline")
        val AUTO_SEND_QUEUE = booleanPreferencesKey("auto_send_queue")
        val DEFAULT_PRIVATE_MODE = booleanPreferencesKey("default_private_mode")
        val SPEECH_RATE = floatPreferencesKey("speech_rate")
        val INCLUDE_GLOBAL_MEMORIES = booleanPreferencesKey("include_global_memories")
        val INCLUDE_DOCUMENTS = booleanPreferencesKey("include_documents")
        val LAST_BACKUP_TS = longPreferencesKey("last_backup_ts")
        val LAST_INTEGRITY_TS = longPreferencesKey("last_integrity_ts")
        val LAST_INTEGRITY_RESULT = androidx.datastore.preferences.core.stringPreferencesKey("last_integrity_result")
        val FEASIBILITY_DISMISSED = booleanPreferencesKey("feasibility_dismissed")
        val PREFERRED_SPEECH_ENGINE = androidx.datastore.preferences.core.stringPreferencesKey("preferred_speech_engine")
        val PREFER_OFFLINE_SPEECH = booleanPreferencesKey("prefer_offline_speech")
        val ROUTING_AUTO_FALLBACK_GEMINI = booleanPreferencesKey("routing_auto_fallback_gemini")
        val AGENT_TASK_PROVIDER_ID = androidx.datastore.preferences.core.stringPreferencesKey("agent_task_provider_id")
        val PREFERRED_TTS_VOICE = androidx.datastore.preferences.core.stringPreferencesKey("preferred_tts_voice")
        val GLOBAL_INSTRUCTIONS_ENABLED = booleanPreferencesKey("global_instructions_enabled")
        val ACTIVE_PERSONA_PRESET_ID = androidx.datastore.preferences.core.stringPreferencesKey("active_persona_preset_id")
        val GLOBAL_SYSTEM_INSTRUCTIONS = androidx.datastore.preferences.core.stringPreferencesKey("global_system_instructions")
        val CUSTOM_PERSONA_PRESETS_JSON = androidx.datastore.preferences.core.stringPreferencesKey("custom_persona_presets_json")
        val COLOR_THEME = androidx.datastore.preferences.core.stringPreferencesKey("color_theme")
    }

    val preferences: Flow<StudioPreferences> = context.arenaDataStore.data.map { prefs ->
        StudioPreferences(
            autoExtractMemoryCandidates = prefs[Keys.AUTO_EXTRACT_MEMORY] ?: true,
            autoQueueWhenOffline = prefs[Keys.AUTO_QUEUE_OFFLINE] ?: true,
            autoSendQueueOnReconnect = prefs[Keys.AUTO_SEND_QUEUE] ?: false,
            defaultPrivateMode = prefs[Keys.DEFAULT_PRIVATE_MODE] ?: false,
            speechRate = prefs[Keys.SPEECH_RATE] ?: 1.0f,
            includeGlobalMemoriesInContext = prefs[Keys.INCLUDE_GLOBAL_MEMORIES] ?: true,
            includeDocumentsInContext = prefs[Keys.INCLUDE_DOCUMENTS] ?: true,
            lastBackupTimestamp = prefs[Keys.LAST_BACKUP_TS] ?: 0L,
            lastIntegrityCheckTimestamp = prefs[Keys.LAST_INTEGRITY_TS] ?: 0L,
            lastIntegrityCheckResult = prefs[Keys.LAST_INTEGRITY_RESULT] ?: "Not yet run",
            feasibilityBannerDismissed = prefs[Keys.FEASIBILITY_DISMISSED] ?: false,
            preferredSpeechEngineKey = prefs[Keys.PREFERRED_SPEECH_ENGINE] ?: "",
            preferOfflineSpeech = prefs[Keys.PREFER_OFFLINE_SPEECH] ?: true,
            routingAutoFallbackGemini = prefs[Keys.ROUTING_AUTO_FALLBACK_GEMINI] ?: false,
            agentTaskProviderId = prefs[Keys.AGENT_TASK_PROVIDER_ID] ?: "",
            preferredTtsVoiceName = prefs[Keys.PREFERRED_TTS_VOICE] ?: "",
            globalInstructionsEnabled = prefs[Keys.GLOBAL_INSTRUCTIONS_ENABLED] ?: true,
            activePersonaPresetId = prefs[Keys.ACTIVE_PERSONA_PRESET_ID] ?: "default",
            globalSystemInstructions = prefs[Keys.GLOBAL_SYSTEM_INSTRUCTIONS] ?: "",
            customPersonaPresetsJson = prefs[Keys.CUSTOM_PERSONA_PRESETS_JSON] ?: "",
            colorTheme = prefs[Keys.COLOR_THEME] ?: "arena_dark"
        )
    }

    suspend fun setAutoExtractMemory(enabled: Boolean) {
        context.arenaDataStore.edit { it[Keys.AUTO_EXTRACT_MEMORY] = enabled }
    }

    suspend fun setAutoQueueOffline(enabled: Boolean) {
        context.arenaDataStore.edit { it[Keys.AUTO_QUEUE_OFFLINE] = enabled }
    }

    suspend fun setAutoSendQueue(enabled: Boolean) {
        context.arenaDataStore.edit { it[Keys.AUTO_SEND_QUEUE] = enabled }
    }

    suspend fun setDefaultPrivateMode(enabled: Boolean) {
        context.arenaDataStore.edit { it[Keys.DEFAULT_PRIVATE_MODE] = enabled }
    }

    suspend fun setSpeechRate(rate: Float) {
        context.arenaDataStore.edit { it[Keys.SPEECH_RATE] = rate.coerceIn(0.5f, 2.5f) }
    }

    suspend fun setIncludeGlobalMemories(enabled: Boolean) {
        context.arenaDataStore.edit { it[Keys.INCLUDE_GLOBAL_MEMORIES] = enabled }
    }

    suspend fun setIncludeDocuments(enabled: Boolean) {
        context.arenaDataStore.edit { it[Keys.INCLUDE_DOCUMENTS] = enabled }
    }

    suspend fun recordBackup(timestamp: Long) {
        context.arenaDataStore.edit { it[Keys.LAST_BACKUP_TS] = timestamp }
    }

    suspend fun recordIntegrityCheck(timestamp: Long, result: String) {
        context.arenaDataStore.edit {
            it[Keys.LAST_INTEGRITY_TS] = timestamp
            it[Keys.LAST_INTEGRITY_RESULT] = result
        }
    }

    suspend fun dismissFeasibilityBanner(dismissed: Boolean) {
        context.arenaDataStore.edit { it[Keys.FEASIBILITY_DISMISSED] = dismissed }
    }

    suspend fun setPreferredSpeechEngine(key: String) {
        context.arenaDataStore.edit { it[Keys.PREFERRED_SPEECH_ENGINE] = key }
    }

    suspend fun setPreferOfflineSpeech(enabled: Boolean) {
        context.arenaDataStore.edit { it[Keys.PREFER_OFFLINE_SPEECH] = enabled }
    }

    suspend fun setRoutingAutoFallbackGemini(enabled: Boolean) {
        context.arenaDataStore.edit { it[Keys.ROUTING_AUTO_FALLBACK_GEMINI] = enabled }
    }

    suspend fun setAgentTaskProviderId(providerId: String) {
        context.arenaDataStore.edit { it[Keys.AGENT_TASK_PROVIDER_ID] = providerId }
    }

    suspend fun setPreferredTtsVoiceName(voiceName: String) {
        context.arenaDataStore.edit { it[Keys.PREFERRED_TTS_VOICE] = voiceName }
    }

    suspend fun setGlobalInstructionsConfig(
        enabled: Boolean,
        activePresetId: String,
        instructions: String
    ) {
        context.arenaDataStore.edit {
            it[Keys.GLOBAL_INSTRUCTIONS_ENABLED] = enabled
            it[Keys.ACTIVE_PERSONA_PRESET_ID] = activePresetId.ifBlank { "default" }
            it[Keys.GLOBAL_SYSTEM_INSTRUCTIONS] = instructions.take(4000)
        }
    }

    suspend fun setGlobalInstructionsEnabled(enabled: Boolean) {
        context.arenaDataStore.edit { it[Keys.GLOBAL_INSTRUCTIONS_ENABLED] = enabled }
    }

    suspend fun setCustomPersonaPresetsJson(json: String) {
        context.arenaDataStore.edit { it[Keys.CUSTOM_PERSONA_PRESETS_JSON] = json }
    }

    suspend fun setColorTheme(theme: String) {
        context.arenaDataStore.edit { it[Keys.COLOR_THEME] = theme }
    }
}
