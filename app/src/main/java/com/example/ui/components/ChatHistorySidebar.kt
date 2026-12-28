package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.local.ConversationEntity
import com.example.data.local.ConversationStatsRow
import com.example.data.local.ProjectEntity
import com.example.ui.theme.*

@Composable
fun ChatHistorySidebar(
    conversations: List<ConversationEntity>,
    projects: List<ProjectEntity>,
    conversationStats: Map<String, ConversationStatsRow>,
    selectedConversationId: String?,
    onSelectConversation: (String) -> Unit,
    onNewConversation: () -> Unit,
    onTogglePin: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    var filterQuery by remember { mutableStateOf("") }
    val projectMap = remember(projects) { projects.associateBy { it.id } }
    val filtered = remember(conversations, filterQuery) {
        conversations.filter { c ->
            !c.isArchived && (filterQuery.isBlank() ||
                c.title.contains(filterQuery, ignoreCase = true) ||
                c.tagsCsv.contains(filterQuery, ignoreCase = true))
        }
    }

    Surface(
        color = ArenaPrimarySurface,
        border = BorderStroke(1.dp, ArenaBorder),
        modifier = modifier.fillMaxHeight()
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "History (${filtered.size})",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = ArenaTextPrimary
                )
                IconButton(
                    onClick = onNewConversation,
                    modifier = Modifier.testTag("sidebar_new_chat_btn")
                ) {
                    Icon(
                        Icons.Outlined.AddComment,
                        contentDescription = "New conversation",
                        tint = ArenaAccent,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            OutlinedTextField(
                value = filterQuery,
                onValueChange = { filterQuery = it },
                placeholder = { Text("Filter history…", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null, modifier = Modifier.size(16.dp)) },
                singleLine = true,
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier.fillMaxWidth()
            )

            if (filtered.isEmpty()) {
                Text(
                    text = "No conversations yet.",
                    style = MaterialTheme.typography.bodySmall,
                    color = ArenaTextSecondary,
                    modifier = Modifier.padding(8.dp)
                )
            } else {
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(filtered, key = { it.id }) { convo ->
                        val isSelected = convo.id == selectedConversationId
                        val stats = conversationStats[convo.id]
                        Surface(
                            onClick = { onSelectConversation(convo.id) },
                            shape = RoundedCornerShape(8.dp),
                            color = if (isSelected) ArenaAccentContainer.copy(alpha = 0.6f) else ArenaSecondarySurface,
                            border = BorderStroke(1.dp, if (isSelected) ArenaAccent else ArenaBorder.copy(alpha = 0.65f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = convo.title,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = if (isSelected || convo.isPinned) FontWeight.SemiBold else FontWeight.Normal,
                                        color = ArenaTextPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    val meta = listOfNotNull(
                                        if (convo.isPrivate) "Private" else null,
                                        convo.projectId?.let { projectMap[it]?.name },
                                        stats?.let { "${it.messageCount}m" },
                                        formatTimestamp(stats?.lastMessageAt ?: convo.updatedAt)
                                    ).joinToString(" • ")
                                    Text(
                                        text = meta,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = ArenaTextSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                IconButton(onClick = { onTogglePin(convo.id) }) {
                                    Icon(
                                        Icons.Outlined.PushPin,
                                        contentDescription = "Pin conversation",
                                        tint = if (convo.isPinned) ArenaAccent else ArenaTextTertiary,
                                        modifier = Modifier.size(15.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
