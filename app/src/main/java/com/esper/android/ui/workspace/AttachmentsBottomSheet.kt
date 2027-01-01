package com.esper.android.ui.workspace

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.esper.android.data.model.CanvasEntity
import com.esper.android.ui.components.ConfirmDeleteDialog
import com.esper.android.ui.components.LocalReadOnlyMode
import com.esper.android.ui.theme.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AttachmentsBottomSheet(
    canvases: List<CanvasEntity>,
    selectedIndex: Int,
    onSelectCanvas: (Int) -> Unit,
    onAddAttachment: (title: String, kind: String, payload: String) -> Unit,
    onDeleteAttachment: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val isReadOnly = LocalReadOnlyMode.current
    var showDialog by remember { mutableStateOf(false) }
    var title by remember { mutableStateOf("") }
    var kind by remember { mutableStateOf("html") }
    var payload by remember { mutableStateOf("") }
    var canvasToDelete by remember { mutableStateOf<CanvasEntity?>(null) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = CosmicSlate,
        contentColor = TextPrimary
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Companion Visuals & Attachments (${canvases.size})",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary
                )
                if (!isReadOnly) {
                    IconButton(onClick = { showDialog = true }) {
                        Icon(Icons.Default.Add, contentDescription = "Add", tint = EmeraldSync)
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            if (canvases.isEmpty()) {
                Text("No companion visuals attached yet.", color = TextMuted, fontSize = 13.sp)
            } else {
                LazyColumn(modifier = Modifier.fillMaxWidth().weight(1f, fill = false)) {
                    itemsIndexed(canvases) { idx, canvas ->
                        val isSelected = idx == selectedIndex
                        Surface(
                            onClick = {
                                onSelectCanvas(idx)
                                onDismiss()
                            },
                            shape = RoundedCornerShape(12.dp),
                            color = if (isSelected) SurfaceSlate else SpaceBlack,
                            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = canvas.title,
                                        fontWeight = FontWeight.Bold,
                                        color = TextPrimary,
                                        fontSize = 13.sp
                                    )
                                    Text(
                                        text = "Type: ${canvas.kind.uppercase()}",
                                        color = IndigoGlow,
                                        fontSize = 10.sp
                                    )
                                }
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    if (isSelected) {
                                        Icon(
                                            Icons.Default.Check,
                                            contentDescription = null,
                                            tint = EmeraldSync,
                                            modifier = Modifier.size(16.dp).padding(end = 8.dp)
                                        )
                                    }
                                    if (!isReadOnly) {
                                        IconButton(
                                            onClick = { canvasToDelete = canvas },
                                            modifier = Modifier.size(24.dp)
                                        ) {
                                            Icon(
                                                Icons.Default.Delete,
                                                contentDescription = "Delete",
                                                tint = RoseRuby.copy(alpha = 0.8f),
                                                modifier = Modifier.size(16.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(30.dp))
        }
    }

    if (showDialog) {
        Dialog(
            onDismissRequest = { showDialog = false },
            properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
        ) {
            Scaffold(
                containerColor = Color(0xFF030712),
                topBar = {
                    TopAppBar(
                        title = {
                            Column {
                                Text("Companion Visual", fontSize = 11.sp, color = IndigoGlow)
                                Text("Attach New Visual", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = TextPrimary)
                            }
                        },
                        navigationIcon = {
                            IconButton(onClick = { showDialog = false }) {
                                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = TextPrimary)
                            }
                        },
                        actions = {
                            Button(
                                onClick = {
                                    val finalTitle = when (kind) {
                                        "excalidraw" -> title.trim().ifBlank { "Whiteboard Canvas" }
                                        else -> title.trim()
                                    }
                                    val finalPayload = if (kind == "excalidraw" && payload.isBlank()) "{\"elements\":[]}" else payload.trim()
                                    if (finalPayload.isNotBlank() && (kind == "excalidraw" || finalTitle.isNotBlank())) {
                                        onAddAttachment(finalTitle, kind, finalPayload)
                                        title = ""
                                        payload = ""
                                        showDialog = false
                                    }
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = EmeraldSync),
                                shape = RoundedCornerShape(10.dp),
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                                modifier = Modifier.padding(end = 8.dp)
                            ) {
                                Text("Attach", color = Color.Black, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                            }
                        },
                        colors = TopAppBarDefaults.topAppBarColors(containerColor = CosmicSlate)
                    )
                }
            ) { innerPadding ->
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .background(Color(0xFF030712))
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(CosmicSlate)
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(
                                selected = kind == "html",
                                onClick = { kind = "html" },
                                label = { Text("HTML/JS Sim") }
                            )
                            FilterChip(
                                selected = kind == "excalidraw",
                                onClick = {
                                    kind = "excalidraw"
                                    if (payload.isBlank()) payload = "{\"elements\":[]}"
                                },
                                label = { Text("Drawing") }
                            )
                        }

                        OutlinedTextField(
                            value = title,
                            onValueChange = { title = it },
                            label = { Text("Visual Title") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    Surface(
                        color = SurfaceSlate,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = if (kind == "excalidraw") "Drawing JSON (elements)" else "HTML5 / WebGL / Canvas Code",
                                color = TextSecondary,
                                fontSize = 11.sp,
                                fontFamily = FontFamily.Monospace
                            )
                            Text("${payload.length} bytes", color = TextMuted, fontSize = 11.sp)
                        }
                    }

                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .imePadding()
                            .verticalScroll(rememberScrollState())
                            .padding(16.dp)
                    ) {
                        if (payload.isEmpty()) {
                            Text(
                                text = if (kind == "excalidraw") "{\"elements\":[]}" else "<!DOCTYPE html>\n<html>\n<body>\n\n</body>\n</html>",
                                fontFamily = FontFamily.Monospace,
                                fontSize = 13.sp,
                                color = TextMuted.copy(alpha = 0.5f),
                                lineHeight = 19.sp
                            )
                        }
                        BasicTextField(
                            value = payload,
                            onValueChange = { payload = it },
                            textStyle = TextStyle(
                                fontFamily = FontFamily.Monospace,
                                fontSize = 13.sp,
                                color = Color(0xFF818CF8),
                                lineHeight = 19.sp
                            ),
                            cursorBrush = SolidColor(IndigoAccent),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 320.dp)
                        )
                    }
                }
            }
        }
    }

    canvasToDelete?.let { canvas ->
        ConfirmDeleteDialog(
            title = "Delete Companion Visual",
            message = "Are you sure you want to delete \u201C${canvas.title}\u201D?",
            onConfirm = {
                onDeleteAttachment(canvas.id)
                canvasToDelete = null
            },
            onDismiss = { canvasToDelete = null }
        )
    }
}
