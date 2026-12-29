package com.example.firebase

import android.util.Log
import com.example.network.ChatPayloadMessage
import com.example.network.ModelsFetchResult
import com.example.network.StreamEvent
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withTimeout

private const val TAG = "FirebaseAiLogicService"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L

private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
    "unavailable",
    "overloaded",
    "high demand",
    "resource exhausted",
    "resource_exhausted",
    "quota",
    "rate limit",
    "too many requests",
    "deadline exceeded",
)

internal data class GeminiRequestPayload(
    val systemInstruction: String?,
    val contents: List<Content>
)

internal fun buildGeminiRequestPayload(messages: List<ChatPayloadMessage>): GeminiRequestPayload {
    val systemInstruction = messages
        .filter { it.role.equals("system", ignoreCase = true) && it.content.isNotBlank() }
        .joinToString("\n\n") { it.content.trim() }
        .ifBlank { null }

    val normalizedTurns = mutableListOf<Pair<String, String>>()
    for (msg in messages) {
        val text = msg.content.trim()
        if (text.isEmpty()) continue
        val geminiRole = when (msg.role.lowercase()) {
            "user" -> "user"
            "assistant", "model" -> "model"
            else -> continue
        }
        if (normalizedTurns.isEmpty() && geminiRole == "model") {
            continue
        }
        if (normalizedTurns.isNotEmpty() && normalizedTurns.last().first == geminiRole) {
            val prev = normalizedTurns.removeAt(normalizedTurns.lastIndex)
            normalizedTurns.add(geminiRole to "${prev.second}\n\n$text")
        } else {
            normalizedTurns.add(geminiRole to text)
        }
    }

    val lastUserIndex = normalizedTurns.indexOfLast { it.first == "user" }
    require(lastUserIndex >= 0) { "Cannot send request without a user message." }

    val contents = normalizedTurns.subList(0, lastUserIndex + 1).map { (role, text) ->
        content(role = role) { text(text) }
    }
    return GeminiRequestPayload(
        systemInstruction = systemInstruction,
        contents = contents
    )
}

/**
 * Firebase AI Logic (Gemini) service backed by App Check attestation.
 * Requires no API keys. Uses gemini-4-hydrogen (ThinkingLevel.LOW) by default
 * with automatic failover to gemini-3.5-flash-lite (ThinkingLevel.MINIMAL)
 * on transient errors and split timeouts.
 */
class FirebaseAiLogicService {

    companion object {
        const val DEFAULT_PRIMARY_MODEL = "gemini-4-hydrogen"
        const val DEFAULT_FALLBACK_MODEL = "gemini-3.5-flash-lite"
        val SUPPORTED_MODELS = listOf(
            "gemini-4-hydrogen",
            "gemini-3.5-flash-lite",
            "gemini-3.8-flash"
        )
    }

    private val defaultProbePrimary by lazy {
        createModel(
            modelName = DEFAULT_PRIMARY_MODEL,
            level = ThinkingLevel.LOW,
            systemInstructionText = null,
            temperature = 0.2f,
            topP = 0.95f,
            maxOutputTokens = 64
        )
    }

    private val defaultProbeFallback by lazy {
        createModel(
            modelName = DEFAULT_FALLBACK_MODEL,
            level = ThinkingLevel.MINIMAL,
            systemInstructionText = null,
            temperature = 0.2f,
            topP = 0.95f,
            maxOutputTokens = 64
        )
    }

    private fun resolveModelAndLevel(requestedModelId: String): Pair<String, ThinkingLevel> {
        val clean = requestedModelId.trim()
        return when (clean) {
            "gemini-3.5-flash-lite" -> "gemini-3.5-flash-lite" to ThinkingLevel.MINIMAL
            "gemini-3.8-flash" -> "gemini-3.8-flash" to ThinkingLevel.LOW
            else -> DEFAULT_PRIMARY_MODEL to ThinkingLevel.LOW
        }
    }

    private fun createModel(
        modelName: String,
        level: ThinkingLevel,
        systemInstructionText: String?,
        temperature: Float,
        topP: Float,
        maxOutputTokens: Int
    ): GenerativeModel = Firebase.ai.generativeModel(
        modelName = modelName,
        generationConfig = generationConfig {
            this.temperature = temperature.coerceIn(0f, 2f)
            this.topP = topP.coerceIn(0.05f, 1f)
            this.maxOutputTokens = maxOutputTokens.coerceIn(64, 32768)
            thinkingConfig = thinkingConfig {
                thinkingLevel = level
            }
        },
        systemInstruction = systemInstructionText?.takeIf { it.isNotBlank() }?.let { text ->
            content(role = "system") { text(text) }
        }
    )

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) {
            return true
        }
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase()
            if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { phrase -> phrase in message }
        }
        return false
    }

    private suspend fun <T> runWithFallback(
        primary: GenerativeModel,
        primaryName: String,
        fallback: GenerativeModel,
        fallbackName: String = DEFAULT_FALLBACK_MODEL,
        onFallback: suspend () -> Unit = {},
        block: suspend (GenerativeModel, String) -> T
    ): T {
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) { block(primary, primaryName) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model ($primaryName) timed out after ${PRIMARY_TIMEOUT_MS}ms; falling back", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) {
                throw e
            }
            Log.w(TAG, "Primary model ($primaryName) hit transient error; falling back", e)
        }
        onFallback()
        return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallback, fallbackName) }
    }

    suspend fun testConnection(requestedModelId: String = DEFAULT_PRIMARY_MODEL): ModelsFetchResult {
        val start = System.currentTimeMillis()
        return try {
            val (primaryName, primaryLevel) = resolveModelAndLevel(requestedModelId)
            val primary = if (primaryName == DEFAULT_PRIMARY_MODEL) {
                defaultProbePrimary
            } else {
                createModel(primaryName, primaryLevel, null, 0.2f, 0.95f, 64)
            }
            val (_, usedModel) = runWithFallback(
                primary = primary,
                primaryName = primaryName,
                fallback = defaultProbeFallback,
                fallbackName = DEFAULT_FALLBACK_MODEL
            ) { model, name ->
                val resp = model.generateContent("Reply with OK.")
                resp.text to name
            }
            val elapsed = System.currentTimeMillis() - start
            ModelsFetchResult(
                success = true,
                models = SUPPORTED_MODELS,
                latencyMs = elapsed,
                message = "Firebase AI Logic ready ($usedModel • ${elapsed} ms • App Check active)"
            )
        } catch (e: TimeoutCancellationException) {
            ModelsFetchResult(
                success = false,
                models = SUPPORTED_MODELS,
                latencyMs = System.currentTimeMillis() - start,
                message = "Firebase AI Logic timed out. Please check network connectivity and retry."
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Firebase AI Logic connection check failed", e)
            ModelsFetchResult(
                success = false,
                models = SUPPORTED_MODELS,
                latencyMs = System.currentTimeMillis() - start,
                message = "Firebase AI Logic error: ${e.localizedMessage ?: "App Check or network failure"}"
            )
        }
    }

    fun streamChatCompletion(
        modelId: String,
        messages: List<ChatPayloadMessage>,
        temperature: Float,
        topP: Float,
        maxOutputTokens: Int,
        streaming: Boolean
    ): Flow<StreamEvent> = flow {
        val startTime = System.currentTimeMillis()
        val requestPayload = try {
            buildGeminiRequestPayload(messages)
        } catch (e: IllegalArgumentException) {
            emit(StreamEvent.Failure(e.message ?: "Missing user prompt."))
            return@flow
        }

        val (primaryName, primaryLevel) = resolveModelAndLevel(modelId)
        val primaryModel by lazy {
            createModel(
                modelName = primaryName,
                level = primaryLevel,
                systemInstructionText = requestPayload.systemInstruction,
                temperature = temperature,
                topP = topP,
                maxOutputTokens = maxOutputTokens
            )
        }
        val fallbackModel by lazy {
            createModel(
                modelName = DEFAULT_FALLBACK_MODEL,
                level = ThinkingLevel.MINIMAL,
                systemInstructionText = requestPayload.systemInstruction,
                temperature = temperature,
                topP = topP,
                maxOutputTokens = maxOutputTokens
            )
        }

        val estimatedInputTokens = messages.sumOf { it.content.length / 4 }.coerceAtLeast(1)

        try {
            var emittedAnyDelta = false
            val (fullText, resolvedModel) = runWithFallback(
                primary = primaryModel,
                primaryName = primaryName,
                fallback = fallbackModel,
                fallbackName = DEFAULT_FALLBACK_MODEL,
                onFallback = {
                    if (emittedAnyDelta) {
                        emittedAnyDelta = false
                        emit(StreamEvent.Reset)
                    }
                }
            ) { model, activeModelName ->
                val buffer = StringBuilder()
                if (streaming) {
                    model.generateContentStream(requestPayload.contents).collect { chunk ->
                        val delta = chunk.text
                        if (!delta.isNullOrEmpty()) {
                            emittedAnyDelta = true
                            buffer.append(delta)
                            emit(StreamEvent.Delta(delta))
                        }
                    }
                } else {
                    val response = model.generateContent(requestPayload.contents)
                    val text = response.text.orEmpty()
                    if (text.isNotEmpty()) {
                        buffer.append(text)
                    }
                }
                buffer.toString() to activeModelName
            }

            if (fullText.isNotBlank()) {
                emit(
                    StreamEvent.Completed(
                        fullText = fullText,
                        inputTokens = estimatedInputTokens,
                        outputTokens = (fullText.length / 4).coerceAtLeast(1),
                        latencyMs = System.currentTimeMillis() - startTime,
                        resolvedModel = resolvedModel
                    )
                )
            } else {
                emit(StreamEvent.Failure("Gemini returned an empty response."))
            }
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "Firebase AI Logic generation timed out after fallback", e)
            emit(StreamEvent.Failure("Generation timed out. Please try again."))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Firebase AI Logic generation failed", e)
            emit(StreamEvent.Failure(e.localizedMessage ?: "Firebase AI Logic request failed."))
        }
    }
}
