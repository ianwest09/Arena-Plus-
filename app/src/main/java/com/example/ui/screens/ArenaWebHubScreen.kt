package com.example.ui.screens

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.network.ArenaAiLeaderboardClient
import com.example.network.ArenaLeaderboardCategory
import com.example.network.ArenaLeaderboardEntry
import com.example.network.ArenaLeaderboardSnapshot
import com.example.ui.ArenaViewModel
import com.example.ui.components.ArenaCard
import com.example.ui.components.EmptyStatePanel
import com.example.ui.components.StatusPill
import com.example.ui.components.copyToClipboard
import com.example.ui.components.formatTimestamp
import com.example.ui.theme.*
import kotlinx.coroutines.launch
import java.util.Locale

private enum class ArenaHubTab(val label: String) {
    WEB("Live Web (Free)"),
    LEADERBOARD("Elo Leaderboard")
}

@Composable
fun ArenaWebHubScreen(
    viewModel: ArenaViewModel,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val messages by viewModel.activeMessages.collectAsStateWithLifecycle()
    val lastUserPrompt = remember(messages) {
        messages.lastOrNull { it.role == "user" && it.content.isNotBlank() }?.content.orEmpty()
    }

    var selectedTab by remember { mutableStateOf(ArenaHubTab.WEB) }
    var currentUrl by remember { mutableStateOf(ArenaAiLeaderboardClient.ARENA_WEB_HOME_URL) }
    var webProgress by remember { mutableIntStateOf(0) }
    var isWebLoading by remember { mutableStateOf(false) }
    var canGoBack by remember { mutableStateOf(false) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }

    val leaderboardClient = remember(context) { ArenaAiLeaderboardClient(context.applicationContext) }
    var selectedCategory by remember { mutableStateOf(ArenaLeaderboardCategory.TEXT) }
    var leaderboardSnapshot by remember { mutableStateOf<ArenaLeaderboardSnapshot?>(null) }
    var isLoadingLeaderboard by remember { mutableStateOf(false) }
    var leaderboardError by remember { mutableStateOf<String?>(null) }
    var searchQuery by remember { mutableStateOf("") }

    fun refreshLeaderboard(cat: ArenaLeaderboardCategory) {
        scope.launch {
            isLoadingLeaderboard = true
            leaderboardError = null
            leaderboardClient.fetchLeaderboard(cat)
                .onSuccess { snapshot ->
                    leaderboardSnapshot = snapshot
                }
                .onFailure { err ->
                    leaderboardError = err.message ?: "Unable to fetch public leaderboard."
                }
            isLoadingLeaderboard = false
        }
    }

    LaunchedEffect(selectedTab, selectedCategory) {
        if (selectedTab == ArenaHubTab.LEADERBOARD &&
            (leaderboardSnapshot == null || leaderboardSnapshot?.category != selectedCategory.apiName)
        ) {
            refreshLeaderboard(selectedCategory)
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            webViewRef?.destroy()
            webViewRef = null
        }
    }

    BackHandler(enabled = selectedTab == ArenaHubTab.WEB && canGoBack) {
        webViewRef?.goBack()
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(ArenaBackground)
    ) {
        // Free integration banner + Tab switcher
        Surface(
            color = ArenaPrimarySurface,
            border = BorderStroke(1.dp, ArenaBorder),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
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
                            label = "100% Free • No API Key",
                            color = ArenaSuccess,
                            backgroundColor = ArenaSuccessContainer,
                            icon = Icons.Rounded.Public
                        )
                        Text(
                            text = "Arena.ai Hub",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = ArenaTextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (lastUserPrompt.isNotBlank()) {
                        TextButton(
                            onClick = {
                                copyToClipboard(context, "Arena.ai Prompt", lastUserPrompt)
                                viewModel.postMessage("Copied last chat prompt — paste into Arena.ai battle")
                            },
                            modifier = Modifier.testTag("arena_hub_copy_prompt_btn")
                        ) {
                            Icon(Icons.Outlined.ContentCopy, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Copy Prompt", style = MaterialTheme.typography.labelMedium, color = ArenaAccent)
                        }
                    }
                }

                // Info note explaining zero-cost architecture honestly
                Text(
                    text = "Arena.ai does not provide a free public inference API. Use their free web battles directly below or browse the public Elo leaderboard.",
                    style = MaterialTheme.typography.labelSmall,
                    color = ArenaTextSecondary
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ArenaHubTab.entries.forEach { tab ->
                        val active = selectedTab == tab
                        FilterChip(
                            selected = active,
                            onClick = { selectedTab = tab },
                            label = { Text(tab.label, maxLines = 1) },
                            leadingIcon = {
                                Icon(
                                    if (tab == ArenaHubTab.WEB) Icons.Rounded.Language else Icons.Rounded.Leaderboard,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = ArenaAccentContainer,
                                selectedLabelColor = ArenaAccent,
                                selectedLeadingIconColor = ArenaAccent
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("arena_hub_tab_${tab.name.lowercase()}")
                        )
                    }
                }
            }
        }

        if (selectedTab == ArenaHubTab.WEB) {
            ArenaWebBrowserPane(
                currentUrl = currentUrl,
                progress = webProgress,
                isLoading = isWebLoading,
                canGoBack = canGoBack,
                onUrlSelect = { url ->
                    currentUrl = url
                    webViewRef?.loadUrl(url)
                },
                onBack = { webViewRef?.goBack() },
                onReload = { webViewRef?.reload() },
                onOpenExternal = {
                    val target = webViewRef?.url?.takeIf { it.startsWith("https://") } ?: currentUrl
                    runCatching {
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(target)))
                    }.onFailure {
                        viewModel.postMessage("No browser available to open link.")
                    }
                },
                onWebViewReady = { webViewRef = it },
                onProgressChanged = { p ->
                    webProgress = p
                    isWebLoading = p in 1..99
                },
                onNavigationStateChanged = { url, back ->
                    if (!url.isNullOrBlank()) currentUrl = url
                    canGoBack = back
                },
                onExternalLinkRequested = { uri ->
                    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, uri)) }
                },
                modifier = Modifier.weight(1f)
            )
        } else {
            ArenaLeaderboardPane(
                selectedCategory = selectedCategory,
                onSelectCategory = { selectedCategory = it },
                snapshot = leaderboardSnapshot,
                isLoading = isLoadingLeaderboard,
                errorMessage = leaderboardError,
                searchQuery = searchQuery,
                onSearchChange = { searchQuery = it },
                onRefresh = { refreshLeaderboard(selectedCategory) },
                onCopyModelId = { modelName ->
                    copyToClipboard(context, "Model ID", modelName)
                    viewModel.postMessage("Copied $modelName")
                },
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun ArenaWebBrowserPane(
    currentUrl: String,
    progress: Int,
    isLoading: Boolean,
    canGoBack: Boolean,
    onUrlSelect: (String) -> Unit,
    onBack: () -> Unit,
    onReload: () -> Unit,
    onOpenExternal: () -> Unit,
    onWebViewReady: (WebView) -> Unit,
    onProgressChanged: (Int) -> Unit,
    onNavigationStateChanged: (String?, Boolean) -> Unit,
    onExternalLinkRequested: (Uri) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier.fillMaxWidth()) {
        // Quick navigation strip
        Surface(
            color = ArenaSecondarySurface,
            border = BorderStroke(1.dp, ArenaBorder.copy(alpha = 0.7f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBack, enabled = canGoBack) {
                    Icon(
                        Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "Back",
                        tint = if (canGoBack) ArenaTextPrimary else ArenaTextTertiary
                    )
                }
                IconButton(onClick = onReload, modifier = Modifier.testTag("arena_web_reload_btn")) {
                    Icon(Icons.Rounded.Refresh, contentDescription = "Reload page", tint = ArenaTextPrimary)
                }
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val shortcuts = listOf(
                        "arena.ai" to ArenaAiLeaderboardClient.ARENA_WEB_HOME_URL,
                        "lmarena.ai" to ArenaAiLeaderboardClient.LMARENA_MIRROR_URL,
                        "Board" to ArenaAiLeaderboardClient.ARENA_LEADERBOARD_WEB_URL
                    )
                    shortcuts.forEach { (label, url) ->
                        val active = currentUrl.startsWith(url.removeSuffix("/"))
                        AssistChip(
                            onClick = { onUrlSelect(url) },
                            label = {
                                Text(
                                    label,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (active) ArenaAccent else ArenaTextSecondary
                                )
                            }
                        )
                    }
                }
                IconButton(onClick = onOpenExternal, modifier = Modifier.testTag("arena_web_open_external_btn")) {
                    Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = "Open in browser", tint = ArenaAccent)
                }
            }
        }

        AnimatedVisibility(visible = isLoading) {
            LinearProgressIndicator(
                progress = { (progress / 100f).coerceIn(0.05f, 1f) },
                color = ArenaAccent,
                trackColor = ArenaPrimarySurface,
                modifier = Modifier.fillMaxWidth().height(2.5.dp)
            )
        }

        AndroidView(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .testTag("arena_webview"),
            factory = { ctx ->
                WebView(ctx).apply {
                    settings.apply {
                        javaScriptEnabled = true
                        domStorageEnabled = true
                        databaseEnabled = false
                        allowFileAccess = false
                        allowContentAccess = false
                        mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                        setSupportZoom(true)
                        builtInZoomControls = true
                        displayZoomControls = false
                        loadWithOverviewMode = true
                        useWideViewPort = true
                    }
                    CookieManager.getInstance().setAcceptCookie(true)
                    CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)

                    webChromeClient = object : WebChromeClient() {
                        override fun onProgressChanged(view: WebView?, newProgress: Int) {
                            onProgressChanged(newProgress)
                        }
                    }

                    webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(
                            view: WebView?,
                            request: WebResourceRequest?
                        ): Boolean {
                            val uri = request?.url ?: return false
                            if (!uri.scheme.equals("https", ignoreCase = true)) {
                                return true
                            }
                            return if (ArenaAiLeaderboardClient.isAllowedArenaHost(uri.host)) {
                                false
                            } else {
                                onExternalLinkRequested(uri)
                                true
                            }
                        }

                        override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                            onNavigationStateChanged(url, view?.canGoBack() == true)
                        }

                        override fun onPageFinished(view: WebView?, url: String?) {
                            onNavigationStateChanged(url, view?.canGoBack() == true)
                            onProgressChanged(100)
                        }
                    }

                    onWebViewReady(this)
                    loadUrl(currentUrl)
                }
            }
        )
    }
}

@Composable
private fun ArenaLeaderboardPane(
    selectedCategory: ArenaLeaderboardCategory,
    onSelectCategory: (ArenaLeaderboardCategory) -> Unit,
    snapshot: ArenaLeaderboardSnapshot?,
    isLoading: Boolean,
    errorMessage: String?,
    searchQuery: String,
    onSearchChange: (String) -> Unit,
    onRefresh: () -> Unit,
    onCopyModelId: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val filteredEntries = remember(snapshot, searchQuery) {
        val entries = snapshot?.entries.orEmpty()
        val q = searchQuery.trim().lowercase()
        if (q.isEmpty()) entries
        else entries.filter {
            it.modelName.lowercase().contains(q) ||
                it.organization.lowercase().contains(q) ||
                it.license.lowercase().contains(q)
        }
    }

    LazyColumn(
        modifier = modifier
            .fillMaxWidth()
            .background(ArenaBackground),
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                ArenaLeaderboardCategory.entries.forEach { cat ->
                    FilterChip(
                        selected = selectedCategory == cat,
                        onClick = { onSelectCategory(cat) },
                        label = { Text(cat.label) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = ArenaAccentContainer,
                            selectedLabelColor = ArenaAccent
                        )
                    )
                }
                IconButton(onClick = onRefresh, enabled = !isLoading, modifier = Modifier.testTag("arena_leaderboard_refresh_btn")) {
                    Icon(Icons.Rounded.Refresh, contentDescription = "Refresh leaderboard", tint = ArenaAccent)
                }
            }
        }

        item {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = onSearchChange,
                placeholder = { Text("Filter models or providers…") },
                leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null, modifier = Modifier.size(18.dp)) },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(onClick = { onSearchChange("") }) {
                            Icon(Icons.Outlined.Close, contentDescription = "Clear search")
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth().testTag("arena_leaderboard_search")
            )
        }

        snapshot?.let { snap ->
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "${snap.sourceLabel}${if (snap.fromCache) " (cached offline)" else ""}",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (snap.fromCache) ArenaWarning else ArenaTextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = formatTimestamp(snap.fetchedAtMs),
                        style = MaterialTheme.typography.labelSmall,
                        color = ArenaTextTertiary
                    )
                }
            }
        }

        when {
            isLoading && snapshot == null -> {
                item {
                    Box(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 48.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            CircularProgressIndicator(color = ArenaAccent)
                            Text("Fetching free Arena.ai Elo rankings…", style = MaterialTheme.typography.bodySmall, color = ArenaTextSecondary)
                        }
                    }
                }
            }
            errorMessage != null && snapshot == null -> {
                item {
                    EmptyStatePanel(
                        icon = Icons.Outlined.CloudOff,
                        title = "Leaderboard unavailable",
                        description = errorMessage,
                        actionLabel = "Retry",
                        onAction = onRefresh
                    )
                }
            }
            filteredEntries.isEmpty() -> {
                item {
                    EmptyStatePanel(
                        icon = Icons.Outlined.SearchOff,
                        title = "No models match",
                        description = "Try clearing the filter or switching leaderboard categories."
                    )
                }
            }
            else -> {
                items(filteredEntries, key = { "${it.rank}_${it.modelName}" }) { entry ->
                    LeaderboardEntryCard(entry = entry, onCopy = { onCopyModelId(entry.modelName) })
                }
            }
        }

        item { Spacer(modifier = Modifier.height(16.dp)) }
    }
}

@Composable
private fun LeaderboardEntryCard(
    entry: ArenaLeaderboardEntry,
    onCopy: () -> Unit
) {
    val rankColor = when (entry.rank) {
        1 -> ArenaWarning
        2 -> ArenaTextPrimary
        3 -> ArenaInfo
        else -> ArenaTextSecondary
    }
    ArenaCard(onClick = onCopy) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(if (entry.rank <= 3) rankColor.copy(alpha = 0.16f) else ArenaSecondarySurface)
            ) {
                Text(
                    text = "#${entry.rank}",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = rankColor
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = entry.modelName,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = ArenaTextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val meta = listOfNotNull(
                    entry.organization.takeIf { it.isNotBlank() },
                    entry.votes.takeIf { it > 0L }?.let { "${String.format(Locale.US, "%,d", it)} votes" },
                    entry.license.takeIf { it.isNotBlank() }
                ).joinToString(" • ")
                if (meta.isNotBlank()) {
                    Text(
                        text = meta,
                        style = MaterialTheme.typography.labelSmall,
                        color = ArenaTextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = if (entry.rating > 0.0) String.format(Locale.US, "%.0f", entry.rating) else "—",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = ArenaAccent
                )
                if (entry.confidenceInterval.isNotBlank()) {
                    Text(
                        text = entry.confidenceInterval,
                        style = MaterialTheme.typography.labelSmall,
                        color = ArenaTextTertiary
                    )
                }
            }
        }
    }
}
