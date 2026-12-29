package com.example.ui.screens

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.example.data.local.ProviderEntity
import com.example.ui.theme.*

@Composable
fun ProviderEditorDialog(
    existing: ProviderEntity?,
    maskedCurrentKey: String,
    onSave: (
        name: String,
        providerType: String,
        baseUrl: String,
        plainApiKeyInput: String,
        modelId: String,
        contextWindow: Int,
        maxOutputTokens: Int,
        temperature: Float,
        topP: Float,
        streaming: Boolean,
        setActive: Boolean
    ) -> Unit,
    onDismiss: () -> Unit
) {
    var name by remember { mutableStateOf(existing?.name.orEmpty()) }
    var type by remember { mutableStateOf(existing?.providerType ?: "OPENAI_COMPATIBLE") }
    var baseUrl by remember { mutableStateOf(existing?.baseUrl ?: "https://api.arena.ai/v1") }
    var apiKey by remember { mutableStateOf("") }
    var clearKey by remember { mutableStateOf(false) }
    var modelId by remember { mutableStateOf(existing?.modelId ?: "arena-auto") }
    var ctxWindow by remember { mutableStateOf((existing?.contextWindow ?: 128000).toString()) }
    var maxOut by remember { mutableStateOf((existing?.maxOutputTokens ?: 4096).toString()) }
    var temp by remember { mutableFloatStateOf(existing?.temperature ?: 0.7f) }
    var topP by remember { mutableFloatStateOf(existing?.topP ?: 0.95f) }
    var streaming by remember { mutableStateOf(existing?.streamingEnabled ?: true) }
    var setActive by remember { mutableStateOf(existing?.isActive ?: true) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ArenaPrimarySurface,
        title = { Text(if (existing == null) "Add AI Provider" else "Configure Provider", color = ArenaTextPrimary) },
        text = {
            Column(
                modifier = Modifier.heightIn(max = 440.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Provider name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("ARENA_API", "OPENAI_COMPATIBLE", "ANTHROPIC", "LOCAL_NETWORK", "FIREBASE_AI_LOGIC").forEach { t ->
                        FilterChip(
                            selected = type == t,
                            onClick = {
                                type = t
                                if (t == "FIREBASE_AI_LOGIC") {
                                    if (baseUrl.isBlank() || baseUrl.startsWith("http")) {
                                        baseUrl = "firebase://ai-logic"
                                    }
                                    if (modelId == "arena-auto" || modelId.isBlank()) {
                                        modelId = "gemini-4-hydrogen"
                                    }
                                } else if (t == "ANTHROPIC") {
                                    if (baseUrl.isBlank() || baseUrl.contains("arena.ai") || baseUrl.startsWith("firebase:")) {
                                        baseUrl = "https://api.anthropic.com/v1"
                                    }
                                    if (modelId == "arena-auto" || modelId.startsWith("gemini") || modelId.isBlank()) {
                                        modelId = "claude-sonnet-4-20250514"
                                    }
                                    temp = temp.coerceIn(0f, 1f)
                                } else if (t == "OPENAI_COMPATIBLE" && baseUrl.startsWith("firebase:")) {
                                    baseUrl = "https://api.openai.com/v1"
                                    modelId = "gpt-4o-mini"
                                }
                            },
                            label = { Text(t) }
                        )
                    }
                }
                if (type == "FIREBASE_AI_LOGIC") {
                    Text(
                        "Authenticated via Firebase App Check — no API key required. Models: gemini-4-hydrogen, gemini-3.5-flash-lite, gemini-3.8-flash.",
                        style = MaterialTheme.typography.bodySmall,
                        color = ArenaAccent
                    )
                } else {
                    OutlinedTextField(
                        value = baseUrl,
                        onValueChange = { baseUrl = it },
                        label = { Text(if (type == "ANTHROPIC") "Base URL (Anthropic Messages API)" else "Base URL (OpenAI-compatible)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = apiKey,
                        onValueChange = { apiKey = it; if (it.isNotBlank()) clearKey = false },
                        label = { Text(if (existing != null && existing.encryptedApiKey.isNotBlank()) "Replace API Key ($maskedCurrentKey)" else "API Key (encrypted in Keystore)") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (existing != null && existing.encryptedApiKey.isNotBlank()) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = clearKey, onCheckedChange = { clearKey = it; if (it) apiKey = "" })
                            Text("Remove stored API key", style = MaterialTheme.typography.bodySmall, color = ArenaError)
                        }
                    }
                }
                OutlinedTextField(value = modelId, onValueChange = { modelId = it }, label = { Text("Model identifier") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = ctxWindow, onValueChange = { ctxWindow = it.filter(Char::isDigit) }, label = { Text("Context") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(value = maxOut, onValueChange = { maxOut = it.filter(Char::isDigit) }, label = { Text("Max out") }, singleLine = true, modifier = Modifier.weight(1f))
                }
                val tempRange = if (type == "ANTHROPIC") 0f..1f else 0f..2f
                Text("Temperature: ${String.format("%.2f", temp.coerceIn(tempRange))}", style = MaterialTheme.typography.labelSmall, color = ArenaTextSecondary)
                Slider(value = temp.coerceIn(tempRange), onValueChange = { temp = it }, valueRange = tempRange)
                Text(
                    if (type == "ANTHROPIC") "Top-p: auto (omitted on Anthropic requests)" else "Top-p: ${String.format("%.2f", topP)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = ArenaTextSecondary
                )
                Slider(value = topP, onValueChange = { topP = it }, valueRange = 0.1f..1f, enabled = type != "ANTHROPIC")
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("SSE Streaming", style = MaterialTheme.typography.bodySmall, color = ArenaTextPrimary)
                    Switch(checked = streaming, onCheckedChange = { streaming = it })
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Set as active provider", style = MaterialTheme.typography.bodySmall, color = ArenaTextPrimary)
                    Switch(checked = setActive, onCheckedChange = { setActive = it })
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val keyInput = if (clearKey) "__CLEAR__" else apiKey
                    onSave(
                        name.ifBlank { "Custom Provider" },
                        type,
                        baseUrl,
                        keyInput,
                        modelId.ifBlank { "arena-auto" },
                        ctxWindow.toIntOrNull() ?: 128000,
                        maxOut.toIntOrNull() ?: 4096,
                        temp,
                        topP,
                        streaming,
                        setActive
                    )
                    onDismiss()
                },
                colors = ButtonDefaults.buttonColors(containerColor = ArenaAccent, contentColor = ArenaOnAccent)
            ) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
fun PassphraseDialog(
    title: String,
    description: String,
    confirmLabel: String,
    allowBlank: Boolean,
    onConfirm: (String?) -> Unit,
    onDismiss: () -> Unit
) {
    var phrase by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ArenaPrimarySurface,
        title = { Text(title, color = ArenaTextPrimary) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(description, style = MaterialTheme.typography.bodySmall, color = ArenaTextSecondary)
                OutlinedTextField(
                    value = phrase,
                    onValueChange = { phrase = it },
                    label = { Text("Passphrase") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onConfirm(phrase.ifBlank { null })
                    onDismiss()
                },
                enabled = allowBlank || phrase.length >= 6,
                colors = ButtonDefaults.buttonColors(containerColor = ArenaAccent, contentColor = ArenaOnAccent)
            ) { Text(confirmLabel) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
