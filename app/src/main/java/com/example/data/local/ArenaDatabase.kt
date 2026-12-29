package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        ProviderEntity::class,
        ProjectEntity::class,
        ConversationEntity::class,
        MessageEntity::class,
        MemoryEntity::class,
        DocumentEntity::class,
        DocumentFtsEntity::class,
        ResearchItemEntity::class,
        AgentEntity::class,
        TaskEntity::class,
        DecisionEntity::class,
        ActivityEntity::class,
        PromptTemplateEntity::class,
        KnowledgeEdgeEntity::class,
        LocalModelCatalogEntity::class
    ],
    version = 4,
    exportSchema = false
)
abstract class ArenaDatabase : RoomDatabase() {
    abstract fun providerDao(): ProviderDao
    abstract fun projectDao(): ProjectDao
    abstract fun conversationDao(): ConversationDao
    abstract fun messageDao(): MessageDao
    abstract fun memoryDao(): MemoryDao
    abstract fun documentDao(): DocumentDao
    abstract fun documentFtsDao(): DocumentFtsDao
    abstract fun researchDao(): ResearchDao
    abstract fun agentDao(): AgentDao
    abstract fun taskDao(): TaskDao
    abstract fun decisionDao(): DecisionDao
    abstract fun activityDao(): ActivityDao
    abstract fun promptTemplateDao(): PromptTemplateDao
    abstract fun knowledgeEdgeDao(): KnowledgeEdgeDao
    abstract fun localModelCatalogDao(): LocalModelCatalogDao

    companion object {
        @Volatile
        private var INSTANCE: ArenaDatabase? = null

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE messages ADD COLUMN arenaGroupId TEXT")
                db.execSQL("ALTER TABLE messages ADD COLUMN arenaSlotIndex INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE messages ADD COLUMN arenaVote TEXT NOT NULL DEFAULT ''")
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE VIRTUAL TABLE IF NOT EXISTS `documents_fts` USING FTS4(" +
                        "`documentId` TEXT NOT NULL, " +
                        "`title` TEXT NOT NULL, " +
                        "`fileExtension` TEXT NOT NULL, " +
                        "`extractedText` TEXT NOT NULL, " +
                        "`summary` TEXT NOT NULL, " +
                        "`detectedDatesCsv` TEXT NOT NULL, " +
                        "`extractedTablesText` TEXT NOT NULL" +
                        ")"
                )
                db.execSQL(
                    "INSERT INTO `documents_fts`(`documentId`, `title`, `fileExtension`, `extractedText`, `summary`, `detectedDatesCsv`, `extractedTablesText`) " +
                        "SELECT `id`, `title`, `fileExtension`, `extractedText`, `summary`, `detectedDatesCsv`, `extractedTablesText` FROM `documents`"
                )
            }
        }

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE conversations ADD COLUMN categoryLabel TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE conversations ADD COLUMN colorLabelHex TEXT NOT NULL DEFAULT ''")
            }
        }

        fun getInstance(context: Context): ArenaDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    ArenaDatabase::class.java,
                    "arena_studio.db"
                )
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4)
                    .fallbackToDestructiveMigration(dropAllTables = false)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}

object DefaultCatalogSeeds {
    val defaultProviders = listOf(
        ProviderEntity(
            id = "prov_arena_api",
            name = "Arena.ai Gateway",
            providerType = "ARENA_API",
            baseUrl = "https://api.arena.ai/v1",
            modelId = "arena-auto",
            availableModelsCsv = "arena-auto",
            contextWindow = 128000,
            maxOutputTokens = 4096,
            temperature = 0.7f,
            topP = 0.95f,
            streamingEnabled = true,
            isActive = true,
            lastStatus = "Free via Arena.ai Hub (key for API gateway)"
        ),
        ProviderEntity(
            id = "prov_firebase_ai",
            name = "Firebase AI Logic (Gemini)",
            providerType = "FIREBASE_AI_LOGIC",
            baseUrl = "firebase://ai-logic",
            modelId = "gemini-4-hydrogen",
            availableModelsCsv = "gemini-4-hydrogen,gemini-3.5-flash-lite,gemini-3.8-flash",
            contextWindow = 1000000,
            maxOutputTokens = 8192,
            temperature = 0.7f,
            topP = 0.95f,
            streamingEnabled = true,
            isActive = false,
            lastStatus = "App Check ready (no key required)"
        ),
        ProviderEntity(
            id = "prov_openrouter",
            name = "OpenRouter",
            providerType = "OPENAI_COMPATIBLE",
            baseUrl = "https://openrouter.ai/api/v1",
            modelId = "google/gemini-2.5-flash",
            availableModelsCsv = "google/gemini-2.5-flash,openai/gpt-4o-mini,anthropic/claude-3.5-haiku",
            contextWindow = 128000,
            maxOutputTokens = 4096,
            temperature = 0.7f,
            topP = 0.95f,
            streamingEnabled = true,
            isActive = false,
            lastStatus = "API key required"
        ),
        ProviderEntity(
            id = "prov_openai",
            name = "OpenAI Compatible",
            providerType = "OPENAI_COMPATIBLE",
            baseUrl = "https://api.openai.com/v1",
            modelId = "gpt-4o-mini",
            availableModelsCsv = "gpt-4o-mini,gpt-4o",
            contextWindow = 128000,
            maxOutputTokens = 4096,
            temperature = 0.7f,
            topP = 0.95f,
            streamingEnabled = true,
            isActive = false,
            lastStatus = "API key required"
        ),
        ProviderEntity(
            id = "prov_anthropic",
            name = "Anthropic Claude",
            providerType = "ANTHROPIC",
            baseUrl = "https://api.anthropic.com/v1",
            modelId = "claude-sonnet-4-20250514",
            availableModelsCsv = "claude-sonnet-4-20250514,claude-3-5-sonnet-latest,claude-3-5-haiku-latest",
            contextWindow = 200000,
            maxOutputTokens = 8192,
            temperature = 0.7f,
            topP = 0.95f,
            streamingEnabled = true,
            isActive = false,
            lastStatus = "API key required"
        ),
        ProviderEntity(
            id = "prov_local_lan",
            name = "Local LAN (Ollama / LM Studio)",
            providerType = "LOCAL_NETWORK",
            baseUrl = "http://192.168.1.100:11434/v1",
            modelId = "qwen2.5:1.5b",
            availableModelsCsv = "qwen2.5:1.5b,gemma3:1b,llama3.2:1b",
            contextWindow = 16384,
            maxOutputTokens = 2048,
            temperature = 0.6f,
            topP = 0.9f,
            streamingEnabled = true,
            isActive = false,
            lastStatus = "Configure LAN host"
        )
    )

    val defaultAgents = listOf(
        AgentEntity(
            id = "agent_research",
            name = "Research Agent",
            roleTag = "Research",
            description = "Synthesizes multi-source findings, checks citations, flags contradictions, and separates verified facts from assumptions.",
            instructions = "You are a rigorous research analyst. Always cite source URLs and dates when supplied, clearly distinguish verified facts from assumptions, highlight contradictions across sources, and structure summaries concisely for offline reference.",
            toolsCsv = "web_research,memory_search,document_qa",
            requireApprovalForActions = true
        ),
        AgentEntity(
            id = "agent_business",
            name = "Business Intelligence",
            roleTag = "Business",
            description = "Supports costing, supplier comparisons, margin analysis, unit economics, and strategic decisions.",
            instructions = "You are a senior business intelligence advisor. Show formulas clearly, state pricing assumptions explicitly, compare alternatives in clean Markdown tables, and record key decisions concisely.",
            toolsCsv = "memory_search,document_qa",
            requireApprovalForActions = true
        ),
        AgentEntity(
            id = "agent_fashion",
            name = "Fashion Development",
            roleTag = "Fashion",
            description = "Assists with tech packs, fabric GSM/costing, sourcing workflows, trim specs, grading notes, and collection calendars.",
            instructions = "You are a garment & fashion product development specialist. Track fabric composition, GSM, MOQ, shrinkage, lead times, and costing breakdowns. Never invent supplier quotes; flag missing specs for confirmation.",
            toolsCsv = "memory_search,document_qa,web_research",
            requireApprovalForActions = true
        ),
        AgentEntity(
            id = "agent_dev",
            name = "Software Development",
            roleTag = "Engineering",
            description = "Architects clean Kotlin/Android/web software, reviews diffs, diagnoses bugs, and optimizes for constrained mobile devices.",
            instructions = "You are a senior software architect specializing in Kotlin, Android 13, Jetpack Compose, SQLite/Room, and performance on mid-range ARM hardware. Provide concise, production-ready code without fluff.",
            toolsCsv = "memory_search,document_qa",
            requireApprovalForActions = true
        ),
        AgentEntity(
            id = "agent_docs",
            name = "Document Analysis",
            roleTag = "Documents",
            description = "Extracts structured tables, dates, obligations, pricing clauses, and risks from imported documents.",
            instructions = "You are a precise document analyst. Ground every answer in the provided document excerpt. If a fact is missing from the excerpt, say so explicitly rather than guessing.",
            toolsCsv = "document_qa,memory_search",
            requireApprovalForActions = true
        ),
        AgentEntity(
            id = "agent_personal",
            name = "Personal Assistant",
            roleTag = "Assistant",
            description = "Organizes daily tasks, drafts communications for review, maintains context across projects, and tracks deadlines.",
            instructions = "You are a concise, dependable personal assistant. Respect user preferences and project separation. Draft messages clearly for explicit user approval before any external action.",
            toolsCsv = "memory_search,document_qa,web_research",
            requireApprovalForActions = true
        )
    )

    val defaultLocalModelCatalog = listOf(
        LocalModelCatalogEntity(
            id = "local_gemma3_1b",
            name = "Gemma 3 1B IT",
            runtime = "LiteRT-LM / MediaPipe",
            parameterSize = "1B",
            quantization = "INT4",
            fileSizeMb = 550,
            minRamGb = 4,
            compatibilityStatus = "USABLE_6GB",
            notes = "Best fit for Redmi Note 10 Pro (Snapdragon 732G, 6/8GB RAM). Short prompts & offline notes; no bundled runtime in this APK."
        ),
        LocalModelCatalogEntity(
            id = "local_qwen25_15b",
            name = "Qwen 2.5 1.5B Instruct",
            runtime = "llama.cpp (CPU) / LiteRT",
            parameterSize = "1.5B",
            quantization = "Q4_K_M",
            fileSizeMb = 1020,
            minRamGb = 6,
            compatibilityStatus = "USABLE_6GB",
            notes = "Feasible on 6GB/8GB RAM with background apps closed. Expect modest CPU tok/s and thermal throttling on sustained output."
        ),
        LocalModelCatalogEntity(
            id = "local_llama32_1b",
            name = "Llama 3.2 1B Instruct",
            runtime = "llama.cpp (CPU)",
            parameterSize = "1B",
            quantization = "Q4_K_M",
            fileSizeMb = 760,
            minRamGb = 4,
            compatibilityStatus = "USABLE_6GB",
            notes = "Lightweight summarization & drafting model. Can also run externally on a PC via Ollama/LM Studio LAN provider."
        ),
        LocalModelCatalogEntity(
            id = "local_phi3_38b",
            name = "Phi-3.5 Mini 3.8B",
            runtime = "llama.cpp / LiteRT-LM",
            parameterSize = "3.8B",
            quantization = "INT4 / Q4_K_M",
            fileSizeMb = 2350,
            minRamGb = 8,
            compatibilityStatus = "RECOMMENDED_8GB",
            notes = "Heavy on 6GB Redmi Note 10 Pro (OOM risk with Android 13 overhead). Recommended only on 8GB RAM variant or via LAN host."
        ),
        LocalModelCatalogEntity(
            id = "local_7b_class",
            name = "7B–8B Class Models",
            runtime = "Remote LAN / Cloud Only",
            parameterSize = "7B–8B",
            quantization = "Q4_K_M",
            fileSizeMb = 4800,
            minRamGb = 12,
            compatibilityStatus = "TOO_LARGE",
            notes = "Exceeds safe RAM budget on Snapdragon 732G (6/8GB). Use Arena.ai cloud or a local PC running Ollama/LM Studio over Wi-Fi."
        )
    )
}
