package com.example.domain

import com.example.data.local.AgentEntity
import com.example.data.local.ArenaDatabase
import com.example.data.local.DocumentEntity
import com.example.data.local.MemoryEntity
import com.example.data.local.ProjectEntity
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

data class ContextPackage(
    val systemPrompt: String,
    val selectedMemoryIds: List<String>,
    val selectedMemoryTitles: List<String>,
    val selectedDocTitles: List<String>,
    val matchedConversationSnippets: List<String>,
    val conflictWarnings: List<String>,
    val estimatedTokens: Int,
    val inspectableJson: String
)

/**
 * Independent Persistent Memory Engine.
 * Runs the 8-step retrieval pipeline locally before every AI request and extracts
 * reviewable memory candidates without silently making every message permanent.
 */
class MemoryEngine(private val db: ArenaDatabase) {

    private val stopWords = setOf(
        "the", "and", "for", "that", "this", "with", "from", "have", "what", "when", "where",
        "your", "about", "into", "will", "would", "could", "should", "there", "their", "been",
        "they", "them", "then", "also", "just", "like", "more", "some", "make", "very", "here"
    )

    suspend fun buildContextPackage(
        userQuery: String,
        conversationId: String,
        project: ProjectEntity?,
        agent: AgentEntity?,
        includeGlobalMemories: Boolean,
        includeDocuments: Boolean,
        attachedDocIds: Set<String> = emptySet(),
        isPrivateMode: Boolean,
        pinnedChunkKeys: Set<String> = emptySet(),
        vectorMap: Map<String, FloatArray> = emptyMap(),
        globalSystemInstructions: String = "",
        activePersonaName: String = "",
        docEmbeddings: DocumentEmbeddingSnapshot? = null
    ): ContextPackage {
        val keywords = extractKeywords(userQuery)
        val approvedMemories = if (isPrivateMode) emptyList() else db.memoryDao().getApproved()
        val explicitAgentMemIds = agent?.selectedMemoryIdsCsv
            ?.split(",")?.map { it.trim() }?.filter { it.isNotBlank() }?.toSet().orEmpty()

        // Step 1-3: Filter & semantically rank memories with strict project isolation
        val candidateMemories = approvedMemories.filter { mem ->
            when {
                explicitAgentMemIds.contains(mem.id) -> true
                project != null && mem.projectId == project.id -> true
                project == null && mem.projectId == null && includeGlobalMemories -> true
                project != null && mem.projectId == null && includeGlobalMemories &&
                    (mem.category == "PERSONAL" || mem.category == "PROFESSIONAL") -> true
                else -> false
            }
        }

        val semanticMatches = SemanticVectorEngine.rankMemories(
            query = userQuery,
            memories = candidateMemories,
            cachedVectors = vectorMap,
            minScore = 0.0f
        ).associateBy { it.memory.id }

        val rankedMemories = candidateMemories.map { mem ->
            val match = semanticMatches[mem.id]
            val semanticScore = (match?.combinedScore ?: 0f) * 10f
            val lexicalBoost = scoreTextMatch(keywords, "${mem.title} ${mem.content} ${mem.tagsCsv}").toFloat()
            val score = semanticScore + lexicalBoost +
                (if (explicitAgentMemIds.contains(mem.id)) 10f else 0f) +
                (if (project != null && mem.projectId == project.id) 3f else 0f) +
                (if (mem.classification == "CONFIRMED_FACT" || mem.classification == "PROJECT_DECISION") 2f else 0f)
            Triple(mem, score, match?.cosineScore ?: 0f)
        }.filter { (mem, score, cos) ->
            explicitAgentMemIds.contains(mem.id) ||
                score >= 1.2f ||
                cos >= 0.14f ||
                (semanticMatches[mem.id]?.matchedTerms?.isNotEmpty() == true)
        }.sortedByDescending { it.second }
            .take(8)

        val scoredMemories = rankedMemories.map { it.first }
        val memoryScoreLabels = rankedMemories.map { (mem, _, cos) ->
            val pct = (cos * 100f).toInt().coerceIn(0, 100)
            "${mem.title} (${mem.classification} • ${pct}% vec)"
        }

        // Mark accessed timestamps
        if (scoredMemories.isNotEmpty() && !isPrivateMode) {
            db.memoryDao().markAccessed(scoredMemories.map { it.id }, System.currentTimeMillis())
        }

        // Step 4: Relevant past conversation snippets (same project or global if not private)
        val convoSnippets = mutableListOf<String>()
        if (!isPrivateMode && keywords.isNotEmpty()) {
            val allConvos = db.conversationDao().getAll().associateBy { it.id }
            val recentMsgs = db.messageDao().getRecent(150)
            for (m in recentMsgs) {
                if (m.conversationId == conversationId || m.role == "system") continue
                val c = allConvos[m.conversationId] ?: continue
                if (c.isPrivate) continue
                if (project != null && c.projectId != project.id && c.projectId != null) continue
                if (scoreTextMatch(keywords, m.content) >= 2) {
                    convoSnippets.add("[${c.title} / ${m.role}]: ${m.content.replace('\n', ' ').take(180)}")
                    if (convoSnippets.size >= 3) break
                }
            }
        }

        // Step 5: Retrieve pinned chunks first, then top semantic chunks from attached/matched docs
        val selectedDocTitles = mutableListOf<String>()
        val selectedDocExcerpts = mutableListOf<String>()
        val injectedPinnedChunkLabels = mutableListOf<String>()
        if (includeDocuments || attachedDocIds.isNotEmpty() || pinnedChunkKeys.isNotEmpty()) {
            val allDocs = db.documentDao().getAll()
            val docsById = allDocs.associateBy { it.id }

            // 5a: Explicitly pinned chunks (always prioritized for multi-provider prompts)
            val pinnedSpecs = pinnedChunkKeys.mapNotNull { DocumentChunker.parseChunkKeySpec(it) }
            val pinnedDocIds = pinnedSpecs.map { it.documentId }.toSet()
            pinnedSpecs
                .groupBy { Triple(it.documentId, it.chunkSize, it.overlap) }
                .forEach { (groupKey, specs) ->
                    val (docId, cSize, cOverlap) = groupKey
                    val doc = docsById[docId] ?: return@forEach
                    val chunks = DocumentChunker.splitIntoChunks(
                        documentId = doc.id,
                        rawText = doc.extractedText.ifBlank { doc.summary },
                        chunkSize = cSize,
                        overlap = cOverlap
                    )
                    val targetIndices = specs.map { it.index }.toSet()
                    val chosen = chunks.filter { it.index in targetIndices }.take(4)
                    if (chosen.isNotEmpty()) {
                        if (doc.title !in selectedDocTitles) selectedDocTitles.add(doc.title)
                        chosen.forEach { chunk ->
                            val heading = chunk.headingHint?.let { " | $it" }.orEmpty()
                            injectedPinnedChunkLabels.add("${doc.title} #${chunk.index + 1}")
                            selectedDocExcerpts.add(
                                "--- Pinned Chunk: ${doc.title} (${doc.fileExtension.uppercase()} #${chunk.index + 1}$heading) ---\n${chunk.text}"
                            )
                        }
                    }
                }

            // 5b: Attached docs + auto-matched docs ranked with semantic chunk extraction
            val remainingDocs = mutableListOf<DocumentEntity>()
            remainingDocs.addAll(allDocs.filter { it.id in attachedDocIds && it.id !in pinnedDocIds })
            if (includeDocuments && !isPrivateMode && (selectedDocTitles.size + remainingDocs.size) < 3) {
                val excluded = attachedDocIds + pinnedDocIds
                val slots = (3 - selectedDocTitles.size - remainingDocs.size).coerceAtLeast(0)
                if (slots > 0) {
                    val candidates = allDocs.filter { doc ->
                        doc.id !in excluded && (project == null || doc.projectId == project.id)
                    }
                    val embeddingRanked = if (docEmbeddings != null && docEmbeddings.docVectors.isNotEmpty()) {
                        DocumentEmbeddingIndex.rankDocuments(
                            query = userQuery,
                            documents = candidates,
                            snapshot = docEmbeddings,
                            minScore = 0.14f
                        ).map { it.document }
                    } else {
                        emptyList()
                    }
                    val keywordRanked = candidates.map { doc ->
                        doc to scoreTextMatch(keywords, "${doc.title} ${doc.summary} ${doc.extractedText.take(2400)}")
                    }.filter { it.second > 0 }
                        .sortedByDescending { it.second }
                        .map { it.first }
                    val mergedExtra = (embeddingRanked + keywordRanked).distinctBy { it.id }.take(slots)
                    remainingDocs.addAll(mergedExtra)
                }
            }

            remainingDocs.forEach { doc ->
                val body = doc.extractedText.ifBlank { doc.summary }
                val chunks = DocumentChunker.splitIntoChunks(doc.id, body)
                val rankedChunks = DocumentChunker.rankChunksForQuery(userQuery, chunks, topK = 2)
                if (doc.title !in selectedDocTitles) selectedDocTitles.add(doc.title)
                if (rankedChunks.isNotEmpty()) {
                    rankedChunks.forEach { scored ->
                        val heading = scored.chunk.headingHint?.let { " | $it" }.orEmpty()
                        val pct = (scored.semanticScore * 100f).toInt().coerceIn(0, 100)
                        val matchSuffix = if (userQuery.isNotBlank() && pct > 0) " • ${pct}%" else ""
                        selectedDocExcerpts.add(
                            "--- Document: ${doc.title} (${doc.fileExtension.uppercase()} #${scored.chunk.index + 1}$heading$matchSuffix) ---\n${scored.chunk.text}"
                        )
                    }
                } else if (body.isNotBlank()) {
                    selectedDocExcerpts.add(
                        "--- Document: ${doc.title} (${doc.fileExtension.uppercase()}) ---\n${body.take(1600)}"
                    )
                }
            }
        }

        // Step 6: Conflict / contradiction detection among selected memories
        val conflicts = detectContradictions(scoredMemories)

        // Step 7: Assemble concise system prompt
        val sb = StringBuilder()
        sb.appendLine("You are Arena Studio, a helpful AI assistant. Answer the user's request directly and concisely.")
        val trimmedGlobal = globalSystemInstructions.trim()
        if (trimmedGlobal.isNotEmpty()) {
            val personaHeader = if (activePersonaName.isNotBlank()) " — $activePersonaName" else ""
            sb.appendLine("\n[GLOBAL SYSTEM INSTRUCTIONS$personaHeader]")
            sb.appendLine(trimmedGlobal)
        }
        if (isPrivateMode) {
            sb.appendLine("PRIVATE MODE ACTIVE: Session is isolated. Do not reference or assume persistent personal memories.")
        }
        if (agent != null) {
            sb.appendLine("\n[ACTIVE AGENT: ${agent.name}]")
            sb.appendLine(agent.instructions.trim())
            if (agent.requireApprovalForActions) {
                sb.appendLine("Safety boundary: Require explicit user approval before sending communications, spending money, publishing, deleting, or altering critical records.")
            }
        }
        if (project != null) {
            sb.appendLine("\n[ACTIVE PROJECT: ${project.name}]")
            if (project.description.isNotBlank()) sb.appendLine("Description: ${project.description}")
            if (project.instructions.isNotBlank()) sb.appendLine("Project Instructions: ${project.instructions}")
        }
        if (scoredMemories.isNotEmpty()) {
            sb.appendLine("\n[RELEVANT PERSISTENT MEMORIES]")
            scoredMemories.forEach { m ->
                val tagsSuffix = if (m.tagsCsv.isNotBlank()) " [tags: ${m.tagsCsv}]" else ""
                sb.appendLine("- (${m.category}/${m.classification}) ${m.title}: ${m.content}$tagsSuffix")
            }
        }
        if (conflicts.isNotEmpty()) {
            sb.appendLine("\n[POTENTIAL MEMORY CONFLICTS — FLAG TO USER IF RELEVANT]")
            conflicts.forEach { sb.appendLine("- $it") }
        }
        if (convoSnippets.isNotEmpty()) {
            sb.appendLine("\n[RELATED PRIOR DISCUSSION EXCERPTS]")
            convoSnippets.forEach { sb.appendLine("- $it") }
        }
        if (selectedDocExcerpts.isNotEmpty()) {
            sb.appendLine("\n[RELEVANT DOCUMENT CHUNKS]")
            selectedDocExcerpts.forEach { sb.appendLine(it) }
        }

        val prompt = sb.toString().trim()
        val inspectObj = JSONObject().apply {
            put("privateMode", isPrivateMode)
            put("project", project?.name ?: "None")
            put("agent", agent?.name ?: "Default")
            put("persona", activePersonaName.ifBlank { "Balanced" })
            put("globalInstructionsChars", trimmedGlobal.length)
            put("memories", JSONArray(memoryScoreLabels))
            put("documents", JSONArray(selectedDocTitles))
            put("pinnedChunks", JSONArray(injectedPinnedChunkLabels))
            put("conversationSnippets", JSONArray(convoSnippets))
            put("conflicts", JSONArray(conflicts))
            put("estimatedTokens", prompt.length / 4)
        }

        return ContextPackage(
            systemPrompt = prompt,
            selectedMemoryIds = scoredMemories.map { it.id },
            selectedMemoryTitles = scoredMemories.map { it.title },
            selectedDocTitles = selectedDocTitles,
            matchedConversationSnippets = convoSnippets,
            conflictWarnings = conflicts,
            estimatedTokens = (prompt.length / 4).coerceAtLeast(1),
            inspectableJson = inspectObj.toString(2)
        )
    }

    /**
     * Heuristic extraction of candidate memories from a user prompt for manual review.
     * Never writes APPROVED memories automatically — always PENDING_REVIEW.
     */
    suspend fun suggestMemoryCandidateIfRelevant(
        userText: String,
        conversationId: String,
        conversationTitle: String,
        projectId: String?
    ): MemoryEntity? {
        val clean = userText.trim()
        if (clean.length < 18 || clean.length > 500) return null
        val lower = clean.lowercase()

        val (category, classification) = when {
            lower.contains("prefer") || lower.contains("always ") || lower.contains("never ") || lower.contains("i like") ->
                "PERSONAL" to "PREFERENCE"
            lower.contains("decided") || lower.contains("decision") || lower.contains("we will use") || lower.contains("budget is") ->
                (if (projectId != null) "PROJECT" else "PROFESSIONAL") to "PROJECT_DECISION"
            lower.contains("supplier") || lower.contains("deadline") || lower.contains("my role") || lower.contains("our company") || lower.contains("cost is") || lower.contains("price is") ->
                (if (projectId != null) "PROJECT" else "PROFESSIONAL") to "CONFIRMED_FACT"
            lower.contains("remember that") || lower.contains("note that") || lower.contains("save this") ->
                (if (projectId != null) "PROJECT" else "PERSONAL") to "CONFIRMED_FACT"
            else -> return null
        }

        val existing = db.memoryDao().getAll()
        val duplicate = findDuplicate(clean, existing)
        if (duplicate != null) return null

        val candidate = MemoryEntity(
            id = "mem_${UUID.randomUUID()}",
            title = clean.take(48).trimEnd('.', ',') + if (clean.length > 48) "…" else "",
            content = clean,
            category = category,
            classification = classification,
            tagsCsv = extractKeywords(clean).take(4).joinToString(","),
            projectId = projectId,
            sourceConversationId = conversationId,
            sourceLabel = "Chat: $conversationTitle",
            status = "PENDING_REVIEW",
            version = 1
        )
        db.memoryDao().upsert(candidate)
        return candidate
    }

    /**
     * Scans recent non-private conversations offline to surface missed user facts,
     * preferences, and project decisions as PENDING_REVIEW candidates (never auto-approved).
     */
    suspend fun scanConversationsForFacts(limitMessages: Int = 120): List<MemoryEntity> {
        val convos = db.conversationDao().getAll().associateBy { it.id }
        val recentUserMsgs = db.messageDao().getRecent(limitMessages)
            .filter { it.role == "user" && it.content.isNotBlank() }
        val created = mutableListOf<MemoryEntity>()
        for (msg in recentUserMsgs) {
            val convo = convos[msg.conversationId] ?: continue
            if (convo.isPrivate) continue
            val candidate = suggestMemoryCandidateIfRelevant(
                userText = msg.content,
                conversationId = convo.id,
                conversationTitle = convo.title,
                projectId = convo.projectId
            )
            if (candidate != null) {
                created.add(candidate)
                if (created.size >= 15) break
            }
        }
        return created
    }

    fun findDuplicate(content: String, existing: List<MemoryEntity>): MemoryEntity? {
        val words = extractKeywords(content).toSet()
        if (words.size < 3) return null
        return existing.firstOrNull { mem ->
            val memWords = extractKeywords(mem.content).toSet()
            if (memWords.isEmpty()) return@firstOrNull false
            val overlap = words.intersect(memWords).size.toFloat() / maxOf(words.size, memWords.size).toFloat()
            overlap >= 0.78f
        }
    }

    fun detectContradictions(memories: List<MemoryEntity>): List<String> {
        val warnings = mutableListOf<String>()
        val negPairs = listOf("prefer" to "avoid", "use" to "stop using", "always" to "never", "enable" to "disable", "approve" to "reject")
        for (i in memories.indices) {
            for (j in i + 1 until memories.size) {
                val a = memories[i]
                val b = memories[j]
                if (a.category != b.category && a.projectId != b.projectId) continue
                val overlap = extractKeywords(a.content).toSet().intersect(extractKeywords(b.content).toSet())
                if (overlap.size >= 2) {
                    val la = a.content.lowercase()
                    val lb = b.content.lowercase()
                    val hasPolarityFlip = negPairs.any { (pos, neg) ->
                        (la.contains(pos) && lb.contains(neg)) || (la.contains(neg) && lb.contains(pos))
                    }
                    if (hasPolarityFlip) {
                        warnings.add("Possible conflict between \"${a.title}\" and \"${b.title}\" on [${overlap.take(3).joinToString(", ")}]")
                    }
                }
            }
        }
        return warnings
    }

    private fun extractKeywords(text: String): List<String> {
        return text.lowercase()
            .replace(Regex("[^a-z0-9\\s]"), " ")
            .split(Regex("\\s+"))
            .filter { it.length >= 3 && it !in stopWords }
            .distinct()
    }

    private fun scoreTextMatch(keywords: List<String>, target: String): Int {
        if (keywords.isEmpty()) return 0
        val lower = target.lowercase()
        return keywords.count { lower.contains(it) }
    }
}
