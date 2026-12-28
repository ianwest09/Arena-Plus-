package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.CallSplit
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material.icons.rounded.ViewColumn
import androidx.compose.material.icons.rounded.ViewStream
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.local.MessageEntity
import com.example.ui.theme.*

@Composable
fun ArenaBattleGroupView(
    contenders: List<MessageEntity>,
    onVoteWinner: (MessageEntity) -> Unit,
    onCopy: (MessageEntity) -> Unit,
    onSpeak: (MessageEntity) -> Unit,
    onSpeechify: (MessageEntity) -> Unit,
    onShare: (MessageEntity) -> Unit,
    onBranch: (MessageEntity) -> Unit,
    onInspectContext: (MessageEntity) -> Unit,
    onNotify: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    if (contenders.isEmpty()) return

    var selectedIndex by remember(contenders.first().arenaGroupId) { mutableIntStateOf(0) }
    val safeIndex = selectedIndex.coerceIn(0, contenders.lastIndex)

    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        val availableWidth = maxWidth
        val defaultSideBySide = availableWidth >= 600.dp
        var sideBySide by remember(defaultSideBySide) { mutableStateOf(defaultSideBySide) }

        Surface(
            shape = RoundedCornerShape(12.dp),
            color = ArenaPrimarySurface,
            border = BorderStroke(1.dp, ArenaAccent.copy(alpha = 0.35f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Arena Group Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        StatusPill(
                            label = "Arena • ${contenders.size} models",
                            color = ArenaAccent,
                            backgroundColor = ArenaAccentContainer,
                            icon = Icons.Rounded.AutoAwesome
                        )
                        val streamingCount = contenders.count { it.status == "STREAMING" }
                        if (streamingCount > 0) {
                            StatusPill(
                                label = "$streamingCount streaming",
                                color = ArenaInfo,
                                backgroundColor = ArenaInfoContainer
                            )
                        }
                    }
                    IconButton(
                        onClick = { sideBySide = !sideBySide },
                        modifier = Modifier.testTag("arena_layout_toggle")
                    ) {
                        Icon(
                            imageVector = if (sideBySide) Icons.Rounded.ViewStream else Icons.Rounded.ViewColumn,
                            contentDescription = if (sideBySide) "Switch to tabbed view" else "Switch to side-by-side view",
                            tint = ArenaTextSecondary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }

                if (sideBySide) {
                    val useScrollableColumns = availableWidth < 600.dp || contenders.size > 2
                    if (useScrollableColumns) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            contenders.forEach { msg ->
                                ArenaContenderPane(
                                    message = msg,
                                    onVoteWinner = { onVoteWinner(msg) },
                                    onCopy = { onCopy(msg) },
                                    onSpeak = { onSpeak(msg) },
                                    onSpeechify = { onSpeechify(msg) },
                                    onShare = { onShare(msg) },
                                    onBranch = { onBranch(msg) },
                                    onInspectContext = { onInspectContext(msg) },
                                    onNotify = onNotify,
                                    modifier = Modifier.width(300.dp)
                                )
                            }
                        }
                    } else {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            contenders.forEach { msg ->
                                ArenaContenderPane(
                                    message = msg,
                                    onVoteWinner = { onVoteWinner(msg) },
                                    onCopy = { onCopy(msg) },
                                    onSpeak = { onSpeak(msg) },
                                    onSpeechify = { onSpeechify(msg) },
                                    onShare = { onShare(msg) },
                                    onBranch = { onBranch(msg) },
                                    onInspectContext = { onInspectContext(msg) },
                                    onNotify = onNotify,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                } else {
                    // Tabbed Model Switcher
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        contenders.forEachIndexed { idx, msg ->
                            val selected = idx == safeIndex
                            val isWinner = msg.arenaVote == "WINNER"
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = when {
                                    selected -> ArenaAccentContainer
                                    isWinner -> ArenaSuccessContainer.copy(alpha = 0.6f)
                                    else -> ArenaSecondarySurface
                                },
                                border = BorderStroke(
                                    1.dp,
                                    when {
                                        selected -> ArenaAccent
                                        isWinner -> ArenaSuccess
                                        else -> ArenaBorder
                                    }
                                ),
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable { selectedIndex = idx }
                                    .testTag("arena_tab_$idx")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    val dotColor = when {
                                        msg.status == "STREAMING" -> ArenaInfo
                                        msg.status == "ERROR" -> ArenaError
                                        isWinner -> ArenaSuccess
                                        else -> ArenaTextTertiary
                                    }
                                    Box(
                                        modifier = Modifier
                                            .size(7.dp)
                                            .clip(CircleShape)
                                            .background(dotColor)
                                    )
                                    Text(
                                        text = msg.modelId.ifBlank { msg.providerName },
                                        style = MaterialTheme.typography.labelMedium,
                                        color = if (selected) ArenaTextPrimary else ArenaTextSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (msg.latencyMs > 0L) {
                                        Text(
                                            text = "${msg.latencyMs}ms",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = ArenaTextTertiary
                                        )
                                    }
                                    if (isWinner) {
                                        Icon(
                                            Icons.Rounded.EmojiEvents,
                                            contentDescription = "Winner",
                                            tint = ArenaSuccess,
                                            modifier = Modifier.size(14.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }

                    val activeMsg = contenders[safeIndex]
                    ArenaContenderPane(
                        message = activeMsg,
                        onVoteWinner = { onVoteWinner(activeMsg) },
                        onCopy = { onCopy(activeMsg) },
                        onSpeak = { onSpeak(activeMsg) },
                        onSpeechify = { onSpeechify(activeMsg) },
                        onShare = { onShare(activeMsg) },
                        onBranch = { onBranch(activeMsg) },
                        onInspectContext = { onInspectContext(activeMsg) },
                        onNotify = onNotify,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
    }
}

@Composable
private fun ArenaContenderPane(
    message: MessageEntity,
    onVoteWinner: () -> Unit,
    onCopy: () -> Unit,
    onSpeak: () -> Unit,
    onSpeechify: () -> Unit,
    onShare: () -> Unit,
    onBranch: () -> Unit,
    onInspectContext: () -> Unit,
    onNotify: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val isWinner = message.arenaVote == "WINNER"
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = when {
            message.status == "ERROR" -> ArenaErrorContainer.copy(alpha = 0.55f)
            isWinner -> ArenaSuccessContainer.copy(alpha = 0.3f)
            else -> ArenaSecondarySurface
        },
        border = BorderStroke(
            1.dp,
            when {
                message.status == "ERROR" -> ArenaError.copy(alpha = 0.5f)
                isWinner -> ArenaSuccess
                else -> ArenaBorder
            }
        ),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = message.modelId.ifBlank { "Model" },
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = if (isWinner) ArenaSuccess else ArenaAccent,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = message.providerName,
                        style = MaterialTheme.typography.labelSmall,
                        color = ArenaTextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                when {
                    message.status == "STREAMING" -> StatusPill("Streaming…", ArenaInfo, ArenaInfoContainer)
                    isWinner -> StatusPill("Winner", ArenaSuccess, ArenaSuccessContainer, Icons.Rounded.EmojiEvents)
                    message.latencyMs > 0L -> Text(
                        text = "${message.inputTokens + message.outputTokens} tok • ${message.latencyMs}ms",
                        style = MaterialTheme.typography.labelSmall,
                        color = ArenaTextTertiary
                    )
                }
            }

            MarkdownBlockView(
                text = message.content,
                isStreaming = message.status == "STREAMING",
                onNotify = onNotify
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (message.status != "STREAMING" && message.status != "ERROR") {
                    TextButton(
                        onClick = onVoteWinner,
                        modifier = Modifier.testTag("arena_vote_${message.id}")
                    ) {
                        Icon(
                            Icons.Rounded.EmojiEvents,
                            contentDescription = null,
                            tint = if (isWinner) ArenaSuccess else ArenaAccent,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = if (isWinner) "Winner" else "Pick winner",
                            color = if (isWinner) ArenaSuccess else ArenaAccent,
                            style = MaterialTheme.typography.labelMedium
                        )
                    }
                }
                IconButton(onClick = onCopy) {
                    Icon(Icons.Outlined.ContentCopy, contentDescription = "Copy", tint = ArenaTextSecondary, modifier = Modifier.size(16.dp))
                }
                IconButton(onClick = onSpeak) {
                    Icon(Icons.AutoMirrored.Outlined.VolumeUp, contentDescription = "Read aloud", tint = ArenaTextSecondary, modifier = Modifier.size(16.dp))
                }
                IconButton(onClick = onSpeechify) {
                    Icon(Icons.Outlined.RecordVoiceOver, contentDescription = "Share to Speechify", tint = ArenaAccent, modifier = Modifier.size(16.dp))
                }
                IconButton(onClick = onBranch) {
                    Icon(Icons.AutoMirrored.Outlined.CallSplit, contentDescription = "Branch from contender", tint = ArenaTextSecondary, modifier = Modifier.size(16.dp))
                }
                if (message.contextSnapshotJson.isNotBlank()) {
                    IconButton(onClick = onInspectContext) {
                        Icon(Icons.Outlined.Visibility, contentDescription = "Inspect context", tint = ArenaTextSecondary, modifier = Modifier.size(16.dp))
                    }
                }
                IconButton(onClick = onShare) {
                    Icon(Icons.Outlined.Share, contentDescription = "Share", tint = ArenaTextSecondary, modifier = Modifier.size(16.dp))
                }
            }
        }
    }
}
