package com.esper.android.data.vault

import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.widget.Toast
import androidx.documentfile.provider.DocumentFile
import com.esper.android.data.export.ImportedBook
import com.esper.android.data.local.ActivityLogStore
import com.esper.android.data.local.EsperDatabase
import com.esper.android.data.local.PageTagStore
import com.esper.android.data.model.BookVolume
import com.esper.android.data.model.CanvasEntity
import com.esper.android.data.model.NotebookEntity
import com.esper.android.data.model.PageEntity
import com.esper.android.data.model.PageTag
import com.esper.android.data.model.PageTagHelper
import com.esper.android.data.model.QuestionEntity
import com.esper.android.data.model.RootSearchEntry
import com.esper.android.data.model.VolumeHelper
import com.esper.android.data.model.WorkspaceEntity
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.Locale
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Helpers for resolving human-readable filesystem paths and opening folders in file explorers.
 */
object WorkspacePathHelper {

    fun getDisplayPath(treeUriString: String?): String {
        if (treeUriString.isNullOrBlank()) return ""
        val uri = try { Uri.parse(treeUriString) } catch (_: Exception) { return treeUriString }
        return getDisplayPath(uri)
    }

    fun getDisplayPath(uri: Uri): String {
        if (uri.scheme == "file") {
            return uri.path ?: uri.toString()
        }
        val docId = try {
            if (DocumentsContract.isTreeUri(uri)) {
                DocumentsContract.getTreeDocumentId(uri)
            } else {
                DocumentsContract.getDocumentId(uri)
            }
        } catch (_: Exception) {
            uri.lastPathSegment ?: uri.toString()
        }

        return when {
            docId.startsWith("primary:", ignoreCase = true) -> {
                val sub = docId.substringAfter("primary:").trimStart('/')
                "/storage/emulated/0" + (if (sub.isNotEmpty()) "/$sub" else "")
            }
            docId.startsWith("raw:", ignoreCase = true) -> {
                docId.substringAfter("raw:")
            }
            docId.contains(":") -> {
                val parts = docId.split(":", limit = 2)
                val volume = parts[0]
                val sub = parts.getOrNull(1)?.trimStart('/') ?: ""
                "/storage/$volume" + (if (sub.isNotEmpty()) "/$sub" else "")
            }
            else -> docId.ifEmpty { uri.path ?: uri.toString() }
        }
    }

    fun openFolderInFileManager(context: Context, treeUriString: String?) {
        if (treeUriString.isNullOrBlank()) {
            Toast.makeText(context, "No folder selected", Toast.LENGTH_SHORT).show()
            return
        }
        val treeUri = try { Uri.parse(treeUriString) } catch (_: Exception) {
            Toast.makeText(context, "Invalid folder URI", Toast.LENGTH_SHORT).show()
            return
        }

        var launched = false
        // 1. Try DocumentsContract folder URI with Document.MIME_TYPE_DIR
        try {
            val docId = DocumentsContract.getTreeDocumentId(treeUri)
            val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(docUri, DocumentsContract.Document.MIME_TYPE_DIR)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            launched = true
        } catch (_: Exception) {}

        if (!launched) {
            // 2. Try generic folder view intent
            try {
                val intent = Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(treeUri, "resource/folder")
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(intent)
                launched = true
            } catch (_: Exception) {}
        }

        if (!launched) {
            // 3. Fallback: ACTION_VIEW on treeUri
            try {
                val intent = Intent(Intent.ACTION_VIEW, treeUri).apply {
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(intent)
                launched = true
            } catch (_: Exception) {}
        }

        if (!launched) {
            Toast.makeText(context, "No file manager app found to open this folder directly", Toast.LENGTH_LONG).show()
        }
    }

    fun copyPathToClipboard(context: Context, path: String) {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val clip = ClipData.newPlainText("Workspace Path", path)
        clipboard.setPrimaryClip(clip)
        Toast.makeText(context, "Path copied to clipboard", Toast.LENGTH_SHORT).show()
    }
}

/**
 * VaultManager owns Kepler workspace filesystem operations conforming to Kepler Data & Storage Spec.
 * Pure folder-backed with NO default workspace created automatically.
 */
class VaultManager(
    private val context: Context,
    private val db: EsperDatabase,
    private val gson: Gson = Gson(),
    private val activityLogs: ActivityLogStore? = null,
    private val pageTags: PageTagStore? = null
) {
    private val prefs = context.getSharedPreferences("kepler_workspace_prefs", Context.MODE_PRIVATE)
    private val mutex = Mutex()

    private suspend fun workspaceNameForId(workspaceId: String?): String {
        if (!workspaceId.isNullOrBlank()) {
            db.dao().getWorkspaceById(workspaceId)?.name?.takeIf { it.isNotBlank() }?.let { return it }
        }
        return getActiveWorkspaceLocked()?.name?.takeIf { it.isNotBlank() } ?: "Workspace"
    }

    private suspend fun bookPathPrefix(notebookId: String): String {
        val nb = db.dao().getNotebookById(notebookId)
        val wsName = workspaceNameForId(nb?.workspaceId)
        val bookTitle = nb?.title?.takeIf { it.isNotBlank() }
            ?: findBook(notebookId)?.name
            ?: notebookId
        return "$wsName/$bookTitle"
    }

    fun logActivity(action: String, targetPath: String) {
        activityLogs?.log(action, targetPath)
    }

    fun getDatabaseSizeBytes(coverImages: Collection<String?>? = null): Long =
        com.esper.android.data.local.KeplerSQLiteBridge.getDatabaseSizeBytes(
            context = context,
            coverImages = coverImages
        )

    suspend fun exportSQLiteSnapshot(destFile: File): Int = withContext(Dispatchers.IO) {
        mutex.withLock {
            // Avoid re-scanning every workspace over slow Android SAF when they
            // are already indexed in the local Room database. Only scan
            // workspaces that have not been indexed yet.
            syncUnindexedWorkspacesLocked()
            val rootName = getRootName().ifBlank { "Kepler-Main" }
            val activeWsId = getActiveWorkspaceLocked()?.id.orEmpty()
            com.esper.android.data.local.KeplerSQLiteBridge.exportToSQLiteFile(
                esperDb = db,
                logStore = activityLogs,
                rootName = rootName,
                activeWorkspaceId = activeWsId,
                destFile = destFile,
                pageTagStore = pageTags
            )
        }
    }

    suspend fun importSQLiteSnapshot(srcFile: File): com.esper.android.data.local.KeplerSQLiteBridge.ImportResult =
        withContext(Dispatchers.IO) {
            mutex.withLock {
                val result = com.esper.android.data.local.KeplerSQLiteBridge.importFromSQLiteFile(
                    srcFile = srcFile,
                    esperDb = db,
                    logStore = activityLogs,
                    pageTagStore = pageTags
                )
                if (result.activeWorkspaceId.isNotBlank()) {
                    prefs.edit().putString(KEY_ACTIVE_WORKSPACE_ID, result.activeWorkspaceId).apply()
                }
                result
            }
        }

    suspend fun exportDatabaseToDownloads(): String = withContext(Dispatchers.IO) {
        val stamp = System.currentTimeMillis() / 1000
        val fileName = "kepler-backup-$stamp.zip"
        val tmpDb = File(context.cacheDir, "kepler-backup-$stamp.db")
        val tmpZip = File(context.cacheDir, "kepler-backup-$stamp.zip")
        try {
            exportSQLiteSnapshot(tmpDb)
            com.esper.android.data.local.KeplerSQLiteBridge.createBackupZip(tmpDb, tmpZip)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                    put(MediaStore.Downloads.MIME_TYPE, "application/zip")
                    put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                }
                val resolver = context.contentResolver
                val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                    ?: throw java.io.IOException("Failed to create Downloads entry")
                resolver.openOutputStream(uri)?.use { out ->
                    tmpZip.inputStream().use { input -> input.copyTo(out) }
                } ?: throw java.io.IOException("Failed to open output stream for backup")
                "Downloads/$fileName"
            } else {
                val downloadsDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                downloadsDir.mkdirs()
                val outFile = File(downloadsDir, fileName)
                tmpZip.copyTo(outFile, overwrite = true)
                outFile.absolutePath
            }
        } finally {
            tmpDb.delete()
            tmpZip.delete()
        }
    }

    suspend fun importBackupFile(srcFile: File): com.esper.android.data.local.KeplerSQLiteBridge.ImportResult =
        withContext(Dispatchers.IO) {
            mutex.withLock {
                val workDir = File(context.cacheDir, "kepler-import-${System.nanoTime()}").apply { mkdirs() }
                try {
                    val isZip = try {
                        srcFile.length() >= 2 && srcFile.inputStream().use { input ->
                            val b = ByteArray(2)
                            input.read(b) == 2 && b[0] == 'P'.code.toByte() && b[1] == 'K'.code.toByte()
                        }
                    } catch (_: Exception) { false }
                    val dbFile = if (isZip) {
                        com.esper.android.data.local.KeplerSQLiteBridge.extractBackupZip(srcFile, workDir)
                    } else {
                        srcFile
                    }
                    val result = com.esper.android.data.local.KeplerSQLiteBridge.importFromSQLiteFile(
                        srcFile = dbFile,
                        esperDb = db,
                        logStore = activityLogs,
                        pageTagStore = pageTags
                    )
                    if (result.activeWorkspaceId.isNotBlank()) {
                        prefs.edit().putString(KEY_ACTIVE_WORKSPACE_ID, result.activeWorkspaceId).apply()
                    }
                    result
                } finally {
                    workDir.deleteRecursively()
                }
            }
        }

    companion object {
        const val KEY_ACTIVE_WORKSPACE_ID = "active_workspace_id"
        const val KEY_ROOT_URI = "root_tree_uri"
        const val KEY_CUSTOM_ROOT_NAME = "custom_root_name"
        const val BOOK_META_FILE = "book.json"
        const val QUESTIONS_FILE = "questions.json"
        const val VISUALS_DIR = "visuals"
        const val CHAPTERS_DIR = "chapters"
        const val SUBPAGES_DIR = "subpages"

        // Gallery protection + extensionless cover standard (matches desktop format)
        const val NO_MEDIA_FILE = ".nomedia"
        const val BOOK_COVER_FILE = "book.cover"
        val LEGACY_COVER_FILES = listOf("cover.png", "cover.jpg", "cover.jpeg", "cover.webp", "cover.gif")
    }

    data class OrphanScanResult(
        val bookId: String,
        val bookTitle: String,
        val orphanPageIds: List<String>
    )

    data class RootBookEntry(
        val id: String,
        val title: String,
        val description: String,
        val tags: List<String>,
        val workspaceId: String,
        val workspaceName: String,
        val chapterCount: Int
    )

    private data class Node(
        val name: String,
        val file: File? = null,
        val doc: DocumentFile? = null,
        val isDirectory: Boolean = false
    )

    /**
     * Normalizes a workspace folder URI into a stable identity key so that the
     * same folder picked twice (even via a slightly different SAF URI) maps to
     * a single workspace. Falls back to the resolved display path.
     */
    private fun treeKey(treeUriString: String?): String? {
        if (treeUriString.isNullOrBlank()) return null
        val uri = try { Uri.parse(treeUriString) } catch (_: Exception) { return null }
        val key = try {
            if (DocumentsContract.isTreeUri(uri)) {
                DocumentsContract.getTreeDocumentId(uri)
            } else {
                null
            }
        } catch (_: Exception) {
            null
        }
        return (key ?: WorkspacePathHelper.getDisplayPath(uri)).lowercase(Locale.ROOT)
    }

    /**
     * Merges duplicate workspaces that point to the same folder, keeping the
     * most recently accessed entry and deleting the rest.
     */
    private suspend fun dedupeWorkspacesLocked() {
        val all = db.dao().getAllWorkspaces().filter { !it.treeUriString.isNullOrBlank() }
        val keptByKey = mutableMapOf<String, String>()
        val keptIdForDeleted = mutableMapOf<String, String>()
        val deleteIds = mutableListOf<String>()

        for (ws in all.sortedByDescending { it.lastAccessedAt }) {
            val key = treeKey(ws.treeUriString) ?: continue
            val kept = keptByKey[key]
            if (kept == null) {
                keptByKey[key] = ws.id
            } else {
                deleteIds.add(ws.id)
                keptIdForDeleted[ws.id] = kept
            }
        }

        if (deleteIds.isNotEmpty()) {
            deleteIds.forEach { db.dao().deleteWorkspaceCascade(it) }
            val activeId = prefs.getString(KEY_ACTIVE_WORKSPACE_ID, null)
            if (activeId != null && activeId in deleteIds) {
                prefs.edit().putString(KEY_ACTIVE_WORKSPACE_ID, keptIdForDeleted[activeId]).apply()
            }
        }
    }

    /**
     * Returns true when the workspace folder behind [ws] still exists on disk.
     * Uses direct filesystem access when the resolved path is reachable,
     * otherwise falls back to the SAF DocumentFile API.
     */
    private fun workspaceExistsOnDisk(ws: WorkspaceEntity): Boolean {
        val uriStr = ws.treeUriString
        if (uriStr.isNullOrBlank()) return false

        val displayPath = WorkspacePathHelper.getDisplayPath(uriStr)
        if (displayPath.isNotBlank() && (displayPath.startsWith("/") || displayPath.startsWith("file:"))) {
            try {
                val cleanPath = displayPath.removePrefix("file://")
                val f = File(cleanPath)
                // A directory that exists but cannot be listed (scoped storage)
                // must not be treated as accessible direct storage; fall back
                // to the SAF DocumentFile API instead.
                if (f.exists() && f.isDirectory && f.canRead() && f.listFiles() != null) {
                    return true
                }
                // Only trust a negative direct-filesystem result for local
                // providers; other SAF providers (e.g. cloud drives) can have
                // synthetic paths that do not exist on the local filesystem.
                val uri = Uri.parse(uriStr)
                val isLocalProvider = uri.scheme == "file" ||
                    uri.authority == "com.android.externalstorage.documents"
                val hasDirectAccess = isLocalProvider && (
                    uri.scheme == "file" ||
                        (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && Environment.isExternalStorageManager()) ||
                        (f.parentFile?.let { it.exists() && it.canRead() } == true)
                    )
                // If the path is genuinely missing, report it missing. If it
                // exists but is unreadable, let the SAF fallback decide.
                if (hasDirectAccess && !f.exists()) return false
            } catch (_: Exception) {}
        }

        return try {
            val uri = Uri.parse(uriStr)
            val doc = if (DocumentsContract.isTreeUri(uri)) {
                DocumentFile.fromTreeUri(context, uri)
            } else {
                DocumentFile.fromSingleUri(context, uri)
            }
            doc != null && doc.exists() && doc.isDirectory && doc.canRead()
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Deletes workspaces (and their notebooks) whose folders have been removed
     * from disk, and clears the active workspace pointer when needed. Crucially,
     * this never recreates the missing directory.
     */
    private suspend fun pruneMissingWorkspacesLocked() {
        val all = db.dao().getAllWorkspaces()
        val activeId = prefs.getString(KEY_ACTIVE_WORKSPACE_ID, null)
        for (ws in all) {
            // DB-only / SQLite-imported workspaces have no treeUriString;
            // never prune them during disk scans.
            if (ws.treeUriString.isNullOrBlank()) continue
            if (!workspaceExistsOnDisk(ws)) {
                db.dao().deleteWorkspaceCascade(ws.id)
                if (activeId == ws.id) {
                    prefs.edit().remove(KEY_ACTIVE_WORKSPACE_ID).apply()
                }
            }
        }
    }

    private suspend fun getActiveWorkspaceLocked(): WorkspaceEntity? {
        // Drop workspaces whose folders no longer exist on disk before picking
        // the active one, so deleted folders never come back into the UI.
        pruneMissingWorkspacesLocked()

        // Clean up legacy placeholder workspace without a folder uri
        db.dao().getWorkspaceById("default_local_workspace")?.let { legacy ->
            if (legacy.treeUriString == null) {
                db.dao().deleteWorkspaceCascade(legacy.id)
            }
        }

        // Merge any workspaces that reference the same folder
        dedupeWorkspacesLocked()

        val id = prefs.getString(KEY_ACTIVE_WORKSPACE_ID, null)
        var ws = if (!id.isNullOrBlank()) db.dao().getWorkspaceById(id) else null
        if (ws == null) {
            val all = db.dao().getAllWorkspaces()
            ws = all.firstOrNull()
            if (ws != null) {
                prefs.edit().putString(KEY_ACTIVE_WORKSPACE_ID, ws.id).apply()
            } else {
                prefs.edit().remove(KEY_ACTIVE_WORKSPACE_ID).apply()
            }
        }
        return ws
    }

    suspend fun getActiveWorkspace(): WorkspaceEntity? = withContext(Dispatchers.IO) {
        mutex.withLock { getActiveWorkspaceLocked() }
    }

    private suspend fun setActiveWorkspaceLocked(workspaceId: String?) {
        if (workspaceId == null) {
            prefs.edit().remove(KEY_ACTIVE_WORKSPACE_ID).apply()
        } else {
            prefs.edit().putString(KEY_ACTIVE_WORKSPACE_ID, workspaceId).apply()
            db.dao().getWorkspaceById(workspaceId)?.let {
                db.dao().upsertWorkspace(it.copy(lastAccessedAt = System.currentTimeMillis()))
            }
        }
    }

    suspend fun setActiveWorkspace(workspaceId: String?) = withContext(Dispatchers.IO) {
        mutex.withLock { setActiveWorkspaceLocked(workspaceId) }
    }

    suspend fun addWorkspace(name: String, treeUri: Uri): WorkspaceEntity = withContext(Dispatchers.IO) {
        mutex.withLock {
            val newKey = treeKey(treeUri.toString())

            // Reuse an existing workspace if this folder was already opened before
            if (newKey != null) {
                val existing = db.dao().getAllWorkspaces().firstOrNull { treeKey(it.treeUriString) == newKey }
                if (existing != null) {
                    val refreshed = existing.copy(
                        name = name.ifBlank { existing.name },
                        treeUriString = treeUri.toString(),
                        lastAccessedAt = System.currentTimeMillis()
                    )
                    db.dao().upsertWorkspace(refreshed)
                    setActiveWorkspaceLocked(refreshed.id)
                    return@withLock refreshed
                }
            }

            val newId = "ws-" + UUID.randomUUID().toString().take(8)
            val entity = WorkspaceEntity(
                id = newId,
                name = name.ifBlank { "Workspace" },
                treeUriString = treeUri.toString(),
                isDefault = false,
                lastAccessedAt = System.currentTimeMillis()
            )
            db.dao().upsertWorkspace(entity)
            setActiveWorkspaceLocked(newId)
            activityLogs?.log("ADD", entity.name)
            entity
        }
    }

    suspend fun removeWorkspace(workspaceId: String) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val wsName = db.dao().getWorkspaceById(workspaceId)?.name
            db.dao().deleteWorkspaceCascade(workspaceId)
            val active = prefs.getString(KEY_ACTIVE_WORKSPACE_ID, null)
            if (active == workspaceId) {
                val remaining = db.dao().getAllWorkspaces().filter { !it.treeUriString.isNullOrBlank() }
                setActiveWorkspaceLocked(remaining.firstOrNull()?.id)
            }
            if (!wsName.isNullOrBlank()) {
                activityLogs?.log("DELETE", wsName)
            }
        }
    }

    // ------------------------------------------------------- root directory

    fun getRootUriString(): String? = prefs.getString(KEY_ROOT_URI, null)

    fun getRootName(): String {
        val rootUriStr = getRootUriString() ?: return ""
        val custom = prefs.getString(KEY_CUSTOM_ROOT_NAME, null)?.trim()
        if (!custom.isNullOrEmpty()) return custom
        val display = WorkspacePathHelper.getDisplayPath(rootUriStr)
        if (display.isNotBlank()) return File(display).name
        return try {
            val uri = Uri.parse(rootUriStr)
            val doc = if (DocumentsContract.isTreeUri(uri)) DocumentFile.fromTreeUri(context, uri)
            else DocumentFile.fromSingleUri(context, uri)
            doc?.name ?: ""
        } catch (_: Exception) { "" }
    }

    fun getConfiguredRootName(): String {
        val custom = prefs.getString(KEY_CUSTOM_ROOT_NAME, null)?.trim()
        if (!custom.isNullOrEmpty()) return custom
        return getRootName()
    }

    fun setRootName(name: String) {
        val clean = name.trim()
        if (clean.isEmpty()) {
            prefs.edit().remove(KEY_CUSTOM_ROOT_NAME).apply()
        } else {
            prefs.edit().putString(KEY_CUSTOM_ROOT_NAME, clean).apply()
        }
    }

    fun getRootDisplayPath(): String {
        val uriStr = getRootUriString() ?: return ""
        return WorkspacePathHelper.getDisplayPath(uriStr)
    }

    private fun rootNodeLocked(): Node? {
        val uriStr = getRootUriString() ?: return null
        val display = WorkspacePathHelper.getDisplayPath(uriStr)
        if (display.isNotBlank() && (display.startsWith("/") || display.startsWith("file:"))) {
            try {
                val f = File(display.removePrefix("file://"))
                if (f.exists() && f.isDirectory && f.canRead() && f.listFiles() != null) {
                    return Node(f.name.ifBlank { "Root" }, file = f, isDirectory = true)
                }
            } catch (_: Exception) {}
        }
        return try {
            val uri = Uri.parse(uriStr)
            val doc = if (DocumentsContract.isTreeUri(uri)) DocumentFile.fromTreeUri(context, uri)
            else DocumentFile.fromSingleUri(context, uri)
            if (doc != null && doc.exists() && doc.isDirectory && doc.canRead()) {
                Node(doc.name ?: "Root", doc = doc, isDirectory = true)
            } else null
        } catch (_: Exception) { null }
    }

    private fun workspaceUriForChild(uriStr: String, child: Node): String {
        if (child.file != null) return Uri.fromFile(child.file).toString()
        val docUri = child.doc?.uri ?: return ""
        return try {
            val rootUri = Uri.parse(uriStr)
            if (DocumentsContract.isTreeUri(rootUri)) {
                val docId = DocumentsContract.getDocumentId(docUri)
                DocumentsContract.buildTreeDocumentUri(rootUri.authority, docId).toString()
            } else docUri.toString()
        } catch (_: Exception) { docUri.toString() }
    }

    /**
     * Enumerates all non-hidden direct subfolders of the configured root
     * directory; each one automatically becomes a workspace. Workspaces that
     * are no longer direct subfolders of the root are removed.
     */
    private suspend fun syncWorkspacesFromRootLocked() {
        val uriStr = getRootUriString() ?: return
        val root = rootNodeLocked() ?: return
        val children = listChildren(root)
            .filter { it.isDirectory && !it.name.startsWith(".") }
            .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name })

        val foundWorkspaces = mutableListOf<WorkspaceEntity>()
        for (child in children) {
            val wsUri = workspaceUriForChild(uriStr, child)
            if (wsUri.isBlank()) continue
            val key = treeKey(wsUri) ?: continue
            val existing = db.dao().getAllWorkspaces().firstOrNull { treeKey(it.treeUriString) == key }
            val id = existing?.id ?: ("ws-" + UUID.nameUUIDFromBytes(key.toByteArray(Charsets.UTF_8)).toString().take(8))
            val entity = WorkspaceEntity(
                id = id,
                name = child.name,
                treeUriString = wsUri,
                isDefault = existing?.isDefault ?: false,
                lastAccessedAt = existing?.lastAccessedAt ?: 0L
            )
            db.dao().upsertWorkspace(entity)
            foundWorkspaces.add(entity)
        }

        val keepKeys = foundWorkspaces.mapNotNull { treeKey(it.treeUriString) }.toSet()
        val all = db.dao().getAllWorkspaces()
        for (ws in all) {
            val key = treeKey(ws.treeUriString)
            if (key == null || key !in keepKeys) {
                db.dao().deleteWorkspaceCascade(ws.id)
            }
        }
        val activeId = prefs.getString(KEY_ACTIVE_WORKSPACE_ID, null)
        if (activeId == null || foundWorkspaces.none { it.id == activeId }) {
            if (foundWorkspaces.isNotEmpty()) setActiveWorkspaceLocked(foundWorkspaces.first().id)
            else prefs.edit().remove(KEY_ACTIVE_WORKSPACE_ID).apply()
        }
    }

    /**
     * Sets the root directory. Requires a persistable URI permission to have
     * been taken by the caller. All existing workspaces not under the new root
     * are removed from the database (their folders on disk are untouched).
     */
    suspend fun setRootDirectory(uri: Uri): WorkspaceEntity? = withContext(Dispatchers.IO) {
        mutex.withLock {
            prefs.edit().putString(KEY_ROOT_URI, uri.toString()).apply()
            syncWorkspacesFromRootLocked()
            val all = db.dao().getAllWorkspaces().filter { !it.treeUriString.isNullOrBlank() }
            val activeId = prefs.getString(KEY_ACTIVE_WORKSPACE_ID, null)
            val active = all.firstOrNull { it.id == activeId } ?: all.firstOrNull()
            if (active != null) setActiveWorkspaceLocked(active.id)
            active
        }
    }

    suspend fun clearRootDirectory() = withContext(Dispatchers.IO) {
        mutex.withLock {
            prefs.edit().remove(KEY_ROOT_URI).remove(KEY_ACTIVE_WORKSPACE_ID).apply()
        }
    }

    /**
     * Creates a new workspace folder directly under the root directory.
     * A root directory must be selected first.
     */
    suspend fun createWorkspace(name: String): WorkspaceEntity? = withContext(Dispatchers.IO) {
        mutex.withLock {
            val uriStr = getRootUriString() ?: return@withLock null
            val root = rootNodeLocked() ?: return@withLock null
            val clean = safeFileName(name).replace(Regex("[\\/:*?\"<>|\\s]+"), "_").trim('_', '.')
            if (clean.isBlank()) return@withLock null
            val created = createDirectory(root, clean) ?: findChild(root, clean)?.takeIf { it.isDirectory } ?: return@withLock null
            syncWorkspacesFromRootLocked()
            val wsUri = workspaceUriForChild(uriStr, created)
            val key = treeKey(wsUri)
            val ws = db.dao().getAllWorkspaces().firstOrNull { key != null && treeKey(it.treeUriString) == key }
            if (ws != null) {
                setActiveWorkspaceLocked(ws.id)
                activityLogs?.log("ADD", ws.name)
            }
            ws
        }
    }

    private fun rootForWorkspaceLocked(ws: WorkspaceEntity): Node? {
        val uriStr = ws.treeUriString ?: return null

        // 1. Direct filesystem access (Obsidian mode): allows direct I/O to /storage/emulated/0/...
        val displayPath = WorkspacePathHelper.getDisplayPath(uriStr)
        if (displayPath.isNotBlank() && (displayPath.startsWith("/") || displayPath.startsWith("file:"))) {
            try {
                val cleanPath = displayPath.removePrefix("file://")
                val f = File(cleanPath)
                // Never recreate a workspace folder that was deleted on disk,
                // and never use one we cannot actually enumerate.
                if (f.exists() && f.isDirectory && f.canRead() && f.listFiles() != null) {
                    return Node(f.name.ifBlank { ws.name }, file = f, isDirectory = true)
                }
            } catch (_: Exception) {}
        }

        // 2. Storage Access Framework (SAF) DocumentFile fallback
        try {
            val uri = Uri.parse(uriStr)
            val doc = if (DocumentsContract.isTreeUri(uri)) {
                DocumentFile.fromTreeUri(context, uri)
            } else {
                DocumentFile.fromSingleUri(context, uri)
            }
            if (doc != null && doc.exists() && doc.isDirectory && doc.canRead()) {
                return Node(doc.name ?: ws.name, doc = doc, isDirectory = true)
            }
        } catch (_: Exception) {}

        // 3. Last fallback: check if resolved display path on device is directly accessible
        if (displayPath.isNotBlank() && displayPath.startsWith("/storage/")) {
            try {
                val f = File(displayPath)
                if (f.exists() && f.isDirectory && f.canRead() && f.listFiles() != null) {
                    return Node(f.name.ifBlank { ws.name }, file = f, isDirectory = true)
                }
            } catch (_: Exception) {}
        }

        return null
    }

    private suspend fun activeRootLocked(): Node? {
        val ws = getActiveWorkspaceLocked() ?: return null
        return rootForWorkspaceLocked(ws)
    }

    private suspend fun activeRoot(): Node? = withContext(Dispatchers.IO) {
        mutex.withLock { activeRootLocked() }
    }

    /**
     * Returns a lightweight index of all notebooks across every workspace under
     * the configured root directory for the Android environment search dialog.
     * Only reads `book.json` and chapter filenames (no note bodies or covers).
     */
    suspend fun listRootNotebooks(): List<RootBookEntry> = withContext(Dispatchers.IO) {
        mutex.withLock {
            val rootUriStr = getRootUriString() ?: return@withLock emptyList()
            val root = rootNodeLocked() ?: return@withLock emptyList()
            syncWorkspacesFromRootLocked()
            val wsList = db.dao().getAllWorkspaces()
            val wsChildren = listChildren(root)
                .filter { it.isDirectory && !it.name.startsWith(".") }
                .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name })

            val results = mutableListOf<RootBookEntry>()
            for (wsNode in wsChildren) {
                val wsUri = workspaceUriForChild(rootUriStr, wsNode)
                val wsKey = treeKey(wsUri)
                val wsEntity = wsList.firstOrNull { wsKey != null && treeKey(it.treeUriString) == wsKey }
                    ?: continue
                val bookNodes = listChildren(wsNode)
                    .filter { it.isDirectory && !it.name.startsWith(".") }

                for (bookNode in bookNodes) {
                    val metaMap: Map<String, Any?> = findChild(bookNode, BOOK_META_FILE)?.let { node ->
                        readText(node)?.let { raw -> readMetaMap(raw) }
                    } ?: emptyMap()

                    val bookId = (metaMap["id"] as? String)?.takeIf { it.isNotBlank() }
                        ?: derivedBookId(bookNode.name)
                    val title = (metaMap["title"] as? String)?.takeIf { it.isNotBlank() }
                        ?: bookNode.name
                    val description = (metaMap["description"] as? String).orEmpty()
                    val tags = when (val t = metaMap["tags"]) {
                        is List<*> -> t.mapNotNull { it?.toString()?.trim()?.takeIf(String::isNotEmpty) }
                        is String -> t.split(",").map { it.trim() }.filter { it.isNotEmpty() }
                        else -> emptyList()
                    }
                    val chaptersDir = findChild(bookNode, CHAPTERS_DIR)
                    val chapterCount = if (chaptersDir != null) {
                        listChildren(chaptersDir).count {
                            !it.isDirectory && it.name.endsWith(".md", ignoreCase = true)
                        }
                    } else {
                        listChildren(bookNode).count {
                            !it.isDirectory &&
                                it.name.endsWith(".md", ignoreCase = true) &&
                                !it.name.equals(BOOK_META_FILE, ignoreCase = true)
                        }
                    }

                    results.add(
                        RootBookEntry(
                            id = bookId,
                            title = title,
                            description = description,
                            tags = tags,
                            workspaceId = wsEntity.id,
                            workspaceName = wsEntity.name,
                            chapterCount = chapterCount
                        )
                    )
                }
            }
            results.sortedWith(
                compareBy<RootBookEntry>(
                    { it.workspaceName.lowercase(Locale.ROOT) },
                    { it.title.lowercase(Locale.ROOT) }
                )
            )
        }
    }

    /**
     * Returns all chapters and subpages across every workspace under the root,
     * enriched with volume titles and attached [PageTag]s for Quick Switch.
     */
    suspend fun listRootSearchEntries(): List<RootSearchEntry> = withContext(Dispatchers.IO) {
        mutex.withLock {
            val allStoredTags = pageTags?.tags?.value.orEmpty()
            val wsList = db.dao().getAllWorkspaces()
            val wsById = wsList.associateBy { it.id }

            fun tagsFor(bookId: String, itemId: String, shortId: String): List<PageTag> =
                allStoredTags.filter { t ->
                    t.bookId == bookId && (
                        t.itemId == itemId ||
                            t.itemId == shortId ||
                            PageTagHelper.shortIdForPage(t.itemId) == shortId
                        )
                }

            val results = mutableListOf<RootSearchEntry>()
            val seenBookIds = HashSet<String>()

            // 1. Pull every book already indexed in Room (fast & works even with SQLite-only imports).
            for (ws in wsList) {
                val books = db.dao().getNotebooksByWorkspace(ws.id)
                for (nb in books) {
                    seenBookIds.add(nb.id)
                    val volumes = VolumeHelper.parseVolumesFromJson(nb.volumesJson)
                    val volTitleByNum = volumes.associate { it.number to it.title }
                    val pages = db.dao().getPagesForNotebook(nb.id)
                    val topLevel = pages.filter { it.parentId == null }
                        .sortedWith(compareBy({ it.position }, { it.id }))
                    val subpages = pages.filter { it.parentId != null }

                    topLevel.forEachIndexed { idx, ch ->
                        val shortId = PageTagHelper.shortIdForPage(ch.id)
                        val volNum = ch.volume.coerceAtLeast(1)
                        val volTitle = volTitleByNum[volNum] ?: VolumeHelper.defaultTitle(volNum)
                        results.add(
                            RootSearchEntry(
                                id = ch.id,
                                shortId = shortId,
                                itemKind = "chapter",
                                title = ch.title,
                                fileName = ch.id,
                                chapterIndex = idx,
                                workspaceName = ws.name,
                                workspaceId = ws.id,
                                bookId = nb.id,
                                bookTitle = nb.title,
                                volumeNumber = volNum,
                                volumeTitle = volTitle,
                                tags = tagsFor(nb.id, ch.id, shortId)
                            )
                        )
                    }

                    for (sp in subpages) {
                        results.add(
                            RootSearchEntry(
                                id = sp.id,
                                shortId = sp.id,
                                itemKind = "subpage",
                                title = sp.title,
                                fileName = "${sp.id}.md",
                                chapterIndex = -1,
                                workspaceName = ws.name,
                                workspaceId = ws.id,
                                bookId = nb.id,
                                bookTitle = nb.title,
                                volumeNumber = 0,
                                volumeTitle = "",
                                tags = tagsFor(nb.id, sp.id, sp.id)
                            )
                        )
                    }
                }
            }

            // 2. Also scan disk folders for workspaces not yet indexed in Room.
            val rootUriStr = getRootUriString()
            val root = rootNodeLocked()
            if (rootUriStr != null && root != null) {
                val chapterRegex = Regex("""^(\d+)_([a-zA-Z0-9\-]+)_(.+)\.md$""")
                val wsChildren = listChildren(root)
                    .filter { it.isDirectory && !it.name.startsWith(".") }
                for (wsNode in wsChildren) {
                    val wsUri = workspaceUriForChild(rootUriStr, wsNode)
                    val wsKey = treeKey(wsUri)
                    val wsEntity = wsList.firstOrNull { wsKey != null && treeKey(it.treeUriString) == wsKey }
                        ?: wsById.values.firstOrNull { it.name.equals(wsNode.name, ignoreCase = true) }
                        ?: continue
                    val bookNodes = listChildren(wsNode)
                        .filter { it.isDirectory && !it.name.startsWith(".") }
                    for (bookNode in bookNodes) {
                        val metaMap: Map<String, Any?> = findChild(bookNode, BOOK_META_FILE)?.let { node ->
                            readText(node)?.let { raw -> readMetaMap(raw) }
                        } ?: emptyMap()
                        val bookId = (metaMap["id"] as? String)?.takeIf { it.isNotBlank() }
                            ?: derivedBookId(bookNode.name)
                        if (bookId in seenBookIds) continue
                        seenBookIds.add(bookId)

                        val bookTitle = (metaMap["title"] as? String)?.takeIf { it.isNotBlank() } ?: bookNode.name
                        val chapterVolumes = VolumeHelper.parseChapterVolumesFromAny(metaMap["chapterVolumes"])
                        val volumes = VolumeHelper.normalizeVolumes(
                            VolumeHelper.parseVolumesFromAny(metaMap["volumes"]),
                            chapterVolumes
                        )
                        val volTitleByNum = volumes.associate { it.number to it.title }
                        val defaultVol = volumes.first().number

                        val chaptersDir = findChild(bookNode, CHAPTERS_DIR) ?: bookNode
                        val chFiles = listChildren(chaptersDir)
                            .filter { !it.isDirectory && it.name.endsWith(".md", ignoreCase = true) && !it.name.equals(BOOK_META_FILE, ignoreCase = true) }
                            .sortedWith { a, b -> naturalCompare(a.name, b.name) }

                        chFiles.forEachIndexed { idx, node ->
                            val match = chapterRegex.matchEntire(node.name)
                            val chId = match?.groupValues?.get(2) ?: pageId(bookId, node.name)
                            val shortId = PageTagHelper.shortIdForPage(chId, node.name)
                            val volNum = (chapterVolumes[chId] ?: chapterVolumes[shortId] ?: defaultVol).coerceAtLeast(1)
                            val volTitle = volTitleByNum[volNum] ?: VolumeHelper.defaultTitle(volNum)
                            val title = node.name.removeSuffix(".md")
                                .replace(Regex("""^\d+_[a-zA-Z0-9\-]+_"""), "")
                                .replace(Regex("""^[0-9._\-\s]+"""), "")
                                .replace('_', ' ')
                                .ifBlank { "Chapter ${idx + 1}" }
                            results.add(
                                RootSearchEntry(
                                    id = chId,
                                    shortId = shortId,
                                    itemKind = "chapter",
                                    title = title,
                                    fileName = node.name,
                                    chapterIndex = idx,
                                    workspaceName = wsEntity.name,
                                    workspaceId = wsEntity.id,
                                    bookId = bookId,
                                    bookTitle = bookTitle,
                                    volumeNumber = volNum,
                                    volumeTitle = volTitle,
                                    tags = tagsFor(bookId, chId, shortId)
                                )
                            )
                        }

                        val subpagesDir = findChild(bookNode, SUBPAGES_DIR)
                        if (subpagesDir != null) {
                            listChildren(subpagesDir)
                                .filter { !it.isDirectory && it.name.endsWith(".md", ignoreCase = true) }
                                .forEach { spNode ->
                                    val spId = spNode.name.removeSuffix(".md").removeSuffix(".MD")
                                    results.add(
                                        RootSearchEntry(
                                            id = spId,
                                            shortId = spId,
                                            itemKind = "subpage",
                                            title = spId,
                                            fileName = spNode.name,
                                            chapterIndex = -1,
                                            workspaceName = wsEntity.name,
                                            workspaceId = wsEntity.id,
                                            bookId = bookId,
                                            bookTitle = bookTitle,
                                            volumeNumber = 0,
                                            volumeTitle = "",
                                            tags = tagsFor(bookId, spId, spId)
                                        )
                                    )
                                }
                        }
                    }
                }
            }

            results
        }
    }

    // ---------------------------------------------------------- node helpers

    private fun listChildren(parent: Node): List<Node> {
        return try {
            if (parent.file != null) {
                parent.file.listFiles()?.map {
                    Node(it.name, file = it, isDirectory = it.isDirectory)
                } ?: emptyList()
            } else {
                parent.doc?.listFiles()?.map {
                    Node(it.name ?: "untitled", doc = it, isDirectory = it.isDirectory)
                } ?: emptyList()
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun findChild(parent: Node, name: String): Node? =
        listChildren(parent).firstOrNull { it.name.equals(name, ignoreCase = true) }

    private fun createDirectory(parent: Node, name: String): Node? {
        return try {
            if (parent.file != null) {
                val dir = File(parent.file, name)
                if (!dir.exists() && !dir.mkdirs()) return null
                Node(name, file = dir, isDirectory = true)
            } else {
                val existing = parent.doc?.findFile(name)
                if (existing != null && existing.isDirectory) {
                    return Node(existing.name ?: name, doc = existing, isDirectory = true)
                }
                val doc = parent.doc?.createDirectory(name) ?: return null
                Node(doc.name ?: name, doc = doc, isDirectory = true)
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun readText(node: Node): String? {
        return try {
            if (node.file != null) {
                node.file.takeIf { it.isFile }?.readText(Charsets.UTF_8)
            } else {
                node.doc?.let { doc ->
                    context.contentResolver.openInputStream(doc.uri)?.use {
                        it.readBytes().toString(Charsets.UTF_8)
                    }
                }
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun writeText(parent: Node, name: String, content: String, mimeType: String = "text/plain"): Boolean {
        return try {
            if (parent.file != null) {
                val f = File(parent.file, name)
                f.parentFile?.mkdirs()
                f.writeText(content, Charsets.UTF_8)
                true
            } else {
                val dir = parent.doc ?: return false
                val existing = dir.findFile(name)
                val file = existing ?: dir.createFile(mimeType, name) ?: return false
                context.contentResolver.openOutputStream(file.uri, "wt")?.use { out ->
                    out.write(content.toByteArray(Charsets.UTF_8))
                } ?: return false
                true
            }
        } catch (_: Exception) {
            false
        }
    }

    private fun deleteNode(node: Node): Boolean = try {
        if (node.file != null) {
            if (node.file.isDirectory) node.file.deleteRecursively() else node.file.delete()
        } else {
            node.doc?.delete() ?: false
        }
    } catch (_: Exception) {
        false
    }

    private fun readBytes(node: Node): ByteArray? {
        return try {
            if (node.file != null) {
                node.file.takeIf { it.isFile }?.readBytes()
            } else {
                node.doc?.let { doc ->
                    context.contentResolver.openInputStream(doc.uri)?.use { it.readBytes() }
                }
            }
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Writes raw bytes (e.g. cover images). Uses application/octet-stream so SAF
     * providers never append a media extension to extensionless names such as
     * `book.cover` (which would re-enable gallery indexing).
     */
    private fun writeBinary(parent: Node, name: String, bytes: ByteArray): Boolean {
        return try {
            if (parent.file != null) {
                val f = File(parent.file, name)
                f.parentFile?.mkdirs()
                f.writeBytes(bytes)
                true
            } else {
                val dir = parent.doc ?: return false
                val existing = dir.findFile(name)
                val file = existing ?: dir.createFile("application/octet-stream", name) ?: return false
                context.contentResolver.openOutputStream(file.uri, "wt")?.use { out ->
                    out.write(bytes)
                } ?: return false
                true
            }
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Prepares a book folder for shared desktop/Android storage:
     * 1. Drops a `.nomedia` file so the MediaScanner/Gallery never indexes notebook folders.
     * 2. Migrates legacy cover images (cover.png/jpg/jpeg/webp/gif) to the canonical
     *    extensionless `book.cover`, matching the desktop format.
     */
    private fun sanitizeBookFolder(bookNode: Node) {
        if (findChild(bookNode, NO_MEDIA_FILE) == null) {
            writeText(bookNode, NO_MEDIA_FILE, "", "application/octet-stream")
        }

        var migrated = false
        for (legacy in LEGACY_COVER_FILES) {
            val old = findChild(bookNode, legacy) ?: continue
            if (findChild(bookNode, BOOK_COVER_FILE) == null) {
                val bytes = readBytes(old)
                if (bytes == null || !writeBinary(bookNode, BOOK_COVER_FILE, bytes)) continue
            }
            deleteNode(old)
            migrated = true
        }
        if (!migrated) return

        // Point book.json at the migrated cover file (shared desktop format).
        val metaNode = findChild(bookNode, BOOK_META_FILE) ?: return
        val raw = readText(metaNode) ?: return
        try {
            val type = object : TypeToken<MutableMap<String, Any?>>() {}.type
            val map: MutableMap<String, Any?> = gson.fromJson(raw, type)
            if (map["coverImage"] != BOOK_COVER_FILE) {
                map["coverImage"] = BOOK_COVER_FILE
                writeText(bookNode, BOOK_META_FILE, gson.toJson(map), "application/json")
            }
        } catch (_: Exception) {}
    }

    /**
     * Writes cover bytes into an app-private cache file and returns a
     * `file://` URI. Keeping large images out of Room avoids SQLite's 2 MB
     * CursorWindow limit (`SQLiteBlobTooBigException`).
     */
    private fun cacheCoverToFile(bookId: String, bytes: ByteArray): String? {
        return try {
            val dir = File(context.filesDir, "covers").apply { mkdirs() }
            val safeId = safeFileName(bookId)
            // Drop older cached versions for this book.
            dir.listFiles()?.forEach { cached ->
                if (cached.name.startsWith("${safeId}_") && cached.name.endsWith(".cover")) {
                    cached.delete()
                }
            }
            val name = "${safeId}_${bytes.size}_${bytes.contentHashCode().toUInt()}.cover"
            val file = File(dir, name)
            if (!file.exists() || file.length() != bytes.size.toLong()) {
                file.writeBytes(bytes)
            }
            "file://${file.absolutePath}"
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Converts a bare cover filename (e.g. `book.cover`) into a cached file URI
     * for the local Room database. The on-disk book.json keeps the shared
     * desktop format and Room never stores multi-megabyte base64 blobs.
     */
    private fun resolveCoverImageForDb(bookId: String, bookNode: Node, raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        val trimmed = raw.trim()
        // Large inline payloads must never reach Room. Decode them into the
        // private cover cache instead, exactly like on-disk cover files.
        if (trimmed.startsWith("data:", true)) {
            val bytes = decodeCoverBytes(trimmed) ?: return trimmed
            return cacheCoverToFile(bookId, bytes) ?: trimmed
        }
        if (trimmed.startsWith("http://", true) ||
            trimmed.startsWith("https://", true) ||
            trimmed.startsWith("file://", true)
        ) return trimmed

        val fileName = if (trimmed.contains('.')) trimmed else BOOK_COVER_FILE
        val coverNode = findChild(bookNode, fileName) ?: return null
        val bytes = readBytes(coverNode) ?: return null
        return cacheCoverToFile(bookId, bytes)
    }

    /**
     * Resolves the value to store in Room after a book/cover write: remote URLs
     * stay as-is, while binary covers are read back from `book.cover` and
     * cached to a private file.
     */
    private fun dbCoverForBook(
        bookId: String,
        book: Node,
        diskCover: Any?,
        fallback: String?
    ): String? {
        val label = diskCover as? String
        if (label != null &&
            (label.startsWith("http://", true) || label.startsWith("https://", true))
        ) {
            return label
        }
        val coverNode = findChild(book, BOOK_COVER_FILE)
        val bytes = coverNode?.let { readBytes(it) }
        if (bytes != null) {
            return cacheCoverToFile(bookId, bytes) ?: fallback
        }
        return fallback
    }

    // --------------------------------------------------------------- scanning

    suspend fun syncWorkspaceToLocalDatabase() = withContext(Dispatchers.IO) {
        mutex.withLock {
            // Re-enumerate workspaces from the root directory on every scan so
            // new subfolders appear and removed ones disappear automatically.
            syncWorkspacesFromRootLocked()
            // Prune workspaces whose folders were removed before scanning.
            pruneMissingWorkspacesLocked()
            val ws = getActiveWorkspaceLocked() ?: return@withLock
            syncWorkspaceLocked(ws)
        }
    }

    private suspend fun syncAllWorkspacesLocked() {
        syncWorkspacesFromRootLocked()
        pruneMissingWorkspacesLocked()
        val all = db.dao().getAllWorkspaces()
        for (ws in all) {
            if (ws.treeUriString.isNullOrBlank()) continue
            try {
                syncWorkspaceLocked(ws)
            } catch (_: Exception) {}
        }
    }

    private suspend fun syncUnindexedWorkspacesLocked() {
        val dao = db.dao()
        val existing = dao.getAllWorkspaces()
        if (existing.isEmpty()) {
            syncWorkspacesFromRootLocked()
            pruneMissingWorkspacesLocked()
        }
        val all = dao.getAllWorkspaces()
        for (ws in all) {
            if (ws.treeUriString.isNullOrBlank()) continue
            if (dao.getNotebooksByWorkspace(ws.id).isNotEmpty()) continue
            try {
                syncWorkspaceLocked(ws)
            } catch (_: Exception) {}
        }
    }

    suspend fun syncAllWorkspacesToLocalDatabase() = withContext(Dispatchers.IO) {
        mutex.withLock { syncAllWorkspacesLocked() }
    }

    private suspend fun syncWorkspaceLocked(ws: WorkspaceEntity) {
        val root = rootForWorkspaceLocked(ws)
        if (root == null) {
            // The workspace no longer has a readable folder. Drop stale state
            // and exit cleanly instead of failing the scan.
            pruneMissingWorkspacesLocked()
            return
        }

            // Keep the entire workspace tree out of the Android gallery.
            if (findChild(root, NO_MEDIA_FILE) == null) {
                writeText(root, NO_MEDIA_FILE, "", "application/octet-stream")
            }

            val books = listChildren(root)
                .filter { it.isDirectory && !it.name.startsWith(".") }
                .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name })

            val foundBookIds = mutableSetOf<String>()

            for (bookNode in books) {
                // Migrate legacy covers to book.cover and drop .nomedia before
                // reading book.json so the meta below reflects the new format.
                sanitizeBookFolder(bookNode)

                val metaFile = findChild(bookNode, BOOK_META_FILE)
                val metaMap: Map<String, Any?> = metaFile?.let { node ->
                    readText(node)?.let { raw ->
                        try {
                            @Suppress("UNCHECKED_CAST")
                            (gson.fromJson(raw, Map::class.java) as? Map<String, Any?>) ?: emptyMap()
                        } catch (_: Exception) {
                            emptyMap()
                        }
                    }
                } ?: emptyMap()

                val bookId = (metaMap["id"] as? String)?.takeIf { it.isNotBlank() }
                    ?: derivedBookId(bookNode.name)
                foundBookIds.add(bookId)

                val title = (metaMap["title"] as? String)?.takeIf { it.isNotBlank() } ?: bookNode.name
                val desc = (metaMap["description"] as? String) ?: ""
                val preset = (metaMap["coverPreset"] as? String) ?: "celestial"
                val rawCoverImage = metaMap["coverImage"] as? String
                // DB stores a renderable data URI; disk keeps the shared "book.cover" format.
                val coverImage = resolveCoverImageForDb(bookId, bookNode, rawCoverImage)
                // For freshly generated book.json files keep the canonical extensionless name.
                val diskCoverImage = rawCoverImage
                    ?: if (findChild(bookNode, BOOK_COVER_FILE) != null) BOOK_COVER_FILE else null
                val showTitle = (metaMap["showTitleOnCover"] as? Boolean) ?: true
                val tags = when (val t = metaMap["tags"]) {
                    is List<*> -> t.joinToString(",") { it.toString() }
                    is String -> t
                    else -> "General"
                }
                val folderModified = bookNode.file?.lastModified()
                    ?: bookNode.doc?.lastModified()
                    ?: 0L
                val createdAt = (metaMap["createdAt"] as? Number)?.toLong() ?: folderModified
                val updatedAt = (metaMap["updatedAt"] as? Number)?.toLong() ?: folderModified
                val lastOpenedAt = (metaMap["lastOpenedAt"] as? Number)?.toLong() ?: 0L
                val chapterDefaultViewsJson = try {
                    gson.toJson(metaMap["chapterDefaultViews"] ?: emptyMap<String, String>())
                } catch (_: Exception) { "{}" }
                val chapterVolumes = VolumeHelper.parseChapterVolumesFromAny(metaMap["chapterVolumes"])
                val volumes = VolumeHelper.normalizeVolumes(
                    VolumeHelper.parseVolumesFromAny(metaMap["volumes"]),
                    chapterVolumes
                )
                val volumesJson = VolumeHelper.serializeVolumesToJson(volumes)
                val defaultVolume = volumes.first().number

                if (metaFile == null) {
                    val generated = linkedMapOf<String, Any?>(
                        "id" to bookId,
                        "title" to title,
                        "description" to desc,
                        "coverPreset" to preset,
                        "coverImage" to diskCoverImage,
                        "showTitleOnCover" to showTitle,
                        "tags" to tags.split(",").map { it.trim() },
                        "isPinned" to false,
                        "createdAt" to createdAt,
                        "updatedAt" to updatedAt
                    )
                    writeText(bookNode, BOOK_META_FILE, gson.toJson(generated), "application/json")
                }

                val notebook = NotebookEntity(
                    id = bookId,
                    workspaceId = ws.id,
                    title = title,
                    description = desc,
                    ownerSub = "local_vault",
                    visibility = "public",
                    coverPreset = preset,
                    coverImage = coverImage,
                    showTitleOnCover = showTitle,
                    tagsCsv = tags,
                    createdAt = createdAt,
                    updatedAt = updatedAt,
                    notesUpdatedAt = updatedAt,
                    lastOpenedAt = lastOpenedAt,
                    chapterDefaultViewsJson = chapterDefaultViewsJson,
                    volumesJson = volumesJson
                )
                db.dao().upsertNotebook(notebook)

                // Load chapters from chapters/ folder, falling back to legacy root markdown files
                val chaptersDir = findChild(bookNode, CHAPTERS_DIR)
                val chapterParent = chaptersDir ?: bookNode
                val chapterFiles = listChildren(chapterParent)
                    .filter { !it.isDirectory && it.name.endsWith(".md", ignoreCase = true) && !it.name.equals(BOOK_META_FILE, ignoreCase = true) }
                    .sortedWith { a, b -> naturalCompare(a.name, b.name) }

                val chapterRegex = Regex("""^(\d+)_([a-zA-Z0-9\-]+)_(.+)\.md$""")

                val chapters = chapterFiles.mapIndexed { idx, node ->
                    val content = readText(node) ?: ""
                    val chMatch = chapterRegex.matchEntire(node.name)
                    val chId = chMatch?.groupValues?.get(2) ?: pageId(bookId, node.name)
                    val chVolume = (chapterVolumes[chId] ?: defaultVolume).coerceAtLeast(1)
                    PageEntity(
                        id = chId,
                        notebookId = bookId,
                        parentId = null,
                        title = extractChapterTitle(content, node.name, idx),
                        notes = content,
                        position = idx,
                        volume = chVolume
                    )
                }

                // Load subpages from subpages/ folder (<id>.md)
                val subpagesDir = findChild(bookNode, SUBPAGES_DIR)
                val subpageFiles = subpagesDir?.let { dir ->
                    listChildren(dir).filter { !it.isDirectory && it.name.endsWith(".md", ignoreCase = true) }
                } ?: emptyList()

                val subpages = subpageFiles.map { node ->
                    val content = readText(node) ?: ""
                    val pageId = node.name.removeSuffix(".md").removeSuffix(".MD")
                    PageEntity(
                        id = pageId,
                        notebookId = bookId,
                        parentId = "subpage",
                        title = extractSubpageTitle(content, pageId),
                        notes = content,
                        position = 9999
                    )
                }

                val allPages = chapters + subpages
                db.dao().deletePagesForNotebook(bookId)
                if (allPages.isNotEmpty()) db.dao().upsertPages(allPages)

                val questionsFile = findChild(bookNode, QUESTIONS_FILE)
                val questions = questionsFile?.let { node ->
                    readText(node)?.let { parseQuestions(it, bookId) } ?: emptyList()
                } ?: emptyList()
                db.dao().deleteQuestionsForNotebook(bookId)
                if (questions.isNotEmpty()) db.dao().upsertQuestions(questions)

                val visualsDir = findChild(bookNode, VISUALS_DIR)
                val visuals = visualsDir?.let { dir ->
                    listChildren(dir).filter { !it.isDirectory }
                } ?: emptyList()

                val canvases = visuals.mapIndexedNotNull { _, node ->
                    val content = readText(node) ?: return@mapIndexedNotNull null
                    val kind = if (node.name.endsWith(".json", true)) "json" else "html"
                    val assignedCh = chapterIndexFromName(node.name) ?: 1
                    CanvasEntity(
                        id = canvasId(bookId, node.name),
                        notebookId = bookId,
                        kind = kind,
                        title = visualTitle(node.name),
                        payloadJson = content,
                        assignedChapter = assignedCh
                    )
                }
                db.dao().deleteCanvasesForNotebook(bookId)
                if (canvases.isNotEmpty()) db.dao().upsertCanvases(canvases)
            }

            db.dao().getNotebooksByWorkspace(ws.id).forEach { local ->
                if (local.id !in foundBookIds) {
                    db.dao().deleteNotebookCascade(local.id)
                }
            }
    }

    // ---------------------------------------------------------------- books

    private suspend fun findBook(notebookId: String): Node? = withContext(Dispatchers.IO) {
        val root = activeRootLocked() ?: return@withContext null
        listChildren(root)
            .filter { it.isDirectory && !it.name.startsWith(".") }
            .firstOrNull { bookIdOf(it) == notebookId }
    }

    private fun bookIdOf(book: Node): String {
        val meta = findChild(book, BOOK_META_FILE)?.let { readText(it) }
        return try {
            val map = meta?.let {
                @Suppress("UNCHECKED_CAST")
                gson.fromJson(it, Map::class.java) as? Map<String, Any?>
            }
            (map?.get("id") as? String)?.takeIf { it.isNotBlank() } ?: derivedBookId(book.name)
        } catch (_: Exception) {
            derivedBookId(book.name)
        }
    }

    suspend fun saveChapterNotes(notebookId: String, pageId: String, newNotes: String): Boolean =
        withContext(Dispatchers.IO) {
            mutex.withLock {
                val book = findBook(notebookId) ?: return@withLock false

                // 1. Check if target is a subpage in subpages/
                val subpagesDir = findChild(book, SUBPAGES_DIR)
                val subpageTarget = subpagesDir?.let { findChild(it, "$pageId.md") }
                if (subpageTarget != null) {
                    val written = writeText(subpagesDir, "$pageId.md", newNotes, "text/markdown")
                    if (written) touchBookMeta(book)
                    return@withLock written
                }

                // 2. Check chapters/ directory or root directory
                val chaptersDir = findChild(book, CHAPTERS_DIR)
                val searchDir = chaptersDir ?: book
                val target = listChildren(searchDir)
                    .firstOrNull { !it.isDirectory && (it.name.contains("_$pageId") || it.name.contains(pageId) || pageId(notebookId, it.name) == pageId) }
                    ?: listChildren(book).firstOrNull { !it.isDirectory && pageId(notebookId, it.name) == pageId }
                    ?: return@withLock false

                val writeParent = if (chaptersDir != null && listChildren(chaptersDir).any { it.name == target.name }) chaptersDir else book
                val written = writeText(writeParent, target.name, newNotes, "text/markdown")
                if (written) touchBookMeta(book)
                written
            }
        }

    suspend fun createChapter(
        notebookId: String,
        title: String,
        volume: Int = 1
    ): PageEntity? = withContext(Dispatchers.IO) {
        mutex.withLock {
            val book = findBook(notebookId) ?: return@withLock null
            val chaptersDir = findChild(book, CHAPTERS_DIR) ?: createDirectory(book, CHAPTERS_DIR) ?: book
            val existing = listChildren(chaptersDir).filter {
                !it.isDirectory && it.name.endsWith(".md", ignoreCase = true)
            }
            val nextIndex = (existing.mapNotNull { chapterIndexFromName(it.name) }.maxOrNull() ?: 0) + 1
            val chId = "ch-" + UUID.randomUUID().toString().take(4)
            val fileName = chapterFileName(nextIndex, chId, title)
            val content = "# $title\n\n"
            if (!writeText(chaptersDir, fileName, content, "text/markdown")) return@withLock null

            val targetVolume = volume.coerceAtLeast(1)
            val metaNode = findChild(book, BOOK_META_FILE)
            val meta = metaNode?.let { readText(it) }?.let { readMetaMap(it) } ?: linkedMapOf()
            val chapterVolumes = VolumeHelper.parseChapterVolumesFromAny(meta["chapterVolumes"]).toMutableMap()
            val rawVolumes = VolumeHelper.parseVolumesFromAny(meta["volumes"])
            if (targetVolume == 1 && rawVolumes.none { it.number != 1 }) {
                chapterVolumes.remove(chId)
            } else {
                chapterVolumes[chId] = targetVolume
            }
            val normalizedVolumes = VolumeHelper.normalizeVolumes(rawVolumes, chapterVolumes)
            writeVolumesMetaLocked(notebookId, book, meta, normalizedVolumes, chapterVolumes)

            activityLogs?.log("ADD", "${bookPathPrefix(notebookId)}/$title")
            PageEntity(
                id = chId,
                notebookId = notebookId,
                parentId = null,
                title = title,
                notes = content,
                position = existing.size,
                volume = targetVolume
            )
        }
    }

    suspend fun createSubpageWithId(notebookId: String, subpageId: String, title: String): PageEntity? = withContext(Dispatchers.IO) {
        mutex.withLock {
            val book = findBook(notebookId) ?: return@withLock null
            val subpagesDir = findChild(book, SUBPAGES_DIR) ?: createDirectory(book, SUBPAGES_DIR) ?: return@withLock null
            val fileName = "$subpageId.md"
            val content = "# $title\n\n"
            if (!writeText(subpagesDir, fileName, content, "text/markdown")) return@withLock null
            touchBookMeta(book)
            val entity = PageEntity(
                id = subpageId,
                notebookId = notebookId,
                parentId = "subpage",
                title = title,
                notes = content,
                position = 9999
            )
            db.dao().upsertPage(entity)
            activityLogs?.log("ADD", "${bookPathPrefix(notebookId)}/$title")
            entity
        }
    }

    suspend fun deleteChapter(notebookId: String, pageId: String) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val book = findBook(notebookId) ?: return@withLock
            val existingTitle = db.dao().getPageById(notebookId, pageId)?.title ?: pageId
            val prefix = bookPathPrefix(notebookId)
            val subpagesDir = findChild(book, SUBPAGES_DIR)
            val subTarget = subpagesDir?.let { findChild(it, "$pageId.md") }
            if (subTarget != null) {
                deleteNode(subTarget)
                pageTags?.deleteTagsForItem(notebookId, pageId)
                touchBookMeta(book)
                activityLogs?.log("DELETE", "$prefix/$existingTitle")
                return@withLock
            }

            val chaptersDir = findChild(book, CHAPTERS_DIR)
            val searchDir = chaptersDir ?: book
            val target = listChildren(searchDir)
                .firstOrNull { !it.isDirectory && (it.name.contains("_$pageId") || it.name.contains(pageId) || pageId(notebookId, it.name) == pageId) }
                ?: listChildren(book).firstOrNull { !it.isDirectory && pageId(notebookId, it.name) == pageId }

            if (target != null) {
                deleteNode(target)
                pageTags?.deleteTagsForItem(notebookId, pageId)
                val metaNode = findChild(book, BOOK_META_FILE)
                val meta = metaNode?.let { readText(it) }?.let { readMetaMap(it) }
                if (meta != null) {
                    val chapterVolumes = VolumeHelper.parseChapterVolumesFromAny(meta["chapterVolumes"]).toMutableMap()
                    if (chapterVolumes.remove(pageId) != null) {
                        val rawVolumes = VolumeHelper.parseVolumesFromAny(meta["volumes"])
                        writeVolumesMetaLocked(notebookId, book, meta, rawVolumes, chapterVolumes)
                    } else {
                        touchBookMeta(book)
                    }
                } else {
                    touchBookMeta(book)
                }
                activityLogs?.log("DELETE", "$prefix/$existingTitle")
            }
        }
    }

    // --------------------------------------------------------------- volumes

    private suspend fun writeVolumesMetaLocked(
        notebookId: String,
        book: Node,
        meta: MutableMap<String, Any?>,
        volumes: List<BookVolume>,
        chapterVolumes: Map<String, Int>
    ): List<BookVolume> {
        val now = System.currentTimeMillis()
        val normalized = VolumeHelper.normalizeVolumes(volumes, chapterVolumes)
        meta["volumes"] = normalized.map {
            linkedMapOf<String, Any?>("number" to it.number, "title" to it.title)
        }
        if (chapterVolumes.isEmpty()) {
            meta.remove("chapterVolumes")
        } else {
            meta["chapterVolumes"] = chapterVolumes.toSortedMap()
        }
        meta["updatedAt"] = now
        writeText(book, BOOK_META_FILE, gson.toJson(meta), "application/json")
        val volumesJson = VolumeHelper.serializeVolumesToJson(normalized)
        db.dao().getNotebookById(notebookId)?.let { existing ->
            db.dao().updateNotebook(existing.copy(volumesJson = volumesJson, updatedAt = now))
        }
        return normalized
    }

    suspend fun createVolume(
        notebookId: String,
        title: String? = null
    ): BookVolume? = withContext(Dispatchers.IO) {
        mutex.withLock {
            val book = findBook(notebookId) ?: return@withLock null
            val metaNode = findChild(book, BOOK_META_FILE)
            val meta = metaNode?.let { readText(it) }?.let { readMetaMap(it) } ?: linkedMapOf()
            val chapterVolumes = VolumeHelper.parseChapterVolumesFromAny(meta["chapterVolumes"])
            val currentVolumes = VolumeHelper.normalizeVolumes(
                VolumeHelper.parseVolumesFromAny(meta["volumes"]),
                chapterVolumes
            )
            val nextNumber = VolumeHelper.nextVolumeNumber(currentVolumes)
            val finalTitle = title?.trim()?.takeIf { it.isNotEmpty() }
                ?: VolumeHelper.defaultTitle(nextNumber)
            val created = BookVolume(nextNumber, finalTitle)
            writeVolumesMetaLocked(
                notebookId = notebookId,
                book = book,
                meta = meta,
                volumes = currentVolumes + created,
                chapterVolumes = chapterVolumes
            )
            activityLogs?.log("ADD", "${bookPathPrefix(notebookId)}/$finalTitle")
            created
        }
    }

    suspend fun renameVolume(
        notebookId: String,
        volumeNumber: Int,
        newTitle: String
    ): Boolean = withContext(Dispatchers.IO) {
        mutex.withLock {
            val cleanTitle = newTitle.trim()
            if (cleanTitle.isEmpty()) return@withLock false
            val book = findBook(notebookId) ?: return@withLock false
            val metaNode = findChild(book, BOOK_META_FILE)
            val meta = metaNode?.let { readText(it) }?.let { readMetaMap(it) } ?: linkedMapOf()
            val chapterVolumes = VolumeHelper.parseChapterVolumesFromAny(meta["chapterVolumes"])
            val currentVolumes = VolumeHelper.normalizeVolumes(
                VolumeHelper.parseVolumesFromAny(meta["volumes"]),
                chapterVolumes
            )
            if (currentVolumes.none { it.number == volumeNumber }) return@withLock false
            val updated = currentVolumes.map { vol ->
                if (vol.number == volumeNumber) vol.copy(title = cleanTitle) else vol
            }
            writeVolumesMetaLocked(notebookId, book, meta, updated, chapterVolumes)
            true
        }
    }

    /**
     * Deletes [volumeNumber] and reassigns any chapters inside it to the
     * nearest remaining volume. Always keeps at least one volume in the book.
     */
    suspend fun deleteVolume(
        notebookId: String,
        volumeNumber: Int
    ): Int? = withContext(Dispatchers.IO) {
        mutex.withLock {
            val book = findBook(notebookId) ?: return@withLock null
            val metaNode = findChild(book, BOOK_META_FILE)
            val meta = metaNode?.let { readText(it) }?.let { readMetaMap(it) } ?: linkedMapOf()
            val chapterVolumes = VolumeHelper.parseChapterVolumesFromAny(meta["chapterVolumes"]).toMutableMap()
            val currentVolumes = VolumeHelper.normalizeVolumes(
                VolumeHelper.parseVolumesFromAny(meta["volumes"]),
                chapterVolumes
            )
            val fallbackVolume = VolumeHelper.fallbackVolumeAfterDelete(currentVolumes, volumeNumber)
                ?: return@withLock null
            val deletedTitle = currentVolumes.find { it.number == volumeNumber }?.title
                ?: VolumeHelper.defaultTitle(volumeNumber)

            val topLevelPages = db.dao().getPagesForNotebook(notebookId).filter { it.parentId == null }
            for (page in topLevelPages) {
                if (page.volume == volumeNumber) {
                    if (fallbackVolume == 1 && currentVolumes.none { it.number != volumeNumber && it.number != 1 }) {
                        chapterVolumes.remove(page.id)
                    } else {
                        chapterVolumes[page.id] = fallbackVolume
                    }
                }
            }
            val iter = chapterVolumes.entries.iterator()
            while (iter.hasNext()) {
                val entry = iter.next()
                if (entry.value == volumeNumber) {
                    if (fallbackVolume == 1 && currentVolumes.none { it.number != volumeNumber && it.number != 1 }) {
                        iter.remove()
                    } else {
                        entry.setValue(fallbackVolume)
                    }
                }
            }

            val remaining = currentVolumes.filterNot { it.number == volumeNumber }
            writeVolumesMetaLocked(notebookId, book, meta, remaining, chapterVolumes)
            db.dao().reassignPagesVolume(notebookId, volumeNumber, fallbackVolume)
            activityLogs?.log("DELETE", "${bookPathPrefix(notebookId)}/$deletedTitle")
            fallbackVolume
        }
    }

    suspend fun moveChapterToVolume(
        notebookId: String,
        pageId: String,
        targetVolume: Int
    ): Boolean = withContext(Dispatchers.IO) {
        mutex.withLock {
            if (targetVolume < 1) return@withLock false
            val book = findBook(notebookId) ?: return@withLock false
            val metaNode = findChild(book, BOOK_META_FILE)
            val meta = metaNode?.let { readText(it) }?.let { readMetaMap(it) } ?: linkedMapOf()
            val chapterVolumes = VolumeHelper.parseChapterVolumesFromAny(meta["chapterVolumes"]).toMutableMap()
            val currentVolumes = VolumeHelper.normalizeVolumes(
                VolumeHelper.parseVolumesFromAny(meta["volumes"]),
                chapterVolumes
            )
            if (targetVolume == 1 && currentVolumes.none { it.number != 1 }) {
                chapterVolumes.remove(pageId)
            } else {
                chapterVolumes[pageId] = targetVolume
            }
            val updatedVolumes = VolumeHelper.normalizeVolumes(currentVolumes, chapterVolumes)
            writeVolumesMetaLocked(notebookId, book, meta, updatedVolumes, chapterVolumes)
            db.dao().updatePageVolume(notebookId, pageId, targetVolume)
            true
        }
    }

    /**
     * Reorders the top-level chapters of a notebook to match [reorderedPageIds].
     * Files are renamed with a fresh numeric prefix (01_, 02_, ...) and the
     * persisted page positions are updated so both disk and database agree.
     */
    suspend fun reorderChapters(notebookId: String, reorderedPageIds: List<String>) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val book = findBook(notebookId) ?: return@withLock
            val chaptersDir = findChild(book, CHAPTERS_DIR) ?: book
            val allFiles = listChildren(chaptersDir).filter {
                !it.isDirectory && it.name.endsWith(".md", ignoreCase = true) && !it.name.equals(BOOK_META_FILE, ignoreCase = true)
            }

            // Map each page id to its on-disk node. Chapter files are named
            // "<index>_<chapterId>_<title>.md", so prefer matching the chapter
            // id segment before falling back to a plain contains() check.
            val chapterIdRegex = Regex("""^\d+_([a-zA-Z0-9\-]+)_""")
            val matchedNodes = reorderedPageIds.mapNotNull { id ->
                allFiles.firstOrNull { node ->
                    chapterIdRegex.find(node.name)?.groupValues?.get(1) == id ||
                        node.name.contains("_$id") ||
                        pageId(notebookId, node.name) == id
                }
            }

            val timestamp = System.currentTimeMillis()

            // 1. Rename to temporary names to prevent collisions during swaps.
            val tempNodes = matchedNodes.mapIndexed { idx, node ->
                val tempName = "${node.name}.tmp_${timestamp}_$idx"
                if (node.file != null) {
                    val dest = File(node.file.parentFile, tempName)
                    node.file.renameTo(dest)
                    Node(tempName, file = dest, isDirectory = false)
                } else if (node.doc != null) {
                    node.doc.renameTo(tempName)
                    Node(tempName, doc = node.doc, isDirectory = false)
                } else {
                    node
                }
            }

            // 2. Rename each node to its new indexed sequence: 01_..., 02_...
            val chapterPrefixRegex = Regex("""^0*\d+_?""")
            tempNodes.forEachIndexed { idx, node ->
                val originalCleanName = node.name
                    .substringBefore(".tmp_${timestamp}_$idx")
                    .replace(chapterPrefixRegex, "")
                val finalName = String.format(Locale.ROOT, "%02d_%s", idx + 1, originalCleanName)
                if (node.file != null) {
                    val dest = File(node.file.parentFile, finalName)
                    node.file.renameTo(dest)
                } else if (node.doc != null) {
                    node.doc.renameTo(finalName)
                }
            }

            // 3. Update database positions so the UI order matches the disk.
            val existingPages = db.dao().getPagesForNotebook(notebookId)
            var nextPosition = reorderedPageIds.size
            val updatedPages = existingPages.map { page ->
                if (page.parentId != null) {
                    page
                } else {
                    val newPosition = reorderedPageIds.indexOf(page.id)
                    if (newPosition != -1) {
                        page.copy(position = newPosition)
                    } else {
                        // Chapter not included in the request keeps its relative
                        // order but is pushed after the reordered chapters.
                        page.copy(position = nextPosition++)
                    }
                }
            }
            db.dao().upsertPages(updatedPages)
            touchBookMeta(book)
        }
    }

    suspend fun scanOrphanSubpages(): List<OrphanScanResult> = withContext(Dispatchers.IO) {
        mutex.withLock {
            val root = activeRootLocked() ?: return@withLock emptyList()
            val books = listChildren(root).filter { it.isDirectory && !it.name.startsWith(".") }
            val results = mutableListOf<OrphanScanResult>()

            for (bookNode in books) {
                val bookId = bookIdOf(bookNode)
                val subpagesDir = findChild(bookNode, SUBPAGES_DIR) ?: continue
                val subpageFiles = listChildren(subpagesDir).filter { !it.isDirectory && it.name.endsWith(".md", ignoreCase = true) }
                if (subpageFiles.isEmpty()) continue

                val chaptersDir = findChild(bookNode, CHAPTERS_DIR) ?: bookNode
                val chapterFiles = listChildren(chaptersDir).filter { !it.isDirectory && it.name.endsWith(".md", ignoreCase = true) }
                val allChapterTexts = chapterFiles.mapNotNull { readText(it) }
                val allSubpageTexts = subpageFiles.associate { it.name.removeSuffix(".md") to (readText(it) ?: "") }

                val orphans = mutableListOf<String>()
                for (subpage in subpageFiles) {
                    val pageId = subpage.name.removeSuffix(".md")
                    val linkTarget = "kepler-page://$pageId"
                    val foundInChapters = allChapterTexts.any { it.contains(linkTarget) }
                    val foundInSiblings = allSubpageTexts.entries.any { it.key != pageId && it.value.contains(linkTarget) }

                    if (!foundInChapters && !foundInSiblings) {
                        orphans.add(pageId)
                    }
                }

                if (orphans.isNotEmpty()) {
                    val metaTitle = findChild(bookNode, BOOK_META_FILE)?.let { readText(it) }?.let {
                        try { (gson.fromJson(it, Map::class.java)["title"] as? String) } catch (_: Exception) { null }
                    } ?: bookNode.name
                    results.add(OrphanScanResult(bookId, metaTitle, orphans))
                }
            }
            results
        }
    }

    suspend fun deleteOrphanSubpages(bookId: String, orphanIds: List<String>) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val book = findBook(bookId) ?: return@withLock
            val subpagesDir = findChild(book, SUBPAGES_DIR) ?: return@withLock
            val prefix = bookPathPrefix(bookId)
            for (id in orphanIds) {
                val title = db.dao().getPageById(bookId, id)?.title ?: id
                findChild(subpagesDir, "$id.md")?.let { deleteNode(it) }
                db.dao().deletePageAndChildren(bookId, id)
                activityLogs?.log("DELETE", "$prefix/$title")
            }
            touchBookMeta(book)
        }
    }

    suspend fun createBook(
        title: String,
        description: String,
        tags: String,
        preset: String,
        coverImage: String?
    ): NotebookEntity? = withContext(Dispatchers.IO) {
        mutex.withLock {
            val ws = getActiveWorkspaceLocked() ?: return@withLock null
            val root = activeRootLocked() ?: return@withLock null
            val folderName = uniqueBookFolderName(root, title)
            val book = createDirectory(root, folderName) ?: return@withLock null
            val chaptersDir = createDirectory(book, CHAPTERS_DIR) ?: book
            createDirectory(book, SUBPAGES_DIR)
            createDirectory(book, VISUALS_DIR)

            val bookId = "book-" + UUID.randomUUID().toString().take(8)
            val now = System.currentTimeMillis()
            val diskCover = persistCoverOnDisk(book, coverImage)
            val dbCover = dbCoverForBook(bookId, book, diskCover, coverImage)
            val defaultVolumes = VolumeHelper.DEFAULT_VOLUMES
            val meta = linkedMapOf<String, Any?>(
                "id" to bookId,
                "title" to title,
                "description" to description,
                "coverPreset" to preset,
                "coverImage" to diskCover,
                "showTitleOnCover" to true,
                "tags" to tags.split(",").map { it.trim() }.filter { it.isNotEmpty() },
                "isPinned" to false,
                "volumes" to defaultVolumes.map {
                    linkedMapOf<String, Any?>("number" to it.number, "title" to it.title)
                },
                "createdAt" to now,
                "updatedAt" to now
            )
            writeText(book, BOOK_META_FILE, gson.toJson(meta), "application/json")
            val chId = "ch-" + UUID.randomUUID().toString().take(4)
            val chapterName = chapterFileName(1, chId, "Introduction")
            val chapterContent = "# $title\n\nWelcome to your notebook.\n"
            writeText(chaptersDir, chapterName, chapterContent, "text/markdown")

            val notebook = NotebookEntity(
                id = bookId,
                workspaceId = ws.id,
                title = title,
                description = description,
                ownerSub = "local_vault",
                visibility = "public",
                coverPreset = preset,
                coverImage = dbCover,
                showTitleOnCover = true,
                tagsCsv = tags,
                createdAt = now,
                updatedAt = now,
                notesUpdatedAt = now,
                volumesJson = VolumeHelper.serializeVolumesToJson(defaultVolumes)
            )
            db.dao().upsertNotebook(notebook)
            db.dao().upsertPage(
                PageEntity(
                    id = chId,
                    notebookId = bookId,
                    title = "Introduction",
                    notes = chapterContent,
                    position = 0,
                    volume = 1
                )
            )
            activityLogs?.log("ADD", "${ws.name}/$title")
            notebook
        }
    }

    suspend fun deleteBook(notebookId: String) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val logTarget = bookPathPrefix(notebookId)
            findBook(notebookId)?.let { deleteNode(it) }
            pageTags?.deleteTagsForBook(notebookId)
            db.dao().deleteNotebookCascade(notebookId)
            activityLogs?.log("DELETE", logTarget)
        }
    }

    /**
     * Decodes a data URI (base64 or utf8) or raw SVG markup into raw bytes.
     * Returns null for remote URLs or unparseable input.
     */
    private fun decodeCoverBytes(value: String?): ByteArray? {
        val trimmed = value?.trim().orEmpty()
        if (trimmed.isEmpty()) return null
        if (trimmed.startsWith("data:", ignoreCase = true)) {
            val comma = trimmed.indexOf(',')
            if (comma < 0) return null
            val header = trimmed.substring(0, comma)
            val payload = trimmed.substring(comma + 1)
            return try {
                if (header.contains(";base64", ignoreCase = true)) {
                    android.util.Base64.decode(payload, android.util.Base64.DEFAULT)
                } else {
                    Uri.decode(payload).toByteArray(Charsets.UTF_8)
                }
            } catch (_: Exception) {
                null
            }
        }
        if (trimmed.startsWith("file://", ignoreCase = true)) {
            return try {
                val path = Uri.parse(trimmed).path
                if (path.isNullOrBlank()) null else {
                    val file = File(path)
                    if (file.exists() && file.canRead()) file.readBytes() else null
                }
            } catch (_: Exception) {
                null
            }
        }
        if (trimmed.startsWith("<svg", ignoreCase = true) ||
            trimmed.startsWith("<?xml", ignoreCase = true)
        ) {
            return trimmed.toByteArray(Charsets.UTF_8)
        }
        return null
    }

    /**
     * Persists a cover to the shared `book.cover` file when it is binary/vector
     * data, so book.json never carries a giant base64 blob. Remote URLs are kept
     * as-is, and a null cover removes the on-disk image. Returns the value to
     * store in book.json (`book.cover`, a URL, or null).
     */
    private fun persistCoverOnDisk(book: Node, coverImage: String?): Any? {
        val trimmed = coverImage?.trim().orEmpty()
        if (trimmed.isEmpty()) {
            findChild(book, BOOK_COVER_FILE)?.let { deleteNode(it) }
            return null
        }
        if (trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true)
        ) {
            return trimmed
        }
        val bytes = decodeCoverBytes(trimmed)
        if (bytes != null && writeBinary(book, BOOK_COVER_FILE, bytes)) {
            return BOOK_COVER_FILE
        }
        return trimmed
    }

    suspend fun updateBookConfig(
        notebook: NotebookEntity,
        title: String,
        description: String,
        tags: String,
        preset: String,
        coverImage: String?,
        showTitleOnCover: Boolean
    ) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val book = findBook(notebook.id) ?: return@withLock
            val now = System.currentTimeMillis()
            val meta = findChild(book, BOOK_META_FILE)
                ?.let { readText(it) }
                ?.let { readMetaMap(it) }
                ?: linkedMapOf()
            val diskCover = persistCoverOnDisk(book, coverImage)
            val dbCover = dbCoverForBook(notebook.id, book, diskCover, coverImage)
            meta["id"] = notebook.id
            meta["title"] = title
            meta["description"] = description
            meta["coverPreset"] = preset
            meta["coverImage"] = diskCover
            meta["showTitleOnCover"] = showTitleOnCover
            meta["tags"] = tags.split(",").map { it.trim() }.filter { it.isNotEmpty() }
            meta["updatedAt"] = now
            writeText(book, BOOK_META_FILE, gson.toJson(meta), "application/json")
            val updated = notebook.copy(
                title = title,
                description = description,
                tagsCsv = tags,
                coverPreset = preset,
                coverImage = dbCover,
                showTitleOnCover = showTitleOnCover,
                updatedAt = now
            )
            // Use updateNotebook to prevent SQLite OnConflictStrategy.REPLACE from
            // deleting the notebook row and triggering ON DELETE CASCADE on child pages.
            db.dao().updateNotebook(updated)
            if (db.dao().getNotebookById(notebook.id) == null) {
                db.dao().upsertNotebook(updated)
            }
        }
    }

    private fun touchBookMeta(book: Node) {
        val metaNode = findChild(book, BOOK_META_FILE) ?: return
        val raw = readText(metaNode) ?: return
        try {
            val type = object : TypeToken<MutableMap<String, Any?>>() {}.type
            val map: MutableMap<String, Any?> = gson.fromJson(raw, type)
            map["updatedAt"] = System.currentTimeMillis()
            writeText(book, BOOK_META_FILE, gson.toJson(map), "application/json")
        } catch (_: Exception) {}
    }

    // ------------------------------------------------- opened / default views

    suspend fun touchBookOpened(notebookId: String) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val now = System.currentTimeMillis()
            val book = findBook(notebookId)
            if (book != null) {
                val metaNode = findChild(book, BOOK_META_FILE)
                val raw = metaNode?.let { readText(it) }
                val map = raw?.let { readMetaMap(it) } ?: linkedMapOf()
                map["lastOpenedAt"] = now
                writeText(book, BOOK_META_FILE, gson.toJson(map), "application/json")
            }
            val existing = db.dao().getNotebookById(notebookId)
            if (existing != null) {
                db.dao().updateNotebook(existing.copy(lastOpenedAt = now))
            }
        }
    }

    suspend fun setChapterDefaultView(notebookId: String, pageId: String, view: String) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val normalized = when (view) {
                "editor_full", "split", "companion_full" -> view
                else -> return@withLock
            }
            val book = findBook(notebookId) ?: return@withLock
            val metaNode = findChild(book, BOOK_META_FILE)
            val raw = metaNode?.let { readText(it) }
            val map = raw?.let { readMetaMap(it) } ?: linkedMapOf()
            @Suppress("UNCHECKED_CAST")
            val views = (map["chapterDefaultViews"] as? Map<String, Any?>)?.toMutableMap()
                ?: linkedMapOf<String, Any?>()
            if (normalized == "split") views.remove(pageId) else views[pageId] = normalized
            map["chapterDefaultViews"] = views
            writeText(book, BOOK_META_FILE, gson.toJson(map), "application/json")
            val existing = db.dao().getNotebookById(notebookId)
            if (existing != null) {
                db.dao().updateNotebook(existing.copy(chapterDefaultViewsJson = gson.toJson(views)))
            }
        }
    }

    // ------------------------------------------------------------ questions

    suspend fun saveQuestions(notebookId: String, questions: List<QuestionEntity>) =
        withContext(Dispatchers.IO) {
            mutex.withLock {
                val book = findBook(notebookId) ?: return@withLock
                val payload = questions.sortedBy { it.position }.map {
                    mapOf(
                        "id" to it.id,
                        "title" to it.title,
                        "answer" to it.answer,
                        "position" to it.position
                    )
                }
                writeText(book, QUESTIONS_FILE, gson.toJson(payload), "application/json")
                touchBookMeta(book)
            }
        }

    // -------------------------------------------------------------- visuals

    suspend fun saveChapterVisual(
        notebookId: String,
        chapterIndex1Based: Int,
        visualTitle: String,
        htmlContent: String
    ): CanvasEntity? = withContext(Dispatchers.IO) {
        mutex.withLock {
            val book = findBook(notebookId) ?: return@withLock null
            val visuals = findChild(book, VISUALS_DIR) ?: createDirectory(book, VISUALS_DIR)
                ?: return@withLock null

            val safeTitle = visualTitle.lowercase().replace(Regex("[^a-z0-9]+"), "_")
            val fileName = String.format("%02d_%s.html", chapterIndex1Based, safeTitle)
            val isNewVisual = findChild(visuals, fileName) == null

            if (!writeText(visuals, fileName, htmlContent, "text/html")) return@withLock null
            touchBookMeta(book)
            val resolvedTitle = visualTitle.ifBlank { "Companion Visual" }
            if (isNewVisual) {
                activityLogs?.log("ADD", "${bookPathPrefix(notebookId)}/$resolvedTitle")
            }

            CanvasEntity(
                id = canvasId(notebookId, fileName),
                notebookId = notebookId,
                kind = "html",
                title = visualTitle.ifBlank { "Companion Visual" },
                payloadJson = htmlContent,
                assignedChapter = chapterIndex1Based
            )
        }
    }

    suspend fun deleteCanvas(notebookId: String, canvasId: String) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val book = findBook(notebookId) ?: return@withLock
            val visuals = findChild(book, VISUALS_DIR) ?: return@withLock
            val prefix = bookPathPrefix(notebookId)
            listChildren(visuals)
                .firstOrNull { !it.isDirectory && canvasId(notebookId, it.name) == canvasId }
                ?.let { node ->
                    val title = visualTitle(node.name)
                    deleteNode(node)
                    touchBookMeta(book)
                    activityLogs?.log("DELETE", "$prefix/$title")
                }
        }
    }

    // ---------------------------------------------------------- import/export

    suspend fun importBook(imported: ImportedBook) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val ws = getActiveWorkspaceLocked() ?: return@withLock
            val root = activeRootLocked() ?: return@withLock
            val folderName = uniqueBookFolderName(root, imported.title)
            val book = createDirectory(root, folderName) ?: return@withLock
            val now = System.currentTimeMillis()
            val diskCover = persistCoverOnDisk(book, imported.coverImage)
            val meta = linkedMapOf<String, Any?>(
                "id" to imported.id,
                "title" to imported.title,
                "description" to imported.description,
                "coverPreset" to imported.coverPreset,
                "coverImage" to diskCover,
                "tags" to imported.tagsCsv.split(",").map { it.trim() }.filter { it.isNotEmpty() },
                "isPinned" to false,
                "showTitleOnCover" to true,
                "createdAt" to now,
                "updatedAt" to now
            )
            writeText(book, BOOK_META_FILE, gson.toJson(meta), "application/json")

            imported.pages.sortedBy { it.position }.forEachIndexed { idx, page ->
                writeText(
                    book,
                    chapterFileName(idx + 1, page.title),
                    page.notes,
                    "text/markdown"
                )
            }

            if (imported.questions.isNotEmpty()) {
                val payload = imported.questions.sortedBy { it.position }.map {
                    mapOf(
                        "id" to it.id,
                        "title" to it.title,
                        "answer" to it.answer,
                        "position" to it.position
                    )
                }
                writeText(book, QUESTIONS_FILE, gson.toJson(payload), "application/json")
            }

            if (imported.canvases.isNotEmpty()) {
                val visuals = createDirectory(book, VISUALS_DIR)
                if (visuals != null) {
                    imported.canvases.forEachIndexed { idx, canvas ->
                        val ext = if (canvas.kind == "html") "html" else "json"
                        val name = String.format("%02d_%s.%s", canvas.assignedChapter, safeFileName(canvas.title), ext)
                        writeText(visuals, name, canvas.payloadJson, if (ext == "html") "text/html" else "application/json")
                    }
                }
            }
            activityLogs?.log("ADD", "${ws.name}/${imported.title}")
        }
        syncWorkspaceToLocalDatabase()
    }

    suspend fun exportToDownloads(): String = withContext(Dispatchers.IO) {
        val root = activeRoot()
            ?: throw IllegalStateException("No active workspace folder selected")

        val fileName = "kepler-workspace-${System.currentTimeMillis() / 1000}.zip"
        val outputStream: OutputStream = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                put(MediaStore.MediaColumns.MIME_TYPE, "application/zip")
                put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
            }
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: throw IllegalStateException("Could not create Downloads entry")
            resolver.openOutputStream(uri) ?: throw IllegalStateException("Cannot open output stream")
        } else {
            val downloads = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
                ?: context.filesDir
            if (!downloads.exists()) downloads.mkdirs()
            File(downloads, fileName).outputStream()
        }

        ZipOutputStream(outputStream).use { zip ->
            writeZipNode(root, zip, "")
        }
        fileName
    }

    private fun writeZipNode(parent: Node, zip: ZipOutputStream, prefix: String) {
        listChildren(parent).forEach { child ->
            if (child.isDirectory) {
                writeZipNode(child, zip, "$prefix${child.name}/")
            } else {
                val entryName = "$prefix${child.name}"
                zip.putNextEntry(ZipEntry(entryName))
                openNodeStream(child)?.use { input -> input.copyTo(zip) }
                zip.closeEntry()
            }
        }
    }

    private fun openNodeStream(node: Node): InputStream? = try {
        if (node.file != null) node.file.inputStream()
        else node.doc?.let { context.contentResolver.openInputStream(it.uri) }
    } catch (_: Exception) {
        null
    }

    // --------------------------------------------------------------- parsing

    // Gson decodes every JSON number as Double when reading into a raw map,
    // which would rewrite timestamps like 1794569634072 as 1.794569634072E12
    // and break strict int64 parsers (the desktop app). Normalize integral
    // numbers back to Long before any book.json rewrite.
    private fun normalizeJsonNumbers(value: Any?): Any? = when (value) {
        is Map<*, *> -> value.entries.associateTo(linkedMapOf<Any?, Any?>()) { (k, v) ->
            k to normalizeJsonNumbers(v)
        }
        is List<*> -> value.map { normalizeJsonNumbers(it) }
        is Double -> if (value.isFinite() && value == Math.rint(value) && Math.abs(value) < 9.0E18) {
            value.toLong()
        } else {
            value
        }
        is Float -> if (value.isFinite() && value.toDouble() == Math.rint(value.toDouble()) && Math.abs(value.toDouble()) < 9.0E18) {
            value.toLong()
        } else {
            value
        }
        else -> value
    }

    private fun readMetaMap(raw: String): MutableMap<String, Any?>? = try {
        val type = object : TypeToken<MutableMap<String, Any?>>() {}.type
        val parsed = gson.fromJson<MutableMap<String, Any?>>(raw, type)
        @Suppress("UNCHECKED_CAST")
        parsed?.let { normalizeJsonNumbers(it) as? MutableMap<String, Any?> }
    } catch (_: Exception) {
        null
    }

    private fun parseQuestions(raw: String, bookId: String): List<QuestionEntity> {
        return try {
            val type = object : TypeToken<List<Map<String, Any?>?>>() {}.type
            val list: List<Map<String, Any?>?> = gson.fromJson(raw, type) ?: emptyList()
            list.mapIndexedNotNull { idx, q ->
                if (q == null) return@mapIndexedNotNull null
                QuestionEntity(
                    id = (q["id"] as? String)?.takeIf { it.isNotBlank() } ?: "q-$bookId-$idx",
                    notebookId = bookId,
                    title = (q["title"] as? String) ?: "Question ${idx + 1}",
                    answer = (q["answer"] as? String) ?: "",
                    position = (q["position"] as? Number)?.toInt() ?: idx
                )
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun extractChapterTitle(content: String, fileName: String, idx: Int): String {
        for (line in content.lineSequence()) {
            val trimmed = line.trim()
            if (trimmed.isEmpty() || trimmed.startsWith("---")) continue
            if (trimmed.startsWith("#")) {
                return trimmed.trimStart('#', ' ', '\t').take(100)
            }
            return trimmed.take(100)
        }
        val clean = fileName.removeSuffix(".md").replace(Regex("^\\d+_[a-zA-Z0-9\\-]+_"), "").replace(Regex("^[0-9._\\-\\s]+"), "")
        return clean.ifEmpty { "Chapter ${idx + 1}" }.replace("_", " ")
    }

    private fun extractSubpageTitle(content: String, fallbackId: String): String {
        for (line in content.lineSequence()) {
            val trimmed = line.trim()
            if (trimmed.isEmpty() || trimmed.startsWith("---")) continue
            if (trimmed.startsWith("#")) {
                return trimmed.trimStart('#', ' ', '\t').take(100)
            }
            return trimmed.take(100)
        }
        return fallbackId
    }

    private fun visualTitle(fileName: String): String =
        stripNumericPrefix(fileName.substringBeforeLast('.'))
            .replace('_', ' ')
            .ifEmpty { "Companion Visual" }

    private fun stripNumericPrefix(name: String): String =
        name.replace(Regex("^[0-9._\\-\\s]+"), "").replace(Regex("[_\\-]+"), " ").trim()

    private fun chapterIndexFromName(name: String): Int? =
        Regex("^0*(\\d{1,3})(?=[_.\\s\\-]|$)").find(name)?.groupValues?.get(1)?.toIntOrNull()

    private fun derivedBookId(folderName: String): String =
        "book-" + UUID.nameUUIDFromBytes(folderName.toByteArray(Charsets.UTF_8)).toString().take(8)

    private fun pageId(bookId: String, fileName: String): String = "p-$bookId-$fileName"

    private fun canvasId(bookId: String, fileName: String): String = "c-$bookId-$fileName"

    private fun safeFileName(input: String): String =
        input.replace(Regex("[\\\\/:*?\"<>|]"), "_")
            .replace(Regex("\\s+"), " ")
            .trim()
            .take(60)
            .ifEmpty { "untitled" }

    private fun chapterFileName(index: Int, chId: String, title: String): String =
        String.format("%02d_%s_%s.md", index, chId, safeFileName(title).replace(" ", "_"))

    private fun chapterFileName(index: Int, title: String): String =
        chapterFileName(index, "ch-" + UUID.randomUUID().toString().take(4), title)

    private fun uniqueBookFolderName(root: Node, title: String): String {
        val base = safeFileName(title).ifEmpty { "New Book" }
        val existing = listChildren(root)
            .filter { it.isDirectory }
            .map { it.name.lowercase(Locale.ROOT) }
            .toHashSet()
        var candidate = base
        var counter = 2
        while (candidate.lowercase(Locale.ROOT) in existing) {
            candidate = "$base ($counter)"
            counter++
        }
        return candidate
    }

    private fun naturalCompare(a: String, b: String): Int {
        val regex = Regex("\\d+|\\D+")
        val aParts = regex.findAll(a).map { it.value }.toList()
        val bParts = regex.findAll(b).map { it.value }.toList()
        for (i in 0 until maxOf(aParts.size, bParts.size)) {
            val ap = aParts.getOrNull(i) ?: return -1
            val bp = bParts.getOrNull(i) ?: return 1
            val cmp = if (ap[0].isDigit() && bp[0].isDigit()) {
                ap.toLongOrNull()?.compareTo(bp.toLongOrNull() ?: 0) ?: ap.compareTo(bp)
            } else {
                ap.compareTo(bp, ignoreCase = true)
            }
            if (cmp != 0) return cmp
        }
        return 0
    }
}
