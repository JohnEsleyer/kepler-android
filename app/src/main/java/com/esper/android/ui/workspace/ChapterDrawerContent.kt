package com.esper.android.ui.workspace

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Attachment
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DriveFileMove
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.esper.android.data.model.BookVolume
import com.esper.android.data.model.CanvasEntity
import com.esper.android.data.model.PageEntity
import com.esper.android.data.model.VolumeHelper
import com.esper.android.ui.components.ConfirmDeleteDialog
import com.esper.android.ui.components.LocalReadOnlyMode
import com.esper.android.ui.theme.*

@Composable
fun ChapterDrawerContent(
    pages: List<PageEntity>,
    canvases: List<CanvasEntity>,
    activePageIndex: Int,
    volumes: List<BookVolume> = VolumeHelper.DEFAULT_VOLUMES,
    activeVolume: Int = 1,
    onSelectVolume: (Int) -> Unit = {},
    onCreateVolume: (title: String?) -> Unit = {},
    onRenameVolume: (volumeNumber: Int, newTitle: String) -> Unit = { _, _ -> },
    onDeleteVolume: (volumeNumber: Int) -> Unit = {},
    onMovePageToVolume: (pageId: String, targetVolume: Int) -> Unit = { _, _ -> },
    onSelectPage: (Int) -> Unit,
    onCreatePage: (title: String, parentId: String?, volume: Int) -> Unit,
    onDeletePage: (String) -> Unit,
    onReorderPages: (fromIndex: Int, toIndex: Int) -> Unit = { _, _ -> },
    onCloseDrawer: () -> Unit = {}
) {
    val isReadOnly = LocalReadOnlyMode.current
    var showCreateDialog by remember { mutableStateOf(false) }
    var newPageTitle by remember { mutableStateOf("") }
    var selectedParentId by remember { mutableStateOf<String?>(null) }
    var pageToDelete by remember { mutableStateOf<PageEntity?>(null) }
    var showVolumeMenu by remember { mutableStateOf(false) }
    var showCreateVolumeDialog by remember { mutableStateOf(false) }
    var newVolumeTitle by remember { mutableStateOf("") }
    var volumeToRename by remember { mutableStateOf<BookVolume?>(null) }
    var renameVolumeTitle by remember { mutableStateOf("") }
    var volumeToDelete by remember { mutableStateOf<BookVolume?>(null) }
    var searchQuery by remember { mutableStateOf("") }

    val normalizedVolumes = remember(volumes) { VolumeHelper.normalizeVolumes(volumes) }
    val currentVolumeMeta = remember(normalizedVolumes, activeVolume) {
        normalizedVolumes.find { it.number == activeVolume } ?: normalizedVolumes.first()
    }
    val volumeChapters = remember(pages, currentVolumeMeta) {
        pages.mapIndexedNotNull { globalIndex, page ->
            if (page.volume == currentVolumeMeta.number) globalIndex to page else null
        }
    }
    val volumeCounts = remember(pages) {
        pages.groupingBy { it.volume }.eachCount()
    }
    val nextVolumeNum = remember(normalizedVolumes) {
        VolumeHelper.nextVolumeNumber(normalizedVolumes)
    }
    val normalizedQuery = searchQuery.trim()
    val isSearching = normalizedQuery.isNotEmpty()
    val visibleChapters = remember(volumeChapters, normalizedQuery) {
        if (normalizedQuery.isEmpty()) {
            volumeChapters
        } else {
            volumeChapters.filter { (_, page) ->
                page.title.contains(normalizedQuery, ignoreCase = true)
            }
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
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        Icons.AutoMirrored.Filled.MenuBook,
                        contentDescription = null,
                        tint = IndigoGlow,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = if (normalizedVolumes.size > 1) {
                            "${currentVolumeMeta.title} (${volumeChapters.size})"
                        } else {
                            "Chapters (${volumeChapters.size})"
                        },
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp,
                        color = TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    if (!isReadOnly) {
                        Box {
                            IconButton(
                                onClick = { showVolumeMenu = true },
                                modifier = Modifier.size(34.dp)
                            ) {
                                Icon(
                                    Icons.Default.MoreVert,
                                    contentDescription = "Volume Options",
                                    tint = TextSecondary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            DropdownMenu(
                                expanded = showVolumeMenu,
                                onDismissRequest = { showVolumeMenu = false },
                                containerColor = SurfaceSlate
                            ) {
                                DropdownMenuItem(
                                    text = { Text("New Volume", color = TextPrimary, fontSize = 13.sp) },
                                    leadingIcon = {
                                        Icon(Icons.Default.Add, contentDescription = null, tint = EmeraldSync, modifier = Modifier.size(16.dp))
                                    },
                                    onClick = {
                                        showVolumeMenu = false
                                        newVolumeTitle = VolumeHelper.defaultTitle(nextVolumeNum)
                                        showCreateVolumeDialog = true
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Rename ${currentVolumeMeta.title}", color = TextPrimary, fontSize = 13.sp) },
                                    leadingIcon = {
                                        Icon(Icons.Default.Edit, contentDescription = null, tint = IndigoGlow, modifier = Modifier.size(16.dp))
                                    },
                                    onClick = {
                                        showVolumeMenu = false
                                        renameVolumeTitle = currentVolumeMeta.title
                                        volumeToRename = currentVolumeMeta
                                    }
                                )
                                if (normalizedVolumes.size > 1) {
                                    DropdownMenuItem(
                                        text = { Text("Delete ${currentVolumeMeta.title}", color = RoseRuby, fontSize = 13.sp) },
                                        leadingIcon = {
                                            Icon(Icons.Default.Delete, contentDescription = null, tint = RoseRuby, modifier = Modifier.size(16.dp))
                                        },
                                        onClick = {
                                            showVolumeMenu = false
                                            volumeToDelete = currentVolumeMeta
                                        }
                                    )
                                }
                            }
                        }
                        IconButton(
                            onClick = {
                                selectedParentId = null
                                showCreateDialog = true
                            },
                            modifier = Modifier.size(34.dp)
                        ) {
                            Icon(Icons.Default.Add, contentDescription = "Add Chapter", tint = IndigoAccent)
                        }
                    }
                    IconButton(
                        onClick = onCloseDrawer,
                        modifier = Modifier.size(34.dp)
                    ) {
                        Icon(
                            Icons.Default.ChevronLeft,
                            contentDescription = "Close Chapters Panel",
                            tint = TextPrimary
                        )
                    }
                }
            }

            // Volumes selector strip
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                contentPadding = PaddingValues(vertical = 8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                items(normalizedVolumes, key = { it.number }) { vol ->
                    val isActiveVol = vol.number == currentVolumeMeta.number
                    val count = volumeCounts[vol.number] ?: 0
                    Surface(
                        onClick = { onSelectVolume(vol.number) },
                        shape = RoundedCornerShape(10.dp),
                        color = if (isActiveVol) IndigoAccent else SpaceBlack,
                        border = BorderStroke(
                            1.dp,
                            if (isActiveVol) IndigoGlow else BorderSlate
                        )
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                        ) {
                            Text(
                                text = vol.title,
                                color = if (isActiveVol) TextPrimary else TextSecondary,
                                fontSize = 11.sp,
                                fontWeight = if (isActiveVol) FontWeight.Bold else FontWeight.Medium,
                                maxLines = 1
                            )
                            Text(
                                text = "$count",
                                color = if (isActiveVol) Color.White.copy(alpha = 0.8f) else TextMuted,
                                fontSize = 10.sp
                            )
                        }
                    }
                }

                if (!isReadOnly) {
                    item(key = "add-volume") {
                        Surface(
                            onClick = {
                                newVolumeTitle = VolumeHelper.defaultTitle(nextVolumeNum)
                                showCreateVolumeDialog = true
                            },
                            shape = RoundedCornerShape(10.dp),
                            color = EmeraldSync.copy(alpha = 0.14f),
                            border = BorderStroke(1.dp, EmeraldSync.copy(alpha = 0.45f))
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp)
                            ) {
                                Icon(
                                    Icons.Default.Add,
                                    contentDescription = "New Volume",
                                    tint = EmeraldSync,
                                    modifier = Modifier.size(13.dp)
                                )
                                Spacer(modifier = Modifier.width(3.dp))
                                Text(
                                    text = "Vol",
                                    color = EmeraldSync,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
            }

            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text("Search chapters...", color = TextMuted, fontSize = 12.sp) },
                leadingIcon = {
                    Icon(
                        Icons.Default.Search,
                        contentDescription = null,
                        tint = TextMuted,
                        modifier = Modifier.size(16.dp)
                    )
                },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(
                            onClick = { searchQuery = "" },
                            modifier = Modifier.size(30.dp)
                        ) {
                            Icon(
                                Icons.Default.Close,
                                contentDescription = "Clear search",
                                tint = TextMuted,
                                modifier = Modifier.size(14.dp)
                            )
                        }
                    }
                },
                singleLine = true,
                textStyle = TextStyle(fontSize = 12.sp, color = TextPrimary),
                shape = RoundedCornerShape(12.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = SpaceBlack,
                    unfocusedContainerColor = SpaceBlack,
                    focusedTextColor = TextPrimary,
                    unfocusedTextColor = TextPrimary,
                    focusedBorderColor = IndigoAccent,
                    unfocusedBorderColor = BorderSlate,
                    cursorColor = IndigoAccent
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 8.dp)
            )

            Text(
                text = if (isSearching) {
                    "${visibleChapters.size} of ${volumeChapters.size} chapters match"
                } else {
                    "Use arrows to reorder chapters up & down"
                },
                color = TextMuted,
                fontSize = 11.sp,
                modifier = Modifier.padding(bottom = 10.dp)
            )

            HorizontalDivider(color = BorderSlate, thickness = 1.dp)
            Spacer(modifier = Modifier.height(10.dp))

            if (volumeChapters.isEmpty()) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "No chapters in ${currentVolumeMeta.title}",
                            color = TextSecondary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium
                        )
                        if (!isReadOnly) {
                            OutlinedButton(
                                onClick = {
                                    selectedParentId = null
                                    showCreateDialog = true
                                },
                                border = BorderStroke(1.dp, IndigoAccent.copy(alpha = 0.6f))
                            ) {
                                Icon(
                                    Icons.Default.Add,
                                    contentDescription = null,
                                    tint = IndigoGlow,
                                    modifier = Modifier.size(15.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Add Chapter", color = IndigoGlow, fontSize = 12.sp)
                            }
                        }
                    }
                }
            } else if (visibleChapters.isEmpty()) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = "No chapters match \u201C$normalizedQuery\u201D",
                            color = TextSecondary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium
                        )
                        TextButton(onClick = { searchQuery = "" }) {
                            Text("Clear search", color = IndigoGlow, fontSize = 12.sp)
                        }
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    itemsIndexed(
                        visibleChapters,
                        key = { _, (globalIdx, p) -> "${p.id}_$globalIdx" }
                    ) { volIdx, (globalIndex, page) ->
                        val volumePosition = volumeChapters
                            .indexOfFirst { it.second.id == page.id }
                            .takeIf { it >= 0 } ?: volIdx
                        val isSelected = globalIndex == activePageIndex
                        val isSubpage = page.parentId != null
                        val hasAttachment = canvases.any { it.assignedChapter == globalIndex + 1 }
                        var showChapterMenu by remember(page.id) { mutableStateOf(false) }

                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = if (isSelected) Color(0xFF312E81) else Color.Transparent,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = if (isSubpage) 18.dp else 0.dp)
                                .clickable { onSelectPage(globalIndex) }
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
                                        text = "${volumePosition + 1}.",
                                        color = if (isSelected) IndigoGlow else TextMuted,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.width(24.dp)
                                    )
                                    Text(
                                        text = page.title,
                                        color = if (isSelected) TextPrimary else TextSecondary,
                                        fontSize = 13.sp,
                                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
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
                                        if (!isSubpage && !isSearching) {
                                            IconButton(
                                                onClick = {
                                                    val prevGlobal = volumeChapters.getOrNull(volumePosition - 1)?.first
                                                    if (prevGlobal != null) {
                                                        onReorderPages(globalIndex, prevGlobal)
                                                    }
                                                },
                                                enabled = volumePosition > 0,
                                                modifier = Modifier.size(24.dp)
                                            ) {
                                                Icon(
                                                    Icons.Default.KeyboardArrowUp,
                                                    contentDescription = "Move Up",
                                                    tint = if (volumePosition > 0) IndigoGlow else TextMuted.copy(alpha = 0.3f),
                                                    modifier = Modifier.size(16.dp)
                                                )
                                            }
                                            IconButton(
                                                onClick = {
                                                    val nextGlobal = volumeChapters.getOrNull(volumePosition + 1)?.first
                                                    if (nextGlobal != null) {
                                                        onReorderPages(globalIndex, nextGlobal)
                                                    }
                                                },
                                                enabled = volumePosition < volumeChapters.lastIndex,
                                                modifier = Modifier.size(24.dp)
                                            ) {
                                                Icon(
                                                    Icons.Default.KeyboardArrowDown,
                                                    contentDescription = "Move Down",
                                                    tint = if (volumePosition < volumeChapters.lastIndex) IndigoGlow else TextMuted.copy(alpha = 0.3f),
                                                    modifier = Modifier.size(16.dp)
                                                )
                                            }
                                        }

                                        Box {
                                            IconButton(
                                                onClick = { showChapterMenu = true },
                                                modifier = Modifier.size(26.dp)
                                            ) {
                                                Icon(
                                                    Icons.Default.MoreVert,
                                                    contentDescription = "Chapter actions",
                                                    tint = TextMuted,
                                                    modifier = Modifier.size(15.dp)
                                                )
                                            }
                                            DropdownMenu(
                                                expanded = showChapterMenu,
                                                onDismissRequest = { showChapterMenu = false },
                                                containerColor = SurfaceSlate
                                            ) {
                                                if (normalizedVolumes.size > 1 && !isSubpage) {
                                                    normalizedVolumes
                                                        .filter { it.number != page.volume }
                                                        .forEach { targetVol ->
                                                            DropdownMenuItem(
                                                                text = {
                                                                    Text(
                                                                        "Move to ${targetVol.title}",
                                                                        color = TextPrimary,
                                                                        fontSize = 12.sp
                                                                    )
                                                                },
                                                                leadingIcon = {
                                                                    Icon(
                                                                        Icons.Default.DriveFileMove,
                                                                        contentDescription = null,
                                                                        tint = IndigoGlow,
                                                                        modifier = Modifier.size(15.dp)
                                                                    )
                                                                },
                                                                onClick = {
                                                                    showChapterMenu = false
                                                                    onMovePageToVolume(page.id, targetVol.number)
                                                                }
                                                            )
                                                        }
                                                    HorizontalDivider(color = BorderSlate)
                                                }
                                                DropdownMenuItem(
                                                    text = { Text("Add Subchapter", color = TextPrimary, fontSize = 12.sp) },
                                                    leadingIcon = {
                                                        Icon(Icons.Default.Add, contentDescription = null, tint = TextSecondary, modifier = Modifier.size(15.dp))
                                                    },
                                                    onClick = {
                                                        showChapterMenu = false
                                                        selectedParentId = page.id
                                                        showCreateDialog = true
                                                    }
                                                )
                                                DropdownMenuItem(
                                                    text = { Text("Delete Chapter", color = RoseRuby, fontSize = 12.sp) },
                                                    leadingIcon = {
                                                        Icon(Icons.Default.Delete, contentDescription = null, tint = RoseRuby, modifier = Modifier.size(15.dp))
                                                    },
                                                    onClick = {
                                                        showChapterMenu = false
                                                        pageToDelete = page
                                                    }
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
        }
    }

    if (showCreateDialog) {
        AlertDialog(
            onDismissRequest = { showCreateDialog = false },
            title = {
                Text(
                    text = if (selectedParentId != null) {
                        "New Subchapter"
                    } else if (normalizedVolumes.size > 1) {
                        "New Chapter (${currentVolumeMeta.title})"
                    } else {
                        "New Chapter"
                    },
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
                            onCreatePage(newPageTitle.trim(), selectedParentId, currentVolumeMeta.number)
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

    if (showCreateVolumeDialog) {
        AlertDialog(
            onDismissRequest = { showCreateVolumeDialog = false },
            title = { Text("New Volume", color = TextPrimary) },
            text = {
                OutlinedTextField(
                    value = newVolumeTitle,
                    onValueChange = { newVolumeTitle = it },
                    label = { Text("Volume Title") },
                    placeholder = { Text(VolumeHelper.defaultTitle(nextVolumeNum)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onCreateVolume(newVolumeTitle.trim().ifEmpty { null })
                        newVolumeTitle = ""
                        showCreateVolumeDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = EmeraldSync)
                ) {
                    Text("Create")
                }
            },
            dismissButton = {
                TextButton(onClick = { showCreateVolumeDialog = false }) {
                    Text("Cancel", color = TextSecondary)
                }
            },
            containerColor = CosmicSlate
        )
    }

    volumeToRename?.let { vol ->
        AlertDialog(
            onDismissRequest = { volumeToRename = null },
            title = { Text("Rename Volume", color = TextPrimary) },
            text = {
                OutlinedTextField(
                    value = renameVolumeTitle,
                    onValueChange = { renameVolumeTitle = it },
                    label = { Text("Volume Title") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val cleaned = renameVolumeTitle.trim()
                        if (cleaned.isNotEmpty()) {
                            onRenameVolume(vol.number, cleaned)
                            volumeToRename = null
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = IndigoAccent)
                ) {
                    Text("Save")
                }
            },
            dismissButton = {
                TextButton(onClick = { volumeToRename = null }) {
                    Text("Cancel", color = TextSecondary)
                }
            },
            containerColor = CosmicSlate
        )
    }

    volumeToDelete?.let { vol ->
        val chapterCount = volumeCounts[vol.number] ?: 0
        val fallbackNum = VolumeHelper.fallbackVolumeAfterDelete(normalizedVolumes, vol.number)
        val fallbackTitle = normalizedVolumes.find { it.number == fallbackNum }?.title
            ?: fallbackNum?.let { VolumeHelper.defaultTitle(it) }
            ?: "another volume"
        val message = if (chapterCount > 0) {
            "Delete \u201C${vol.title}\u201D? Its $chapterCount chapter(s) will be moved to \u201C$fallbackTitle\u201D."
        } else {
            "Delete empty volume \u201C${vol.title}\u201D?"
        }
        ConfirmDeleteDialog(
            title = "Delete Volume",
            message = message,
            onConfirm = {
                onDeleteVolume(vol.number)
                volumeToDelete = null
            },
            onDismiss = { volumeToDelete = null }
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
