package com.esper.android.ui.bookshelf

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.esper.android.data.sync.IncomingTransferState
import com.esper.android.data.sync.LocalSyncManager
import com.esper.android.data.sync.SyncDeviceInfo
import com.esper.android.data.sync.SyncProgress
import com.esper.android.data.sync.SyncTransferResult
import com.esper.android.ui.theme.*
import kotlinx.coroutines.launch

@Composable
fun DeviceTransferSheet(
    isOpen: Boolean,
    rootName: String,
    localInfo: SyncDeviceInfo?,
    onScan: suspend () -> List<SyncDeviceInfo>,
    onTransfer: suspend (host: String, port: Int, onProgress: (SyncProgress) -> Unit) -> SyncTransferResult,
    onClose: () -> Unit,
    onTransferComplete: () -> Unit = {}
) {
    if (!isOpen) return
    val scope = rememberCoroutineScope()
    var devices by remember { mutableStateOf<List<SyncDeviceInfo>>(emptyList()) }
    var scanning by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf<SyncDeviceInfo?>(null) }
    var transferring by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf<SyncProgress?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var success by remember { mutableStateOf<String?>(null) }
    var confirmTarget by remember { mutableStateOf<SyncDeviceInfo?>(null) }

    fun scan() {
        if (scanning || transferring) return
        scanning = true
        error = null
        scope.launch {
            try {
                devices = onScan()
            } catch (e: Exception) {
                error = e.message ?: "Scan failed"
            } finally {
                scanning = false
            }
        }
    }

    LaunchedEffect(isOpen) {
        if (isOpen) {
            selected = null
            error = null
            success = null
            progress = null
            transferring = false
            scan()
        }
    }

    Dialog(onDismissRequest = { if (!transferring) onClose() }) {
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = SpaceBlack,
            border = BorderStroke(1.dp, BorderSlate),
            modifier = Modifier
                .fillMaxWidth()
                .padding(4.dp)
        ) {
            Column(modifier = Modifier.padding(18.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.SwapHoriz, contentDescription = null, tint = IndigoGlow)
                        Spacer(Modifier.width(8.dp))
                        Column {
                            Text("Transfer State Over LAN", color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                            Text(
                                "LocalSend-style direct transfer. Receiver data is replaced atomically.",
                                color = TextMuted,
                                fontSize = 10.sp
                            )
                        }
                    }
                    IconButton(onClick = { if (!transferring) onClose() }, enabled = !transferring) {
                        Icon(Icons.Default.Close, contentDescription = "Close", tint = TextSecondary)
                    }
                }

                Spacer(Modifier.height(10.dp))

                Surface(shape = RoundedCornerShape(12.dp), color = SurfaceSlate) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                localInfo?.name ?: "This Device",
                                color = TextPrimary,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 13.sp
                            )
                            Text(
                                localInfo?.platform ?: "android",
                                color = TextMuted,
                                fontSize = 10.sp,
                                fontFamily = FontFamily.Monospace
                            )
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text("ROOT DIRECTORY", color = TextMuted, fontSize = 9.sp, letterSpacing = 1.sp)
                            Text(
                                rootName.ifBlank { localInfo?.rootName.orEmpty() }.ifBlank { "(not selected)" },
                                color = if (rootName.isBlank()) RoseRuby else EmeraldSync,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = FontFamily.Monospace,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                if (rootName.isBlank()) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "Select a root directory before transferring.",
                        color = AmberGlow,
                        fontSize = 11.sp
                    )
                }

                Spacer(Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Nearby Devices", color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                    TextButton(onClick = { scan() }, enabled = !scanning && !transferring) {
                        if (scanning) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(13.dp),
                                strokeWidth = 2.dp,
                                color = IndigoGlow
                            )
                        } else {
                            Icon(Icons.Default.Refresh, contentDescription = null, tint = IndigoGlow, modifier = Modifier.size(15.dp))
                        }
                        Spacer(Modifier.width(5.dp))
                        Text(if (scanning) "Scanning..." else "Rescan", color = IndigoGlow, fontSize = 11.sp)
                    }
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 230.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (devices.isEmpty()) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = CosmicSlate,
                            border = BorderStroke(1.dp, BorderSlate),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(18.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Icon(Icons.Default.Wifi, contentDescription = null, tint = TextMuted)
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    if (scanning) "Looking for Kepler devices..." else "No nearby Kepler devices found",
                                    color = TextSecondary,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    "Make sure the other device is on the same Wi-Fi network and has Kepler open with a root directory selected.",
                                    color = TextMuted,
                                    fontSize = 10.sp
                                )
                            }
                        }
                    } else {
                        devices.forEach { device ->
                            val isSelected = selected?.id == device.id ||
                                (selected?.address == device.address && selected?.port == device.port)
                            val mismatch = device.rootName.trim() != rootName.trim()
                            val isPhone = device.platform.contains("android", ignoreCase = true)
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = if (isSelected) IndigoAccent.copy(alpha = 0.14f) else CosmicSlate,
                                border = BorderStroke(
                                    1.dp,
                                    if (isSelected) IndigoAccent else BorderSlate
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable(enabled = !transferring) { selected = device }
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        if (isPhone) Icons.Default.Smartphone else Icons.Default.Computer,
                                        contentDescription = null,
                                        tint = if (isSelected) IndigoGlow else TextSecondary,
                                        modifier = Modifier.size(22.dp)
                                    )
                                    Spacer(Modifier.width(10.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(device.name.ifBlank { "Kepler Device" }, color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                        Text(
                                            "${device.address}:${device.port} · ${device.platform}",
                                            color = TextMuted,
                                            fontSize = 10.sp,
                                            fontFamily = FontFamily.Monospace,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Column(horizontalAlignment = Alignment.End) {
                                        Text("Root", color = TextMuted, fontSize = 9.sp)
                                        Text(
                                            device.rootName.ifBlank { "(none)" },
                                            color = if (mismatch) RoseRuby else EmeraldSync,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold,
                                            fontFamily = FontFamily.Monospace
                                        )
                                    }
                                    if (isSelected) {
                                        Spacer(Modifier.width(6.dp))
                                        Icon(Icons.Default.CheckCircle, contentDescription = null, tint = IndigoGlow, modifier = Modifier.size(16.dp))
                                    }
                                }
                            }
                        }
                    }
                }

                progress?.let { p ->
                    Spacer(Modifier.height(12.dp))
                    Surface(shape = RoundedCornerShape(12.dp), color = SurfaceSlate) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    p.phase.replaceFirstChar { it.uppercase() },
                                    color = when (p.phase) {
                                        "error" -> RoseRuby
                                        "done" -> EmeraldSync
                                        else -> IndigoGlow
                                    },
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Text("${p.percent}%", color = TextSecondary, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
                            }
                            Spacer(Modifier.height(6.dp))
                            LinearProgressIndicator(
                                progress = { (p.percent.coerceIn(0, 100) / 100f) },
                                modifier = Modifier.fillMaxWidth().height(8.dp),
                                color = when (p.phase) {
                                    "error" -> RoseRuby
                                    "done" -> EmeraldSync
                                    else -> IndigoAccent
                                },
                                trackColor = BorderSlate
                            )
                            if (p.message.isNotBlank()) {
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    p.message,
                                    color = if (p.phase == "error") RoseRuby else TextSecondary,
                                    fontSize = 11.sp
                                )
                            }
                        }
                    }
                }

                error?.let {
                    Spacer(Modifier.height(8.dp))
                    Text(it, color = RoseRuby, fontSize = 11.sp)
                }
                success?.let {
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.CheckCircle, contentDescription = null, tint = EmeraldSync, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(5.dp))
                        Text(it, color = EmeraldSync, fontSize = 11.sp)
                    }
                }

                Spacer(Modifier.height(14.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(onClick = { if (!transferring) onClose() }, enabled = !transferring) {
                        Text("Close", color = TextSecondary)
                    }
                    Spacer(Modifier.width(6.dp))
                    Button(
                        onClick = {
                            val target = selected ?: return@Button
                            if (rootName.isBlank()) {
                                error = "Select a root directory on this device before transferring."
                                return@Button
                            }
                            confirmTarget = target
                        },
                        enabled = selected != null && !transferring && !scanning,
                        colors = ButtonDefaults.buttonColors(containerColor = IndigoAccent),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        if (transferring) {
                            CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp, color = Color.White)
                            Spacer(Modifier.width(6.dp))
                        }
                        Text(if (transferring) "Transferring..." else "Transfer", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }

    confirmTarget?.let { target ->
        val mismatch = target.rootName.trim() != rootName.trim()
        AlertDialog(
            onDismissRequest = { if (!transferring) confirmTarget = null },
            containerColor = CosmicSlate,
            title = {
                Text(
                    if (mismatch) "Root Name Mismatch" else "Replace Remote State",
                    color = TextPrimary,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Text(
                    if (mismatch) {
                        "Root directory names must match exactly before transferring.\n\n" +
                            "This device: \"${rootName.ifBlank { "(none)" }}\"\n" +
                            "Target device: \"${target.rootName.ifBlank { "(none)" }}\"\n\n" +
                            "The transfer will be rejected until both devices use the same root directory name."
                    } else {
                        "Send this device's entire state to \"${target.name.ifBlank { target.address }}\"?\n\n" +
                            "All data on the target device will be ERASED and replaced with this device's data. This cannot be undone."
                    },
                    color = TextSecondary,
                    fontSize = 13.sp
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmTarget = null
                        if (mismatch) {
                            val message = "Root directory names do not match. Both devices must use the same root directory name."
                            error = message
                            progress = SyncProgress("error", 0, message)
                            return@TextButton
                        }
                        transferring = true
                        error = null
                        success = null
                        progress = SyncProgress("verifying", 2, "Starting transfer...")
                        scope.launch {
                            val result = try {
                                onTransfer(target.address, if (target.port > 0) target.port else LocalSyncManager.HTTP_PORT) { p ->
                                    progress = p
                                }
                            } catch (e: Exception) {
                                SyncTransferResult(success = false, message = e.message ?: "Transfer failed")
                            }
                            if (result.success) {
                                progress = SyncProgress("done", 100, result.message)
                                success = result.message.ifBlank { "Transfer complete." }
                                onTransferComplete()
                            } else {
                                val message = result.message.ifBlank { "Transfer failed." }
                                error = message
                                progress = SyncProgress("error", 0, message)
                            }
                            transferring = false
                        }
                    }
                ) {
                    Text(
                        if (mismatch) "OK" else "Erase & Transfer",
                        color = if (mismatch) IndigoGlow else RoseRuby,
                        fontWeight = FontWeight.Bold
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmTarget = null }, enabled = !transferring) {
                    Text("Cancel", color = TextSecondary)
                }
            }
        )
    }
}

private fun formatTransferBytes(bytes: Long): String {
    if (bytes < 0L) return "Unknown size"
    if (bytes < 1024L) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024.0) return String.format(java.util.Locale.ROOT, "%.1f KB", kb)
    val mb = kb / 1024.0
    if (mb < 1024.0) return String.format(java.util.Locale.ROOT, "%.1f MB", mb)
    return String.format(java.util.Locale.ROOT, "%.2f GB", mb / 1024.0)
}

@Composable
fun IncomingTransferDialog(
    state: IncomingTransferState?,
    onAccept: (String) -> Unit,
    onRefuse: (String) -> Unit,
    onDismiss: () -> Unit
) {
    if (state == null) return
    val isPending = state.phase == "pending"
    val isReceiving = state.phase == "receiving"
    val isInstalling = state.phase == "installing"
    val isTerminal = state.phase == "done" || state.phase == "refused" || state.phase == "error"

    Dialog(onDismissRequest = { if (isTerminal) onDismiss() }) {
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = SpaceBlack,
            border = BorderStroke(1.dp, BorderSlate),
            modifier = Modifier
                .fillMaxWidth()
                .padding(4.dp)
        ) {
            Column(
                modifier = Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    when (state.phase) {
                        "done" -> Icon(Icons.Default.CheckCircle, contentDescription = null, tint = EmeraldSync, modifier = Modifier.size(22.dp))
                        "refused", "error" -> Icon(Icons.Default.Cancel, contentDescription = null, tint = RoseRuby, modifier = Modifier.size(22.dp))
                        else -> CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.5.dp,
                            color = IndigoGlow
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = when (state.phase) {
                                "pending" -> "Incoming LAN Transfer"
                                "receiving" -> "Receiving State..."
                                "installing" -> "Installing State..."
                                "done" -> "Transfer Complete"
                                "refused" -> "Transfer Refused"
                                else -> "Transfer Failed"
                            },
                            color = TextPrimary,
                            fontWeight = FontWeight.Bold,
                            fontSize = 16.sp
                        )
                        Text(
                            text = state.senderName + if (state.senderPlatform.isNotBlank()) " · ${state.senderPlatform}" else "",
                            color = TextMuted,
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Surface(shape = RoundedCornerShape(12.dp), color = SurfaceSlate) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("Root Directory", color = TextMuted, fontSize = 11.sp)
                            Text(
                                state.rootName,
                                color = EmeraldSync,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = FontFamily.Monospace
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                if (isReceiving) "Received" else "Size",
                                color = TextMuted,
                                fontSize = 11.sp
                            )
                            Text(
                                text = when {
                                    isReceiving && state.totalBytes > 0L ->
                                        "${formatTransferBytes(state.receivedBytes)} / ${formatTransferBytes(state.totalBytes)}"
                                    isReceiving -> formatTransferBytes(state.receivedBytes)
                                    state.totalBytes > 0L -> formatTransferBytes(state.totalBytes)
                                    else -> "Pending..."
                                },
                                color = TextSecondary,
                                fontSize = 11.sp,
                                fontFamily = FontFamily.Monospace
                            )
                        }
                    }
                }

                if (isReceiving || isInstalling) {
                    if (isReceiving && state.percent >= 0) {
                        LinearProgressIndicator(
                            progress = { (state.percent.coerceIn(0, 100) / 100f) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(8.dp),
                            color = IndigoAccent,
                            trackColor = BorderSlate
                        )
                        Text(
                            text = "${state.percent}%",
                            color = IndigoGlow,
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace
                        )
                    } else {
                        LinearProgressIndicator(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(8.dp),
                            color = IndigoAccent,
                            trackColor = BorderSlate
                        )
                    }
                }

                if (state.message.isNotBlank()) {
                    Text(
                        text = state.message,
                        color = when (state.phase) {
                            "refused", "error" -> RoseRuby
                            "done" -> EmeraldSync
                            "pending" -> AmberGlow
                            else -> TextSecondary
                        },
                        fontSize = 12.sp,
                        lineHeight = 17.sp
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    when {
                        isPending -> {
                            TextButton(onClick = { onRefuse(state.id) }) {
                                Text("Refuse", color = RoseRuby, fontWeight = FontWeight.Bold)
                            }
                            Spacer(Modifier.width(8.dp))
                            Button(
                                onClick = { onAccept(state.id) },
                                colors = ButtonDefaults.buttonColors(containerColor = IndigoAccent),
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Text("Accept & Replace", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                        isReceiving -> {
                            Button(
                                onClick = { onRefuse(state.id) },
                                colors = ButtonDefaults.buttonColors(containerColor = RoseRuby),
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Text("Refuse & Cancel", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                        isInstalling -> {
                            Text("Please wait...", color = TextMuted, fontSize = 12.sp)
                        }
                        else -> {
                            Button(
                                onClick = onDismiss,
                                colors = ButtonDefaults.buttonColors(containerColor = IndigoAccent),
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Text("Close", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }
        }
    }
}
