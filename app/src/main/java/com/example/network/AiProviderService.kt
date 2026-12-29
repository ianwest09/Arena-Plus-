package com.example.network

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

data class ChatPayloadMessage(
    val role: String,
    val content: String
)

sealed class StreamEvent {
    data object Reset : StreamEvent()
    data class Delta(val text: String) : StreamEvent()
    data class Completed(
        val fullText: String,
        val inputTokens: Int,
        val outputTokens: Int,
        val latencyMs: Long,
        val resolvedModel: String
    ) : StreamEvent()
    data class Failure(val message: String, val httpCode: Int? = null, val retryAfterSeconds: Int? = null) : StreamEvent()
}

data class ModelsFetchResult(
    val success: Boolean,
    val models: List<String> = emptyList(),
    val latencyMs: Long = 0L,
    val message: String = ""
)

internal sealed class AnthropicSseEvent {
    data class MessageStart(val model: String?, val inputTokens: Int) : AnthropicSseEvent()
    data class TextDelta(val text: String) : AnthropicSseEvent()
    data class MessageDelta(val outputTokens: Int) : AnthropicSseEvent()
    data class Error(val message: String) : AnthropicSseEvent()
    data object MessageStop : AnthropicSseEvent()
    data object Ignored : AnthropicSseEvent()
}

internal data class AnthropicParsedResponse(
    val text: String,
    val model: String,
    val inputTokens: Int,
    val outputTokens: Int
)

internal const val ANTHROPIC_API_VERSION = "2023-06-01"
internal val DEFAULT_ANTHROPIC_MODELS = listOf(
    "claude-sonnet-4-20250514",
    "claude-3-5-sonnet-latest",
    "claude-3-5-haiku-latest"
)

/**
 * Pure helper that builds an Anthropic Messages API request payload:
 * - extracts system messages into top-level "system"
 * - merges consecutive same-role messages to honor strict alternation
 * - clamps temperature to [0.0, 1.0] and omits top_p when temperature is sent
 */
internal fun buildAnthropicRequestPayload(
    modelId: String,
    messages: List<ChatPayloadMessage>,
    temperature: Float,
    maxOutputTokens: Int,
    streaming: Boolean
): JSONObject {
    val systemParts = messages
        .filter { it.role.equals("system", ignoreCase = true) && it.content.isNotBlank() }
        .map { it.content.trim() }

    val mergedTurns = mutableListOf<Pair<String, String>>()
    messages.forEach { msg ->
        val normalizedRole = msg.role.lowercase()
        if (normalizedRole != "user" && normalizedRole != "assistant") return@forEach
        val text = msg.content.trim()
        if (text.isEmpty()) return@forEach
        if (mergedTurns.isEmpty() && normalizedRole != "user") {
            return@forEach
        }
        if (mergedTurns.isNotEmpty() && mergedTurns.last().first == normalizedRole) {
            val prev = mergedTurns.removeAt(mergedTurns.lastIndex)
            mergedTurns.add(prev.first to "${prev.second}\n\n$text")
        } else {
            mergedTurns.add(normalizedRole to text)
        }
    }

    val messagesArray = JSONArray().apply {
        mergedTurns.forEach { (role, content) ->
            put(JSONObject().put("role", role).put("content", content))
        }
    }

    val roundedTemp = Math.round(temperature.coerceIn(0f, 1f).toDouble() * 100.0) / 100.0
    return JSONObject().apply {
        put("model", modelId.trim().ifBlank { DEFAULT_ANTHROPIC_MODELS.first() })
        if (systemParts.isNotEmpty()) {
            put("system", systemParts.joinToString("\n\n"))
        }
        put("messages", messagesArray)
        put("max_tokens", maxOutputTokens.coerceIn(64, 32768))
        put("temperature", roundedTemp)
        put("stream", streaming)
    }
}

internal fun parseAnthropicSseLine(data: String): AnthropicSseEvent {
    val trimmed = data.trim()
    if (trimmed.isEmpty() || trimmed == "[DONE]") return AnthropicSseEvent.Ignored
    return runCatching {
        val obj = JSONObject(trimmed)
        when (obj.optString("type")) {
            "message_start" -> {
                val msg = obj.optJSONObject("message")
                val model = msg?.optString("model")?.takeIf { it.isNotBlank() }
                val inputTok = msg?.optJSONObject("usage")?.optInt("input_tokens", 0) ?: 0
                AnthropicSseEvent.MessageStart(model, inputTok)
            }
            "content_block_delta" -> {
                val delta = obj.optJSONObject("delta")
                val deltaType = delta?.optString("type")
                val text = delta?.optString("text", "").orEmpty()
                if (deltaType == "text_delta" && text.isNotEmpty()) {
                    AnthropicSseEvent.TextDelta(text)
                } else {
                    AnthropicSseEvent.Ignored
                }
            }
            "message_delta" -> {
                val outTok = obj.optJSONObject("usage")?.optInt("output_tokens", 0) ?: 0
                AnthropicSseEvent.MessageDelta(outTok)
            }
            "message_stop" -> AnthropicSseEvent.MessageStop
            "error" -> {
                val errMsg = obj.optJSONObject("error")?.optString("message")
                    ?.takeIf { it.isNotBlank() }
                    ?: "Anthropic streaming error"
                AnthropicSseEvent.Error(errMsg)
            }
            else -> AnthropicSseEvent.Ignored
        }
    }.getOrDefault(AnthropicSseEvent.Ignored)
}

internal fun parseAnthropicNonStreamingResponse(rawJson: String, fallbackModel: String): AnthropicParsedResponse? {
    return runCatching {
        val obj = JSONObject(rawJson)
        val model = obj.optString("model").ifBlank { fallbackModel }
        val blocks = obj.optJSONArray("content")
        val textBuilder = StringBuilder()
        if (blocks != null) {
            for (i in 0 until blocks.length()) {
                val block = blocks.optJSONObject(i) ?: continue
                if (block.optString("type") == "text") {
                    textBuilder.append(block.optString("text", ""))
                }
            }
        }
        val usage = obj.optJSONObject("usage")
        AnthropicParsedResponse(
            text = textBuilder.toString(),
            model = model,
            inputTokens = usage?.optInt("input_tokens", 0) ?: 0,
            outputTokens = usage?.optInt("output_tokens", 0) ?: 0
        )
    }.getOrNull()
}

/**
 * Multi-backend HTTP + SSE streaming client supporting:
 * - OpenAI-compatible gateways (Arena.ai, OpenAI, OpenRouter, LAN Ollama/LM Studio)
 * - Anthropic Messages API (https://api.anthropic.com/v1/messages)
 * Never logs Authorization or x-api-key headers.
 */
class AiProviderService {

    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()
    private val activeCalls = ConcurrentHashMap.newKeySet<Call>()

    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    fun cancelActiveStream() {
        activeCalls.toList().forEach { it.cancel() }
        activeCalls.clear()
    }

    private fun normalizeBaseUrl(raw: String, providerType: String): String {
        val trimmed = raw.trim().trimEnd('/')
        if (trimmed.isNotEmpty()) return trimmed
        return if (providerType == "ANTHROPIC") "https://api.anthropic.com/v1" else "https://api.arena.ai/v1"
    }

    suspend fun fetchModels(
        baseUrl: String,
        apiKey: String,
        providerType: String
    ): ModelsFetchResult = withContext(Dispatchers.IO) {
        val start = System.currentTimeMillis()
        if (providerType != "LOCAL_NETWORK" && apiKey.isBlank()) {
            return@withContext ModelsFetchResult(
                success = false,
                message = "API key is missing. Add a key in Routing or Provider settings."
            )
        }
        val isAnthropic = providerType == "ANTHROPIC"
        val url = "${normalizeBaseUrl(baseUrl, providerType)}/models"
        val reqBuilder = Request.Builder()
            .url(url)
            .get()
            .header("Accept", "application/json")
        if (isAnthropic) {
            reqBuilder.header("x-api-key", apiKey.trim())
            reqBuilder.header("anthropic-version", ANTHROPIC_API_VERSION)
        } else if (apiKey.isNotBlank()) {
            reqBuilder.header("Authorization", "Bearer ${apiKey.trim()}")
        }

        try {
            client.newCall(reqBuilder.build()).execute().use { resp ->
                val elapsed = System.currentTimeMillis() - start
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    if (isAnthropic && resp.code == 404) {
                        return@withContext ModelsFetchResult(
                            success = true,
                            models = DEFAULT_ANTHROPIC_MODELS,
                            latencyMs = elapsed,
                            message = "Anthropic endpoint reachable (${elapsed} ms) • using default Claude models"
                        )
                    }
                    val hint = when (resp.code) {
                        401, 403 -> "Authentication rejected (HTTP ${resp.code}). Verify API key."
                        429 -> "Rate limited (HTTP 429). Retry after ${resp.header("Retry-After") ?: "a moment"}."
                        404 -> "Endpoint /models not found at $url (HTTP 404)."
                        else -> "HTTP ${resp.code}: ${extractErrorMessage(body)}"
                    }
                    return@withContext ModelsFetchResult(false, latencyMs = elapsed, message = hint)
                }
                val parsed = mutableListOf<String>()
                runCatching {
                    val root = JSONObject(body)
                    val data = root.optJSONArray("data")
                    if (data != null) {
                        for (i in 0 until data.length()) {
                            val obj = data.optJSONObject(i)
                            val id = obj?.optString("id").orEmpty()
                            if (id.isNotBlank()) parsed.add(id)
                        }
                    }
                }
                val finalModels = if (parsed.isNotEmpty()) {
                    parsed.distinct().sorted().take(80)
                } else if (isAnthropic) {
                    DEFAULT_ANTHROPIC_MODELS
                } else {
                    emptyList()
                }
                val msg = if (parsed.isNotEmpty()) {
                    "Connected (${elapsed} ms) • ${parsed.size} model(s) discovered"
                } else {
                    "Connected (${elapsed} ms) • endpoint reachable"
                }
                ModelsFetchResult(true, finalModels, elapsed, msg)
            }
        } catch (e: IOException) {
            ModelsFetchResult(
                success = false,
                latencyMs = System.currentTimeMillis() - start,
                message = "Connection failed: ${e.message ?: "Network error"}"
            )
        } catch (e: Exception) {
            ModelsFetchResult(
                success = false,
                latencyMs = System.currentTimeMillis() - start,
                message = "Unexpected error: ${e.message ?: "Invalid URL"}"
            )
        }
    }

    fun streamChatCompletion(
        baseUrl: String,
        apiKey: String,
        providerType: String,
        modelId: String,
        messages: List<ChatPayloadMessage>,
        temperature: Float,
        topP: Float,
        maxOutputTokens: Int,
        streaming: Boolean
    ): Flow<StreamEvent> {
        return if (providerType == "ANTHROPIC") {
            streamAnthropicCompletion(
                baseUrl = baseUrl,
                apiKey = apiKey,
                modelId = modelId,
                messages = messages,
                temperature = temperature,
                maxOutputTokens = maxOutputTokens,
                streaming = streaming
            )
        } else {
            streamOpenAiCompatibleCompletion(
                baseUrl = baseUrl,
                apiKey = apiKey,
                providerType = providerType,
                modelId = modelId,
                messages = messages,
                temperature = temperature,
                topP = topP,
                maxOutputTokens = maxOutputTokens,
                streaming = streaming
            )
        }
    }

    private fun streamAnthropicCompletion(
        baseUrl: String,
        apiKey: String,
        modelId: String,
        messages: List<ChatPayloadMessage>,
        temperature: Float,
        maxOutputTokens: Int,
        streaming: Boolean
    ): Flow<StreamEvent> = callbackFlow {
        if (apiKey.isBlank()) {
            trySend(
                StreamEvent.Failure(
                    "No Anthropic API key configured. Add it in Routing or Settings > AI Providers."
                )
            )
            close()
            return@callbackFlow
        }

        val payload = buildAnthropicRequestPayload(
            modelId = modelId,
            messages = messages,
            temperature = temperature,
            maxOutputTokens = maxOutputTokens,
            streaming = streaming
        )
        if ((payload.optJSONArray("messages")?.length() ?: 0) == 0) {
            trySend(StreamEvent.Failure("Cannot send empty prompt to Anthropic."))
            close()
            return@callbackFlow
        }

        val url = "${normalizeBaseUrl(baseUrl, "ANTHROPIC")}/messages"
        val req = Request.Builder()
            .url(url)
            .post(payload.toString().toRequestBody(jsonMediaType))
            .header("Content-Type", "application/json")
            .header("Accept", if (streaming) "text/event-stream" else "application/json")
            .header("x-api-key", apiKey.trim())
            .header("anthropic-version", ANTHROPIC_API_VERSION)
            .build()

        val startTime = System.currentTimeMillis()
        val call = client.newCall(req)
        activeCalls.add(call)

        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                activeCalls.remove(call)
                if (call.isCanceled()) {
                    trySend(StreamEvent.Failure("Generation stopped by user."))
                } else {
                    trySend(StreamEvent.Failure("Network error: ${e.message ?: "Request failed"}"))
                }
                close()
            }

            override fun onResponse(call: Call, response: Response) {
                response.use { resp ->
                    if (!resp.isSuccessful) {
                        val errBody = resp.body?.string().orEmpty()
                        val retryAfter = resp.header("Retry-After")?.toIntOrNull()
                        val detail = extractErrorMessage(errBody)
                        val msg = when (resp.code) {
                            401, 403 -> "HTTP ${resp.code}: Invalid or unauthorized Anthropic API key."
                            429 -> "HTTP 429: Anthropic rate limit exceeded.${if (retryAfter != null) " Retry after ${retryAfter}s." else ""}"
                            else -> "HTTP ${resp.code}: $detail"
                        }
                        trySend(StreamEvent.Failure(msg, resp.code, retryAfter))
                        activeCalls.remove(call)
                        close()
                        return
                    }

                    val contentType = resp.header("Content-Type").orEmpty().lowercase()
                    if (streaming && contentType.contains("text/event-stream")) {
                        val buffer = StringBuilder()
                        var inputTokens = 0
                        var outputTokens = 0
                        var resolvedModel = modelId
                        var streamError: String? = null
                        try {
                            val reader = resp.body?.charStream()?.buffered()
                            if (reader == null) {
                                trySend(StreamEvent.Failure("Empty streaming response body."))
                            } else {
                                while (!call.isCanceled()) {
                                    val line = reader.readLine() ?: break
                                    if (!line.startsWith("data:")) continue
                                    when (val evt = parseAnthropicSseLine(line.removePrefix("data:"))) {
                                        is AnthropicSseEvent.MessageStart -> {
                                            if (!evt.model.isNullOrBlank()) resolvedModel = evt.model
                                            if (evt.inputTokens > 0) inputTokens = evt.inputTokens
                                        }
                                        is AnthropicSseEvent.TextDelta -> {
                                            buffer.append(evt.text)
                                            trySend(StreamEvent.Delta(evt.text))
                                        }
                                        is AnthropicSseEvent.MessageDelta -> {
                                            if (evt.outputTokens > 0) outputTokens = evt.outputTokens
                                        }
                                        is AnthropicSseEvent.Error -> {
                                            streamError = evt.message
                                            break
                                        }
                                        is AnthropicSseEvent.MessageStop -> break
                                        is AnthropicSseEvent.Ignored -> Unit
                                    }
                                }
                                if (streamError != null && buffer.isEmpty()) {
                                    trySend(StreamEvent.Failure(streamError))
                                } else {
                                    trySend(
                                        StreamEvent.Completed(
                                            fullText = buffer.toString(),
                                            inputTokens = inputTokens.ifZeroEstimate(messages.sumOf { it.content.length / 4 }),
                                            outputTokens = outputTokens.ifZeroEstimate(buffer.length / 4),
                                            latencyMs = System.currentTimeMillis() - startTime,
                                            resolvedModel = resolvedModel
                                        )
                                    )
                                }
                            }
                        } catch (e: Exception) {
                            if (buffer.isNotEmpty()) {
                                trySend(
                                    StreamEvent.Completed(
                                        fullText = buffer.toString(),
                                        inputTokens = inputTokens,
                                        outputTokens = outputTokens.ifZeroEstimate(buffer.length / 4),
                                        latencyMs = System.currentTimeMillis() - startTime,
                                        resolvedModel = resolvedModel
                                    )
                                )
                            } else {
                                trySend(StreamEvent.Failure("Stream interrupted: ${e.message ?: "unknown"}"))
                            }
                        }
                    } else {
                        val raw = resp.body?.string().orEmpty()
                        val parsed = parseAnthropicNonStreamingResponse(raw, modelId)
                        if (parsed != null && parsed.text.isNotBlank()) {
                            trySend(
                                StreamEvent.Completed(
                                    fullText = parsed.text,
                                    inputTokens = parsed.inputTokens.ifZeroEstimate(messages.sumOf { it.content.length / 4 }),
                                    outputTokens = parsed.outputTokens.ifZeroEstimate(parsed.text.length / 4),
                                    latencyMs = System.currentTimeMillis() - startTime,
                                    resolvedModel = parsed.model
                                )
                            )
                        } else {
                            trySend(StreamEvent.Failure("Anthropic returned an empty message."))
                        }
                    }
                }
                activeCalls.remove(call)
                close()
            }
        })

        awaitClose {
            activeCalls.remove(call)
            if (!call.isCanceled()) {
                call.cancel()
            }
        }
    }

    private fun streamOpenAiCompatibleCompletion(
        baseUrl: String,
        apiKey: String,
        providerType: String,
        modelId: String,
        messages: List<ChatPayloadMessage>,
        temperature: Float,
        topP: Float,
        maxOutputTokens: Int,
        streaming: Boolean
    ): Flow<StreamEvent> = callbackFlow {
        if (providerType != "LOCAL_NETWORK" && apiKey.isBlank()) {
            trySend(
                StreamEvent.Failure(
                    "No API key configured for this provider. Configure credentials in Routing or Settings > AI Providers."
                )
            )
            close()
            return@callbackFlow
        }

        val url = "${normalizeBaseUrl(baseUrl, providerType)}/chat/completions"
        val messagesJson = JSONArray().apply {
            messages.forEach { m ->
                put(JSONObject().put("role", m.role).put("content", m.content))
            }
        }
        val payload = JSONObject().apply {
            put("model", modelId.trim().ifBlank { "arena-auto" })
            put("messages", messagesJson)
            put("temperature", temperature.toDouble())
            put("top_p", topP.toDouble())
            put("max_tokens", maxOutputTokens.coerceIn(64, 32768))
            put("stream", streaming)
            if (streaming) {
                put("stream_options", JSONObject().put("include_usage", true))
            }
        }

        val reqBuilder = Request.Builder()
            .url(url)
            .post(payload.toString().toRequestBody(jsonMediaType))
            .header("Content-Type", "application/json")
            .header("Accept", if (streaming) "text/event-stream" else "application/json")
        if (apiKey.isNotBlank()) {
            reqBuilder.header("Authorization", "Bearer ${apiKey.trim()}")
        }

        val startTime = System.currentTimeMillis()
        val call = client.newCall(reqBuilder.build())
        activeCalls.add(call)

        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                activeCalls.remove(call)
                if (call.isCanceled()) {
                    trySend(StreamEvent.Failure("Generation stopped by user."))
                } else {
                    trySend(StreamEvent.Failure("Network error: ${e.message ?: "Request failed"}"))
                }
                close()
            }

            override fun onResponse(call: Call, response: Response) {
                response.use { resp ->
                    if (!resp.isSuccessful) {
                        val errBody = resp.body?.string().orEmpty()
                        val retryAfter = resp.header("Retry-After")?.toIntOrNull()
                        val detail = extractErrorMessage(errBody)
                        val msg = when (resp.code) {
                            401, 403 -> "HTTP ${resp.code}: Invalid or unauthorized API key."
                            429 -> "HTTP 429: Rate limit exceeded.${if (retryAfter != null) " Retry after ${retryAfter}s." else ""}"
                            else -> "HTTP ${resp.code}: $detail"
                        }
                        trySend(StreamEvent.Failure(msg, resp.code, retryAfter))
                        activeCalls.remove(call)
                        close()
                        return
                    }

                    val contentType = resp.header("Content-Type").orEmpty().lowercase()
                    if (streaming && contentType.contains("text/event-stream")) {
                        val buffer = StringBuilder()
                        var inputTokens = 0
                        var outputTokens = 0
                        var resolvedModel = modelId
                        try {
                            val reader = resp.body?.charStream()?.buffered()
                            if (reader == null) {
                                trySend(StreamEvent.Failure("Empty streaming response body."))
                            } else {
                                while (!call.isCanceled()) {
                                    val line = reader.readLine() ?: break
                                    if (!line.startsWith("data:")) continue
                                    val data = line.removePrefix("data:").trim()
                                    if (data.isEmpty()) continue
                                    if (data == "[DONE]") break
                                    runCatching {
                                        val obj = JSONObject(data)
                                        val m = obj.optString("model")
                                        if (m.isNotBlank()) resolvedModel = m
                                        val usage = obj.optJSONObject("usage")
                                        if (usage != null) {
                                            inputTokens = usage.optInt("prompt_tokens", inputTokens)
                                            outputTokens = usage.optInt("completion_tokens", outputTokens)
                                        }
                                        val choices = obj.optJSONArray("choices")
                                        if (choices != null && choices.length() > 0) {
                                            val delta = choices.getJSONObject(0).optJSONObject("delta")
                                            val chunk = delta?.optString("content", "").orEmpty()
                                            if (chunk.isNotEmpty()) {
                                                buffer.append(chunk)
                                                trySend(StreamEvent.Delta(chunk))
                                            }
                                        }
                                    }
                                }
                                trySend(
                                    StreamEvent.Completed(
                                        fullText = buffer.toString(),
                                        inputTokens = inputTokens.ifZeroEstimate(messages.sumOf { it.content.length / 4 }),
                                        outputTokens = outputTokens.ifZeroEstimate(buffer.length / 4),
                                        latencyMs = System.currentTimeMillis() - startTime,
                                        resolvedModel = resolvedModel
                                    )
                                )
                            }
                        } catch (e: Exception) {
                            if (buffer.isNotEmpty()) {
                                trySend(
                                    StreamEvent.Completed(
                                        fullText = buffer.toString(),
                                        inputTokens = inputTokens,
                                        outputTokens = outputTokens.ifZeroEstimate(buffer.length / 4),
                                        latencyMs = System.currentTimeMillis() - startTime,
                                        resolvedModel = resolvedModel
                                    )
                                )
                            } else {
                                trySend(StreamEvent.Failure("Stream interrupted: ${e.message ?: "unknown"}"))
                            }
                        }
                    } else {
                        val raw = resp.body?.string().orEmpty()
                        try {
                            val obj = JSONObject(raw)
                            val resolvedModel = obj.optString("model").ifBlank { modelId }
                            val choices = obj.optJSONArray("choices")
                            val content = choices?.optJSONObject(0)
                                ?.optJSONObject("message")
                                ?.optString("content")
                                .orEmpty()
                            val usage = obj.optJSONObject("usage")
                            val inTok = usage?.optInt("prompt_tokens", 0) ?: 0
                            val outTok = usage?.optInt("completion_tokens", 0) ?: 0
                            if (content.isNotBlank()) {
                                trySend(
                                    StreamEvent.Completed(
                                        fullText = content,
                                        inputTokens = inTok.ifZeroEstimate(messages.sumOf { it.content.length / 4 }),
                                        outputTokens = outTok.ifZeroEstimate(content.length / 4),
                                        latencyMs = System.currentTimeMillis() - startTime,
                                        resolvedModel = resolvedModel
                                    )
                                )
                            } else {
                                trySend(StreamEvent.Failure("Provider returned an empty message."))
                            }
                        } catch (e: Exception) {
                            trySend(StreamEvent.Failure("Failed to parse JSON response: ${e.message}"))
                        }
                    }
                }
                activeCalls.remove(call)
                close()
            }
        })

        awaitClose {
            activeCalls.remove(call)
            if (!call.isCanceled()) {
                call.cancel()
            }
        }
    }

    private fun extractErrorMessage(body: String): String {
        if (body.isBlank()) return "No error detail returned."
        return runCatching {
            val obj = JSONObject(body)
            val err = obj.optJSONObject("error")
            err?.optString("message")?.takeIf { it.isNotBlank() }
                ?: obj.optString("message").takeIf { it.isNotBlank() }
                ?: body.take(180)
        }.getOrElse { body.take(180) }
    }

    private fun Int.ifZeroEstimate(fallback: Int): Int = if (this > 0) this else fallback.coerceAtLeast(1)
}
