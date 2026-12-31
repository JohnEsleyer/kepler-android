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
import com.esper.android.data.local.ActivityLogStore
import com.esper.android.data.local.EsperDatabase
import com.esper.android.data.local.PageTagStore
import com.esper.android.data.model.*
import com.esper.android.data.sync.LocalSyncManager
import com.esper.android.data.sync.SyncProgress
import com.esper.android.data.vault.VaultManager
import com.esper.android.ui.bookshelf.ActivityLogsScreen
import com.esper.android.ui.bookshelf.AllTagsScreen
import com.esper.android.ui.bookshelf.BookshelfScreen
import com.esper.android.ui.bookshelf.ConfigureNotebookScreen
import com.esper.android.ui.bookshelf.CreateNotebookScreen
import com.esper.android.ui.bookshelf.DeviceTransferSheet
import com.esper.android.ui.bookshelf.EnvironmentSearchDialog
import com.esper.android.ui.bookshelf.IncomingTransferDialog
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import com.esper.android.ui.bookshelf.SettingsScreen
import com.esper.android.ui.theme.EsperTheme
import com.esper.android.ui.workspace.QuestionEditorScreen
import com.esper.android.ui.workspace.RecentPageItem
import com.esper.android.ui.workspace.TabItemData
import com.esper.android.ui.workspace.TabsBottomSheet
import com.esper.android.ui.workspace.WorkspaceNavRequest
import com.esper.android.ui.workspace.WorkspaceScreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.UUID

enum class ActiveScreen {
    BOOKSHELF,
    ALL_TAGS,
    SETTINGS,
    ACTIVITY_LOGS,
    CREATE_NOTEBOOK,
    CONFIGURE_NOTEBOOK,
    WORKSPACE
}

class MainActivity : ComponentActivity() {

    private val db by lazy {
        Room.databaseBuilder(applicationContext, EsperDatabase::class.java, "kepler_offline.db")
            .fallbackToDestructiveMigration()
            .addCallback(object : androidx.room.RoomDatabase.Callback() {
                override fun onOpen(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                    super.onOpen(db)
                    // Older builds stored full base64 covers in a single column.
                    // A row larger than the Android CursorWindow (~2 MB) makes
                    // every launch throw SQLiteBlobTooBigException, so heal the
                    // database by dropping those oversized cover blobs.
                    try {
                        db.execSQL(
                            "UPDATE notebooks SET coverImage = NULL WHERE length(coverImage) > 500000"
                        )
                    } catch (_: Exception) {}
                }
            })
            .build()
    }

    private val activityLogStore by lazy {
        ActivityLogStore(applicationContext)
    }

    private val pageTagStore by lazy {
        PageTagStore(applicationContext)
    }

    private val vaultManager by lazy {
        VaultManager(
            applicationContext,
            db,
            activityLogs = activityLogStore,
            pageTags = pageTagStore
        )
    }

    private val stateReplacedCounter = MutableStateFlow(0L)

    private val localSyncManager by lazy {
        LocalSyncManager(
            context = applicationContext,
            vaultManager = vaultManager,
            onStateReplaced = { stateReplacedCounter.update { it + 1L } }
        )
    }

    override fun onStart() {
        super.onStart()
        localSyncManager.start()
    }

    override fun onDestroy() {
        localSyncManager.stop()
        super.onDestroy()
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

    private fun loadPersistedTabs(): PersistedTabState {
        val raw = tabPrefs.getString("tab_state_json", null) ?: return PersistedTabState()
        return try {
            val root = org.json.JSONObject(raw)
            val tabsArr = root.optJSONArray("tabs")
            val tabs = buildList {
                if (tabsArr != null) {
                    for (i in 0 until tabsArr.length()) {
                        val obj = tabsArr.optJSONObject(i) ?: continue
                        val nbId = obj.optString("notebookId", "").trim()
                        val wsId = obj.optString("workspaceId", "").trim()
                        val title = obj.optString("title", "").trim()
                        if (nbId.isEmpty() || wsId.isEmpty()) continue
                        add(
                            PersistedTab(
                                notebookId = nbId,
                                workspaceId = wsId,
                                title = title.ifEmpty { "Notebook" },
                                description = obj.optString("description", ""),
                                coverPreset = obj.optString("coverPreset", "celestial").ifBlank { "celestial" },
                                tagsCsv = obj.optString("tagsCsv", ""),
                                pageNumber = obj.optInt("pageNumber", 1).coerceAtLeast(1),
                                pageId = obj.optString("pageId", "")
                                    .takeIf { it.isNotBlank() && it != "null" },
                                lastOpenedAt = obj.optLong("lastOpenedAt", 0L)
                            )
                        )
                    }
                }
            }
            val recentArr = root.optJSONArray("recentPages")
            val recents = buildList {
                if (recentArr != null) {
                    for (i in 0 until recentArr.length()) {
                        val obj = recentArr.optJSONObject(i) ?: continue
                        val nbId = obj.optString("notebookId", "").trim()
                        val wsId = obj.optString("workspaceId", "").trim()
                        val pageId = obj.optString("pageId", "").trim()
                        if (nbId.isEmpty() || wsId.isEmpty() || pageId.isEmpty()) continue
                        add(
                            PersistedRecentPage(
                                notebookId = nbId,
                                workspaceId = wsId,
                                notebookTitle = obj.optString("notebookTitle", "Notebook"),
                                coverPreset = obj.optString("coverPreset", "celestial").ifBlank { "celestial" },
                                pageId = pageId,
                                pageTitle = obj.optString("pageTitle", "Chapter"),
                                pageNumber = obj.optInt("pageNumber", 1).coerceAtLeast(1)
                            )
                        )
                    }
                }
            }
            val activeId = root.optString("activeNotebookId", "")
                .takeIf { it.isNotBlank() && it != "null" }
            PersistedTabState(
                tabs = tabs,
                recentPages = recents,
                activeNotebookId = activeId,
                activePageIndex = root.optInt("activePageIndex", 0).coerceAtLeast(0)
            )
        } catch (_: Exception) {
            PersistedTabState()
        }
    }

    private fun savePersistedTabs(
        tabs: List<TabItemData>,
        recent: List<RecentPageItem>,
        activeNotebookId: String?,
        activePageIndex: Int
    ) {
        try {
            val root = org.json.JSONObject()
            val tabsArr = org.json.JSONArray()
            tabs.distinctBy { it.notebook.id }.forEach { t ->
                tabsArr.put(
                    org.json.JSONObject().apply {
                        put("notebookId", t.notebook.id)
                        put("workspaceId", t.notebook.workspaceId)
                        put("title", t.notebook.title)
                        put("description", t.notebook.description)
                        put("coverPreset", t.notebook.coverPreset)
                        put("tagsCsv", t.notebook.tagsCsv)
                        put("pageNumber", t.pageNumber)
                        put("pageId", t.pageId)
                        put("lastOpenedAt", t.lastOpenedAt)
                    }
                )
            }
            val recentArr = org.json.JSONArray()
            recent.distinctBy { "${it.notebook.id}:${it.page.id}" }.forEach { r ->
                recentArr.put(
                    org.json.JSONObject().apply {
                        put("notebookId", r.notebook.id)
                        put("workspaceId", r.notebook.workspaceId)
                        put("notebookTitle", r.notebook.title)
                        put("coverPreset", r.notebook.coverPreset)
                        put("pageId", r.page.id)
                        put("pageTitle", r.page.title)
                        put("pageNumber", r.pageNumber)
                    }
                )
            }
            root.put("tabs", tabsArr)
            root.put("recentPages", recentArr)
            root.put("activeNotebookId", activeNotebookId)
            root.put("activePageIndex", activePageIndex)
            tabPrefs.edit().putString("tab_state_json", root.toString()).apply()
        } catch (_: Exception) {}
    }

    private fun requestAllFilesAccessIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
            !Environment.isExternalStorageManager()
        ) {
            // Ask at most once so users who prefer SAF are never trapped in a
            // Settings loop on every launch.
            val prefs = getSharedPreferences("kepler_workspace_prefs", Context.MODE_PRIVATE)
            if (prefs.getBoolean("all_files_prompted", false)) return
            prefs.edit().putBoolean("all_files_prompted", true).apply()
            try {
                val intent = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION).apply {
                    data = Uri.parse("package:$packageName")
                }
                startActivity(intent)
            } catch (_: Exception) {
                try {
                    startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
                } catch (_: Exception) {}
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
                val initialTabState = remember { loadPersistedTabs() }
                val rescanMutex = remember { Mutex() }
                val activityLogs by activityLogStore.logs.collectAsState()
                val allPageTags by pageTagStore.tags.collectAsState()
                var workspaceNavRequest by remember { mutableStateOf<WorkspaceNavRequest?>(null) }

                var screenStack by remember {
                    mutableStateOf(listOf(ActiveScreen.BOOKSHELF))
                }
                val currentScreen = screenStack.lastOrNull() ?: ActiveScreen.BOOKSHELF

                // Start on the bookshelf until the persisted notebook has been
                // validated against the on-disk workspace. Restoring straight
                // into WORKSPACE used to crash when data files were deleted.
                var activeNotebookId by remember { mutableStateOf<String?>(null) }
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
                var hasCompletedInitialLaunch by remember { mutableStateOf(false) }
                var isTransferSheetOpen by remember { mutableStateOf(false) }
                var isEnvironmentSearchOpen by remember { mutableStateOf(false) }
                var rootName by remember { mutableStateOf(vaultManager.getRootName()) }
                var rootPath by remember { mutableStateOf(vaultManager.getRootDisplayPath()) }

                fun refreshRootInfo() {
                    rootName = vaultManager.getRootName()
                    rootPath = vaultManager.getRootDisplayPath()
                }

                // Persist any tab/recent/active-tab mutations immediately. Skip
                // the first write until the restored state has been validated,
                // otherwise an invalid persisted notebook would be erased.
                LaunchedEffect(
                    openTabItems,
                    recentPageItems,
                    activeNotebookId,
                    activePageIndex,
                    hasCompletedInitialLaunch
                ) {
                    if (hasCompletedInitialLaunch) {
                        savePersistedTabs(openTabItems, recentPageItems, activeNotebookId, activePageIndex)
                    }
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
                    rescanMutex.withLock {
                        val resolvedWorkspace = withContext(Dispatchers.IO) {
                            vaultManager.getActiveWorkspace()
                            vaultManager.syncWorkspaceToLocalDatabase()
                            vaultManager.getActiveWorkspace()
                        }
                        // Only touch Compose state from the main thread.
                        activeWorkspace = resolvedWorkspace

                        if (resolvedWorkspace == null) {
                            // All workspaces were removed/unreadable: drop any
                            // stale navigation state so the app opens on the
                            // default bookshelf instead of an empty workspace.
                            openTabItems = emptyList()
                            recentPageItems = emptyList()
                            activeNotebookId = null
                            activeEditingQuestion = null
                            configuringNotebook = null
                            selectedTagFilter = "All"
                            screenStack = listOf(ActiveScreen.BOOKSHELF)
                            return@withLock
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
                        }.distinctBy { it.notebook.id }
                        recentPageItems = recentPageItems
                            .filter { it.notebook.workspaceId in validIds }
                            .distinctBy { "${it.notebook.id}:${it.page.id}" }
                        val currentId = activeNotebookId
                        if (currentId != null) {
                            val exists = withContext(Dispatchers.IO) {
                                db.dao().getNotebookById(currentId) != null
                            }
                            if (!exists) {
                                activeNotebookId = null
                                activeEditingQuestion = null
                                configuringNotebook = null
                                if (screenStack.lastOrNull() == ActiveScreen.WORKSPACE) {
                                    screenStack = listOf(ActiveScreen.BOOKSHELF)
                                }
                            }
                        }
                    }
                }

                val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
                DisposableEffect(lifecycleOwner) {
                    val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
                        if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME &&
                            hasCompletedInitialLaunch
                        ) {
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
                    // Restore the workspace screen only after disk validation
                    // confirmed the notebook still exists. Always default to the
                    // last chapter when opening a book (see _dev/conventions.md).
                    if (initialActiveId != null) {
                        val initialDetails = withContext(Dispatchers.IO) {
                            db.dao().getNotebookDetails(initialActiveId)
                        }
                        if (initialDetails != null) {
                            val lastChapterIndex = defaultChapterIndex(initialDetails.pages)
                            val lastChapter = sortedTopLevelChapters(initialDetails.pages).getOrNull(lastChapterIndex)
                            activeNotebookId = initialActiveId
                            activePageIndex = lastChapterIndex
                            openTabItems = openTabItems.map { tab ->
                                if (tab.notebook.id == initialActiveId) {
                                    tab.copy(
                                        pageNumber = lastChapterIndex + 1,
                                        pageId = lastChapter?.id ?: tab.pageId
                                    )
                                } else {
                                    tab
                                }
                            }
                            screenStack = listOf(ActiveScreen.BOOKSHELF, ActiveScreen.WORKSPACE)
                        }
                    }
                    hasCompletedInitialLaunch = true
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

                        val resolvedDetails = details
                        if (resolvedDetails == null) {
                            // The book was deleted from disk / its workspace is
                            // gone; remove the dead tab instead of opening an
                            // empty workspace screen.
                            openTabItems = openTabItems.filterNot { it.notebook.id == docId }
                            if (activeNotebookId == docId) {
                                activeNotebookId = null
                                if (screenStack.lastOrNull() == ActiveScreen.WORKSPACE) {
                                    screenStack = listOf(ActiveScreen.BOOKSHELF)
                                }
                            }
                            return@launch
                        }

                        val chapters = resolvedDetails.pages
                            .filter { it.parentId == null }
                            .sortedWith(compareBy({ it.position }, { it.id }))
                        val safeIndex = pageIndex.coerceIn(0, (chapters.size - 1).coerceAtLeast(0))
                        val page = chapters.getOrNull(safeIndex)
                        val now = System.currentTimeMillis()
                        withContext(Dispatchers.IO) { vaultManager.touchBookOpened(docId) }

                        activeNotebookId = docId
                        activePageIndex = safeIndex
                        // Queue/MRU order: keep the most recently opened tab at the top.
                        val existingTab = openTabItems.find { it.notebook.id == docId }
                        val updatedTab = if (existingTab != null) {
                            existingTab.copy(
                                notebook = details?.notebook ?: existingTab.notebook,
                                pageNumber = safeIndex + 1,
                                pageId = page?.id ?: existingTab.pageId,
                                lastOpenedAt = now
                            )
                        } else {
                            val nb = details?.notebook
                                ?: allNotebooks.find { n -> n.id == docId }
                            nb?.let {
                                TabItemData(
                                    notebook = it,
                                    pageNumber = safeIndex + 1,
                                    pageId = page?.id,
                                    lastOpenedAt = now
                                )
                            }
                        }
                        if (updatedTab != null) {
                            openTabItems = listOf(updatedTab) + openTabItems.filterNot { it.notebook.id == docId }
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

                        // Always default to the last top-level chapter when opening a book
                        // (see _dev/conventions.md: last page holds new ideas, start pages hold older notes).
                        val pages = details?.pages.orEmpty()
                        val chapters = sortedTopLevelChapters(pages)
                        val lastChapterIndex = defaultChapterIndex(pages)
                        val lastChapter = chapters.getOrNull(lastChapterIndex)

                        val now = System.currentTimeMillis()
                        withContext(Dispatchers.IO) { vaultManager.touchBookOpened(id) }
                        // Queue/MRU order: prepend the opened tab so the newest appears at the top.
                        val existing = openTabItems.find { it.notebook.id == id }
                        val tabToOpen = if (existing == null) {
                            TabItemData(
                                notebook = nb,
                                pageNumber = lastChapterIndex + 1,
                                pageId = lastChapter?.id,
                                lastOpenedAt = now
                            )
                        } else {
                            existing.copy(
                                notebook = nb,
                                pageNumber = lastChapterIndex + 1,
                                pageId = lastChapter?.id ?: existing.pageId,
                                lastOpenedAt = now
                            )
                        }
                        openTabItems = listOf(tabToOpen) + openTabItems.filterNot { it.notebook.id == id }
                        activeNotebookId = id
                        activePageIndex = lastChapterIndex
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
                        coroutineScope.launch {
                            val added = withContext(Dispatchers.IO) {
                                vaultManager.setRootDirectory(uri)
                            }
                            refreshRootInfo()
                            activeWorkspace = added
                            rescanCurrentWorkspace()
                            val selectedRoot = rootName.ifBlank { "Root directory" }
                            Toast.makeText(applicationContext, "Root directory set: $selectedRoot", Toast.LENGTH_SHORT).show()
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
                                val next = remaining.maxByOrNull { it.lastOpenedAt } ?: remaining.firstOrNull()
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

                    ActiveScreen.ACTIVITY_LOGS -> {
                        ActivityLogsScreen(
                            logs = activityLogs,
                            onNavigateBack = { popScreen() },
                            onClearLogs = { activityLogStore.clear() }
                        )
                    }

                    ActiveScreen.SETTINGS -> {
                        val currentWs = activeWorkspace
                        var dbSizeBytes by remember { mutableStateOf(0L) }
                        var sizeRefreshKey by remember { mutableIntStateOf(0) }
                        val allCoverImages = remember(allNotebooks) {
                            allNotebooks.map { it.coverImage }
                        }
                        LaunchedEffect(allCoverImages, sizeRefreshKey) {
                            dbSizeBytes = withContext(Dispatchers.IO) {
                                vaultManager.getDatabaseSizeBytes(allCoverImages)
                            }
                        }
                        var configuredRootName by remember { mutableStateOf(vaultManager.getConfiguredRootName()) }
                        SettingsScreen(
                            workspaceName = currentWs?.name ?: "Kepler Database",
                            databaseSizeBytes = dbSizeBytes,
                            notebookCount = notebooks.size,
                            rootName = configuredRootName,
                            onUpdateRootName = { newName ->
                                vaultManager.setRootName(newName)
                                refreshRootInfo()
                                configuredRootName = vaultManager.getConfiguredRootName()
                                val msg = if (newName.isBlank()) {
                                    "Root name reset to ${configuredRootName.ifBlank { "folder name" }}"
                                } else {
                                    "Root name updated: $configuredRootName"
                                }
                                Toast.makeText(applicationContext, msg, Toast.LENGTH_SHORT).show()
                            },
                            onExportDatabase = {
                                coroutineScope.launch {
                                    try {
                                        val fileName = "kepler-${System.currentTimeMillis()}.db"
                                        val tmpFile = java.io.File(cacheDir, fileName)
                                        val chapters = withContext(Dispatchers.IO) {
                                            vaultManager.exportSQLiteSnapshot(tmpFile)
                                        }
                                        val savedName = withContext(Dispatchers.IO) {
                                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                                                val values = android.content.ContentValues().apply {
                                                    put(android.provider.MediaStore.Downloads.DISPLAY_NAME, fileName)
                                                    put(android.provider.MediaStore.Downloads.MIME_TYPE, "application/x-sqlite3")
                                                }
                                                val outUri = contentResolver.insert(
                                                    android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                                                    values
                                                ) ?: throw java.io.IOException("Unable to create file in Downloads")
                                                contentResolver.openOutputStream(outUri)?.use { out ->
                                                    tmpFile.inputStream().use { it.copyTo(out) }
                                                } ?: throw java.io.IOException("Unable to write file to Downloads")
                                                tmpFile.delete()
                                                fileName
                                            } else {
                                                val downloads = android.os.Environment.getExternalStoragePublicDirectory(
                                                    android.os.Environment.DIRECTORY_DOWNLOADS
                                                )
                                                downloads.mkdirs()
                                                val dest = java.io.File(downloads, fileName)
                                                tmpFile.copyTo(dest, overwrite = true)
                                                tmpFile.delete()
                                                dest.name
                                            }
                                        }
                                        sizeRefreshKey++
                                        Toast.makeText(
                                            applicationContext,
                                            "Exported $savedName ($chapters chapters)",
                                            Toast.LENGTH_LONG
                                        ).show()
                                    } catch (e: Exception) {
                                        Toast.makeText(applicationContext, "Export failed: ${e.message}", Toast.LENGTH_LONG).show()
                                    }
                                }
                            },
                            onImportDatabase = { uri ->
                                coroutineScope.launch {
                                    try {
                                        val tmpFile = java.io.File(cacheDir, "import-${System.currentTimeMillis()}.db")
                                        withContext(Dispatchers.IO) {
                                            contentResolver.openInputStream(uri)?.use { input ->
                                                tmpFile.outputStream().use { output -> input.copyTo(output) }
                                            } ?: throw java.io.IOException("Unable to read selected database file")
                                        }
                                        val result = withContext(Dispatchers.IO) {
                                            try {
                                                vaultManager.importSQLiteSnapshot(tmpFile)
                                            } finally {
                                                tmpFile.delete()
                                            }
                                        }
                                        sizeRefreshKey++
                                        refreshRootInfo()
                                        Toast.makeText(
                                            applicationContext,
                                            "Imported ${result.workspaces} workspaces, ${result.books} books, ${result.chapters} chapters",
                                            Toast.LENGTH_LONG
                                        ).show()
                                    } catch (e: Exception) {
                                        Toast.makeText(applicationContext, "Import failed: ${e.message}", Toast.LENGTH_LONG).show()
                                    }
                                }
                            },
                            onImportPackage = { uri ->
                                coroutineScope.launch {
                                    val ws = activeWorkspace
                                    if (ws == null) {
                                        Toast.makeText(applicationContext, "Please create a workspace first", Toast.LENGTH_SHORT).show()
                                        return@launch
                                    }
                                    try {
                                        val imported = withContext(Dispatchers.IO) {
                                            ZipImporter.importPackage(applicationContext, uri, db, ws.id)
                                        }
                                        vaultManager.importBook(imported)
                                        sizeRefreshKey++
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
                                    sizeRefreshKey++
                                    Toast.makeText(applicationContext, "Cleaned up ${ids.size} orphaned subpages", Toast.LENGTH_SHORT).show()
                                }
                            },
                            onOpenActivityLogs = { navigateTo(ActiveScreen.ACTIVITY_LOGS) },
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
                                    val chapterDefaults = remember(book.notebook.chapterDefaultViewsJson) {
                                        try {
                                            val obj = org.json.JSONObject(book.notebook.chapterDefaultViewsJson)
                                            obj.keys().asSequence().associateWith { key -> obj.optString(key) }
                                        } catch (_: Exception) {
                                            emptyMap()
                                        }
                                    }
                                    val volumes = remember(book.notebook.volumesJson) {
                                        VolumeHelper.parseVolumesFromJson(book.notebook.volumesJson)
                                    }
                                    WorkspaceScreen(
                                        notebookId = book.notebook.id,
                                        rootName = rootName.ifBlank { "Root" },
                                        workspaceName = workspaces.find { it.id == book.notebook.workspaceId }?.name
                                            ?: activeWorkspace?.name.orEmpty(),
                                        notebookTitle = book.notebook.title,
                                        pages = book.pages,
                                        canvases = book.canvases,
                                        questions = book.questions,
                                        activePageIndex = activePageIndex,
                                        allPageTags = allPageTags,
                                        onSaveItemTag = { tag ->
                                            pageTagStore.saveTag(tag)
                                        },
                                        onDeleteItemTag = { tagId ->
                                            pageTagStore.deleteTag(tagId)
                                        },
                                        navigateRequest = workspaceNavRequest,
                                        onNavigateRequestHandled = { workspaceNavRequest = null },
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
                                        onCreatePage = { title, _, volume ->
                                            coroutineScope.launch {
                                                val created = vaultManager.createChapter(book.notebook.id, title, volume)
                                                if (created != null) {
                                                    db.dao().upsertPage(created)
                                                    val updatedTopLevel = sortedTopLevelChapters(
                                                        db.dao().getPagesForNotebook(book.notebook.id)
                                                    )
                                                    val newIdx = updatedTopLevel.indexOfFirst { it.id == created.id }
                                                    if (newIdx >= 0) {
                                                        activePageIndex = newIdx
                                                    }
                                                }
                                            }
                                        },
                                        volumes = volumes,
                                        onCreateVolume = { vTitle, onCreated ->
                                            coroutineScope.launch {
                                                val created = vaultManager.createVolume(book.notebook.id, vTitle)
                                                if (created != null) {
                                                    onCreated(created.number)
                                                    Toast.makeText(applicationContext, "Created ${created.title}", Toast.LENGTH_SHORT).show()
                                                }
                                            }
                                        },
                                        onRenameVolume = { volNum, newTitle ->
                                            coroutineScope.launch {
                                                vaultManager.renameVolume(book.notebook.id, volNum, newTitle)
                                            }
                                        },
                                        onDeleteVolume = { volNum ->
                                            coroutineScope.launch {
                                                vaultManager.deleteVolume(book.notebook.id, volNum)
                                            }
                                        },
                                        onMovePageToVolume = { pageId, targetVol ->
                                            coroutineScope.launch {
                                                vaultManager.moveChapterToVolume(book.notebook.id, pageId, targetVol)
                                                val targetTitle = volumes.find { it.number == targetVol }?.title
                                                    ?: VolumeHelper.defaultTitle(targetVol)
                                                Toast.makeText(applicationContext, "Moved chapter to $targetTitle", Toast.LENGTH_SHORT).show()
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
                                                val wsName = activeWorkspace?.name ?: "Workspace"
                                                vaultManager.logActivity("ADD", "$wsName/${book.notebook.title}/$qTitle")
                                                activeEditingQuestion = newQ
                                            }
                                        },
                                        onDeleteQuestion = { qId ->
                                            coroutineScope.launch {
                                                val qTitle = book.questions.find { it.id == qId }?.title ?: qId
                                                db.dao().deleteQuestion(qId)
                                                persistQuestions(book.notebook.id)
                                                val wsName = activeWorkspace?.name ?: "Workspace"
                                                vaultManager.logActivity("DELETE", "$wsName/${book.notebook.title}/$qTitle")
                                            }
                                        },
                                        onOpenQuestionEditor = { question -> activeEditingQuestion = question },
                                        onSyncWithRemote = {
                                            withContext(Dispatchers.IO) {
                                                vaultManager.syncWorkspaceToLocalDatabase()
                                            }
                                        },
                                        chapterDefaultViews = chapterDefaults,
                                        onSaveChapterDefaultView = { pageId, view ->
                                            coroutineScope.launch {
                                                vaultManager.setChapterDefaultView(book.notebook.id, pageId, view)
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
                            onOpenFolderWorkspace = { folderPickerLauncher.launch(null) },
                            rootName = rootName,
                            rootPath = rootPath,
                            onCreateWorkspace = { name ->
                                coroutineScope.launch {
                                    val created = withContext(Dispatchers.IO) {
                                        vaultManager.createWorkspace(name)
                                    }
                                    if (created != null) {
                                        activeWorkspace = created
                                        rescanCurrentWorkspace()
                                        Toast.makeText(applicationContext, "Created workspace: ${created.name}", Toast.LENGTH_SHORT).show()
                                    } else {
                                        Toast.makeText(applicationContext, "Could not create workspace. Check the root directory.", Toast.LENGTH_LONG).show()
                                    }
                                }
                            },
                            onOpenTransfer = { isTransferSheetOpen = true },
                            onOpenEnvironmentSearch = { isEnvironmentSearchOpen = true },
                            onOpenAllTagsScreen = { navigateTo(ActiveScreen.ALL_TAGS) },
                            onOpenTabsScreen = { isTabsSheetOpen = true },
                            onOpenSettingsScreen = { navigateTo(ActiveScreen.SETTINGS) },
                            onOpenCreateNotebookScreen = {
                                if (activeWorkspace == null) {
                                    if (rootName.isBlank()) {
                                        Toast.makeText(applicationContext, "Please choose a root directory first", Toast.LENGTH_SHORT).show()
                                        folderPickerLauncher.launch(null)
                                    } else {
                                        Toast.makeText(applicationContext, "Please create or select a workspace first", Toast.LENGTH_SHORT).show()
                                    }
                                } else {
                                    navigateTo(ActiveScreen.CREATE_NOTEBOOK)
                                }
                            }
                        )
                    }
                }

                DeviceTransferSheet(
                    isOpen = isTransferSheetOpen,
                    rootName = rootName,
                    localInfo = remember(isTransferSheetOpen) { localSyncManager.localInfo() },
                    onScan = { withContext(Dispatchers.IO) { localSyncManager.discoverDevices() } },
                    onTransfer = { host, port, onProgress ->
                        withContext(Dispatchers.IO) {
                            localSyncManager.transferToDevice(host, port, onProgress)
                        }
                    },
                    onClose = { isTransferSheetOpen = false },
                    onTransferComplete = {}
                )

                val incomingTransfer by localSyncManager.incomingTransfer.collectAsState()
                val syncVersion by stateReplacedCounter.collectAsState()

                LaunchedEffect(syncVersion) {
                    if (syncVersion > 0L) {
                        refreshRootInfo()
                        rescanCurrentWorkspace()
                    }
                }

                IncomingTransferDialog(
                    state = incomingTransfer,
                    onAccept = { id -> localSyncManager.acceptIncomingTransfer(id) },
                    onRefuse = { id -> localSyncManager.refuseIncomingTransfer(id) },
                    onDismiss = { localSyncManager.dismissIncomingTransfer() }
                )

                EnvironmentSearchDialog(
                    isOpen = isEnvironmentSearchOpen,
                    rootName = rootName,
                    workspaces = workspaces,
                    activeWorkspaceId = activeWorkspace?.id.orEmpty(),
                    onLoadNotebooks = { vaultManager.listRootNotebooks() },
                    onLoadSearchEntries = { vaultManager.listRootSearchEntries() },
                    onSelectWorkspace = { wsId ->
                        coroutineScope.launch {
                            vaultManager.setActiveWorkspace(wsId)
                            rescanCurrentWorkspace()
                        }
                    },
                    onSelectNotebook = { entry ->
                        coroutineScope.launch {
                            if (entry.workspaceId != activeWorkspace?.id) {
                                withContext(Dispatchers.IO) {
                                    vaultManager.setActiveWorkspace(entry.workspaceId)
                                }
                                rescanCurrentWorkspace()
                            } else {
                                val exists = withContext(Dispatchers.IO) {
                                    db.dao().getNotebookById(entry.id) != null
                                }
                                if (!exists) {
                                    rescanCurrentWorkspace()
                                }
                            }
                            openBookDirect(entry.id)
                        }
                    },
                    onSelectSearchEntry = { entry ->
                        coroutineScope.launch {
                            if (entry.workspaceId.isNotBlank() && entry.workspaceId != activeWorkspace?.id) {
                                withContext(Dispatchers.IO) {
                                    vaultManager.setActiveWorkspace(entry.workspaceId)
                                }
                                rescanCurrentWorkspace()
                            } else {
                                val exists = withContext(Dispatchers.IO) {
                                    db.dao().getNotebookById(entry.bookId) != null
                                }
                                if (!exists) {
                                    rescanCurrentWorkspace()
                                }
                            }

                            val details = withContext(Dispatchers.IO) {
                                db.dao().getNotebookDetails(entry.bookId)
                            } ?: return@launch
                            val topLevel = sortedTopLevelChapters(details.pages)
                            val targetChIdx = if (entry.itemKind == "chapter") {
                                val byId = topLevel.indexOfFirst { it.id == entry.id }
                                val byShort = if (byId >= 0) byId else topLevel.indexOfFirst {
                                    PageTagHelper.shortIdForPage(it.id) == entry.shortId
                                }
                                if (byShort >= 0) byShort
                                else entry.chapterIndex.coerceIn(0, (topLevel.size - 1).coerceAtLeast(0))
                            } else {
                                defaultChapterIndex(details.pages)
                            }
                            val targetPage = topLevel.getOrNull(targetChIdx)
                            val now = System.currentTimeMillis()
                            withContext(Dispatchers.IO) { vaultManager.touchBookOpened(entry.bookId) }

                            val existingTab = openTabItems.find { it.notebook.id == entry.bookId }
                            val updatedTab = if (existingTab != null) {
                                existingTab.copy(
                                    notebook = details.notebook,
                                    pageNumber = targetChIdx + 1,
                                    pageId = targetPage?.id ?: existingTab.pageId,
                                    lastOpenedAt = now
                                )
                            } else {
                                TabItemData(
                                    notebook = details.notebook,
                                    pageNumber = targetChIdx + 1,
                                    pageId = targetPage?.id,
                                    lastOpenedAt = now
                                )
                            }
                            openTabItems = listOf(updatedTab) + openTabItems.filterNot { it.notebook.id == entry.bookId }
                            activeNotebookId = entry.bookId
                            activePageIndex = targetChIdx
                            workspaceNavRequest = WorkspaceNavRequest(
                                id = now,
                                bookId = entry.bookId,
                                chapterIndex = if (entry.itemKind == "chapter") targetChIdx else null,
                                subpageId = if (entry.itemKind == "subpage") entry.id else null
                            )
                            navigateTo(ActiveScreen.WORKSPACE)
                        }
                    },
                    onDismiss = { isEnvironmentSearchOpen = false }
                )
            }
        }
    }
}

/**
 * Returns top-level chapters (excluding subpages) in canonical display order.
 */
internal fun sortedTopLevelChapters(pages: List<PageEntity>): List<PageEntity> =
    pages
        .filter { it.parentId == null }
        .sortedWith(compareBy({ it.position }, { it.id }))

/**
 * Returns the 0-based index of the last top-level chapter in [pages].
 * Every book opening defaults to the last chapter so new ideas are captured
 * at the end while earlier chapters hold older information (see _dev/conventions.md).
 */
internal fun defaultChapterIndex(pages: List<PageEntity>): Int =
    (sortedTopLevelChapters(pages).size - 1).coerceAtLeast(0)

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
