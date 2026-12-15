package com.esper.android.ui.workspace

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Attachment
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.esper.android.data.model.CanvasEntity
import com.esper.android.data.model.PageEntity
import com.esper.android.ui.components.ConfirmDeleteDialog
import com.esper.android.ui.components.LocalReadOnlyMode
import com.esper.android.ui.lexical.KEPLER_LLM_TXT
import com.esper.android.ui.theme.*
import kotlinx.coroutines.delay

@Composable
fun ChapterDrawerContent(
    pages: List<PageEntity>,
    canvases: List<CanvasEntity>,
    activePageIndex: Int,
    onSelectPage: (Int) -> Unit,
    onCreatePage: (title: String, parentId: String?) -> Unit,
    onDeletePage: (String) -> Unit,
    onReorderPages: (fromIndex: Int, toIndex: Int) -> Unit = { _, _ -> }
) {
    val isReadOnly = LocalReadOnlyMode.current
    val context = LocalContext.current
    var showCreateDialog by remember { mutableStateOf(false) }
    var newPageTitle by remember { mutableStateOf("") }
    var selectedParentId by remember { mutableStateOf<String?>(null) }
    var pageToDelete by remember { mutableStateOf<PageEntity?>(null) }
    var llmCopied by remember { mutableStateOf(false) }

    LaunchedEffect(llmCopied) {
        if (llmCopied) {
            delay(2000)
            llmCopied = false
        }
    }

    ModalDrawerSheet(
        drawerContainerColor = CosmicSlate,
        drawerContentColor = TextPrimary,
        modifier = Modifier.width(310.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.AutoMirrored.Filled.MenuBook, contentDescription = null, tint = IndigoGlow, modifier = Modifier.size(20.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Chapters (${pages.size})",
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp,
                        color = TextPrimary
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Surface(
                        onClick = {
                            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            clipboard.setPrimaryClip(ClipData.newPlainText("Kepler llm.txt", KEPLER_LLM_TXT))
                            llmCopied = true
                            Toast.makeText(context, "Copied llm.txt to clipboard", Toast.LENGTH_SHORT).show()
                        },
                        shape = RoundedCornerShape(8.dp),
                        color = if (llmCopied) EmeraldSync.copy(alpha = 0.2f) else IndigoAccent.copy(alpha = 0.16f),
                        border = BorderStroke(
                            1.dp,
                            if (llmCopied) EmeraldSync.copy(alpha = 0.6f) else IndigoAccent.copy(alpha = 0.45f)
                        )
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = if (llmCopied) Icons.Default.Check else Icons.Default.ContentCopy,
                                contentDescription = "Copy llm.txt",
                                tint = if (llmCopied) EmeraldSync else IndigoGlow,
                                modifier = Modifier.size(12.dp)
                            )
                            Text(
                                text = if (llmCopied) "Copied" else "llm.txt",
                                color = if (llmCopied) EmeraldSync else IndigoGlow,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = FontFamily.Monospace
                            )
                        }
                    }
                    if (!isReadOnly) {
                        IconButton(onClick = {
                            selectedParentId = null
                            showCreateDialog = true
                        }) {
                            Icon(Icons.Default.Add, contentDescription = "Add Chapter", tint = IndigoAccent)
                        }
                    }
                }
            }

            Text(
                text = "Use arrows to reorder chapters up & down",
                color = TextMuted,
                fontSize = 11.sp,
                modifier = Modifier.padding(bottom = 12.dp)
            )

            HorizontalDivider(color = BorderSlate, thickness = 1.dp)
            Spacer(modifier = Modifier.height(10.dp))

            LazyColumn(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                itemsIndexed(pages, key = { idx, p -> "${p.id}_$idx" }) { index, page ->
                    val isSelected = index == activePageIndex
                    val isSubpage = page.parentId != null
                    val hasAttachment = canvases.any { it.assignedChapter == index + 1 }

                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = if (isSelected) Color(0xFF312E81) else Color.Transparent,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = if (isSubpage) 18.dp else 0.dp)
                            .clickable { onSelectPage(index) }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 7.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.weight(1f)
                            ) {
                                Text(
                                    text = "${index + 1}.",
                                    color = if (isSelected) IndigoGlow else TextMuted,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.width(22.dp)
                                )
                                Text(
                                    text = page.title,
                                    color = if (isSelected) TextPrimary else TextSecondary,
                                    fontSize = 13.sp,
                                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                    maxLines = 1,
                                    modifier = Modifier.weight(1f)
                                )
                                if (hasAttachment) {
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Icon(
                                        Icons.Default.Attachment,
                                        contentDescription = "Attachment",
                                        tint = EmeraldSync,
                                        modifier = Modifier.size(12.dp)
                                    )
                                }
                            }

                            if (!isReadOnly) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    if (!isSubpage) {
                                        IconButton(
                                            onClick = { onReorderPages(index, index - 1) },
                                            enabled = index > 0,
                                            modifier = Modifier.size(24.dp)
                                        ) {
                                            Icon(
                                                Icons.Default.KeyboardArrowUp,
                                                contentDescription = "Move Up",
                                                tint = if (index > 0) IndigoGlow else TextMuted.copy(alpha = 0.3f),
                                                modifier = Modifier.size(16.dp)
                                            )
                                        }
                                        IconButton(
                                            onClick = { onReorderPages(index, index + 1) },
                                            enabled = index < pages.size - 1,
                                            modifier = Modifier.size(24.dp)
                                        ) {
                                            Icon(
                                                Icons.Default.KeyboardArrowDown,
                                                contentDescription = "Move Down",
                                                tint = if (index < pages.size - 1) IndigoGlow else TextMuted.copy(alpha = 0.3f),
                                                modifier = Modifier.size(16.dp)
                                            )
                                        }
                                    }

                                    IconButton(
                                        onClick = {
                                            selectedParentId = page.id
                                            showCreateDialog = true
                                        },
                                        modifier = Modifier.size(24.dp)
                                    ) {
                                        Icon(Icons.Default.Add, contentDescription = "Subchapter", tint = TextMuted, modifier = Modifier.size(14.dp))
                                    }
                                    IconButton(
                                        onClick = { pageToDelete = page },
                                        modifier = Modifier.size(26.dp)
                                    ) {
                                        Icon(
                                            Icons.Default.Delete,
                                            contentDescription = "Delete chapter",
                                            tint = RoseRuby.copy(alpha = 0.85f),
                                            modifier = Modifier.size(15.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showCreateDialog) {
        AlertDialog(
            onDismissRequest = { showCreateDialog = false },
            title = {
                Text(
                    text = if (selectedParentId != null) "New Subchapter" else "New Chapter",
                    color = TextPrimary
                )
            },
            text = {
                OutlinedTextField(
                    value = newPageTitle,
                    onValueChange = { newPageTitle = it },
                    label = { Text("Chapter Title") },
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (newPageTitle.isNotBlank()) {
                            onCreatePage(newPageTitle.trim(), selectedParentId)
                            newPageTitle = ""
                            showCreateDialog = false
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = IndigoAccent)
                ) {
                    Text("Add")
                }
            },
            dismissButton = {
                TextButton(onClick = { showCreateDialog = false }) {
                    Text("Cancel", color = TextSecondary)
                }
            },
            containerColor = CosmicSlate
        )
    }

    pageToDelete?.let { page ->
        ConfirmDeleteDialog(
            title = "Delete Chapter",
            message = "Are you sure you want to delete \u201C${page.title}\u201D and any subchapters?",
            onConfirm = {
                onDeletePage(page.id)
                pageToDelete = null
            },
            onDismiss = { pageToDelete = null }
        )
    }
}
