package com.esper.android.data.local

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import android.util.Base64
import androidx.room.withTransaction
import com.esper.android.data.model.BookVolume
import com.esper.android.data.model.CanvasEntity
import com.esper.android.data.model.NotebookEntity
import com.esper.android.data.model.PageEntity
import com.esper.android.data.model.PageTag
import com.esper.android.data.model.QuestionEntity
import com.esper.android.data.model.VolumeHelper
import com.esper.android.data.model.WorkspaceEntity
import com.google.gson.Gson
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Interop layer between Android's Room [EsperDatabase] and the single-file
 * Desktop SQLite format (`kepler.db`).
 *
 * Uses the exact same schema as `kepler-desktop/services/db.go`:
 *  - settings
 *  - workspaces
 *  - books
 *  - volumes
 *  - chapters
 *  - subpages
 *  - questions
 *  - visuals
 *  - activity_logs
 */
object KeplerSQLiteBridge {

    private val SQLITE_MAGIC = "SQLite format 3\u0000".toByteArray(Charsets.US_ASCII)

    private val REQUIRED_TABLES = listOf(
        "settings",
        "workspaces",
        "books",
        "volumes",
        "chapters",
        "subpages",
        "questions",
        "visuals",
        "activity_logs"
    )

    private val SCHEMA_STATEMENTS = listOf(
        """
        CREATE TABLE IF NOT EXISTS settings (
            key   TEXT PRIMARY KEY,
            value TEXT NOT NULL
        )
        """.trimIndent(),
        """
        CREATE TABLE IF NOT EXISTS workspaces (
            id         TEXT PRIMARY KEY,
            name       TEXT NOT NULL,
            position   INTEGER NOT NULL DEFAULT 0,
            created_at INTEGER NOT NULL,
            updated_at INTEGER NOT NULL
        )
        """.trimIndent(),
        """
        CREATE TABLE IF NOT EXISTS books (
            id                         TEXT PRIMARY KEY,
            workspace_id               TEXT NOT NULL REFERENCES workspaces(id) ON DELETE CASCADE,
            title                      TEXT NOT NULL,
            description                TEXT NOT NULL DEFAULT '',
            cover_preset               TEXT NOT NULL DEFAULT 'celestial',
            cover_blob                 BLOB,
            cover_mime                 TEXT,
            show_title_on_cover        INTEGER NOT NULL DEFAULT 1,
            tags_json                  TEXT NOT NULL DEFAULT '["General"]',
            is_pinned                  INTEGER NOT NULL DEFAULT 0,
            created_at                 INTEGER NOT NULL,
            updated_at                 INTEGER NOT NULL,
            last_opened_at             INTEGER NOT NULL DEFAULT 0,
            chapter_default_views_json TEXT NOT NULL DEFAULT '{}'
        )
        """.trimIndent(),
        "CREATE INDEX IF NOT EXISTS idx_books_workspace ON books(workspace_id)",
        """
        CREATE TABLE IF NOT EXISTS volumes (
            book_id TEXT NOT NULL REFERENCES books(id) ON DELETE CASCADE,
            number  INTEGER NOT NULL,
            title   TEXT NOT NULL,
            PRIMARY KEY (book_id, number)
        )
        """.trimIndent(),
        """
        CREATE TABLE IF NOT EXISTS chapters (
            book_id    TEXT NOT NULL REFERENCES books(id) ON DELETE CASCADE,
            file_name  TEXT NOT NULL,
            id         TEXT NOT NULL,
            title      TEXT NOT NULL,
            content    TEXT NOT NULL DEFAULT '',
            position   INTEGER NOT NULL DEFAULT 0,
            volume     INTEGER NOT NULL DEFAULT 1,
            updated_at INTEGER NOT NULL DEFAULT 0,
            PRIMARY KEY (book_id, file_name)
        )
        """.trimIndent(),
        "CREATE INDEX IF NOT EXISTS idx_chapters_book_pos ON chapters(book_id, position)",
        """
        CREATE TABLE IF NOT EXISTS subpages (
            book_id    TEXT NOT NULL REFERENCES books(id) ON DELETE CASCADE,
            id         TEXT NOT NULL,
            file_name  TEXT NOT NULL,
            title      TEXT NOT NULL,
            content    TEXT NOT NULL DEFAULT '',
            updated_at INTEGER NOT NULL DEFAULT 0,
            PRIMARY KEY (book_id, id)
        )
        """.trimIndent(),
        """
        CREATE TABLE IF NOT EXISTS questions (
            book_id  TEXT NOT NULL REFERENCES books(id) ON DELETE CASCADE,
            id       TEXT NOT NULL,
            title    TEXT NOT NULL,
            answer   TEXT NOT NULL DEFAULT '',
            position INTEGER NOT NULL DEFAULT 0,
            PRIMARY KEY (book_id, id)
        )
        """.trimIndent(),
        "CREATE INDEX IF NOT EXISTS idx_questions_book_pos ON questions(book_id, position)",
        """
        CREATE TABLE IF NOT EXISTS visuals (
            book_id          TEXT NOT NULL REFERENCES books(id) ON DELETE CASCADE,
            file_name        TEXT NOT NULL,
            title            TEXT NOT NULL,
            kind             TEXT NOT NULL DEFAULT 'html',
            assigned_chapter INTEGER NOT NULL DEFAULT 1,
            content          TEXT NOT NULL DEFAULT '',
            updated_at       INTEGER NOT NULL DEFAULT 0,
            PRIMARY KEY (book_id, file_name)
        )
        """.trimIndent(),
        "CREATE INDEX IF NOT EXISTS idx_visuals_book ON visuals(book_id)",
        """
        CREATE TABLE IF NOT EXISTS activity_logs (
            id          INTEGER PRIMARY KEY AUTOINCREMENT,
            action      TEXT NOT NULL,
            target_path TEXT NOT NULL,
            created_at  INTEGER NOT NULL
        )
        """.trimIndent(),
        """
        CREATE TABLE IF NOT EXISTS page_tags (
            id             TEXT PRIMARY KEY,
            book_id        TEXT NOT NULL REFERENCES books(id) ON DELETE CASCADE,
            item_id        TEXT NOT NULL,
            item_kind      TEXT NOT NULL DEFAULT 'chapter',
            emoji          TEXT NOT NULL DEFAULT '',
            color          TEXT NOT NULL DEFAULT 'indigo',
            keywords_json  TEXT NOT NULL DEFAULT '[]',
            sentences_json TEXT NOT NULL DEFAULT '[]',
            updated_at     INTEGER NOT NULL DEFAULT 0
        )
        """.trimIndent(),
        "CREATE INDEX IF NOT EXISTS idx_page_tags_book_item ON page_tags(book_id, item_id)"
    )

    private val gson = Gson()

    data class ImportResult(
        val rootName: String,
        val activeWorkspaceId: String,
        val workspaces: Int,
        val books: Int,
        val chapters: Int,
        val subpages: Int,
        val questions: Int,
        val visuals: Int,
        val logs: Int
    )

    fun hasSQLiteHeader(file: File): Boolean {
        if (!file.exists() || !file.isFile || file.length() < SQLITE_MAGIC.size) return false
        return try {
            FileInputStream(file).use { input ->
                val buf = ByteArray(SQLITE_MAGIC.size)
                var read = 0
                while (read < buf.size) {
                    val n = input.read(buf, read, buf.size - read)
                    if (n <= 0) return false
                    read += n
                }
                buf.contentEquals(SQLITE_MAGIC)
            }
        } catch (_: Exception) {
            false
        }
    }

    fun validateSQLiteFile(file: File) {
        if (!hasSQLiteHeader(file)) {
            throw IOException("File is not a valid SQLite 3 database.")
        }
        val probe = SQLiteDatabase.openDatabase(
            file.absolutePath,
            null,
            SQLiteDatabase.OPEN_READONLY
        )
        try {
            probe.rawQuery("PRAGMA quick_check;", null).use { c ->
                val ok = c.moveToFirst() && c.getString(0).equals("ok", ignoreCase = true)
                if (!ok) {
                    val msg = if (c.count > 0) c.getString(0) else "unknown error"
                    throw IOException("Database integrity check failed: $msg")
                }
            }
            val present = mutableSetOf<String>()
            probe.rawQuery("SELECT name FROM sqlite_master WHERE type = 'table'", null).use { c ->
                while (c.moveToNext()) {
                    present.add(c.getString(0))
                }
            }
            for (required in REQUIRED_TABLES) {
                if (required !in present) {
                    throw IOException("Missing required table \"$required\" in database.")
                }
            }
        } finally {
            probe.close()
        }
    }

    fun getDatabaseSizeBytes(
        context: Context,
        dbName: String = "kepler_offline.db",
        coverImages: Collection<String?>? = null
    ): Long {
        val mainFile = context.getDatabasePath(dbName)
        var total = 0L
        for (suffix in listOf("", "-wal", "-shm")) {
            val f = File(mainFile.absolutePath + suffix)
            if (f.exists() && f.isFile) {
                total += f.length()
            }
        }

        // Cover images synced from disk are cached as separate .cover files
        // under filesDir/covers (inline data: URIs already live inside the DB).
        if (coverImages != null) {
            val seenPaths = HashSet<String>()
            for (raw in coverImages) {
                val uri = raw?.trim().orEmpty()
                if (!uri.startsWith("file://", ignoreCase = true)) continue
                val path = try {
                    Uri.parse(uri).path
                } catch (_: Exception) {
                    uri.substring(7)
                } ?: continue
                if (path.isBlank() || !seenPaths.add(path)) continue
                val imgFile = File(path)
                if (imgFile.exists() && imgFile.isFile) {
                    total += imgFile.length()
                }
            }
        } else {
            val coversDir = File(context.filesDir, "covers")
            if (coversDir.exists() && coversDir.isDirectory) {
                coversDir.walkTopDown().forEach { f ->
                    if (f.isFile) total += f.length()
                }
            }
        }
        return total
    }

    suspend fun exportToSQLiteFile(
        esperDb: EsperDatabase,
        logStore: ActivityLogStore?,
        rootName: String,
        activeWorkspaceId: String,
        destFile: File,
        pageTagStore: PageTagStore? = null
    ): Int {
        destFile.parentFile?.mkdirs()
        if (destFile.exists()) destFile.delete()
        File(destFile.absolutePath + "-wal").delete()
        File(destFile.absolutePath + "-shm").delete()

        val dao = esperDb.dao()
        val workspaces = dao.getAllWorkspaces()
        val now = System.currentTimeMillis()
        var chapterCount = 0
        val exportedBookIds = mutableSetOf<String>()

        val outDb = SQLiteDatabase.openOrCreateDatabase(destFile, null)
        try {
            outDb.setForeignKeyConstraintsEnabled(true)
            for (stmt in SCHEMA_STATEMENTS) {
                outDb.execSQL(stmt)
            }
            outDb.beginTransaction()
            try {
                fun putSetting(k: String, v: String) {
                    val cv = ContentValues().apply {
                        put("key", k)
                        put("value", v)
                    }
                    outDb.insertWithOnConflict("settings", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
                }
                putSetting("root_name", rootName.ifBlank { "Kepler-Main" })
                putSetting("active_workspace_id", activeWorkspaceId)

                workspaces.forEachIndexed { wsIdx, ws ->
                    val wsCv = ContentValues().apply {
                        put("id", ws.id)
                        put("name", ws.name)
                        put("position", wsIdx)
                        put("created_at", ws.lastAccessedAt.takeIf { it > 0 } ?: now)
                        put("updated_at", ws.lastAccessedAt.takeIf { it > 0 } ?: now)
                    }
                    outDb.insertWithOnConflict("workspaces", null, wsCv, SQLiteDatabase.CONFLICT_REPLACE)

                    val books = dao.getNotebooksByWorkspace(ws.id)
                    for (nb in books) {
                        val details = dao.getNotebookDetails(nb.id) ?: continue
                        val (coverBlob, coverMime) = decodeCoverData(nb.coverImage)
                        val tags = nb.tagsCsv.split(",")
                            .map { it.trim() }
                            .filter { it.isNotEmpty() }
                            .ifEmpty { listOf("General") }
                        val bCv = ContentValues().apply {
                            put("id", nb.id)
                            put("workspace_id", ws.id)
                            put("title", nb.title)
                            put("description", nb.description)
                            put("cover_preset", nb.coverPreset.ifBlank { "celestial" })
                            if (coverBlob != null) {
                                put("cover_blob", coverBlob)
                                put("cover_mime", coverMime)
                            } else {
                                putNull("cover_blob")
                                putNull("cover_mime")
                            }
                            put("show_title_on_cover", if (nb.showTitleOnCover) 1 else 0)
                            put("tags_json", gson.toJson(tags))
                            put("is_pinned", 0)
                            put("created_at", nb.createdAt)
                            put("updated_at", nb.updatedAt)
                            put("last_opened_at", nb.lastOpenedAt)
                            put("chapter_default_views_json", nb.chapterDefaultViewsJson.ifBlank { "{}" })
                        }
                        outDb.insertWithOnConflict("books", null, bCv, SQLiteDatabase.CONFLICT_REPLACE)
                        exportedBookIds.add(nb.id)

                        val volumes = try {
                            gson.fromJson(nb.volumesJson, Array<BookVolume>::class.java)?.toList()
                        } catch (_: Exception) {
                            null
                        }.orEmpty().ifEmpty {
                            listOf(BookVolume(1, "Volume 1"))
                        }
                        for (v in volumes) {
                            val vCv = ContentValues().apply {
                                put("book_id", nb.id)
                                put("number", v.number)
                                put("title", v.title)
                            }
                            outDb.insertWithOnConflict("volumes", null, vCv, SQLiteDatabase.CONFLICT_REPLACE)
                        }

                        val chapters = details.pages.filter { it.parentId == null }.sortedBy { it.position }
                        val subpages = details.pages.filter { it.parentId != null }

                        chapters.forEachIndexed { idx, ch ->
                            val fileName = "${(idx + 1).toString().padStart(2, '0')}_${ch.id}.md"
                            val chCv = ContentValues().apply {
                                put("book_id", nb.id)
                                put("file_name", fileName)
                                put("id", ch.id)
                                put("title", ch.title)
                                put("content", ch.notes)
                                put("position", ch.position)
                                put("volume", ch.volume.coerceAtLeast(1))
                                put("updated_at", nb.updatedAt)
                            }
                            outDb.insertWithOnConflict("chapters", null, chCv, SQLiteDatabase.CONFLICT_REPLACE)
                            chapterCount++
                        }

                        for (sp in subpages) {
                            val spCv = ContentValues().apply {
                                put("book_id", nb.id)
                                put("id", sp.id)
                                put("file_name", "${sp.id}.md")
                                put("title", sp.title)
                                put("content", sp.notes)
                                put("updated_at", nb.updatedAt)
                            }
                            outDb.insertWithOnConflict("subpages", null, spCv, SQLiteDatabase.CONFLICT_REPLACE)
                        }

                        for (q in details.questions.sortedBy { it.position }) {
                            val qCv = ContentValues().apply {
                                put("book_id", nb.id)
                                put("id", q.id)
                                put("title", q.title)
                                put("answer", q.answer)
                                put("position", q.position)
                            }
                            outDb.insertWithOnConflict("questions", null, qCv, SQLiteDatabase.CONFLICT_REPLACE)
                        }

                        for (c in details.canvases) {
                            val ext = if (c.kind.equals("json", ignoreCase = true)) "json" else "html"
                            val safeTitle = c.title.replace(Regex("[^a-zA-Z0-9._-]"), "_").ifBlank { "Simulation" }
                            val fileName = "${c.assignedChapter.toString().padStart(2, '0')}_$safeTitle.$ext"
                            val cCv = ContentValues().apply {
                                put("book_id", nb.id)
                                put("file_name", fileName)
                                put("title", c.title)
                                put("kind", c.kind)
                                put("assigned_chapter", c.assignedChapter)
                                put("content", c.payloadJson)
                                put("updated_at", nb.updatedAt)
                            }
                            outDb.insertWithOnConflict("visuals", null, cCv, SQLiteDatabase.CONFLICT_REPLACE)
                        }
                    }
                }

                val logs = logStore?.logs?.value.orEmpty()
                for (line in logs) {
                    val trimmed = line.trim()
                    val (action, target) = when {
                        trimmed.startsWith("- ADD - ") -> "ADD" to trimmed.removePrefix("- ADD - ").trim()
                        trimmed.startsWith("- DELETE - ") -> "DELETE" to trimmed.removePrefix("- DELETE - ").trim()
                        else -> continue
                    }
                    val lCv = ContentValues().apply {
                        put("action", action)
                        put("target_path", target)
                        put("created_at", now)
                    }
                    outDb.insert("activity_logs", null, lCv)
                }

                val exportedTags = pageTagStore?.tags?.value.orEmpty()
                for (t in exportedTags) {
                    if (t.bookId !in exportedBookIds) continue
                    val tCv = ContentValues().apply {
                        put("id", t.id)
                        put("book_id", t.bookId)
                        put("item_id", t.itemId)
                        put("item_kind", t.itemKind)
                        put("emoji", t.emoji)
                        put("color", t.color)
                        put("keywords_json", gson.toJson(t.keywords))
                        put("sentences_json", gson.toJson(t.sentences))
                        put("updated_at", t.updatedAt)
                    }
                    outDb.insertWithOnConflict("page_tags", null, tCv, SQLiteDatabase.CONFLICT_REPLACE)
                }

                outDb.setTransactionSuccessful()
            } finally {
                outDb.endTransaction()
            }
        } finally {
            outDb.close()
        }
        return chapterCount
    }

    suspend fun importFromSQLiteFile(
        srcFile: File,
        esperDb: EsperDatabase,
        logStore: ActivityLogStore?,
        pageTagStore: PageTagStore? = null
    ): ImportResult {
        validateSQLiteFile(srcFile)

        val workspaces = mutableListOf<WorkspaceEntity>()
        val notebooks = mutableListOf<NotebookEntity>()
        val pages = mutableListOf<PageEntity>()
        val questions = mutableListOf<QuestionEntity>()
        val canvases = mutableListOf<CanvasEntity>()
        val logLines = mutableListOf<String>()

        var rootName = "Kepler-Main"
        var activeWorkspaceId = ""

        val inDb = SQLiteDatabase.openDatabase(srcFile.absolutePath, null, SQLiteDatabase.OPEN_READONLY)
        try {
            inDb.rawQuery("SELECT key, value FROM settings", null).use { c ->
                while (c.moveToNext()) {
                    when (c.getString(0)) {
                        "root_name" -> rootName = c.getString(1).orEmpty().ifBlank { rootName }
                        "active_workspace_id" -> activeWorkspaceId = c.getString(1).orEmpty()
                    }
                }
            }

            inDb.rawQuery("SELECT id, name, position, updated_at FROM workspaces ORDER BY position ASC", null).use { c ->
                while (c.moveToNext()) {
                    val id = c.getString(0)
                    val name = c.getString(1)
                    val updatedAt = c.getLong(3)
                    workspaces.add(
                        WorkspaceEntity(
                            id = id,
                            name = name,
                            treeUriString = null,
                            isDefault = id == activeWorkspaceId,
                            lastAccessedAt = updatedAt
                        )
                    )
                }
            }

            val volumesByBook = mutableMapOf<String, MutableList<BookVolume>>()
            inDb.rawQuery("SELECT book_id, number, title FROM volumes ORDER BY number ASC", null).use { c ->
                while (c.moveToNext()) {
                    val bookId = c.getString(0)
                    val list = volumesByBook.getOrPut(bookId) { mutableListOf() }
                    list.add(BookVolume(c.getInt(1), c.getString(2)))
                }
            }

            inDb.rawQuery(
                """SELECT id, workspace_id, title, description, cover_preset, cover_blob, cover_mime,
                          show_title_on_cover, tags_json, created_at, updated_at, last_opened_at,
                          chapter_default_views_json
                   FROM books""",
                null
            ).use { c ->
                while (c.moveToNext()) {
                    val id = c.getString(0)
                    val wsId = c.getString(1)
                    val title = c.getString(2)
                    val desc = c.getString(3).orEmpty()
                    val preset = c.getString(4).orEmpty().ifBlank { "celestial" }
                    val blob = if (!c.isNull(5)) c.getBlob(5) else null
                    val mime = if (!c.isNull(6)) c.getString(6) else null
                    val coverUri = if (blob != null && blob.isNotEmpty()) {
                        val safeMime = mime?.takeIf { it.isNotBlank() } ?: sniffImageMime(blob)
                        "data:$safeMime;base64,${Base64.encodeToString(blob, Base64.NO_WRAP)}"
                    } else null
                    val showTitle = c.getInt(7) != 0
                    val tagsJson = c.getString(8).orEmpty()
                    val tagsCsv = try {
                        val arr = gson.fromJson(tagsJson, Array<String>::class.java)
                        arr?.joinToString(", ") ?: "General"
                    } catch (_: Exception) {
                        "General"
                    }
                    val vols = volumesByBook[id].orEmpty().ifEmpty { listOf(BookVolume(1, "Volume 1")) }
                    notebooks.add(
                        NotebookEntity(
                            id = id,
                            workspaceId = wsId,
                            title = title,
                            description = desc,
                            coverPreset = preset,
                            coverImage = coverUri,
                            showTitleOnCover = showTitle,
                            tagsCsv = tagsCsv,
                            createdAt = c.getLong(9),
                            updatedAt = c.getLong(10),
                            notesUpdatedAt = c.getLong(10),
                            lastOpenedAt = c.getLong(11),
                            chapterDefaultViewsJson = c.getString(12).orEmpty().ifBlank { "{}" },
                            volumesJson = gson.toJson(vols)
                        )
                    )
                }
            }

            var chapterCount = 0
            inDb.rawQuery(
                "SELECT book_id, id, title, content, position, volume FROM chapters ORDER BY position ASC",
                null
            ).use { c ->
                while (c.moveToNext()) {
                    pages.add(
                        PageEntity(
                            id = c.getString(1),
                            notebookId = c.getString(0),
                            parentId = null,
                            title = c.getString(2),
                            notes = c.getString(3).orEmpty(),
                            position = c.getInt(4),
                            volume = c.getInt(5).coerceAtLeast(1)
                        )
                    )
                    chapterCount++
                }
            }

            var subpageCount = 0
            inDb.rawQuery("SELECT book_id, id, title, content FROM subpages", null).use { c ->
                while (c.moveToNext()) {
                    pages.add(
                        PageEntity(
                            id = c.getString(1),
                            notebookId = c.getString(0),
                            parentId = "subpage",
                            title = c.getString(2),
                            notes = c.getString(3).orEmpty(),
                            position = 0,
                            volume = 1
                        )
                    )
                    subpageCount++
                }
            }

            inDb.rawQuery("SELECT book_id, id, title, answer, position FROM questions ORDER BY position ASC", null).use { c ->
                while (c.moveToNext()) {
                    questions.add(
                        QuestionEntity(
                            id = c.getString(1),
                            notebookId = c.getString(0),
                            title = c.getString(2),
                            answer = c.getString(3).orEmpty(),
                            position = c.getInt(4)
                        )
                    )
                }
            }

            inDb.rawQuery(
                "SELECT book_id, file_name, title, kind, assigned_chapter, content FROM visuals",
                null
            ).use { c ->
                while (c.moveToNext()) {
                    val bookId = c.getString(0)
                    val fileName = c.getString(1)
                    canvases.add(
                        CanvasEntity(
                            id = "vis-$bookId-$fileName",
                            notebookId = bookId,
                            kind = c.getString(3).orEmpty().ifBlank { "html" },
                            title = c.getString(2),
                            payloadJson = c.getString(5).orEmpty(),
                            assignedChapter = c.getInt(4).coerceAtLeast(1)
                        )
                    )
                }
            }

            inDb.rawQuery("SELECT action, target_path FROM activity_logs ORDER BY id ASC", null).use { c ->
                while (c.moveToNext()) {
                    logLines.add("- ${c.getString(0)} - ${c.getString(1)}")
                }
            }

            val importedTags = mutableListOf<PageTag>()
            val hasPageTagsTable = inDb.rawQuery(
                "SELECT name FROM sqlite_master WHERE type = 'table' AND name = 'page_tags'",
                null
            ).use { it.moveToFirst() }
            if (hasPageTagsTable) {
                inDb.rawQuery(
                    "SELECT id, book_id, item_id, item_kind, emoji, color, keywords_json, sentences_json, updated_at FROM page_tags ORDER BY updated_at ASC",
                    null
                ).use { c ->
                    while (c.moveToNext()) {
                        val kwList = try {
                            gson.fromJson(c.getString(6).orEmpty(), Array<String>::class.java)?.toList().orEmpty()
                        } catch (_: Exception) { emptyList() }
                        val sentList = try {
                            gson.fromJson(c.getString(7).orEmpty(), Array<String>::class.java)?.toList().orEmpty()
                        } catch (_: Exception) { emptyList() }
                        importedTags.add(
                            PageTag(
                                id = c.getString(0).orEmpty(),
                                bookId = c.getString(1).orEmpty(),
                                itemId = c.getString(2).orEmpty(),
                                itemKind = c.getString(3).orEmpty().ifBlank { "chapter" },
                                emoji = c.getString(4).orEmpty(),
                                color = c.getString(5).orEmpty().ifBlank { "indigo" },
                                keywords = kwList,
                                sentences = sentList,
                                updatedAt = c.getLong(8)
                            )
                        )
                    }
                }
            }

            esperDb.withTransaction {
                val sqlDb = esperDb.openHelper.writableDatabase
                sqlDb.execSQL("DELETE FROM questions")
                sqlDb.execSQL("DELETE FROM canvases")
                sqlDb.execSQL("DELETE FROM pages")
                sqlDb.execSQL("DELETE FROM notebooks")
                sqlDb.execSQL("DELETE FROM workspaces")

                val dao = esperDb.dao()
                for (ws in workspaces) dao.upsertWorkspace(ws)
                for (nb in notebooks) dao.upsertNotebook(nb)
                if (pages.isNotEmpty()) dao.upsertPages(pages)
                if (questions.isNotEmpty()) dao.upsertQuestions(questions)
                if (canvases.isNotEmpty()) dao.upsertCanvases(canvases)
            }

            if (logStore != null) {
                logStore.clear()
                for (line in logLines) {
                    if (line.startsWith("- ADD - ")) {
                        logStore.log("ADD", line.removePrefix("- ADD - "))
                    } else if (line.startsWith("- DELETE - ")) {
                        logStore.log("DELETE", line.removePrefix("- DELETE - "))
                    }
                }
            }

            if (pageTagStore != null) {
                pageTagStore.replaceAll(importedTags)
            }

            return ImportResult(
                rootName = rootName,
                activeWorkspaceId = activeWorkspaceId.ifBlank { workspaces.firstOrNull()?.id.orEmpty() },
                workspaces = workspaces.size,
                books = notebooks.size,
                chapters = chapterCount,
                subpages = subpageCount,
                questions = questions.size,
                visuals = canvases.size,
                logs = logLines.size
            )
        } finally {
            inDb.close()
        }
    }

    private fun coverExtForMime(mime: String): String = when {
        mime.startsWith("image/png", true) -> ".png"
        mime.startsWith("image/jpeg", true) || mime.startsWith("image/jpg", true) -> ".jpg"
        mime.startsWith("image/webp", true) -> ".webp"
        mime.startsWith("image/gif", true) -> ".gif"
        mime.startsWith("image/svg", true) -> ".svg"
        else -> ".bin"
    }

    private fun coverMimeForExt(ext: String): String = when (ext.lowercase()) {
        ".png" -> "image/png"
        ".jpg", ".jpeg" -> "image/jpeg"
        ".webp" -> "image/webp"
        ".gif" -> "image/gif"
        ".svg" -> "image/svg+xml"
        else -> ""
    }

    /**
     * Builds a portable .zip backup containing the complete SQLite database,
     * manifest.json, and every cover image as a standalone file under covers/.
     */
    fun createBackupZip(snapshotDb: File, destZip: File) {
        destZip.parentFile?.mkdirs()
        val covers = mutableListOf<Pair<String, ByteArray>>()
        val inDb = SQLiteDatabase.openDatabase(snapshotDb.absolutePath, null, SQLiteDatabase.OPEN_READONLY)
        try {
            inDb.rawQuery(
                "SELECT id, cover_blob, cover_mime FROM books WHERE cover_blob IS NOT NULL AND length(cover_blob) > 0 ORDER BY id",
                null
            ).use { c ->
                while (c.moveToNext()) {
                    val id = c.getString(0)
                    val blob = if (!c.isNull(1)) c.getBlob(1) else null
                    if (blob == null || blob.isEmpty()) continue
                    val mime = (if (!c.isNull(2)) c.getString(2) else null)
                        ?.takeIf { it.isNotBlank() } ?: sniffImageMime(blob)
                    covers.add(("covers/$id${coverExtForMime(mime)}") to blob)
                }
            }
        } finally {
            inDb.close()
        }

        ZipOutputStream(FileOutputStream(destZip)).use { zos ->
            val manifest = mapOf(
                "format" to "kepler-backup",
                "version" to 2,
                "createdAt" to System.currentTimeMillis(),
                "database" to "kepler.db",
                "covers" to covers.map { it.first }
            )
            zos.putNextEntry(ZipEntry("manifest.json"))
            zos.write(gson.toJson(manifest).toByteArray(Charsets.UTF_8))
            zos.closeEntry()

            zos.putNextEntry(ZipEntry("kepler.db"))
            FileInputStream(snapshotDb).use { input -> input.copyTo(zos) }
            zos.closeEntry()

            for ((name, bytes) in covers) {
                zos.putNextEntry(ZipEntry(name))
                zos.write(bytes)
                zos.closeEntry()
            }
        }
    }

    /**
     * Extracts a .zip backup archive into [destDir], applies any standalone
     * cover images under covers/ to books missing cover_blob, and returns the
     * extracted SQLite database file.
     */
    fun extractBackupZip(zipFile: File, destDir: File): File {
        destDir.mkdirs()
        val destRoot = destDir.canonicalFile
        var dbFile: File? = null
        var entryCount = 0
        var totalBytes = 0L
        ZipInputStream(FileInputStream(zipFile)).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                val rawName = (entry.name ?: "").replace('\\', '/')
                if (rawName.isNotBlank()) {
                    val dest = File(destRoot, rawName)
                    val canonical = dest.canonicalFile
                    if (canonical.path != destRoot.path &&
                        !canonical.path.startsWith(destRoot.path + File.separator)
                    ) {
                        throw IOException("Unsafe path in backup archive: $rawName")
                    }
                    if (entry.isDirectory || rawName.endsWith("/")) {
                        canonical.mkdirs()
                    } else {
                        if (++entryCount > 5000) throw IOException("Backup archive has too many entries")
                        canonical.parentFile?.mkdirs()
                        FileOutputStream(canonical).use { out ->
                            val buf = ByteArray(64 * 1024)
                            while (true) {
                                val n = zis.read(buf)
                                if (n <= 0) break
                                totalBytes += n
                                if (totalBytes > 2L * 1024 * 1024 * 1024) {
                                    throw IOException("Backup archive is too large")
                                }
                                out.write(buf, 0, n)
                            }
                        }
                        if (dbFile == null && (canonical.name == "kepler.db" ||
                                canonical.name.endsWith(".db", ignoreCase = true))
                        ) {
                            dbFile = canonical
                        }
                    }
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }
        val db = dbFile ?: throw IOException("Backup archive does not contain a Kepler database")
        processBackupCovers(db, File(destRoot, "covers"))
        return db
    }

    private fun processBackupCovers(dbFile: File, coversDir: File) {
        if (!coversDir.exists() || !coversDir.isDirectory) return
        val db = SQLiteDatabase.openDatabase(dbFile.absolutePath, null, SQLiteDatabase.OPEN_READWRITE)
        try {
            coversDir.listFiles()?.forEach { file ->
                if (!file.isFile) return@forEach
                val bookId = file.nameWithoutExtension
                if (bookId.isBlank()) return@forEach
                val bytes = try { file.readBytes() } catch (_: Exception) { null }
                if (bytes == null || bytes.isEmpty()) return@forEach
                val mime = coverMimeForExt(file.extension).ifBlank { sniffImageMime(bytes) }
                val cv = ContentValues().apply {
                    put("cover_blob", bytes)
                    put("cover_mime", mime)
                }
                db.update(
                    "books",
                    cv,
                    "id = ? AND (cover_blob IS NULL OR length(cover_blob) = 0)",
                    arrayOf(bookId)
                )
            }
        } finally {
            db.close()
        }
    }

    private fun decodeCoverData(raw: String?): Pair<ByteArray?, String?> {
        if (raw.isNullOrBlank()) return null to null
        val trimmed = raw.trim()
        if (trimmed.startsWith("data:")) {
            val comma = trimmed.indexOf(',')
            if (comma == -1) return null to null
            val meta = trimmed.substring(0, comma).lowercase()
            val payload = trimmed.substring(comma + 1)
            val bytes = if (meta.contains(";base64")) {
                try {
                    Base64.decode(payload, Base64.DEFAULT)
                } catch (_: Exception) {
                    return null to null
                }
            } else {
                payload.toByteArray(Charsets.UTF_8)
            }
            val mime = meta.removePrefix("data:").substringBefore(';').ifBlank { sniffImageMime(bytes) }
            return bytes to mime
        }
        // Covers scanned from disk are cached under filesDir/covers and stored in
        // Room as file:// URIs. Read those bytes so snapshots carry cover_blob.
        if (trimmed.startsWith("file://", ignoreCase = true)) {
            val path = try {
                Uri.parse(trimmed).path
            } catch (_: Exception) {
                trimmed.removePrefix("file://")
            } ?: trimmed.removePrefix("file://")
            val file = File(path)
            if (!file.exists() || !file.isFile) return null to null
            val bytes = try {
                file.readBytes()
            } catch (_: Exception) {
                return null to null
            }
            if (bytes.isEmpty()) return null to null
            return bytes to sniffImageMime(bytes)
        }
        return null to null
    }

    private fun sniffImageMime(b: ByteArray): String {
        if (b.size >= 8 && b[0] == 0x89.toByte() && b[1] == 'P'.code.toByte() &&
            b[2] == 'N'.code.toByte() && b[3] == 'G'.code.toByte()
        ) return "image/png"
        if (b.size >= 3 && b[0] == 0xFF.toByte() && b[1] == 0xD8.toByte() && b[2] == 0xFF.toByte()) return "image/jpeg"
        if (b.size >= 12 && String(b, 8, 4, Charsets.US_ASCII) == "WEBP") return "image/webp"
        if (b.size >= 6 && String(b, 0, 3, Charsets.US_ASCII) == "GIF") return "image/gif"
        val head = String(b, 0, minOf(b.size, 1024), Charsets.UTF_8).trim().lowercase()
        if (head.startsWith("<svg") || head.startsWith("<?xml") || head.contains("<svg")) return "image/svg+xml"
        return "image/png"
    }
}
