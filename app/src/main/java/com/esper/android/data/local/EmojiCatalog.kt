package com.esper.android.data.local

import android.content.Context
import com.esper.android.data.model.PageTagHelper
import org.json.JSONArray
import org.json.JSONTokener

data class EmojiEntry(
    val emoji: String,
    val name: String,
    val slug: String = ""
)

data class EmojiGroup(
    val name: String,
    val slug: String,
    val emojis: List<EmojiEntry>
)

/**
 * Loads the complete Unicode emoji catalog from `assets/emojis.json`
 * (same `unicode-emoji-json/data-by-group.json` format used by Kepler Todo).
 * Falls back to [PageTagHelper.EMOJI_CATEGORIES] if the asset has not been
 * copied yet so the app never crashes.
 */
object EmojiCatalog {

    @Volatile
    private var cached: List<EmojiGroup>? = null

    fun load(context: Context): List<EmojiGroup> {
        cached?.let { return it }
        synchronized(this) {
            cached?.let { return it }
            val loaded = readAsset(context) ?: fallbackGroups()
            // Only cache the full asset catalog so copying the file later takes effect cleanly.
            if (loaded.sumOf { it.emojis.size } > 150) {
                cached = loaded
            }
            return loaded
        }
    }

    private fun readAsset(context: Context): List<EmojiGroup>? {
        return try {
            val raw = context.assets.open("emojis.json").bufferedReader(Charsets.UTF_8).use { it.readText() }
            val array = JSONTokener(raw).nextValue() as? JSONArray ?: return null
            val groups = buildList {
                for (i in 0 until array.length()) {
                    val obj = array.optJSONObject(i) ?: continue
                    val groupName = obj.optString("name", "").trim()
                    val groupSlug = obj.optString("slug", groupName.lowercase().replace(" ", "_")).trim()
                    val emojisArr = obj.optJSONArray("emojis") ?: continue
                    val entries = buildList {
                        for (j in 0 until emojisArr.length()) {
                            val e = emojisArr.optJSONObject(j) ?: continue
                            val glyph = e.optString("emoji", "").trim()
                            if (glyph.isEmpty()) continue
                            val name = e.optString("name", glyph).trim()
                            val slug = e.optString("slug", name.lowercase().replace(Regex("""\s+"""), "_")).trim()
                            add(EmojiEntry(emoji = glyph, name = name, slug = slug))
                        }
                    }
                    if (entries.isNotEmpty()) {
                        add(EmojiGroup(name = groupName.ifEmpty { "Emojis" }, slug = groupSlug, emojis = entries))
                    }
                }
            }
            groups.takeIf { it.isNotEmpty() }
        } catch (_: Exception) {
            null
        }
    }

    private fun fallbackGroups(): List<EmojiGroup> =
        PageTagHelper.EMOJI_CATEGORIES.map { cat ->
            EmojiGroup(
                name = cat.label,
                slug = when (cat.id) {
                    "science" -> "objects"
                    "code" -> "objects"
                    "study" -> "activities"
                    "symbols" -> "symbols"
                    "nature" -> "animals_nature"
                    else -> cat.id
                },
                emojis = cat.emojis.distinct().map { EmojiEntry(emoji = it, name = cat.label, slug = cat.id) }
            )
        }
}

/**
 * Case-insensitive emoji group filter matching Kepler Todo's `filterEmojiGroups`.
 * Accepts raw queries as well as `:shortcode:`-style queries with spaces or underscores.
 */
fun filterEmojiGroups(groups: List<EmojiGroup>, query: String): List<EmojiGroup> {
    val normalized = query.trim().lowercase().trim(':')
    if (normalized.isEmpty()) return groups
    val slugNeedle = normalized.replace(Regex("""[\s\-]+"""), "_")
    val spaceNeedle = normalized.replace(Regex("""[_\-]+"""), " ")
    return groups.mapNotNull { group ->
        val matches = group.emojis.filter { entry ->
            val nameLower = entry.name.lowercase()
            val slugLower = entry.slug.lowercase()
            nameLower.contains(normalized) ||
                nameLower.contains(spaceNeedle) ||
                slugLower.contains(slugNeedle)
        }
        if (matches.isEmpty()) null else group.copy(emojis = matches)
    }
}
