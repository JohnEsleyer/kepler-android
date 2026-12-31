package com.esper.android.data.model

import androidx.compose.ui.graphics.Color
import com.google.gson.annotations.SerializedName

/**
 * Rich shortcut tag attached to a chapter or subpage for Quick Switch querying.
 * Mirrored 1:1 with Desktop's `page_tags` SQLite table.
 */
data class PageTag(
    @SerializedName("id") val id: String = "",
    @SerializedName("bookId") val bookId: String = "",
    @SerializedName("itemId") val itemId: String = "",
    @SerializedName("itemKind") val itemKind: String = "chapter", // "chapter" | "subpage"
    @SerializedName("emoji") val emoji: String = "",
    @SerializedName("color") val color: String = "indigo",
    @SerializedName("keywords") val keywords: List<String> = emptyList(),
    @SerializedName("sentences") val sentences: List<String> = emptyList(),
    @SerializedName("updatedAt") val updatedAt: Long = 0L
)

/**
 * Lightweight searchable chapter or subpage entry spanning all workspaces
 * under the root directory. Used by the upgraded Quick Switch dialog.
 */
data class RootSearchEntry(
    val id: String,
    val shortId: String,
    val itemKind: String, // "chapter" | "subpage"
    val title: String,
    val fileName: String,
    val chapterIndex: Int, // 0-based global index for chapters, -1 for subpages
    val workspaceName: String,
    val workspaceId: String,
    val bookId: String,
    val bookTitle: String,
    val volumeNumber: Int = 1,
    val volumeTitle: String = "",
    val tags: List<PageTag> = emptyList()
)

data class TagColorTheme(
    val id: String,
    val label: String,
    val swatch: Color,
    val border: Color,
    val background: Color,
    val backgroundActive: Color,
    val text: Color,
    val chipBg: Color
)

data class EmojiCategory(
    val id: String,
    val label: String,
    val emojis: List<String>
)

data class ParsedQuickSwitchQuery(
    val ids: List<String>,
    val keywords: List<String>,
    val sentences: List<String>,
    val remainder: String,
    val isQueryMode: Boolean
)

data class RankedSearchMatch(
    val entry: RootSearchEntry,
    val score: Double,
    val displayTag: PageTag?,
    val matchedKeywords: List<String>,
    val bestSentence: String?,
    val matchedId: Boolean
)

object PageTagHelper {

    private val STABLE_CH_RE = Regex("""^(?:0*\d+_)?(ch-[a-zA-Z0-9]+)(?:_|$)""")
    private val EMBEDDED_CH_RE = Regex("""_(ch-[a-zA-Z0-9]+)(?:_|$)""")
    private val QUOTED_RE = Regex(""""([^"]*)"?""")
    private val AT_ID_RE = Regex("""@([a-zA-Z0-9_\-]+)""")
    private val HASH_KW_RE = Regex("""#([a-zA-Z0-9_\-]+)""")
    private val NON_ALNUM_RE = Regex("""[^a-z0-9\s]""")

    val COLOR_THEMES: List<TagColorTheme> = listOf(
        TagColorTheme("indigo", "Indigo", Color(0xFF6366F1), Color(0x736366F1), Color(0x1A6366F1), Color(0x336366F1), Color(0xFFC7D2FE), Color(0x266366F1)),
        TagColorTheme("cyan", "Cyan", Color(0xFF06B6D4), Color(0x7306B6D4), Color(0x1A06B6D4), Color(0x3306B6D4), Color(0xFFA5F3FC), Color(0x2606B6D4)),
        TagColorTheme("emerald", "Emerald", Color(0xFF10B981), Color(0x7310B981), Color(0x1A10B981), Color(0x3310B981), Color(0xFFA7F3D0), Color(0x2610B981)),
        TagColorTheme("amber", "Amber", Color(0xFFF59E0B), Color(0x73F59E0B), Color(0x1AF59E0B), Color(0x33F59E0B), Color(0xFFFDE68A), Color(0x26F59E0B)),
        TagColorTheme("rose", "Rose", Color(0xFFF43F5E), Color(0x73F43F5E), Color(0x1AF43F5E), Color(0x33F43F5E), Color(0xFFFECDD3), Color(0x26F43F5E)),
        TagColorTheme("violet", "Violet", Color(0xFF8B5CF6), Color(0x738B5CF6), Color(0x1A8B5CF6), Color(0x338B5CF6), Color(0xFFDDD6FE), Color(0x268B5CF6)),
        TagColorTheme("sky", "Sky", Color(0xFF0EA5E9), Color(0x730EA5E9), Color(0x1A0EA5E9), Color(0x330EA5E9), Color(0xFFBAE6FD), Color(0x260EA5E9)),
        TagColorTheme("orange", "Orange", Color(0xFFF97316), Color(0x73F97316), Color(0x1AF97316), Color(0x33F97316), Color(0xFFFED7AA), Color(0x26F97316)),
        TagColorTheme("teal", "Teal", Color(0xFF14B8A6), Color(0x7314B8A6), Color(0x1A14B8A6), Color(0x3314B8A6), Color(0xFF99F6E4), Color(0x2614B8A6)),
        TagColorTheme("pink", "Pink", Color(0xFFEC4899), Color(0x73EC4899), Color(0x1AEC4899), Color(0x33EC4899), Color(0xFFFBCFE8), Color(0x26EC4899)),
        TagColorTheme("lime", "Lime", Color(0xFF84CC16), Color(0x7384CC16), Color(0x1A84CC16), Color(0x3384CC16), Color(0xFFD9F99D), Color(0x2684CC16)),
        TagColorTheme("slate", "Slate", Color(0xFF94A3B8), Color(0x7364748B), Color(0x1A64748B), Color(0x3364748B), Color(0xFFE2E8F0), Color(0x2664748B))
    )

    val EMOJI_CATEGORIES: List<EmojiCategory> = listOf(
        EmojiCategory(
            "science", "Science",
            listOf("🪐", "🚀", "🛰️", "⚛️", "🔬", "🧪", "🧬", "🔭", "🌌", "⚡", "🧲", "📐", "📊", "📈", "💡", "🧠", "🌍", "🌙", "☀️", "🌊")
        ),
        EmojiCategory(
            "code", "Tech",
            listOf("💻", "🖥️", "⌨️", "🔧", "⚙️", "🛠️", "🧩", "🗄️", "🔐", "🔑", "📡", "🔌", "🤖", "📦", "🐛", "🔥", "⏱️", "📋", "🔗", "🗂️")
        ),
        EmojiCategory(
            "study", "Study",
            listOf("📚", "📖", "📝", "✏️", "📌", "🔖", "🎯", "🏆", "💎", "⭐", "✨", "🎓", "🧭", "🗺️", "📅", "✅", "❓", "❗", "💬", "📎")
        ),
        EmojiCategory(
            "symbols", "Symbols",
            listOf("❤️", "💜", "💙", "💚", "💛", "🧡", "🖤", "🤍", "🔺", "🔷", "🔶", "⭕", "♾️", "➡️", "⬅️", "🔄", "⚠️", "🚩", "🔔", "🎉")
        ),
        EmojiCategory(
            "nature", "Nature",
            listOf("🌱", "🌿", "🍀", "🌳", "🌸", "🌻", "🌹", "🍃", "🌈", "❄️", "🌧️", "🔥", "💧", "🌋", "🏔️", "🌵", "🍀", "🌊", "⭐", "🌙")
        )
    )

    fun colorTheme(colorId: String?): TagColorTheme {
        val key = colorId?.trim()?.lowercase().orEmpty()
        return COLOR_THEMES.firstOrNull { it.id == key } ?: COLOR_THEMES.first()
    }

    /** Extracts a reorder-stable short ID matching Desktop's `extractStableChapterID`. */
    fun extractStableChapterId(fileName: String): String {
        val base = fileName.substringBeforeLast('.')
        return STABLE_CH_RE.find(base)?.groupValues?.getOrNull(1)?.takeIf { it.isNotBlank() } ?: base
    }

    /**
     * Derives a compact display ID from either a chapter filename or a Room `PageEntity.id`.
     */
    fun shortIdForPage(pageId: String, fileName: String? = null): String {
        if (!fileName.isNullOrBlank()) {
            val fromFile = extractStableChapterId(fileName)
            if (fromFile.startsWith("ch-")) return fromFile
        }
        EMBEDDED_CH_RE.find(pageId)?.groupValues?.getOrNull(1)?.let { return it }
        return pageId
    }

    fun normalizeKeywords(raw: List<String>): List<String> {
        val seen = HashSet<String>()
        val out = mutableListOf<String>()
        for (entry in raw) {
            for (part in entry.split(Regex("""[\s,]+"""))) {
                val clean = part.trim().trimStart('#')
                if (clean.isEmpty()) continue
                if (seen.add(clean.lowercase())) {
                    out.add(clean)
                }
            }
        }
        return out
    }

    fun normalizeSentences(raw: List<String>): List<String> {
        val seen = HashSet<String>()
        val out = mutableListOf<String>()
        for (entry in raw) {
            val clean = entry.trim()
            if (clean.isEmpty()) continue
            if (seen.add(clean.lowercase())) {
                out.add(clean)
            }
        }
        return out
    }

    fun parseQuickSwitchQuery(raw: String): ParsedQuickSwitchQuery {
        val ids = LinkedHashSet<String>()
        val keywords = LinkedHashSet<String>()
        val sentences = LinkedHashSet<String>()

        var working = QUOTED_RE.replace(raw) { match ->
            val phrase = match.groupValues.getOrNull(1)?.trim().orEmpty()
            if (phrase.isNotEmpty()) sentences.add(phrase.lowercase())
            " "
        }
        working = AT_ID_RE.replace(working) { match ->
            val idTok = match.groupValues.getOrNull(1)?.trim().orEmpty()
            if (idTok.isNotEmpty()) ids.add(idTok.lowercase())
            " "
        }
        working = HASH_KW_RE.replace(working) { match ->
            val kwTok = match.groupValues.getOrNull(1)?.trim().orEmpty()
            if (kwTok.isNotEmpty()) keywords.add(kwTok.lowercase())
            " "
        }

        val remainder = working.replace(",", " ").replace(Regex("""\s+"""), " ").trim()
        val isQueryMode = ids.isNotEmpty() || keywords.isNotEmpty() || sentences.isNotEmpty() ||
            raw.contains('@') || raw.contains('#') || raw.contains('"')

        return ParsedQuickSwitchQuery(
            ids = ids.toList(),
            keywords = keywords.toList(),
            sentences = sentences.toList(),
            remainder = remainder,
            isQueryMode = isQueryMode
        )
    }

    private fun tokenizeWords(s: String): List<String> =
        s.lowercase()
            .replace(NON_ALNUM_RE, " ")
            .split(Regex("""\s+"""))
            .filter { it.length >= 2 }

    private fun sentenceCloseness(queryPhrase: String, targetSentence: String): Double {
        val q = queryPhrase.trim().lowercase()
        val t = targetSentence.trim().lowercase()
        if (q.isEmpty() || t.isEmpty()) return 0.0
        if (t == q) return 1000.0
        if (t.contains(q)) return 750.0 - (t.length - q.length).coerceAtMost(200)

        val qTokens = tokenizeWords(q)
        val tTokens = tokenizeWords(t)
        if (qTokens.isEmpty() || tTokens.isEmpty()) return 0.0

        var matched = 0.0
        var partial = 0.0
        for (qt in qTokens) {
            if (qt in tTokens) {
                matched += 1.0
            } else if (tTokens.any { tt -> tt.startsWith(qt) || (qt.length >= 4 && tt.contains(qt)) }) {
                partial += 1.0
            }
        }
        val coverage = (matched + partial * 0.6) / qTokens.size
        if (coverage <= 0.0) return 0.0
        val precision = (matched + partial * 0.5) / tTokens.size
        return 180.0 + coverage * 360.0 + precision * 120.0
    }

    fun scoreEntryForQuery(entry: RootSearchEntry, parsed: ParsedQuickSwitchQuery): RankedSearchMatch? {
        val tags = entry.tags
        var score = 0.0
        var matchedId = false
        val matchedKeywords = LinkedHashSet<String>()
        var bestSentence: String? = null
        var bestSentenceScore = 0.0
        var bestTag: PageTag? = tags.firstOrNull()
        var bestTagScore = -1.0

        if (parsed.ids.isNotEmpty()) {
            val shortLower = entry.shortId.lowercase()
            val idLower = entry.id.lowercase()
            val fileLower = entry.fileName.lowercase()
            for (qid in parsed.ids) {
                when {
                    shortLower == qid || idLower == qid -> {
                        score += 1200.0
                        matchedId = true
                    }
                    shortLower.startsWith(qid) || idLower.startsWith(qid) -> {
                        score += 900.0
                        matchedId = true
                    }
                    shortLower.contains(qid) || idLower.contains(qid) || fileLower.contains(qid) -> {
                        score += 650.0
                        matchedId = true
                    }
                    else -> return null
                }
            }
        }

        if (parsed.keywords.isNotEmpty()) {
            if (tags.isEmpty()) return null
            var kwHits = 0
            for (qkw in parsed.keywords) {
                var bestForKw = 0.0
                for (tag in tags) {
                    var tagKwScore = 0.0
                    for (kw in tag.keywords) {
                        val kl = kw.lowercase()
                        when {
                            kl == qkw -> {
                                tagKwScore = maxOf(tagKwScore, 420.0)
                                matchedKeywords.add(kw)
                            }
                            kl.startsWith(qkw) -> {
                                tagKwScore = maxOf(tagKwScore, 280.0)
                                matchedKeywords.add(kw)
                            }
                            kl.contains(qkw) -> {
                                tagKwScore = maxOf(tagKwScore, 180.0)
                                matchedKeywords.add(kw)
                            }
                        }
                    }
                    if (tagKwScore > bestTagScore) {
                        bestTagScore = tagKwScore
                        bestTag = tag
                    }
                    if (tagKwScore > bestForKw) bestForKw = tagKwScore
                }
                if (bestForKw > 0.0) {
                    kwHits++
                    score += bestForKw
                }
            }
            if (kwHits == 0) return null
            if (kwHits == parsed.keywords.size) {
                score += 200.0
            }
        }

        if (parsed.sentences.isNotEmpty()) {
            var sentScoreTotal = 0.0
            for (qSent in parsed.sentences) {
                var bestForPhrase = 0.0
                for (tag in tags) {
                    for (s in tag.sentences) {
                        val cs = sentenceCloseness(qSent, s)
                        if (cs > bestForPhrase) bestForPhrase = cs
                        if (cs > bestSentenceScore) {
                            bestSentenceScore = cs
                            bestSentence = s
                            if (cs >= bestTagScore) {
                                bestTagScore = cs
                                bestTag = tag
                            }
                        }
                    }
                }
                if (bestForPhrase == 0.0) {
                    val titleCs = sentenceCloseness(qSent, entry.title) * 0.65
                    if (titleCs > 0.0) {
                        bestForPhrase = titleCs
                        if (bestSentence == null) bestSentence = entry.title
                    }
                }
                sentScoreTotal += bestForPhrase
            }
            if (sentScoreTotal <= 0.0 && parsed.keywords.isEmpty()) return null
            score += sentScoreTotal
        } else if (parsed.keywords.isNotEmpty() && bestTag != null) {
            bestSentence = bestTag.sentences.firstOrNull()
        }

        if (parsed.remainder.isNotEmpty()) {
            val r = parsed.remainder.lowercase()
            val titleLower = entry.title.lowercase()
            val shortLower = entry.shortId.lowercase()
            var remHit = false

            when {
                titleLower == r -> {
                    score += 600.0
                    remHit = true
                }
                titleLower.startsWith(r) -> {
                    score += 420.0
                    remHit = true
                }
                titleLower.contains(r) -> {
                    score += 280.0
                    remHit = true
                }
            }
            if (shortLower.contains(r)) {
                score += 180.0
                remHit = true
            }

            for (tag in tags) {
                for (kw in tag.keywords) {
                    if (kw.lowercase().contains(r)) {
                        score += 260.0
                        matchedKeywords.add(kw)
                        if (260.0 > bestTagScore) {
                            bestTagScore = 260.0
                            bestTag = tag
                        }
                        remHit = true
                    }
                }
                for (s in tag.sentences) {
                    val cs = sentenceCloseness(r, s)
                    if (cs > 0.0) {
                        score += cs
                        if (cs > bestSentenceScore) {
                            bestSentenceScore = cs
                            bestSentence = s
                            if (cs >= bestTagScore) {
                                bestTagScore = cs
                                bestTag = tag
                            }
                        }
                        remHit = true
                    }
                }
            }

            if (!remHit && !parsed.isQueryMode) return null
            if (!remHit && parsed.ids.isEmpty() && parsed.keywords.isEmpty() && parsed.sentences.isEmpty()) {
                return null
            }
        }

        if (score <= 0.0) return null

        return RankedSearchMatch(
            entry = entry,
            score = score,
            displayTag = bestTag,
            matchedKeywords = matchedKeywords.toList(),
            bestSentence = bestSentence,
            matchedId = matchedId
        )
    }
}
