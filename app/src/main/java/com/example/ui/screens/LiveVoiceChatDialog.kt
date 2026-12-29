package com.example.ui.screens

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.data.local.MessageEntity
import com.example.domain.DictationState
import com.example.ui.components.StatusPill
import com.example.ui.theme.*
import kotlin.math.PI
import kotlin.math.sin

@Composable
fun LiveVoiceChatDialog(
    dictationState: DictationState,
    isSpeaking: Boolean,
    isGenerating: Boolean,
    ttsProgress: Float,
    ttsRate: Float,
    latestAssistantMessage: MessageEntity?,
    activeModelLabel: String,
    onStartListening: () -> Unit,
    onStopListening: () -> Unit,
    onStopSpeaking: () -> Unit,
    onCycleRate: () -> Unit,
    onDismiss: () -> Unit
) {
    var handsFreeAutoLoop by remember { mutableStateOf(true) }
    var userLiveTranscript by remember { mutableStateOf("") }
    var lastAssistantSpokenId by remember { mutableStateOf<String?>(null) }

    // Track live user speech
    LaunchedEffect(dictationState) {
        when (dictationState) {
            is DictationState.Listening -> {
                if (dictationState.partialText.isNotBlank()) {
                    userLiveTranscript = dictationState.partialText
                }
            }
            is DictationState.Processing -> {
                // Keep the transcript while processing
            }
            is DictationState.Idle -> {
                // If not speaking and autoLoop enabled, we can wait for response
            }
            is DictationState.Error -> {
                // Keep error or transcript
            }
        }
    }

    // Hands-free auto-loop: When assistant finishes speaking and was generating, restart listening
    LaunchedEffect(isSpeaking, isGenerating, latestAssistantMessage?.id) {
        if (!isSpeaking && !isGenerating && handsFreeAutoLoop) {
            val msgId = latestAssistantMessage?.id
            if (msgId != null && msgId != lastAssistantSpokenId && dictationState is DictationState.Idle) {
                lastAssistantSpokenId = msgId
                userLiveTranscript = ""
                onStartListening()
            }
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .background(ArenaBackground),
            color = ArenaBackground
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 20.dp, vertical = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                // Header Bar
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Surface(
                            shape = CircleShape,
                            color = ArenaAccentContainer,
                            modifier = Modifier.size(36.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(Icons.Rounded.GraphicEq, contentDescription = null, tint = ArenaAccent, modifier = Modifier.size(20.dp))
                            }
                        }
                        Column {
                            Text("Live Voice Mode", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = ArenaTextPrimary)
                            Text(activeModelLabel, style = MaterialTheme.typography.labelSmall, color = ArenaAccent)
                        }
                    }

                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedButton(
                            onClick = onCycleRate,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                            modifier = Modifier.height(34.dp).testTag("live_voice_speed_btn")
                        ) {
                            Text("${String.format(java.util.Locale.US, "%.2f", ttsRate)}x", style = MaterialTheme.typography.labelSmall, color = ArenaTextPrimary)
                        }
                        IconButton(
                            onClick = onDismiss,
                            modifier = Modifier.testTag("live_voice_close_btn")
                        ) {
                            Icon(Icons.Outlined.Close, contentDescription = "Close Live Voice", tint = ArenaTextSecondary)
                        }
                    }
                }

                // Center Waveform & Transcript Area
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .padding(vertical = 16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    val statusText = when {
                        dictationState is DictationState.Listening -> "Listening to you…"
                        dictationState is DictationState.Processing -> "Transcribing speech…"
                        isGenerating -> "Thinking…"
                        isSpeaking -> "Speaking response…"
                        else -> "Tap microphone or speak"
                    }

                    val statusColor = when {
                        dictationState is DictationState.Listening -> ArenaAccent
                        isGenerating -> ArenaPurple
                        isSpeaking -> ArenaSuccess
                        else -> ArenaTextSecondary
                    }

                    val currentRmsDb = (dictationState as? DictationState.Listening)?.rmsDb ?: 0f

                    StatusPill(
                        label = statusText,
                        color = statusColor,
                        backgroundColor = statusColor.copy(alpha = 0.15f),
                        icon = when {
                            dictationState is DictationState.Listening -> Icons.Rounded.Mic
                            isGenerating -> Icons.Rounded.AutoAwesome
                            isSpeaking -> Icons.AutoMirrored.Outlined.VolumeUp
                            else -> Icons.Outlined.Pause
                        }
                    )

                    Spacer(modifier = Modifier.height(24.dp))

                    // Real-Time Audio Waveform Visualizer Canvas
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(200.dp)
                            .clip(RoundedCornerShape(20.dp))
                            .background(
                                Brush.verticalGradient(
                                    colors = listOf(
                                        ArenaPrimarySurface,
                                        ArenaSecondarySurface.copy(alpha = 0.7f)
                                    )
                                )
                            )
                            .border(1.dp, ArenaBorder.copy(alpha = 0.6f), RoundedCornerShape(20.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        RealTimeAudioWaveformCanvas(
                            isListening = dictationState is DictationState.Listening,
                            isSpeaking = isSpeaking,
                            isThinking = isGenerating,
                            rmsDb = currentRmsDb,
                            ttsProgress = ttsProgress,
                            modifier = Modifier.fillMaxSize().padding(horizontal = 8.dp)
                        )
                    }

                    Spacer(modifier = Modifier.height(20.dp))

                    // Live Speech Transcript Box
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = ArenaPrimarySurface,
                        border = androidx.compose.foundation.BorderStroke(1.dp, ArenaBorder),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 90.dp, max = 160.dp)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp)
                                .verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            if (isSpeaking && latestAssistantMessage != null) {
                                Text("AI Assistant:", style = MaterialTheme.typography.labelSmall, color = ArenaSuccess)
                                Text(
                                    latestAssistantMessage.content,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = ArenaTextPrimary
                                )
                            } else if (userLiveTranscript.isNotBlank()) {
                                Text("You:", style = MaterialTheme.typography.labelSmall, color = ArenaAccent)
                                Text(
                                    userLiveTranscript,
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = ArenaTextPrimary
                                )
                            } else {
                                Text(
                                    if (dictationState is DictationState.Listening) "Listening… say anything to chat hands-free."
                                    else "Ready. Start speaking or tap the microphone below.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = ArenaTextTertiary,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.fillMaxWidth().padding(top = 16.dp)
                                )
                            }
                        }
                    }
                }

                // Bottom Interactive Controls
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Switch(
                                checked = handsFreeAutoLoop,
                                onCheckedChange = { handsFreeAutoLoop = it },
                                modifier = Modifier.testTag("live_voice_autoloop_switch")
                            )
                            Text(
                                "Hands-Free Auto Loop",
                                style = MaterialTheme.typography.labelMedium,
                                color = ArenaTextSecondary
                            )
                        }

                        if (isSpeaking) {
                            OutlinedButton(
                                onClick = onStopSpeaking,
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = ArenaWarning),
                                modifier = Modifier.testTag("live_voice_interrupt_btn")
                            ) {
                                Icon(Icons.Outlined.Stop, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Interrupt")
                            }
                        }
                    }

                    // Large Mic Button with Pulsing Halo
                    val isListening = dictationState is DictationState.Listening
                    val infiniteTransition = rememberInfiniteTransition(label = "mic_halo")
                    val haloScale by infiniteTransition.animateFloat(
                        initialValue = 1f,
                        targetValue = if (isListening) 1.25f else 1f,
                        animationSpec = infiniteRepeatable(
                            animation = tween(800, easing = FastOutSlowInEasing),
                            repeatMode = RepeatMode.Reverse
                        ),
                        label = "halo_scale"
                    )

                    Box(contentAlignment = Alignment.Center) {
                        if (isListening) {
                            Box(
                                modifier = Modifier
                                    .size((76 * haloScale).dp)
                                    .clip(CircleShape)
                                    .background(ArenaAccent.copy(alpha = 0.2f))
                            )
                        }

                        FloatingActionButton(
                            onClick = {
                                if (isListening) {
                                    onStopListening()
                                } else {
                                    if (isSpeaking) onStopSpeaking()
                                    onStartListening()
                                }
                            },
                            containerColor = if (isListening) ArenaAccent else ArenaSecondarySurface,
                            contentColor = if (isListening) ArenaOnAccent else ArenaTextPrimary,
                            shape = CircleShape,
                            modifier = Modifier.size(72.dp).testTag("live_voice_mic_fab")
                        ) {
                            Icon(
                                if (isListening) Icons.Rounded.Mic else Icons.Rounded.MicNone,
                                contentDescription = if (isListening) "Stop listening" else "Start listening",
                                modifier = Modifier.size(34.dp)
                            )
                        }
                    }

                    Text(
                        text = if (isListening) "Tap to send speech" else "Tap to speak",
                        style = MaterialTheme.typography.labelSmall,
                        color = ArenaTextSecondary
                    )
                }
            }
        }
    }
}

@Composable
fun RealTimeAudioWaveformCanvas(
    isListening: Boolean,
    isSpeaking: Boolean,
    isThinking: Boolean,
    rmsDb: Float,
    ttsProgress: Float,
    modifier: Modifier = Modifier
) {
    val infiniteTransition = rememberInfiniteTransition(label = "waveform_anim")
    val phase by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 2f * PI.toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "wave_phase"
    )

    Canvas(modifier = modifier) {
        val width = size.width
        val height = size.height
        val midY = height / 2f

        if (width <= 0f || height <= 0f) return@Canvas

        // Determine dynamic amplitude based on state
        val baseAmp = when {
            isListening -> (rmsDb.coerceIn(0f, 12f) / 12f) * (height * 0.42f) + 12f
            isSpeaking -> (height * 0.28f) * (0.6f + 0.4f * sin(ttsProgress * 20f))
            isThinking -> height * 0.15f
            else -> 6f
        }

        // Layer 1: Background accent wave
        val path1 = Path()
        path1.moveTo(0f, midY)
        val steps = 60
        for (i in 0..steps) {
            val x = (i.toFloat() / steps) * width
            val normalizedX = (i.toFloat() / steps)
            val envelope = sin(normalizedX * PI.toFloat()) // Window function to taper edges
            val y = midY + sin(normalizedX * 4f * PI.toFloat() + phase) * baseAmp * envelope
            path1.lineTo(x, y)
        }
        drawPath(
            path = path1,
            color = ArenaAccent.copy(alpha = if (isListening) 0.85f else 0.4f),
            style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round)
        )

        // Layer 2: Harmonic purple wave (offset phase & higher frequency)
        val path2 = Path()
        path2.moveTo(0f, midY)
        for (i in 0..steps) {
            val x = (i.toFloat() / steps) * width
            val normalizedX = (i.toFloat() / steps)
            val envelope = sin(normalizedX * PI.toFloat())
            val y = midY + sin(normalizedX * 6f * PI.toFloat() - phase * 1.3f) * (baseAmp * 0.75f) * envelope
            path2.lineTo(x, y)
        }
        drawPath(
            path = path2,
            color = ArenaPurple.copy(alpha = if (isSpeaking || isThinking) 0.85f else 0.45f),
            style = Stroke(width = 2.5f.dp.toPx(), cap = StrokeCap.Round)
        )

        // Layer 3: Secondary cyan harmonic wave
        val path3 = Path()
        path3.moveTo(0f, midY)
        for (i in 0..steps) {
            val x = (i.toFloat() / steps) * width
            val normalizedX = (i.toFloat() / steps)
            val envelope = sin(normalizedX * PI.toFloat())
            val y = midY + sin(normalizedX * 8f * PI.toFloat() + phase * 0.7f) * (baseAmp * 0.5f) * envelope
            path3.lineTo(x, y)
        }
        drawPath(
            path = path3,
            color = ArenaInfo.copy(alpha = 0.55f),
            style = Stroke(width = 1.5f.dp.toPx(), cap = StrokeCap.Round)
        )

        // Center glow points for active listening or speaking
        if (isListening || isSpeaking || isThinking) {
            drawCircle(
                color = if (isListening) ArenaAccent else ArenaPurple,
                radius = 5.dp.toPx(),
                center = Offset(width / 2f, midY)
            )
        }
    }
}
