package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.local.*
import com.example.ui.ArenaViewModel
import com.example.ui.components.*
import com.example.ui.theme.*

@Composable
fun ProjectsScreen(
    viewModel: ArenaViewModel,
    onImportDocumentForProject: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val projects by viewModel.projects.collectAsStateWithLifecycle()
    val conversations by viewModel.conversations.collectAsStateWithLifecycle()
    val memories by viewModel.memories.collectAsStateWithLifecycle()
    val documents by viewModel.documents.collectAsStateWithLifecycle()
    val tasks by viewModel.tasks.collectAsStateWithLifecycle()
    val decisions by viewModel.decisions.collectAsStateWithLifecycle()
    val activities by viewModel.activities.collectAsStateWithLifecycle()

    var showCreateDialog by remember { mutableStateOf(false) }
    var editingProject by remember { mutableStateOf<ProjectEntity?>(null) }

    val selectedProject = projects.firstOrNull { it.id == uiState.selectedProjectId }

    if (selectedProject != null) {
        BackHandler { viewModel.selectProject(null) }
        ProjectDetailView(
            project = selectedProject,
            conversations = conversations.filter { it.projectId == selectedProject.id },
            memories = memories.filter { it.projectId == selectedProject.id },
            documents = documents.filter { it.projectId == selectedProject.id },
            tasks = tasks.filter { it.projectId == selectedProject.id },
            decisions = decisions.filter { it.projectId == selectedProject.id },
            activities = activities.filter { it.projectId == selectedProject.id },
            viewModel = viewModel,
            onBack = { viewModel.selectProject(null) },
            onEdit = { editingProject = selectedProject; showCreateDialog = true },
            onImportDoc = { onImportDocumentForProject(selectedProject.id) },
            modifier = modifier
        )
    } else {
        Box(modifier = modifier.fillMaxSize().background(ArenaBackground)) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item {
                    SectionHeader(
                        title = "Projects",
                        subtitle = "Isolated context, instructions, memories, docs, tasks & decisions",
                        actionLabel = "+ New",
                        onAction = { editingProject = null; showCreateDialog = true }
                    )
                }
                if (projects.isEmpty()) {
                    item {
                        EmptyStatePanel(
                            icon = Icons.Outlined.FolderOpen,
                            title = "No projects created",
                            description = "Group conversations, memories, documents, tasks, and decisions inside dedicated projects to keep context separated.",
                            actionLabel = "Create project",
                            onAction = { editingProject = null; showCreateDialog = true }
                        )
                    }
                } else {
                    items(projects, key = { it.id }) { proj ->
                        val cCount = conversations.count { it.projectId == proj.id }
                        val mCount = memories.count { it.projectId == proj.id && it.status == "APPROVED" }
                        val dCount = documents.count { it.projectId == proj.id }
                        val openTasks = tasks.count { it.projectId == proj.id && !it.isCompleted }

                        ArenaCard(onClick = { viewModel.selectProject(proj.id) }) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.Top
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(proj.name, style = MaterialTheme.typography.titleMedium, color = ArenaTextPrimary)
                                    Text(proj.category, style = MaterialTheme.typography.labelSmall, color = ArenaAccent)
                                }
                                IconButton(onClick = { viewModel.exportProjectSummary(proj.id) }) {
                                    Icon(Icons.Outlined.Share, contentDescription = "Export project", tint = ArenaTextSecondary, modifier = Modifier.size(18.dp))
                                }
                            }
                            if (proj.description.isNotBlank()) {
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(proj.description, style = MaterialTheme.typography.bodySmall, color = ArenaTextSecondary, maxLines = 2)
                            }
                            Spacer(modifier = Modifier.height(8.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                StatusPill("$cCount chats", ArenaAccent, ArenaAccentContainer)
                                StatusPill("$mCount mem", ArenaPurple, ArenaPurpleContainer)
                                StatusPill("$dCount docs", ArenaSuccess, ArenaSuccessContainer)
                                if (openTasks > 0) StatusPill("$openTasks tasks", ArenaWarning, ArenaWarningContainer)
                            }
                        }
                    }
                }
                item { Spacer(modifier = Modifier.height(72.dp)) }
            }
            FloatingActionButton(
                onClick = { editingProject = null; showCreateDialog = true },
                containerColor = ArenaAccent,
                contentColor = ArenaOnAccent,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(16.dp)
                    .testTag("projects_add_fab")
            ) {
                Icon(Icons.Rounded.Add, contentDescription = "Create project")
            }
        }
    }

    if (showCreateDialog) {
        ProjectEditorDialog(
            existing = editingProject,
            onSave = { name, desc, instr, cat ->
                viewModel.saveProject(editingProject, name, desc, instr, cat, editingProject?.deadlineAt)
                showCreateDialog = false
            },
            onDismiss = { showCreateDialog = false }
        )
    }
}

@Composable
private fun ProjectDetailView(
    project: ProjectEntity,
    conversations: List<ConversationEntity>,
    memories: List<MemoryEntity>,
    documents: List<DocumentEntity>,
    tasks: List<TaskEntity>,
    decisions: List<DecisionEntity>,
    activities: List<ActivityEntity>,
    viewModel: ArenaViewModel,
    onBack: () -> Unit,
    onEdit: () -> Unit,
    onImportDoc: () -> Unit,
    modifier: Modifier = Modifier
) {
    val tabs = listOf("Overview", "Chats", "Memories", "Docs", "Tasks", "Decisions", "Timeline")
    var tabIndex by remember { mutableIntStateOf(0) }
    var showTaskDialog by remember { mutableStateOf(false) }
    var showDecisionDialog by remember { mutableStateOf(false) }

    Column(modifier = modifier.fillMaxSize().background(ArenaBackground)) {
        Surface(color = ArenaPrimarySurface, modifier = Modifier.fillMaxWidth()) {
            Column {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = ArenaTextPrimary)
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(project.name, style = MaterialTheme.typography.titleMedium, color = ArenaTextPrimary)
                        Text(project.category, style = MaterialTheme.typography.labelSmall, color = ArenaAccent)
                    }
                    IconButton(onClick = onEdit) {
                        Icon(Icons.Outlined.Edit, contentDescription = "Edit project", tint = ArenaTextSecondary)
                    }
                    IconButton(onClick = { viewModel.exportProjectSummary(project.id) }) {
                        Icon(Icons.Outlined.Share, contentDescription = "Export", tint = ArenaTextSecondary)
                    }
                    IconButton(onClick = { viewModel.deleteProject(project.id) }) {
                        Icon(Icons.Outlined.DeleteOutline, contentDescription = "Delete project", tint = ArenaError)
                    }
                }
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    tabs.forEachIndexed { idx, label ->
                        FilterChip(
                            selected = tabIndex == idx,
                            onClick = { tabIndex = idx },
                            label = { Text(label) }
                        )
                    }
                }
            }
        }

        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            when (tabIndex) {
                0 -> { // Overview
                    item {
                        ArenaCard {
                            Text("Description", style = MaterialTheme.typography.labelSmall, color = ArenaTextSecondary)
                            Text(project.description.ifBlank { "No description added." }, style = MaterialTheme.typography.bodyMedium, color = ArenaTextPrimary)
                            Spacer(modifier = Modifier.height(10.dp))
                            Text("Project Instructions (injected automatically)", style = MaterialTheme.typography.labelSmall, color = ArenaAccent)
                            Text(project.instructions.ifBlank { "No custom project instructions yet." }, style = MaterialTheme.typography.bodySmall, color = ArenaTextSecondary)
                        }
                    }
                    item {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            Button(
                                onClick = { viewModel.createNewConversation(title = "${project.name} chat", projectId = project.id) },
                                colors = ButtonDefaults.buttonColors(containerColor = ArenaAccent, contentColor = ArenaOnAccent),
                                modifier = Modifier.weight(1f)
                            ) { Text("Start chat") }
                            OutlinedButton(onClick = onImportDoc, modifier = Modifier.weight(1f)) {
                                Text("Import doc")
                            }
                        }
                    }
                }
                1 -> { // Chats
                    item {
                        Button(onClick = { viewModel.createNewConversation(projectId = project.id) }, modifier = Modifier.fillMaxWidth()) {
                            Text("+ New project conversation")
                        }
                    }
                    items(conversations, key = { it.id }) { c ->
                        ArenaCard(onClick = { viewModel.openConversation(c.id) }) {
                            Text(c.title, style = MaterialTheme.typography.titleSmall, color = ArenaTextPrimary)
                            Text("${c.modelId ?: "default"} • ${formatTimestamp(c.updatedAt)}", style = MaterialTheme.typography.labelSmall, color = ArenaTextSecondary)
                        }
                    }
                }
                2 -> { // Memories
                    items(memories, key = { it.id }) { m ->
                        ArenaCard {
                            Text(m.title, style = MaterialTheme.typography.titleSmall, color = ArenaTextPrimary)
                            Text(m.content, style = MaterialTheme.typography.bodySmall, color = ArenaTextSecondary)
                            Spacer(modifier = Modifier.height(4.dp))
                            StatusPill(m.classification, ArenaPurple, ArenaPurpleContainer)
                        }
                    }
                    if (memories.isEmpty()) {
                        item { Text("No project-scoped memories yet.", style = MaterialTheme.typography.bodySmall, color = ArenaTextSecondary) }
                    }
                }
                3 -> { // Docs
                    item {
                        OutlinedButton(onClick = onImportDoc, modifier = Modifier.fillMaxWidth()) {
                            Text("+ Import document into project")
                        }
                    }
                    items(documents, key = { it.id }) { d ->
                        ArenaCard {
                            Text(d.title, style = MaterialTheme.typography.titleSmall, color = ArenaTextPrimary)
                            Text("${d.fileExtension.uppercase()} • ${formatBytes(d.sizeBytes)}", style = MaterialTheme.typography.labelSmall, color = ArenaTextSecondary)
                        }
                    }
                }
                4 -> { // Tasks
                    item {
                        Button(onClick = { showTaskDialog = true }, modifier = Modifier.fillMaxWidth()) { Text("+ Add task") }
                    }
                    items(tasks, key = { it.id }) { t ->
                        ArenaCard {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(checked = t.isCompleted, onCheckedChange = { viewModel.toggleTask(t) })
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        t.title,
                                        style = MaterialTheme.typography.titleSmall,
                                        color = if (t.isCompleted) ArenaTextTertiary else ArenaTextPrimary,
                                        textDecoration = if (t.isCompleted) TextDecoration.LineThrough else null
                                    )
                                    if (t.notes.isNotBlank()) Text(t.notes, style = MaterialTheme.typography.bodySmall, color = ArenaTextSecondary)
                                }
                                IconButton(onClick = { viewModel.deleteTask(t.id) }) {
                                    Icon(Icons.Outlined.DeleteOutline, contentDescription = "Delete task", tint = ArenaError, modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                    }
                }
                5 -> { // Decisions
                    item {
                        Button(onClick = { showDecisionDialog = true }, modifier = Modifier.fillMaxWidth()) { Text("+ Record decision") }
                    }
                    items(decisions, key = { it.id }) { d ->
                        ArenaCard {
                            Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                                Text(d.title, style = MaterialTheme.typography.titleSmall, color = ArenaTextPrimary, modifier = Modifier.weight(1f))
                                StatusPill(d.status, ArenaSuccess, ArenaSuccessContainer)
                            }
                            Text(d.rationale, style = MaterialTheme.typography.bodySmall, color = ArenaTextSecondary)
                            TextButton(onClick = { viewModel.deleteDecision(d.id) }) {
                                Text("Remove", color = ArenaError)
                            }
                        }
                    }
                }
                6 -> { // Timeline
                    items(activities, key = { it.id }) { act ->
                        ArenaCard {
                            Text(act.title, style = MaterialTheme.typography.titleSmall, color = ArenaTextPrimary)
                            Text("${act.detail} • ${formatTimestamp(act.timestamp)}", style = MaterialTheme.typography.labelSmall, color = ArenaTextSecondary)
                        }
                    }
                    if (activities.isEmpty()) {
                        item { Text("No recorded project activity yet.", style = MaterialTheme.typography.bodySmall, color = ArenaTextSecondary) }
                    }
                }
            }
        }
    }

    if (showTaskDialog) {
        var title by remember { mutableStateOf("") }
        var notes by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showTaskDialog = false },
            containerColor = ArenaPrimarySurface,
            title = { Text("Add project task", color = ArenaTextPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Task title") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = notes, onValueChange = { notes = it }, label = { Text("Notes (optional)") }, minLines = 2, modifier = Modifier.fillMaxWidth())
                }
            },
            confirmButton = {
                Button(onClick = {
                    if (title.isNotBlank()) viewModel.saveTask(project.id, title, notes)
                    showTaskDialog = false
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { showTaskDialog = false }) { Text("Cancel") } }
        )
    }

    if (showDecisionDialog) {
        var title by remember { mutableStateOf("") }
        var rationale by remember { mutableStateOf("") }
        var status by remember { mutableStateOf("ACCEPTED") }
        AlertDialog(
            onDismissRequest = { showDecisionDialog = false },
            containerColor = ArenaPrimarySurface,
            title = { Text("Log decision", color = ArenaTextPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Decision title") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = rationale, onValueChange = { rationale = it }, label = { Text("Rationale / impact") }, minLines = 3, modifier = Modifier.fillMaxWidth())
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("PROPOSED", "ACCEPTED", "SUPERSEDED").forEach { st ->
                            FilterChip(selected = status == st, onClick = { status = st }, label = { Text(st) })
                        }
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    if (title.isNotBlank()) viewModel.saveDecision(project.id, title, rationale, status)
                    showDecisionDialog = false
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { showDecisionDialog = false }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun ProjectEditorDialog(
    existing: ProjectEntity?,
    onSave: (name: String, description: String, instructions: String, category: String) -> Unit,
    onDismiss: () -> Unit
) {
    var name by remember { mutableStateOf(existing?.name.orEmpty()) }
    var desc by remember { mutableStateOf(existing?.description.orEmpty()) }
    var instr by remember { mutableStateOf(existing?.instructions.orEmpty()) }
    var cat by remember { mutableStateOf(existing?.category ?: "General") }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ArenaPrimarySurface,
        title = { Text(if (existing == null) "New Project" else "Edit Project", color = ArenaTextPrimary) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Project name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = cat, onValueChange = { cat = it }, label = { Text("Category (e.g. Fashion, Software)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = desc, onValueChange = { desc = it }, label = { Text("Description") }, minLines = 2, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = instr, onValueChange = { instr = it }, label = { Text("Project AI instructions") }, minLines = 3, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            Button(
                onClick = { if (name.isNotBlank()) onSave(name, desc, instr, cat) },
                enabled = name.isNotBlank(),
                colors = ButtonDefaults.buttonColors(containerColor = ArenaAccent, contentColor = ArenaOnAccent)
            ) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
