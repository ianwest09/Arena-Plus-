package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.domain.EncryptedCloudVaultCodec
import com.example.domain.VaultExportScope
import com.example.domain.VaultImportMode
import com.example.firebase.EncryptedVaultManifest
import com.example.firebase.FirestoreSyncViewModel
import com.example.ui.components.StatusPill
import com.example.ui.components.formatBytes
import com.example.ui.components.formatTimestamp
import com.example.ui.theme.*
import kotlinx.coroutines.flow.MutableStateFlow

@Composable
fun EncryptedCloudVaultDialog(
    syncViewModel: FirestoreSyncViewModel,
    isOnline: Boolean,
    localMemoryCount: Int,
    localDocumentCount: Int,
    initialScope: VaultExportScope = VaultExportScope.BOTH,
    initialTab: Int = 0, // 0 = Export, 1 = Import
    onRestored: () -> Unit,
    onPostMessage: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val haptics = LocalHapticFeedback.current
    val vaults by syncViewModel.encryptedVaults.collectAsStateWithLifecycle()
    val isBusy by syncViewModel.isVaultBusy.collectAsStateWithLifecycle()

    var activeTab by remember { mutableIntStateOf(initialTab) }
    var selectedScope by remember { mutableStateOf(initialScope) }
    var label by remember { mutableStateOf("") }
    var exportPassphrase by remember { mutableStateOf("") }
    var confirmPassphrase by remember { mutableStateOf("") }
    var showExportPass by remember { mutableStateOf(false) }

    var selectedVaultId by remember(vaults) {
        mutableStateOf(vaults.firstOrNull()?.id.orEmpty())
    }
    var importMode by remember { mutableStateOf(VaultImportMode.MERGE) }
    var importPassphrase by remember { mutableStateOf("") }
    var showImportPass by remember { mutableStateOf(false) }

    var inlineError by remember { mutableStateOf<String?>(null) }
    var inlineSuccess by remember { mutableStateOf<String?>(null) }
    var pendingDeleteVault by remember { mutableStateOf<EncryptedVaultManifest?>(null) }
    var renamingVault by remember { mutableStateOf<EncryptedVaultManifest?>(null) }
    var renameText by remember { mutableStateOf("") }

    val selectedCountLabel = remember(selectedScope, localMemoryCount, localDocumentCount) {
        when (selectedScope) {
            VaultExportScope.VECTORS -> "$localMemoryCount vector memor(ies)"
            VaultExportScope.DOCUMENT_INDEX -> "$localDocumentCount indexed doc(s)"
            VaultExportScope.BOTH -> "$localMemoryCount memor(ies) • $localDocumentCount doc(s)"
        }
    }

    val hasExportableData = when (selectedScope) {
        VaultExportScope.VECTORS -> localMemoryCount > 0
        VaultExportScope.DOCUMENT_INDEX -> localDocumentCount > 0
        VaultExportScope.BOTH -> localMemoryCount > 0 || localDocumentCount > 0
    }

    val passTooShort = exportPassphrase.isNotEmpty() && exportPassphrase.length < EncryptedCloudVaultCodec.MIN_PASSPHRASE_LENGTH
    val passMismatch = confirmPassphrase.isNotEmpty() && confirmPassphrase != exportPassphrase
    val canExport = isOnline && !isBusy && hasExportableData &&
        exportPassphrase.length >= EncryptedCloudVaultCodec.MIN_PASSPHRASE_LENGTH &&
        exportPassphrase == confirmPassphrase

    val selectedVault = remember(vaults, selectedVaultId) {
        vaults.firstOrNull { it.id == selectedVaultId } ?: vaults.firstOrNull()
    }

    Dialog(
        onDismissRequest = { if (!isBusy) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .widthIn(max = 540.dp)
                .heightIn(max = 680.dp),
            shape = RoundedCornerShape(16.dp),
            color = ArenaPrimarySurface,
            border = BorderStroke(1.dp, ArenaAccent.copy(alpha = 0.4f))
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                // Header
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f)
                    ) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = ArenaAccentContainer,
                            modifier = Modifier.size(36.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    Icons.Rounded.EnhancedEncryption,
                                    contentDescription = null,
                                    tint = ArenaAccent,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                        Column {
                            Text(
                                "Encrypted Cloud Vault",
                                style = MaterialTheme.typography.titleMedium,
                                color = ArenaTextPrimary
                            )
                            Text(
                                "Firestore zero-knowledge backup",
                                style = MaterialTheme.typography.labelSmall,
                                color = ArenaTextSecondary
                            )
                        }
                    }
                    IconButton(
                        onClick = { if (!isBusy) onDismiss() },
                        modifier = Modifier.testTag("vault_close_btn")
                    ) {
                        Icon(Icons.Rounded.Close, contentDescription = "Close vault", tint = ArenaTextSecondary)
                    }
                }

                PrimaryTabRow(
                    selectedTabIndex = activeTab,
                    containerColor = ArenaSecondarySurface,
                    contentColor = ArenaAccent
                ) {
                    Tab(
                        selected = activeTab == 0,
                        onClick = {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            activeTab = 0
                            inlineError = null
                            inlineSuccess = null
                        },
                        text = { Text("Export") },
                        modifier = Modifier.testTag("vault_tab_export")
                    )
                    Tab(
                        selected = activeTab == 1,
                        onClick = {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            activeTab = 1
                            inlineError = null
                            inlineSuccess = null
                        },
                        text = { Text("Import (${vaults.size})") },
                        modifier = Modifier.testTag("vault_tab_import")
                    )
                }

                Column(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    // Security badge strip
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = ArenaSuccessContainer.copy(alpha = 0.55f),
                        border = BorderStroke(1.dp, ArenaSuccess.copy(alpha = 0.35f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Rounded.VerifiedUser, contentDescription = null, tint = ArenaSuccess, modifier = Modifier.size(16.dp))
                            Text(
                                "AES-256-GCM • PBKDF2 100K • Encrypted on device before upload. Passphrase is never stored.",
                                style = MaterialTheme.typography.labelSmall,
                                color = ArenaTextPrimary
                            )
                        }
                    }

                    if (!isOnline) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = ArenaWarningContainer,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                "You are offline. Reconnect to upload or restore encrypted snapshots from Firestore.",
                                style = MaterialTheme.typography.labelSmall,
                                color = ArenaWarning,
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                    }

                    if (activeTab == 0) {
                        Text("What to encrypt", style = MaterialTheme.typography.labelMedium, color = ArenaTextPrimary)
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            VaultExportScope.entries.forEach { scope ->
                                FilterChip(
                                    selected = selectedScope == scope,
                                    onClick = {
                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        selectedScope = scope
                                    },
                                    label = { Text(scope.label) },
                                    modifier = Modifier.testTag("vault_scope_${scope.firestoreValue.lowercase()}")
                                )
                            }
                        }
                        Text(
                            "Included: $selectedCountLabel (compressed with GZIP before encryption)",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (hasExportableData) ArenaInfo else ArenaWarning
                        )

                        OutlinedTextField(
                            value = label,
                            onValueChange = { label = it.take(80) },
                            label = { Text("Snapshot label (optional)") },
                            supportingText = { Text("Stored as metadata — avoid private content in the label.") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth().testTag("vault_label_input")
                        )

                        OutlinedTextField(
                            value = exportPassphrase,
                            onValueChange = { exportPassphrase = it; inlineError = null },
                            label = { Text("Encryption passphrase (min 8 chars)") },
                            visualTransformation = if (showExportPass) VisualTransformation.None else PasswordVisualTransformation(),
                            trailingIcon = {
                                IconButton(onClick = { showExportPass = !showExportPass }) {
                                    Icon(
                                        if (showExportPass) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                                        contentDescription = "Toggle passphrase visibility"
                                    )
                                }
                            },
                            isError = passTooShort,
                            supportingText = if (passTooShort) {
                                { Text("Use at least ${EncryptedCloudVaultCodec.MIN_PASSPHRASE_LENGTH} characters.") }
                            } else null,
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth().testTag("vault_export_pass_input")
                        )

                        OutlinedTextField(
                            value = confirmPassphrase,
                            onValueChange = { confirmPassphrase = it; inlineError = null },
                            label = { Text("Confirm passphrase") },
                            visualTransformation = if (showExportPass) VisualTransformation.None else PasswordVisualTransformation(),
                            isError = passMismatch,
                            supportingText = if (passMismatch) {
                                { Text("Passphrases do not match.") }
                            } else null,
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth().testTag("vault_export_confirm_input")
                        )

                        Button(
                            onClick = {
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                inlineError = null
                                inlineSuccess = null
                                syncViewModel.exportEncryptedVault(
                                    label = label,
                                    scope = selectedScope,
                                    passphrase = exportPassphrase
                                ) { ok, msg ->
                                    if (ok) {
                                        inlineSuccess = msg
                                        exportPassphrase = ""
                                        confirmPassphrase = ""
                                        label = ""
                                        onPostMessage(msg)
                                    } else {
                                        inlineError = msg
                                    }
                                }
                            },
                            enabled = canExport,
                            colors = ButtonDefaults.buttonColors(containerColor = ArenaAccent, contentColor = ArenaOnAccent),
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("vault_encrypt_upload_btn")
                        ) {
                            if (isBusy) {
                                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = ArenaOnAccent)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Encrypting & Uploading…")
                            } else {
                                Icon(Icons.Rounded.CloudUpload, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Encrypt & Upload to Firestore")
                            }
                        }
                    } else {
                        if (vaults.isEmpty()) {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = ArenaSecondarySurface,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(18.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(Icons.Outlined.LockClock, contentDescription = null, tint = ArenaTextTertiary, modifier = Modifier.size(32.dp))
                                    Text("No encrypted snapshots yet", style = MaterialTheme.typography.titleSmall, color = ArenaTextPrimary)
                                    Text(
                                        "Switch to Export to upload an encrypted backup of your offline vector memories and FTS4 document index.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = ArenaTextSecondary
                                    )
                                }
                            }
                        } else {
                            Text("Choose an encrypted snapshot", style = MaterialTheme.typography.labelMedium, color = ArenaTextPrimary)
                            vaults.forEach { v ->
                                val isSelected = selectedVault?.id == v.id
                                val ts = v.updatedAt?.toDate()?.time ?: v.createdAt?.toDate()?.time ?: 0L
                                Surface(
                                    onClick = {
                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        selectedVaultId = v.id
                                        inlineError = null
                                        inlineSuccess = null
                                    },
                                    shape = RoundedCornerShape(10.dp),
                                    color = if (isSelected) ArenaAccentContainer.copy(alpha = 0.55f) else ArenaSecondarySurface,
                                    border = BorderStroke(if (isSelected) 1.5.dp else 1.dp, if (isSelected) ArenaAccent else ArenaBorder),
                                    modifier = Modifier.fillMaxWidth().testTag("vault_item_${v.id}")
                                ) {
                                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                v.label,
                                                style = MaterialTheme.typography.titleSmall,
                                                color = ArenaTextPrimary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f)
                                            )
                                            StatusPill(
                                                label = VaultExportScope.fromFirestore(v.scope).label,
                                                color = ArenaAccent,
                                                backgroundColor = ArenaAccentContainer
                                            )
                                        }
                                        Text(
                                            "${v.itemCount} item(s) • ${formatBytes(v.encryptedBytesSize)} • ${v.chunkCount} chunk(s) • ${formatTimestamp(ts)}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = ArenaTextSecondary
                                        )
                                        Text(
                                            "SHA-256: ${v.ciphertextSha256.take(16)}…",
                                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                            color = ArenaTextTertiary
                                        )
                                        if (isSelected) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.End
                                            ) {
                                                TextButton(
                                                    onClick = {
                                                        renameText = v.label
                                                        renamingVault = v
                                                    },
                                                    modifier = Modifier.heightIn(min = 48.dp)
                                                ) {
                                                    Icon(Icons.Outlined.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                                                    Spacer(modifier = Modifier.width(4.dp))
                                                    Text("Rename")
                                                }
                                                TextButton(
                                                    onClick = { pendingDeleteVault = v },
                                                    colors = ButtonDefaults.textButtonColors(contentColor = ArenaError),
                                                    modifier = Modifier.heightIn(min = 48.dp)
                                                ) {
                                                    Icon(Icons.Outlined.DeleteOutline, contentDescription = null, modifier = Modifier.size(16.dp))
                                                    Spacer(modifier = Modifier.width(4.dp))
                                                    Text("Delete")
                                                }
                                            }
                                        }
                                    }
                                }
                            }

                            if (selectedVault != null) {
                                HorizontalDivider(color = ArenaBorder.copy(alpha = 0.5f))
                                Text("Restore mode", style = MaterialTheme.typography.labelMedium, color = ArenaTextPrimary)
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    VaultImportMode.entries.forEach { mode ->
                                        FilterChip(
                                            selected = importMode == mode,
                                            onClick = {
                                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                importMode = mode
                                            },
                                            label = { Text(mode.label) },
                                            modifier = Modifier.testTag("vault_mode_${mode.name.lowercase()}")
                                        )
                                    }
                                }
                                Text(
                                    if (importMode == VaultImportMode.MERGE) {
                                        "Merge keeps newer local items and restores missing ones."
                                    } else {
                                        "Replace overwrites local data in this snapshot's scope after verifying decryption."
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (importMode == VaultImportMode.REPLACE_SCOPE) ArenaWarning else ArenaTextSecondary
                                )

                                OutlinedTextField(
                                    value = importPassphrase,
                                    onValueChange = { importPassphrase = it; inlineError = null },
                                    label = { Text("Snapshot passphrase") },
                                    visualTransformation = if (showImportPass) VisualTransformation.None else PasswordVisualTransformation(),
                                    trailingIcon = {
                                        IconButton(onClick = { showImportPass = !showImportPass }) {
                                            Icon(
                                                if (showImportPass) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                                                contentDescription = "Toggle passphrase visibility"
                                            )
                                        }
                                    },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth().testTag("vault_import_pass_input")
                                )

                                Button(
                                    onClick = {
                                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                        inlineError = null
                                        inlineSuccess = null
                                        syncViewModel.importEncryptedVault(
                                            vaultId = selectedVault.id,
                                            passphrase = importPassphrase,
                                            mode = importMode,
                                            onRestored = onRestored
                                        ) { ok, msg ->
                                            if (ok) {
                                                inlineSuccess = msg
                                                importPassphrase = ""
                                                onPostMessage(msg)
                                            } else {
                                                inlineError = msg
                                            }
                                        }
                                    },
                                    enabled = isOnline && !isBusy && importPassphrase.isNotBlank(),
                                    colors = ButtonDefaults.buttonColors(containerColor = ArenaAccent, contentColor = ArenaOnAccent),
                                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("vault_decrypt_restore_btn")
                                ) {
                                    if (isBusy) {
                                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = ArenaOnAccent)
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text("Decrypting & Restoring…")
                                    } else {
                                        Icon(Icons.Rounded.CloudDownload, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text("Decrypt & Restore")
                                    }
                                }
                            }
                        }
                    }

                    AnimatedVisibility(visible = inlineError != null) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = ArenaError.copy(alpha = 0.14f),
                            border = BorderStroke(1.dp, ArenaError.copy(alpha = 0.5f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                inlineError.orEmpty(),
                                style = MaterialTheme.typography.bodySmall,
                                color = ArenaError,
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                    }

                    AnimatedVisibility(visible = inlineSuccess != null) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = ArenaSuccessContainer,
                            border = BorderStroke(1.dp, ArenaSuccess.copy(alpha = 0.5f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                inlineSuccess.orEmpty(),
                                style = MaterialTheme.typography.bodySmall,
                                color = ArenaSuccess,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                    }
                }
            }
        }
    }

    pendingDeleteVault?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingDeleteVault = null },
            containerColor = ArenaPrimarySurface,
            title = { Text("Delete encrypted snapshot?", color = ArenaError) },
            text = {
                Text(
                    "Remove \"${target.label}\" and all ${target.chunkCount} encrypted chunk(s) from Firestore? Local data is untouched.",
                    style = MaterialTheme.typography.bodySmall,
                    color = ArenaTextSecondary
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        pendingDeleteVault = null
                        syncViewModel.deleteEncryptedVault(target.id) { ok, msg ->
                            if (ok) {
                                inlineSuccess = msg
                                onPostMessage(msg)
                            } else {
                                inlineError = msg
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = ArenaError, contentColor = ArenaOnAccent)
                ) { Text("Delete") }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteVault = null }) { Text("Cancel") }
            }
        )
    }

    renamingVault?.let { target ->
        AlertDialog(
            onDismissRequest = { renamingVault = null },
            containerColor = ArenaPrimarySurface,
            title = { Text("Rename snapshot", color = ArenaTextPrimary) },
            text = {
                OutlinedTextField(
                    value = renameText,
                    onValueChange = { renameText = it.take(80) },
                    label = { Text("Snapshot label") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val updated = renameText.trim()
                        renamingVault = null
                        if (updated.isNotBlank()) {
                            syncViewModel.renameEncryptedVault(target.id, updated) { ok, msg ->
                                if (ok) onPostMessage(msg) else inlineError = msg
                            }
                        }
                    },
                    enabled = renameText.isNotBlank(),
                    colors = ButtonDefaults.buttonColors(containerColor = ArenaAccent, contentColor = ArenaOnAccent)
                ) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { renamingVault = null }) { Text("Cancel") }
            }
        )
    }
}
