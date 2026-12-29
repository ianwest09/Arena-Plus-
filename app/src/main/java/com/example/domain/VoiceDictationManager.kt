package com.example.domain

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.speech.RecognitionListener
import android.speech.RecognitionService
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale

enum class SpeechEngineKind {
    RECOGNITION_SERVICE,
    ACTIVITY_INTENT
}

data class SpeechEngineOption(
    val key: String,
    val label: String,
    val packageName: String,
    val className: String,
    val kind: SpeechEngineKind,
    val isWhisper: Boolean,
    val isSystemDefault: Boolean = false
)

sealed interface DictationState {
    data object Idle : DictationState

    data class Listening(
        val engineLabel: String,
        val isWhisper: Boolean,
        val partialText: String = "",
        val rmsDb: Float = 0f
    ) : DictationState

    data class Processing(
        val engineLabel: String,
        val isWhisper: Boolean
    ) : DictationState

    data class Error(
        val message: String,
        val canFallbackToIntent: Boolean = false
    ) : DictationState
}

/**
 * Android Speech Recognition & Whisper integration controller.
 *
 * Dynamically discovers installed [RecognitionService] providers and
 * [RecognizerIntent.ACTION_RECOGNIZE_SPEECH] activities via [PackageManager]
 * (prioritizing Whisper / FUTO Voice Input when installed on the device),
 * streams partial transcripts into the chat input bar inline via [SpeechRecognizer],
 * and cleanly falls back to a targeted Whisper or system [RecognizerIntent] activity
 * when a Whisper app only exposes an Activity or inline binding is unavailable.
 */
class VoiceDictationManager(private val context: Context) {

    private val mainHandler = Handler(Looper.getMainLooper())
    private var speechRecognizer: SpeechRecognizer? = null
    private var activeEngineLabel: String = "System Speech"
    private var activeEngineIsWhisper: Boolean = false
    private var latestPartialText: String = ""
    private var sessionFinalCallback: ((String) -> Unit)? = null
    private var sessionPartialCallback: ((String) -> Unit)? = null
    private var sessionFallbackCallback: ((Intent, SpeechEngineOption?) -> Unit)? = null
    private var activeFallbackOption: SpeechEngineOption? = null

    private val _dictationState = MutableStateFlow<DictationState>(DictationState.Idle)
    val dictationState: StateFlow<DictationState> = _dictationState.asStateFlow()

    private val _availableEngines = MutableStateFlow<List<SpeechEngineOption>>(emptyList())
    val availableEngines: StateFlow<List<SpeechEngineOption>> = _availableEngines.asStateFlow()

    fun refreshEngines(): List<SpeechEngineOption> {
        val discovered = discoverEngines()
        _availableEngines.value = discovered
        return discovered
    }

    fun discoverEngines(): List<SpeechEngineOption> {
        val pm = context.packageManager
        val systemDefaultFlat = runCatching {
            Settings.Secure.getString(context.contentResolver, "voice_recognition_service")
        }.getOrNull().orEmpty()
        val systemDefaultPkg = systemDefaultFlat.substringBefore('/').trim()

        val found = linkedMapOf<String, SpeechEngineOption>()

        // 1. Discover RecognitionService providers (supports inline SpeechRecognizer dictation)
        val serviceIntent = Intent(RecognitionService.SERVICE_INTERFACE)
        val services = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.queryIntentServices(serviceIntent, PackageManager.ResolveInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                pm.queryIntentServices(serviceIntent, 0)
            }
        }.getOrDefault(emptyList())

        for (ri in services) {
            val info = ri.serviceInfo ?: continue
            val pkg = info.packageName ?: continue
            val cls = info.name ?: continue
            val label = runCatching { ri.loadLabel(pm)?.toString() }.getOrNull()
                ?.takeIf { it.isNotBlank() }
                ?: runCatching { pm.getApplicationLabel(info.applicationInfo).toString() }.getOrNull()
                    ?.takeIf { it.isNotBlank() }
                ?: pkg
            val key = "svc:$pkg/$cls"
            val isDefault = systemDefaultFlat == "$pkg/$cls" || (systemDefaultPkg.isNotEmpty() && systemDefaultPkg == pkg)
            val option = SpeechEngineOption(
                key = key,
                label = label,
                packageName = pkg,
                className = cls,
                kind = SpeechEngineKind.RECOGNITION_SERVICE,
                isWhisper = isWhisperMatch(pkg, cls, label),
                isSystemDefault = isDefault
            )
            found[key] = option
        }

        // 2. Discover ACTION_RECOGNIZE_SPEECH activities (covers Whisper apps exposing Activity intents only)
        val activityIntent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
        val activities = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.queryIntentActivities(activityIntent, PackageManager.ResolveInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                pm.queryIntentActivities(activityIntent, 0)
            }
        }.getOrDefault(emptyList())

        for (ri in activities) {
            val info = ri.activityInfo ?: continue
            val pkg = info.packageName ?: continue
            val cls = info.name ?: continue
            val label = runCatching { ri.loadLabel(pm)?.toString() }.getOrNull()
                ?.takeIf { it.isNotBlank() }
                ?: runCatching { pm.getApplicationLabel(info.applicationInfo).toString() }.getOrNull()
                    ?.takeIf { it.isNotBlank() }
                ?: pkg
            val isWhisper = isWhisperMatch(pkg, cls, label)
            // Keep activity entry if Whisper or no RecognitionService already registered for this package
            val alreadyHasServiceForPkg = found.values.any {
                it.kind == SpeechEngineKind.RECOGNITION_SERVICE && it.packageName == pkg
            }
            if (isWhisper || !alreadyHasServiceForPkg) {
                val key = "act:$pkg/$cls"
                found[key] = SpeechEngineOption(
                    key = key,
                    label = label,
                    packageName = pkg,
                    className = cls,
                    kind = SpeechEngineKind.ACTIVITY_INTENT,
                    isWhisper = isWhisper,
                    isSystemDefault = false
                )
            }
        }

        return rankSpeechEngines(found.values.toList())
    }

    fun startDictation(
        preferredEngineKey: String,
        preferOffline: Boolean,
        onPartialResult: (String) -> Unit,
        onFinalResult: (String) -> Unit,
        onRequestIntentFallback: (Intent, SpeechEngineOption?) -> Unit
    ) {
        val engines = refreshEngines()
        val chosen = resolvePreferredEngine(engines, preferredEngineKey)
        val intentFallbackTarget = engines.firstOrNull {
            it.kind == SpeechEngineKind.ACTIVITY_INTENT && (chosen == null || it.packageName == chosen.packageName || it.isWhisper)
        } ?: engines.firstOrNull { it.kind == SpeechEngineKind.ACTIVITY_INTENT }

        // If user selected (or only Whisper option is) an Activity intent engine, launch it directly.
        if (chosen != null && chosen.kind == SpeechEngineKind.ACTIVITY_INTENT) {
            val targetedIntent = buildRecognitionIntent(
                preferOffline = preferOffline,
                prompt = if (chosen.isWhisper) "Dictate with ${chosen.label}" else "Speak prompt for Arena Studio"
            ).apply {
                component = ComponentName(chosen.packageName, chosen.className)
            }
            onRequestIntentFallback(targetedIntent, chosen)
            return
        }

        // Check whether inline SpeechRecognizer can run.
        val canUseInline = chosen?.kind == SpeechEngineKind.RECOGNITION_SERVICE ||
            SpeechRecognizer.isRecognitionAvailable(context)

        if (!canUseInline) {
            val fallbackIntent = buildRecognitionIntent(preferOffline = preferOffline).apply {
                intentFallbackTarget?.let { component = ComponentName(it.packageName, it.className) }
            }
            onRequestIntentFallback(fallbackIntent, intentFallbackTarget)
            return
        }

        mainHandler.post {
            destroyRecognizerOnMain()
            sessionPartialCallback = onPartialResult
            sessionFinalCallback = onFinalResult
            sessionFallbackCallback = onRequestIntentFallback
            activeFallbackOption = intentFallbackTarget
            latestPartialText = ""
            activeEngineLabel = chosen?.label ?: "System Speech"
            activeEngineIsWhisper = chosen?.isWhisper == true

            val recognizer = try {
                if (chosen != null && chosen.kind == SpeechEngineKind.RECOGNITION_SERVICE && !chosen.isSystemDefault) {
                    SpeechRecognizer.createSpeechRecognizer(
                        context,
                        ComponentName(chosen.packageName, chosen.className)
                    )
                } else {
                    SpeechRecognizer.createSpeechRecognizer(context)
                }
            } catch (_: Exception) {
                null
            }

            if (recognizer == null) {
                val fallbackIntent = buildRecognitionIntent(preferOffline = preferOffline).apply {
                    intentFallbackTarget?.let { component = ComponentName(it.packageName, it.className) }
                }
                _dictationState.value = DictationState.Idle
                onRequestIntentFallback(fallbackIntent, intentFallbackTarget)
                return@post
            }

            speechRecognizer = recognizer
            recognizer.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {
                    _dictationState.value = DictationState.Listening(
                        engineLabel = activeEngineLabel,
                        isWhisper = activeEngineIsWhisper,
                        partialText = "",
                        rmsDb = 0f
                    )
                }

                override fun onBeginningOfSpeech() {
                    _dictationState.value = DictationState.Listening(
                        engineLabel = activeEngineLabel,
                        isWhisper = activeEngineIsWhisper,
                        partialText = latestPartialText,
                        rmsDb = 2f
                    )
                }

                override fun onRmsChanged(rmsdB: Float) {
                    val cur = _dictationState.value
                    if (cur is DictationState.Listening) {
                        _dictationState.value = cur.copy(rmsDb = rmsdB.coerceIn(0f, 12f))
                    }
                }

                override fun onBufferReceived(buffer: ByteArray?) = Unit

                override fun onEndOfSpeech() {
                    _dictationState.value = DictationState.Processing(
                        engineLabel = activeEngineLabel,
                        isWhisper = activeEngineIsWhisper
                    )
                }

                override fun onError(error: Int) {
                    val (msg, canFallback) = mapSpeechError(error)
                    val partialSnapshot = latestPartialText.trim()
                    destroyRecognizerOnMain()
                    if (partialSnapshot.isNotEmpty() &&
                        (error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT)
                    ) {
                        _dictationState.value = DictationState.Idle
                        sessionFinalCallback?.invoke(partialSnapshot)
                    } else if (canFallback && error == SpeechRecognizer.ERROR_CLIENT) {
                        _dictationState.value = DictationState.Error(msg, canFallbackToIntent = true)
                    } else {
                        _dictationState.value = DictationState.Error(msg, canFallbackToIntent = canFallback)
                    }
                }

                override fun onResults(results: Bundle?) {
                    val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    val finalText = matches?.firstOrNull()?.trim().orEmpty()
                        .ifBlank { latestPartialText.trim() }
                    val cb = sessionFinalCallback
                    destroyRecognizerOnMain()
                    _dictationState.value = DictationState.Idle
                    if (finalText.isNotBlank()) {
                        cb?.invoke(finalText)
                    }
                }

                override fun onPartialResults(partialResults: Bundle?) {
                    val partial = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull()?.trim().orEmpty()
                    if (partial.isNotEmpty()) {
                        latestPartialText = partial
                        _dictationState.value = DictationState.Listening(
                            engineLabel = activeEngineLabel,
                            isWhisper = activeEngineIsWhisper,
                            partialText = partial,
                            rmsDb = (_dictationState.value as? DictationState.Listening)?.rmsDb ?: 0f
                        )
                        sessionPartialCallback?.invoke(partial)
                    }
                }

                override fun onEvent(eventType: Int, params: Bundle?) = Unit
            })

            _dictationState.value = DictationState.Listening(
                engineLabel = activeEngineLabel,
                isWhisper = activeEngineIsWhisper
            )

            try {
                recognizer.startListening(
                    buildRecognitionIntent(
                        preferOffline = preferOffline,
                        prompt = if (activeEngineIsWhisper) "Dictate with $activeEngineLabel" else "Speak prompt for Arena Studio"
                    )
                )
            } catch (_: Exception) {
                destroyRecognizerOnMain()
                val fallbackIntent = buildRecognitionIntent(preferOffline = preferOffline).apply {
                    activeFallbackOption?.let { component = ComponentName(it.packageName, it.className) }
                }
                _dictationState.value = DictationState.Idle
                sessionFallbackCallback?.invoke(fallbackIntent, activeFallbackOption)
            }
        }
    }

    fun launchActivityFallbackNow(
        preferredEngineKey: String,
        preferOffline: Boolean,
        onLaunch: (Intent, SpeechEngineOption?) -> Unit
    ) {
        val engines = refreshEngines()
        val chosen = resolvePreferredEngine(engines, preferredEngineKey)
        val activityOption = engines.firstOrNull {
            it.kind == SpeechEngineKind.ACTIVITY_INTENT &&
                (chosen == null || it.packageName == chosen.packageName || it.isWhisper)
        } ?: engines.firstOrNull { it.kind == SpeechEngineKind.ACTIVITY_INTENT }

        val intent = buildRecognitionIntent(
            preferOffline = preferOffline,
            prompt = if (activityOption?.isWhisper == true) "Dictate with ${activityOption.label}" else "Speak prompt for Arena Studio"
        ).apply {
            activityOption?.let { component = ComponentName(it.packageName, it.className) }
        }
        clearError()
        onLaunch(intent, activityOption)
    }

    fun stopListening() {
        mainHandler.post {
            val current = _dictationState.value
            if (current is DictationState.Listening) {
                _dictationState.value = DictationState.Processing(current.engineLabel, current.isWhisper)
                runCatching { speechRecognizer?.stopListening() }
            }
        }
    }

    fun cancel() {
        mainHandler.post {
            destroyRecognizerOnMain()
            _dictationState.value = DictationState.Idle
            latestPartialText = ""
        }
    }

    fun clearError() {
        if (_dictationState.value is DictationState.Error) {
            _dictationState.value = DictationState.Idle
        }
    }

    fun release() {
        mainHandler.post {
            destroyRecognizerOnMain()
            _dictationState.value = DictationState.Idle
        }
    }

    private fun destroyRecognizerOnMain() {
        runCatching {
            speechRecognizer?.cancel()
            speechRecognizer?.destroy()
        }
        speechRecognizer = null
    }

    companion object {
        fun isWhisperMatch(packageName: String, className: String, label: String): Boolean {
            val combined = "$packageName $className $label".lowercase(Locale.ROOT)
            return combined.contains("whisper") ||
                combined.contains("futo.voiceinput") ||
                combined.contains("futo voice")
        }

        fun rankSpeechEngines(engines: List<SpeechEngineOption>): List<SpeechEngineOption> {
            return engines.sortedWith(
                compareByDescending<SpeechEngineOption> {
                    it.isWhisper && it.packageName.lowercase(Locale.ROOT).contains("whisper")
                }
                    .thenByDescending { it.isWhisper && it.kind == SpeechEngineKind.RECOGNITION_SERVICE }
                    .thenByDescending { it.isWhisper }
                    .thenByDescending { it.kind == SpeechEngineKind.RECOGNITION_SERVICE && it.isSystemDefault }
                    .thenByDescending { it.kind == SpeechEngineKind.RECOGNITION_SERVICE }
                    .thenBy { it.label.lowercase(Locale.ROOT) }
            )
        }

        fun resolvePreferredEngine(
            engines: List<SpeechEngineOption>,
            preferredKey: String
        ): SpeechEngineOption? {
            if (engines.isEmpty()) return null
            if (preferredKey.isNotBlank()) {
                engines.firstOrNull { it.key == preferredKey }?.let { return it }
            }
            return rankSpeechEngines(engines).firstOrNull()
        }

        fun mergeDictatedText(existingText: String, spokenChunk: String): String {
            val cleanChunk = spokenChunk.trim()
            if (cleanChunk.isEmpty()) return existingText
            val trimmedExisting = existingText.trimEnd()
            if (trimmedExisting.isEmpty()) return cleanChunk
            return "$trimmedExisting $cleanChunk"
        }

        fun buildRecognitionIntent(
            preferOffline: Boolean,
            languageTag: String? = null,
            prompt: String = "Speak prompt for Arena Studio"
        ): Intent {
            return Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, preferOffline)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
                putExtra(RecognizerIntent.EXTRA_PROMPT, prompt)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, languageTag?.takeIf { it.isNotBlank() } ?: Locale.getDefault().toLanguageTag())
            }
        }

        fun mapSpeechError(errorCode: Int): Pair<String, Boolean> = when (errorCode) {
            SpeechRecognizer.ERROR_AUDIO -> "Audio recording error. Check microphone access." to true
            SpeechRecognizer.ERROR_CLIENT -> "Speech service could not bind inline. Tap Intent to use the Whisper/system dialog." to true
            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Microphone permission is required for dictation." to false
            SpeechRecognizer.ERROR_NETWORK -> "Network error. Enable offline Whisper or check connection." to true
            SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "Speech network timed out. Try offline Whisper." to true
            SpeechRecognizer.ERROR_NO_MATCH -> "No speech detected. Try speaking closer to the mic." to false
            SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "Speech recognizer is busy. Wait a moment and retry." to false
            SpeechRecognizer.ERROR_SERVER -> "Speech server error. Try switching to offline Whisper." to true
            SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "Listening timed out before speech was heard." to false
            SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED -> "Language not supported by selected engine." to true
            SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE -> "Offline language model unavailable on selected engine." to true
            SpeechRecognizer.ERROR_TOO_MANY_REQUESTS -> "Too many speech requests. Retry shortly." to false
            else -> "Speech recognition failed (code $errorCode)." to true
        }
    }
}
