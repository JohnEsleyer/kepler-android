package com.esper.android.ui.workspace

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.esper.android.data.model.PageTag
import com.esper.android.data.model.PageTagHelper
import com.esper.android.ui.components.ConfirmDeleteDialog
import com.esper.android.ui.components.EmojiPickerSheet
import com.esper.android.ui.components.LocalReadOnlyMode
import com.esper.android.ui.theme.*

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TagsScreen(
    bookId: String,
    itemId: String,
    shortId: String,
    itemKind: String,
    itemTitle: String,
    breadcrumbPath: String,
    tags: List<PageTag>,
    onSaveTag: (PageTag) -> Unit,
    onDeleteTag: (String) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isReadOnly = LocalReadOnlyMode.current

    var isEditing by remember { mutableStateOf(false) }
    var editingId by remember { mutableStateOf("") }
    var emoji by remember { mutableStateOf("🪐") }
    var color by remember { mutableStateOf("indigo") }
    var keywords by remember { mutableStateOf<List<String>>(emptyList()) }
    var keywordInput by remember { mutableStateOf("") }
    var sentences by remember { mutableStateOf<List<String>>(emptyList()) }
    var sentenceInput by remember { mutableStateOf("") }
    var showEmojiSheet by remember { mutableStateOf(false) }
    var tagToDelete by remember { mutableStateOf<PageTag?>(null) }

    val activeTheme = remember(color) { PageTagHelper.colorTheme(color) }

    BackHandler {
        if (showEmojiSheet) {
            showEmojiSheet = false
        } else if (isEditing) {
            isEditing = false
        } else {
            onBack()
        }
    }

    fun startCreate() {
        editingId = ""
        emoji = "🪐"
        color = "indigo"
        keywords = emptyList()
        keywordInput = ""
        sentences = emptyList()
        sentenceInput = ""
        showEmojiSheet = false
        isEditing = true
    }

    fun startEdit(tag: PageTag) {
        editingId = tag.id
        emoji = tag.emoji
        color = tag.color.ifBlank { "indigo" }
        keywords = tag.keywords
        keywordInput = ""
        sentences = tag.sentences
        sentenceInput = ""
        showEmojiSheet = false
        isEditing = true
    }

    fun commitKeyword(raw: String = keywordInput) {
        val added = PageTagHelper.normalizeKeywords(listOf(raw))
        if (added.isEmpty()) return
        keywords = PageTagHelper.normalizeKeywords(keywords + added)
        keywordInput = ""
    }

    fun commitSentence(raw: String = sentenceInput) {
        val clean = raw.trim()
        if (clean.isEmpty()) return
        sentences = PageTagHelper.normalizeSentences(sentences + clean)
        sentenceInput = ""
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(SpaceBlack)
    ) {
        // Sub-header
        Surface(
            color = CosmicSlate,
            border = BorderStroke(1.dp, BorderSlate),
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
                    IconButton(
                        onClick = { if (isEditing) isEditing = false else onBack() },
                        modifier = Modifier.size(34.dp)
                    ) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back",
                            tint = TextPrimary
                        )
                    }
                    Spacer(modifier = Modifier.width(6.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = if (isEditing) (if (editingId.isEmpty()) "New Tag" else "Edit Tag") else "Quick Switch Tags",
                                color = TextPrimary,
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp,
                                maxLines = 1
                            )
                            Surface(
                                shape = RoundedCornerShape(4.dp),
                                color = SpaceBlack,
                                border = BorderStroke(1.dp, BorderSlate)
                            ) {
                                Text(
                                    text = "@$shortId",
                                    color = TextMuted,
                                    fontSize = 9.sp,
                                    fontFamily = FontFamily.Monospace,
                                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                                )
                            }
                            Surface(
                                shape = RoundedCornerShape(4.dp),
                                color = IndigoAccent.copy(alpha = 0.16f)
                            ) {
                                Text(
                                    text = if (itemKind == "subpage") "PAGE" else "CH",
                                    color = IndigoGlow,
                                    fontSize = 9.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                                )
                            }
                        }
                        Text(
                            text = breadcrumbPath,
                            color = TextMuted,
                            fontSize = 10.sp,
                            fontFamily = FontFamily.Monospace,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                if (!isEditing && !isReadOnly) {
                    Button(
                        onClick = { startCreate() },
                        colors = ButtonDefaults.buttonColors(containerColor = IndigoAccent),
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Add", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        if (isEditing) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // Live Quick Switch Preview
                Text(
                    text = "QUICK SWITCH PREVIEW",
                    color = TextMuted,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.8.sp
                )
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = activeTheme.background,
                    border = BorderStroke(1.dp, activeTheme.border),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(activeTheme.backgroundActive)
                                .border(1.dp, activeTheme.border, RoundedCornerShape(10.dp)),
                            contentAlignment = Alignment.Center
                        ) {
                            if (emoji.isNotBlank()) {
                                Text(emoji, fontSize = 19.sp)
                            } else {
                                Icon(Icons.Default.Label, contentDescription = null, tint = activeTheme.text, modifier = Modifier.size(18.dp))
                            }
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = itemTitle,
                                    color = TextPrimary,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 13.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                                Text(
                                    text = "@$shortId",
                                    color = TextMuted,
                                    fontSize = 9.sp,
                                    fontFamily = FontFamily.Monospace
                                )
                            }
                            Text(
                                text = breadcrumbPath,
                                color = TextSecondary,
                                fontSize = 10.sp,
                                fontFamily = FontFamily.Monospace,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (keywords.isNotEmpty() || sentences.isNotEmpty()) {
                                Spacer(modifier = Modifier.height(4.dp))
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    keywords.take(4).forEach { kw ->
                                        Surface(
                                            shape = RoundedCornerShape(20.dp),
                                            color = activeTheme.chipBg,
                                            border = BorderStroke(1.dp, activeTheme.border)
                                        ) {
                                            Text(
                                                "#$kw",
                                                color = activeTheme.text,
                                                fontSize = 9.sp,
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                            )
                                        }
                                    }
                                    sentences.firstOrNull()?.let { s ->
                                        Text(
                                            "\"$s\"",
                                            color = TextSecondary,
                                            fontSize = 10.sp,
                                            fontStyle = FontStyle.Italic,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Emoji Icon card (opens Kepler Todo-style EmojiPickerSheet)
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = CosmicSlate,
                    border = BorderStroke(1.dp, BorderSlate),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(Icons.Default.Mood, contentDescription = null, tint = IndigoGlow, modifier = Modifier.size(16.dp))
                                Text("Emoji Icon", color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                            }
                            if (emoji.isNotEmpty()) {
                                TextButton(
                                    onClick = { emoji = "" },
                                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp)
                                ) {
                                    Text("Clear", color = RoseRuby, fontSize = 11.sp)
                                }
                            }
                        }

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(activeTheme.backgroundActive)
                                    .border(1.dp, activeTheme.border, RoundedCornerShape(12.dp))
                                    .clickable { showEmojiSheet = true },
                                contentAlignment = Alignment.Center
                            ) {
                                Text(emoji.ifBlank { "+" }, fontSize = 23.sp, color = TextPrimary)
                            }
                            Surface(
                                onClick = { showEmojiSheet = true },
                                shape = RoundedCornerShape(12.dp),
                                color = SpaceBlack,
                                border = BorderStroke(1.dp, BorderSlate),
                                modifier = Modifier.weight(1f)
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 13.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = if (emoji.isNotBlank()) "Change emoji..." else "Browse all emojis...",
                                        color = TextSecondary,
                                        fontSize = 13.sp
                                    )
                                    Icon(Icons.Default.Mood, contentDescription = null, tint = TextMuted, modifier = Modifier.size(17.dp))
                                }
                            }
                        }
                    }
                }

                // Color Theme Card
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = CosmicSlate,
                    border = BorderStroke(1.dp, BorderSlate),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(Icons.Default.Palette, contentDescription = null, tint = IndigoGlow, modifier = Modifier.size(16.dp))
                                Text("Color Theme", color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                            }
                            Text(activeTheme.label, color = activeTheme.text, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }

                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            PageTagHelper.COLOR_THEMES.forEach { t ->
                                val selected = t.id == color
                                Box(
                                    modifier = Modifier
                                        .size(36.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(t.swatch.copy(alpha = if (selected) 1f else 0.72f))
                                        .then(
                                            if (selected) Modifier.border(2.dp, Color.White, RoundedCornerShape(10.dp))
                                            else Modifier
                                        )
                                        .clickable { color = t.id },
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (selected) {
                                        Icon(Icons.Default.Check, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
                                    }
                                }
                            }
                        }
                    }
                }

                // One-word Keyword Tags Card
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = CosmicSlate,
                    border = BorderStroke(1.dp, BorderSlate),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(Icons.Default.Tag, contentDescription = null, tint = IndigoGlow, modifier = Modifier.size(16.dp))
                            Text("One-Word Keyword Tags", color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        }
                        Text(
                            "Search in Quick Switch with #keyword (space, comma, or Enter to add).",
                            color = TextMuted,
                            fontSize = 11.sp
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedTextField(
                                value = keywordInput,
                                onValueChange = { incoming ->
                                    if (incoming.endsWith(",") || incoming.endsWith(" ")) {
                                        commitKeyword(incoming)
                                    } else {
                                        keywordInput = incoming
                                    }
                                },
                                singleLine = true,
                                placeholder = { Text("physics, orbit, transfer") },
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                                keyboardActions = KeyboardActions(onDone = { commitKeyword() }),
                                modifier = Modifier.weight(1f)
                            )
                            Button(
                                onClick = { commitKeyword() },
                                colors = ButtonDefaults.buttonColors(containerColor = SurfaceSlate),
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Text("Add", color = TextPrimary, fontSize = 12.sp)
                            }
                        }
                        if (keywords.isNotEmpty()) {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                keywords.forEach { kw ->
                                    Surface(
                                        shape = RoundedCornerShape(20.dp),
                                        color = activeTheme.chipBg,
                                        border = BorderStroke(1.dp, activeTheme.border)
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            Text("#$kw", color = activeTheme.text, fontSize = 11.sp, fontWeight = FontWeight.Medium)
                                            Icon(
                                                Icons.Default.Close,
                                                contentDescription = "Remove",
                                                tint = activeTheme.text.copy(alpha = 0.7f),
                                                modifier = Modifier
                                                    .size(12.dp)
                                                    .clickable { keywords = keywords.filterNot { it == kw } }
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // Sentence Tags Card
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = CosmicSlate,
                    border = BorderStroke(1.dp, BorderSlate),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(Icons.Default.FormatQuote, contentDescription = null, tint = IndigoGlow, modifier = Modifier.size(16.dp))
                            Text("Sentence Tags", color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        }
                        Text(
                            "Full phrases or questions. Search in Quick Switch with \"sentence\".",
                            color = TextMuted,
                            fontSize = 11.sp
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedTextField(
                                value = sentenceInput,
                                onValueChange = { sentenceInput = it },
                                singleLine = true,
                                placeholder = { Text("how Hohmann transfers save fuel") },
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                                keyboardActions = KeyboardActions(onDone = { commitSentence() }),
                                modifier = Modifier.weight(1f)
                            )
                            Button(
                                onClick = { commitSentence() },
                                colors = ButtonDefaults.buttonColors(containerColor = SurfaceSlate),
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Text("Add", color = TextPrimary, fontSize = 12.sp)
                            }
                        }
                        sentences.forEach { s ->
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = SpaceBlack,
                                border = BorderStroke(1.dp, BorderSlate),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        "\"$s\"",
                                        color = TextPrimary,
                                        fontSize = 12.sp,
                                        fontStyle = FontStyle.Italic,
                                        modifier = Modifier.weight(1f)
                                    )
                                    IconButton(
                                        onClick = { sentences = sentences.filterNot { it == s } },
                                        modifier = Modifier.size(24.dp)
                                    ) {
                                        Icon(Icons.Default.Close, contentDescription = "Remove", tint = RoseRuby, modifier = Modifier.size(14.dp))
                                    }
                                }
                            }
                        }
                    }
                }

                // Actions
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(onClick = { isEditing = false }) {
                        Text("Cancel", color = TextSecondary)
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Button(
                        onClick = {
                            val mergedKw = PageTagHelper.normalizeKeywords(keywords + listOf(keywordInput))
                            val mergedSent = PageTagHelper.normalizeSentences(sentences + listOf(sentenceInput))
                            onSaveTag(
                                PageTag(
                                    id = editingId,
                                    bookId = bookId,
                                    itemId = itemId,
                                    itemKind = itemKind,
                                    emoji = emoji.trim(),
                                    color = color,
                                    keywords = mergedKw,
                                    sentences = mergedSent,
                                    updatedAt = System.currentTimeMillis()
                                )
                            )
                            isEditing = false
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = IndigoAccent),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Icon(Icons.Default.Save, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(if (editingId.isEmpty()) "Save Tag" else "Update Tag", fontWeight = FontWeight.Bold)
                    }
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                item {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = IndigoAccent.copy(alpha = 0.08f),
                        border = BorderStroke(1.dp, IndigoAccent.copy(alpha = 0.25f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "Quick Switch tip: search using @$shortId, #keyword, or \"sentence\". Tags are optional.",
                            color = TextSecondary,
                            fontSize = 11.sp,
                            lineHeight = 16.sp,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }

                if (tags.isEmpty()) {
                    item {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 42.dp, horizontal = 20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(Icons.Default.Label, contentDescription = null, tint = IndigoGlow, modifier = Modifier.size(36.dp))
                            Text("No tags yet", color = TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                            Text(
                                "Attach optional shortcut tags with an emoji, color theme, keywords, and sentences for instant Quick Switch jumping.",
                                color = TextMuted,
                                fontSize = 12.sp,
                                lineHeight = 17.sp
                            )
                            if (!isReadOnly) {
                                Button(
                                    onClick = { startCreate() },
                                    colors = ButtonDefaults.buttonColors(containerColor = IndigoAccent),
                                    shape = RoundedCornerShape(10.dp)
                                ) {
                                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Create First Tag", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                }
                            }
                        }
                    }
                } else {
                    items(tags, key = { it.id }) { tag ->
                        val theme = PageTagHelper.colorTheme(tag.color)
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = theme.background,
                            border = BorderStroke(1.dp, theme.border),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.Top,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(40.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(theme.backgroundActive)
                                        .border(1.dp, theme.border, RoundedCornerShape(10.dp)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (tag.emoji.isNotBlank()) {
                                        Text(tag.emoji, fontSize = 19.sp)
                                    } else {
                                        Icon(Icons.Default.Label, contentDescription = null, tint = theme.text, modifier = Modifier.size(18.dp))
                                    }
                                }
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text(theme.label, color = theme.text, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                        Text(
                                            "${tag.keywords.size} kw · ${tag.sentences.size} sent",
                                            color = TextMuted,
                                            fontSize = 10.sp,
                                            fontFamily = FontFamily.Monospace
                                        )
                                    }
                                    if (tag.keywords.isNotEmpty()) {
                                        FlowRow(
                                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                                            verticalArrangement = Arrangement.spacedBy(5.dp)
                                        ) {
                                            tag.keywords.forEach { kw ->
                                                Surface(
                                                    shape = RoundedCornerShape(20.dp),
                                                    color = theme.chipBg,
                                                    border = BorderStroke(1.dp, theme.border)
                                                ) {
                                                    Text(
                                                        "#$kw",
                                                        color = theme.text,
                                                        fontSize = 10.sp,
                                                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                                    )
                                                }
                                            }
                                        }
                                    }
                                    tag.sentences.forEach { s ->
                                        Text(
                                            "\"$s\"",
                                            color = TextPrimary.copy(alpha = 0.9f),
                                            fontSize = 11.sp,
                                            fontStyle = FontStyle.Italic
                                        )
                                    }
                                }
                                if (!isReadOnly) {
                                    Row {
                                        IconButton(onClick = { startEdit(tag) }, modifier = Modifier.size(30.dp)) {
                                            Icon(Icons.Default.Edit, contentDescription = "Edit", tint = TextSecondary, modifier = Modifier.size(16.dp))
                                        }
                                        IconButton(onClick = { tagToDelete = tag }, modifier = Modifier.size(30.dp)) {
                                            Icon(Icons.Default.Delete, contentDescription = "Delete", tint = RoseRuby, modifier = Modifier.size(16.dp))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showEmojiSheet) {
        EmojiPickerSheet(
            onSelect = { emoji = it },
            onClear = if (emoji.isNotBlank()) ({ emoji = "" }) else null,
            onDismiss = { showEmojiSheet = false }
        )
    }

    tagToDelete?.let { t ->
        ConfirmDeleteDialog(
            title = "Delete Tag",
            message = "Remove this tag shortcut from \"$itemTitle\"?",
            onConfirm = {
                onDeleteTag(t.id)
                tagToDelete = null
            },
            onDismiss = { tagToDelete = null }
        )
    }
}
