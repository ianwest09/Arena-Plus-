package com.example.domain

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale
import java.util.UUID

data class TtsVoiceOption(
    val name: String,
    val displayLabel: String,
    val localeTag: String,
    val isNetworkRequired: Boolean,
    val qualityScore: Int
)

internal fun stripMarkdownForSpeech(raw: String): String {
    return raw
        .replace(Regex("```[\\s\\S]*?```"), " code block omitted. ")
        .replace(Regex("`([^`]*)`"), "$1")
        .replace(Regex("^#{1,6}\\s*", RegexOption.MULTILINE), "")
        .replace(Regex("\\*\\*([^*]+)\\*\\*"), "$1")
        .replace(Regex("\\*([^*]+)\\*"), "$1")
        .replace(Regex("__([^_]+)__"), "$1")
        .replace(Regex("\\[([^\\]]+)]\\((https?://[^)]+)\\)"), "$1")
        .replace(Regex("^\\s*[-*+]\\s+", RegexOption.MULTILINE), "")
        .replace(Regex("\\s+"), " ")
        .trim()
}

internal fun formatTtsVoiceLabel(voiceName: String, localeTag: String, isNetwork: Boolean): String {
    val short = voiceName
        .substringAfterLast('-')
        .substringAfterLast('#')
        .replace('_', ' ')
        .replaceFirstChar { it.uppercase() }
    val mode = if (isNetwork) "Online" else "Offline"
    val cleanLocale = localeTag.ifBlank { "default" }
    return "$cleanLocale • $short ($mode)"
}

/**
 * Integrates:
 * 1. Android TextToSpeech with variable speech rate (0.5x–2.5x), voice selection,
 *    pause/resume, rewind/forward, and real utterance range progress tracking.
 * 2. Speechify Android app via ACTION_SEND intent (com.cliffweitzman.speechify2)
 *    with automatic Android Sharesheet fallback.
 */
class SpeechManager(private val context: Context) {

    private var tts: TextToSpeech? = null
    private var isTtsReady = false
    private var activeFullText: String = ""
    private var activeBaseOffset: Int = 0
    private var activeCurrentOffset: Int = 0
    private var activeUtteranceId: String = ""

    private val _isSpeaking = MutableStateFlow(false)
    val isSpeaking: StateFlow<Boolean> = _isSpeaking.asStateFlow()

    private val _isPaused = MutableStateFlow(false)
    val isPaused: StateFlow<Boolean> = _isPaused.asStateFlow()

    private val _speakingLabel = MutableStateFlow("")
    val speakingLabel: StateFlow<String> = _speakingLabel.asStateFlow()

    private val _currentRate = MutableStateFlow(1.0f)
    val currentRate: StateFlow<Float> = _currentRate.asStateFlow()

    private val _selectedVoiceName = MutableStateFlow("")
    val selectedVoiceName: StateFlow<String> = _selectedVoiceName.asStateFlow()

    private val _availableVoices = MutableStateFlow<List<TtsVoiceOption>>(emptyList())
    val availableVoices: StateFlow<List<TtsVoiceOption>> = _availableVoices.asStateFlow()

    private val _progressFraction = MutableStateFlow(0f)
    val progressFraction: StateFlow<Float> = _progressFraction.asStateFlow()

    fun isSpeechifyInstalled(): Boolean {
        return try {
            context.packageManager.getPackageInfo("com.cliffweitzman.speechify2", PackageManager.PackageInfoFlags.of(0))
            true
        } catch (_: Exception) {
            false
        }
    }

    fun warmUpVoices(preferredVoiceName: String = "", rate: Float = 1.0f) {
        _currentRate.value = rate.coerceIn(0.5f, 2.5f)
        if (preferredVoiceName.isNotBlank()) {
            _selectedVoiceName.value = preferredVoiceName
        }
        ensureTtsInitialized { ready ->
            if (ready) {
                refreshVoices()
                if (preferredVoiceName.isNotBlank()) {
                    applyVoiceInternal(preferredVoiceName)
                }
            }
        }
    }

    fun refreshVoices(): List<TtsVoiceOption> {
        val engine = tts ?: return _availableVoices.value
        val deviceLang = Locale.getDefault().language
        val options = runCatching {
            engine.voices.orEmpty()
                .filter { !it.features.contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED) }
                .sortedWith(
                    compareByDescending<Voice> { it.locale.language == deviceLang }
                        .thenBy { it.isNetworkConnectionRequired }
                        .thenByDescending { it.quality }
                        .thenBy { it.name }
                )
                .take(40)
                .map { v ->
                    TtsVoiceOption(
                        name = v.name,
                        displayLabel = formatTtsVoiceLabel(v.name, v.locale.toLanguageTag(), v.isNetworkConnectionRequired),
                        localeTag = v.locale.toLanguageTag(),
                        isNetworkRequired = v.isNetworkConnectionRequired,
                        qualityScore = v.quality
                    )
                }
        }.getOrDefault(emptyList())
        _availableVoices.value = options
        return options
    }

    fun selectVoice(voiceName: String, replayIfActive: Boolean = false) {
        _selectedVoiceName.value = voiceName
        ensureTtsInitialized { ready ->
            if (!ready) return@ensureTtsInitialized
            if (voiceName.isBlank()) {
                runCatching { tts?.language = Locale.getDefault() }
            } else {
                applyVoiceInternal(voiceName)
            }
            if (replayIfActive && _isSpeaking.value && !_isPaused.value && activeFullText.isNotBlank()) {
                speakFromOffset(activeCurrentOffset)
            }
        }
    }

    fun updateSpeechRate(rate: Float, replayIfActive: Boolean = true) {
        val clamped = rate.coerceIn(0.5f, 2.5f)
        _currentRate.value = clamped
        tts?.setSpeechRate(clamped)
        if (replayIfActive && _isSpeaking.value && !_isPaused.value && activeFullText.isNotBlank()) {
            speakFromOffset(activeCurrentOffset)
        }
    }

    fun speak(
        text: String,
        rate: Float = _currentRate.value,
        label: String = "Response",
        voiceName: String = _selectedVoiceName.value
    ) {
        val clean = stripMarkdownForSpeech(text).take(6000)
        if (clean.isBlank()) return
        val clampedRate = rate.coerceIn(0.5f, 2.5f)
        _currentRate.value = clampedRate
        if (voiceName.isNotBlank()) _selectedVoiceName.value = voiceName
        activeFullText = clean
        activeBaseOffset = 0
        activeCurrentOffset = 0
        _speakingLabel.value = label
        _progressFraction.value = 0f

        ensureTtsInitialized { ready ->
            if (!ready) return@ensureTtsInitialized
            refreshVoices()
            if (_selectedVoiceName.value.isNotBlank()) {
                applyVoiceInternal(_selectedVoiceName.value)
            }
            speakFromOffset(0)
        }
    }

    fun previewVoice(voiceName: String, rate: Float = _currentRate.value) {
        val sample = "Arena Studio audio playback preview at ${String.format(Locale.US, "%.2f", rate)} times speed."
        speak(sample, rate = rate, label = "Voice Preview", voiceName = voiceName)
    }

    fun pause() {
        if (!_isSpeaking.value || _isPaused.value) return
        activeUtteranceId = ""
        tts?.stop()
        _isPaused.value = true
    }

    fun resume() {
        if (activeFullText.isBlank()) return
        _isPaused.value = false
        ensureTtsInitialized { ready ->
            if (ready) speakFromOffset(activeCurrentOffset.coerceIn(0, (activeFullText.length - 1).coerceAtLeast(0)))
        }
    }

    fun togglePlayPause() {
        if (_isPaused.value) resume()
        else if (_isSpeaking.value) pause()
    }

    fun rewindChars(chars: Int = 220) {
        if (activeFullText.isBlank()) return
        val target = (activeCurrentOffset - chars).coerceAtLeast(0)
        activeCurrentOffset = target
        updateProgressFraction(target)
        if (_isSpeaking.value && !_isPaused.value) {
            speakFromOffset(target)
        }
    }

    fun forwardChars(chars: Int = 220) {
        if (activeFullText.isBlank()) return
        val target = (activeCurrentOffset + chars).coerceAtMost((activeFullText.length - 1).coerceAtLeast(0))
        activeCurrentOffset = target
        updateProgressFraction(target)
        if (_isSpeaking.value && !_isPaused.value) {
            speakFromOffset(target)
        }
    }

    fun stop() {
        activeUtteranceId = ""
        tts?.stop()
        activeFullText = ""
        activeBaseOffset = 0
        activeCurrentOffset = 0
        _isSpeaking.value = false
        _isPaused.value = false
        _speakingLabel.value = ""
        _progressFraction.value = 0f
    }

    private fun speakFromOffset(offset: Int) {
        val full = activeFullText
        if (full.isBlank()) return
        val safeOffset = offset.coerceIn(0, (full.length - 1).coerceAtLeast(0))
        val slice = full.substring(safeOffset).take(3900)
        if (slice.isBlank()) {
            stop()
            return
        }
        activeBaseOffset = safeOffset
        activeCurrentOffset = safeOffset
        val uid = UUID.randomUUID().toString()
        activeUtteranceId = uid
        _isSpeaking.value = true
        _isPaused.value = false
        updateProgressFraction(safeOffset)
        tts?.setSpeechRate(_currentRate.value.coerceIn(0.5f, 2.5f))
        tts?.speak(slice, TextToSpeech.QUEUE_FLUSH, null, uid)
    }

    private fun updateProgressFraction(offset: Int) {
        val len = activeFullText.length.coerceAtLeast(1)
        _progressFraction.value = (offset.toFloat() / len.toFloat()).coerceIn(0f, 1f)
    }

    private fun applyVoiceInternal(voiceName: String) {
        val engine = tts ?: return
        val match = runCatching {
            engine.voices.orEmpty().firstOrNull { it.name == voiceName }
        }.getOrNull()
        if (match != null) {
            runCatching { engine.voice = match }
        }
    }

    /**
     * Shares text directly to Speechify if installed; otherwise opens the system Sharesheet
     * so users can pick any reader or note app without dead ends.
     */
    fun shareToSpeechify(text: String, title: String = "Arena Studio"): String {
        val clean = text.trim()
        if (clean.isBlank()) return "Nothing to share."
        val directIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, title)
            putExtra(Intent.EXTRA_TEXT, clean)
            setPackage("com.cliffweitzman.speechify2")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return try {
            context.startActivity(directIntent)
            "Opened in Speechify."
        } catch (_: ActivityNotFoundException) {
            shareViaChooser(clean, title, "Share to Speechify or Reader")
            "Speechify not installed — opened Android Sharesheet."
        } catch (_: Exception) {
            shareViaChooser(clean, title, "Share text")
            "Opened Android Sharesheet fallback."
        }
    }

    fun shareViaChooser(text: String, title: String = "Arena Studio", chooserTitle: String = "Share") {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, title)
            putExtra(Intent.EXTRA_TEXT, text)
        }
        val chooser = Intent.createChooser(intent, chooserTitle).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(chooser) }
    }

    private fun ensureTtsInitialized(onReady: (Boolean) -> Unit) {
        if (isTtsReady && tts != null) {
            onReady(true)
            return
        }
        tts = TextToSpeech(context.applicationContext) { status ->
            isTtsReady = (status == TextToSpeech.SUCCESS)
            if (isTtsReady) {
                tts?.language = Locale.getDefault()
                tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {
                        if (utteranceId == activeUtteranceId) {
                            _isSpeaking.value = true
                            _isPaused.value = false
                        }
                    }

                    override fun onRangeStart(utteranceId: String?, start: Int, end: Int, frame: Int) {
                        if (utteranceId == activeUtteranceId) {
                            val absOffset = (activeBaseOffset + start).coerceIn(0, activeFullText.length)
                            activeCurrentOffset = absOffset
                            updateProgressFraction(absOffset)
                        }
                    }

                    override fun onDone(utteranceId: String?) {
                        if (utteranceId == activeUtteranceId) {
                            _isSpeaking.value = false
                            _isPaused.value = false
                            _speakingLabel.value = ""
                            _progressFraction.value = 1f
                        }
                    }

                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) {
                        if (utteranceId == activeUtteranceId) {
                            _isSpeaking.value = false
                            _isPaused.value = false
                            _speakingLabel.value = ""
                        }
                    }
                })
                refreshVoices()
            }
            onReady(isTtsReady)
        }
    }

    fun release() {
        runCatching {
            tts?.stop()
            tts?.shutdown()
        }
        tts = null
        isTtsReady = false
    }
}
