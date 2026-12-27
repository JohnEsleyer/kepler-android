package com.esper.android.data.model

import com.google.gson.Gson
import com.google.gson.annotations.SerializedName
import com.google.gson.reflect.TypeToken

/**
 * Logical grouping of chapters inside a single notebook so large books can be
 * split into Volume 1, Volume 2, Volume 3, ... without creating separate books.
 *
 * Stored inside `book.json` as:
 * - `"volumes"`: `[{ "number": 1, "title": "Volume 1" }, ...]`
 * - `"chapterVolumes"`: `{ "<chapterId>": 2, ... }`
 */
data class BookVolume(
    @SerializedName("number") val number: Int,
    @SerializedName("title") val title: String
)

object VolumeHelper {

    private val gson = Gson()
    private val listType = object : TypeToken<List<BookVolume>>() {}.type

    val DEFAULT_VOLUMES: List<BookVolume> = listOf(BookVolume(1, "Volume 1"))

    fun defaultTitle(number: Int): String = "Volume $number"

    fun normalizeVolumes(
        rawVolumes: List<BookVolume>,
        chapterVolumes: Map<String, Int> = emptyMap()
    ): List<BookVolume> {
        val byNumber = sortedMapOf<Int, BookVolume>()
        for (vol in rawVolumes) {
            if (vol.number >= 1 && !byNumber.containsKey(vol.number)) {
                val cleanTitle = vol.title.trim().ifEmpty { defaultTitle(vol.number) }
                byNumber[vol.number] = BookVolume(vol.number, cleanTitle)
            }
        }
        for (volNum in chapterVolumes.values) {
            if (volNum >= 1 && !byNumber.containsKey(volNum)) {
                byNumber[volNum] = BookVolume(volNum, defaultTitle(volNum))
            }
        }
        if (byNumber.isEmpty()) {
            byNumber[1] = BookVolume(1, defaultTitle(1))
        }
        return byNumber.values.toList()
    }

    fun nextVolumeNumber(volumes: List<BookVolume>): Int =
        (volumes.maxOfOrNull { it.number } ?: 0) + 1

    /**
     * Picks the volume that inherits chapters when [deletedNumber] is removed.
     * Prefers the nearest preceding volume, else the first remaining volume.
     * Returns null when deleting would leave the notebook with no volumes.
     */
    fun fallbackVolumeAfterDelete(volumes: List<BookVolume>, deletedNumber: Int): Int? {
        val remaining = volumes.filter { it.number != deletedNumber }.sortedBy { it.number }
        if (remaining.isEmpty()) return null
        return remaining.lastOrNull { it.number < deletedNumber }?.number
            ?: remaining.first().number
    }

    fun parseVolumesFromJson(json: String?): List<BookVolume> {
        if (json.isNullOrBlank()) return DEFAULT_VOLUMES
        return try {
            val parsed: List<BookVolume>? = gson.fromJson(json, listType)
            normalizeVolumes(parsed.orEmpty())
        } catch (_: Exception) {
            DEFAULT_VOLUMES
        }
    }

    fun serializeVolumesToJson(volumes: List<BookVolume>): String =
        gson.toJson(normalizeVolumes(volumes))

    fun parseVolumesFromAny(raw: Any?): List<BookVolume> {
        val list = raw as? List<*> ?: return emptyList()
        return list.mapNotNull { item ->
            when (item) {
                is BookVolume -> if (item.number >= 1) item else null
                is Map<*, *> -> {
                    val number = (item["number"] as? Number)?.toInt() ?: return@mapNotNull null
                    if (number < 1) return@mapNotNull null
                    val title = (item["title"] as? String)?.trim().orEmpty()
                        .ifEmpty { defaultTitle(number) }
                    BookVolume(number, title)
                }
                else -> null
            }
        }
    }

    fun parseChapterVolumesFromAny(raw: Any?): Map<String, Int> {
        val map = raw as? Map<*, *> ?: return emptyMap()
        val out = linkedMapOf<String, Int>()
        for ((k, v) in map) {
            val chapterId = (k as? String)?.trim()?.takeIf { it.isNotEmpty() } ?: continue
            val volNum = when (v) {
                is Number -> v.toInt()
                is String -> v.trim().toIntOrNull()
                else -> null
            } ?: continue
            if (volNum >= 1) {
                out[chapterId] = volNum
            }
        }
        return out
    }

    fun defaultVolumeNumber(volumes: List<BookVolume>): Int =
        normalizeVolumes(volumes).first().number
}
