package com.example.ui.screens

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Label
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Check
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.data.local.ConversationEntity
import com.example.domain.ConversationTaxonomy
import com.example.ui.theme.*

fun parseSafeColor(hex: String, fallback: Color = ArenaAccent): Color {
    if (hex.isBlank()) return fallback
    return runCatching { Color(android.graphics.Color.parseColor(hex.trim())) }.getOrDefault(fallback)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ConversationLabelDialog(
    conversation: ConversationEntity,
    existingTags: List<String>,
    existingCategories: List<String>,
    onSave: (categoryLabel: String, colorLabelHex: String, tagsCsv: String) -> Unit,
    onDismiss: () -> Unit
) {
    val haptics = LocalHapticFeedback.current
    var categoryInput by remember(conversation.id) { mutableStateOf(conversation.categoryLabel) }
    var selectedColorHex by remember(conversation.id) { mutableStateOf(conversation.colorLabelHex) }
    var tagsCsv by remember(conversation.id) { mutableStateOf(conversation.tagsCsv) }
    var newTagInput by remember { mutableStateOf("") }

    val activeTags = remember(tagsCsv) { ConversationTaxonomy.parseTags(tagsCsv) }
    val suggestedCategories = remember(existingCategories) {
        (ConversationTaxonomy.presetCategories + existingCategories)
            .distinctBy { it.lowercase() }
    }
    val suggestedTags = remember(existingTags, activeTags) {
        existingTags.filter { tag -> activeTags.none { it.equals(tag, ignoreCase = true) } }
    }
    val previewColor = parseSafeColor(selectedColorHex, ArenaTextTertiary)

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            color = ArenaPrimarySurface,
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(1.dp, ArenaBorder),
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .widthIn(max = 500.dp)
                .heightIn(max = 680.dp)
                .testTag("conversation_label_dialog")
        ) {
            Column(
                modifier = Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Organize Chat Session", style = MaterialTheme.typography.titleLarge, color = ArenaTextPrimary)
                        Text(
                            conversation.title,
                            style = MaterialTheme.typography.bodySmall,
                            color = ArenaTextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Icon(Icons.Outlined.Label, contentDescription = null, tint = previewColor)
                }

                // Live preview strip
                Surface(
                    color = ArenaSecondarySurface,
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, if (selectedColorHex.isNotBlank()) previewColor.copy(alpha = 0.55f) else ArenaBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp).height(IntrinsicSize.Min),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .width(4.dp)
                                .fillMaxHeight()
                                .clip(RoundedCornerShape(2.dp))
                                .background(if (selectedColorHex.isNotBlank()) previewColor else ArenaBorder)
                        )
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = conversation.title,
                                style = MaterialTheme.typography.titleSmall,
                                color = ArenaTextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.horizontalScroll(rememberScrollState())
                            ) {
                                if (categoryInput.isNotBlank()) {
                                    Text(
                                        text = categoryInput.trim(),
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (selectedColorHex.isNotBlank()) previewColor else ArenaAccent,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(4.dp))
                                            .background(
                                                (if (selectedColorHex.isNotBlank()) previewColor else ArenaAccent)
                                                    .copy(alpha = 0.16f)
                                            )
                                            .padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                }
                                activeTags.take(4).forEach { tag ->
                                    Text(
                                        text = "#$tag",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = ArenaTextSecondary
                                    )
                                }
                                if (categoryInput.isBlank() && activeTags.isEmpty()) {
                                    Text("No category or tags yet", style = MaterialTheme.typography.labelSmall, color = ArenaTextTertiary)
                                }
                            }
                        }
                    }
                }

                Column(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // Color Label Swatches
                    Text("COLOR LABEL", style = MaterialTheme.typography.labelSmall, color = ArenaTextTertiary)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        ConversationTaxonomy.colorLabels.forEach { swatch ->
                            val isSelected = selectedColorHex.equals(swatch.hex, ignoreCase = true)
                            val scale by animateFloatAsState(
                                targetValue = if (isSelected) 1.12f else 1.0f,
                                animationSpec = spring(
                                    dampingRatio = Spring.DampingRatioMediumBouncy,
                                    stiffness = Spring.StiffnessMedium
                                ),
                                label = "swatch_scale"
                            )
                            val swatchColor = if (swatch.hex.isBlank()) ArenaSecondarySurface else parseSafeColor(swatch.hex)
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .size(48.dp)
                                    .clip(CircleShape)
                                    .clickable {
                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        selectedColorHex = swatch.hex
                                    }
                                    .semantics { contentDescription = "Color label ${swatch.name}" }
                                    .testTag("label_color_${swatch.id}")
                            ) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .size(32.dp)
                                        .graphicsLayer { scaleX = scale; scaleY = scale }
                                        .clip(CircleShape)
                                        .background(swatchColor)
                                        .border(
                                            width = if (isSelected) 2.5.dp else 1.dp,
                                            color = if (isSelected) ArenaTextPrimary else ArenaBorder,
                                            shape = CircleShape
                                        )
                                ) {
                                    if (swatch.hex.isBlank()) {
                                        Icon(
                                            Icons.Rounded.Block,
                                            contentDescription = null,
                                            tint = ArenaTextSecondary,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    } else if (isSelected) {
                                        Icon(
                                            Icons.Rounded.Check,
                                            contentDescription = null,
                                            tint = ArenaBackground,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Category
                    Text("CATEGORY", style = MaterialTheme.typography.labelSmall, color = ArenaTextTertiary)
                    OutlinedTextField(
                        value = categoryInput,
                        onValueChange = { categoryInput = it.take(28) },
                        placeholder = { Text("Type or pick a category (e.g., Work)") },
                        trailingIcon = {
                            if (categoryInput.isNotEmpty()) {
                                IconButton(onClick = { categoryInput = "" }) {
                                    Icon(Icons.Outlined.Close, contentDescription = "Clear category")
                                }
                            }
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth().testTag("label_category_input")
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        suggestedCategories.forEach { cat ->
                            val selected = categoryInput.equals(cat, ignoreCase = true)
                            FilterChip(
                                selected = selected,
                                onClick = {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    categoryInput = if (selected) "" else cat
                                },
                                label = { Text(cat) }
                            )
                        }
                    }

                    // Custom Tags
                    Text("CUSTOM TAGS", style = MaterialTheme.typography.labelSmall, color = ArenaTextTertiary)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = newTagInput,
                            onValueChange = { newTagInput = it },
                            placeholder = { Text("Add tag…") },
                            singleLine = true,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.weight(1f).testTag("label_tag_input")
                        )
                        FilledTonalIconButton(
                            onClick = {
                                if (newTagInput.isNotBlank()) {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    tagsCsv = ConversationTaxonomy.addTag(tagsCsv, newTagInput)
                                    newTagInput = ""
                                }
                            },
                            enabled = newTagInput.isNotBlank(),
                            modifier = Modifier.testTag("label_add_tag_btn")
                        ) {
                            Icon(Icons.Outlined.Add, contentDescription = "Add tag")
                        }
                    }

                    if (activeTags.isNotEmpty()) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            activeTags.forEach { tag ->
                                InputChip(
                                    selected = true,
                                    onClick = { tagsCsv = ConversationTaxonomy.removeTag(tagsCsv, tag) },
                                    label = { Text("#$tag") },
                                    trailingIcon = {
                                        Icon(Icons.Outlined.Close, contentDescription = "Remove $tag", modifier = Modifier.size(14.dp))
                                    }
                                )
                            }
                        }
                    }

                    if (suggestedTags.isNotEmpty()) {
                        Text("REUSE EXISTING TAGS", style = MaterialTheme.typography.labelSmall, color = ArenaTextTertiary)
                        Row(
                            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            suggestedTags.take(10).forEach { tag ->
                                AssistChip(
                                    onClick = { tagsCsv = ConversationTaxonomy.addTag(tagsCsv, tag) },
                                    label = { Text("+ $tag") }
                                )
                            }
                        }
                    }
                }

                // Footer Buttons
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(onClick = onDismiss) {
                        Text("Cancel", color = ArenaTextSecondary)
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Button(
                        onClick = {
                            val finalTags = if (newTagInput.isNotBlank()) {
                                ConversationTaxonomy.addTag(tagsCsv, newTagInput)
                            } else tagsCsv
                            onSave(categoryInput.trim(), selectedColorHex.trim(), finalTags)
                            onDismiss()
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = ArenaAccent,
                            contentColor = ArenaOnAccent
                        ),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.testTag("label_save_btn")
                    ) {
                        Text("Save Labels")
                    }
                }
            }
        }
    }
}
