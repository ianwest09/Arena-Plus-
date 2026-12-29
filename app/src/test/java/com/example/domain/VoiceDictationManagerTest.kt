package com.example.domain

import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.ResolveInfo
import android.content.pm.ServiceInfo
import android.provider.Settings
import android.speech.RecognitionService
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class VoiceDictationManagerTest {

    @Test
    fun `discovers and prioritizes installed Whisper RecognitionService over system default`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val shadowPm = shadowOf(context.packageManager)

        Settings.Secure.putString(
            context.contentResolver,
            "voice_recognition_service",
            "com.google.android.tts/com.google.android.apps.speech.tts.googletts.service.GoogleTTSRecognitionService"
        )

        val googleService = ResolveInfo().apply {
            serviceInfo = ServiceInfo().apply {
                packageName = "com.google.android.tts"
                name = "com.google.android.apps.speech.tts.googletts.service.GoogleTTSRecognitionService"
                applicationInfo = ApplicationInfo().apply {
                    packageName = "com.google.android.tts"
                    nonLocalizedLabel = "Google Speech"
                }
            }
            nonLocalizedLabel = "Google Speech"
        }
        val whisperService = ResolveInfo().apply {
            serviceInfo = ServiceInfo().apply {
                packageName = "org.woheller69.whisper"
                name = "org.woheller69.whisper.WhisperRecognitionService"
                applicationInfo = ApplicationInfo().apply {
                    packageName = "org.woheller69.whisper"
                    nonLocalizedLabel = "Whisper"
                }
            }
            nonLocalizedLabel = "Whisper"
        }
        val whisperActivity = ResolveInfo().apply {
            activityInfo = ActivityInfo().apply {
                packageName = "com.example.whisperapp"
                name = "com.example.whisperapp.RecognizeActivity"
                applicationInfo = ApplicationInfo().apply {
                    packageName = "com.example.whisperapp"
                    nonLocalizedLabel = "Whisper Dictate"
                }
            }
            nonLocalizedLabel = "Whisper Dictate"
        }

        shadowPm.addResolveInfoForIntent(Intent(RecognitionService.SERVICE_INTERFACE), googleService)
        shadowPm.addResolveInfoForIntent(Intent(RecognitionService.SERVICE_INTERFACE), whisperService)
        shadowPm.addResolveInfoForIntent(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH), whisperActivity)

        val manager = VoiceDictationManager(context)
        val engines = manager.discoverEngines()

        assertTrue("Expected Whisper service & activity and Google service", engines.size >= 3)
        val first = engines.first()
        assertTrue(first.isWhisper)
        assertEquals(SpeechEngineKind.RECOGNITION_SERVICE, first.kind)
        assertEquals("org.woheller69.whisper", first.packageName)

        // Respect explicit user override when set
        val explicitGoogle = VoiceDictationManager.resolvePreferredEngine(
            engines,
            "svc:com.google.android.tts/com.google.android.apps.speech.tts.googletts.service.GoogleTTSRecognitionService"
        )
        assertNotNull(explicitGoogle)
        assertEquals("com.google.android.tts", explicitGoogle!!.packageName)
    }

    @Test
    fun `isWhisperMatch recognizes Whisper and FUTO Voice Input packages`() {
        assertTrue(VoiceDictationManager.isWhisperMatch("org.woheller69.whisper", "Svc", "Voice"))
        assertTrue(VoiceDictationManager.isWhisperMatch("org.futo.voiceinput", "Main", "Voice Input"))
        assertTrue(VoiceDictationManager.isWhisperMatch("com.custom.app", "Recognizer", "Whisper Input"))
        assertFalse(VoiceDictationManager.isWhisperMatch("com.google.android.tts", "GoogleTTS", "Speech Services"))
    }

    @Test
    fun `mergeDictatedText preserves existing composer draft cleanly`() {
        assertEquals("Hello world", VoiceDictationManager.mergeDictatedText("", "Hello world"))
        assertEquals("Draft: Hello world", VoiceDictationManager.mergeDictatedText("Draft:", "  Hello world  "))
        assertEquals("Keep draft", VoiceDictationManager.mergeDictatedText("Keep draft", "   "))
    }

    @Test
    fun `buildRecognitionIntent sets partial results and offline flag`() {
        val intent = VoiceDictationManager.buildRecognitionIntent(preferOffline = true, languageTag = "en-US")
        assertEquals(RecognizerIntent.ACTION_RECOGNIZE_SPEECH, intent.action)
        assertEquals(RecognizerIntent.LANGUAGE_MODEL_FREE_FORM, intent.getStringExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL))
        assertTrue(intent.getBooleanExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false))
        assertTrue(intent.getBooleanExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, false))
        assertEquals("en-US", intent.getStringExtra(RecognizerIntent.EXTRA_LANGUAGE))
    }

    @Test
    fun `mapSpeechError marks unavailable inline binding as fallback-eligible`() {
        val (clientMsg, clientFallback) = VoiceDictationManager.mapSpeechError(SpeechRecognizer.ERROR_CLIENT)
        assertTrue(clientMsg.contains("inline", ignoreCase = true))
        assertTrue(clientFallback)

        val (_, permFallback) = VoiceDictationManager.mapSpeechError(SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS)
        assertFalse(permFallback)
    }
}
