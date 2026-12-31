package com.esper.android.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.Category
import androidx.compose.material.icons.outlined.EmojiEvents
import androidx.compose.material.icons.outlined.Fastfood
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material.icons.outlined.Flight
import androidx.compose.material.icons.outlined.Lightbulb
import androidx.compose.material.icons.outlined.People
import androidx.compose.material.icons.outlined.Pets
import androidx.compose.material.icons.outlined.SentimentSatisfied
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.esper.android.data.local.EmojiCatalog
import com.esper.android.data.local.filterEmojiGroups
import com.esper.android.ui.theme.*
import kotlinx.coroutines.launch

private fun emojiGroupIcon(slug: String): ImageVector = when (slug) {
    "smileys_emotion" -> Icons.Outlined.SentimentSatisfied
    "people_body" -> Icons.Outlined.People
    "animals_nature" -> Icons.Outlined.Pets
    "food_drink" -> Icons.Outlined.Fastfood
    "travel_places" -> Icons.Outlined.Flight
    "activities" -> Icons.Outlined.EmojiEvents
    "objects" -> Icons.Outlined.Lightbulb
    "symbols" -> Icons.Outlined.Category
    "flags" -> Icons.Outlined.Flag
    else -> Icons.Outlined.Category
}

/**
 * Full searchable Unicode emoji modal bottom sheet matching Kepler Todo's
 * `EmojiPickerSheet`. Reads `assets/emojis.json` via [EmojiCatalog].
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EmojiPickerSheet(
    onSelect: (String) -> Unit,
    onClear: (() -> Unit)? = null,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val keyboard = LocalSoftwareKeyboardController.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val gridState = rememberLazyGridState()

    val groups = remember(context) { EmojiCatalog.load(context) }
    var query by remember { mutableStateOf("") }
    var activeGroupIdx by remember { mutableIntStateOf(0) }

    val filteredGroups = remember(groups, query) { filterEmojiGroups(groups, query) }
    val totalResults = remember(filteredGroups) { filteredGroups.sumOf { it.emojis.size } }
    val normalizedQuery = query.trim()

    // Compute starting grid item index for each group header so category taps scroll smoothly.
    val groupHeaderIndices = remember(groups) {
        val list = mutableListOf<Int>()
        var cursor = 0
        for (g in groups) {
            list.add(cursor)
            cursor += 1 + g.emojis.size
        }
        list
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = Color(0xFF070B14),
        contentColor = TextPrimary,
        dragHandle = { BottomSheetDefaults.DragHandle(color = BorderSlate) }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.76f)
                .navigationBarsPadding()
        ) {
            // Search + Remove + Close row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text("Search emoji...", color = TextMuted, fontSize = 13.sp) },
                    leadingIcon = {
                        Icon(Icons.Default.Search, contentDescription = null, tint = TextMuted, modifier = Modifier.size(18.dp))
                    },
                    trailingIcon = {
                        if (query.isNotEmpty()) {
                            IconButton(onClick = { query = "" }, modifier = Modifier.size(28.dp)) {
                                Icon(Icons.Default.Close, contentDescription = "Clear search", tint = TextMuted, modifier = Modifier.size(15.dp))
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { keyboard?.hide() }),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = SpaceBlack,
                        unfocusedContainerColor = SpaceBlack,
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary,
                        focusedBorderColor = IndigoAccent,
                        unfocusedBorderColor = BorderSlate,
                        cursorColor = IndigoGlow
                    ),
                    modifier = Modifier.weight(1f)
                )

                if (onClear != null) {
                    Surface(
                        onClick = {
                            onClear()
                            onDismiss()
                        },
                        shape = RoundedCornerShape(10.dp),
                        color = RoseRuby.copy(alpha = 0.14f),
                        border = BorderStroke(1.dp, RoseRuby.copy(alpha = 0.4f))
                    ) {
                        Text(
                            text = "Remove",
                            color = RoseRuby,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp)
                        )
                    }
                }
            }

            // Category icon tabs (hidden while filtering)
            if (normalizedQuery.isEmpty() && groups.size > 1) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    groups.forEachIndexed { idx, group ->
                        val active = activeGroupIdx == idx
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(34.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (active) IndigoAccent.copy(alpha = 0.25f) else Color.Transparent)
                                .clickable {
                                    activeGroupIdx = idx
                                    val target = groupHeaderIndices.getOrNull(idx) ?: 0
                                    scope.launch { gridState.animateScrollToItem(target) }
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = emojiGroupIcon(group.slug),
                                contentDescription = group.name,
                                tint = if (active) IndigoGlow else TextMuted,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }

            HorizontalDivider(color = BorderSlate.copy(alpha = 0.6f), thickness = 1.dp)

            // Full scrollable emoji grid
            if (totalResults == 0) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(Icons.Default.Search, contentDescription = null, tint = TextMuted, modifier = Modifier.size(24.dp))
                        Text("No emoji found", color = TextMuted, fontSize = 13.sp)
                    }
                }
            } else {
                LazyVerticalGrid(
                    state = gridState,
                    columns = GridCells.Fixed(8),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    filteredGroups.forEach { group ->
                        item(
                            key = "hdr-${group.slug}-${group.name}",
                            span = { GridItemSpan(maxLineSpan) }
                        ) {
                            Text(
                                text = group.name.uppercase(),
                                color = TextMuted,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 0.8.sp,
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp)
                            )
                        }
                        items(
                            items = group.emojis,
                            key = { "${group.slug}-${it.emoji}-${it.slug}" }
                        ) { entry ->
                            Box(
                                modifier = Modifier
                                    .aspectRatio(1f)
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable {
                                        onSelect(entry.emoji)
                                        onDismiss()
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Text(text = entry.emoji, fontSize = 22.sp)
                            }
                        }
                    }
                }
            }

            HorizontalDivider(color = BorderSlate.copy(alpha = 0.6f), thickness = 1.dp)

            // Footer count + active group
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xFF050811))
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (normalizedQuery.isNotEmpty()) {
                        "$totalResults result${if (totalResults == 1) "" else "s"}"
                    } else {
                        "${groups.sumOf { it.emojis.size }} emojis"
                    },
                    color = TextMuted,
                    fontSize = 10.sp,
                    fontFamily = FontFamily.Monospace
                )
                Text(
                    text = if (normalizedQuery.isNotEmpty()) {
                        "Search results"
                    } else {
                        groups.getOrNull(activeGroupIdx)?.name.orEmpty()
                    },
                    color = TextSecondary,
                    fontSize = 10.sp
                )
            }
        }
    }
}
