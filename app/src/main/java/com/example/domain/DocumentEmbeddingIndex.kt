package com.example.domain

import android.content.Context
import com.example.data.local.DocumentEntity
import org.json.JSONObject
import java.io.File

data class DocumentEmbeddingStats(
    val documentCount: Int = 0,
    val chunkCount: Int = 0,
    val dimensions: Int = SemanticVectorEngine.EMBEDDING_DIM,
    val vocabTermsIndexed: Int = 0,
    val persistedAtMs: Long = 0L,
    val indexedDocIds: Set<String> = emptySet()
)

data class IndexedChunkEntry(
    val key: String,
    val documentId: String,
    val index: Int,
    val headingHint: String?,
    val preview: String,
    val vector: FloatArray
)

data class DocumentEmbeddingSnapshot(
    val docVectors: Map<String, FloatArray> = emptyMap(),
    val chunksByDocId: Map<String, List<IndexedChunkEntry>> = emptyMap(),
    val vocabTermsIndexed: Int = 0,
    val persistedAtMs: Long = 0L
) {
    fun chunkCountFor(docId: String): Int = chunksByDocId[docId]?.size ?: 0
    val totalChunkCount: Int get() = chunksByDocId.values.sumOf { it.size }
    val indexedDocIds: Set<String> get() = docVectors.keys
}

data class DocumentSemanticMatch(
    val document: DocumentEntity,
    val cosineScore: Float,
    val bestChunkIndex: Int?,
    val bestChunkPreview: String,
    val matchedTerms: List<String>
)

/**
 * 100% offline persistent embedding index for Project Intelligence Library documents
 * and their overlapping text chunks (PDF, TXT, MD, CSV, DOCX, XLSX).
 *
 * Uses 128-dim L2-normalized IDF-weighted embeddings via [SemanticVectorEngine]
 * and persists vectors to app-private disk (`document_embeddings_v1.json`).
 */
class DocumentEmbeddingIndex(private val context: Context) {

    private val storeFile: File
        get() = File(context.filesDir, STORE_FILE_NAME)

    fun loadSnapshot(): DocumentEmbeddingSnapshot {
        return runCatching {
            val file = storeFile
            if (!file.exists()) return DocumentEmbeddingSnapshot()
            val root = JSONObject(file.readText(Charsets.UTF_8))
            val docVecObj = root.optJSONObject("docVectors") ?: JSONObject()
            val docVectors = mutableMapOf<String, FloatArray>()
            docVecObj.keys().forEach { docId ->
                val vec = SemanticVectorEngine.decodeVectorBase64(docVecObj.optString(docId))
                if (vec.size == SemanticVectorEngine.EMBEDDING_DIM) {
                    docVectors[docId] = vec
                }
            }

            val chunksObj = root.optJSONObject("chunks") ?: JSONObject()
            val chunksByDoc = mutableMapOf<String, List<IndexedChunkEntry>>()
            chunksObj.keys().forEach { docId ->
                val arr = chunksObj.optJSONArray(docId) ?: return@forEach
                val entries = buildList {
                    for (i in 0 until arr.length()) {
                        val item = arr.optJSONObject(i) ?: continue
                        val vec = SemanticVectorEngine.decodeVectorBase64(item.optString("vec"))
                        if (vec.size != SemanticVectorEngine.EMBEDDING_DIM) continue
                        val heading = item.optString("heading").takeIf { it.isNotBlank() }
                        add(
                            IndexedChunkEntry(
                                key = item.optString("key"),
                                documentId = docId,
                                index = item.optInt("index", i),
                                headingHint = heading,
                                preview = item.optString("preview"),
                                vector = vec
                            )
                        )
                    }
                }
                if (entries.isNotEmpty()) {
                    chunksByDoc[docId] = entries
                }
            }

            DocumentEmbeddingSnapshot(
                docVectors = docVectors,
                chunksByDocId = chunksByDoc,
                vocabTermsIndexed = root.optInt("vocabTermsIndexed", 0),
                persistedAtMs = root.optLong("persistedAtMs", 0L)
            )
        }.getOrDefault(DocumentEmbeddingSnapshot())
    }

    fun rebuildAndPersist(
        documents: List<DocumentEntity>
    ): Pair<DocumentEmbeddingSnapshot, DocumentEmbeddingStats> {
        val snapshot = buildSnapshot(documents)
        persistSnapshot(snapshot)
        return snapshot to snapshotToStats(snapshot)
    }

    fun snapshotToStats(snapshot: DocumentEmbeddingSnapshot): DocumentEmbeddingStats =
        DocumentEmbeddingStats(
            documentCount = snapshot.docVectors.size,
            chunkCount = snapshot.totalChunkCount,
            dimensions = SemanticVectorEngine.EMBEDDING_DIM,
            vocabTermsIndexed = snapshot.vocabTermsIndexed,
            persistedAtMs = snapshot.persistedAtMs,
            indexedDocIds = snapshot.docVectors.keys.toSet()
        )

    private fun persistSnapshot(snapshot: DocumentEmbeddingSnapshot) {
        runCatching {
            val docVecObj = JSONObject()
            snapshot.docVectors.forEach { (id, vec) ->
                docVecObj.put(id, SemanticVectorEngine.encodeVectorBase64(vec))
            }
            val chunksObj = JSONObject()
            snapshot.chunksByDocId.forEach { (docId, entries) ->
                val arr = org.json.JSONArray()
                entries.forEach { entry ->
                    arr.put(
                        JSONObject().apply {
                            put("key", entry.key)
                            put("index", entry.index)
                            put("heading", entry.headingHint.orEmpty())
                            put("preview", entry.preview)
                            put("vec", SemanticVectorEngine.encodeVectorBase64(entry.vector))
                        }
                    )
                }
                chunksObj.put(docId, arr)
            }
            val root = JSONObject().apply {
                put("version", 1)
                put("dimensions", SemanticVectorEngine.EMBEDDING_DIM)
                put("persistedAtMs", snapshot.persistedAtMs)
                put("vocabTermsIndexed", snapshot.vocabTermsIndexed)
                put("docVectors", docVecObj)
                put("chunks", chunksObj)
            }
            storeFile.writeText(root.toString(), Charsets.UTF_8)
        }
    }

    companion object {
        private const val STORE_FILE_NAME = "document_embeddings_v1.json"
        private const val MAX_CHUNKS_PER_DOC = 64

        fun documentCorpusText(doc: DocumentEntity): String {
            return buildString {
                append(doc.title).append(' ').append(doc.title).append(' ')
                append(doc.fileExtension).append(' ')
                if (doc.summary.isNotBlank()) append(doc.summary).append(' ')
                if (doc.detectedDatesCsv.isNotBlank()) append(doc.detectedDatesCsv).append(' ')
                if (doc.extractedTablesText.isNotBlank()) append(doc.extractedTablesText.take(2400)).append(' ')
                append(doc.extractedText.take(6000))
            }.trim()
        }

        fun buildSnapshot(
            documents: List<DocumentEntity>,
            persistedAtMs: Long = System.currentTimeMillis()
        ): DocumentEmbeddingSnapshot {
            if (documents.isEmpty()) {
                return DocumentEmbeddingSnapshot(persistedAtMs = persistedAtMs)
            }
            val docCorpora = documents.map { documentCorpusText(it) }
            val chunkEntriesRaw = mutableListOf<Pair<DocumentEntity, DocumentChunk>>()
            documents.forEach { doc ->
                val body = doc.extractedText.ifBlank { doc.summary }
                if (body.isNotBlank()) {
                    DocumentChunker.splitIntoChunks(doc.id, body, chunkSize = 800, overlap = 100)
                        .take(MAX_CHUNKS_PER_DOC)
                        .forEach { chunk -> chunkEntriesRaw.add(doc to chunk) }
                }
            }

            val idfCorpus = docCorpora + chunkEntriesRaw.map { (doc, chunk) ->
                "${doc.title} ${chunk.headingHint.orEmpty()} ${chunk.text}"
            }
            val idf = SemanticVectorEngine.buildIdfMap(idfCorpus)

            val docVectors = documents.associate { doc ->
                doc.id to SemanticVectorEngine.embed(documentCorpusText(doc), idf)
            }

            val chunksByDoc = chunkEntriesRaw
                .groupBy { it.first.id }
                .mapValues { (docId, pairs) ->
                    pairs.map { (doc, chunk) ->
                        val textForEmbed = "${doc.title} ${chunk.headingHint.orEmpty()} ${chunk.text}"
                        val preview = chunk.text.replace(Regex("\\s+"), " ").trim().take(200)
                        IndexedChunkEntry(
                            key = chunk.key,
                            documentId = docId,
                            index = chunk.index,
                            headingHint = chunk.headingHint,
                            preview = preview,
                            vector = SemanticVectorEngine.embed(textForEmbed, idf)
                        )
                    }
                }

            return DocumentEmbeddingSnapshot(
                docVectors = docVectors,
                chunksByDocId = chunksByDoc,
                vocabTermsIndexed = idf.size,
                persistedAtMs = persistedAtMs
            )
        }

        fun rankDocuments(
            query: String,
            documents: List<DocumentEntity>,
            snapshot: DocumentEmbeddingSnapshot,
            minScore: Float = 0.08f
        ): List<DocumentSemanticMatch> {
            val cleanQuery = query.trim()
            if (cleanQuery.isEmpty() || documents.isEmpty()) return emptyList()

            val fallbackIdf = if (snapshot.docVectors.isEmpty()) {
                SemanticVectorEngine.buildIdfMap(documents.map { documentCorpusText(it) })
            } else {
                emptyMap()
            }
            val queryVec = SemanticVectorEngine.embed(cleanQuery, fallbackIdf)
            val queryStems = SemanticVectorEngine.extractStems(cleanQuery).toSet()

            return documents.mapNotNull { doc ->
                val docVec = snapshot.docVectors[doc.id]
                    ?.takeIf { it.size == SemanticVectorEngine.EMBEDDING_DIM }
                    ?: SemanticVectorEngine.embed(documentCorpusText(doc), fallbackIdf)
                val docCos = SemanticVectorEngine.cosineSimilarity(queryVec, docVec).coerceAtLeast(0f)

                val indexedChunks = snapshot.chunksByDocId[doc.id].orEmpty()
                val bestChunk = indexedChunks.map { entry ->
                    entry to SemanticVectorEngine.cosineSimilarity(queryVec, entry.vector).coerceAtLeast(0f)
                }.maxByOrNull { it.second }

                val bestScore = maxOf(docCos, bestChunk?.second ?: 0f)
                val textForTerms = "${doc.title} ${bestChunk?.first?.preview.orEmpty()} ${doc.summary} ${doc.extractedText.take(1500)}"
                val docStems = SemanticVectorEngine.extractStems(textForTerms).toSet()
                val matched = queryStems.intersect(docStems).toList().sorted()
                val lexical = if (queryStems.isEmpty()) 0f else matched.size.toFloat() / queryStems.size.toFloat()
                val combined = (bestScore * 0.72f + lexical * 0.28f).coerceIn(0f, 1f)

                val passesThreshold = if (matched.isNotEmpty()) {
                    combined >= minScore || lexical >= 0.25f
                } else {
                    bestScore >= maxOf(minScore, 0.42f)
                }
                if (!passesThreshold) {
                    null
                } else {
                    DocumentSemanticMatch(
                        document = doc,
                        cosineScore = bestScore,
                        bestChunkIndex = bestChunk?.first?.index,
                        bestChunkPreview = bestChunk?.first?.preview.orEmpty(),
                        matchedTerms = matched
                    )
                }
            }.sortedByDescending { it.cosineScore }
        }

        fun mergeHybridResults(
            query: String,
            filteredDocs: List<DocumentEntity>,
            ftsResults: List<DocumentSearchResult>,
            snapshot: DocumentEmbeddingSnapshot
        ): List<DocumentSearchResult> {
            val cleanQuery = query.trim()
            if (cleanQuery.isEmpty()) return ftsResults

            val semanticMatches = rankDocuments(
                query = cleanQuery,
                documents = filteredDocs,
                snapshot = snapshot,
                minScore = 0.14f
            ).associateBy { it.document.id }

            val ftsById = ftsResults.associateBy { it.document.id }
            val unionIds = linkedSetOf<String>().apply {
                ftsResults.forEach { add(it.document.id) }
                semanticMatches.keys.forEach { add(it) }
            }

            return unionIds.mapNotNull { id ->
                val fts = ftsById[id]
                val sem = semanticMatches[id]
                when {
                    fts != null && sem != null -> fts.copy(
                        semanticScore = sem.cosineScore,
                        bestChunkIndex = sem.bestChunkIndex,
                        score = fts.score + (sem.cosineScore * 55.0),
                        retrievalSource = "Hybrid"
                    )
                    fts != null -> fts.copy(retrievalSource = "FTS4")
                    sem != null -> DocumentSearchResult(
                        document = sem.document,
                        snippet = sem.bestChunkPreview.ifBlank {
                            sem.document.summary.ifBlank { sem.document.extractedText.take(180) }
                        },
                        matchedField = sem.bestChunkIndex?.let { "Chunk #${it + 1}" } ?: "Embedding",
                        matchCount = sem.matchedTerms.size,
                        score = sem.cosineScore * 55.0,
                        semanticScore = sem.cosineScore,
                        bestChunkIndex = sem.bestChunkIndex,
                        retrievalSource = "Embedding"
                    )
                    else -> null
                }
            }.sortedWith(
                compareByDescending<DocumentSearchResult> { it.score }
                    .thenByDescending { it.semanticScore }
                    .thenByDescending { it.document.lastAccessedAt }
            )
        }
    }
}
