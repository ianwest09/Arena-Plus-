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
        isPrivateMode: Boolean
    ): ContextPackage {
        val keywords = extractKeywords(userQuery)
        val approvedMemories = if (isPrivateMode) emptyList() else db.memoryDao().getApproved()
        val explicitAgentMemIds = agent?.selectedMemoryIdsCsv
            ?.split(",")?.map { it.trim() }?.filter { it.isNotBlank() }?.toSet().orEmpty()

        // Step 1-3: Filter & score memories with strict project isolation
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

        val scoredMemories = candidateMemories.map { mem ->
            val score = scoreTextMatch(keywords, "${mem.title} ${mem.content} ${mem.tagsCsv}") +
                (if (explicitAgentMemIds.contains(mem.id)) 10 else 0) +
                (if (project != null && mem.projectId == project.id) 3 else 0) +
                (if (mem.classification == "CONFIRMED_FACT" || mem.classification == "PROJECT_DECISION") 2 else 0)
            mem to score
        }.filter { it.second > 0 || explicitAgentMemIds.contains(it.first.id) }
            .sortedByDescending { it.second }
            .take(8)
            .map { it.first }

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

        // Step 5: Retrieve relevant documents (attached first, then keyword-matched in scope)
        val selectedDocs = mutableListOf<DocumentEntity>()
        if (includeDocuments || attachedDocIds.isNotEmpty()) {
            val allDocs = db.documentDao().getAll()
            selectedDocs.addAll(allDocs.filter { it.id in attachedDocIds })
            if (includeDocuments && !isPrivateMode && selectedDocs.size < 3) {
                val extra = allDocs.filter { doc ->
                    doc.id !in attachedDocIds &&
                        (project == null || doc.projectId == project.id)
                }.map { doc ->
                    doc to scoreTextMatch(keywords, "${doc.title} ${doc.summary} ${doc.extractedText.take(2000)}")
                }.filter { it.second > 0 }
                    .sortedByDescending { it.second }
                    .take(3 - selectedDocs.size)
                    .map { it.first }
                selectedDocs.addAll(extra)
            }
        }

        // Step 6: Conflict / contradiction detection among selected memories
        val conflicts = detectContradictions(scoredMemories)

        // Step 7: Assemble concise system prompt
        val sb = StringBuilder()
        sb.appendLine("You are Arena Studio, a precise, concise personal AI workspace assistant.")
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
                sb.appendLine("- (${m.category}/${m.classification}) ${m.title}: ${m.content}")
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
        if (selectedDocs.isNotEmpty()) {
            sb.appendLine("\n[RELEVANT DOCUMENT EXCERPTS]")
            selectedDocs.forEach { doc ->
                val excerpt = doc.extractedText.take(1600).ifBlank { doc.summary }
                sb.appendLine("--- Document: ${doc.title} (${doc.fileExtension.uppercase()}) ---")
                sb.appendLine(excerpt)
            }
        }

        val prompt = sb.toString().trim()
        val inspectObj = JSONObject().apply {
            put("privateMode", isPrivateMode)
            put("project", project?.name ?: "None")
            put("agent", agent?.name ?: "Default")
            put("memories", JSONArray(scoredMemories.map { "${it.title} (${it.classification})" }))
            put("documents", JSONArray(selectedDocs.map { it.title }))
            put("conversationSnippets", JSONArray(convoSnippets))
            put("conflicts", JSONArray(conflicts))
            put("estimatedTokens", prompt.length / 4)
        }

        return ContextPackage(
            systemPrompt = prompt,
            selectedMemoryIds = scoredMemories.map { it.id },
            selectedMemoryTitles = scoredMemories.map { it.title },
            selectedDocTitles = selectedDocs.map { it.title },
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
