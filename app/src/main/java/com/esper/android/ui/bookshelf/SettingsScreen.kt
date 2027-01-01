package com.esper.android.ui.bookshelf

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.esper.android.ui.theme.*
import kotlinx.coroutines.launch
import java.util.Locale

private fun formatBytes(bytes: Long): String {
    if (bytes < 1024L) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024.0) return String.format(Locale.US, "%.1f KB", kb)
    val mb = kb / 1024.0
    if (mb < 1024.0) return String.format(Locale.US, "%.2f MB", mb)
    val gb = mb / 1024.0
    return String.format(Locale.US, "%.2f GB", gb)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    workspaceName: String,
    databaseSizeBytes: Long,
    notebookCount: Int,
    rootName: String = "",
    onUpdateRootName: (String) -> Unit = {},
    onOpenTransfer: () -> Unit = {},
    onExportDatabase: () -> Unit,
    onImportDatabase: (Uri) -> Unit,
    onImportPackage: (Uri) -> Unit,
    onScanOrphans: (suspend () -> List<com.esper.android.data.vault.VaultManager.OrphanScanResult>)? = null,
    onDeleteOrphans: ((bookId: String, orphanIds: List<String>) -> Unit)? = null,
    onOpenActivityLogs: () -> Unit = {},
    onNavigateBack: () -> Unit
) {
    var rootNameInput by remember(rootName) { mutableStateOf(rootName) }
    val importPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri != null) onImportPackage(uri)
    }

    val dbImportPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) onImportDatabase(uri)
    }

    val coroutineScope = rememberCoroutineScope()
    var orphanScanResults by remember { mutableStateOf<List<com.esper.android.data.vault.VaultManager.OrphanScanResult>?>(null) }
    var isScanningOrphans by remember { mutableStateOf(false) }

    Scaffold(
        containerColor = SpaceBlack,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        "Settings",
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 18.sp,
                        color = TextPrimary
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back",
                            tint = TextPrimary
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = SpaceBlack)
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            // Hero card: Active Workspace & Storage overview
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = CosmicSlate,
                border = BorderStroke(1.dp, BorderSlate)
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(IndigoAccent.copy(alpha = 0.2f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                Icons.Default.Storage,
                                contentDescription = null,
                                tint = IndigoGlow,
                                modifier = Modifier.size(24.dp)
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = workspaceName,
                                color = TextPrimary,
                                fontWeight = FontWeight.Bold,
                                fontSize = 17.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(6.dp)
                                        .clip(CircleShape)
                                        .background(EmeraldSync)
                                )
                                Text(
                                    text = "SQLite · Compatible with Kepler Desktop",
                                    color = TextSecondary,
                                    fontSize = 12.sp
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        StatPill(
                            label = "Books in workspace",
                            value = notebookCount.toString(),
                            modifier = Modifier.weight(1f)
                        )
                        StatPill(
                            label = "Database size",
                            value = formatBytes(databaseSizeBytes),
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            // LAN Sync Root Name section
            SettingsSection(title = "LAN SYNC") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "Root name",
                            color = TextPrimary,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium
                        )
                        Text(
                            text = "Must match your other device's root name exactly to transfer over LAN. Leave blank and reset to use the folder name.",
                            color = TextMuted,
                            fontSize = 12.sp
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val trimmed = rootNameInput.trim()
                        val hasChanged = trimmed != rootName
                        OutlinedTextField(
                            value = rootNameInput,
                            onValueChange = { rootNameInput = it },
                            singleLine = true,
                            placeholder = { Text("e.g. Kepler-Main", color = TextMuted, fontSize = 13.sp) },
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                            keyboardActions = KeyboardActions(
                                onDone = {
                                    if (hasChanged) {
                                        onUpdateRootName(trimmed)
                                        if (trimmed.isEmpty()) rootNameInput = rootName
                                    }
                                }
                            ),
                            shape = RoundedCornerShape(12.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedTextColor = TextPrimary,
                                unfocusedTextColor = TextPrimary,
                                focusedContainerColor = SpaceBlack,
                                unfocusedContainerColor = SpaceBlack,
                                focusedBorderColor = IndigoAccent,
                                unfocusedBorderColor = BorderSlate,
                                cursorColor = IndigoGlow
                            ),
                            modifier = Modifier.weight(1f)
                        )
                        Button(
                            onClick = {
                                onUpdateRootName(trimmed)
                                if (trimmed.isEmpty()) rootNameInput = rootName
                            },
                            enabled = hasChanged,
                            colors = ButtonDefaults.buttonColors(containerColor = IndigoAccent),
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp)
                        ) {
                            Text(
                                text = if (trimmed.isEmpty()) "Reset" else "Save",
                                color = TextPrimary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }

            // Database section
            SettingsSection(title = "DATABASE") {
                SettingsRow(
                    icon = Icons.Default.SwapHoriz,
                    iconTint = IndigoGlow,
                    title = "Transfer State over LAN",
                    subtitle = "Send your local database to another device on the same network",
                    onClick = onOpenTransfer
                )
                HorizontalDivider(
                    color = BorderSlate.copy(alpha = 0.4f),
                    modifier = Modifier.padding(start = 60.dp)
                )
                SettingsRow(
                    icon = Icons.Default.Download,
                    iconTint = IndigoGlow,
                    title = "Download data backup",
                    subtitle = "Save a .zip with all data and images to Downloads",
                    onClick = onExportDatabase
                )
                HorizontalDivider(
                    color = BorderSlate.copy(alpha = 0.4f),
                    modifier = Modifier.padding(start = 60.dp)
                )
                SettingsRow(
                    icon = Icons.Default.Upload,
                    iconTint = EmeraldSync,
                    title = "Import data backup",
                    subtitle = "Extract and restore a Kepler .zip backup",
                    onClick = { dbImportPicker.launch(arrayOf("*/*")) }
                )
                HorizontalDivider(
                    color = BorderSlate.copy(alpha = 0.4f),
                    modifier = Modifier.padding(start = 60.dp)
                )
                SettingsRow(
                    icon = Icons.Default.Inventory2,
                    iconTint = AmberGlow,
                    title = "Import book package",
                    subtitle = "Add a single book from .zip or .json",
                    onClick = { importPicker.launch("*/*") }
                )
            }

            // Maintenance section
            SettingsSection(title = "MAINTENANCE") {
                if (onScanOrphans != null) {
                    SettingsRow(
                        icon = Icons.Default.CleaningServices,
                        iconTint = IndigoGlow,
                        title = if (isScanningOrphans) "Scanning subpages…" else "Clean up orphan subpages",
                        subtitle = "Find unreferenced subpages across all books",
                        enabled = !isScanningOrphans,
                        onClick = {
                            coroutineScope.launch {
                                isScanningOrphans = true
                                try {
                                    orphanScanResults = onScanOrphans()
                                } finally {
                                    isScanningOrphans = false
                                }
                            }
                        }
                    )

                    orphanScanResults?.let { results ->
                        val total = results.sumOf { it.orphanPageIds.size }
                        HorizontalDivider(
                            color = BorderSlate.copy(alpha = 0.4f),
                            modifier = Modifier.padding(horizontal = 16.dp)
                        )
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (total == 0) {
                                Text(
                                    "All subpages are properly linked.",
                                    color = EmeraldSync,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium
                                )
                            } else {
                                Text(
                                    "Found $total unreferenced subpages in ${results.size} book(s):",
                                    color = AmberGlow,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                                results.forEach { res ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            "${res.bookTitle} (${res.orphanPageIds.size})",
                                            color = TextPrimary,
                                            fontSize = 12.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                        TextButton(
                                            onClick = {
                                                onDeleteOrphans?.invoke(res.bookId, res.orphanPageIds)
                                                orphanScanResults = orphanScanResults?.filterNot { it.bookId == res.bookId }
                                            }
                                        ) {
                                            Text("Clean up", color = RoseRuby, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                        }
                                    }
                                }
                            }
                        }
                    }

                    HorizontalDivider(
                        color = BorderSlate.copy(alpha = 0.4f),
                        modifier = Modifier.padding(start = 60.dp)
                    )
                }

                SettingsRow(
                    icon = Icons.Default.Terminal,
                    iconTint = TextSecondary,
                    title = "Activity logs",
                    subtitle = "Inspect added and deleted items",
                    onClick = onOpenActivityLogs
                )
            }

            Spacer(modifier = Modifier.height(12.dp))
        }
    }
}

@Composable
private fun StatPill(
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        color = SurfaceSlate,
        border = BorderStroke(1.dp, BorderSlate.copy(alpha = 0.6f))
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = value,
                color = TextPrimary,
                fontWeight = FontWeight.Bold,
                fontSize = 20.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = label,
                color = TextMuted,
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun SettingsSection(
    title: String,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = title,
            color = TextMuted,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 1.sp,
            modifier = Modifier.padding(start = 4.dp)
        )
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = CosmicSlate,
            border = BorderStroke(1.dp, BorderSlate)
        ) {
            Column(content = content)
        }
    }
}

@Composable
private fun SettingsRow(
    icon: ImageVector,
    iconTint: Color,
    title: String,
    subtitle: String,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(iconTint.copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                icon,
                contentDescription = null,
                tint = if (enabled) iconTint else TextMuted,
                modifier = Modifier.size(19.dp)
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                color = if (enabled) TextPrimary else TextMuted,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium
            )
            Text(
                text = subtitle,
                color = TextMuted,
                fontSize = 12.sp
            )
        }
        Icon(
            Icons.Default.ChevronRight,
            contentDescription = null,
            tint = TextMuted,
            modifier = Modifier.size(20.dp)
        )
    }
}
