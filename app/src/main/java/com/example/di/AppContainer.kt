package com.example.di

import android.content.Context
import com.example.data.local.ArenaDatabase
import com.example.data.local.ArenaRepository
import com.example.data.preferences.UserPreferencesRepository
import com.example.domain.AutonomousAgentRunner
import com.example.domain.BackupManager
import com.example.domain.DefaultAgentToolExecutor
import com.example.domain.DocumentEmbeddingIndex
import com.example.domain.DocumentProcessor
import com.example.domain.MemoryEngine
import com.example.domain.PersistentVectorStore
import com.example.domain.SpeechManager
import com.example.domain.VoiceDictationManager
import com.example.firebase.FirebaseAiLogicService
import com.example.network.AiProviderService
import com.example.network.ConnectivityMonitor
import com.example.network.WebResearchClient
import com.example.security.KeystoreVault

class AppContainer(context: Context) {
    private val appContext = context.applicationContext

    val vault = KeystoreVault()
    val database = ArenaDatabase.getInstance(appContext)
    val repository = ArenaRepository(appContext, database)
    val preferences = UserPreferencesRepository(appContext)
    val connectivity = ConnectivityMonitor(appContext)
    val aiService = AiProviderService()
    val firebaseAiService = FirebaseAiLogicService()
    val webResearch = WebResearchClient()
    val memoryEngine = MemoryEngine(database)
    val vectorStore = PersistentVectorStore(appContext)
    val documentEmbeddingIndex = DocumentEmbeddingIndex(appContext)
    val documentProcessor = DocumentProcessor(appContext)
    val speechManager = SpeechManager(appContext)
    val dictationManager = VoiceDictationManager(appContext)
    val backupManager = BackupManager(appContext, database, vault)
    val agentRunner = AutonomousAgentRunner(DefaultAgentToolExecutor(webResearch, repository))
}
