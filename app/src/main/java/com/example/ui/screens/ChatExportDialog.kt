package com.example.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DataObject
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.domain.ChatExportBundle
import com.example.domain.ChatExportFormat
import com.example.domain.ChatExportOptions
import com.example.domain.ChatTranscriptExporter
import com.example.ui.components.StatusPill
import com.example.ui.components.formatBytes
import com.example.ui.theme.*

@Composable
fun ChatExportDialog(
    conversationId: String,
    conversationTitle: String,
    messageCount: Int,
    totalThreadCount: Int,
    onBuildBundle: suspend (conversationId: String, format: ChatExportFormat, options: ChatExportOptions) -> ChatExportBundle?,
    onSaveLocally: (ChatExportBundle) -> Unit,
    onShare: (ChatExportBundle) -> Unit,
    onDismiss: () -> Unit
) {
    var selectedFormat by remember { mutableStateOf(ChatExportFormat.MARKDOWN) }
    var includeThreadSummary by remember { mutableStateOf(true) }
    var includeAllThreadSummaries by remember { mutableStateOf(true) }
    var includeMetadata by remember { mutableStateOf(true) }
    var includeTokenMetrics by remember { mutableStateOf(true) }
    var bundle by remember { mutableStateOf<ChatExportBundle?>(null) }
    var isBuilding by remember { mutableStateOf(false) }

    val options = remember(
        includeThreadSummary,
        includeAllThreadSummaries,
        includeMetadata,
        includeTokenMetrics
    ) {
        ChatExportOptions(
            includeThreadSummary = includeThreadSummary,
            includeAllThreadSummaries = includeAllThreadSummaries,
            includeMetadata = includeMetadata,
            includeTokenMetrics = includeTokenMetrics,
            includeAttachments = true,
            includeArenaVotes = true
        )
    }

    LaunchedEffect(conversationId, selectedFormat, options) {
        isBuilding = true
        bundle = onBuildBundle(conversationId, selectedFormat, options)
        isBuilding = false
    }

    val previewSnippet = remember(bundle) {
        val raw = bundle?.content.orEmpty()
        if (raw.isBlank()) ""
        else {
            val lines = raw.lines()
            val head = lines.take(16).joinToString("\n")
            if (lines.size > 16) "$head\n…" else head
        }
    }

    val suggestedFile = remember(conversationTitle, selectedFormat, bundle) {
        bundle?.fileName ?: ChatTranscriptExporter.suggestFileName(conversationTitle, selectedFormat)
    }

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
                .widthIn(max = 520.dp)
                .heightIn(max = 700.dp)
                .testTag("chat_export_dialog")
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Export Chat & Summaries",
                            style = MaterialTheme.typography.titleLarge,
                            color = ArenaTextPrimary
                        )
                        Text(
                            text = conversationTitle.ifBlank { "Current Conversation" },
                            style = MaterialTheme.typography.bodySmall,
                            color = ArenaTextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    StatusPill(
                        label = "$messageCount msgs",
                        color = ArenaAccent,
                        backgroundColor = ArenaAccentContainer
                    )
                }

                Column(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // Format selector
                    Text(
                        text = "EXPORT FORMAT",
                        style = MaterialTheme.typography.labelSmall,
                        color = ArenaTextTertiary
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        FormatChoiceCard(
                            label = "Markdown",
                            subtitle = ".md formatted report",
                            icon = Icons.Outlined.Description,
                            selected = selectedFormat == ChatExportFormat.MARKDOWN,
                            onClick = { selectedFormat = ChatExportFormat.MARKDOWN },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("export_format_markdown")
                        )
                        FormatChoiceCard(
                            label = "JSON",
                            subtitle = ".json structured data",
                            icon = Icons.Outlined.DataObject,
                            selected = selectedFormat == ChatExportFormat.JSON,
                            onClick = { selectedFormat = ChatExportFormat.JSON },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("export_format_json")
                        )
                    }

                    // Export options
                    Text(
                        text = "INCLUDE IN FILE",
                        style = MaterialTheme.typography.labelSmall,
                        color = ArenaTextTertiary
                    )
                    Surface(
                        color = ArenaSecondarySurface,
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, ArenaBorder)
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            ExportToggleRow(
                                title = "Current thread summary",
                                subtitle = "Turn stats, highlights & takeaway",
                                checked = includeThreadSummary,
                                onCheckedChange = { includeThreadSummary = it },
                                testTag = "export_opt_summary"
                            )
                            HorizontalDivider(color = ArenaBorder.copy(alpha = 0.6f))
                            ExportToggleRow(
                                title = "All thread summaries ($totalThreadCount)",
                                subtitle = "Digest table/array of every saved chat",
                                checked = includeAllThreadSummaries,
                                onCheckedChange = { includeAllThreadSummaries = it },
                                testTag = "export_opt_all_summaries"
                            )
                            HorizontalDivider(color = ArenaBorder.copy(alpha = 0.6f))
                            ExportToggleRow(
                                title = "Timestamps & model metadata",
                                subtitle = "Provider, model ID, project & dates",
                                checked = includeMetadata,
                                onCheckedChange = { includeMetadata = it },
                                testTag = "export_opt_metadata"
                            )
                            HorizontalDivider(color = ArenaBorder.copy(alpha = 0.6f))
                            ExportToggleRow(
                                title = "Token & latency metrics",
                                subtitle = "Input/output tokens & response times",
                                checked = includeTokenMetrics,
                                onCheckedChange = { includeTokenMetrics = it },
                                testTag = "export_opt_tokens"
                            )
                        }
                    }

                    // File & live preview
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = suggestedFile,
                            style = MaterialTheme.typography.labelSmall,
                            color = ArenaInfo,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        bundle?.let { b ->
                            Text(
                                text = formatBytes(b.sizeBytes.toLong()),
                                style = MaterialTheme.typography.labelSmall,
                                color = ArenaTextSecondary,
                                modifier = Modifier.padding(start = 8.dp)
                            )
                        }
                    }

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 96.dp, max = 160.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(SyntaxBackground)
                            .border(1.dp, ArenaBorder, RoundedCornerShape(8.dp))
                            .horizontalScroll(rememberScrollState())
                            .padding(10.dp)
                    ) {
                        if (isBuilding && previewSnippet.isEmpty()) {
                            Text(
                                text = "Generating preview…",
                                style = MaterialTheme.typography.labelSmall,
                                color = ArenaTextSecondary
                            )
                        } else {
                            Text(
                                text = previewSnippet.ifBlank { "No content to preview." },
                                fontFamily = JetBrainsMonoFontFamily,
                                fontSize = 11.sp,
                                lineHeight = 15.5.sp,
                                color = ArenaTextPrimary
                            )
                        }
                    }
                }

                // Actions
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(
                        onClick = onDismiss,
                        modifier = Modifier.testTag("export_cancel_btn")
                    ) {
                        Text("Cancel", color = ArenaTextSecondary)
                    }
                    Spacer(modifier = Modifier.weight(1f))
                    TextButton(
                        onClick = {
                            bundle?.let {
                                onShare(it)
                                onDismiss()
                            }
                        },
                        enabled = bundle != null && !isBuilding,
                        modifier = Modifier.testTag("export_share_btn")
                    ) {
                        Icon(Icons.Outlined.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Share", color = ArenaInfo)
                    }
                    Button(
                        onClick = {
                            bundle?.let {
                                onSaveLocally(it)
                                onDismiss()
                            }
                        },
                        enabled = bundle != null && !isBuilding,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = ArenaAccent,
                            contentColor = ArenaOnAccent
                        ),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.testTag("export_save_local_btn")
                    ) {
                        Icon(Icons.Outlined.FileDownload, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Save .${selectedFormat.extension}")
                    }
                }
            }
        }
    }
}

@Composable
private fun FormatChoiceCard(
    label: String,
    subtitle: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val bgColor by animateColorAsState(
        targetValue = if (selected) ArenaAccentContainer else ArenaSecondarySurface,
        animationSpec = spring(dampingRatio = 0.78f, stiffness = 420f),
        label = "export_format_bg"
    )
    val borderColor by animateColorAsState(
        targetValue = if (selected) ArenaAccent else ArenaBorder,
        animationSpec = spring(dampingRatio = 0.78f, stiffness = 420f),
        label = "export_format_border"
    )

    Surface(
        color = bgColor,
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(if (selected) 1.5.dp else 1.dp, borderColor),
        modifier = modifier
            .heightIn(min = 56.dp)
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (selected) ArenaAccent else ArenaTextSecondary,
                modifier = Modifier.size(20.dp)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = if (selected) ArenaTextPrimary else ArenaTextSecondary
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = ArenaTextTertiary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun ExportToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                color = ArenaTextPrimary
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = ArenaTextSecondary
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange
        )
    }
}
