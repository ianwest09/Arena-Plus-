package com.example.domain

import android.content.Context
import com.example.data.local.MemoryEntity
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.nio.ByteBuffer
import java.util.Base64
import kotlin.math.ln
import kotlin.math.sqrt

data class SemanticMemoryMatch(
    val memory: MemoryEntity,
    val cosineScore: Float,
    val lexicalOverlap: Float,
    val combinedScore: Float,
    val matchedTerms: List<String>,
    val vector: FloatArray
)

data class VectorIndexStats(
    val memoryCount: Int,
    val dimensions: Int,
    val persistedAtMs: Long,
    val vocabTermsIndexed: Int
)

/**
 * On-device persistent dense semantic vector engine (128-dim L2-normalized signed feature hashing
 * with suffix stemming, bigrams, char n-grams, and corpus IDF weighting).
 * Runs 100% offline with zero external API keys and persists cached vectors to app-private storage.
 */
object SemanticVectorEngine {

    const val EMBEDDING_DIM = 128

    private val stopWords = setOf(
        "the", "and", "for", "that", "this", "with", "from", "have", "what", "when", "where",
        "your", "about", "into", "will", "would", "could", "should", "there", "their", "been",
        "they", "them", "then", "also", "just", "like", "more", "some", "make", "very", "here",
        "are", "was", "were", "has", "had", "not", "but", "you", "our", "all", "can", "use"
    )

    fun extractStems(text: String): List<String> {
        return text.lowercase()
            .replace(Regex("[^a-z0-9\\s]"), " ")
            .split(Regex("\\s+"))
            .filter { it.length >= 2 && it !in stopWords }
            .map { stemToken(it) }
    }

    internal fun stemToken(raw: String): String {
        val t = raw.lowercase()
        return when {
            t.length > 6 && t.endsWith("ation") -> t.dropLast(5)
            t.length > 5 && t.endsWith("ment") -> t.dropLast(4)
            t.length > 5 && t.endsWith("ness") -> t.dropLast(4)
            t.length > 5 && t.endsWith("ing") -> t.dropLast(3)
            t.length > 4 && t.endsWith("ies") -> t.dropLast(3) + "y"
            t.length > 4 && t.endsWith("ers") -> t.dropLast(3)
            t.length > 4 && t.endsWith("ed") -> t.dropLast(2)
            t.length > 4 && t.endsWith("es") -> t.dropLast(2)
            t.length > 3 && t.endsWith("s") && !t.endsWith("ss") -> t.dropLast(1)
            else -> t
        }
    }

    fun buildIdfMap(documents: List<String>): Map<String, Float> {
        if (documents.isEmpty()) return emptyMap()
        val df = mutableMapOf<String, Int>()
        documents.forEach { doc ->
            extractStems(doc).toSet().forEach { term ->
                df[term] = (df[term] ?: 0) + 1
            }
        }
        val n = documents.size.toFloat()
        return df.mapValues { (_, freq) ->
            (ln((n + 1f) / (freq.toFloat() + 1f)) + 1f)
        }
    }

    fun embed(text: String, idfWeights: Map<String, Float> = emptyMap()): FloatArray {
        val vec = FloatArray(EMBEDDING_DIM)
        val stems = extractStems(text)
        if (stems.isEmpty()) return vec

        // 1. Weighted word unigrams
        val tf = mutableMapOf<String, Int>()
        stems.forEach { tf[it] = (tf[it] ?: 0) + 1 }
        tf.forEach { (term, count) ->
            val idf = idfWeights[term] ?: 1.0f
            val weight = (1f + ln(count.toFloat())) * idf * 1.6f
            addHashedFeature(vec, "u:$term", weight)
        }

        // 2. Word bigrams for phrase affinity
        for (i in 0 until stems.size - 1) {
            val bigram = "${stems[i]}_${stems[i + 1]}"
            addHashedFeature(vec, "b:$bigram", 0.9f)
        }

        // 3. Character 3-grams and 4-grams for morphology & partial matches
        stems.distinct().take(48).forEach { stem ->
            if (stem.length >= 4) {
                for (i in 0..stem.length - 3) {
                    addHashedFeature(vec, "c3:${stem.substring(i, i + 3)}", 0.35f)
                }
            }
            if (stem.length >= 5) {
                for (i in 0..stem.length - 4) {
                    addHashedFeature(vec, "c4:${stem.substring(i, i + 4)}", 0.28f)
                }
            }
        }

        return l2Normalize(vec)
    }

    private fun addHashedFeature(vec: FloatArray, feature: String, weight: Float) {
        val h1 = fnv1a32(feature)
        val h2 = fnv1a32("s:$feature")
        val idx = ((h1 and 0x7FFFFFFF) % EMBEDDING_DIM)
        val sign = if ((h2 and 1) == 0) 1f else -1f
        vec[idx] += sign * weight
    }

    private fun fnv1a32(input: String): Int {
        var hash = -0x7ee3623b // 0x811c9dc5
        for (ch in input) {
            hash = hash xor ch.code
            hash *= 0x01000193
        }
        return hash
    }

    fun l2Normalize(vec: FloatArray): FloatArray {
        var sumSq = 0f
        for (v in vec) sumSq += v * v
        if (sumSq <= 1e-8f) return vec
        val norm = sqrt(sumSq)
        val out = FloatArray(vec.size)
        for (i in vec.indices) out[i] = vec[i] / norm
        return out
    }

    fun cosineSimilarity(a: FloatArray, b: FloatArray): Float {
        if (a.size != b.size || a.isEmpty()) return 0f
        var dot = 0f
        var normA = 0f
        var normB = 0f
        for (i in a.indices) {
            dot += a[i] * b[i]
            normA += a[i] * a[i]
            normB += b[i] * b[i]
        }
        val denom = sqrt(normA) * sqrt(normB)
        return if (denom <= 1e-8f) 0f else (dot / denom).coerceIn(-1f, 1f)
    }

    fun memoryCorpusText(memory: MemoryEntity): String {
        val tagsRepeated = if (memory.tagsCsv.isNotBlank()) " ${memory.tagsCsv} ${memory.tagsCsv}" else ""
        return "${memory.title} ${memory.title} ${memory.content} ${memory.category} ${memory.classification}$tagsRepeated"
    }

    fun rankMemories(
        query: String,
        memories: List<MemoryEntity>,
        cachedVectors: Map<String, FloatArray> = emptyMap(),
        minScore: Float = 0.0f
    ): List<SemanticMemoryMatch> {
        if (memories.isEmpty()) return emptyList()
        val corpus = memories.map { memoryCorpusText(it) }
        val idf = buildIdfMap(corpus)
        val cleanQuery = query.trim()
        val queryVec = if (cleanQuery.isNotBlank()) embed(cleanQuery, idf) else FloatArray(EMBEDDING_DIM)
        val queryStems = if (cleanQuery.isNotBlank()) extractStems(cleanQuery).toSet() else emptySet()

        return memories.map { mem ->
            val memText = memoryCorpusText(mem)
            val memVec = cachedVectors[mem.id]?.takeIf { it.size == EMBEDDING_DIM } ?: embed(memText, idf)
            val cosine = if (cleanQuery.isNotBlank()) cosineSimilarity(queryVec, memVec).coerceAtLeast(0f) else 0f
            val memStems = extractStems(memText).toSet()
            val matched = if (queryStems.isNotEmpty()) queryStems.intersect(memStems).toList().sorted() else emptyList()
            val lexical = if (queryStems.isNotEmpty()) matched.size.toFloat() / queryStems.size.toFloat() else 0f
            val combined = if (cleanQuery.isNotBlank()) {
                (cosine * 0.65f + lexical * 0.35f).coerceIn(0f, 1f)
            } else {
                0f
            }
            SemanticMemoryMatch(
                memory = mem,
                cosineScore = cosine,
                lexicalOverlap = lexical,
                combinedScore = combined,
                matchedTerms = matched,
                vector = memVec
            )
        }.filter { cleanQuery.isBlank() || it.combinedScore >= minScore || it.matchedTerms.isNotEmpty() }
            .sortedWith(
                if (cleanQuery.isBlank()) compareByDescending { it.memory.lastAccessedAt }
                else compareByDescending<SemanticMemoryMatch> { it.combinedScore }.thenByDescending { it.memory.lastAccessedAt }
            )
    }

    fun findNearestNeighbors(
        target: MemoryEntity,
        allMemories: List<MemoryEntity>,
        vectors: Map<String, FloatArray>,
        topK: Int = 3
    ): List<SemanticMemoryMatch> {
        val corpus = allMemories.map { memoryCorpusText(it) }
        val idf = buildIdfMap(corpus)
        val targetVec = vectors[target.id]?.takeIf { it.size == EMBEDDING_DIM }
            ?: embed(memoryCorpusText(target), idf)
        val targetStems = extractStems(memoryCorpusText(target)).toSet()

        return allMemories
            .filter { it.id != target.id }
            .map { other ->
                val vec = vectors[other.id]?.takeIf { it.size == EMBEDDING_DIM }
                    ?: embed(memoryCorpusText(other), idf)
                val cos = cosineSimilarity(targetVec, vec).coerceAtLeast(0f)
                val otherStems = extractStems(memoryCorpusText(other)).toSet()
                val shared = targetStems.intersect(otherStems).toList().sorted()
                val lex = if (targetStems.isEmpty()) 0f else shared.size.toFloat() / maxOf(1, minOf(targetStems.size, otherStems.size))
                SemanticMemoryMatch(
                    memory = other,
                    cosineScore = cos,
                    lexicalOverlap = lex.coerceIn(0f, 1f),
                    combinedScore = cos,
                    matchedTerms = shared,
                    vector = vec
                )
            }
            .filter { it.cosineScore >= 0.08f }
            .sortedByDescending { it.cosineScore }
            .take(topK)
    }

    fun vectorFingerprint(vec: FloatArray): String {
        var acc = 0x811c9dc5L
        for (v in vec) {
            val q = (v * 1000f).toInt()
            acc = (acc xor (q.toLong() and 0xFFFFFFFFL)) * 0x01000193L
            acc = acc and 0xFFFFFFFFL
        }
        return acc.toString(16).padStart(8, '0').uppercase()
    }

    fun topActiveDimensions(vec: FloatArray, count: Int = 6): List<Pair<Int, Float>> {
        return vec.mapIndexed { idx, value -> idx to value }
            .sortedByDescending { kotlin.math.abs(it.second) }
            .take(count)
    }

    fun encodeVectorBase64(vec: FloatArray): String {
        val buf = ByteBuffer.allocate(vec.size * 4)
        vec.forEach { buf.putFloat(it) }
        return Base64.getEncoder().encodeToString(buf.array())
    }

    fun decodeVectorBase64(b64: String): FloatArray {
        return runCatching {
            val bytes = Base64.getDecoder().decode(b64)
            val buf = ByteBuffer.wrap(bytes)
            FloatArray(bytes.size / 4) { buf.float }
        }.getOrDefault(FloatArray(0))
    }

    fun parseTagsCsv(tagsCsv: String): List<String> =
        tagsCsv.split(",")
            .map { it.trim().lowercase() }
            .filter { it.isNotBlank() }
            .distinct()

    fun toggleTag(tagsCsv: String, rawTag: String): String {
        val tag = rawTag.trim().lowercase().replace(",", "")
        if (tag.isBlank()) return tagsCsv
        val list = parseTagsCsv(tagsCsv).toMutableList()
        if (tag in list) list.remove(tag) else list.add(tag)
        return list.joinToString(", ")
    }

    fun addTag(tagsCsv: String, rawTag: String): String {
        val tag = rawTag.trim().lowercase().replace(",", "")
        if (tag.isBlank()) return tagsCsv
        val list = parseTagsCsv(tagsCsv).toMutableList()
        if (tag !in list) list.add(tag)
        return list.joinToString(", ")
    }
}

/**
 * Persists computed semantic embedding vectors to app-private disk so vector inspections
 * and cross-conversation similarity searches survive app restarts with zero schema churn.
 */
class PersistentVectorStore(private val context: Context) {

    private val storeFile: File
        get() = File(context.filesDir, "memory_vectors_v1.json")

    fun loadVectors(): Map<String, FloatArray> {
        return runCatching {
            val f = storeFile
            if (!f.exists()) return emptyMap()
            val obj = JSONObject(f.readText(Charsets.UTF_8))
            val vectorsObj = obj.optJSONObject("vectors") ?: return emptyMap()
            val out = mutableMapOf<String, FloatArray>()
            vectorsObj.keys().forEach { id ->
                val vec = SemanticVectorEngine.decodeVectorBase64(vectorsObj.optString(id))
                if (vec.size == SemanticVectorEngine.EMBEDDING_DIM) {
                    out[id] = vec
                }
            }
            out
        }.getOrDefault(emptyMap())
    }

    fun rebuildAndPersist(memories: List<MemoryEntity>): Pair<Map<String, FloatArray>, VectorIndexStats> {
        val corpus = memories.map { SemanticVectorEngine.memoryCorpusText(it) }
        val idf = SemanticVectorEngine.buildIdfMap(corpus)
        val vectors = memories.associate { mem ->
            mem.id to SemanticVectorEngine.embed(SemanticVectorEngine.memoryCorpusText(mem), idf)
        }
        val now = System.currentTimeMillis()
        runCatching {
            val vecObj = JSONObject()
            vectors.forEach { (id, vec) ->
                vecObj.put(id, SemanticVectorEngine.encodeVectorBase64(vec))
            }
            val root = JSONObject()
                .put("version", 1)
                .put("dimensions", SemanticVectorEngine.EMBEDDING_DIM)
                .put("persistedAtMs", now)
                .put("vocabTermsIndexed", idf.size)
                .put("vectors", vecObj)
            storeFile.writeText(root.toString(), Charsets.UTF_8)
        }
        val stats = VectorIndexStats(
            memoryCount = vectors.size,
            dimensions = SemanticVectorEngine.EMBEDDING_DIM,
            persistedAtMs = now,
            vocabTermsIndexed = idf.size
        )
        return vectors to stats
    }

    fun readStats(fallbackCount: Int): VectorIndexStats {
        return runCatching {
            val f = storeFile
            if (!f.exists()) {
                return VectorIndexStats(fallbackCount, SemanticVectorEngine.EMBEDDING_DIM, 0L, 0)
            }
            val obj = JSONObject(f.readText(Charsets.UTF_8))
            VectorIndexStats(
                memoryCount = obj.optJSONObject("vectors")?.length() ?: fallbackCount,
                dimensions = obj.optInt("dimensions", SemanticVectorEngine.EMBEDDING_DIM),
                persistedAtMs = obj.optLong("persistedAtMs", 0L),
                vocabTermsIndexed = obj.optInt("vocabTermsIndexed", 0)
            )
        }.getOrDefault(VectorIndexStats(fallbackCount, SemanticVectorEngine.EMBEDDING_DIM, 0L, 0))
    }

    fun restoreVectorsAndPersist(
        memories: List<MemoryEntity>,
        vectorsBase64: Map<String, String>,
        vocabTermsIndexed: Int = 0
    ): Pair<Map<String, FloatArray>, VectorIndexStats> {
        val decoded = mutableMapOf<String, FloatArray>()
        vectorsBase64.forEach { (id, b64) ->
            val vec = SemanticVectorEngine.decodeVectorBase64(b64)
            if (vec.size == SemanticVectorEngine.EMBEDDING_DIM) {
                decoded[id] = vec
            }
        }
        // Rebuild cleanly if any memories lack cached vectors
        if (memories.any { it.id !in decoded.keys }) {
            return rebuildAndPersist(memories)
        }
        val now = System.currentTimeMillis()
        runCatching {
            val vecObj = JSONObject()
            decoded.forEach { (id, vec) ->
                vecObj.put(id, SemanticVectorEngine.encodeVectorBase64(vec))
            }
            val root = JSONObject()
                .put("version", 1)
                .put("dimensions", SemanticVectorEngine.EMBEDDING_DIM)
                .put("persistedAtMs", now)
                .put("vocabTermsIndexed", vocabTermsIndexed)
                .put("vectors", vecObj)
            storeFile.writeText(root.toString(), Charsets.UTF_8)
        }
        val stats = VectorIndexStats(
            memoryCount = decoded.size,
            dimensions = SemanticVectorEngine.EMBEDDING_DIM,
            persistedAtMs = now,
            vocabTermsIndexed = vocabTermsIndexed
        )
        return decoded to stats
    }

    fun exportIndexSummaryJson(memories: List<MemoryEntity>, vectors: Map<String, FloatArray>): String {
        val arr = JSONArray()
        memories.forEach { mem ->
            val vec = vectors[mem.id]
            arr.put(
                JSONObject()
                    .put("id", mem.id)
                    .put("title", mem.title)
                    .put("category", mem.category)
                    .put("tags", JSONArray(SemanticVectorEngine.parseTagsCsv(mem.tagsCsv)))
                    .put("fingerprint", vec?.let { SemanticVectorEngine.vectorFingerprint(it) } ?: "NONE")
            )
        }
        return JSONObject()
            .put("dimensions", SemanticVectorEngine.EMBEDDING_DIM)
            .put("memories", arr)
            .toString(2)
    }
}
