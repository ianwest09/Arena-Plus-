package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.local.PromptTemplateEntity
import com.example.data.local.ProviderEntity
import com.example.domain.PromptTemplateEngine
import com.example.ui.ArenaContender
import com.example.ui.components.StatusPill
import com.example.ui.theme.*

@Composable
fun PromptTemplateEditorDialog(
    editingPrompt: PromptTemplateEntity?,
    onSave: (title: String, category: String, body: String, tagsCsv: String) -> Unit,
    onDismiss: () -> Unit
) {
    var title by remember(editingPrompt?.id) { mutableStateOf(editingPrompt?.title.orEmpty()) }
    var category by remember(editingPrompt?.id) { mutableStateOf(editingPrompt?.category ?: "Benchmark") }
    var body by remember(editingPrompt?.id) { mutableStateOf(editingPrompt?.body.orEmpty()) }
    var tags by remember(editingPrompt?.id) { mutableStateOf(editingPrompt?.tagsCsv.orEmpty()) }
    var customVarName by remember(editingPrompt?.id) { mutableStateOf("") }

    val detectedVars = remember(body) { PromptTemplateEngine.extractVariables(body) }
    val categories = listOf("Benchmark", "Engineering", "Analysis", "Writing", "General")

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ArenaPrimarySurface,
        title = {
            Text(
                if (editingPrompt == null) "New Prompt Template" else "Edit Prompt Template (v${editingPrompt.version + 1})",
                color = ArenaTextPrimary,
                style = MaterialTheme.typography.titleMedium
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 460.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Template title") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("tpl_editor_title")
                )
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    categories.forEach { cat ->
                        FilterChip(
                            selected = category.equals(cat, ignoreCase = true),
                            onClick = { category = cat },
                            label = { Text(cat) }
                        )
                    }
                }
                OutlinedTextField(
                    value = body,
                    onValueChange = { body = it },
                    label = { Text("Prompt body (use {{variable}} or {{var:default}})") },
                    minLines = 5,
                    maxLines = 9,
                    modifier = Modifier.fillMaxWidth().testTag("tpl_editor_body")
                )
                Text("Quick Insert Variable", style = MaterialTheme.typography.labelSmall, color = ArenaAccent)
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    PromptTemplateEngine.quickInsertTokens.forEach { (label, token) ->
                        AssistChip(
                            onClick = {
                                body = if (body.isBlank() || body.endsWith(" ") || body.endsWith("\n")) {
                                    "$body$token"
                                } else {
                                    "$body $token"
                                }
                            },
                            label = { Text("+ $label", style = MaterialTheme.typography.labelSmall) }
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = customVarName,
                        onValueChange = { customVarName = it },
                        placeholder = { Text("Custom var (e.g. tone:formal)") },
                        singleLine = true,
                        modifier = Modifier.weight(1f).testTag("tpl_custom_var_input")
                    )
                    FilledTonalButton(
                        onClick = {
                            val clean = customVarName.trim().removePrefix("{{").removeSuffix("}}").trim()
                            if (clean.isNotBlank()) {
                                val token = "{{$clean}}"
                                body = if (body.isBlank() || body.endsWith(" ") || body.endsWith("\n")) "$body$token" else "$body $token"
                                customVarName = ""
                            }
                        },
                        enabled = customVarName.isNotBlank(),
                        modifier = Modifier.heightIn(min = 48.dp).testTag("tpl_insert_custom_var_btn")
                    ) { Text("Insert") }
                }
                if (detectedVars.isNotEmpty()) {
                    Text(
                        "Detected variables (${detectedVars.size}): ${detectedVars.joinToString(", ") { "{{${it.name}}}" }}",
                        style = MaterialTheme.typography.labelSmall,
                        color = ArenaInfo
                    )
                }
                OutlinedTextField(
                    value = tags,
                    onValueChange = { tags = it },
                    label = { Text("Tags (comma separated)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (title.isNotBlank() && body.isNotBlank()) onSave(title, category, body, tags)
                },
                enabled = title.isNotBlank() && body.isNotBlank(),
                colors = ButtonDefaults.buttonColors(containerColor = ArenaAccent, contentColor = ArenaOnAccent),
                modifier = Modifier.testTag("tpl_editor_save_btn")
            ) { Text("Save Template") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
fun PromptTemplateRunnerDialog(
    template: PromptTemplateEntity,
    providers: List<ProviderEntity>,
    initialContenders: List<ArenaContender>,
    onRunSingle: (title: String, renderedPrompt: String) -> Unit,
    onRunArenaBenchmark: (title: String, renderedPrompt: String, contenders: List<ArenaContender>) -> Unit,
    onDismiss: () -> Unit
) {
    val variables = remember(template.id, template.body) {
        PromptTemplateEngine.extractVariables(template.body)
    }
    var valuesMap by remember(template.id, template.body) {
        mutableStateOf(PromptTemplateEngine.initialValuesMap(template.body))
    }

    // Build candidate list preferring Gemini, OpenAI, and Anthropic first
    val candidateContenders = remember(providers) {
        val sorted = providers.sortedBy { p ->
            when (p.providerType) {
                "FIREBASE_AI_LOGIC" -> 0
                "OPENAI_COMPATIBLE" -> if (p.id == "prov_openai") 1 else 3
                "ANTHROPIC" -> 2
                else -> 4
            }
        }
        sorted.map { p -> ArenaContender(p.id, p.name, p.modelId) }
    }

    var selectedContenders by remember(template.id, candidateContenders) {
        val seeded = initialContenders.filter { init -> candidateContenders.any { it.providerId == init.providerId } }
        mutableStateOf(
            if (seeded.size >= 2) seeded.take(3)
            else candidateContenders.take(minOf(3, candidateContenders.size))
        )
    }

    val renderedPrompt = remember(template.body, valuesMap) {
        PromptTemplateEngine.renderTemplate(template.body, valuesMap)
    }
    val missingVars = remember(template.body, valuesMap) {
        PromptTemplateEngine.findMissingVariables(template.body, valuesMap)
    }
    val estTokens = remember(renderedPrompt) { PromptTemplateEngine.estimateTokens(renderedPrompt) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ArenaPrimarySurface,
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(template.title, color = ArenaTextPrimary, style = MaterialTheme.typography.titleMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    StatusPill(template.category, ArenaAccent, ArenaAccentContainer)
                    StatusPill("~$estTokens tok", ArenaInfo, ArenaInfoContainer)
                    if (variables.isNotEmpty()) {
                        StatusPill("${variables.size} var(s)", ArenaPurple, ArenaPurpleContainer)
                    }
                }
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 460.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (variables.isNotEmpty()) {
                    Text("Fill Template Variables", style = MaterialTheme.typography.labelMedium, color = ArenaAccent, fontWeight = FontWeight.SemiBold)
                    variables.forEach { v ->
                        val key = PromptTemplateEngine.normalizeKey(v.name)
                        OutlinedTextField(
                            value = valuesMap[key].orEmpty(),
                            onValueChange = { next ->
                                valuesMap = valuesMap.toMutableMap().apply { put(key, next) }
                            },
                            label = {
                                Text(
                                    if (v.defaultValue.isNotBlank()) "${v.label} (default)" else "${v.label} *"
                                )
                            },
                            minLines = if (v.name.contains("text") || v.name.contains("code") || v.name.contains("question")) 2 else 1,
                            maxLines = 4,
                            modifier = Modifier.fillMaxWidth().testTag("tpl_var_input_$key")
                        )
                    }
                }

                Text("Benchmark Models (pick 2–3)", style = MaterialTheme.typography.labelMedium, color = ArenaTextPrimary, fontWeight = FontWeight.SemiBold)
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    candidateContenders.forEach { contender ->
                        val isSelected = selectedContenders.any { it.providerId == contender.providerId }
                        val shortLabel = when {
                            contender.providerName.contains("Gemini", true) -> "Gemini"
                            contender.providerName.contains("Anthropic", true) || contender.providerName.contains("Claude", true) -> "Anthropic"
                            contender.providerName.contains("OpenAI", true) -> "OpenAI"
                            else -> contender.providerName.substringBefore(" ")
                        }
                        FilterChip(
                            selected = isSelected,
                            onClick = {
                                selectedContenders = when {
                                    isSelected && selectedContenders.size > 1 ->
                                        selectedContenders.filterNot { it.providerId == contender.providerId }
                                    !isSelected && selectedContenders.size < 3 ->
                                        selectedContenders + contender
                                    else -> selectedContenders
                                }
                            },
                            label = { Text("$shortLabel (${contender.modelId.take(14)})", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            modifier = Modifier.testTag("tpl_contender_${contender.providerId}")
                        )
                    }
                }

                Text("Live Prompt Preview", style = MaterialTheme.typography.labelSmall, color = ArenaTextSecondary)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(ArenaBackground)
                        .border(1.dp, if (missingVars.isNotEmpty()) ArenaWarning.copy(alpha = 0.6f) else ArenaBorder, RoundedCornerShape(8.dp))
                        .padding(10.dp)
                ) {
                    Text(
                        renderedPrompt,
                        style = MaterialTheme.typography.bodySmall,
                        color = ArenaTextSecondary
                    )
                }
                if (missingVars.isNotEmpty()) {
                    Text(
                        "Fill required variable(s): ${missingVars.joinToString(", ")}",
                        style = MaterialTheme.typography.labelSmall,
                        color = ArenaWarning
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (selectedContenders.size >= 2) {
                        onRunArenaBenchmark(template.title, renderedPrompt, selectedContenders)
                    } else {
                        onRunSingle(template.title, renderedPrompt)
                    }
                },
                enabled = missingVars.isEmpty(),
                colors = ButtonDefaults.buttonColors(containerColor = ArenaAccent, contentColor = ArenaOnAccent),
                modifier = Modifier.testTag("tpl_run_benchmark_btn")
            ) {
                Icon(Icons.Rounded.ViewColumn, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(if (selectedContenders.size >= 2) "Benchmark (${selectedContenders.size})" else "Run in Chat")
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(
                    onClick = { onRunSingle(template.title, renderedPrompt) },
                    enabled = missingVars.isEmpty(),
                    modifier = Modifier.testTag("tpl_run_single_btn")
                ) {
                    Text("Single Chat", color = ArenaInfo)
                }
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        }
    )
}
