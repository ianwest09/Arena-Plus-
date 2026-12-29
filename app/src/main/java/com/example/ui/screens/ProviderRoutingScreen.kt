package com.example.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.local.ProviderEntity
import com.example.domain.SystemPersonaPresets
import com.example.ui.ArenaViewModel
import com.example.ui.components.*
import com.example.ui.navigation.ArenaDestination
import com.example.ui.theme.*
import kotlin.math.roundToInt

private fun providerFamilyColor(providerType: String): Color = when (providerType) {
    "FIREBASE_AI_LOGIC" -> ArenaAccent
    "ANTHROPIC" -> ArenaPurple
    "LOCAL_NETWORK" -> ArenaInfo
    else -> ArenaSuccess
}

private fun providerFamilyIcon(providerType: String): ImageVector = when (providerType) {
    "FIREBASE_AI_LOGIC" -> Icons.Rounded.AutoAwesome
    "ANTHROPIC" -> Icons.Rounded.Psychology
    "LOCAL_NETWORK" -> Icons.Rounded.Router
    else -> Icons.Rounded.Bolt
}

private fun formatContextLabel(tokens: Int): String = when {
    tokens >= 1_000_000 -> "${tokens / 1_000_000}M"
    tokens >= 1_000 -> "${tokens / 1_000}K"
    else -> tokens.toString()
}

@Composable
fun ProviderRoutingScreen(
    viewModel: ArenaViewModel,
    modifier: Modifier = Modifier
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val prefs by viewModel.preferences.collectAsStateWithLifecycle()
    val providers by viewModel.providers.collectAsStateWithLifecycle()
    val haptics = LocalHapticFeedback.current

    val geminiProvider = remember(providers) {
        providers.firstOrNull { it.providerType == "FIREBASE_AI_LOGIC" }
    }
    val openAiProvider = remember(providers) {
        providers.firstOrNull { it.id == "prov_openai" }
            ?: providers.firstOrNull { it.providerType == "OPENAI_COMPATIBLE" && it.name.contains("OpenAI", ignoreCase = true) }
    }
    val anthropicProvider = remember(providers) {
        providers.firstOrNull { it.providerType == "ANTHROPIC" }
    }
    val primaryIds = remember(geminiProvider, openAiProvider, anthropicProvider) {
        listOfNotNull(geminiProvider?.id, openAiProvider?.id, anthropicProvider?.id).toSet()
    }
    val secondaryProviders = remember(providers, primaryIds) {
        providers.filterNot { it.id in primaryIds }
    }

    val activeProvider = remember(providers) {
        providers.firstOrNull { it.isActive } ?: providers.firstOrNull()
    }
    var selectedProviderId by remember(providers) {
        mutableStateOf(activeProvider?.id ?: geminiProvider?.id ?: providers.firstOrNull()?.id.orEmpty())
    }
    val selectedProvider = remember(providers, selectedProviderId, activeProvider) {
        providers.firstOrNull { it.id == selectedProviderId } ?: activeProvider
    }

    val selectedPrimaryIndex = remember(selectedProvider?.id, geminiProvider?.id, openAiProvider?.id, anthropicProvider?.id) {
        when (selectedProvider?.id) {
            geminiProvider?.id -> 0
            openAiProvider?.id -> 1
            anthropicProvider?.id -> 2
            else -> -1
        }
    }

    val providerIndexMap = remember(geminiProvider?.id, openAiProvider?.id, anthropicProvider?.id, secondaryProviders) {
        buildMap {
            geminiProvider?.id?.let { put(it, 0) }
            openAiProvider?.id?.let { put(it, 1) }
            anthropicProvider?.id?.let { put(it, 2) }
            secondaryProviders.forEachIndexed { idx, p -> put(p.id, 3 + idx) }
        }
    }

    val selectProviderWithHaptic: (String) -> Unit = { targetId ->
        if (targetId != selectedProviderId) {
            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            selectedProviderId = targetId
        }
    }

    val taskRunnerRouteLabel = remember(prefs.agentTaskProviderId, providers, activeProvider) {
        if (prefs.agentTaskProviderId.isBlank()) {
            "Matches active route (${activeProvider?.name ?: "None"})"
        } else {
            providers.firstOrNull { it.id == prefs.agentTaskProviderId }?.let { "${it.name} • ${it.modelId}" }
                ?: "Matches active route"
        }
    }

    LazyColumn(
        modifier = modifier.fillMaxSize().background(ArenaBackground),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            SectionHeader(
                title = "Multi-Provider Routing",
                subtitle = "Toggle Gemini, OpenAI, and Anthropic backends with custom model parameters",
                actionLabel = "Settings",
                onAction = { viewModel.navigateTo(ArenaDestination.SETTINGS) }
            )
        }

        // Primary 3-backend selector cards: Gemini | OpenAI | Anthropic with gliding spring indicator
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    BackendTile(
                        label = "Gemini",
                        subtitle = "App Check",
                        provider = geminiProvider,
                        selected = selectedProvider?.id == geminiProvider?.id,
                        accent = ArenaAccent,
                        icon = Icons.Rounded.AutoAwesome,
                        modifier = Modifier.weight(1f).testTag("routing_tab_gemini"),
                        onClick = { geminiProvider?.let { selectProviderWithHaptic(it.id) } }
                    )
                    BackendTile(
                        label = "OpenAI",
                        subtitle = if (openAiProvider?.encryptedApiKey?.isNotBlank() == true) "Key saved" else "Key needed",
                        provider = openAiProvider,
                        selected = selectedProvider?.id == openAiProvider?.id,
                        accent = ArenaSuccess,
                        icon = Icons.Rounded.Bolt,
                        modifier = Modifier.weight(1f).testTag("routing_tab_openai"),
                        onClick = { openAiProvider?.let { selectProviderWithHaptic(it.id) } }
                    )
                    BackendTile(
                        label = "Anthropic",
                        subtitle = if (anthropicProvider?.encryptedApiKey?.isNotBlank() == true) "Key saved" else "Key needed",
                        provider = anthropicProvider,
                        selected = selectedProvider?.id == anthropicProvider?.id,
                        accent = ArenaPurple,
                        icon = Icons.Rounded.Psychology,
                        modifier = Modifier.weight(1f).testTag("routing_tab_anthropic"),
                        onClick = { anthropicProvider?.let { selectProviderWithHaptic(it.id) } }
                    )
                }

                BoxWithConstraints(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(4.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(ArenaBorder.copy(alpha = 0.35f))
                ) {
                    val segmentGap = 8.dp
                    val segmentWidth = ((maxWidth - segmentGap * 2) / 3f).coerceAtLeast(0.dp)
                    val targetOffset = (segmentWidth + segmentGap) * selectedPrimaryIndex.coerceAtLeast(0)
                    val indicatorOffset by animateDpAsState(
                        targetValue = targetOffset,
                        animationSpec = spring(
                            dampingRatio = Spring.DampingRatioMediumBouncy,
                            stiffness = Spring.StiffnessMedium
                        ),
                        label = "providerIndicatorOffset"
                    )
                    val indicatorColor by animateColorAsState(
                        targetValue = when (selectedPrimaryIndex) {
                            0 -> ArenaAccent
                            1 -> ArenaSuccess
                            2 -> ArenaPurple
                            else -> Color.Transparent
                        },
                        animationSpec = spring(
                            dampingRatio = Spring.DampingRatioNoBouncy,
                            stiffness = Spring.StiffnessMediumLow
                        ),
                        label = "providerIndicatorColor"
                    )
                    val indicatorAlpha by animateFloatAsState(
                        targetValue = if (selectedPrimaryIndex >= 0) 1f else 0f,
                        animationSpec = spring(stiffness = Spring.StiffnessMedium),
                        label = "providerIndicatorAlpha"
                    )
                    Box(
                        modifier = Modifier
                            .offset(x = indicatorOffset)
                            .width(segmentWidth)
                            .fillMaxHeight()
                            .graphicsLayer { alpha = indicatorAlpha }
                            .clip(RoundedCornerShape(2.dp))
                            .background(indicatorColor)
                    )
                }
            }
        }

        // Additional configured endpoints (Arena.ai, OpenRouter, LAN, custom)
        if (secondaryProviders.isNotEmpty()) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Other:", style = MaterialTheme.typography.labelSmall, color = ArenaTextTertiary)
                    secondaryProviders.forEach { p ->
                        FilterChip(
                            selected = selectedProvider?.id == p.id,
                            onClick = { selectProviderWithHaptic(p.id) },
                            label = {
                                Text(
                                    if (p.isActive) "● ${p.name}" else p.name,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        )
                    }
                }
            }
        }

        // Selected backend configuration card with directional spring AnimatedContent
        if (selectedProvider != null) {
            item {
                AnimatedContent(
                    targetState = selectedProvider,
                    contentKey = { it.id },
                    transitionSpec = {
                        val initialIdx = providerIndexMap[initialState.id] ?: 0
                        val targetIdx = providerIndexMap[targetState.id] ?: 0
                        val forward = targetIdx >= initialIdx
                        val slideSpring = spring<IntOffset>(
                            dampingRatio = Spring.DampingRatioNoBouncy,
                            stiffness = Spring.StiffnessMediumLow
                        )
                        val fadeSpring = spring<Float>(stiffness = Spring.StiffnessMediumLow)
                        if (forward) {
                            (slideInHorizontally(animationSpec = slideSpring) { width -> width / 4 } +
                                fadeIn(animationSpec = fadeSpring)) togetherWith
                                (slideOutHorizontally(animationSpec = slideSpring) { width -> -width / 4 } +
                                    fadeOut(animationSpec = fadeSpring))
                        } else {
                            (slideInHorizontally(animationSpec = slideSpring) { width -> -width / 4 } +
                                fadeIn(animationSpec = fadeSpring)) togetherWith
                                (slideOutHorizontally(animationSpec = slideSpring) { width -> width / 4 } +
                                    fadeOut(animationSpec = fadeSpring))
                        }
                    },
                    label = "providerConfigTransition"
                ) { targetProvider ->
                    ProviderConfigCard(
                        provider = targetProvider,
                        viewModel = viewModel,
                        isTestingProvider = uiState.isTestingProvider,
                        providerTestMessage = uiState.providerTestMessage
                    )
                }
            }
        }

        // Global System Instructions & Persona Presets card
        item {
            val customPersonas = remember(prefs.customPersonaPresetsJson) {
                SystemPersonaPresets.parseCustomPresets(prefs.customPersonaPresetsJson)
            }
            PersonaInstructionsCard(
                enabled = prefs.globalInstructionsEnabled,
                activePresetId = prefs.activePersonaPresetId,
                customInstructions = prefs.globalSystemInstructions,
                customPresets = customPersonas,
                onToggleEnabled = viewModel::setGlobalInstructionsEnabled,
                onSelectPreset = { id, _ -> viewModel.selectPersonaPreset(id) },
                onSaveInstructions = viewModel::saveGlobalInstructions,
                onCreateCustomPreset = viewModel::createCustomPersonaPreset,
                onDeleteCustomPreset = viewModel::deleteCustomPersonaPreset
            )
        }

        // Autonomous Routing Policy card
        item {
            ArenaCard {
                Text("Routing Policy & Fallback", style = MaterialTheme.typography.titleMedium, color = ArenaTextPrimary)
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    "Autonomous Task Runner route: $taskRunnerRouteLabel",
                    style = MaterialTheme.typography.bodySmall,
                    color = ArenaAccent
                )
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    FilterChip(
                        selected = prefs.agentTaskProviderId.isBlank(),
                        onClick = {
                            if (prefs.agentTaskProviderId.isNotBlank()) {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            }
                            viewModel.setAgentTaskProviderId("")
                        },
                        label = { Text("Follow Active") }
                    )
                    providers.forEach { p ->
                        FilterChip(
                            selected = prefs.agentTaskProviderId == p.id,
                            onClick = {
                                if (prefs.agentTaskProviderId != p.id) {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                }
                                viewModel.setAgentTaskProviderId(p.id)
                            },
                            label = {
                                Text(
                                    when (p.providerType) {
                                        "FIREBASE_AI_LOGIC" -> "Gemini"
                                        "ANTHROPIC" -> "Anthropic"
                                        else -> p.name.substringBefore(" ")
                                    }
                                )
                            }
                        )
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
                HorizontalDivider(color = ArenaBorder.copy(alpha = 0.5f))
                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                        Text("Auto-fallback to Gemini", style = MaterialTheme.typography.bodyMedium, color = ArenaTextPrimary)
                        Text(
                            "If OpenAI or Anthropic fails during an agent run, retry automatically via Firebase AI Logic.",
                            style = MaterialTheme.typography.bodySmall,
                            color = ArenaTextSecondary
                        )
                    }
                    Switch(
                        checked = prefs.routingAutoFallbackGemini,
                        onCheckedChange = {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            viewModel.setRoutingAutoFallbackGemini(it)
                        },
                        modifier = Modifier.testTag("routing_fallback_switch")
                    )
                }
            }
        }

        item { Spacer(modifier = Modifier.height(20.dp)) }
    }
}

@Composable
private fun ProviderConfigCard(
    provider: ProviderEntity,
    viewModel: ArenaViewModel,
    isTestingProvider: Boolean,
    providerTestMessage: String
) {
    val haptics = LocalHapticFeedback.current
    val isGemini = provider.providerType == "FIREBASE_AI_LOGIC"
    val isAnthropic = provider.providerType == "ANTHROPIC"
    val isLocal = provider.providerType == "LOCAL_NETWORK"
    val isReady = viewModel.isProviderReady(provider)
    val accent = providerFamilyColor(provider.providerType)

    var baseUrl by remember(provider.id) { mutableStateOf(provider.baseUrl) }
    var apiKeyInput by remember(provider.id) { mutableStateOf("") }
    var clearStoredKey by remember(provider.id) { mutableStateOf(false) }
    var modelId by remember(provider.id) { mutableStateOf(provider.modelId) }
    var contextWindow by remember(provider.id) { mutableIntStateOf(provider.contextWindow) }
    var maxOutputTokens by remember(provider.id) { mutableIntStateOf(provider.maxOutputTokens) }
    var temperature by remember(provider.id) { mutableFloatStateOf(provider.temperature) }
    var topP by remember(provider.id) { mutableFloatStateOf(provider.topP) }
    var streamingEnabled by remember(provider.id) { mutableStateOf(provider.streamingEnabled) }

    val availableModels = remember(provider.availableModelsCsv, provider.modelId) {
        provider.availableModelsCsv
            .split(",")
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .distinct()
            .ifEmpty { listOf(provider.modelId) }
    }

    val maskedKey = remember(provider.encryptedApiKey) {
        if (provider.encryptedApiKey.isBlank()) "Not set"
        else viewModel.vault.maskKey(viewModel.vault.decryptSecret(provider.encryptedApiKey))
    }

    ArenaCard(borderColor = accent.copy(alpha = 0.55f)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Top
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f)
            ) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = accent.copy(alpha = 0.16f),
                    modifier = Modifier.size(40.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            providerFamilyIcon(provider.providerType),
                            contentDescription = null,
                            tint = accent,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
                Column {
                    Text(provider.name, style = MaterialTheme.typography.titleMedium, color = ArenaTextPrimary)
                    Text(
                        when {
                            isGemini -> "Firebase AI Logic • No API key needed"
                            isAnthropic -> "Anthropic Messages API v2023-06-01"
                            isLocal -> "Local network OpenAI-compatible server"
                            else -> "OpenAI-compatible REST / SSE API"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = ArenaTextSecondary
                    )
                }
            }
            StatusPill(
                label = when {
                    provider.isActive -> "Active Route"
                    isGemini -> "App Check"
                    isReady -> "Ready"
                    else -> "Key Needed"
                },
                color = if (provider.isActive || isReady) ArenaSuccess else ArenaWarning,
                backgroundColor = if (provider.isActive || isReady) ArenaSuccessContainer else ArenaWarningContainer
            )
        }

        Spacer(modifier = Modifier.height(12.dp))
        HorizontalDivider(color = ArenaBorder.copy(alpha = 0.6f))
        Spacer(modifier = Modifier.height(12.dp))

        if (isGemini) {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = ArenaAccentContainer.copy(alpha = 0.55f),
                border = BorderStroke(1.dp, ArenaAccent.copy(alpha = 0.35f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Rounded.VerifiedUser, contentDescription = null, tint = ArenaAccent, modifier = Modifier.size(20.dp))
                    Text(
                        "Authenticated automatically with Firebase App Check. Your API traffic stays encrypted with no key required.",
                        style = MaterialTheme.typography.bodySmall,
                        color = ArenaTextPrimary
                    )
                }
            }
        } else {
            if (provider.providerType == "ARENA_API") {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = ArenaSuccessContainer.copy(alpha = 0.55f),
                    border = BorderStroke(1.dp, ArenaSuccess.copy(alpha = 0.4f)),
                    modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Rounded.Public, contentDescription = null, tint = ArenaSuccess, modifier = Modifier.size(18.dp))
                            Text(
                                "Use Arena.ai FREE (no API key)",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = ArenaTextPrimary
                            )
                        }
                        Text(
                            "Arena.ai does not offer a free public REST inference API. Open the built-in Free Hub for live blind battles and the public Elo leaderboard.",
                            style = MaterialTheme.typography.bodySmall,
                            color = ArenaTextSecondary
                        )
                        Button(
                            onClick = {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                viewModel.navigateTo(ArenaDestination.ARENA_WEB)
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = ArenaSuccess, contentColor = ArenaBackground),
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("routing_open_arena_free_btn")
                        ) {
                            Icon(Icons.Rounded.Public, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Open Free Arena.ai Hub")
                        }
                    }
                }
            }
            OutlinedTextField(
                value = baseUrl,
                onValueChange = { baseUrl = it },
                label = { Text(if (isAnthropic) "Anthropic Base URL" else "API Base URL") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("routing_base_url_input")
            )
            Spacer(modifier = Modifier.height(8.dp))
            OutlinedTextField(
                value = apiKeyInput,
                onValueChange = {
                    apiKeyInput = it
                    if (it.isNotBlank()) clearStoredKey = false
                },
                label = {
                    Text(
                        if (provider.encryptedApiKey.isNotBlank()) "Replace API Key ($maskedKey)"
                        else "API Key (encrypted via Keystore)"
                    )
                },
                visualTransformation = PasswordVisualTransformation(),
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("routing_api_key_input")
            )
            if (provider.encryptedApiKey.isNotBlank()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(top = 4.dp)
                ) {
                    Checkbox(
                        checked = clearStoredKey,
                        onCheckedChange = {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            clearStoredKey = it
                            if (it) apiKeyInput = ""
                        }
                    )
                    Text("Remove stored encrypted API key", style = MaterialTheme.typography.bodySmall, color = ArenaError)
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))
        Text("Model Selection", style = MaterialTheme.typography.labelMedium, color = ArenaTextPrimary)
        Spacer(modifier = Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            availableModels.forEach { m ->
                FilterChip(
                    selected = modelId == m,
                    onClick = {
                        if (modelId != m) {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            modelId = m
                        }
                    },
                    label = { Text(m, maxLines = 1) }
                )
            }
        }
        Spacer(modifier = Modifier.height(6.dp))
        OutlinedTextField(
            value = modelId,
            onValueChange = { modelId = it },
            label = { Text("Active / custom model ID") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().testTag("routing_model_input")
        )

        Spacer(modifier = Modifier.height(14.dp))
        Text("Generation Parameters", style = MaterialTheme.typography.labelMedium, color = ArenaTextPrimary)
        Spacer(modifier = Modifier.height(8.dp))

        val tempMax = if (isAnthropic) 1.0f else 2.0f
        val clampedTemp = temperature.coerceIn(0f, tempMax)
        ParameterSliderRow(
            label = "Temperature",
            valueLabel = String.format("%.2f", clampedTemp),
            hint = if (isAnthropic) "Claude range 0.0–1.0 (lower = precise)" else "0.0 deterministic • 1.0+ creative",
            value = clampedTemp,
            range = 0f..tempMax,
            onValueChange = { temperature = it }
        )

        Spacer(modifier = Modifier.height(8.dp))
        ParameterSliderRow(
            label = "Top-p",
            valueLabel = if (isAnthropic) "Auto" else String.format("%.2f", topP),
            hint = if (isAnthropic) "Omitted on Anthropic Messages requests to avoid conflicts with temperature" else "Nucleus sampling cutoff",
            value = topP,
            range = 0.05f..1.0f,
            enabled = !isAnthropic,
            onValueChange = { topP = it }
        )

        Spacer(modifier = Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Max Output Tokens", style = MaterialTheme.typography.bodySmall, color = ArenaTextPrimary)
            StatusPill("$maxOutputTokens tok", accent, accent.copy(alpha = 0.14f))
        }
        Slider(
            value = maxOutputTokens.toFloat().coerceIn(256f, 32768f),
            onValueChange = { maxOutputTokens = (it / 256f).roundToInt() * 256 },
            valueRange = 256f..32768f
        )
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            listOf(1024, 2048, 4096, 8192, 16384).forEach { preset ->
                FilterChip(
                    selected = maxOutputTokens == preset,
                    onClick = {
                        if (maxOutputTokens != preset) {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            maxOutputTokens = preset
                        }
                    },
                    label = { Text("${preset / 1024}K") }
                )
            }
        }

        Spacer(modifier = Modifier.height(10.dp))
        Text(
            "Context Window: ${formatContextLabel(contextWindow)} tokens",
            style = MaterialTheme.typography.bodySmall,
            color = ArenaTextPrimary
        )
        Spacer(modifier = Modifier.height(4.dp))
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            listOf(4096, 16384, 32768, 128000, 200000, 1000000).forEach { preset ->
                FilterChip(
                    selected = contextWindow == preset,
                    onClick = {
                        if (contextWindow != preset) {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            contextWindow = preset
                        }
                    },
                    label = { Text(formatContextLabel(preset)) }
                )
            }
        }

        Spacer(modifier = Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Stream Responses (SSE)", style = MaterialTheme.typography.bodyMedium, color = ArenaTextPrimary)
                Text("Display tokens progressively as they arrive", style = MaterialTheme.typography.bodySmall, color = ArenaTextSecondary)
            }
            Switch(
                checked = streamingEnabled,
                onCheckedChange = {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    streamingEnabled = it
                }
            )
        }

        Spacer(modifier = Modifier.height(12.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(
                onClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    val keyPayload = if (clearStoredKey) "__CLEAR__" else apiKeyInput
                    viewModel.updateRoutingConfig(
                        provider = provider,
                        baseUrl = baseUrl,
                        plainApiKeyInput = keyPayload,
                        modelId = modelId,
                        contextWindow = contextWindow,
                        maxOutputTokens = maxOutputTokens,
                        temperature = clampedTemp,
                        topP = topP,
                        streamingEnabled = streamingEnabled,
                        activateRoute = true
                    )
                    apiKeyInput = ""
                    clearStoredKey = false
                },
                modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("routing_save_activate_btn"),
                colors = ButtonDefaults.buttonColors(containerColor = ArenaAccent, contentColor = ArenaOnAccent)
            ) {
                Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(if (provider.isActive) "Save Route" else "Save & Activate")
            }
            OutlinedButton(
                onClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    viewModel.testProviderConnection(provider)
                },
                enabled = !isTestingProvider,
                modifier = Modifier.heightIn(min = 48.dp).testTag("routing_test_btn")
            ) {
                Text(if (isTestingProvider) "Testing…" else "Test")
            }
        }

        AnimatedVisibility(visible = providerTestMessage.isNotBlank()) {
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = ArenaSecondarySurface,
                border = BorderStroke(1.dp, ArenaBorder),
                modifier = Modifier.fillMaxWidth().padding(top = 10.dp)
            ) {
                Text(
                    text = providerTestMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = ArenaInfo,
                    modifier = Modifier.padding(10.dp)
                )
            }
        }

        Spacer(modifier = Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            TelemetryStat("Requests", provider.requestCount.toString())
            TelemetryStat("Tokens", (provider.totalInputTokens + provider.totalOutputTokens).toString())
            TelemetryStat("Latency", if (provider.lastLatencyMs > 0) "${provider.lastLatencyMs}ms" else "—")
            TelemetryStat("Errors", provider.errorCount.toString())
        }
        Spacer(modifier = Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End
        ) {
            TextButton(
                onClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    viewModel.navigateTo(ArenaDestination.USAGE)
                },
                modifier = Modifier.heightIn(min = 48.dp).testTag("routing_usage_shortcut_btn")
            ) {
                Icon(
                    Icons.Rounded.Analytics,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text("Usage & Cost Dashboard")
            }
        }
    }
}

@Composable
private fun BackendTile(
    label: String,
    subtitle: String,
    provider: ProviderEntity?,
    selected: Boolean,
    accent: Color,
    icon: ImageVector,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val isActive = provider?.isActive == true
    val scale by animateFloatAsState(
        targetValue = if (selected) 1.03f else 0.97f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMediumLow
        ),
        label = "backendTileScale"
    )
    val containerColor by animateColorAsState(
        targetValue = if (selected) accent.copy(alpha = 0.16f) else ArenaPrimarySurface,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "backendTileContainer"
    )
    val borderColor by animateColorAsState(
        targetValue = if (selected) accent else ArenaBorder,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "backendTileBorder"
    )
    val iconTint by animateColorAsState(
        targetValue = if (selected) accent else accent.copy(alpha = 0.72f),
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "backendTileIcon"
    )
    val borderWidth by animateDpAsState(
        targetValue = if (selected) 1.5.dp else 1.dp,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "backendTileBorderWidth"
    )
    val tonalElevation by animateDpAsState(
        targetValue = if (selected) 6.dp else 0.dp,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "backendTileElevation"
    )

    Surface(
        onClick = onClick,
        modifier = modifier
            .heightIn(min = 92.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            },
        shape = RoundedCornerShape(12.dp),
        color = containerColor,
        tonalElevation = tonalElevation,
        border = BorderStroke(
            width = borderWidth,
            color = borderColor
        )
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(icon, contentDescription = label, tint = iconTint, modifier = Modifier.size(20.dp))
                AnimatedVisibility(
                    visible = isActive,
                    enter = scaleIn(
                        animationSpec = spring(
                            dampingRatio = Spring.DampingRatioMediumBouncy,
                            stiffness = Spring.StiffnessMedium
                        )
                    ) + fadeIn(),
                    exit = scaleOut() + fadeOut()
                ) {
                    Icon(
                        Icons.Rounded.CheckCircle,
                        contentDescription = "Active backend",
                        tint = ArenaSuccess,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
            Text(label, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = ArenaTextPrimary, maxLines = 1)
            Text(
                if (isActive) "Active" else subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = if (isActive) ArenaSuccess else ArenaTextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun ParameterSliderRow(
    label: String,
    valueLabel: String,
    hint: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    enabled: Boolean = true,
    onValueChange: (Float) -> Unit
) {
    Column {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(label, style = MaterialTheme.typography.bodySmall, color = if (enabled) ArenaTextPrimary else ArenaTextTertiary)
                Text(hint, style = MaterialTheme.typography.labelSmall, color = ArenaTextTertiary)
            }
            Text(
                valueLabel,
                style = MaterialTheme.typography.labelMedium,
                color = if (enabled) ArenaAccent else ArenaTextTertiary,
                fontWeight = FontWeight.SemiBold
            )
        }
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onValueChange,
            valueRange = range,
            enabled = enabled
        )
    }
}

@Composable
private fun TelemetryStat(label: String, value: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = ArenaTextPrimary)
        Text(label, style = MaterialTheme.typography.labelSmall, color = ArenaTextTertiary)
    }
}
