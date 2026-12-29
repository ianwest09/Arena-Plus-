package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.domain.AgentRunStatus
import com.example.domain.AgentStepStatus
import com.example.domain.AgentTaskRun
import com.example.domain.AgentTaskStep
import com.example.domain.AgentToolType
import com.example.ui.ArenaViewModel
import com.example.ui.components.*
import com.example.ui.navigation.ArenaDestination
import com.example.ui.theme.*

@Composable
fun AgentTaskRunnerScreen(
    viewModel: ArenaViewModel,
    modifier: Modifier = Modifier
) {
    val agents by viewModel.agents.collectAsStateWithLifecycle()
    val providers by viewModel.providers.collectAsStateWithLifecycle()
    val prefs by viewModel.preferences.collectAsStateWithLifecycle()
    val isOnline by viewModel.isOnline.collectAsStateWithLifecycle()
    val currentRun by viewModel.agentTaskRun.collectAsStateWithLifecycle()
    val recentRuns by viewModel.recentAgentRuns.collectAsStateWithLifecycle()
    val selectedAgentId by viewModel.selectedTaskAgentId.collectAsStateWithLifecycle()

    val clipboard = LocalClipboardManager.current
    val uriHandler = LocalUriHandler.current

    var goalText by remember { mutableStateOf("") }
    var allowWeb by remember { mutableStateOf(true) }
    var allowDocs by remember { mutableStateOf(true) }
    var maxSteps by remember { mutableIntStateOf(4) }
    var requireApproval by remember { mutableStateOf(false) }
    var showRecentRuns by remember { mutableStateOf(false) }

    val selectedAgent = remember(agents, selectedAgentId) {
        agents.firstOrNull { it.id == selectedAgentId } ?: agents.firstOrNull()
    }
    val routedProvider = remember(providers, prefs.agentTaskProviderId) {
        providers.firstOrNull { it.id == prefs.agentTaskProviderId }
            ?: providers.firstOrNull { it.isActive }
            ?: providers.firstOrNull()
    }
    val isRunning = currentRun?.status in setOf(
        AgentRunStatus.PLANNING,
        AgentRunStatus.RUNNING,
        AgentRunStatus.PAUSED_APPROVAL,
        AgentRunStatus.SYNTHESIZING
    )
    val awaitingStep = currentRun?.steps?.firstOrNull { it.status == AgentStepStatus.AWAITING_APPROVAL }

    LazyColumn(
        modifier = modifier.fillMaxSize().background(ArenaBackground),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            SectionHeader(
                title = "Autonomous Task Runner",
                subtitle = "Plan, search web & offline documents, verify sources, and synthesize cited reports"
            )
        }

        // Routed backend status card (tappable to change backend/parameters)
        item {
            ArenaCard(
                onClick = { viewModel.navigateTo(ArenaDestination.ROUTING) },
                borderColor = ArenaAccent.copy(alpha = 0.4f),
                modifier = Modifier.fillMaxWidth().testTag("task_runner_route_card")
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Rounded.AltRoute, contentDescription = null, tint = ArenaAccent, modifier = Modifier.size(20.dp))
                        Column {
                            Text(
                                routedProvider?.name ?: "No provider selected",
                                style = MaterialTheme.typography.titleSmall,
                                color = ArenaTextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                "${routedProvider?.modelId ?: "—"} • ${if (prefs.routingAutoFallbackGemini) "Gemini fallback ON" else "Direct route"}",
                                style = MaterialTheme.typography.labelSmall,
                                color = ArenaAccent,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    StatusPill(
                        label = if (isOnline) "Web Ready" else "Offline Docs",
                        color = if (isOnline) ArenaSuccess else ArenaWarning,
                        backgroundColor = if (isOnline) ArenaSuccessContainer else ArenaWarningContainer
                    )
                }
            }
        }

        // Agent & Goal Input Card
        item {
            ArenaCard {
                Text("Select Agent Persona", style = MaterialTheme.typography.labelMedium, color = ArenaTextPrimary)
                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    agents.forEach { agent ->
                        FilterChip(
                            selected = selectedAgent?.id == agent.id,
                            onClick = { viewModel.selectTaskAgent(agent.id) },
                            label = { Text(agent.name) }
                        )
                    }
                }
                if (selectedAgent != null) {
                    Text(
                        selectedAgent.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = ArenaTextSecondary,
                        modifier = Modifier.padding(top = 4.dp, bottom = 10.dp)
                    )
                }

                OutlinedTextField(
                    value = goalText,
                    onValueChange = { goalText = it },
                    label = { Text("Research task goal") },
                    placeholder = { Text("e.g. Compare cotton GSM specs in my docs with current textile industry standards") },
                    minLines = 3,
                    maxLines = 5,
                    modifier = Modifier.fillMaxWidth().testTag("task_runner_goal_input")
                )

                Spacer(modifier = Modifier.height(8.dp))
                Text("Quick goal templates", style = MaterialTheme.typography.labelSmall, color = ArenaTextTertiary)
                Spacer(modifier = Modifier.height(4.dp))
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf(
                        "Cross-check my PDFs with web facts",
                        "Summarize latest developments on a topic",
                        "Extract obligations & risks from docs"
                    ).forEach { tpl ->
                        AssistChip(
                            onClick = { goalText = tpl },
                            label = { Text(tpl, maxLines = 1) }
                        )
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))
                HorizontalDivider(color = ArenaBorder.copy(alpha = 0.5f))
                Spacer(modifier = Modifier.height(10.dp))

                // Tools & Step Budget
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FilterChip(
                        selected = allowWeb,
                        onClick = { allowWeb = !allowWeb },
                        leadingIcon = { Icon(Icons.Rounded.TravelExplore, contentDescription = null, modifier = Modifier.size(16.dp)) },
                        label = { Text("Web Search") },
                        modifier = Modifier.testTag("task_runner_toggle_web")
                    )
                    FilterChip(
                        selected = allowDocs,
                        onClick = { allowDocs = !allowDocs },
                        leadingIcon = { Icon(Icons.Rounded.Description, contentDescription = null, modifier = Modifier.size(16.dp)) },
                        label = { Text("Local Docs") },
                        modifier = Modifier.testTag("task_runner_toggle_docs")
                    )
                }

                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Max Steps", style = MaterialTheme.typography.bodySmall, color = ArenaTextPrimary)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(2, 4, 6, 8).forEach { count ->
                            FilterChip(
                                selected = maxSteps == count,
                                onClick = { maxSteps = count },
                                label = { Text(count.toString()) }
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Approve each step", style = MaterialTheme.typography.bodySmall, color = ArenaTextPrimary)
                        Text("Pause before web or document tool calls", style = MaterialTheme.typography.labelSmall, color = ArenaTextSecondary)
                    }
                    Switch(
                        checked = requireApproval,
                        onCheckedChange = { requireApproval = it },
                        modifier = Modifier.testTag("task_runner_approval_switch")
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))
                if (isRunning) {
                    Button(
                        onClick = viewModel::cancelAgentTaskRun,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("task_runner_stop_btn"),
                        colors = ButtonDefaults.buttonColors(containerColor = ArenaError, contentColor = ArenaOnAccent)
                    ) {
                        Icon(Icons.Rounded.Stop, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Stop Autonomous Run")
                    }
                } else {
                    Button(
                        onClick = {
                            viewModel.startAgentTaskRun(
                                goal = goalText,
                                agentId = selectedAgent?.id ?: "agent_research",
                                allowWeb = allowWeb,
                                allowDocs = allowDocs,
                                maxSteps = maxSteps,
                                requireApproval = requireApproval
                            )
                        },
                        enabled = goalText.isNotBlank() && (allowWeb || allowDocs),
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("task_runner_start_btn"),
                        colors = ButtonDefaults.buttonColors(containerColor = ArenaAccent, contentColor = ArenaOnAccent)
                    ) {
                        Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(20.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Run Autonomous Task")
                    }
                }
            }
        }

        // Human-in-the-loop Step Approval Banner
        if (awaitingStep != null) {
            item {
                ArenaCard(
                    containerColor = ArenaWarningContainer.copy(alpha = 0.7f),
                    borderColor = ArenaWarning
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Rounded.VerifiedUser, contentDescription = null, tint = ArenaWarning, modifier = Modifier.size(20.dp))
                        Text("Approval Required — Step ${awaitingStep.index}", style = MaterialTheme.typography.titleSmall, color = ArenaWarning)
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        "${awaitingStep.tool.badgeLabel}: ${awaitingStep.input}",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        color = ArenaTextPrimary
                    )
                    Text(
                        awaitingStep.reason,
                        style = MaterialTheme.typography.bodySmall,
                        color = ArenaTextSecondary,
                        modifier = Modifier.padding(top = 2.dp)
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        Button(
                            onClick = viewModel::approveCurrentAgentStep,
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("task_runner_approve_btn"),
                            colors = ButtonDefaults.buttonColors(containerColor = ArenaSuccess, contentColor = ArenaOnAccent)
                        ) { Text("Approve & Run") }
                        OutlinedButton(
                            onClick = viewModel::skipCurrentAgentStep,
                            modifier = Modifier.heightIn(min = 48.dp).testTag("task_runner_skip_btn")
                        ) { Text("Skip Step") }
                    }
                }
            }
        }

        // Active / Latest Run Timeline
        currentRun?.let { run ->
            item {
                RunStatusHeaderCard(run = run)
            }
            items(run.steps, key = { "${run.id}_${it.index}" }) { step ->
                AgentStepTimelineCard(step = step)
            }
            if (run.finalReport.isNotBlank()) {
                item {
                    FinalReportCard(
                        run = run,
                        onOpenUrl = { url -> runCatching { uriHandler.openUri(url) } },
                        onSaveResearch = { viewModel.saveAgentRunToResearch(run) },
                        onSaveMemory = { viewModel.saveAgentRunToMemory(run) },
                        onCopy = {
                            clipboard.setText(AnnotatedString(run.finalReport))
                            viewModel.postMessage("Report copied to clipboard")
                        },
                        onContinueInChat = {
                            viewModel.createNewConversation(
                                title = "Follow-up: ${run.goal.take(30)}",
                                agentId = run.agentId,
                                initialPrompt = "Based on this research report, help me analyze next steps:\n\n${run.finalReport.take(1800)}"
                            )
                        }
                    )
                }
            }
            if (!run.errorMessage.isNullOrBlank() && run.status == AgentRunStatus.FAILED) {
                item {
                    ArenaCard(containerColor = ArenaErrorContainer, borderColor = ArenaError.copy(alpha = 0.6f)) {
                        Text(run.errorMessage, style = MaterialTheme.typography.bodySmall, color = ArenaError)
                    }
                }
            }
        } ?: item {
            ArenaCard {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(Icons.Outlined.AutoMode, contentDescription = null, tint = ArenaTextTertiary, modifier = Modifier.size(32.dp))
                    Text("No active task run", style = MaterialTheme.typography.titleSmall, color = ArenaTextSecondary)
                    Text(
                        "Enter a goal above to have your routed AI backend plan and execute real web & local document research steps.",
                        style = MaterialTheme.typography.bodySmall,
                        color = ArenaTextTertiary
                    )
                }
            }
        }

        // Session Recent Runs
        if (recentRuns.isNotEmpty()) {
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clickable { showRecentRuns = !showRecentRuns }
                        .padding(horizontal = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Recent Runs (${recentRuns.size})", style = MaterialTheme.typography.titleSmall, color = ArenaTextPrimary)
                    Icon(
                        if (showRecentRuns) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = "Toggle recent runs",
                        tint = ArenaTextSecondary
                    )
                }
            }
            if (showRecentRuns) {
                items(recentRuns, key = { it.id }) { past ->
                    ArenaCard(onClick = { viewModel.loadAgentRunSnapshot(past) }) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(past.goal, style = MaterialTheme.typography.titleSmall, color = ArenaTextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    "${past.agentName} • ${past.steps.size} steps • ${past.sources.size} web • ${past.matchedDocTitles.size} doc",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = ArenaTextSecondary
                                )
                            }
                            RunStatusPill(past.status)
                        }
                    }
                }
            }
        }

        item { Spacer(modifier = Modifier.height(20.dp)) }
    }
}

@Composable
private fun RunStatusHeaderCard(run: AgentTaskRun) {
    val active = run.status in setOf(AgentRunStatus.PLANNING, AgentRunStatus.RUNNING, AgentRunStatus.SYNTHESIZING)
    ArenaCard(borderColor = ArenaBorder) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(run.goal, style = MaterialTheme.typography.titleSmall, color = ArenaTextPrimary, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(
                    "${run.agentName} • ${run.backendLabel} (${run.modelId})",
                    style = MaterialTheme.typography.labelSmall,
                    color = ArenaTextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            RunStatusPill(run.status)
        }
        if (active) {
            Spacer(modifier = Modifier.height(8.dp))
            LinearProgressIndicator(
                modifier = Modifier.fillMaxWidth(),
                color = ArenaAccent,
                trackColor = ArenaSecondarySurface
            )
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            "${run.steps.count { it.status == AgentStepStatus.COMPLETED }}/${run.steps.size} steps done • " +
                "${run.sources.size} web citation(s) • ${run.matchedDocTitles.size} doc(s)" +
                if (run.totalTokensEstimate > 0) " • ~${run.totalTokensEstimate} tok" else "",
            style = MaterialTheme.typography.labelSmall,
            color = ArenaTextTertiary
        )
    }
}

@Composable
private fun AgentStepTimelineCard(step: AgentTaskStep) {
    var expanded by remember(step.index) { mutableStateOf(false) }
    val (badgeColor, badgeBg) = when (step.tool) {
        AgentToolType.WEB_SEARCH, AgentToolType.FETCH_URL -> ArenaInfo to ArenaInfoContainer
        AgentToolType.DOC_SEARCH, AgentToolType.READ_DOC -> ArenaSuccess to ArenaSuccessContainer
        AgentToolType.SYNTHESIZE -> ArenaPurple to ArenaPurpleContainer
    }
    val statusColor = when (step.status) {
        AgentStepStatus.COMPLETED -> ArenaSuccess
        AgentStepStatus.RUNNING -> ArenaAccent
        AgentStepStatus.AWAITING_APPROVAL -> ArenaWarning
        AgentStepStatus.FAILED -> ArenaError
        AgentStepStatus.SKIPPED -> ArenaTextTertiary
        AgentStepStatus.PENDING -> ArenaTextSecondary
    }

    ArenaCard(
        onClick = { if (step.observation.isNotBlank()) expanded = !expanded },
        borderColor = if (step.status == AgentStepStatus.RUNNING) ArenaAccent else ArenaBorder
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Surface(
                shape = CircleShape,
                color = statusColor.copy(alpha = 0.16f),
                modifier = Modifier.size(28.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        step.index.toString(),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = statusColor
                    )
                }
            }
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    StatusPill(step.tool.badgeLabel, badgeColor, badgeBg)
                    Text(
                        step.status.name.replace('_', ' '),
                        style = MaterialTheme.typography.labelSmall,
                        color = statusColor
                    )
                    if (step.durationMs > 0L) {
                        Text("${step.durationMs}ms", style = MaterialTheme.typography.labelSmall, color = ArenaTextTertiary)
                    }
                }
                Spacer(modifier = Modifier.height(4.dp))
                Text(step.input, style = MaterialTheme.typography.bodyMedium, color = ArenaTextPrimary)
                if (step.reason.isNotBlank()) {
                    Text(step.reason, style = MaterialTheme.typography.bodySmall, color = ArenaTextSecondary)
                }
            }
            if (step.citationCount > 0) {
                StatusPill("${step.citationCount} cite", ArenaAccent, ArenaAccentContainer)
            }
        }
        AnimatedVisibility(visible = expanded && step.observation.isNotBlank()) {
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = ArenaSecondarySurface,
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
            ) {
                Text(
                    step.observation,
                    style = MaterialTheme.typography.bodySmall,
                    color = ArenaTextSecondary,
                    modifier = Modifier.padding(10.dp)
                )
            }
        }
        if (!step.error.isNullOrBlank()) {
            Text(
                step.error,
                style = MaterialTheme.typography.labelSmall,
                color = ArenaError,
                modifier = Modifier.padding(top = 4.dp)
            )
        }
    }
}

@Composable
private fun FinalReportCard(
    run: AgentTaskRun,
    onOpenUrl: (String) -> Unit,
    onSaveResearch: () -> Unit,
    onSaveMemory: () -> Unit,
    onCopy: () -> Unit,
    onContinueInChat: () -> Unit
) {
    ArenaCard(borderColor = ArenaSuccess.copy(alpha = 0.5f)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Rounded.TaskAlt, contentDescription = null, tint = ArenaSuccess, modifier = Modifier.size(20.dp))
                Text("Synthesized Report", style = MaterialTheme.typography.titleMedium, color = ArenaTextPrimary)
            }
            Text(
                formatTimestamp(run.completedAt ?: run.startedAt),
                style = MaterialTheme.typography.labelSmall,
                color = ArenaTextTertiary
            )
        }
        Spacer(modifier = Modifier.height(10.dp))
        Text(
            run.finalReport,
            style = MaterialTheme.typography.bodyMedium,
            color = ArenaTextPrimary
        )

        if (run.matchedDocTitles.isNotEmpty()) {
            Spacer(modifier = Modifier.height(10.dp))
            Text("Local Documents Used", style = MaterialTheme.typography.labelSmall, color = ArenaSuccess)
            Spacer(modifier = Modifier.height(4.dp))
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                run.matchedDocTitles.forEach { title ->
                    StatusPill(title, ArenaSuccess, ArenaSuccessContainer, Icons.Outlined.Description)
                }
            }
        }

        if (run.sources.isNotEmpty()) {
            Spacer(modifier = Modifier.height(10.dp))
            Text("Web Citations (${run.sources.size})", style = MaterialTheme.typography.labelSmall, color = ArenaInfo)
            Spacer(modifier = Modifier.height(4.dp))
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                run.sources.forEach { src ->
                    Surface(
                        onClick = { onOpenUrl(src.url) },
                        shape = RoundedCornerShape(8.dp),
                        color = ArenaSecondarySurface,
                        border = BorderStroke(1.dp, ArenaBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Outlined.Link, contentDescription = "Open source", tint = ArenaInfo, modifier = Modifier.size(16.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(src.title, style = MaterialTheme.typography.bodySmall, color = ArenaTextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(src.url, style = MaterialTheme.typography.labelSmall, color = ArenaInfo, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(
                onClick = onSaveResearch,
                enabled = !run.savedToResearch,
                modifier = Modifier.heightIn(min = 48.dp).testTag("task_runner_save_research_btn"),
                colors = ButtonDefaults.buttonColors(containerColor = ArenaAccent, contentColor = ArenaOnAccent)
            ) {
                Text(if (run.savedToResearch) "Saved" else "Save to Research")
            }
            OutlinedButton(
                onClick = onSaveMemory,
                modifier = Modifier.heightIn(min = 48.dp)
            ) { Text("Save to Memory") }
            OutlinedButton(
                onClick = onContinueInChat,
                modifier = Modifier.heightIn(min = 48.dp)
            ) { Text("Open in Chat") }
            OutlinedButton(
                onClick = onCopy,
                modifier = Modifier.heightIn(min = 48.dp)
            ) { Text("Copy") }
        }
    }
}

@Composable
private fun RunStatusPill(status: AgentRunStatus) {
    val (label, color, bg) = when (status) {
        AgentRunStatus.IDLE -> Triple("Idle", ArenaTextSecondary, ArenaSecondarySurface)
        AgentRunStatus.PLANNING -> Triple("Planning", ArenaAccent, ArenaAccentContainer)
        AgentRunStatus.RUNNING -> Triple("Running", ArenaInfo, ArenaInfoContainer)
        AgentRunStatus.PAUSED_APPROVAL -> Triple("Needs Approval", ArenaWarning, ArenaWarningContainer)
        AgentRunStatus.SYNTHESIZING -> Triple("Synthesizing", ArenaPurple, ArenaPurpleContainer)
        AgentRunStatus.COMPLETED -> Triple("Completed", ArenaSuccess, ArenaSuccessContainer)
        AgentRunStatus.CANCELLED -> Triple("Stopped", ArenaTextSecondary, ArenaSecondarySurface)
        AgentRunStatus.FAILED -> Triple("Failed", ArenaError, ArenaErrorContainer)
    }
    StatusPill(label, color, bg)
}
