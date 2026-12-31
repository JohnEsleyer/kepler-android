package com.esper.android.data.local

import android.content.Context
import com.esper.android.data.model.PageTag
import com.esper.android.data.model.PageTagHelper
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.util.UUID

/**
 * Local persistent store for rich chapter/subpage Quick Switch tags.
 * Mirrors [ActivityLogStore]'s design so no Room schema version bump is
 * required while staying 100% compatible with Desktop's `page_tags` SQLite
 * table through [KeplerSQLiteBridge].
 */
class PageTagStore(context: Context) {

    private val lock = Any()
    private val gson = Gson()
    private val listType = object : TypeToken<List<PageTag>>() {}.type
    private val storeFile = File(context.filesDir, "page_tags.json")

    private val _tags = MutableStateFlow<List<PageTag>>(readFromDisk())
    val tags: StateFlow<List<PageTag>> = _tags.asStateFlow()

    private fun readFromDisk(): List<PageTag> {
        synchronized(lock) {
            if (!storeFile.exists()) return emptyList()
            return try {
                val raw = storeFile.readText(Charsets.UTF_8)
                val parsed: List<PageTag>? = gson.fromJson(raw, listType)
                parsed.orEmpty()
            } catch (_: Exception) {
                emptyList()
            }
        }
    }

    private fun writeToDiskLocked(items: List<PageTag>) {
        try {
            storeFile.parentFile?.mkdirs()
            storeFile.writeText(gson.toJson(items), Charsets.UTF_8)
        } catch (_: Exception) {
        }
    }

    fun tagsForItem(bookId: String, itemId: String, shortId: String? = null): List<PageTag> {
        if (bookId.isBlank() || itemId.isBlank()) return emptyList()
        return _tags.value.filter { tag ->
            tag.bookId == bookId && (
                tag.itemId == itemId ||
                    (!shortId.isNullOrBlank() && tag.itemId == shortId) ||
                    PageTagHelper.shortIdForPage(tag.itemId) == PageTagHelper.shortIdForPage(itemId)
                )
        }
    }

    fun saveTag(tag: PageTag): PageTag {
        val cleanId = tag.id.trim().ifEmpty { "tag-" + UUID.randomUUID().toString().take(8) }
        val cleanKind = if (tag.itemKind.equals("subpage", ignoreCase = true)) "subpage" else "chapter"
        val cleanColor = tag.color.trim().ifEmpty { "indigo" }
        val normalized = tag.copy(
            id = cleanId,
            bookId = tag.bookId.trim(),
            itemId = tag.itemId.trim(),
            itemKind = cleanKind,
            emoji = tag.emoji.trim(),
            color = cleanColor,
            keywords = PageTagHelper.normalizeKeywords(tag.keywords),
            sentences = PageTagHelper.normalizeSentences(tag.sentences),
            updatedAt = System.currentTimeMillis()
        )
        synchronized(lock) {
            val current = _tags.value.toMutableList()
            val idx = current.indexOfFirst { it.id == normalized.id }
            if (idx >= 0) {
                current[idx] = normalized
            } else {
                current.add(normalized)
            }
            writeToDiskLocked(current)
            _tags.value = current
        }
        return normalized
    }

    fun deleteTag(tagId: String) {
        val clean = tagId.trim()
        if (clean.isEmpty()) return
        synchronized(lock) {
            val updated = _tags.value.filterNot { it.id == clean }
            if (updated.size != _tags.value.size) {
                writeToDiskLocked(updated)
                _tags.value = updated
            }
        }
    }

    fun deleteTagsForItem(bookId: String, itemId: String) {
        if (bookId.isBlank() || itemId.isBlank()) return
        val targetShort = PageTagHelper.shortIdForPage(itemId)
        synchronized(lock) {
            val updated = _tags.value.filterNot {
                it.bookId == bookId && (it.itemId == itemId || PageTagHelper.shortIdForPage(it.itemId) == targetShort)
            }
            if (updated.size != _tags.value.size) {
                writeToDiskLocked(updated)
                _tags.value = updated
            }
        }
    }

    fun deleteTagsForBook(bookId: String) {
        if (bookId.isBlank()) return
        synchronized(lock) {
            val updated = _tags.value.filterNot { it.bookId == bookId }
            if (updated.size != _tags.value.size) {
                writeToDiskLocked(updated)
                _tags.value = updated
            }
        }
    }

    fun replaceAll(newTags: List<PageTag>) {
        synchronized(lock) {
            writeToDiskLocked(newTags)
            _tags.value = newTags
        }
    }

    fun clear() {
        synchronized(lock) {
            try {
                if (storeFile.exists()) storeFile.delete()
            } catch (_: Exception) {
            }
            _tags.value = emptyList()
        }
    }
}
