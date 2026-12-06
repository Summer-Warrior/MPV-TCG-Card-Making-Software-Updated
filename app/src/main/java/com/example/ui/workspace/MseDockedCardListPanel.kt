package com.example.ui.workspace

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.OpenInFull
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.mse.MseCardView

private enum class MseTableSortColumn {
    INDEX,
    NAME,
    COST,
    TYPE,
    RARITY,
    PT,
}

/**
 * Authentic Desktop Magic Set Editor 2 right-hand split panel:
 * - Top pane: Searchable, sortable live Card List Table (`Name | Cost | Type | Rar | P/T`)
 * - Bottom pane (optional / wide workbench): Docked Card Notes editor (`notes` field in `.mse-set`)
 */
@Composable
fun MseDockedCardListPanel(
    cards: List<MseCardView>,
    activeCardIndex: Int,
    onSelectCard: (Int) -> Unit,
    onAddBlankCard: () -> Unit,
    onDuplicateCard: (Int) -> Unit,
    onDeleteCard: (Int) -> Unit,
    onUpdateCardNotes: ((String) -> Unit)? = null,
    showCardNotesPane: Boolean = false,
    enableCompactNotesTab: Boolean = false,
    onExpandFullSheet: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    var searchQuery by remember { mutableStateOf("") }
    var sortColumn by remember { mutableStateOf(MseTableSortColumn.INDEX) }
    var sortAscending by remember { mutableStateOf(true) }
    var compactShowingNotes by remember { mutableStateOf(false) }

    val activeCard = cards.getOrNull(activeCardIndex)

    val indexedFiltered = remember(cards, searchQuery, sortColumn, sortAscending) {
        val q = searchQuery.trim().lowercase()
        val filtered = cards.mapIndexed { idx, card -> idx to card }
            .filter { (_, card) ->
                q.isEmpty() ||
                    card.name.lowercase().contains(q) ||
                    card.fullTypeLine.lowercase().contains(q) ||
                    card.castingCost.lowercase().contains(q) ||
                    card.rarity.lowercase().contains(q) ||
                    card.ruleText.lowercase().contains(q)
            }
        val sorted = when (sortColumn) {
            MseTableSortColumn.INDEX -> filtered
            MseTableSortColumn.NAME -> filtered.sortedBy { it.second.name.lowercase() }
            MseTableSortColumn.COST -> filtered.sortedBy { parseManaValue(it.second.castingCost) }
            MseTableSortColumn.TYPE -> filtered.sortedBy { it.second.fullTypeLine.lowercase() }
            MseTableSortColumn.RARITY -> filtered.sortedBy { raritySortOrder(it.second.rarity) }
            MseTableSortColumn.PT -> filtered.sortedBy { it.second.power.toIntOrNull() ?: Int.MAX_VALUE }
        }
        if (sortAscending || sortColumn == MseTableSortColumn.INDEX) sorted else sorted.reversed()
    }

    fun onTapHeader(col: MseTableSortColumn) {
        if (sortColumn == col) {
            if (sortAscending) {
                sortAscending = false
            } else {
                sortColumn = MseTableSortColumn.INDEX
                sortAscending = true
            }
        } else {
            sortColumn = col
            sortAscending = true
        }
    }

    Surface(
        color = MaterialTheme.colorScheme.surface,
        modifier = modifier.testTag("mse_docked_card_list_panel"),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Compact Phone 2-Tab Mini Header (`Card List (N) | Card Notes`)
            if (enableCompactNotesTab && !showCardNotesPane && onUpdateCardNotes != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Surface(
                        shape = RoundedCornerShape(3.dp),
                        color = if (!compactShowingNotes) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier
                            .clip(RoundedCornerShape(3.dp))
                            .clickable { compactShowingNotes = false }
                            .testTag("compact_drawer_tab_list"),
                    ) {
                        Text(
                            text = "Card List (${cards.size})",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = if (!compactShowingNotes) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
                        )
                    }
                    Surface(
                        shape = RoundedCornerShape(3.dp),
                        color = if (compactShowingNotes) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier
                            .clip(RoundedCornerShape(3.dp))
                            .clickable { compactShowingNotes = true }
                            .testTag("compact_drawer_tab_notes"),
                    ) {
                        Text(
                            text = "Card Notes",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = if (compactShowingNotes) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
                        )
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            }

            if (enableCompactNotesTab && !showCardNotesPane && compactShowingNotes && onUpdateCardNotes != null) {
                val notesText = activeCard?.notes.orEmpty()
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .background(MaterialTheme.colorScheme.surfaceContainerLowest)
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                ) {
                    if (notesText.isEmpty()) {
                        Text(
                            text = "Design notes, rulings, balance comments for '${activeCard?.name?.ifBlank { "this card" } ?: "this card"}'…",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                        )
                    }
                    BasicTextField(
                        value = notesText,
                        onValueChange = { updated -> onUpdateCardNotes(updated) },
                        textStyle = MaterialTheme.typography.bodySmall.copy(
                            color = MaterialTheme.colorScheme.onSurface,
                            lineHeight = 16.sp,
                        ),
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                        modifier = Modifier
                            .fillMaxSize()
                            .testTag("compact_card_notes_input"),
                    )
                }
                return@Column
            }

            // Compact MSE Card Table Toolbar: Search + New + Optional Fullscreen expand
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceContainerLow)
                    .padding(horizontal = 8.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Surface(
                    shape = RoundedCornerShape(4.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier
                        .weight(1f)
                        .height(30.dp),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Search,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(14.dp),
                        )
                        Box(
                            modifier = Modifier.weight(1f),
                            contentAlignment = Alignment.CenterStart,
                        ) {
                            if (searchQuery.isEmpty()) {
                                Text(
                                    text = "Filter ${cards.size} card(s)…",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            BasicTextField(
                                value = searchQuery,
                                onValueChange = { searchQuery = it },
                                singleLine = true,
                                textStyle = MaterialTheme.typography.bodySmall.copy(
                                    color = MaterialTheme.colorScheme.onSurface,
                                ),
                                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("mse_docked_table_search"),
                            )
                        }
                        if (searchQuery.isNotEmpty()) {
                            IconButton(
                                onClick = { searchQuery = "" },
                                modifier = Modifier.size(22.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = "Clear filter",
                                    modifier = Modifier.size(13.dp),
                                )
                            }
                        }
                    }
                }

                FilledTonalButton(
                    onClick = onAddBlankCard,
                    shape = RoundedCornerShape(4.dp),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                    modifier = Modifier
                        .height(30.dp)
                        .testTag("mse_docked_table_new_card"),
                ) {
                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(3.dp))
                    Text("New", style = MaterialTheme.typography.labelSmall)
                }

                if (onExpandFullSheet != null) {
                    IconButton(
                        onClick = onExpandFullSheet,
                        modifier = Modifier
                            .size(30.dp)
                            .testTag("mse_docked_table_expand_sheet"),
                    ) {
                        Icon(
                            imageVector = Icons.Default.OpenInFull,
                            contentDescription = "Open full card table",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(15.dp),
                        )
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            // Classic Sortable Desktop MSE Column Headers: Name | Cost | Type | Rar | P/T
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Min)
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                    .padding(horizontal = 6.dp, vertical = 3.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SortableHeaderCell(
                    label = "Name",
                    active = sortColumn == MseTableSortColumn.NAME,
                    ascending = sortAscending,
                    textAlign = TextAlign.Start,
                    onClick = { onTapHeader(MseTableSortColumn.NAME) },
                    modifier = Modifier
                        .weight(1.3f)
                        .padding(end = 4.dp)
                        .testTag("mse_sort_name"),
                )
                VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
                SortableHeaderCell(
                    label = "Cost",
                    active = sortColumn == MseTableSortColumn.COST,
                    ascending = sortAscending,
                    textAlign = TextAlign.Center,
                    onClick = { onTapHeader(MseTableSortColumn.COST) },
                    modifier = Modifier
                        .weight(0.52f)
                        .padding(horizontal = 3.dp)
                        .testTag("mse_sort_cost"),
                )
                VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
                SortableHeaderCell(
                    label = "Type",
                    active = sortColumn == MseTableSortColumn.TYPE,
                    ascending = sortAscending,
                    textAlign = TextAlign.Start,
                    onClick = { onTapHeader(MseTableSortColumn.TYPE) },
                    modifier = Modifier
                        .weight(1.0f)
                        .padding(horizontal = 4.dp)
                        .testTag("mse_sort_type"),
                )
                VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
                SortableHeaderCell(
                    label = "Rar",
                    active = sortColumn == MseTableSortColumn.RARITY,
                    ascending = sortAscending,
                    textAlign = TextAlign.Center,
                    onClick = { onTapHeader(MseTableSortColumn.RARITY) },
                    modifier = Modifier
                        .width(30.dp)
                        .testTag("mse_sort_rarity"),
                )
                VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
                SortableHeaderCell(
                    label = "P/T",
                    active = sortColumn == MseTableSortColumn.PT,
                    ascending = sortAscending,
                    textAlign = TextAlign.End,
                    onClick = { onTapHeader(MseTableSortColumn.PT) },
                    modifier = Modifier
                        .width(34.dp)
                        .padding(horizontal = 3.dp)
                        .testTag("mse_sort_pt"),
                )
                Spacer(Modifier.width(52.dp))
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            // Scrollable Card List Table
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(if (showCardNotesPane && onUpdateCardNotes != null) 0.72f else 1f),
            ) {
                items(indexedFiltered, key = { (idx, _) -> idx }) { (idx, card) ->
                    val isSelected = idx == activeCardIndex
                    val rowBg = if (isSelected) {
                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.78f)
                    } else if (idx % 2 == 1) {
                        MaterialTheme.colorScheme.surfaceContainerLowest
                    } else {
                        MaterialTheme.colorScheme.surface
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(IntrinsicSize.Min)
                            .background(rowBg)
                            .clickable { onSelectCard(idx) }
                            .padding(horizontal = 6.dp, vertical = 4.dp)
                            .testTag("mse_docked_card_row_$idx"),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = card.name.ifBlank { "Untitled #${idx + 1}" },
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (isSelected) {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .weight(1.3f)
                                .padding(end = 4.dp),
                        )
                        VerticalDivider(
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.42f),
                            modifier = Modifier.fillMaxHeight(),
                        )
                        Text(
                            text = card.castingCost.ifBlank { "—" },
                            style = MaterialTheme.typography.labelSmall,
                            color = if (isSelected) {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            } else {
                                MaterialTheme.colorScheme.primary
                            },
                            textAlign = TextAlign.Center,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .weight(0.52f)
                                .padding(horizontal = 3.dp),
                        )
                        VerticalDivider(
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.42f),
                            modifier = Modifier.fillMaxHeight(),
                        )
                        Text(
                            text = card.fullTypeLine.ifBlank { "—" },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .weight(1.0f)
                                .padding(horizontal = 4.dp),
                        )
                        VerticalDivider(
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.42f),
                            modifier = Modifier.fillMaxHeight(),
                        )
                        Text(
                            text = rarityShortBadge(card.rarity),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            maxLines = 1,
                            modifier = Modifier.width(30.dp),
                        )
                        VerticalDivider(
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.42f),
                            modifier = Modifier.fillMaxHeight(),
                        )
                        Text(
                            text = card.ptSummary.ifBlank { "—" },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            textAlign = TextAlign.End,
                            maxLines = 1,
                            modifier = Modifier
                                .width(34.dp)
                                .padding(horizontal = 3.dp),
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.width(52.dp),
                        ) {
                            IconButton(
                                onClick = { onDuplicateCard(idx) },
                                modifier = Modifier
                                    .size(25.dp)
                                    .clip(RoundedCornerShape(3.dp))
                                    .testTag("mse_docked_dup_$idx"),
                            ) {
                                Icon(
                                    imageVector = Icons.Default.ContentCopy,
                                    contentDescription = "Duplicate card",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(13.dp),
                                )
                            }
                            IconButton(
                                onClick = { onDeleteCard(idx) },
                                modifier = Modifier
                                    .size(25.dp)
                                    .clip(RoundedCornerShape(3.dp))
                                    .testTag("mse_docked_del_$idx"),
                            ) {
                                Icon(
                                    imageVector = Icons.Default.DeleteOutline,
                                    contentDescription = "Delete card",
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(13.dp),
                                )
                            }
                        }
                    }
                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.42f),
                    )
                }
            }

            // Classic Desktop MSE2 Bottom-Right Docked Card Notes Pane
            if (showCardNotesPane && onUpdateCardNotes != null) {
                HorizontalDivider(thickness = 1.5.dp, color = MaterialTheme.colorScheme.outline)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(0.28f)
                        .background(MaterialTheme.colorScheme.surfaceContainerLowest),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.EditNote,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(14.dp),
                        )
                        Text(
                            text = "Card Notes",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    val notesText = activeCard?.notes.orEmpty()
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                    ) {
                        if (notesText.isEmpty()) {
                            Text(
                                text = "Design notes, rulings, balance comments for this card…",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                            )
                        }
                        BasicTextField(
                            value = notesText,
                            onValueChange = { updated -> onUpdateCardNotes(updated) },
                            textStyle = MaterialTheme.typography.bodySmall.copy(
                                color = MaterialTheme.colorScheme.onSurface,
                                lineHeight = 16.sp,
                            ),
                            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                            modifier = Modifier
                                .fillMaxSize()
                                .testTag("mse_docked_card_notes_input"),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SortableHeaderCell(
    label: String,
    active: Boolean,
    ascending: Boolean,
    textAlign: TextAlign,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val arrow = when {
        !active -> ""
        ascending -> " ▲"
        else -> " ▼"
    }
    Text(
        text = "$label$arrow",
        style = MaterialTheme.typography.labelSmall,
        fontWeight = if (active) FontWeight.Bold else FontWeight.SemiBold,
        color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = textAlign,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier
            .clip(RoundedCornerShape(3.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 2.dp),
    )
}

private fun rarityShortBadge(raw: String): String {
    return when (raw.trim().lowercase()) {
        "mythic rare", "mythic", "m" -> "M"
        "rare", "r" -> "R"
        "uncommon", "u" -> "U"
        "common", "c" -> "C"
        "basic land", "land", "l" -> "L"
        "special", "s" -> "S"
        "" -> "C"
        else -> raw.trim().take(1).uppercase()
    }
}

private fun raritySortOrder(raw: String): Int {
    return when (raw.trim().lowercase()) {
        "basic land", "land", "l" -> 0
        "common", "c", "" -> 1
        "uncommon", "u" -> 2
        "rare", "r" -> 3
        "mythic rare", "mythic", "m" -> 4
        "special", "s" -> 5
        else -> 6
    }
}
