package com.esper.android.ui.workspace

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.view.ViewGroup
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.esper.android.data.model.BookVolume
import com.esper.android.data.model.CanvasEntity
import com.esper.android.data.model.PageEntity
import com.esper.android.data.model.PageTag
import com.esper.android.data.model.PageTagHelper
import com.esper.android.data.model.QuestionEntity
import com.esper.android.data.model.VolumeHelper
import com.esper.android.ui.canvas.DrawingCanvasView
import com.esper.android.ui.components.ConfirmDeleteDialog
import com.esper.android.ui.components.EditorSkeleton
import com.esper.android.ui.components.LocalReadOnlyMode
import com.esper.android.ui.components.OfflineNoticeBanner
import com.esper.android.ui.components.SimulationSkeleton
import com.esper.android.ui.components.UnsavedChangesDialog
import com.esper.android.ui.components.UnsavedChangesGuard
import com.esper.android.ui.lexical.ComposeLexicalEditor
import com.esper.android.ui.theme.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

enum class ViewportMode {
    SPLIT,
    ATTACHMENT_FULL,
    EDITOR_FULL
}

data class WorkspaceNavRequest(
    val id: Long,
    val bookId: String,
    val chapterIndex: Int? = null,
    val subpageId: String? = null
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun WorkspaceScreen(
    notebookId: String = "",
    rootName: String = "",
    workspaceName: String = "",
    notebookTitle: String,
    pages: List<PageEntity>,
    canvases: List<CanvasEntity>,
    questions: List<QuestionEntity>,
    activePageIndex: Int,
    onOpenTabsScreen: () -> Unit,
    onOpenJournal: () -> Unit = {},
    onOpenConfigureBook: () -> Unit = {},
    onNavigateBack: () -> Unit,
    onSelectPage: (Int) -> Unit,
    onCreatePage: (title: String, parentId: String?, volume: Int) -> Unit,
    onDeletePage: (pageId: String) -> Unit,
    onReorderPages: (fromIndex: Int, toIndex: Int) -> Unit = { _, _ -> },
    volumes: List<BookVolume> = VolumeHelper.DEFAULT_VOLUMES,
    onCreateVolume: (title: String?, onCreated: (Int) -> Unit) -> Unit = { _, _ -> },
    onRenameVolume: (volumeNumber: Int, newTitle: String) -> Unit = { _, _ -> },
    onDeleteVolume: (volumeNumber: Int) -> Unit = {},
    onMovePageToVolume: (pageId: String, targetVolume: Int) -> Unit = { _, _ -> },
    onSaveNotes: suspend (pageId: String, content: String) -> Boolean,
    onAttachCanvas: (title: String, kind: String, payload: String) -> Unit,
    onDeleteCanvas: (canvasId: String) -> Unit,
    onUpdateCanvasPayload: (canvasId: String, payload: String) -> Unit,
    onAssignCanvasToPage: (canvasId: String) -> Unit = {},
    onCreateQuestion: (title: String) -> Unit,
    onDeleteQuestion: (questionId: String) -> Unit,
    onOpenQuestionEditor: (QuestionEntity) -> Unit,
    onCreateSubpage: ((title: String) -> String?)? = null,
    onSyncWithRemote: suspend () -> Unit = {},
    chapterDefaultViews: Map<String, String> = emptyMap(),
    onSaveChapterDefaultView: (pageId: String, view: String) -> Unit = { _, _ -> },
    allPageTags: List<PageTag> = emptyList(),
    onSaveItemTag: (PageTag) -> Unit = {},
    onDeleteItemTag: (String) -> Unit = {},
    navigateRequest: WorkspaceNavRequest? = null,
    onNavigateRequestHandled: () -> Unit = {}
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val isReadOnly = LocalReadOnlyMode.current
    var splitRatio by remember { mutableFloatStateOf(0.42f) }
    var viewportMode by remember { mutableStateOf(ViewportMode.SPLIT) }
    var isDraggingSplitter by remember { mutableStateOf(false) }

    var isChaptersDrawerOpen by remember { mutableStateOf(false) }
    var isPathExpanded by remember { mutableStateOf(false) }
    var isTagsScreenOpen by remember { mutableStateOf(false) }

    var isCommentsSheetOpen by remember { mutableStateOf(false) }
    var isQuestionsSheetOpen by remember { mutableStateOf(false) }
    var isAttachmentsSheetOpen by remember { mutableStateOf(false) }
    var showHtmlCodeEditor by remember { mutableStateOf(false) }
    var showDeleteCanvasConfirm by remember { mutableStateOf(false) }

    val chapters = remember(pages) {
        pages.filter { it.parentId == null }.sortedWith(compareBy({ it.position }, { it.id }))
    }
    val subpagesMap = remember(pages) {
        pages.filter { it.parentId != null }.associateBy { it.id }
    }

    // If chapters were deleted on disk while a tab remembered a higher index,
    // clamp to a valid chapter instead of rendering an empty workspace.
    LaunchedEffect(chapters.size) {
        if (chapters.isNotEmpty() && activePageIndex > chapters.lastIndex) {
            onSelectPage(chapters.lastIndex)
        }
    }

    // Navigation breadcrumbs stack for Notion-style subpages (kepler-page://<id>)
    var subpageStack by remember { mutableStateOf(listOf<String>()) }
    val currentSubpageId = subpageStack.lastOrNull()

    val normalizedVolumes = remember(volumes, chapters) {
        VolumeHelper.normalizeVolumes(
            volumes,
            chapters.associate { it.id to it.volume }
        )
    }
    val activeChapter = chapters.getOrNull(activePageIndex)
    val activeChapterVolume = activeChapter?.volume ?: normalizedVolumes.first().number
    var drawerVolume by remember { mutableIntStateOf(activeChapterVolume) }

    LaunchedEffect(activeChapter?.id, activeChapter?.volume) {
        val chVol = activeChapter?.volume
        if (chVol != null) {
            drawerVolume = chVol
        }
    }

    LaunchedEffect(normalizedVolumes) {
        if (normalizedVolumes.none { it.number == drawerVolume }) {
            drawerVolume = activeChapter?.volume?.takeIf { v ->
                normalizedVolumes.any { it.number == v }
            } ?: normalizedVolumes.first().number
        }
    }

    val activeVolumeMeta = remember(normalizedVolumes, activeChapterVolume) {
        normalizedVolumes.find { it.number == activeChapterVolume } ?: normalizedVolumes.first()
    }
    val activeVolumeDisplayNum = remember(chapters, activeChapter, activeChapterVolume) {
        val inVol = chapters.filter { it.volume == activeChapterVolume }
        val idx = inVol.indexOfFirst { it.id == activeChapter?.id }
        if (idx >= 0) idx + 1 else activePageIndex + 1
    }

    val activePage = if (currentSubpageId != null) {
        subpagesMap[currentSubpageId] ?: pages.find { it.id == currentSubpageId }
    } else {
        activeChapter
    }

    val resolvedBookId = notebookId.ifBlank { activePage?.notebookId.orEmpty() }
    val activeItemKind = if (currentSubpageId != null) "subpage" else "chapter"
    val activeItemId = activePage?.id.orEmpty()
    val activeItemShortId = remember(activeItemId, activeItemKind) {
        if (activeItemId.isBlank()) ""
        else if (activeItemKind == "subpage") activeItemId
        else PageTagHelper.shortIdForPage(activeItemId)
    }
    val activeItemTags = remember(allPageTags, resolvedBookId, activeItemId, activeItemShortId) {
        if (resolvedBookId.isBlank() || activeItemId.isBlank()) emptyList()
        else allPageTags.filter { tag ->
            tag.bookId == resolvedBookId && (
                tag.itemId == activeItemId ||
                    tag.itemId == activeItemShortId ||
                    PageTagHelper.shortIdForPage(tag.itemId) == activeItemShortId
                )
        }
    }

    val fullBreadcrumbParts = remember(
        rootName, workspaceName, notebookTitle, normalizedVolumes, activeVolumeMeta,
        activeVolumeDisplayNum, activeChapter, activePageIndex, subpageStack, subpagesMap
    ) {
        buildList {
            add("Root" to rootName.ifBlank { "Root" })
            if (workspaceName.isNotBlank()) add("Workspace" to workspaceName)
            add("Book" to notebookTitle)
            if (normalizedVolumes.size > 1 && activeChapter != null) {
                add("Volume" to activeVolumeMeta.title)
            }
            if (activeChapter != null) {
                val chLabel = if (normalizedVolumes.size > 1) {
                    "$activeVolumeDisplayNum. ${activeChapter.title}"
                } else {
                    "${activePageIndex + 1}. ${activeChapter.title}"
                }
                add("Chapter" to chLabel)
            }
            for (spId in subpageStack) {
                add("Page" to (subpagesMap[spId]?.title ?: spId))
            }
        }
    }
    val fullBreadcrumbText = remember(fullBreadcrumbParts) {
        fullBreadcrumbParts.joinToString(" / ") { it.second }
    }

    LaunchedEffect(navigateRequest?.id) {
        val req = navigateRequest ?: return@LaunchedEffect
        if (req.bookId.isNotBlank() && resolvedBookId.isNotBlank() && req.bookId != resolvedBookId) {
            return@LaunchedEffect
        }
        if (req.subpageId != null) {
            subpageStack = listOf(req.subpageId)
            isTagsScreenOpen = false
        } else if (req.chapterIndex != null && req.chapterIndex >= 0) {
            subpageStack = emptyList()
            isTagsScreenOpen = false
            onSelectPage(req.chapterIndex)
        }
        onNavigateRequestHandled()
    }

    // Unsaved-draft protection: every exit vector (system back, top bar back,
    // chapter switch, tabs, journal, configure book) goes through this guard.
    val unsavedGuard = remember { UnsavedChangesGuard() }
    var currentNotes by remember(activePage?.id) { mutableStateOf(activePage?.notes ?: "") }

    fun viewportModeToKey(mode: ViewportMode): String = when (mode) {
        ViewportMode.EDITOR_FULL -> "editor_full"
        ViewportMode.SPLIT -> "split"
        ViewportMode.ATTACHMENT_FULL -> "companion_full"
    }

    fun keyToViewportMode(key: String?): ViewportMode? = when (key) {
        "editor_full" -> ViewportMode.EDITOR_FULL
        "split" -> ViewportMode.SPLIT
        "companion_full" -> ViewportMode.ATTACHMENT_FULL
        else -> null
    }

    fun applyViewportMode(mode: ViewportMode) {
        viewportMode = mode
        val page = activePage
        if (page != null && page.parentId == null) {
            onSaveChapterDefaultView(page.id, viewportModeToKey(mode))
        }
    }

    // Apply the saved per-chapter default view when opening a chapter.
    LaunchedEffect(activePage?.id, chapterDefaultViews) {
        val page = activePage ?: return@LaunchedEffect
        if (page.parentId == null) {
            viewportMode = keyToViewportMode(chapterDefaultViews[page.id]) ?: ViewportMode.SPLIT
        }
    }

    fun guardNavigation(action: () -> Unit) {
        if (isReadOnly) action() else unsavedGuard.requestNavigation(action)
    }

    fun openSubpage(subId: String) {
        val cleanId = subId.trim()
        if (cleanId.isEmpty() || subpageStack.lastOrNull() == cleanId) return
        val parentPage = activePage
        val parentNotes = currentNotes
        if (!isReadOnly && parentPage != null && parentNotes != parentPage.notes) {
            coroutineScope.launch {
                onSaveNotes(parentPage.id, parentNotes)
                unsavedGuard.setDirty(false)
                subpageStack = subpageStack + cleanId
            }
        } else {
            subpageStack = subpageStack + cleanId
        }
    }

    val attachedCanvas = remember(canvases, activePageIndex) {
        // Visuals are strictly per chapter matching the 1-based index (e.g. 01_orbit.html)
        val chapterNum1Based = activePageIndex + 1
        canvases.firstOrNull { it.assignedChapter == chapterNum1Based }
    }

    val hasAttachment = attachedCanvas != null

    // The editor renders immediately - the old 300 ms artificial delay made
    // every chapter flash a skeleton before the text appeared.
    var isAttachmentReady by remember { mutableStateOf(false) }

    LaunchedEffect(activePageIndex, hasAttachment) {
        isAttachmentReady = false
        if (hasAttachment) {
            delay(100)
            isAttachmentReady = true
        } else {
            isAttachmentReady = true
        }
    }

    var simWebView by remember { mutableStateOf<WebView?>(null) }

    BackHandler {
        if (unsavedGuard.isDialogVisible) {
            unsavedGuard.cancel()
        } else if (isTagsScreenOpen) {
            isTagsScreenOpen = false
        } else if (subpageStack.isNotEmpty()) {
            subpageStack = subpageStack.dropLast(1)
        } else if (isChaptersDrawerOpen) {
            isChaptersDrawerOpen = false
        } else {
            guardNavigation { onNavigateBack() }
        }
    }

    // When the keyboard is open, hide the bottom bar so the editor has full viewport space.
    val isImeVisible = WindowInsets.isImeVisible || WindowInsets.ime.getBottom(LocalDensity.current) > 0

    Box(modifier = Modifier.fillMaxSize()) {
        Scaffold(
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            topBar = {
                Column {
                    if (isReadOnly) {
                        OfflineNoticeBanner()
                    }
                    TopAppBar(
                        title = {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { isPathExpanded = !isPathExpanded }
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = listOfNotNull(
                                            rootName.ifBlank { "Root" },
                                            workspaceName.takeIf { it.isNotBlank() },
                                            notebookTitle
                                        ).joinToString(" / "),
                                        fontSize = 10.sp,
                                        fontFamily = FontFamily.Monospace,
                                        color = TextMuted,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    val subtitleText = if (subpageStack.isNotEmpty()) {
                                        activePage?.title ?: "Subpage"
                                    } else {
                                        activePage?.let { page ->
                                            if (normalizedVolumes.size > 1) {
                                                "${activeVolumeMeta.title} · $activeVolumeDisplayNum. ${page.title}"
                                            } else {
                                                "${activePageIndex + 1}. ${page.title}"
                                            }
                                        } ?: notebookTitle
                                    }
                                    Text(
                                        text = subtitleText,
                                        style = MaterialTheme.typography.titleSmall,
                                        color = if (subpageStack.isNotEmpty()) Color(0xFF60A5FA) else IndigoGlow,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Icon(
                                    imageVector = if (isPathExpanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                                    contentDescription = "Expand location path",
                                    tint = if (isPathExpanded) IndigoGlow else TextMuted,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        },
                        navigationIcon = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                IconButton(onClick = {
                                    if (subpageStack.isNotEmpty()) {
                                        subpageStack = subpageStack.dropLast(1)
                                    } else {
                                        guardNavigation { onNavigateBack() }
                                    }
                                }) {
                                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = TextPrimary)
                                }
                                if (subpageStack.isEmpty()) {
                                    IconButton(onClick = { isChaptersDrawerOpen = true }) {
                                        Icon(Icons.AutoMirrored.Filled.MenuBook, contentDescription = "Chapters Menu", tint = IndigoGlow)
                                    }
                                }
                            }
                        },
                    actions = {
                        IconButton(onClick = { isAttachmentsSheetOpen = true }) {
                            Icon(Icons.Default.Attachment, contentDescription = "Attachments", tint = EmeraldSync)
                        }
                        IconButton(onClick = { isQuestionsSheetOpen = true }) {
                            Icon(Icons.AutoMirrored.Filled.HelpOutline, contentDescription = "Questions", tint = AmberGlow)
                        }
                        IconButton(onClick = { isCommentsSheetOpen = true }) {
                            Icon(Icons.Default.ChatBubbleOutline, contentDescription = "Discussion", tint = IndigoGlow)
                        }
                        if (!isReadOnly) {
                            IconButton(onClick = { guardNavigation { onOpenConfigureBook() } }) {
                                Icon(Icons.Default.Tune, contentDescription = "Configure Book", tint = IndigoGlow)
                            }
                        }
                        if (hasAttachment) {
                            IconButton(onClick = {
                                applyViewportMode(when (viewportMode) {
                                    ViewportMode.SPLIT -> ViewportMode.ATTACHMENT_FULL
                                    ViewportMode.ATTACHMENT_FULL -> ViewportMode.EDITOR_FULL
                                    ViewportMode.EDITOR_FULL -> ViewportMode.SPLIT
                                })
                            }) {
                                val icon = when (viewportMode) {
                                    ViewportMode.SPLIT -> Icons.Default.ViewAgenda
                                    ViewportMode.ATTACHMENT_FULL -> Icons.Default.Fullscreen
                                    ViewportMode.EDITOR_FULL -> Icons.Default.EditNote
                                }
                                Icon(icon, contentDescription = "Viewport Mode", tint = TextPrimary)
                            }
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = CosmicSlate)
                    )
                    AnimatedVisibility(visible = isPathExpanded) {
                        Surface(
                            color = Color(0xFF050811),
                            border = BorderStroke(1.dp, BorderSlate.copy(alpha = 0.7f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                                    verticalArrangement = Arrangement.spacedBy(5.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    fullBreadcrumbParts.forEachIndexed { idx, (kind, label) ->
                                        val isLast = idx == fullBreadcrumbParts.lastIndex
                                        Surface(
                                            shape = RoundedCornerShape(6.dp),
                                            color = if (isLast) IndigoAccent.copy(alpha = 0.2f) else CosmicSlate,
                                            border = BorderStroke(1.dp, if (isLast) IndigoGlow.copy(alpha = 0.5f) else BorderSlate)
                                        ) {
                                            Text(
                                                text = "$kind: $label",
                                                color = if (isLast) TextPrimary else TextSecondary,
                                                fontSize = 10.sp,
                                                fontFamily = FontFamily.Monospace,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                                            )
                                        }
                                    }
                                }
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    if (activeItemShortId.isNotBlank()) {
                                        Surface(
                                            onClick = {
                                                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                                clipboard.setPrimaryClip(ClipData.newPlainText("Kepler ID", "@$activeItemShortId"))
                                                Toast.makeText(context, "Copied @$activeItemShortId", Toast.LENGTH_SHORT).show()
                                            },
                                            shape = RoundedCornerShape(6.dp),
                                            color = SurfaceSlate,
                                            border = BorderStroke(1.dp, BorderSlate)
                                        ) {
                                            Text(
                                                text = "@$activeItemShortId",
                                                color = IndigoGlow,
                                                fontSize = 10.sp,
                                                fontFamily = FontFamily.Monospace,
                                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                                            )
                                        }
                                    }
                                    Surface(
                                        onClick = {
                                            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                            clipboard.setPrimaryClip(ClipData.newPlainText("Kepler Path", fullBreadcrumbText))
                                            Toast.makeText(context, "Path copied", Toast.LENGTH_SHORT).show()
                                        },
                                        shape = RoundedCornerShape(6.dp),
                                        color = SurfaceSlate,
                                        border = BorderStroke(1.dp, BorderSlate)
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                                        ) {
                                            Icon(Icons.Default.ContentCopy, contentDescription = null, tint = TextSecondary, modifier = Modifier.size(11.dp))
                                            Text("Copy Path", color = TextSecondary, fontSize = 10.sp)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            },
            bottomBar = {
                if (!isImeVisible) {
                    Surface(
                        color = CosmicSlate,
                        border = BorderStroke(1.dp, BorderSlate),
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            NavigationBar(
                                containerColor = CosmicSlate,
                                tonalElevation = 0.dp,
                                modifier = Modifier.height(58.dp)
                            ) {
                                // LEFT — Chapters sidebar
                                NavigationBarItem(
                                    selected = isChaptersDrawerOpen,
                                    onClick = { isChaptersDrawerOpen = true },
                                    icon = {
                                        Icon(
                                            Icons.AutoMirrored.Filled.MenuBook,
                                            contentDescription = "Chapters",
                                            tint = IndigoAccent,
                                            modifier = Modifier.size(22.dp)
                                        )
                                    },
                                    label = {
                                        Text(
                                            "Chapters",
                                            color = IndigoAccent,
                                            fontSize = 10.sp
                                        )
                                    },
                                    colors = NavigationBarItemDefaults.colors(
                                        indicatorColor = IndigoAccent.copy(alpha = 0.15f)
                                    )
                                )
                                // CENTER — Tags screen
                                NavigationBarItem(
                                    selected = isTagsScreenOpen,
                                    enabled = activeItemId.isNotBlank(),
                                    onClick = { isTagsScreenOpen = !isTagsScreenOpen },
                                    icon = {
                                        BadgedBox(
                                            badge = {
                                                if (activeItemTags.isNotEmpty()) {
                                                    Badge(containerColor = IndigoAccent) {
                                                        Text(
                                                            "${activeItemTags.size}",
                                                            color = Color.White,
                                                            fontSize = 9.sp,
                                                            fontWeight = FontWeight.Bold
                                                        )
                                                    }
                                                }
                                            }
                                        ) {
                                            Icon(
                                                Icons.Default.Label,
                                                contentDescription = "Tags",
                                                tint = if (isTagsScreenOpen) IndigoGlow else EmeraldSync,
                                                modifier = Modifier.size(22.dp)
                                            )
                                        }
                                    },
                                    label = {
                                        Text(
                                            "Tags",
                                            color = if (isTagsScreenOpen) IndigoGlow else EmeraldSync,
                                            fontSize = 10.sp
                                        )
                                    },
                                    colors = NavigationBarItemDefaults.colors(
                                        indicatorColor = IndigoAccent.copy(alpha = 0.2f)
                                    )
                                )
                                // RIGHT — Tabs
                                NavigationBarItem(
                                    selected = false,
                                    onClick = { guardNavigation { onOpenTabsScreen() } },
                                    icon = {
                                        Icon(
                                            Icons.Default.Layers,
                                            contentDescription = "Tabs",
                                            tint = ElectricViolet,
                                            modifier = Modifier.size(22.dp)
                                        )
                                    },
                                    label = {
                                        Text(
                                            "Tabs",
                                            color = ElectricViolet,
                                            fontSize = 10.sp
                                        )
                                    },
                                    colors = NavigationBarItemDefaults.colors(
                                        indicatorColor = ElectricViolet.copy(alpha = 0.15f)
                                    )
                                )
                            }
                        }
                    }
                }
            },
        ) { innerPadding ->
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .background(SpaceBlack)
            ) {
                val totalHeight = maxHeight
                val density = LocalDensity.current

                if (isTagsScreenOpen && activePage != null) {
                    TagsScreen(
                        bookId = resolvedBookId,
                        itemId = activeItemId,
                        shortId = activeItemShortId,
                        itemKind = activeItemKind,
                        itemTitle = activePage.title,
                        breadcrumbPath = fullBreadcrumbText,
                        tags = activeItemTags,
                        onSaveTag = onSaveItemTag,
                        onDeleteTag = onDeleteItemTag,
                        onBack = { isTagsScreenOpen = false },
                        modifier = Modifier.fillMaxSize()
                    )
                } else if (!hasAttachment) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(SpaceBlack)
                    ) {
                        if (activePage == null) {
                            // The notebook has no chapters yet. Show an empty
                            // state instead of a skeleton that would never end.
                            Box(
                                modifier = Modifier.fillMaxSize(),
                                contentAlignment = Alignment.Center
                            ) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Icon(
                                        Icons.AutoMirrored.Filled.MenuBook,
                                        contentDescription = null,
                                        tint = TextMuted,
                                        modifier = Modifier.size(40.dp)
                                    )
                                    Spacer(modifier = Modifier.height(10.dp))
                                    Text(
                                        "This notebook has no chapters yet",
                                        color = TextSecondary,
                                        fontSize = 14.sp
                                    )
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Text(
                                        "Add one from the chapters menu",
                                        color = TextMuted,
                                        fontSize = 12.sp
                                    )
                                }
                            }
                        } else {
                            Column(modifier = Modifier.fillMaxSize()) {
                                activePage?.let { page ->
                                    key(page.id) {
                                        ComposeLexicalEditor(
                                            initialMarkdown = page.notes,
                                            onContentChanged = { currentNotes = it },
                                            onHasUnsavedChangesChanged = { unsavedGuard.setDirty(it) },
                                            onSave = { updatedNotes ->
                                                onSaveNotes(page.id, updatedNotes)
                                            },
                                            onTimestampClicked = { seconds ->
                                                Toast.makeText(context, "Timestamp: ${seconds}s", Toast.LENGTH_SHORT).show()
                                            },
                                            onLinkClicked = { url ->
                                                if (url.startsWith("kepler-page://")) {
                                                    val subId = url.removePrefix("kepler-page://").trim()
                                                    openSubpage(subId)
                                                }
                                            },
                                            onCreateSubpage = onCreateSubpage,
                                            readOnly = isReadOnly,
                                            nodeId = activeItemShortId,
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                }
                            }
                        }
                    }
                } else {
                    Column(modifier = Modifier.fillMaxSize()) {
                        if (viewportMode != ViewportMode.EDITOR_FULL) {
                            val simHeight = if (viewportMode == ViewportMode.ATTACHMENT_FULL) totalHeight else totalHeight * splitRatio
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(simHeight)
                                    .background(Color.Black)
                            ) {
                                val canvas = attachedCanvas
                                if (isDraggingSplitter || !isAttachmentReady || canvas == null) {
                                    SimulationSkeleton(label = "Rendering ${canvas?.title ?: "attachment"}...")
                                } else if (canvas.kind == "youtube") {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .background(SpaceBlack),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            "Video attachments are disabled in the offline edition.\nUse an HTML simulation or whiteboard instead.",
                                            color = TextMuted,
                                            fontSize = 12.sp,
                                            textAlign = androidx.compose.ui.text.style.TextAlign.Center
                                        )
                                    }
                                } else if (canvas.kind == "draw" || canvas.kind == "excalidraw" || canvas.kind == "canvas" || canvas.kind == "whiteboard") {
                                    DrawingCanvasView(
                                        rawJson = canvas.payloadJson,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                } else {
                                    AndroidView(
                                        factory = { ctx ->
                                            WebView(ctx).apply {
                                                layoutParams = ViewGroup.LayoutParams(
                                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                                    ViewGroup.LayoutParams.MATCH_PARENT
                                                )
                                                @SuppressLint("SetJavaScriptEnabled")
                                                settings.apply {
                                                    javaScriptEnabled = true
                                                    domStorageEnabled = true
                                                    allowFileAccess = true
                                                    allowContentAccess = true
                                                    databaseEnabled = true
                                                    mediaPlaybackRequiresUserGesture = false
                                                    loadWithOverviewMode = true
                                                    useWideViewPort = true
                                                }
                                                webChromeClient = WebChromeClient()
                                                webViewClient = WebViewClient()
                                                tag = canvas.payloadJson
                                                loadDataWithBaseURL("https://localhost/", canvas.payloadJson, "text/html", "UTF-8", null)
                                                simWebView = this
                                            }
                                        },
                                        update = { wv ->
                                            // Only reload when the payload actually
                                            // changed; recomposition would otherwise
                                            // restart the simulation on every frame.
                                            if (wv.tag != canvas.payloadJson) {
                                                wv.tag = canvas.payloadJson
                                                wv.loadDataWithBaseURL("https://localhost/", canvas.payloadJson, "text/html", "UTF-8", null)
                                            }
                                        },
                                        modifier = Modifier.fillMaxSize()
                                    )
                                }

                                Row(
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(10.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    if (attachedCanvas?.kind == "html" && !isReadOnly) {
                                        Surface(
                                            shape = CircleShape,
                                            color = Color.Black.copy(alpha = 0.75f),
                                            border = BorderStroke(1.dp, BorderSlate),
                                            shadowElevation = 6.dp
                                        ) {
                                            IconButton(
                                                onClick = { showHtmlCodeEditor = true },
                                                modifier = Modifier.size(34.dp)
                                            ) {
                                                Icon(Icons.Default.Edit, contentDescription = "Edit HTML", tint = IndigoGlow, modifier = Modifier.size(16.dp))
                                            }
                                        }
                                    }

                                    if (!isReadOnly) {
                                        Surface(
                                            shape = CircleShape,
                                            color = Color.Black.copy(alpha = 0.75f),
                                            border = BorderStroke(1.dp, BorderSlate),
                                            shadowElevation = 6.dp
                                        ) {
                                            IconButton(
                                                onClick = { showDeleteCanvasConfirm = true },
                                                modifier = Modifier.size(34.dp)
                                            ) {
                                                Icon(Icons.Default.Delete, contentDescription = "Delete Attachment", tint = RoseRuby, modifier = Modifier.size(16.dp))
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        if (viewportMode == ViewportMode.SPLIT) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(20.dp)
                                    .background(if (isDraggingSplitter) IndigoAccent.copy(alpha = 0.35f) else CosmicSlate)
                                    .pointerInput(Unit) {
                                        detectDragGestures(
                                            onDragStart = { isDraggingSplitter = true },
                                            onDragEnd = { isDraggingSplitter = false },
                                            onDragCancel = { isDraggingSplitter = false },
                                            onDrag = { change, dragAmount ->
                                                change.consume()
                                                val delta = dragAmount.y / with(density) { totalHeight.toPx() }
                                                splitRatio = (splitRatio + delta).coerceIn(0.15f, 0.85f)
                                            }
                                        )
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Box(
                                    modifier = Modifier
                                        .width(48.dp)
                                        .height(4.dp)
                                        .background(
                                            if (isDraggingSplitter) IndigoAccent else BorderSlate,
                                            RoundedCornerShape(2.dp)
                                        )
                                )
                            }
                        }

                        if (viewportMode != ViewportMode.ATTACHMENT_FULL) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .weight(1f)
                                    .background(SpaceBlack)
                            ) {
                                if (activePage == null) {
                                    // No chapters yet - an empty state, not an
                                    // endless skeleton.
                                    Box(
                                        modifier = Modifier.fillMaxSize(),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                            Icon(
                                                Icons.AutoMirrored.Filled.MenuBook,
                                                contentDescription = null,
                                                tint = TextMuted,
                                                modifier = Modifier.size(40.dp)
                                            )
                                            Spacer(modifier = Modifier.height(10.dp))
                                            Text(
                                                "This notebook has no chapters yet",
                                                color = TextSecondary,
                                                fontSize = 14.sp
                                            )
                                        }
                                    }
                                } else {
                                    activePage?.let { page ->
                                        key(page.id) {
                                        ComposeLexicalEditor(
                                            initialMarkdown = page.notes,
                                            onContentChanged = { currentNotes = it },
                                            onHasUnsavedChangesChanged = { unsavedGuard.setDirty(it) },
                                            onSave = { updatedNotes ->
                                                onSaveNotes(page.id, updatedNotes)
                                            },
                                            onTimestampClicked = { seconds ->
                                                Toast.makeText(context, "Seeking to ${seconds}s", Toast.LENGTH_SHORT).show()
                                                simWebView?.evaluateJavascript(
                                                    "if (window.seekTo) { window.seekTo($seconds); }",
                                                    null
                                                )
                                            },
                                            onLinkClicked = { url ->
                                                if (url.startsWith("kepler-page://")) {
                                                    val subId = url.removePrefix("kepler-page://").trim()
                                                    openSubpage(subId)
                                                }
                                            },
                                            onCreateSubpage = onCreateSubpage,
                                            readOnly = isReadOnly,
                                            nodeId = activeItemShortId
                                        )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                if (isAttachmentsSheetOpen) {
                    val selectedIdx = canvases.indexOf(attachedCanvas).coerceAtLeast(0)
                    AttachmentsBottomSheet(
                        canvases = canvases,
                        selectedIndex = if (canvases.isEmpty()) 0 else selectedIdx,
                        onSelectCanvas = { idx ->
                            val c = canvases.getOrNull(idx)
                            if (c != null) {
                                onAssignCanvasToPage(c.id)
                                isAttachmentsSheetOpen = false
                            }
                        },
                        onAddAttachment = { title, kind, payload ->
                            onAttachCanvas(title, kind, payload)
                        },
                        onDeleteAttachment = onDeleteCanvas,
                        onDismiss = { isAttachmentsSheetOpen = false }
                    )
                }

                if (isQuestionsSheetOpen) {
                    QuestionsBottomSheet(
                        questions = questions,
                        onDismiss = { isQuestionsSheetOpen = false },
                        onCreateQuestion = onCreateQuestion,
                        onDeleteQuestion = onDeleteQuestion,
                        onOpenQuestionEditor = { q ->
                            isQuestionsSheetOpen = false
                            onOpenQuestionEditor(q)
                        }
                    )
                }

                if (isCommentsSheetOpen) {
                    CommentsBottomSheet(
                        chapterTitle = activePage?.title ?: "Chapter",
                        onDismiss = { isCommentsSheetOpen = false }
                    )
                }

                if (showHtmlCodeEditor && attachedCanvas != null) {
                    HtmlCodeEditorScreen(
                        title = attachedCanvas?.title ?: "HTML",
                        initialCode = attachedCanvas?.payloadJson?.ifBlank {
                            "<!DOCTYPE html>\n<html>\n<head>\n  <style>body { background: #020617; color: #818cf8; }</style>\n</head>\n<body>\n  <h1>Simulation</h1>\n</body>\n</html>"
                        } ?: "",
                        onSaveAndRun = { newCode ->
                            attachedCanvas?.let { onUpdateCanvasPayload(it.id, newCode) }
                            simWebView?.loadDataWithBaseURL("https://localhost/", newCode, "text/html", "UTF-8", null)
                            showHtmlCodeEditor = false
                        },
                        onDismiss = { showHtmlCodeEditor = false }
                    )
                }

                if (showDeleteCanvasConfirm && attachedCanvas != null) {
                    ConfirmDeleteDialog(
                        title = "Delete Companion Visual",
                        message = "Are you sure you want to delete \u201C${attachedCanvas.title}\u201D?",
                        onConfirm = {
                            onDeleteCanvas(attachedCanvas.id)
                            showDeleteCanvasConfirm = false
                        },
                        onDismiss = { showDeleteCanvasConfirm = false }
                    )
                }
            }
        }

        // Dimmed backdrop behind the chapters drawer
        AnimatedVisibility(
            visible = isChaptersDrawerOpen,
            enter = fadeIn(),
            exit = fadeOut()
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.5f))
            )
        }

        // Left chapters panel + clickable right-side open area (no swipe gestures)
        AnimatedVisibility(
            visible = isChaptersDrawerOpen,
            enter = slideInHorizontally(initialOffsetX = { -it }),
            exit = slideOutHorizontally(targetOffsetX = { -it })
        ) {
            Row(modifier = Modifier.fillMaxSize()) {
                ChapterDrawerContent(
                    pages = chapters,
                    canvases = canvases,
                    activePageIndex = activePageIndex,
                    volumes = normalizedVolumes,
                    activeVolume = drawerVolume,
                    onSelectVolume = { drawerVolume = it },
                    onCreateVolume = { title ->
                        onCreateVolume(title) { createdNum ->
                            drawerVolume = createdNum
                        }
                    },
                    onRenameVolume = onRenameVolume,
                    onDeleteVolume = onDeleteVolume,
                    onMovePageToVolume = onMovePageToVolume,
                    onSelectPage = { idx ->
                        guardNavigation {
                            subpageStack = emptyList()
                            isTagsScreenOpen = false
                            isChaptersDrawerOpen = false
                            onSelectPage(idx)
                        }
                    },
                    onCreatePage = onCreatePage,
                    onDeletePage = onDeletePage,
                    onReorderPages = onReorderPages,
                    onCloseDrawer = { isChaptersDrawerOpen = false }
                )
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = { isChaptersDrawerOpen = false }
                        )
                )
            }
        }
    }

    if (unsavedGuard.isDialogVisible) {
        UnsavedChangesDialog(
            title = "Unsaved Changes",
            message = "You have unsaved changes in \"${activePage?.title ?: "this chapter"}\". Do you want to save them before leaving?",
            onSaveAndContinue = {
                val pageId = activePage?.id
                if (pageId == null) {
                    unsavedGuard.completeAfterSave()
                } else {
                    coroutineScope.launch {
                        val saved = onSaveNotes(pageId, currentNotes)
                        if (saved) {
                            unsavedGuard.completeAfterSave()
                        } else {
                            Toast.makeText(
                                context,
                                "Save failed, remaining in chapter",
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    }
                }
            },
            onDiscardAndContinue = { unsavedGuard.discardAndContinue() },
            onCancel = { unsavedGuard.cancel() }
        )
    }
}
