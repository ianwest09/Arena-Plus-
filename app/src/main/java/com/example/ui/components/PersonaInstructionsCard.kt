package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.domain.SystemPersonaPreset
import com.example.domain.SystemPersonaPresets
import com.example.ui.screens.parseSafeColor
import com.example.ui.theme.*

@Composable
fun PersonaInstructionsCard(
    enabled: Boolean,
    activePresetId: String,
    customInstructions: String,
    customPresets: List<SystemPersonaPreset>,
    onToggleEnabled: (Boolean) -> Unit,
    onSelectPreset: (presetId: String, applyText: Boolean) -> Unit,
    onSaveInstructions: (presetId: String, instructions: String) -> Unit,
    onCreateCustomPreset: (name: String, instruction: String, shortTag: String) -> Unit,
    onDeleteCustomPreset: (presetId: String) -> Unit,
    modifier: Modifier = Modifier
) {
    val haptics = LocalHapticFeedback.current
    val allPresets = remember(customPresets) { SystemPersonaPresets.allPresets(customPresets) }
    val activePreset = remember(activePresetId, allPresets) {
        allPresets.firstOrNull { it.id == activePresetId } ?: allPresets.first()
    }

    var draftText by remember(customInstructions) { mutableStateOf(customInstructions) }
    var showCreatePresetDialog by remember { mutableStateOf(false) }

    val effectivePair = remember(enabled, activePresetId, draftText, customPresets) {
        SystemPersonaPresets.resolveEffectiveInstructions(
            enabled = enabled,
            activePresetId = activePresetId,
            customInstructions = draftText,
            customPresets = customPresets
        )
    }
    val hasUnsavedChanges = draftText.trim() != customInstructions.trim()
    val estTokens = (effectivePair.second.length / 4).coerceAtLeast(if (effectivePair.second.isBlank()) 0 else 1)

    ArenaCard(
        borderColor = if (enabled && effectivePair.second.isNotBlank()) ArenaPurple.copy(alpha = 0.5f) else ArenaBorder,
        modifier = modifier.testTag("persona_instructions_card")
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                Text(
                    "Global System Instructions & Personas",
                    style = MaterialTheme.typography.titleMedium,
                    color = ArenaTextPrimary
                )
                Text(
                    "Applied automatically across Gemini, OpenAI, Anthropic, LAN & Arena",
                    style = MaterialTheme.typography.bodySmall,
                    color = ArenaTextSecondary
                )
            }
            Switch(
                checked = enabled,
                onCheckedChange = {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onToggleEnabled(it)
                },
                modifier = Modifier.testTag("global_instructions_toggle")
            )
        }

        AnimatedVisibility(visible = enabled) {
            Column(
                modifier = Modifier.padding(top = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Status summary strip
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    StatusPill(
                        label = if (effectivePair.second.isBlank()) "Default Neutral" else "Persona: ${activePreset.name}",
                        color = if (effectivePair.second.isBlank()) ArenaTextSecondary else parseSafeColor(activePreset.accentHex),
                        backgroundColor = if (effectivePair.second.isBlank()) ArenaSecondarySurface else parseSafeColor(activePreset.accentHex).copy(alpha = 0.16f)
                    )
                    Text(
                        text = if (estTokens > 0) "~$estTokens ctx tok" else "0 extra tok",
                        style = MaterialTheme.typography.labelSmall,
                        color = ArenaTextTertiary
                    )
                }

                // Preset horizontal strip
                Text("PERSONA PRESETS", style = MaterialTheme.typography.labelSmall, color = ArenaTextTertiary)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    allPresets.forEach { preset ->
                        val selected = preset.id == activePresetId
                        val accent = parseSafeColor(preset.accentHex)
                        val scale by animateFloatAsState(
                            targetValue = if (selected) 1.03f else 0.98f,
                            animationSpec = spring(
                                dampingRatio = Spring.DampingRatioMediumBouncy,
                                stiffness = Spring.StiffnessMedium
                            ),
                            label = "persona_chip_scale"
                        )
                        Surface(
                            onClick = {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onSelectPreset(preset.id, false)
                            },
                            shape = RoundedCornerShape(10.dp),
                            color = if (selected) accent.copy(alpha = 0.16f) else ArenaSecondarySurface,
                            border = BorderStroke(if (selected) 1.5.dp else 1.dp, if (selected) accent else ArenaBorder),
                            modifier = Modifier
                                .widthIn(min = 122.dp, max = 160.dp)
                                .heightIn(min = 64.dp)
                                .graphicsLayer { scaleX = scale; scaleY = scale }
                                .testTag("persona_preset_${preset.id}")
                        ) {
                            Column(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(8.dp)
                                            .clip(CircleShape)
                                            .background(accent)
                                    )
                                    Text(
                                        text = preset.name,
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                        color = if (selected) ArenaTextPrimary else ArenaTextSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Text(
                                    text = preset.shortTag,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (selected) accent else ArenaTextTertiary,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }

                // Active preset description + optional delete for custom presets
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = activePreset.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = ArenaTextSecondary,
                        modifier = Modifier.weight(1f)
                    )
                    if (activePreset.isCustom) {
                        IconButton(
                            onClick = {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onDeleteCustomPreset(activePreset.id)
                            },
                            modifier = Modifier.testTag("persona_delete_custom_btn")
                        ) {
                            Icon(
                                Icons.Rounded.DeleteOutline,
                                contentDescription = "Delete custom preset",
                                tint = ArenaError,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }

                if (activePreset.instruction.isNotBlank()) {
                    Surface(
                        color = ArenaBackground,
                        shape = RoundedCornerShape(8.dp),
                        border = BorderStroke(1.dp, ArenaBorder.copy(alpha = 0.7f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("PRESET DIRECTIVE", style = MaterialTheme.typography.labelSmall, color = ArenaTextTertiary)
                            Text(
                                text = activePreset.instruction,
                                style = MaterialTheme.typography.bodySmall,
                                color = ArenaTextSecondary
                            )
                        }
                    }
                }

                // Custom Global Instructions Editor
                OutlinedTextField(
                    value = draftText,
                    onValueChange = { if (it.length <= 4000) draftText = it },
                    label = { Text("Custom Global Instructions (optional)") },
                    placeholder = { Text("E.g., Always use metric units, prefer Kotlin examples, keep answers under 6 bullets…") },
                    minLines = 3,
                    maxLines = 6,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth().testTag("global_instructions_input")
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "${draftText.length}/4000 chars${if (hasUnsavedChanges) " • Unsaved" else ""}",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (hasUnsavedChanges) ArenaWarning else ArenaTextTertiary
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        TextButton(
                            onClick = { showCreatePresetDialog = true },
                            enabled = draftText.isNotBlank(),
                            modifier = Modifier.testTag("persona_save_as_preset_btn")
                        ) {
                            Icon(Icons.Outlined.BookmarkAdd, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Save Preset", color = ArenaInfo)
                        }
                        if (draftText.isNotBlank()) {
                            TextButton(
                                onClick = {
                                    draftText = ""
                                    onSaveInstructions(activePresetId, "")
                                }
                            ) {
                                Text("Clear", color = ArenaTextSecondary)
                            }
                        }
                    }
                }

                Button(
                    onClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        onSaveInstructions(activePresetId, draftText.trim())
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = ArenaAccent,
                        contentColor = ArenaOnAccent
                    ),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("global_instructions_save_btn")
                ) {
                    Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(if (hasUnsavedChanges) "Save Global Instructions" else "Global Instructions Saved")
                }
            }
        }
    }

    if (showCreatePresetDialog) {
        var presetName by remember { mutableStateOf("") }
        var presetTag by remember { mutableStateOf("Custom") }
        AlertDialog(
            onDismissRequest = { showCreatePresetDialog = false },
            containerColor = ArenaPrimarySurface,
            title = { Text("Save as Persona Preset", color = ArenaTextPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "Saves your current custom instruction text as a reusable persona preset.",
                        style = MaterialTheme.typography.bodySmall,
                        color = ArenaTextSecondary
                    )
                    OutlinedTextField(
                        value = presetName,
                        onValueChange = { presetName = it.take(36) },
                        label = { Text("Preset name") },
                        placeholder = { Text("e.g., Strict Reviewer") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("persona_new_name_input")
                    )
                    OutlinedTextField(
                        value = presetTag,
                        onValueChange = { presetTag = it.take(16) },
                        label = { Text("Short tag") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (presetName.isNotBlank() && draftText.isNotBlank()) {
                            onCreateCustomPreset(presetName.trim(), draftText.trim(), presetTag.trim())
                            showCreatePresetDialog = false
                        }
                    },
                    enabled = presetName.isNotBlank() && draftText.isNotBlank(),
                    colors = ButtonDefaults.buttonColors(containerColor = ArenaAccent, contentColor = ArenaOnAccent),
                    modifier = Modifier.testTag("persona_new_save_btn")
                ) {
                    Text("Save")
                }
            },
            dismissButton = {
                TextButton(onClick = { showCreatePresetDialog = false }) { Text("Cancel") }
            }
        )
    }
}
