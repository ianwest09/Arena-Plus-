package com.example

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.speech.RecognizerIntent
import androidx.core.content.ContextCompat
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.firebase.FirestoreSyncRepository
import com.example.firebase.FirestoreSyncViewModel
import com.example.firebase.authStateFlow
import com.example.firebase.configureAppCheck
import com.example.firebase.signOut
import com.example.domain.ChatExportBundle
import com.example.domain.ChatExportFormat
import com.example.domain.DocumentComparisonReport
import com.example.domain.DocumentExportBundle
import com.example.ui.ArenaViewModel
import com.example.ui.components.StatusPill
import com.example.ui.components.TtsPlaybackBar
import com.example.ui.components.TtsVoiceAndSpeedDialog
import com.example.ui.navigation.ArenaDestination
import com.example.ui.screens.*
import com.example.ui.theme.*
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        configureAppCheck(this, intent)
        enableEdgeToEdge()
        setContent {
            val arenaViewModel: ArenaViewModel = viewModel()
            val prefs by arenaViewModel.preferences.collectAsStateWithLifecycle()
            ArenaStudioTheme(colorTheme = prefs.colorTheme) {
                ArenaAuthGate()
            }
        }
    }
}

@Composable
fun ArenaAuthGate() {
    val context = LocalContext.current
    val credentialManager = remember(context) { CredentialManager.create(context) }
    val authScope = rememberCoroutineScope()
    val currentUser by Firebase.auth.authStateFlow()
        .collectAsStateWithLifecycle(initialValue = Firebase.auth.currentUser)

    val user = currentUser
    if (user == null) {
        AuthScreen(onAuthSuccess = {})
    } else {
        key(user.uid) {
            val displayName = user.displayName?.takeIf { it.isNotBlank() }
                ?: user.email?.substringBefore('@')
                ?: "Arena User"
            val syncViewModel: FirestoreSyncViewModel = viewModel(
                key = user.uid,
                factory = viewModelFactory {
                    initializer {
                        val app = checkNotNull(this[APPLICATION_KEY]) {
                            "APPLICATION_KEY missing from CreationExtras"
                        }
                        val databaseId = app.getString(R.string.firestore_database_id)
                        val firestore = FirebaseFirestore.getInstance(databaseId)
                        val appContainer = (app as ArenaStudioApp).container
                        FirestoreSyncViewModel(
                            repository = FirestoreSyncRepository(firestore, appContainer.database),
                            currentUserId = user.uid,
                            displayName = displayName,
                            vectorStore = appContainer.vectorStore
                        )
                    }
                }
            )
            val arenaViewModel: ArenaViewModel = viewModel()
            ArenaStudioRoot(
                viewModel = arenaViewModel,
                syncViewModel = syncViewModel,
                signedInDisplayName = displayName,
                signedInEmail = user.email,
                onSignOutClick = {
                    signOut(credentialManager = credentialManager, scope = authScope)
                }
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ArenaStudioRoot(
    viewModel: ArenaViewModel = viewModel(),
    syncViewModel: FirestoreSyncViewModel? = null,
    signedInDisplayName: String? = null,
    signedInEmail: String? = null,
    onSignOutClick: (() -> Unit)? = null
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val isOnline by viewModel.isOnline.collectAsStateWithLifecycle()
    val pendingMemories by viewModel.pendingMemories.collectAsStateWithLifecycle()
    val queuedMessages by viewModel.queuedMessages.collectAsStateWithLifecycle()

    val context = LocalContext.current
    val preferences by viewModel.preferences.collectAsStateWithLifecycle()
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    // Pending launcher state
    var pendingDocProjectId by remember { mutableStateOf<String?>(null) }
    var pendingExportPassphrase by remember { mutableStateOf<String?>(null) }
    var pendingImportPassphrase by remember { mutableStateOf<String?>(null) }
    var pendingChatExportBundle by remember { mutableStateOf<ChatExportBundle?>(null) }
    var pendingDocExportBundle by remember { mutableStateOf<DocumentExportBundle?>(null) }
    var pendingComparisonReport by remember { mutableStateOf<DocumentComparisonReport?>(null) }
    var pendingVoicePartialCallback by remember { mutableStateOf<((String) -> Unit)?>(null) }
    var pendingVoiceFinalCallback by remember { mutableStateOf<((String) -> Unit)?>(null) }

    val openDocumentLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.importDocument(uri, pendingDocProjectId)
        }
        pendingDocProjectId = null
    }

    val exportBackupLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri ->
        if (uri != null) {
            viewModel.exportBackup(uri, pendingExportPassphrase)
        }
        pendingExportPassphrase = null
    }

    val exportChatMarkdownLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/markdown")
    ) { uri ->
        val bundle = pendingChatExportBundle
        if (uri != null && bundle != null) {
            viewModel.saveChatExportToUri(uri, bundle)
        }
        pendingChatExportBundle = null
    }

    val exportChatJsonLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        val bundle = pendingChatExportBundle
        if (uri != null && bundle != null) {
            viewModel.saveChatExportToUri(uri, bundle)
        }
        pendingChatExportBundle = null
    }

    val exportDocMarkdownLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/markdown")
    ) { uri ->
        val bundle = pendingDocExportBundle
        if (uri != null && bundle != null) {
            viewModel.saveDocumentExportToUri(uri, bundle)
        }
        pendingDocExportBundle = null
    }

    val exportComparisonMarkdownLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/markdown")
    ) { uri ->
        val report = pendingComparisonReport
        if (uri != null && report != null) {
            viewModel.saveDocumentComparisonToUri(uri, report)
        }
        pendingComparisonReport = null
    }

    val importBackupLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.importBackup(uri, pendingImportPassphrase)
        }
        pendingImportPassphrase = null
    }

    val voiceResultLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val matches = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
            val text = matches?.firstOrNull().orEmpty()
            if (text.isNotBlank()) pendingVoiceFinalCallback?.invoke(text)
        }
        pendingVoicePartialCallback = null
        pendingVoiceFinalCallback = null
    }

    val launchIntentFallback: (Intent) -> Unit = { targetedIntent ->
        runCatching { voiceResultLauncher.launch(targetedIntent) }.onFailure {
            val genericIntent = com.example.domain.VoiceDictationManager.buildRecognitionIntent(
                preferOffline = preferences.preferOfflineSpeech
            )
            runCatching { voiceResultLauncher.launch(genericIntent) }.onFailure {
                viewModel.postMessage("Voice recognition service unavailable on this device.")
                pendingVoicePartialCallback = null
                pendingVoiceFinalCallback = null
            }
        }
    }

    val beginDictationSession: () -> Unit = {
        val onPartial = pendingVoicePartialCallback
        val onFinal = pendingVoiceFinalCallback
        viewModel.dictationManager.startDictation(
            preferredEngineKey = preferences.preferredSpeechEngineKey,
            preferOffline = preferences.preferOfflineSpeech,
            onPartialResult = { partial -> onPartial?.invoke(partial) },
            onFinalResult = { spoken ->
                onFinal?.invoke(spoken)
                pendingVoicePartialCallback = null
                pendingVoiceFinalCallback = null
            },
            onRequestIntentFallback = { targetedIntent, _ ->
                launchIntentFallback(targetedIntent)
            }
        )
    }

    val audioPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            beginDictationSession()
        } else {
            viewModel.postMessage("Microphone permission denied.")
            pendingVoicePartialCallback = null
            pendingVoiceFinalCallback = null
        }
    }

    LaunchedEffect(uiState.statusMessage) {
        uiState.statusMessage?.let { msg ->
            snackbarHostState.showSnackbar(msg, duration = SnackbarDuration.Short)
            viewModel.clearStatusMessage()
        }
    }

    if (uiState.currentDestination != ArenaDestination.HOME && uiState.selectedProjectId == null) {
        BackHandler { viewModel.navigateTo(ArenaDestination.HOME) }
    }

    val launchDocumentPicker: (String?) -> Unit = { projectId ->
        pendingDocProjectId = projectId
        openDocumentLauncher.launch(
            arrayOf(
                "text/plain", "text/markdown", "text/csv", "application/pdf",
                "application/json", "application/xml",
                "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                "image/*"
            )
        )
    }

    val launchExportBackup: (String?) -> Unit = { passphrase ->
        pendingExportPassphrase = passphrase
        val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())
        val ext = if (passphrase.isNullOrBlank()) "json" else "arenabak"
        exportBackupLauncher.launch("arena_studio_backup_$stamp.$ext")
    }

    val launchImportBackup: (String?) -> Unit = { passphrase ->
        pendingImportPassphrase = passphrase
        importBackupLauncher.launch(arrayOf("*/*"))
    }

    val launchExportChat: (ChatExportBundle) -> Unit = { bundle ->
        pendingChatExportBundle = bundle
        when (bundle.format) {
            ChatExportFormat.MARKDOWN -> exportChatMarkdownLauncher.launch(bundle.fileName)
            ChatExportFormat.JSON -> exportChatJsonLauncher.launch(bundle.fileName)
        }
    }

    val launchExportDocMarkdown: (DocumentExportBundle) -> Unit = { bundle ->
        pendingDocExportBundle = bundle
        exportDocMarkdownLauncher.launch(bundle.fileName)
    }

    val launchExportComparisonMarkdown: (DocumentComparisonReport) -> Unit = { report ->
        pendingComparisonReport = report
        val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())
        exportComparisonMarkdownLauncher.launch("comparative_synthesis_$stamp.md")
    }

    val launchVoiceInput: (onPartial: (String) -> Unit, onFinal: (String) -> Unit) -> Unit = { onPartial, onFinal ->
        pendingVoicePartialCallback = onPartial
        pendingVoiceFinalCallback = onFinal
        val hasPerm = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (hasPerm) {
            beginDictationSession()
        } else {
            audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    val launchVoiceFallbackDialog: (onFinal: (String) -> Unit) -> Unit = { onFinal ->
        pendingVoicePartialCallback = null
        pendingVoiceFinalCallback = onFinal
        viewModel.dictationManager.launchActivityFallbackNow(
            preferredEngineKey = preferences.preferredSpeechEngineKey,
            preferOffline = preferences.preferOfflineSpeech
        ) { targetedIntent, _ ->
            launchIntentFallback(targetedIntent)
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize().background(ArenaBackground)) {
        val useNavRail = maxWidth >= 840.dp

        if (useNavRail) {
            Row(modifier = Modifier.fillMaxSize()) {
                NavigationRail(
                    containerColor = ArenaPrimarySurface,
                    contentColor = ArenaTextPrimary,
                    modifier = Modifier
                        .windowInsetsPadding(WindowInsets.systemBars.only(WindowInsetsSides.Vertical + WindowInsetsSides.Start))
                        .verticalScroll(rememberScrollState())
                ) {
                    Spacer(modifier = Modifier.height(8.dp))
                    ArenaDestination.entries.forEach { dest ->
                        NavigationRailItem(
                            selected = uiState.currentDestination == dest,
                            onClick = { viewModel.navigateTo(dest) },
                            icon = {
                                Icon(
                                    if (uiState.currentDestination == dest) dest.selectedIcon else dest.icon,
                                    contentDescription = dest.label
                                )
                            },
                            label = { Text(dest.label, maxLines = 1) },
                            colors = NavigationRailItemDefaults.colors(
                                selectedIconColor = ArenaOnAccent,
                                selectedTextColor = ArenaAccent,
                                indicatorColor = ArenaAccent
                            )
                        )
                    }
                }
                ArenaScaffoldContent(
                    viewModel = viewModel,
                    syncViewModel = syncViewModel,
                    signedInDisplayName = signedInDisplayName,
                    signedInEmail = signedInEmail,
                    onSignOutClick = onSignOutClick,
                    currentDest = uiState.currentDestination,
                    isOnline = isOnline,
                    queuedCount = queuedMessages.size,
                    snackbarHostState = snackbarHostState,
                    showMenuButton = false,
                    onMenuClick = {},
                    onImportDoc = launchDocumentPicker,
                    onExportBackup = launchExportBackup,
                    onImportBackup = launchImportBackup,
                    onExportChat = launchExportChat,
                    onExportDocumentMarkdown = launchExportDocMarkdown,
                    onExportComparisonMarkdown = launchExportComparisonMarkdown,
                    onVoiceInput = launchVoiceInput,
                    onVoiceFallbackDialog = launchVoiceFallbackDialog
                )
            }
        } else {
            ModalNavigationDrawer(
                drawerState = drawerState,
                drawerContent = {
                    ModalDrawerSheet(
                        drawerContainerColor = ArenaPrimarySurface,
                        drawerContentColor = ArenaTextPrimary,
                        modifier = Modifier.width(292.dp)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxHeight()
                                .verticalScroll(rememberScrollState())
                                .windowInsetsPadding(WindowInsets.systemBars.only(WindowInsetsSides.Vertical))
                                .padding(horizontal = 12.dp, vertical = 12.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = ArenaAccentContainer,
                                    modifier = Modifier.size(34.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = ArenaAccent, modifier = Modifier.size(20.dp))
                                    }
                                }
                                Column {
                                    Text("Arena Studio", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = ArenaTextPrimary)
                                    Text("Personal AI Workspace", style = MaterialTheme.typography.labelSmall, color = ArenaTextSecondary)
                                }
                            }
                            HorizontalDivider(color = ArenaBorder, modifier = Modifier.padding(vertical = 8.dp))
                            ArenaDestination.entries.forEach { dest ->
                                val selected = uiState.currentDestination == dest
                                val badge = when (dest) {
                                    ArenaDestination.MEMORY -> pendingMemories.size.takeIf { it > 0 }?.toString()
                                    ArenaDestination.SETTINGS -> queuedMessages.size.takeIf { it > 0 }?.toString()
                                    else -> null
                                }
                                NavigationDrawerItem(
                                    label = { Text(dest.label) },
                                    selected = selected,
                                    icon = {
                                        Icon(
                                            if (selected) dest.selectedIcon else dest.icon,
                                            contentDescription = dest.label
                                        )
                                    },
                                    badge = badge?.let { { Text(it, style = MaterialTheme.typography.labelSmall, color = ArenaWarning) } },
                                    onClick = {
                                        viewModel.navigateTo(dest)
                                        scope.launch { drawerState.close() }
                                    },
                                    colors = NavigationDrawerItemDefaults.colors(
                                        selectedContainerColor = ArenaAccentContainer,
                                        selectedIconColor = ArenaAccent,
                                        selectedTextColor = ArenaTextPrimary,
                                        unselectedIconColor = ArenaTextSecondary,
                                        unselectedTextColor = ArenaTextSecondary
                                    ),
                                    modifier = Modifier
                                        .padding(vertical = 2.dp)
                                        .testTag("nav_${dest.route}")
                                )
                            }
                            Spacer(modifier = Modifier.height(16.dp))
                            StatusPill(
                                label = if (isOnline) "Online • SQLite local" else "Offline • Local mode active",
                                color = if (isOnline) ArenaSuccess else ArenaWarning,
                                backgroundColor = if (isOnline) ArenaSuccessContainer else ArenaWarningContainer,
                                icon = if (isOnline) Icons.Rounded.Wifi else Icons.Rounded.WifiOff,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp)
                            )
                        }
                    }
                }
            ) {
                ArenaScaffoldContent(
                    viewModel = viewModel,
                    syncViewModel = syncViewModel,
                    signedInDisplayName = signedInDisplayName,
                    signedInEmail = signedInEmail,
                    onSignOutClick = onSignOutClick,
                    currentDest = uiState.currentDestination,
                    isOnline = isOnline,
                    queuedCount = queuedMessages.size,
                    snackbarHostState = snackbarHostState,
                    showMenuButton = true,
                    onMenuClick = { scope.launch { drawerState.open() } },
                    onImportDoc = launchDocumentPicker,
                    onExportBackup = launchExportBackup,
                    onImportBackup = launchImportBackup,
                    onExportChat = launchExportChat,
                    onExportDocumentMarkdown = launchExportDocMarkdown,
                    onExportComparisonMarkdown = launchExportComparisonMarkdown,
                    onVoiceInput = launchVoiceInput,
                    onVoiceFallbackDialog = launchVoiceFallbackDialog
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ArenaScaffoldContent(
    viewModel: ArenaViewModel,
    syncViewModel: FirestoreSyncViewModel?,
    signedInDisplayName: String?,
    signedInEmail: String?,
    onSignOutClick: (() -> Unit)?,
    currentDest: ArenaDestination,
    isOnline: Boolean,
    queuedCount: Int,
    snackbarHostState: SnackbarHostState,
    showMenuButton: Boolean,
    onMenuClick: () -> Unit,
    onImportDoc: (String?) -> Unit,
    onExportBackup: (String?) -> Unit,
    onImportBackup: (String?) -> Unit,
    onExportChat: (ChatExportBundle) -> Unit,
    onExportDocumentMarkdown: (DocumentExportBundle) -> Unit,
    onExportComparisonMarkdown: (DocumentComparisonReport) -> Unit,
    onVoiceInput: (onPartial: (String) -> Unit, onFinal: (String) -> Unit) -> Unit,
    onVoiceFallbackDialog: (onFinal: (String) -> Unit) -> Unit
) {
    val isSpeaking by viewModel.isSpeaking.collectAsStateWithLifecycle()
    val isTtsPaused by viewModel.isTtsPaused.collectAsStateWithLifecycle()
    val speakingLabel by viewModel.speakingLabel.collectAsStateWithLifecycle()
    val ttsProgress by viewModel.ttsProgress.collectAsStateWithLifecycle()
    val ttsRate by viewModel.ttsRate.collectAsStateWithLifecycle()
    val ttsSelectedVoice by viewModel.ttsSelectedVoiceName.collectAsStateWithLifecycle()
    val ttsVoices by viewModel.ttsAvailableVoices.collectAsStateWithLifecycle()
    var showTtsDialog by remember { mutableStateOf(false) }

    Scaffold(
        containerColor = ArenaBackground,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        contentWindowInsets = WindowInsets.safeDrawing,
        bottomBar = {
            AnimatedVisibility(visible = isSpeaking || isTtsPaused) {
                TtsPlaybackBar(
                    label = speakingLabel,
                    isPaused = isTtsPaused,
                    progress = ttsProgress,
                    rate = ttsRate,
                    voiceName = ttsSelectedVoice,
                    onTogglePlayPause = viewModel::togglePlayPauseSpeaking,
                    onRewind = viewModel::rewindSpeaking,
                    onForward = viewModel::forwardSpeaking,
                    onStop = viewModel::stopSpeaking,
                    onCycleRate = viewModel::cycleSpeechRate,
                    onOpenSettings = { showTtsDialog = true },
                    modifier = Modifier.navigationBarsPadding()
                )
            }
        },
        topBar = {
            Column {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = ArenaPrimarySurface,
                        titleContentColor = ArenaTextPrimary
                    ),
                    navigationIcon = {
                        if (showMenuButton) {
                            IconButton(onClick = onMenuClick, modifier = Modifier.testTag("drawer_menu_btn")) {
                                Icon(Icons.Rounded.Menu, contentDescription = "Open navigation", tint = ArenaTextPrimary)
                            }
                        }
                    },
                    title = {
                        Text(
                            text = if (currentDest == ArenaDestination.HOME) "Arena Studio" else currentDest.label,
                            style = MaterialTheme.typography.titleLarge
                        )
                    },
                    actions = {
                        if (currentDest != ArenaDestination.CHAT) {
                            IconButton(onClick = { viewModel.navigateTo(ArenaDestination.CHAT) }) {
                                Icon(Icons.Rounded.ChatBubbleOutline, contentDescription = "Open chat", tint = ArenaAccent)
                            }
                        }
                    }
                )
                AnimatedVisibility(visible = !isOnline) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(ArenaWarningContainer)
                            .padding(horizontal = 14.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Rounded.WifiOff, contentDescription = null, tint = ArenaWarning, modifier = Modifier.size(16.dp))
                        Text(
                            text = "Offline mode — local history, memory, docs & projects active.${if (queuedCount > 0) " ($queuedCount queued)" else ""}",
                            style = MaterialTheme.typography.labelSmall,
                            color = ArenaWarning
                        )
                    }
                }
            }
        }
    ) { innerPadding ->
        val contentMod = Modifier
            .fillMaxSize()
            .padding(innerPadding)
            .consumeWindowInsets(innerPadding)

        when (currentDest) {
            ArenaDestination.HOME -> HomeScreen(
                viewModel = viewModel,
                onImportDocumentRequest = { onImportDoc(null) },
                modifier = contentMod,
                syncViewModel = syncViewModel,
                signedInDisplayName = signedInDisplayName
            )
            ArenaDestination.CHAT -> ChatScreen(
                viewModel = viewModel,
                onVoiceInputRequest = onVoiceInput,
                onVoiceFallbackDialog = onVoiceFallbackDialog,
                onImportDocumentRequest = { onImportDoc(null) },
                onExportChatRequest = onExportChat,
                onOpenTtsSettings = { showTtsDialog = true },
                modifier = contentMod
            )
            ArenaDestination.RESEARCH -> ResearchScreen(viewModel = viewModel, modifier = contentMod)
            ArenaDestination.PROJECTS -> ProjectsScreen(
                viewModel = viewModel,
                onImportDocumentForProject = { projId -> onImportDoc(projId) },
                modifier = contentMod
            )
            ArenaDestination.MEMORY -> MemoryScreen(
                viewModel = viewModel,
                syncViewModel = syncViewModel,
                modifier = contentMod
            )
            ArenaDestination.LIBRARY -> LibraryScreen(
                viewModel = viewModel,
                onImportDocumentRequest = { onImportDoc(null) },
                onExportDocumentMarkdown = onExportDocumentMarkdown,
                onExportComparisonMarkdown = onExportComparisonMarkdown,
                syncViewModel = syncViewModel,
                modifier = contentMod
            )
            ArenaDestination.AGENTS -> AgentsScreen(viewModel = viewModel, modifier = contentMod)
            ArenaDestination.TASK_RUNNER -> AgentTaskRunnerScreen(viewModel = viewModel, modifier = contentMod)
            ArenaDestination.ROUTING -> ProviderRoutingScreen(viewModel = viewModel, modifier = contentMod)
            ArenaDestination.ARENA_WEB -> ArenaWebHubScreen(viewModel = viewModel, modifier = contentMod)
            ArenaDestination.USAGE -> UsageCostDashboardScreen(viewModel = viewModel, modifier = contentMod)
            ArenaDestination.SETTINGS -> SettingsScreen(
                viewModel = viewModel,
                onExportBackupRequest = onExportBackup,
                onImportBackupRequest = onImportBackup,
                onOpenTtsSettings = { showTtsDialog = true },
                modifier = contentMod,
                syncViewModel = syncViewModel,
                signedInDisplayName = signedInDisplayName,
                signedInEmail = signedInEmail,
                onSignOutClick = onSignOutClick
            )
        }
    }

    if (showTtsDialog) {
        TtsVoiceAndSpeedDialog(
            currentRate = ttsRate,
            selectedVoiceName = ttsSelectedVoice,
            availableVoices = ttsVoices,
            onRateChange = viewModel::setSpeechRate,
            onSelectVoice = viewModel::selectTtsVoice,
            onPreview = viewModel::previewTtsVoice,
            onRefreshVoices = viewModel::refreshTtsVoices,
            onDismiss = { showTtsDialog = false }
        )
    }
}
