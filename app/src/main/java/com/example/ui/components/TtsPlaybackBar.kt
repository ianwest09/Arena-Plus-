package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.domain.TtsVoiceOption
import com.example.ui.theme.*
import java.util.Locale

private val SPEED_PRESETS = listOf(0.75f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f)

@Composable
fun TtsPlaybackBar(
    label: String,
    isPaused: Boolean,
    progress: Float,
    rate: Float,
    voiceName: String,
    onTogglePlayPause: () -> Unit,
    onRewind: () -> Unit,
    onForward: () -> Unit,
    onStop: () -> Unit,
    onCycleRate: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        color = ArenaElevatedSurface,
        border = BorderStroke(1.dp, ArenaAccent.copy(alpha = 0.5f)),
        shape = RoundedCornerShape(14.dp),
        tonalElevation = 4.dp,
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .testTag("tts_playback_bar")
    ) {
        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        if (isPaused) Icons.Rounded.PauseCircle else Icons.Rounded.GraphicEq,
                        contentDescription = if (isPaused) "Audio paused" else "Reading aloud",
                        tint = if (isPaused) ArenaWarning else ArenaAccent,
                        modifier = Modifier.size(20.dp)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = label.ifBlank { "AI Response" },
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = ArenaTextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = buildString {
                                append(if (isPaused) "Paused" else "Speaking")
                                append(" • ${String.format(Locale.US, "%.2f", rate)}x")
                                if (voiceName.isNotBlank()) {
                                    append(" • ${voiceName.substringAfterLast('-').substringAfterLast('#')}")
                                }
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = ArenaTextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                TextButton(
                    onClick = onCycleRate,
                    modifier = Modifier.heightIn(min = 48.dp).testTag("tts_speed_cycle_btn")
                ) {
                    Text(
                        "${String.format(Locale.US, "%.2f", rate)}x",
                        style = MaterialTheme.typography.labelMedium,
                        color = ArenaAccent,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                IconButton(
                    onClick = onOpenSettings,
                    modifier = Modifier.testTag("tts_voice_settings_btn")
                ) {
                    Icon(Icons.Rounded.RecordVoiceOver, contentDescription = "Voice & speed settings", tint = ArenaInfo, modifier = Modifier.size(20.dp))
                }
            }
            LinearProgressIndicator(
                progress = { progress.coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                color = ArenaAccent,
                trackColor = ArenaSecondarySurface
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onRewind, modifier = Modifier.testTag("tts_rewind_btn")) {
                    Icon(Icons.Rounded.Replay10, contentDescription = "Rewind", tint = ArenaTextPrimary)
                }
                FilledTonalIconButton(
                    onClick = onTogglePlayPause,
                    colors = IconButtonDefaults.filledTonalIconButtonColors(
                        containerColor = ArenaAccent,
                        contentColor = ArenaOnAccent
                    ),
                    modifier = Modifier.testTag("tts_play_pause_btn")
                ) {
                    Icon(
                        if (isPaused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                        contentDescription = if (isPaused) "Resume playback" else "Pause playback"
                    )
                }
                IconButton(onClick = onForward, modifier = Modifier.testTag("tts_forward_btn")) {
                    Icon(Icons.Rounded.Forward10, contentDescription = "Forward", tint = ArenaTextPrimary)
                }
                IconButton(onClick = onStop, modifier = Modifier.testTag("tts_stop_btn")) {
                    Icon(Icons.Rounded.Stop, contentDescription = "Stop playback", tint = ArenaError)
                }
            }
        }
    }
}

@Composable
fun TtsVoiceAndSpeedDialog(
    currentRate: Float,
    selectedVoiceName: String,
    availableVoices: List<TtsVoiceOption>,
    onRateChange: (Float) -> Unit,
    onSelectVoice: (String) -> Unit,
    onPreview: (String, Float) -> Unit,
    onRefreshVoices: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ArenaPrimarySurface,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("TTS Voice & Playback Speed", color = ArenaTextPrimary, style = MaterialTheme.typography.titleMedium)
                IconButton(onClick = onRefreshVoices) {
                    Icon(Icons.Rounded.Refresh, contentDescription = "Refresh voices", tint = ArenaInfo, modifier = Modifier.size(20.dp))
                }
            }
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth().heightIn(max = 420.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Speech Rate", style = MaterialTheme.typography.labelMedium, color = ArenaTextPrimary)
                    StatusPill("${String.format(Locale.US, "%.2f", currentRate)}x", ArenaAccent, ArenaAccentContainer)
                }
                Slider(
                    value = currentRate.coerceIn(0.5f, 2.5f),
                    onValueChange = onRateChange,
                    valueRange = 0.5f..2.5f,
                    modifier = Modifier.testTag("tts_rate_slider")
                )
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    SPEED_PRESETS.forEach { preset ->
                        FilterChip(
                            selected = kotlin.math.abs(currentRate - preset) < 0.04f,
                            onClick = { onRateChange(preset) },
                            label = { Text("${preset}x") }
                        )
                    }
                }
                HorizontalDivider(color = ArenaBorder.copy(alpha = 0.6f))
                Text(
                    "Installed Device Voices (${availableVoices.size})",
                    style = MaterialTheme.typography.labelMedium,
                    color = ArenaTextPrimary
                )
                LazyColumn(
                    modifier = Modifier.weight(1f, fill = false).fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    item {
                        Surface(
                            onClick = { onSelectVoice("") },
                            shape = RoundedCornerShape(8.dp),
                            color = if (selectedVoiceName.isBlank()) ArenaAccentContainer else ArenaSecondarySurface,
                            border = BorderStroke(1.dp, if (selectedVoiceName.isBlank()) ArenaAccent else ArenaBorder),
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text("System Default Voice", style = MaterialTheme.typography.bodySmall, color = ArenaTextPrimary)
                                if (selectedVoiceName.isBlank()) {
                                    Icon(Icons.Rounded.Check, contentDescription = "Selected", tint = ArenaAccent, modifier = Modifier.size(16.dp))
                                }
                            }
                        }
                    }
                    if (availableVoices.isEmpty()) {
                        item {
                            Text(
                                "No extra voices detected yet. Tap refresh after TTS initializes, or use system Speech settings.",
                                style = MaterialTheme.typography.bodySmall,
                                color = ArenaTextSecondary,
                                modifier = Modifier.padding(vertical = 8.dp)
                            )
                        }
                    } else {
                        items(availableVoices, key = { it.name }) { voice ->
                            val isSelected = selectedVoiceName == voice.name
                            Surface(
                                onClick = { onSelectVoice(voice.name) },
                                shape = RoundedCornerShape(8.dp),
                                color = if (isSelected) ArenaAccentContainer else ArenaSecondarySurface,
                                border = BorderStroke(1.dp, if (isSelected) ArenaAccent else ArenaBorder),
                                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            voice.displayLabel,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = ArenaTextPrimary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            voice.name,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = ArenaTextTertiary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    if (isSelected) {
                                        Icon(Icons.Rounded.Check, contentDescription = "Selected", tint = ArenaAccent, modifier = Modifier.size(16.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onPreview(selectedVoiceName, currentRate) },
                colors = ButtonDefaults.buttonColors(containerColor = ArenaAccent, contentColor = ArenaOnAccent),
                modifier = Modifier.testTag("tts_preview_voice_btn")
            ) {
                Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text("Preview")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Done") }
        }
    )
}
