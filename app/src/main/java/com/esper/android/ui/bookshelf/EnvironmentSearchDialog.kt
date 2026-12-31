package com.esper.android.ui.bookshelf

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.AlternateEmail
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FormatQuote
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
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.esper.android.data.model.PageTagHelper
import com.esper.android.data.model.RankedSearchMatch
import com.esper.android.data.model.RootSearchEntry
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
 * Upgraded Quick Switch search palette matching Desktop's Ctrl+Shift+P:
 * - `@id`: search chapters & subpages by unique ID
 * - `#keyword, #keyword`: match one-word keyword tags
 * - `"sentence"`: match closest sentence tags
 * - `workspace/notebook`: browse notebooks inside a workspace
 * - plain text: ranks workspaces + matching chapters/subpages
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EnvironmentSearchDialog(
    isOpen: Boolean,
    rootName: String,
    workspaces: List<WorkspaceEntity>,
    activeWorkspaceId: String,
    onLoadNotebooks: suspend () -> List<RootBookEntry>,
    onLoadSearchEntries: suspend () -> List<RootSearchEntry> = { emptyList() },
    onSelectWorkspace: (workspaceId: String) -> Unit,
    onSelectNotebook: (RootBookEntry) -> Unit,
    onSelectSearchEntry: (RootSearchEntry) -> Unit = {},
    onDismiss: () -> Unit
) {
    if (!isOpen) return

    var queryValue by remember { mutableStateOf(TextFieldValue("")) }
    var notebooks by remember { mutableStateOf<List<RootBookEntry>>(emptyList()) }
    var searchEntries by remember { mutableStateOf<List<RootSearchEntry>>(emptyList()) }
    var isLoadingIndex by remember { mutableStateOf(false) }

    val focusRequester = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current

    LaunchedEffect(isOpen, rootName) {
        queryValue = TextFieldValue("")
        isLoadingIndex = true
        try {
            if (rootName.isNotBlank()) {
                notebooks = try { onLoadNotebooks() } catch (_: Exception) { emptyList() }
            } else {
                notebooks = emptyList()
            }
            searchEntries = try { onLoadSearchEntries() } catch (_: Exception) { emptyList() }
        } finally {
            isLoadingIndex = false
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

    fun appendTokenPrefix(token: String) {
        val cur = queryValue.text
        val next = if (cur.isBlank()) token else "${cur.trimEnd()} $token"
        setQueryAtEnd(next)
    }

    val rawQuery = queryValue.text
    val parsedQuery = remember(rawQuery) { PageTagHelper.parseQuickSwitchQuery(rawQuery) }
    val isTagOrIdMode = parsedQuery.isQueryMode

    val slashIdx = rawQuery.indexOf('/')
    val isNotebookMode = !isTagOrIdMode && slashIdx != -1
    val wsQuery = if (isNotebookMode) rawQuery.substring(0, slashIdx).trim() else rawQuery.trim()
    val bookQuery = if (isNotebookMode) rawQuery.substring(slashIdx + 1).trim() else ""

    val bookCountsByWs = remember(notebooks) {
        notebooks.groupingBy { it.workspaceId }.eachCount()
    }

    val rankedWorkspaces = remember(workspaces, wsQuery, activeWorkspaceId, isTagOrIdMode, isNotebookMode) {
        if (isTagOrIdMode || isNotebookMode) {
            emptyList()
        } else if (wsQuery.isEmpty()) {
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

    val scopedWorkspace = remember(isNotebookMode, wsQuery, workspaces, activeWorkspaceId) {
        if (!isNotebookMode) {
            null
        } else if (wsQuery.isEmpty()) {
            workspaces.firstOrNull { it.id == activeWorkspaceId } ?: workspaces.firstOrNull()
        } else {
            workspaces.firstOrNull { it.name.equals(wsQuery, ignoreCase = true) }
                ?: workspaces.firstOrNull { envFuzzyScore(wsQuery, it.name) != null }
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

    val rankedEntries = remember(isNotebookMode, isTagOrIdMode, parsedQuery, rawQuery, searchEntries) {
        if (isNotebookMode) {
            emptyList()
        } else if (rawQuery.isBlank()) {
            emptyList()
        } else {
            val bareTriggerOnly = isTagOrIdMode &&
                parsedQuery.ids.isEmpty() &&
                parsedQuery.keywords.isEmpty() &&
                parsedQuery.sentences.isEmpty() &&
                parsedQuery.remainder.isEmpty()
            if (bareTriggerOnly) {
                val wantsAll = rawQuery.contains('@')
                searchEntries
                    .filter { wantsAll || it.tags.isNotEmpty() }
                    .take(40)
                    .map { entry ->
                        RankedSearchMatch(
                            entry = entry,
                            score = if (entry.tags.isNotEmpty()) 10.0 else 1.0,
                            displayTag = entry.tags.firstOrNull(),
                            matchedKeywords = emptyList(),
                            bestSentence = entry.tags.firstOrNull()?.sentences?.firstOrNull(),
                            matchedId = false
                        )
                    }
            } else {
                searchEntries.mapNotNull { PageTagHelper.scoreEntryForQuery(it, parsedQuery) }
                    .sortedWith(
                        compareByDescending<RankedSearchMatch> { it.score }
                            .thenBy(String.CASE_INSENSITIVE_ORDER) { it.entry.title }
                    )
                    .take(50)
            }
        }
    }

    fun confirmTopMatch() {
        when {
            isTagOrIdMode -> {
                val target = rankedEntries.firstOrNull() ?: return
                onSelectSearchEntry(target.entry)
                onDismiss()
            }
            isNotebookMode -> {
                val target = rankedNotebooks.firstOrNull() ?: return
                onSelectNotebook(target)
                onDismiss()
            }
            rankedWorkspaces.isNotEmpty() -> {
                onSelectWorkspace(rankedWorkspaces.first().id)
                onDismiss()
            }
            rankedEntries.isNotEmpty() -> {
                onSelectSearchEntry(rankedEntries.first().entry)
                onDismiss()
            }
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
                .padding(horizontal = 12.dp, vertical = 22.dp),
            contentAlignment = Alignment.TopCenter
        ) {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = Color(0xFF070B14),
                border = BorderStroke(1.dp, BorderSlate),
                shadowElevation = 20.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 580.dp)
                    .clickable(enabled = false) {}
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    // Search Bar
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
                                    text = "Search #keyword, \"sentence\", @id, or ws/book…",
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
                                textStyle = TextStyle(color = TextPrimary, fontSize = 14.sp),
                                cursorBrush = SolidColor(IndigoAccent),
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                                keyboardActions = KeyboardActions(onGo = { confirmTopMatch() }),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .focusRequester(focusRequester)
                                    .onPreviewKeyEvent { event ->
                                        if (event.type == KeyEventType.KeyDown && event.key == Key.Escape) {
                                            onDismiss()
                                            true
                                        } else false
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
                                Icon(Icons.Default.Close, contentDescription = "Clear", tint = TextMuted, modifier = Modifier.size(16.dp))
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

                    HorizontalDivider(color = BorderSlate.copy(alpha = 0.7f), thickness = 1.dp)

                    // Query syntax quick chips
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(Color(0xFF050811))
                            .padding(horizontal = 12.dp, vertical = 7.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            SyntaxChip(
                                icon = Icons.Default.Tag,
                                label = "#keyword",
                                tint = IndigoGlow,
                                onClick = { appendTokenPrefix("#") }
                            )
                            SyntaxChip(
                                icon = Icons.Default.FormatQuote,
                                label = "\"sentence\"",
                                tint = EmeraldSync,
                                onClick = { appendTokenPrefix("\"") }
                            )
                            SyntaxChip(
                                icon = Icons.Default.AlternateEmail,
                                label = "@id",
                                tint = AmberGlow,
                                onClick = { appendTokenPrefix("@") }
                            )
                        }
                        if (isTagOrIdMode) {
                            Text(
                                text = "${rankedEntries.size} match${if (rankedEntries.size == 1) "" else "es"}",
                                color = IndigoGlow,
                                fontSize = 10.sp,
                                fontFamily = FontFamily.Monospace
                            )
                        }
                    }

                    HorizontalDivider(color = BorderSlate.copy(alpha = 0.55f), thickness = 1.dp)

                    // Scope banner for workspace/notebook mode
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
                                    Icon(Icons.Default.Folder, contentDescription = null, tint = IndigoGlow, modifier = Modifier.size(14.dp))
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
                            .heightIn(min = 120.dp, max = 420.dp)
                    ) {
                        when {
                            isTagOrIdMode && rankedEntries.isEmpty() -> {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 20.dp, vertical = 34.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = "No chapters or subpages match \"$rawQuery\".",
                                        color = TextMuted,
                                        fontSize = 12.sp
                                    )
                                }
                            }

                            isTagOrIdMode -> {
                                LazyColumn(
                                    contentPadding = PaddingValues(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    item(key = "hdr-query") {
                                        Text(
                                            text = "CHAPTERS & SUBPAGES (${rankedEntries.size})",
                                            color = TextMuted,
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Bold,
                                            letterSpacing = 0.8.sp,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                        )
                                    }
                                    itemsIndexed(
                                        rankedEntries,
                                        key = { idx, m -> "${m.entry.bookId}-${m.entry.id}-${m.entry.itemKind}-$idx" }
                                    ) { _, match ->
                                        SearchEntryCard(
                                            match = match,
                                            onClick = {
                                                onSelectSearchEntry(match.entry)
                                                onDismiss()
                                            }
                                        )
                                    }
                                }
                            }

                            isNotebookMode && scopedWorkspace == null -> {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 20.dp, vertical = 34.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = "No workspace matched \"$wsQuery\".",
                                        color = TextMuted,
                                        fontSize = 12.sp
                                    )
                                }
                            }

                            isNotebookMode && rankedNotebooks.isEmpty() -> {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 20.dp, vertical = 34.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = if (isLoadingIndex) "Indexing notebooks…" else "No matching notebooks.",
                                        color = TextMuted,
                                        fontSize = 12.sp
                                    )
                                }
                            }

                            isNotebookMode -> {
                                LazyColumn(
                                    contentPadding = PaddingValues(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    item(key = "hdr-books") {
                                        Text(
                                            text = "${scopedWorkspace!!.name} / NOTEBOOKS (${rankedNotebooks.size})",
                                            color = TextMuted,
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Bold,
                                            letterSpacing = 0.6.sp,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                        )
                                    }
                                    itemsIndexed(
                                        rankedNotebooks,
                                        key = { _, it -> "${it.workspaceId}:${it.id}" }
                                    ) { _, book ->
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
                                                Icon(Icons.AutoMirrored.Filled.MenuBook, contentDescription = null, tint = IndigoGlow, modifier = Modifier.size(18.dp))
                                                Spacer(modifier = Modifier.width(10.dp))
                                                Column(modifier = Modifier.weight(1f)) {
                                                    Text(book.title, color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                    Text("${book.workspaceName} · ${book.chapterCount} ch", color = TextMuted, fontSize = 10.sp, fontFamily = FontFamily.Monospace)
                                                }
                                                Icon(Icons.Default.ChevronRight, contentDescription = "Open", tint = IndigoGlow, modifier = Modifier.size(18.dp))
                                            }
                                        }
                                    }
                                }
                            }

                            rankedWorkspaces.isEmpty() && rankedEntries.isEmpty() -> {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 20.dp, vertical = 34.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = if (rootName.isBlank() && searchEntries.isEmpty()) {
                                            "Select a root directory or import a database first."
                                        } else {
                                            "No workspaces, chapters, or subpages match \"$wsQuery\"."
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
                                    if (rankedWorkspaces.isNotEmpty()) {
                                        item(key = "hdr-ws") {
                                            Text(
                                                text = "WORKSPACES (${rankedWorkspaces.size})",
                                                color = TextMuted,
                                                fontSize = 10.sp,
                                                fontWeight = FontWeight.Bold,
                                                letterSpacing = 0.8.sp,
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                            )
                                        }
                                        itemsIndexed(rankedWorkspaces, key = { _, it -> it.id }) { _, ws ->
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
                                                        Icon(Icons.Default.Folder, contentDescription = null, tint = if (isActive) IndigoGlow else TextMuted, modifier = Modifier.size(18.dp))
                                                        Spacer(modifier = Modifier.width(10.dp))
                                                        Column(modifier = Modifier.weight(1f)) {
                                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                                Text(ws.name, color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                                                                if (isActive) {
                                                                    Spacer(modifier = Modifier.width(6.dp))
                                                                    Surface(shape = RoundedCornerShape(5.dp), color = EmeraldSync.copy(alpha = 0.16f)) {
                                                                        Text("ACTIVE", color = EmeraldSync, fontSize = 8.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp))
                                                                    }
                                                                }
                                                            }
                                                            if (count != null) {
                                                                Text("$count notebook${if (count == 1) "" else "s"}", color = TextMuted, fontSize = 10.sp, fontFamily = FontFamily.Monospace)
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
                                                            Text("/", color = IndigoGlow, fontSize = 12.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
                                                            Icon(Icons.Default.ChevronRight, contentDescription = null, tint = IndigoGlow, modifier = Modifier.size(14.dp))
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }

                                    if (rankedEntries.isNotEmpty()) {
                                        item(key = "hdr-entries") {
                                            Spacer(modifier = Modifier.height(4.dp))
                                            Text(
                                                text = "CHAPTERS & SUBPAGES (${rankedEntries.size})",
                                                color = TextMuted,
                                                fontSize = 10.sp,
                                                fontWeight = FontWeight.Bold,
                                                letterSpacing = 0.8.sp,
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                            )
                                        }
                                        itemsIndexed(
                                            rankedEntries,
                                            key = { idx, m -> "plain-${m.entry.bookId}-${m.entry.id}-${m.entry.itemKind}-$idx" }
                                        ) { _, match ->
                                            SearchEntryCard(
                                                match = match,
                                                onClick = {
                                                    onSelectSearchEntry(match.entry)
                                                    onDismiss()
                                                }
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    HorizontalDivider(color = BorderSlate.copy(alpha = 0.7f), thickness = 1.dp)

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(Color(0xFF050811))
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (isTagOrIdMode) "Tap a result to jump directly" else "Tap # \" @ or / to filter",
                            color = TextMuted,
                            fontSize = 10.sp
                        )
                        Text(
                            text = rootName.ifBlank { "Quick Switch" },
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

@Composable
private fun SyntaxChip(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    tint: Color,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(6.dp),
        color = CosmicSlate,
        border = BorderStroke(1.dp, BorderSlate)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp),
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
        ) {
            Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(11.dp))
            Text(label, color = tint, fontSize = 10.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SearchEntryCard(
    match: RankedSearchMatch,
    onClick: () -> Unit
) {
    val entry = match.entry
    val tag = match.displayTag
    val hasTag = tag != null
    val theme = PageTagHelper.colorTheme(tag?.color)
    val relativePath = if (entry.itemKind == "subpage") {
        "${entry.workspaceName} / ${entry.bookTitle} / Subpage"
    } else {
        "${entry.workspaceName} / ${entry.bookTitle} / ${entry.volumeTitle}"
    }
    val keywordsToShow = if (match.matchedKeywords.isNotEmpty()) {
        match.matchedKeywords
    } else {
        tag?.keywords.orEmpty().take(4)
    }

    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        color = if (hasTag) theme.background else CosmicSlate.copy(alpha = 0.72f),
        border = BorderStroke(1.dp, if (hasTag) theme.border else BorderSlate.copy(alpha = 0.65f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 11.dp, vertical = 9.dp),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(RoundedCornerShape(9.dp))
                    .background(if (hasTag) theme.backgroundActive else SpaceBlack)
                    .border(1.dp, if (hasTag) theme.border else BorderSlate, RoundedCornerShape(9.dp)),
                contentAlignment = Alignment.Center
            ) {
                if (!tag?.emoji.isNullOrBlank()) {
                    Text(tag!!.emoji, fontSize = 17.sp)
                } else if (entry.itemKind == "subpage") {
                    Icon(Icons.Default.Description, contentDescription = null, tint = if (hasTag) theme.text else Color(0xFF60A5FA), modifier = Modifier.size(16.dp))
                } else {
                    Icon(Icons.AutoMirrored.Filled.MenuBook, contentDescription = null, tint = if (hasTag) theme.text else IndigoGlow, modifier = Modifier.size(16.dp))
                }
            }

            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Text(
                        text = entry.title,
                        color = TextPrimary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Surface(
                        shape = RoundedCornerShape(4.dp),
                        color = if (entry.itemKind == "subpage") Color(0x2606B6D4) else Color(0x266366F1)
                    ) {
                        Text(
                            text = if (entry.itemKind == "subpage") "PAGE" else "CH",
                            color = if (entry.itemKind == "subpage") Color(0xFF67E8F9) else IndigoGlow,
                            fontSize = 8.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace,
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                        )
                    }
                    Surface(
                        shape = RoundedCornerShape(4.dp),
                        color = Color.Black.copy(alpha = 0.35f)
                    ) {
                        Text(
                            text = "@${entry.shortId}",
                            color = TextMuted,
                            fontSize = 8.sp,
                            fontFamily = FontFamily.Monospace,
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                        )
                    }
                }

                Text(
                    text = relativePath,
                    color = TextSecondary,
                    fontSize = 10.sp,
                    fontFamily = FontFamily.Monospace,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                if (keywordsToShow.isNotEmpty() || !match.bestSentence.isNullOrBlank()) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.padding(top = 2.dp)
                    ) {
                        keywordsToShow.take(4).forEach { kw ->
                            Surface(
                                shape = RoundedCornerShape(20.dp),
                                color = theme.chipBg,
                                border = BorderStroke(1.dp, theme.border)
                            ) {
                                Text(
                                    text = "#$kw",
                                    color = theme.text,
                                    fontSize = 9.sp,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                                )
                            }
                        }
                        if (!match.bestSentence.isNullOrBlank()) {
                            Text(
                                text = "\"${match.bestSentence}\"",
                                color = TextPrimary.copy(alpha = 0.85f),
                                fontSize = 10.sp,
                                fontStyle = FontStyle.Italic,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            Icon(
                Icons.Default.ChevronRight,
                contentDescription = "Open",
                tint = if (hasTag) theme.text else IndigoGlow,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}
