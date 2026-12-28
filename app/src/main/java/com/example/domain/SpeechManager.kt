package com.example.domain

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale
import java.util.UUID

/**
 * Integrates:
 * 1. Android TextToSpeech (built-in offline read-aloud fallback)
 * 2. Speechify Android app via ACTION_SEND intent (com.cliffweitzman.speechify2)
 *    with automatic Android Sharesheet fallback
 */
class SpeechManager(private val context: Context) {

    private var tts: TextToSpeech? = null
    private var isTtsReady = false

    private val _isSpeaking = MutableStateFlow(false)
    val isSpeaking: StateFlow<Boolean> = _isSpeaking.asStateFlow()

    private val _speakingLabel = MutableStateFlow("")
    val speakingLabel: StateFlow<String> = _speakingLabel.asStateFlow()

    fun isSpeechifyInstalled(): Boolean {
        return try {
            context.packageManager.getPackageInfo("com.cliffweitzman.speechify2", PackageManager.PackageInfoFlags.of(0))
            true
        } catch (_: Exception) {
            false
        }
    }

    fun speak(text: String, rate: Float = 1.0f, label: String = "Response") {
        val clean = text.trim()
        if (clean.isBlank()) return
        ensureTtsInitialized { ready ->
            if (!ready) return@ensureTtsInitialized
            tts?.setSpeechRate(rate.coerceIn(0.6f, 2.0f))
            _isSpeaking.value = true
            _speakingLabel.value = label
            tts?.speak(clean.take(4000), TextToSpeech.QUEUE_FLUSH, null, UUID.randomUUID().toString())
        }
    }

    fun stop() {
        tts?.stop()
        _isSpeaking.value = false
        _speakingLabel.value = ""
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
                        _isSpeaking.value = true
                    }
                    override fun onDone(utteranceId: String?) {
                        _isSpeaking.value = false
                        _speakingLabel.value = ""
                    }
                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) {
                        _isSpeaking.value = false
                        _speakingLabel.value = ""
                    }
                })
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
