package com.esper.android.ui.bookshelf

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Tag
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.esper.android.data.model.WorkspaceEntity
import com.esper.android.data.vault.VaultManager.RootBookEntry
import com.esper.android.ui.theme.*
import kotlinx.coroutines.delay

/**
 * Computes a fuzzy relevance score for [query] against [target], matching the
 * desktop Command Palette ranking. Returns null when [query] is not a
 * subsequence of [target].
 */
internal fun envFuzzyScore(query: String, target: String): Double? {
    val q = query.trim().lowercase()
    val t = target.lowercase()
    if (q.isEmpty()) return 0.0
    if (t == q) return 1000.0
    if (t.startsWith(q)) return 800.0 - (t.length - q.length)

    val subIdx = t.indexOf(q)
    if (subIdx != -1) {
        val boundaryBonus = if (subIdx == 0 || t[subIdx - 1] in " _-/") 120.0 else 0.0
        return 500.0 + boundaryBonus - subIdx
    }

    var qi = 0
    var score = 100.0
    var lastMatch = -2
    for (ti in t.indices) {
        if (qi >= q.length) break
        if (t[ti] == q[qi]) {
            if (ti == lastMatch + 1) score += 25.0
            if (ti == 0 || t[ti - 1] in " _-/") score += 15.0
            lastMatch = ti
            qi++
        }
    }
    return if (qi == q.length) score - (t.length - q.length) * 0.2 else null
}

/**
 * Mobile-friendly counterpart of the desktop Ctrl+Shift+P environment search
 * palette. Supports fuzzy workspace switching and `workspace/notebook` scoping.
 */
@Composable
fun EnvironmentSearchDialog(
    isOpen: Boolean,
    rootName: String,
    workspaces: List<WorkspaceEntity>,
    activeWorkspaceId: String,
    onLoadNotebooks: suspend () -> List<RootBookEntry>,
    onSelectWorkspace: (workspaceId: String) -> Unit,
    onSelectNotebook: (RootBookEntry) -> Unit,
    onDismiss: () -> Unit
) {
    if (!isOpen) return

    var queryValue by remember { mutableStateOf(TextFieldValue("")) }
    var notebooks by remember { mutableStateOf<List<RootBookEntry>>(emptyList()) }
    var isLoadingIndex by remember { mutableStateOf(false) }

    val focusRequester = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current

    LaunchedEffect(isOpen, rootName) {
        queryValue = TextFieldValue("")
        if (rootName.isNotBlank()) {
            isLoadingIndex = true
            notebooks = try {
                onLoadNotebooks()
            } catch (_: Exception) {
                emptyList()
            } finally {
                isLoadingIndex = false
            }
        } else {
            notebooks = emptyList()
        }
    }

    LaunchedEffect(isOpen) {
        delay(80)
        try {
            focusRequester.requestFocus()
            keyboard?.show()
        } catch (_: Exception) {}
    }

    fun setQueryAtEnd(text: String) {
        queryValue = TextFieldValue(text, TextRange(text.length))
        try {
            focusRequester.requestFocus()
            keyboard?.show()
        } catch (_: Exception) {}
    }

    val rawQuery = queryValue.text
    val slashIdx = rawQuery.indexOf('/')
    val isNotebookMode = slashIdx != -1
    val wsQuery = if (isNotebookMode) rawQuery.substring(0, slashIdx).trim() else rawQuery.trim()
    val bookQuery = if (isNotebookMode) rawQuery.substring(slashIdx + 1).trim() else ""

    val bookCountsByWs = remember(notebooks) {
        notebooks.groupingBy { it.workspaceId }.eachCount()
    }

    val rankedWorkspaces = remember(workspaces, wsQuery, activeWorkspaceId) {
        if (wsQuery.isEmpty()) {
            workspaces.sortedWith(
                compareByDescending<WorkspaceEntity> { it.id == activeWorkspaceId }
                    .thenBy(String.CASE_INSENSITIVE_ORDER) { it.name }
            )
        } else {
            workspaces.mapNotNull { ws ->
                envFuzzyScore(wsQuery, ws.name)?.let { score -> ws to score }
            }.sortedWith(
                compareByDescending<Pair<WorkspaceEntity, Double>> { it.second }
                    .thenBy(String.CASE_INSENSITIVE_ORDER) { it.first.name }
            ).map { it.first }
        }
    }

    val scopedWorkspace = remember(isNotebookMode, wsQuery, workspaces, activeWorkspaceId, rankedWorkspaces) {
        if (!isNotebookMode) {
            null
        } else if (wsQuery.isEmpty()) {
            workspaces.firstOrNull { it.id == activeWorkspaceId } ?: workspaces.firstOrNull()
        } else {
            workspaces.firstOrNull { it.name.equals(wsQuery, ignoreCase = true) }
                ?: rankedWorkspaces.firstOrNull()
        }
    }

    val rankedNotebooks = remember(isNotebookMode, scopedWorkspace, notebooks, bookQuery) {
        if (!isNotebookMode || scopedWorkspace == null) {
            emptyList()
        } else {
            val inWs = notebooks.filter { it.workspaceId == scopedWorkspace.id }
            if (bookQuery.isEmpty()) {
                inWs
            } else {
                inWs.mapNotNull { book ->
                    val titleScore = envFuzzyScore(bookQuery, book.title)
                    val bestTag = book.tags.mapNotNull { envFuzzyScore(bookQuery, it) }
                        .maxOrNull()?.minus(120.0)
                    val bestDesc = envFuzzyScore(bookQuery, book.description)?.minus(220.0)
                    val best = listOfNotNull(titleScore, bestTag, bestDesc).maxOrNull()
                    best?.let { book to it }
                }.sortedWith(
                    compareByDescending<Pair<RootBookEntry, Double>> { it.second }
                        .thenBy(String.CASE_INSENSITIVE_ORDER) { it.first.title }
                ).map { it.first }
            }
        }
    }

    fun confirmTopMatch() {
        if (isNotebookMode) {
            val target = rankedNotebooks.firstOrNull() ?: return
            onSelectNotebook(target)
            onDismiss()
        } else {
            val targetWs = rankedWorkspaces.firstOrNull() ?: return
            onSelectWorkspace(targetWs.id)
            onDismiss()
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.62f))
                .imePadding()
                .clickable(onClick = onDismiss)
                .padding(horizontal = 14.dp, vertical = 28.dp),
            contentAlignment = Alignment.TopCenter
        ) {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = Color(0xFF070B14),
                border = BorderStroke(1.dp, BorderSlate),
                shadowElevation = 20.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 560.dp)
                    .clickable(enabled = false) {}
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    // Search bar
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Default.Search,
                            contentDescription = null,
                            tint = IndigoGlow,
                            modifier = Modifier.size(19.dp)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Box(
                            modifier = Modifier.weight(1f),
                            contentAlignment = Alignment.CenterStart
                        ) {
                            if (rawQuery.isEmpty()) {
                                Text(
                                    text = if (rootName.isNotBlank()) {
                                        "Search $rootName… add / for notebooks"
                                    } else {
                                        "Select a root directory first…"
                                    },
                                    color = TextMuted,
                                    fontSize = 13.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            BasicTextField(
                                value = queryValue,
                                onValueChange = { queryValue = it },
                                singleLine = true,
                                textStyle = TextStyle(
                                    color = TextPrimary,
                                    fontSize = 14.sp
                                ),
                                cursorBrush = SolidColor(IndigoAccent),
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                                keyboardActions = KeyboardActions(onGo = { confirmTopMatch() }),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .focusRequester(focusRequester)
                                    .onPreviewKeyEvent { event ->
                                        if (event.type == KeyEventType.KeyDown) {
                                            when (event.key) {
                                                Key.Escape -> {
                                                    onDismiss()
                                                    true
                                                }
                                                Key.Tab -> {
                                                    if (!isNotebookMode) {
                                                        val targetWs = rankedWorkspaces.firstOrNull()
                                                        if (targetWs != null) {
                                                            setQueryAtEnd(targetWs.name)
                                                            true
                                                        } else false
                                                    } else false
                                                }
                                                else -> false
                                            }
                                        } else {
                                            false
                                        }
                                    }
                            )
                        }
                        if (isLoadingIndex) {
                            Spacer(modifier = Modifier.width(6.dp))
                            CircularProgressIndicator(
                                modifier = Modifier.size(15.dp),
                                strokeWidth = 2.dp,
                                color = IndigoGlow
                            )
                        }
                        if (rawQuery.isNotEmpty()) {
                            IconButton(
                                onClick = { setQueryAtEnd("") },
                                modifier = Modifier.size(28.dp)
                            ) {
                                Icon(
                                    Icons.Default.Close,
                                    contentDescription = "Clear search",
                                    tint = TextMuted,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                        TextButton(
                            onClick = onDismiss,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                            modifier = Modifier.height(28.dp)
                        ) {
                            Text("Close", color = TextSecondary, fontSize = 11.sp)
                        }
                    }

                    HorizontalDivider(color = BorderSlate.copy(alpha = 0.8f), thickness = 1.dp)

                    // Scope banner when "/" is entered
                    if (isNotebookMode) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(Color(0xFF1E1B4B).copy(alpha = 0.45f))
                                .padding(horizontal = 14.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            if (scopedWorkspace != null) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(
                                        Icons.Default.Folder,
                                        contentDescription = null,
                                        tint = IndigoGlow,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = "Notebooks in ${scopedWorkspace.name}",
                                        color = IndigoGlow,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            } else {
                                Text(
                                    text = "No workspace matches \"$wsQuery\"",
                                    color = RoseRuby,
                                    fontSize = 11.sp,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            Text(
                                text = "Workspaces",
                                color = TextPrimary,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(IndigoAccent.copy(alpha = 0.28f))
                                    .clickable { setQueryAtEnd(wsQuery) }
                                    .padding(horizontal = 8.dp, vertical = 3.dp)
                            )
                        }
                        HorizontalDivider(color = BorderSlate.copy(alpha = 0.55f), thickness = 1.dp)
                    }

                    // Results area
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 120.dp, max = 380.dp)
                    ) {
                        when {
                            rootName.isBlank() -> {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 20.dp, vertical = 34.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = "Select a root directory first to search workspaces and notebooks.",
                                        color = TextSecondary,
                                        fontSize = 12.sp
                                    )
                                }
                            }

                            !isNotebookMode && rankedWorkspaces.isEmpty() -> {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 20.dp, vertical = 34.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = "No workspaces match \"$wsQuery\".",
                                        color = TextMuted,
                                        fontSize = 12.sp
                                    )
                                }
                            }

                            !isNotebookMode -> {
                                LazyColumn(
                                    contentPadding = PaddingValues(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    item(key = "header-ws") {
                                        Text(
                                            text = "WORKSPACES (${rankedWorkspaces.size})",
                                            color = TextMuted,
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Bold,
                                            letterSpacing = 0.8.sp,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                        )
                                    }
                                    items(rankedWorkspaces, key = { it.id }) { ws ->
                                        val isActive = ws.id == activeWorkspaceId
                                        val count = bookCountsByWs[ws.id]
                                        Surface(
                                            onClick = {
                                                onSelectWorkspace(ws.id)
                                                onDismiss()
                                            },
                                            shape = RoundedCornerShape(12.dp),
                                            color = if (isActive) IndigoAccent.copy(alpha = 0.16f) else CosmicSlate.copy(alpha = 0.65f),
                                            border = BorderStroke(
                                                1.dp,
                                                if (isActive) IndigoAccent.copy(alpha = 0.45f) else BorderSlate.copy(alpha = 0.6f)
                                            ),
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.SpaceBetween
                                            ) {
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    modifier = Modifier.weight(1f)
                                                ) {
                                                    Icon(
                                                        Icons.Default.Folder,
                                                        contentDescription = null,
                                                        tint = if (isActive) IndigoGlow else TextMuted,
                                                        modifier = Modifier.size(18.dp)
                                                    )
                                                    Spacer(modifier = Modifier.width(10.dp))
                                                    Column(modifier = Modifier.weight(1f)) {
                                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                                            Text(
                                                                text = ws.name,
                                                                color = TextPrimary,
                                                                fontSize = 13.sp,
                                                                fontWeight = FontWeight.SemiBold,
                                                                maxLines = 1,
                                                                overflow = TextOverflow.Ellipsis,
                                                                modifier = Modifier.weight(1f, fill = false)
                                                            )
                                                            if (isActive) {
                                                                Spacer(modifier = Modifier.width(6.dp))
                                                                Surface(
                                                                    shape = RoundedCornerShape(5.dp),
                                                                    color = EmeraldSync.copy(alpha = 0.16f)
                                                                ) {
                                                                    Text(
                                                                        text = "ACTIVE",
                                                                        color = EmeraldSync,
                                                                        fontSize = 8.sp,
                                                                        fontWeight = FontWeight.Bold,
                                                                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                                                                    )
                                                                }
                                                            }
                                                        }
                                                        if (count != null) {
                                                            Text(
                                                                text = "$count notebook${if (count == 1) "" else "s"}",
                                                                color = TextMuted,
                                                                fontSize = 10.sp,
                                                                fontFamily = FontFamily.Monospace
                                                            )
                                                        }
                                                    }
                                                }
                                                Spacer(modifier = Modifier.width(8.dp))
                                                Surface(
                                                    onClick = { setQueryAtEnd(ws.name + "/") },
                                                    shape = RoundedCornerShape(8.dp),
                                                    color = SpaceBlack,
                                                    border = BorderStroke(1.dp, IndigoAccent.copy(alpha = 0.45f))
                                                ) {
                                                    Row(
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
                                                    ) {
                                                        Text(
                                                            text = "/",
                                                            color = IndigoGlow,
                                                            fontSize = 12.sp,
                                                            fontWeight = FontWeight.Bold,
                                                            fontFamily = FontFamily.Monospace
                                                        )
                                                        Icon(
                                                            Icons.Default.ChevronRight,
                                                            contentDescription = "Browse notebooks in ${ws.name}",
                                                            tint = IndigoGlow,
                                                            modifier = Modifier.size(14.dp)
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }

                            scopedWorkspace == null -> {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 20.dp, vertical = 34.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = "No workspace matched \"$wsQuery\". Tap Workspaces to go back.",
                                        color = TextMuted,
                                        fontSize = 12.sp
                                    )
                                }
                            }

                            rankedNotebooks.isEmpty() -> {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 20.dp, vertical = 34.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = when {
                                            isLoadingIndex -> "Indexing notebooks in ${scopedWorkspace.name}…"
                                            bookQuery.isNotEmpty() -> "No notebooks in \"${scopedWorkspace.name}\" match \"$bookQuery\"."
                                            else -> "No notebooks in \"${scopedWorkspace.name}\"."
                                        },
                                        color = TextMuted,
                                        fontSize = 12.sp
                                    )
                                }
                            }

                            else -> {
                                LazyColumn(
                                    contentPadding = PaddingValues(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    item(key = "header-books") {
                                        Text(
                                            text = "${scopedWorkspace.name} / NOTEBOOKS (${rankedNotebooks.size})",
                                            color = TextMuted,
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Bold,
                                            letterSpacing = 0.6.sp,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                        )
                                    }
                                    items(
                                        rankedNotebooks,
                                        key = { "${it.workspaceId}:${it.id}" }
                                    ) { book ->
                                        Surface(
                                            onClick = {
                                                onSelectNotebook(book)
                                                onDismiss()
                                            },
                                            shape = RoundedCornerShape(12.dp),
                                            color = CosmicSlate.copy(alpha = 0.72f),
                                            border = BorderStroke(1.dp, BorderSlate.copy(alpha = 0.65f)),
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Icon(
                                                    Icons.AutoMirrored.Filled.MenuBook,
                                                    contentDescription = null,
                                                    tint = IndigoGlow,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                                Spacer(modifier = Modifier.width(10.dp))
                                                Column(modifier = Modifier.weight(1f)) {
                                                    Text(
                                                        text = book.title,
                                                        color = TextPrimary,
                                                        fontSize = 13.sp,
                                                        fontWeight = FontWeight.SemiBold,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                    Spacer(modifier = Modifier.height(2.dp))
                                                    Row(
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                                                    ) {
                                                        Text(
                                                            text = "${book.workspaceName} · ${book.chapterCount} ch",
                                                            color = TextMuted,
                                                            fontSize = 10.sp,
                                                            fontFamily = FontFamily.Monospace
                                                        )
                                                        book.tags.take(2).forEach { tag ->
                                                            Surface(
                                                                shape = RoundedCornerShape(4.dp),
                                                                color = SpaceBlack
                                                            ) {
                                                                Row(
                                                                    verticalAlignment = Alignment.CenterVertically,
                                                                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                                                                ) {
                                                                    Icon(
                                                                        Icons.Default.Tag,
                                                                        contentDescription = null,
                                                                        tint = IndigoGlow,
                                                                        modifier = Modifier.size(8.dp)
                                                                    )
                                                                    Spacer(modifier = Modifier.width(2.dp))
                                                                    Text(
                                                                        text = tag,
                                                                        color = TextSecondary,
                                                                        fontSize = 9.sp,
                                                                        maxLines = 1
                                                                    )
                                                                }
                                                            }
                                                        }
                                                    }
                                                }
                                                Icon(
                                                    Icons.Default.ChevronRight,
                                                    contentDescription = "Open",
                                                    tint = IndigoGlow,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    HorizontalDivider(color = BorderSlate.copy(alpha = 0.7f), thickness = 1.dp)

                    // Compact footer hint
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(Color(0xFF050811))
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (isNotebookMode) {
                                "Tap a notebook to open"
                            } else {
                                "Tap / to browse notebooks"
                            },
                            color = TextMuted,
                            fontSize = 10.sp
                        )
                        Text(
                            text = "Environment Search",
                            color = IndigoGlow.copy(alpha = 0.8f),
                            fontSize = 10.sp,
                            fontFamily = FontFamily.Monospace
                        )
                    }
                }
            }
        }
    }
}
