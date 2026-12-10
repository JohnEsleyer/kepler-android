package com.esper.android

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import androidx.documentfile.provider.DocumentFile
import androidx.room.Room
import com.esper.android.data.export.ZipImporter
import com.esper.android.data.local.EsperDatabase
import com.esper.android.data.model.*
import com.esper.android.data.vault.VaultManager
import com.esper.android.ui.bookshelf.AllTagsScreen
import com.esper.android.ui.bookshelf.BookshelfScreen
import com.esper.android.ui.bookshelf.ConfigureNotebookScreen
import com.esper.android.ui.bookshelf.CreateNotebookScreen
import com.esper.android.ui.bookshelf.SettingsScreen
import com.esper.android.ui.theme.EsperTheme
import com.esper.android.ui.workspace.QuestionEditorScreen
import com.esper.android.ui.workspace.RecentPageItem
import com.esper.android.ui.workspace.TabItemData
import com.esper.android.ui.workspace.TabsBottomSheet
import com.esper.android.ui.workspace.WorkspaceScreen
import com.google.gson.Gson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

enum class ActiveScreen {
    BOOKSHELF,
    ALL_TAGS,
    SETTINGS,
    CREATE_NOTEBOOK,
    CONFIGURE_NOTEBOOK,
    WORKSPACE
}

class MainActivity : ComponentActivity() {

    private val db by lazy {
        Room.databaseBuilder(applicationContext, EsperDatabase::class.java, "kepler_offline.db")
            .fallbackToDestructiveMigration()
            .build()
    }

    private val vaultManager by lazy {
        VaultManager(applicationContext, db)
    }

    private val bookmarkPrefs by lazy {
        getSharedPreferences("kepler_bookmarks", Context.MODE_PRIVATE)
    }

    private val tabPrefs by lazy {
        getSharedPreferences("kepler_tabs", Context.MODE_PRIVATE)
    }

    private data class PersistedTab(
        val notebookId: String,
        val workspaceId: String,
        val title: String,
        val description: String = "",
        val coverPreset: String = "celestial",
        val tagsCsv: String = "",
        val pageNumber: Int = 1,
        val pageId: String? = null,
        val lastOpenedAt: Long = 0L
    )

    private data class PersistedRecentPage(
        val notebookId: String,
        val workspaceId: String,
        val notebookTitle: String,
        val coverPreset: String = "celestial",
        val pageId: String,
        val pageTitle: String,
        val pageNumber: Int
    )

    private data class PersistedTabState(
        val tabs: List<PersistedTab> = emptyList(),
        val recentPages: List<PersistedRecentPage> = emptyList(),
        val activeNotebookId: String? = null,
        val activePageIndex: Int = 0
    )

    private fun loadPersistedTabs(gson: Gson = Gson()): PersistedTabState {
        val raw = tabPrefs.getString("tab_state_json", null) ?: return PersistedTabState()
        return try {
            gson.fromJson(raw, PersistedTabState::class.java) ?: PersistedTabState()
        } catch (_: Exception) {
            PersistedTabState()
        }
    }

    private fun savePersistedTabs(
        tabs: List<TabItemData>,
        recent: List<RecentPageItem>,
        activeNotebookId: String?,
        activePageIndex: Int,
        gson: Gson = Gson()
    ) {
        val payload = PersistedTabState(
            tabs = tabs.map {
                PersistedTab(
                    notebookId = it.notebook.id,
                    workspaceId = it.notebook.workspaceId,
                    title = it.notebook.title,
                    description = it.notebook.description,
                    coverPreset = it.notebook.coverPreset,
                    tagsCsv = it.notebook.tagsCsv,
                    pageNumber = it.pageNumber,
                    pageId = it.pageId,
                    lastOpenedAt = it.lastOpenedAt
                )
            },
            recentPages = recent.map {
                PersistedRecentPage(
                    notebookId = it.notebook.id,
                    workspaceId = it.notebook.workspaceId,
                    notebookTitle = it.notebook.title,
                    coverPreset = it.notebook.coverPreset,
                    pageId = it.page.id,
                    pageTitle = it.page.title,
                    pageNumber = it.pageNumber
                )
            },
            activeNotebookId = activeNotebookId,
            activePageIndex = activePageIndex
        )
        tabPrefs.edit().putString("tab_state_json", gson.toJson(payload)).apply()
    }

    private fun requestAllFilesAccessIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            if (!Environment.isExternalStorageManager()) {
                try {
                    val intent = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION).apply {
                        data = Uri.parse("package:$packageName")
                    }
                    startActivity(intent)
                } catch (_: Exception) {
                    val intent = Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)
                    startActivity(intent)
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        requestAllFilesAccessIfNeeded()

        setContent {
            EsperTheme {
                val coroutineScope = rememberCoroutineScope()
                val gson = remember { Gson() }
                val initialTabState = remember { loadPersistedTabs(gson) }

                var screenStack by remember {
                    mutableStateOf(
                        if (initialTabState.activeNotebookId != null) {
                            listOf(ActiveScreen.BOOKSHELF, ActiveScreen.WORKSPACE)
                        } else {
                            listOf(ActiveScreen.BOOKSHELF)
                        }
                    )
                }
                val currentScreen = screenStack.lastOrNull() ?: ActiveScreen.BOOKSHELF

                var activeNotebookId by remember { mutableStateOf(initialTabState.activeNotebookId) }
                var activePageIndex by remember { mutableIntStateOf(initialTabState.activePageIndex) }
                var activeEditingQuestion by remember { mutableStateOf<QuestionEntity?>(null) }
                var configuringNotebook by remember { mutableStateOf<NotebookEntity?>(null) }
                var selectedTagFilter by remember { mutableStateOf("All") }

                var openTabItems by remember {
                    mutableStateOf(
                        initialTabState.tabs.map { p ->
                            TabItemData(
                                notebook = NotebookEntity(
                                    id = p.notebookId,
                                    workspaceId = p.workspaceId,
                                    title = p.title,
                                    description = p.description,
                                    coverPreset = p.coverPreset,
                                    tagsCsv = p.tagsCsv
                                ),
                                pageNumber = p.pageNumber,
                                pageId = p.pageId,
                                lastOpenedAt = p.lastOpenedAt
                            )
                        }
                    )
                }
                var recentPageItems by remember {
                    mutableStateOf(
                        initialTabState.recentPages.map { r ->
                            RecentPageItem(
                                notebook = NotebookEntity(
                                    id = r.notebookId,
                                    workspaceId = r.workspaceId,
                                    title = r.notebookTitle,
                                    description = "",
                                    coverPreset = r.coverPreset
                                ),
                                page = PageEntity(
                                    id = r.pageId,
                                    notebookId = r.notebookId,
                                    title = r.pageTitle
                                ),
                                pageNumber = r.pageNumber
                            )
                        }
                    )
                }
                var isTabsSheetOpen by remember { mutableStateOf(false) }

                // Persist any tab/recent/active-tab mutations immediately.
                LaunchedEffect(openTabItems, recentPageItems, activeNotebookId, activePageIndex) {
                    savePersistedTabs(openTabItems, recentPageItems, activeNotebookId, activePageIndex, gson)
                }

                val workspaces by db.dao().observeAllWorkspaces().collectAsState(initial = emptyList())
                var activeWorkspace by remember { mutableStateOf<WorkspaceEntity?>(null) }

                // Local-only bookmarks
                var bookmarkIds by remember {
                    mutableStateOf(bookmarkPrefs.getStringSet("bookmarked_ids", emptySet()) ?: emptySet())
                }

                fun toggleBookmark(bookId: String) {
                    val next = bookmarkIds.toMutableSet()
                    if (next.contains(bookId)) next.remove(bookId) else next.add(bookId)
                    bookmarkIds = next
                    bookmarkPrefs.edit().putStringSet("bookmarked_ids", next).apply()
                }

                fun clearAllBookmarks() {
                    bookmarkIds = emptySet()
                    bookmarkPrefs.edit().remove("bookmarked_ids").apply()
                }

                val activeWsId = activeWorkspace?.id ?: ""
                val notebooks by db.dao().observeNotebooksForWorkspace(activeWsId).collectAsState(initial = emptyList())
                val allDetails by db.dao().observeNotebooksWithDetailsForWorkspace(activeWsId).collectAsState(initial = emptyList())
                // Tabs, recents and book lookups must span every workspace, not
                // just the one that is currently active.
                val allNotebooks by db.dao().observeAllNotebooks().collectAsState(initial = emptyList())
                val validWorkspaceIds = remember(workspaces) { workspaces.map { it.id }.toSet() }

                suspend fun rescanCurrentWorkspace() {
                    withContext(Dispatchers.IO) {
                        vaultManager.getActiveWorkspace()
                        vaultManager.syncWorkspaceToLocalDatabase()
                        activeWorkspace = vaultManager.getActiveWorkspace()
                    }
                    val validIds = withContext(Dispatchers.IO) {
                        db.dao().getAllWorkspaces().map { it.id }.toSet()
                    }
                    val existingTabIds = withContext(Dispatchers.IO) {
                        openTabItems.mapNotNull { tab ->
                            if (db.dao().getNotebookById(tab.notebook.id) != null) tab.notebook.id else null
                        }.toSet()
                    }
                    openTabItems = openTabItems.filter {
                        it.notebook.workspaceId in validIds && it.notebook.id in existingTabIds
                    }
                    recentPageItems = recentPageItems.filter { it.notebook.workspaceId in validIds }
                    val currentId = activeNotebookId
                    if (currentId != null) {
                        val exists = withContext(Dispatchers.IO) {
                            db.dao().getNotebookById(currentId) != null
                        }
                        if (!exists) {
                            activeNotebookId = null
                            if (screenStack.lastOrNull() == ActiveScreen.WORKSPACE) {
                                screenStack = listOf(ActiveScreen.BOOKSHELF)
                            }
                        }
                    }
                }

                val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
                DisposableEffect(lifecycleOwner) {
                    val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
                        if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                            coroutineScope.launch { rescanCurrentWorkspace() }
                        }
                    }
                    lifecycleOwner.lifecycle.addObserver(observer)
                    onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
                }

                LaunchedEffect(Unit) {
                    val initialActiveId = initialTabState.activeNotebookId
                    if (initialActiveId != null) {
                        withContext(Dispatchers.IO) {
                            val nb = db.dao().getNotebookById(initialActiveId)
                            val targetWsId = nb?.workspaceId
                            if (targetWsId != null && db.dao().getWorkspaceById(targetWsId) != null) {
                                vaultManager.setActiveWorkspace(targetWsId)
                            }
                        }
                    }
                    rescanCurrentWorkspace()
                }

                fun navigateTo(screen: ActiveScreen) {
                    if (screen == ActiveScreen.BOOKSHELF) {
                        screenStack = listOf(ActiveScreen.BOOKSHELF)
                    } else if (screenStack.lastOrNull() != screen) {
                        screenStack = screenStack + screen
                    }
                }

                fun popScreen() {
                    if (activeEditingQuestion != null) {
                        activeEditingQuestion = null
                    } else if (screenStack.size > 1) {
                        screenStack = screenStack.dropLast(1)
                        if (screenStack.lastOrNull() != ActiveScreen.WORKSPACE) {
                            activeNotebookId = null
                        }
                    } else {
                        screenStack = listOf(ActiveScreen.BOOKSHELF)
                        activeNotebookId = null
                    }
                }

                BackHandler(enabled = screenStack.size > 1 || activeEditingQuestion != null) {
                    popScreen()
                }

                val resolvedTabs = remember(openTabItems, allNotebooks, validWorkspaceIds) {
                    openTabItems.filter { item ->
                        val nb = allNotebooks.find { it.id == item.notebook.id } ?: item.notebook
                        nb.workspaceId in validWorkspaceIds &&
                            (allNotebooks.isEmpty() || allNotebooks.any { it.id == item.notebook.id })
                    }.map { item ->
                        val nb = allNotebooks.find { it.id == item.notebook.id } ?: item.notebook
                        item.copy(notebook = nb)
                    }
                }

                val resolvedRecent = remember(recentPageItems, allNotebooks, validWorkspaceIds) {
                    recentPageItems.filter { item ->
                        val nb = allNotebooks.find { it.id == item.notebook.id } ?: item.notebook
                        nb.workspaceId in validWorkspaceIds &&
                            (allNotebooks.isEmpty() || allNotebooks.any { it.id == item.notebook.id })
                    }.map { item ->
                        val nb = allNotebooks.find { it.id == item.notebook.id } ?: item.notebook
                        item.copy(notebook = nb)
                    }
                }

                fun selectTab(docId: String, pageIndex: Int) {
                    coroutineScope.launch {
                        val cachedTab = openTabItems.find { it.notebook.id == docId }
                        var details = allDetails.find { it.notebook.id == docId }
                            ?: withContext(Dispatchers.IO) { db.dao().getNotebookDetails(docId) }
                        val targetWorkspaceId = details?.notebook?.workspaceId
                            ?: cachedTab?.notebook?.workspaceId

                        // Tabs may point at a book from another workspace. Switch
                        // the active workspace first so disk operations resolve
                        // against the correct folder.
                        if (targetWorkspaceId != null && targetWorkspaceId != activeWorkspace?.id) {
                            val switchedWs = withContext(Dispatchers.IO) {
                                vaultManager.setActiveWorkspace(targetWorkspaceId)
                                val ws = vaultManager.getActiveWorkspace()
                                if (ws != null && ws.id == targetWorkspaceId) {
                                    vaultManager.syncWorkspaceToLocalDatabase()
                                }
                                ws
                            }
                            activeWorkspace = switchedWs
                            details = withContext(Dispatchers.IO) { db.dao().getNotebookDetails(docId) }
                        }

                        val chapters = details?.pages
                            ?.filter { it.parentId == null }
                            ?.sortedWith(compareBy({ it.position }, { it.id }))
                            ?: emptyList()
                        val safeIndex = pageIndex.coerceIn(0, (chapters.size - 1).coerceAtLeast(0))
                        val page = chapters.getOrNull(safeIndex)
                        val now = System.currentTimeMillis()

                        activeNotebookId = docId
                        activePageIndex = safeIndex
                        openTabItems = openTabItems.map { item ->
                            if (item.notebook.id == docId) {
                                item.copy(
                                    notebook = details?.notebook ?: item.notebook,
                                    pageNumber = safeIndex + 1,
                                    pageId = page?.id ?: item.pageId,
                                    lastOpenedAt = now
                                )
                            } else item
                        }.let {
                            if (it.any { t -> t.notebook.id == docId }) it
                            else {
                                val nb = details?.notebook
                                    ?: allNotebooks.find { n -> n.id == docId }
                                if (nb != null) {
                                    it + TabItemData(
                                        notebook = nb,
                                        pageNumber = safeIndex + 1,
                                        pageId = page?.id,
                                        lastOpenedAt = now
                                    )
                                } else it
                            }
                        }
                        navigateTo(ActiveScreen.WORKSPACE)
                    }
                }

                fun openBookDirect(id: String) {
                    coroutineScope.launch {
                        val details = allDetails.find { it.notebook.id == id }
                            ?: withContext(Dispatchers.IO) { db.dao().getNotebookDetails(id) }
                        val nb = details?.notebook
                            ?: allNotebooks.find { it.id == id }
                            ?: notebooks.find { it.id == id }
                            ?: return@launch

                        if (nb.workspaceId != activeWorkspace?.id) {
                            activeWorkspace = withContext(Dispatchers.IO) {
                                vaultManager.setActiveWorkspace(nb.workspaceId)
                                vaultManager.getActiveWorkspace()
                            }
                        }

                        val chapters = details?.pages
                            ?.filter { it.parentId == null }
                            ?.sortedWith(compareBy({ it.position }, { it.id }))
                            ?: emptyList()
                        val lastChapterIndex = (chapters.size - 1).coerceAtLeast(0)
                        val lastChapter = chapters.getOrNull(lastChapterIndex)

                        val now = System.currentTimeMillis()
                        val existing = openTabItems.find { it.notebook.id == id }
                        if (existing == null) {
                            openTabItems = openTabItems + TabItemData(
                                notebook = nb,
                                pageNumber = lastChapterIndex + 1,
                                pageId = lastChapter?.id,
                                lastOpenedAt = now
                            )
                            activeNotebookId = id
                            activePageIndex = lastChapterIndex
                        } else {
                            val safeIndex = (existing.pageNumber - 1).coerceIn(0, lastChapterIndex)
                            val currentChapter = chapters.getOrNull(safeIndex)
                            openTabItems = openTabItems.map {
                                if (it.notebook.id == id) {
                                    it.copy(
                                        notebook = nb,
                                        pageNumber = safeIndex + 1,
                                        pageId = currentChapter?.id ?: it.pageId,
                                        lastOpenedAt = now
                                    )
                                } else it
                            }
                            activeNotebookId = id
                            activePageIndex = safeIndex
                        }
                        navigateTo(ActiveScreen.WORKSPACE)
                    }
                }

                suspend fun persistQuestions(bookId: String) {
                    val details = db.dao().getNotebookDetails(bookId) ?: return
                    vaultManager.saveQuestions(bookId, details.questions)
                }

                val folderPickerLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.OpenDocumentTree()
                ) { uri: Uri? ->
                    if (uri != null) {
                        try {
                            contentResolver.takePersistableUriPermission(
                                uri,
                                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                            )
                        } catch (_: Exception) {}
                        val displayName = DocumentFile.fromTreeUri(applicationContext, uri)?.name
                            ?: uri.lastPathSegment
                            ?: "Workspace Folder"
                        coroutineScope.launch {
                            val added = vaultManager.addWorkspace(displayName, uri)
                            activeWorkspace = added
                            rescanCurrentWorkspace()
                            Toast.makeText(applicationContext, "Opened workspace: ${added.name}", Toast.LENGTH_SHORT).show()
                        }
                    }
                }

                var customTags by remember {
                    mutableStateOf(listOf("Astrodynamics", "Physics", "Quantum", "Research"))
                }

                val allTags = remember(notebooks, customTags) {
                    val extracted = notebooks.flatMap { it.tagsCsv.split(",") }
                        .map { it.trim() }
                        .filter { it.isNotEmpty() }
                    listOf("All") + (customTags + extracted).distinct()
                }

                if (isTabsSheetOpen) {
                    TabsBottomSheet(
                        openTabs = resolvedTabs,
                        recentPages = resolvedRecent,
                        activeNotebookId = activeNotebookId ?: "",
                        onSelectTab = { docId, pageIndex ->
                            selectTab(docId, pageIndex)
                            isTabsSheetOpen = false
                        },
                        onCloseTab = { closedId ->
                            val remaining = openTabItems.filter { it.notebook.id != closedId }
                            openTabItems = remaining
                            if (activeNotebookId == closedId) {
                                val next = remaining.lastOrNull()
                                if (next != null) {
                                    // selectTab also switches workspace if the
                                    // next tab belongs to another one.
                                    selectTab(next.notebook.id, (next.pageNumber - 1).coerceAtLeast(0))
                                } else {
                                    activeNotebookId = null
                                    navigateTo(ActiveScreen.BOOKSHELF)
                                }
                            }
                        },
                        onCloseAllTabs = {
                            openTabItems = emptyList()
                            activeNotebookId = null
                            isTabsSheetOpen = false
                            navigateTo(ActiveScreen.BOOKSHELF)
                        },
                        onNewTabClick = {
                            isTabsSheetOpen = false
                            navigateTo(ActiveScreen.BOOKSHELF)
                        },
                        onDismiss = { isTabsSheetOpen = false }
                    )
                }

                when (currentScreen) {
                    ActiveScreen.ALL_TAGS -> {
                        AllTagsScreen(
                            allTags = allTags,
                            notebooks = notebooks,
                            selectedTag = selectedTagFilter,
                            onSelectTag = { tag -> selectedTagFilter = tag },
                            onCreateTag = { newTag ->
                                if (!customTags.contains(newTag)) customTags = customTags + newTag
                            },
                            onRenameTag = { oldTag, newTag ->
                                customTags = customTags.map { if (it == oldTag) newTag else it }
                                if (selectedTagFilter == oldTag) selectedTagFilter = newTag
                            },
                            onDeleteTag = { tag ->
                                customTags = customTags.filter { it != tag }
                                if (selectedTagFilter == tag) selectedTagFilter = "All"
                            },
                            onNavigateBack = { popScreen() }
                        )
                    }

                    ActiveScreen.SETTINGS -> {
                        val currentWs = activeWorkspace
                        SettingsScreen(
                            workspaceName = currentWs?.name ?: "No Workspace Open",
                            workspaceLocation = currentWs?.treeUriString ?: "",
                            notebookCount = notebooks.size,
                            onRescanWorkspace = {
                                coroutineScope.launch {
                                    if (activeWorkspace != null) {
                                        rescanCurrentWorkspace()
                                        Toast.makeText(applicationContext, "Workspace indexed", Toast.LENGTH_SHORT).show()
                                    } else {
                                        Toast.makeText(applicationContext, "No workspace folder open", Toast.LENGTH_SHORT).show()
                                    }
                                }
                            },
                            onSelectWorkspaceFolder = { uri ->
                                folderPickerLauncher.launch(uri)
                            },
                            onExportZip = {
                                coroutineScope.launch {
                                    if (activeWorkspace == null) {
                                        Toast.makeText(applicationContext, "Please open a workspace folder first", Toast.LENGTH_SHORT).show()
                                        return@launch
                                    }
                                    try {
                                        val fileName = withContext(Dispatchers.IO) {
                                            vaultManager.exportToDownloads()
                                        }
                                        Toast.makeText(applicationContext, "Saved to Downloads: $fileName", Toast.LENGTH_LONG).show()
                                    } catch (e: Exception) {
                                        Toast.makeText(applicationContext, "Export failed: ${e.message}", Toast.LENGTH_LONG).show()
                                    }
                                }
                            },
                            onImportPackage = { uri ->
                                coroutineScope.launch {
                                    if (activeWorkspace == null) {
                                        Toast.makeText(applicationContext, "Please open a workspace folder first", Toast.LENGTH_SHORT).show()
                                        return@launch
                                    }
                                    try {
                                        val imported = withContext(Dispatchers.IO) {
                                            ZipImporter.importPackage(applicationContext, uri, db, activeWorkspace!!.id)
                                        }
                                        vaultManager.importBook(imported)
                                        Toast.makeText(applicationContext, "Imported: ${imported.title}", Toast.LENGTH_SHORT).show()
                                        openBookDirect(imported.id)
                                    } catch (e: Exception) {
                                        Toast.makeText(applicationContext, "Import failed: ${e.message}", Toast.LENGTH_LONG).show()
                                    }
                                }
                            },
                            onScanOrphans = {
                                vaultManager.scanOrphanSubpages()
                            },
                            onDeleteOrphans = { bId, ids ->
                                coroutineScope.launch {
                                    vaultManager.deleteOrphanSubpages(bId, ids)
                                    vaultManager.syncWorkspaceToLocalDatabase()
                                    Toast.makeText(applicationContext, "Cleaned up ${ids.size} orphaned subpages", Toast.LENGTH_SHORT).show()
                                }
                            },
                            onNavigateBack = { popScreen() }
                        )
                    }

                    ActiveScreen.CREATE_NOTEBOOK -> {
                        CreateNotebookScreen(
                            onSaveNotebook = { title, desc, tags, preset, coverImage ->
                                coroutineScope.launch {
                                    val newBook = vaultManager.createBook(title, desc, tags, preset, coverImage)
                                    if (newBook != null) {
                                        openBookDirect(newBook.id)
                                    } else {
                                        Toast.makeText(applicationContext, "Could not create notebook. Make sure a workspace folder is open.", Toast.LENGTH_LONG).show()
                                    }
                                }
                            },
                            onNavigateBack = { popScreen() }
                        )
                    }

                    ActiveScreen.CONFIGURE_NOTEBOOK -> {
                        configuringNotebook?.let { targetBook ->
                            key(targetBook.id) {
                                ConfigureNotebookScreen(
                                    notebook = targetBook,
                                    onSaveConfig = { title, desc, tags, preset, coverImage, showTitle ->
                                        coroutineScope.launch {
                                            vaultManager.updateBookConfig(
                                                notebook = targetBook,
                                                title = title,
                                                description = desc,
                                                tags = tags,
                                                preset = preset,
                                                coverImage = coverImage,
                                                showTitleOnCover = showTitle
                                            )
                                            Toast.makeText(applicationContext, "Book settings updated", Toast.LENGTH_SHORT).show()
                                        }
                                    },
                                    onNavigateBack = { popScreen() }
                                )
                            }
                        }
                    }

                    ActiveScreen.WORKSPACE -> {
                        if (activeEditingQuestion != null) {
                            val editing = activeEditingQuestion!!
                            QuestionEditorScreen(
                                question = editing,
                                onNavigateBack = { activeEditingQuestion = null },
                                onSaveAnswer = { qId, ans ->
                                    coroutineScope.launch {
                                        db.dao().updateQuestionAnswer(qId, ans)
                                        persistQuestions(editing.notebookId)
                                        activeEditingQuestion = db.dao().getNotebookDetails(editing.notebookId)
                                            ?.questions?.find { it.id == qId }
                                    }
                                },
                                onUpdateTitle = { qId, newTitle ->
                                    coroutineScope.launch {
                                        db.dao().updateQuestionTitle(qId, newTitle)
                                        persistQuestions(editing.notebookId)
                                    }
                                }
                            )
                        } else if (activeNotebookId != null) {
                            val workspaceBookId = activeNotebookId!!
                            val details by db.dao().observeNotebookDetails(workspaceBookId)
                                .collectAsState(initial = null)
                            key(workspaceBookId) {
                                details?.let { book ->
                                    val sortedPages = book.pages
                                        .filter { it.parentId == null }
                                        .sortedWith(compareBy({ it.position }, { it.id }))
                                    WorkspaceScreen(
                                        notebookTitle = book.notebook.title,
                                        pages = book.pages,
                                        canvases = book.canvases,
                                        questions = book.questions,
                                        activePageIndex = activePageIndex,
                                        onOpenTabsScreen = { isTabsSheetOpen = true },
                                        onOpenConfigureBook = {
                                            configuringNotebook = book.notebook
                                            navigateTo(ActiveScreen.CONFIGURE_NOTEBOOK)
                                        },
                                        onNavigateBack = {
                                            activeNotebookId = null
                                            navigateTo(ActiveScreen.BOOKSHELF)
                                        },
onCreateSubpage = { subTitle ->
                                             val subId = "page-" + UUID.randomUUID().toString().take(4)
                                             coroutineScope.launch {
                                                 vaultManager.createSubpageWithId(book.notebook.id, subId, subTitle)
                                             }
                                             subId
                                         },
                                         onSelectPage = { idx ->
                                             activePageIndex = idx
                                             val selectedPage = sortedPages.getOrNull(idx)
                                            openTabItems = openTabItems.map { item ->
                                                if (item.notebook.id == book.notebook.id) {
                                                    item.copy(
                                                        pageNumber = idx + 1,
                                                        pageId = selectedPage?.id ?: item.pageId
                                                    )
                                                } else item
                                            }
                                            if (selectedPage != null) {
                                                recentPageItems = (
                                                    listOf(
                                                        RecentPageItem(
                                                            notebook = book.notebook,
                                                            page = selectedPage,
                                                            pageNumber = idx + 1
                                                        )
                                                    ) + recentPageItems.filterNot {
                                                        it.notebook.id == book.notebook.id && it.page.id == selectedPage.id
                                                    }
                                                ).take(8)
                                            }
                                        },
                                        onCreatePage = { title, _ ->
                                            coroutineScope.launch {
                                                val created = vaultManager.createChapter(book.notebook.id, title)
                                                if (created != null) db.dao().upsertPage(created)
                                            }
                                        },
                                        onDeletePage = { pageId ->
                                            coroutineScope.launch {
                                                vaultManager.deleteChapter(book.notebook.id, pageId)
                                                db.dao().deletePageAndChildren(book.notebook.id, pageId)
                                                val remaining = db.dao().getPagesForNotebook(book.notebook.id)
                                                    .filter { it.parentId == null }
                                                if (activePageIndex >= remaining.size) {
                                                    activePageIndex = (remaining.size - 1).coerceAtLeast(0)
                                                }
                                            }
                                        },
                                        onReorderPages = { fromIndex, toIndex ->
                                            val currentPages = book.pages
                                                .filter { it.parentId == null }
                                                .sortedWith(compareBy({ it.position }, { it.id }))
                                                .toMutableList()
                                            if (fromIndex in currentPages.indices && toIndex in currentPages.indices) {
                                                val moved = currentPages.removeAt(fromIndex)
                                                currentPages.add(toIndex, moved)

                                                // Keep the active chapter pointing at the same content.
                                                if (activePageIndex == fromIndex) {
                                                    activePageIndex = toIndex
                                                } else if (fromIndex < activePageIndex && toIndex >= activePageIndex) {
                                                    activePageIndex -= 1
                                                } else if (fromIndex > activePageIndex && toIndex <= activePageIndex) {
                                                    activePageIndex += 1
                                                }

                                                coroutineScope.launch {
                                                    vaultManager.reorderChapters(
                                                        book.notebook.id,
                                                        currentPages.map { it.id }
                                                    )
                                                }
                                            }
                                        },
                                        onSaveNotes = { pageId, text ->
                                            val onDisk = vaultManager.saveChapterNotes(book.notebook.id, pageId, text)
                                            val derivedTitle = deriveChapterTitle(text)
                                            db.dao().updatePageNotesAndTitle(book.notebook.id, pageId, text, derivedTitle)
                                            db.dao().updateNotebookNotesUpdatedAt(book.notebook.id, System.currentTimeMillis())
                                            onDisk
                                        },
                                        onAttachCanvas = { title, _, payload ->
                                            coroutineScope.launch {
                                                val chIndex = activePageIndex + 1
                                                val created = vaultManager.saveChapterVisual(
                                                    notebookId = book.notebook.id,
                                                    chapterIndex1Based = chIndex,
                                                    visualTitle = title,
                                                    htmlContent = payload
                                                )
                                                if (created != null) db.dao().upsertCanvas(created)
                                            }
                                        },
                                        onDeleteCanvas = { canvasId ->
                                            coroutineScope.launch {
                                                vaultManager.deleteCanvas(book.notebook.id, canvasId)
                                                db.dao().deleteCanvas(canvasId)
                                            }
                                        },
                                        onUpdateCanvasPayload = { canvasId, payload ->
                                            coroutineScope.launch {
                                                val chIndex = activePageIndex + 1
                                                val existing = book.canvases.find { it.id == canvasId }
                                                val vTitle = existing?.title ?: "Simulation"
                                                vaultManager.saveChapterVisual(
                                                    notebookId = book.notebook.id,
                                                    chapterIndex1Based = chIndex,
                                                    visualTitle = vTitle,
                                                    htmlContent = payload
                                                )
                                                if (existing != null) {
                                                    db.dao().upsertCanvas(existing.copy(payloadJson = payload))
                                                }
                                            }
                                        },
                                        onCreateQuestion = { qTitle ->
                                            coroutineScope.launch {
                                                val qId = "q-${System.currentTimeMillis()}"
                                                val newQ = QuestionEntity(
                                                    id = qId,
                                                    notebookId = book.notebook.id,
                                                    title = qTitle,
                                                    answer = "",
                                                    position = book.questions.size
                                                )
                                                db.dao().upsertQuestion(newQ)
                                                persistQuestions(book.notebook.id)
                                                activeEditingQuestion = newQ
                                            }
                                        },
                                        onDeleteQuestion = { qId ->
                                            coroutineScope.launch {
                                                db.dao().deleteQuestion(qId)
                                                persistQuestions(book.notebook.id)
                                            }
                                        },
                                        onOpenQuestionEditor = { question -> activeEditingQuestion = question },
                                        onSyncWithRemote = {
                                            withContext(Dispatchers.IO) {
                                                vaultManager.syncWorkspaceToLocalDatabase()
                                            }
                                        }
                                    )
                                }
                            }
                        }
                    }

                    ActiveScreen.BOOKSHELF -> {
                        BookshelfScreen(
                            notebooks = notebooks,
                            workspaces = workspaces,
                            activeWorkspace = activeWorkspace,
                            allDetails = allDetails,
                            selectedTagFilter = selectedTagFilter,
                            bookmarkIds = bookmarkIds,
                            onSelectTagFilter = { selectedTagFilter = it },
                            onOpenNotebook = { id -> openBookDirect(id) },
                            onConfigureNotebook = { book ->
                                configuringNotebook = book
                                navigateTo(ActiveScreen.CONFIGURE_NOTEBOOK)
                            },
                            onDeleteNotebook = { id ->
                                coroutineScope.launch {
                                    vaultManager.deleteBook(id)
                                    openTabItems = openTabItems.filter { it.notebook.id != id }
                                    recentPageItems = recentPageItems.filter { it.notebook.id != id }
                                }
                            },
                            onToggleBookmark = { bookId -> toggleBookmark(bookId) },
                            onClearAllBookmarks = { clearAllBookmarks() },
                            onSelectWorkspace = { wsId ->
                                coroutineScope.launch {
                                    vaultManager.setActiveWorkspace(wsId)
                                    rescanCurrentWorkspace()
                                }
                            },
                            onCloseWorkspace = { wsId ->
                                coroutineScope.launch {
                                    vaultManager.removeWorkspace(wsId)
                                    openTabItems = openTabItems.filter { it.notebook.workspaceId != wsId }
                                    recentPageItems = recentPageItems.filter { it.notebook.workspaceId != wsId }
                                    val activeId = activeNotebookId
                                    if (activeId != null &&
                                        allNotebooks.find { it.id == activeId }?.workspaceId == wsId
                                    ) {
                                        activeNotebookId = null
                                        if (screenStack.lastOrNull() == ActiveScreen.WORKSPACE) {
                                            screenStack = listOf(ActiveScreen.BOOKSHELF)
                                        }
                                    }
                                    rescanCurrentWorkspace()
                                }
                            },
                            onOpenFolderWorkspace = { folderPickerLauncher.launch(null) },
                            onOpenAllTagsScreen = { navigateTo(ActiveScreen.ALL_TAGS) },
                            onOpenTabsScreen = { isTabsSheetOpen = true },
                            onOpenSettingsScreen = { navigateTo(ActiveScreen.SETTINGS) },
                            onOpenCreateNotebookScreen = {
                                if (activeWorkspace == null) {
                                    Toast.makeText(applicationContext, "Please open a workspace folder first", Toast.LENGTH_SHORT).show()
                                    folderPickerLauncher.launch(null)
                                } else {
                                    navigateTo(ActiveScreen.CREATE_NOTEBOOK)
                                }
                            }
                        )
                    }
                }
            }
        }
    }
}

/**
 * Derives a chapter title from the first non-empty markdown line.
 */
internal fun deriveChapterTitle(markdown: String): String {
    val firstLine = markdown.lineSequence()
        .map { it.trim() }
        .firstOrNull { it.isNotEmpty() }
        ?: return "Untitled Chapter"
    val stripped = firstLine
        .replace(Regex("^[#\\s*_\\->`]+"), "")
        .replace(Regex("[#\\s*_\\->`]+$"), "")
        .trim()
        .take(100)
    return stripped.ifEmpty { "Untitled Chapter" }
}
