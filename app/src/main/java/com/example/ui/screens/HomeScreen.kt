package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.local.UniversalSearchResult
import com.example.firebase.CloudUiState
import com.example.firebase.FirestoreSyncViewModel
import com.example.ui.ArenaViewModel
import com.example.ui.components.*
import com.example.ui.navigation.ArenaDestination
import com.example.ui.theme.*

@Composable
fun HomeScreen(
    viewModel: ArenaViewModel,
    onImportDocumentRequest: () -> Unit,
    modifier: Modifier = Modifier,
    syncViewModel: FirestoreSyncViewModel? = null,
    signedInDisplayName: String? = null
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val isOnline by viewModel.isOnline.collectAsStateWithLifecycle()
    val providers by viewModel.providers.collectAsStateWithLifecycle()
    val conversations by viewModel.conversations.collectAsStateWithLifecycle()
    val projects by viewModel.projects.collectAsStateWithLifecycle()
    val documents by viewModel.documents.collectAsStateWithLifecycle()
    val memories by viewModel.memories.collectAsStateWithLifecycle()
    val pendingMemories by viewModel.pendingMemories.collectAsStateWithLifecycle()
    val queuedMessages by viewModel.queuedMessages.collectAsStateWithLifecycle()
    val activities by viewModel.activities.collectAsStateWithLifecycle()
    val cloudState by (syncViewModel?.syncState?.collectAsStateWithLifecycle() ?: remember { mutableStateOf(CloudUiState.Loading) })

    val activeProvider = providers.firstOrNull { it.isActive } ?: providers.firstOrNull()
    val hasKey = activeProvider?.let {
        it.providerType == "LOCAL_NETWORK" || it.providerType == "FIREBASE_AI_LOGIC" || it.encryptedApiKey.isNotBlank()
    } ?: false

    LazyColumn(
        modifier = modifier.fillMaxSize().background(ArenaBackground),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            OutlinedTextField(
                value = uiState.searchQuery,
                onValueChange = viewModel::updateUniversalSearch,
                modifier = Modifier.fillMaxWidth().testTag("universal_search_input"),
                placeholder = { Text("Search chats, memories, projects, docs…", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = "Search", tint = ArenaTextSecondary) },
                trailingIcon = {
                    if (uiState.searchQuery.isNotBlank()) {
                        IconButton(onClick = { viewModel.updateUniversalSearch("") }) {
                            Icon(Icons.Outlined.Close, contentDescription = "Clear search", tint = ArenaTextSecondary)
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(10.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = ArenaPrimarySurface,
                    unfocusedContainerColor = ArenaPrimarySurface,
                    focusedBorderColor = ArenaAccent,
                    unfocusedBorderColor = ArenaBorder
                )
            )
        }

        if (uiState.searchQuery.trim().length >= 2) {
            if (uiState.searchResults.isEmpty()) {
                item {
                    ArenaCard {
                        Text("No local matches for \"${uiState.searchQuery}\".", style = MaterialTheme.typography.bodyMedium, color = ArenaTextSecondary)
                    }
                }
            } else {
                items(uiState.searchResults) { res ->
                    HomeSearchRow(res) {
                        when (res.type) {
                            "CHAT" -> viewModel.openConversation(res.id)
                            "MEMORY" -> viewModel.navigateTo(ArenaDestination.MEMORY)
                            "PROJECT", "TASK", "DECISION" -> {
                                res.projectId?.let { viewModel.selectProject(it) }
                                viewModel.navigateTo(ArenaDestination.PROJECTS)
                            }
                            "DOCUMENT" -> viewModel.navigateTo(ArenaDestination.LIBRARY)
                            "RESEARCH" -> viewModel.navigateTo(ArenaDestination.RESEARCH)
                        }
                        viewModel.updateUniversalSearch("")
                    }
                }
            }
        }

        item {
            ArenaCard(
                containerColor = ArenaPrimarySurface,
                borderColor = if (hasKey && isOnline) ArenaAccent.copy(alpha = 0.45f) else ArenaBorder,
                onClick = { viewModel.navigateTo(ArenaDestination.ROUTING) },
                modifier = Modifier.fillMaxWidth().testTag("home_provider_card")
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("ACTIVE AI PROVIDER", style = MaterialTheme.typography.labelSmall, color = ArenaTextSecondary)
                        Text(activeProvider?.name ?: "None configured", style = MaterialTheme.typography.titleLarge, color = ArenaTextPrimary)
                        Text(activeProvider?.modelId ?: "—", style = MaterialTheme.typography.labelSmall, color = ArenaAccent)
                    }
                    Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        StatusPill(
                            label = if (isOnline) "Online" else "Offline",
                            color = if (isOnline) ArenaSuccess else ArenaWarning,
                            backgroundColor = if (isOnline) ArenaSuccessContainer else ArenaWarningContainer,
                            icon = if (isOnline) Icons.Rounded.Wifi else Icons.Rounded.WifiOff
                        )
                        StatusPill(
                            label = when {
                                activeProvider?.providerType == "FIREBASE_AI_LOGIC" -> "App Check"
                                hasKey -> "Key ready"
                                else -> "Key needed"
                            },
                            color = if (hasKey) ArenaInfo else ArenaError,
                            backgroundColor = if (hasKey) ArenaInfoContainer else ArenaErrorContainer
                        )
                    }
                }
                Spacer(modifier = Modifier.height(10.dp))
                HorizontalDivider(color = ArenaBorder.copy(alpha = 0.6f))
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        activeProvider?.lastStatus ?: "Open Settings to add an API key",
                        style = MaterialTheme.typography.bodySmall,
                        color = ArenaTextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Text("Routing →", style = MaterialTheme.typography.labelMedium, color = ArenaAccent)
                }
            }
        }

        if (syncViewModel != null) {
            item {
                ArenaCard(
                    onClick = { viewModel.navigateTo(ArenaDestination.SETTINGS) },
                    borderColor = ArenaBorder
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.weight(1f)) {
                            Icon(Icons.Rounded.CloudDone, contentDescription = null, tint = ArenaAccent, modifier = Modifier.size(20.dp))
                            Column {
                                Text(
                                    signedInDisplayName?.let { "Cloud Sync • $it" } ?: "Firebase Cloud Sync",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = ArenaTextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                val subtitle = when (val st = cloudState) {
                                    is CloudUiState.Loading -> "Checking Firestore workspace…"
                                    is CloudUiState.Success -> "${st.data.projects} projects • ${st.data.memories} memories • ${st.data.conversations} chats"
                                    is CloudUiState.Error -> st.message
                                }
                                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = ArenaTextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                        Text("Sync →", style = MaterialTheme.typography.labelMedium, color = ArenaAccent)
                    }
                }
            }
        }

        item {
            SectionHeader(title = "Quick actions")
            Spacer(modifier = Modifier.height(8.dp))
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    HomeActionTile("New chat", Icons.Rounded.AddComment, Modifier.weight(1f).testTag("qa_new_chat")) { viewModel.createNewConversation() }
                    HomeActionTile("Research", Icons.Rounded.TravelExplore, Modifier.weight(1f).testTag("qa_research")) { viewModel.navigateTo(ArenaDestination.RESEARCH) }
                    HomeActionTile("Projects", Icons.Rounded.CreateNewFolder, Modifier.weight(1f).testTag("qa_projects")) { viewModel.navigateTo(ArenaDestination.PROJECTS) }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    HomeActionTile("Add memory", Icons.Rounded.Psychology, Modifier.weight(1f).testTag("qa_memory")) { viewModel.navigateTo(ArenaDestination.MEMORY) }
                    HomeActionTile("Task Runner", Icons.Rounded.AutoMode, Modifier.weight(1f).testTag("qa_task_runner")) { viewModel.navigateTo(ArenaDestination.TASK_RUNNER) }
                    HomeActionTile("Routing", Icons.Rounded.AltRoute, Modifier.weight(1f).testTag("qa_providers")) { viewModel.navigateTo(ArenaDestination.ROUTING) }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    HomeActionTile("Usage & Cost", Icons.Rounded.Analytics, Modifier.weight(1f).testTag("qa_usage_cost")) { viewModel.navigateTo(ArenaDestination.USAGE) }
                    HomeActionTile("Templates", Icons.Rounded.AutoStories, Modifier.weight(1f).testTag("qa_templates")) { viewModel.navigateTo(ArenaDestination.LIBRARY) }
                    HomeActionTile("Docs", Icons.Rounded.UploadFile, Modifier.weight(1f).testTag("qa_upload_doc")) { onImportDocumentRequest() }
                }
            }
        }

        item {
            SectionHeader(title = "Workspace snapshot", subtitle = "Live local SQLite data")
            Spacer(modifier = Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                HomeMetricTile("Chats", conversations.count { !it.isArchived }.toString(), ArenaAccent, Modifier.weight(1f)) { viewModel.navigateTo(ArenaDestination.CHAT) }
                HomeMetricTile("Projects", projects.size.toString(), ArenaInfo, Modifier.weight(1f)) { viewModel.navigateTo(ArenaDestination.PROJECTS) }
                HomeMetricTile("Memories", memories.count { it.status == "APPROVED" }.toString(), ArenaPurple, Modifier.weight(1f)) { viewModel.navigateTo(ArenaDestination.MEMORY) }
            }
            Spacer(modifier = Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                HomeMetricTile("Docs", documents.size.toString(), ArenaSuccess, Modifier.weight(1f)) { viewModel.navigateTo(ArenaDestination.LIBRARY) }
                HomeMetricTile("Queued", queuedMessages.size.toString(), if (queuedMessages.isNotEmpty()) ArenaWarning else ArenaTextSecondary, Modifier.weight(1f)) { viewModel.navigateTo(ArenaDestination.SETTINGS) }
                HomeMetricTile("Storage", formatBytes(uiState.storageMetrics.totalAppBytes), ArenaTextPrimary, Modifier.weight(1f)) { viewModel.navigateTo(ArenaDestination.SETTINGS) }
            }
        }

        if (pendingMemories.isNotEmpty()) {
            item {
                ArenaCard(
                    containerColor = ArenaPurpleContainer.copy(alpha = 0.55f),
                    borderColor = ArenaPurple.copy(alpha = 0.4f),
                    onClick = { viewModel.navigateTo(ArenaDestination.MEMORY) }
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Icon(Icons.Outlined.RateReview, contentDescription = null, tint = ArenaPurple)
                        Column(modifier = Modifier.weight(1f)) {
                            Text("${pendingMemories.size} memory candidate(s) awaiting review", style = MaterialTheme.typography.titleSmall, color = ArenaTextPrimary)
                            Text("Review before saving to permanent memory.", style = MaterialTheme.typography.bodySmall, color = ArenaTextSecondary)
                        }
                        Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = ArenaTextSecondary)
                    }
                }
            }
        }

        if (queuedMessages.isNotEmpty()) {
            item {
                ArenaCard(
                    containerColor = ArenaWarningContainer.copy(alpha = 0.6f),
                    borderColor = ArenaWarning.copy(alpha = 0.4f),
                    onClick = { viewModel.navigateTo(ArenaDestination.SETTINGS) }
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Icon(Icons.Outlined.CloudQueue, contentDescription = null, tint = ArenaWarning)
                        Column(modifier = Modifier.weight(1f)) {
                            Text("${queuedMessages.size} pending offline message(s)", style = MaterialTheme.typography.titleSmall, color = ArenaTextPrimary)
                            Text("Saved locally until you choose to send.", style = MaterialTheme.typography.bodySmall, color = ArenaTextSecondary)
                        }
                        Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = ArenaTextSecondary)
                    }
                }
            }
        }

        item {
            SectionHeader(
                title = "Recent conversations",
                actionLabel = if (conversations.isNotEmpty()) "View all" else null,
                onAction = { viewModel.navigateTo(ArenaDestination.CHAT) }
            )
        }
        if (conversations.isEmpty()) {
            item {
                ArenaCard {
                    Text(
                        "No conversations yet. Tap \"New chat\" to begin — history stays locally on your device.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = ArenaTextSecondary
                    )
                }
            }
        } else {
            items(conversations.filter { !it.isArchived }.take(4)) { convo ->
                ArenaCard(onClick = { viewModel.openConversation(convo.id) }) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Icon(
                            if (convo.isPrivate) Icons.Outlined.VisibilityOff else Icons.Outlined.ChatBubbleOutline,
                            contentDescription = null,
                            tint = if (convo.isPinned) ArenaAccent else ArenaTextSecondary,
                            modifier = Modifier.size(18.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(convo.title, style = MaterialTheme.typography.titleSmall, color = ArenaTextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("${convo.modelId ?: "default"} • ${formatTimestamp(convo.updatedAt)}", style = MaterialTheme.typography.bodySmall, color = ArenaTextSecondary)
                        }
                    }
                }
            }
        }

        if (activities.isNotEmpty()) {
            item { SectionHeader(title = "Recent activity") }
            items(activities.take(6)) { act ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(ArenaPrimarySurface)
                        .border(1.dp, ArenaBorder.copy(alpha = 0.6f), RoundedCornerShape(8.dp))
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(act.title, style = MaterialTheme.typography.bodyMedium, color = ArenaTextPrimary)
                        if (act.detail.isNotBlank()) {
                            Text(act.detail, style = MaterialTheme.typography.bodySmall, color = ArenaTextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    Text(formatTimestamp(act.timestamp), style = MaterialTheme.typography.labelSmall, color = ArenaTextTertiary)
                }
            }
        }
        item { Spacer(modifier = Modifier.height(16.dp)) }
    }
}

@Composable
private fun HomeActionTile(
    label: String,
    icon: ImageVector,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        modifier = modifier.heightIn(min = 66.dp),
        shape = RoundedCornerShape(10.dp),
        color = ArenaSecondarySurface,
        border = BorderStroke(1.dp, ArenaBorder)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Icon(icon, contentDescription = label, tint = ArenaAccent, modifier = Modifier.size(20.dp))
            Spacer(modifier = Modifier.height(4.dp))
            Text(label, style = MaterialTheme.typography.labelMedium, color = ArenaTextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun HomeMetricTile(
    label: String,
    value: String,
    accent: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = RoundedCornerShape(10.dp),
        color = ArenaPrimarySurface,
        border = BorderStroke(1.dp, ArenaBorder)
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
            Text(value, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, color = accent, maxLines = 1)
            Text(label, style = MaterialTheme.typography.labelMedium, color = ArenaTextSecondary, maxLines = 1)
        }
    }
}

@Composable
private fun HomeSearchRow(res: UniversalSearchResult, onClick: () -> Unit) {
    ArenaCard(onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            StatusPill(res.type, ArenaAccent, ArenaAccentContainer)
            Column(modifier = Modifier.weight(1f)) {
                Text(res.title, style = MaterialTheme.typography.titleSmall, color = ArenaTextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(res.snippet, style = MaterialTheme.typography.bodySmall, color = ArenaTextSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}
