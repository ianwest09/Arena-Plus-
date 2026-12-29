package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.local.AgentEntity
import com.example.data.local.ProjectEntity
import com.example.ui.ArenaViewModel
import com.example.ui.components.*
import com.example.ui.theme.*

@Composable
fun AgentsScreen(
    viewModel: ArenaViewModel,
    modifier: Modifier = Modifier
) {
    val agents by viewModel.agents.collectAsStateWithLifecycle()
    val projects by viewModel.projects.collectAsStateWithLifecycle()
    var showEditor by remember { mutableStateOf(false) }
    var editingAgent by remember { mutableStateOf<AgentEntity?>(null) }

    val projectMap = remember(projects) { projects.associateBy { it.id } }

    Box(modifier = modifier.fillMaxSize().background(ArenaBackground)) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                SectionHeader(
                    title = "AI Agents",
                    subtitle = "Specialized system instructions, tool permissions & approval boundaries"
                )
            }
            items(agents, key = { it.id }) { agent ->
                ArenaCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.Top
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(agent.name, style = MaterialTheme.typography.titleMedium, color = ArenaTextPrimary)
                            Text(
                                buildString {
                                    append(agent.roleTag)
                                    if (agent.preferredModelId.isNotBlank()) append(" • ${agent.preferredModelId}")
                                    agent.projectId?.let { projectMap[it]?.name }?.let { append(" • $it") }
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = ArenaAccent
                            )
                        }
                        if (agent.requireApprovalForActions) {
                            StatusPill("Approval gated", ArenaSuccess, ArenaSuccessContainer, Icons.Outlined.VerifiedUser)
                        }
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(agent.description, style = MaterialTheme.typography.bodySmall, color = ArenaTextSecondary)
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        agent.toolsCsv.split(",").map { it.trim() }.filter { it.isNotBlank() }.forEach { tool ->
                            StatusPill(tool, ArenaInfo, ArenaInfoContainer)
                        }
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Button(
                            onClick = {
                                viewModel.createNewConversation(
                                    title = "${agent.name} session",
                                    projectId = agent.projectId,
                                    agentId = agent.id
                                )
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = ArenaAccent, contentColor = ArenaOnAccent)
                        ) { Text("Start session") }
                        OutlinedButton(
                            onClick = { viewModel.openTaskRunnerForAgent(agent.id) },
                            modifier = Modifier.testTag("agent_run_task_${agent.id}")
                        ) { Text("Run Task") }
                        OutlinedButton(onClick = { editingAgent = agent; showEditor = true }) { Text("Configure") }
                        if (agent.isCustom) {
                            IconButton(onClick = { viewModel.deleteAgent(agent) }) {
                                Icon(Icons.Outlined.DeleteOutline, contentDescription = "Delete agent", tint = ArenaError, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
            }
            item { Spacer(modifier = Modifier.height(72.dp)) }
        }

        FloatingActionButton(
            onClick = { editingAgent = null; showEditor = true },
            containerColor = ArenaAccent,
            contentColor = ArenaOnAccent,
            modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp).testTag("agents_add_fab")
        ) {
            Icon(Icons.Rounded.Add, contentDescription = "Create custom agent")
        }
    }

    if (showEditor) {
        AgentEditorDialog(
            existing = editingAgent,
            projects = projects,
            onSave = { name, role, desc, instr, model, projId, tools, reqApproval ->
                viewModel.saveAgent(editingAgent, name, role, desc, instr, model, projId, tools, reqApproval)
                showEditor = false
            },
            onDismiss = { showEditor = false }
        )
    }
}

@Composable
private fun AgentEditorDialog(
    existing: AgentEntity?,
    projects: List<ProjectEntity>,
    onSave: (String, String, String, String, String, String?, String, Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    var name by remember { mutableStateOf(existing?.name.orEmpty()) }
    var role by remember { mutableStateOf(existing?.roleTag ?: "Custom") }
    var desc by remember { mutableStateOf(existing?.description.orEmpty()) }
    var instr by remember { mutableStateOf(existing?.instructions.orEmpty()) }
    var model by remember { mutableStateOf(existing?.preferredModelId.orEmpty()) }
    var projId by remember { mutableStateOf(existing?.projectId) }
    var tools by remember { mutableStateOf(existing?.toolsCsv ?: "memory_search,document_qa") }
    var reqApproval by remember { mutableStateOf(existing?.requireApprovalForActions ?: true) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ArenaPrimarySurface,
        title = { Text(if (existing == null) "Create Custom Agent" else "Configure Agent", color = ArenaTextPrimary) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Agent name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = role, onValueChange = { role = it }, label = { Text("Role tag") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = desc, onValueChange = { desc = it }, label = { Text("Description") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = instr, onValueChange = { instr = it }, label = { Text("System instructions") }, minLines = 3, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = model, onValueChange = { model = it }, label = { Text("Preferred model (optional)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = tools, onValueChange = { tools = it }, label = { Text("Tools (CSV)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                if (projects.isNotEmpty()) {
                    Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(selected = projId == null, onClick = { projId = null }, label = { Text("All projects") })
                        projects.forEach { p ->
                            FilterChip(selected = projId == p.id, onClick = { projId = p.id }, label = { Text(p.name) })
                        }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                    Text("Require approval for actions", style = MaterialTheme.typography.bodySmall, color = ArenaTextPrimary)
                    Switch(checked = reqApproval, onCheckedChange = { reqApproval = it })
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { if (name.isNotBlank() && instr.isNotBlank()) onSave(name, role, desc, instr, model, projId, tools, reqApproval) },
                enabled = name.isNotBlank() && instr.isNotBlank(),
                colors = ButtonDefaults.buttonColors(containerColor = ArenaAccent, contentColor = ArenaOnAccent)
            ) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
