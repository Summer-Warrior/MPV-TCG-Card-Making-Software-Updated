package com.example.ui.workspace

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.mse.MseKeywordView

/**
 * Authentic Desktop Magic Set Editor 2 `Keywords` Tab:
 * Master-detail split workbench (Keywords table on left/top + live inline inspector on right/bottom)
 * with live italic MSE reminder text preview and direct `.mse-set` persistence.
 */
@Composable
fun KeywordsTabContent(
    keywords: List<MseKeywordView>,
    onAddKeyword: (keyword: String, match: String, reminder: String, rules: String) -> Unit,
    onUpdateKeyword: (index: Int, keyword: String, match: String, reminder: String, rules: String) -> Unit,
    onDeleteKeyword: (index: Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    // null means "creating new keyword"
    var selectedKeywordIndex by remember(keywords.size) {
        mutableStateOf(keywords.firstOrNull()?.index)
    }
    var isCreatingNew by remember { mutableStateOf(keywords.isEmpty()) }

    val selectedKeyword = remember(keywords, selectedKeywordIndex, isCreatingNew) {
        if (isCreatingNew) null else keywords.firstOrNull { it.index == selectedKeywordIndex }
    }

    var keywordInput by remember { mutableStateOf("") }
    var matchInput by remember { mutableStateOf("") }
    var reminderInput by remember { mutableStateOf("") }
    var rulesInput by remember { mutableStateOf("") }

    LaunchedEffect(selectedKeyword?.index, isCreatingNew) {
        if (selectedKeyword != null) {
            keywordInput = selectedKeyword.keyword
            matchInput = selectedKeyword.match
            reminderInput = selectedKeyword.reminder
            rulesInput = selectedKeyword.rules
        } else if (isCreatingNew) {
            keywordInput = ""
            matchInput = ""
            reminderInput = ""
            rulesInput = ""
        }
    }

    val startNewKeyword = {
        isCreatingNew = true
        selectedKeywordIndex = null
        keywordInput = ""
        matchInput = ""
        reminderInput = ""
        rulesInput = ""
    }

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val isWide = maxWidth >= 680.dp

        val tablePane: @Composable (Modifier) -> Unit = { paneModifier ->
            Column(modifier = paneModifier.background(MaterialTheme.colorScheme.surface)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surfaceContainerLow)
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Bookmark,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = "Set Keywords (${keywords.size})",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                    FilledTonalButton(
                        onClick = startNewKeyword,
                        shape = RoundedCornerShape(4.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                        modifier = Modifier
                            .height(30.dp)
                            .testTag("keywords_add_button"),
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(3.dp))
                        Text("Add", style = MaterialTheme.typography.labelSmall)
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                // Desktop Table Headers
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                ) {
                    Text(
                        text = "Keyword",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = "Match Pattern",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(30.dp))
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                if (keywords.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .padding(14.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "No custom keywords yet. Define one in the editor panel.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                } else {
                    LazyColumn(modifier = Modifier.weight(1f)) {
                        items(keywords, key = { "${it.index}_${it.keyword}" }) { kw ->
                            val isSelected = !isCreatingNew && selectedKeywordIndex == kw.index
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(
                                        if (isSelected) {
                                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f)
                                        } else {
                                            MaterialTheme.colorScheme.surface
                                        }
                                    )
                                    .clickable {
                                        isCreatingNew = false
                                        selectedKeywordIndex = kw.index
                                    }
                                    .padding(horizontal = 10.dp, vertical = 6.dp)
                                    .testTag("keyword_row_${kw.index}"),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = kw.keyword.ifBlank { "Unnamed" },
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                Text(
                                    text = kw.match.ifBlank { kw.keyword },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                IconButton(
                                    onClick = {
                                        if (selectedKeywordIndex == kw.index) {
                                            startNewKeyword()
                                        }
                                        onDeleteKeyword(kw.index)
                                    },
                                    modifier = Modifier.size(28.dp),
                                ) {
                                    Icon(
                                        Icons.Default.DeleteOutline,
                                        contentDescription = "Delete keyword",
                                        tint = MaterialTheme.colorScheme.error,
                                        modifier = Modifier.size(15.dp),
                                    )
                                }
                            }
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                        }
                    }
                }
            }
        }

        val detailPane: @Composable (Modifier) -> Unit = { paneModifier ->
            Column(
                modifier = paneModifier
                    .background(MaterialTheme.colorScheme.surfaceContainerLowest)
                    .verticalScroll(rememberScrollState())
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = if (selectedKeyword != null) {
                            "Edit Keyword: ${selectedKeyword.keyword}"
                        } else {
                            "New Set Keyword"
                        },
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    if (selectedKeyword != null) {
                        OutlinedButton(
                            onClick = startNewKeyword,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                            modifier = Modifier.height(28.dp),
                        ) {
                            Text("New", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }

                OutlinedTextField(
                    value = keywordInput,
                    onValueChange = { keywordInput = it },
                    label = { Text("Keyword Name") },
                    placeholder = { Text("e.g., Ward") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("keyword_editor_name"),
                )
                OutlinedTextField(
                    value = matchInput,
                    onValueChange = { matchInput = it },
                    label = { Text("Match Pattern") },
                    placeholder = { Text("e.g., Ward <cost>") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("keyword_editor_match"),
                )
                OutlinedTextField(
                    value = reminderInput,
                    onValueChange = { reminderInput = it },
                    label = { Text("Reminder Text") },
                    placeholder = { Text("Whenever this permanent becomes the target of a spell or ability an opponent controls…") },
                    minLines = 2,
                    maxLines = 4,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("keyword_editor_reminder"),
                )

                // Live MSE italic reminder preview box
                if (keywordInput.isNotBlank() || reminderInput.isNotBlank()) {
                    Surface(
                        shape = RoundedCornerShape(4.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(8.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = "Card Text Preview",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                text = buildString {
                                    append(matchInput.ifBlank { keywordInput })
                                    if (reminderInput.isNotBlank()) {
                                        append(" (${reminderInput.trim()})")
                                    }
                                },
                                style = MaterialTheme.typography.bodySmall.copy(
                                    fontStyle = if (reminderInput.isNotBlank()) FontStyle.Italic else FontStyle.Normal,
                                ),
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                }

                OutlinedTextField(
                    value = rulesInput,
                    onValueChange = { rulesInput = it },
                    label = { Text("Rules Note (optional)") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("keyword_editor_rules"),
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                ) {
                    Button(
                        enabled = keywordInput.isNotBlank(),
                        shape = RoundedCornerShape(4.dp),
                        onClick = {
                            val cleanKw = keywordInput.trim()
                            val cleanMatch = matchInput.trim().ifEmpty { cleanKw }
                            val existing = selectedKeyword
                            if (existing != null) {
                                onUpdateKeyword(
                                    existing.index,
                                    cleanKw,
                                    cleanMatch,
                                    reminderInput.trim(),
                                    rulesInput.trim(),
                                )
                            } else {
                                onAddKeyword(
                                    cleanKw,
                                    cleanMatch,
                                    reminderInput.trim(),
                                    rulesInput.trim(),
                                )
                                startNewKeyword()
                            }
                        },
                        modifier = Modifier.testTag("keyword_editor_save_button"),
                    ) {
                        Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(5.dp))
                        Text(if (selectedKeyword != null) "Save Keyword" else "Add Keyword")
                    }
                }
            }
        }

        if (isWide) {
            Row(modifier = Modifier.fillMaxSize()) {
                tablePane(Modifier.weight(0.46f).fillMaxHeight())
                VerticalDivider(color = MaterialTheme.colorScheme.outline)
                detailPane(Modifier.weight(0.54f).fillMaxHeight())
            }
        } else {
            Column(modifier = Modifier.fillMaxSize()) {
                tablePane(Modifier.fillMaxWidth().weight(0.42f))
                HorizontalDivider(thickness = 1.5.dp, color = MaterialTheme.colorScheme.outline)
                detailPane(Modifier.fillMaxWidth().weight(0.58f))
            }
        }
    }
}
