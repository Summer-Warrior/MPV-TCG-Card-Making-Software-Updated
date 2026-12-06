package com.example.ui.workspace

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.FontDownload
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Style
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.data.mse.CatalogSyncState
import com.example.data.mse.DiscoveredGame
import com.example.data.mse.DiscoveredStyle
import com.example.data.mse.MseSetArchive
import com.example.data.mse.MseStyleSpec
import com.example.data.mse.MseTemplateCatalog
import com.example.data.settings.PhysicalCardProfile
import com.example.data.settings.StudioSettings
import com.example.domain.frameworks.UniversalCardFramework
import com.example.ui.frameworks.FrameworkCategoryFilterBar
import com.example.ui.frameworks.FrameworkFilterChip
import com.example.ui.frameworks.FrameworkSearchField
import com.example.ui.frameworks.UniversalFrameworkCard
import com.example.ui.frameworks.filterUniversalFrameworks
import com.example.ui.welcome.StyleGalleryTile

/**
 * Authentic Desktop Magic Set Editor 2 `Style` Tab:
 * - Wide (`>= 680.dp`): True 2-pane split — Left 48% Card Style Chooser | Right 52% Styling Options property table + Physical 1:1 + Fonts.
 * - Compact (`< 680.dp`): Clean segmented `Card Style | Styling Options (N)` toggle.
 */
@Composable
fun StyleTabContent(
    archive: MseSetArchive,
    styleSpec: MseStyleSpec,
    settings: StudioSettings,
    discoveredGames: List<DiscoveredGame>,
    discoveredStyles: List<DiscoveredStyle>,
    universalFrameworks: List<UniversalCardFramework> = emptyList(),
    activeFramework: UniversalCardFramework? = null,
    catalogSyncState: CatalogSyncState,
    missingFontCount: Int,
    onRefreshCatalog: () -> Unit,
    onSwitchStylesheet: (DiscoveredStyle) -> Unit,
    onUpdateStylingOption: (optionKey: String, optionValue: String) -> Unit = { _, _ -> },
    onSelectUniversalFramework: (UniversalCardFramework) -> Unit = {},
    onGenerateFrameworkScaffold: (UniversalCardFramework) -> Unit = {},
    onOpenFieldMapper: () -> Unit = {},
    onLoadStyleUri: (Uri) -> Unit,
    onUpdatePhysicalProfile: (PhysicalCardProfile) -> Unit,
    onOpenFontDropdown: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var searchQuery by remember { mutableStateOf("") }
    var showUniversalFrameworks by remember { mutableStateOf(false) }
    var fwQuery by remember { mutableStateOf("") }
    var fwCategoryChip by remember { mutableStateOf(FrameworkFilterChip.ALL) }
    var compactPaneIndex by remember { mutableIntStateOf(0) } // 0 = Card Style, 1 = Styling Options

    val filteredFrameworks = remember(universalFrameworks, fwQuery, fwCategoryChip) {
        filterUniversalFrameworks(universalFrameworks, fwQuery, fwCategoryChip)
    }

    val gameStyles = remember(archive.document.game, discoveredStyles, searchQuery) {
        val q = searchQuery.trim().lowercase()
        discoveredStyles.filter { style ->
            style.gameId.equals(archive.document.game, ignoreCase = true) &&
                (q.isEmpty() ||
                    style.displayName.lowercase().contains(q) ||
                    style.stylesheetId.lowercase().contains(q) ||
                    style.packLabel.lowercase().contains(q))
        }
    }

    val activeDiscoveredStyle = remember(archive.document.game, archive.document.stylesheet, discoveredStyles) {
        discoveredStyles.firstOrNull {
            it.gameId.equals(archive.document.game, ignoreCase = true) &&
                it.stylesheetId.equals(archive.document.stylesheet, ignoreCase = true)
        }
    }

    val activeStyleFields = remember(styleSpec, activeDiscoveredStyle) {
        styleSpec.stylingFields.ifEmpty {
            activeDiscoveredStyle?.toStyleSpec()?.stylingFields.orEmpty()
        }
    }

    val stylingKey = "${archive.document.game}-${archive.document.stylesheet}"
    val currentStylingValues = remember(archive.document.nodes, stylingKey, archive.document.stylesheet) {
        archive.document.stylingValuesFor(stylingKey) +
            archive.document.stylingValuesFor(archive.document.stylesheet)
    }

    val loadStyleLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri: Uri? ->
        if (uri != null) onLoadStyleUri(uri)
    }

    val styleChooserPane: @Composable (Modifier) -> Unit = { paneModifier ->
        Column(modifier = paneModifier.background(MaterialTheme.colorScheme.surface)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "${MseTemplateCatalog.displayGameName(archive.document.game, discoveredGames)} Card Styles (${gameStyles.size})",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                IconButton(
                    onClick = onRefreshCatalog,
                    enabled = !catalogSyncState.isSyncing,
                    modifier = Modifier.size(28.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.Refresh,
                        contentDescription = "Refresh frame gallery",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            LazyVerticalGrid(
                columns = GridCells.Fixed(2),
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp),
                contentPadding = PaddingValues(vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                item(span = { GridItemSpan(2) }) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        FilterChip(
                            selected = !showUniversalFrameworks,
                            onClick = { showUniversalFrameworks = false },
                            label = { Text("MSE Frames (${gameStyles.size})", style = MaterialTheme.typography.labelSmall) },
                            modifier = Modifier.testTag("style_mode_mse_frames"),
                        )
                        FilterChip(
                            selected = showUniversalFrameworks,
                            onClick = { showUniversalFrameworks = true },
                            label = { Text("All TCGs (${universalFrameworks.size})", style = MaterialTheme.typography.labelSmall) },
                            modifier = Modifier.testTag("style_mode_universal_frameworks"),
                        )
                        OutlinedButton(
                            onClick = onOpenFieldMapper,
                            shape = RoundedCornerShape(4.dp),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                            modifier = Modifier
                                .height(30.dp)
                                .testTag("style_open_field_mapper"),
                        ) {
                            Text("Field Mapper", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }

                if (showUniversalFrameworks) {
                    item(span = { GridItemSpan(2) }) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            FrameworkSearchField(
                                query = fwQuery,
                                totalCount = universalFrameworks.size,
                                onQueryChange = { fwQuery = it },
                            )
                            FrameworkCategoryFilterBar(
                                selectedChip = fwCategoryChip,
                                onSelectChip = { fwCategoryChip = it },
                            )
                        }
                    }
                    items(
                        items = filteredFrameworks,
                        span = { GridItemSpan(2) },
                        key = { "fw_${it.id}" },
                    ) { fw ->
                        val hasUpstream = fw.upstreamMseGameId != null && discoveredStyles.any {
                            it.gameId.equals(fw.upstreamMseGameId, ignoreCase = true)
                        }
                        UniversalFrameworkCard(
                            framework = fw,
                            selected = activeFramework?.id == fw.id,
                            hasInstalledUpstreamStyle = hasUpstream,
                            onSelect = { onSelectUniversalFramework(fw) },
                            onGenerateScaffold = { onGenerateFrameworkScaffold(fw) },
                        )
                    }
                } else {
                    item(span = { GridItemSpan(2) }) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            if (catalogSyncState.isSyncing) {
                                LinearProgressIndicator(
                                    progress = { catalogSyncState.progressFraction.coerceIn(0.05f, 1f) },
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                            OutlinedTextField(
                                value = searchQuery,
                                onValueChange = { searchQuery = it },
                                placeholder = { Text("Search card styles…", maxLines = 1) },
                                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, modifier = Modifier.size(16.dp)) },
                                trailingIcon = {
                                    if (searchQuery.isNotEmpty()) {
                                        IconButton(onClick = { searchQuery = "" }) {
                                            Icon(Icons.Default.Close, contentDescription = "Clear", modifier = Modifier.size(16.dp))
                                        }
                                    }
                                },
                                singleLine = true,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("style_tab_search_input"),
                            )
                        }
                    }

                    if (gameStyles.isEmpty()) {
                        item(span = { GridItemSpan(2) }) {
                            Surface(
                                shape = MaterialTheme.shapes.small,
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(
                                    text = if (catalogSyncState.isSyncing) {
                                        "Indexing upstream card frames…"
                                    } else {
                                        "No frames matched. Tap refresh or load a local .mse-style ZIP."
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(14.dp),
                                )
                            }
                        }
                    } else {
                        items(gameStyles, key = { "${it.packRepo}:${it.folderName}" }) { option ->
                            val selected = archive.document.stylesheet.equals(option.stylesheetId, ignoreCase = true)
                            StyleGalleryTile(
                                style = option,
                                selected = selected,
                                onClick = { onSwitchStylesheet(option) },
                            )
                        }
                    }
                }
            }
        }
    }

    val stylingInspectorPane: @Composable (Modifier) -> Unit = { paneModifier ->
        Column(modifier = paneModifier.background(MaterialTheme.colorScheme.surfaceContainerLow)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "Styling Options (${activeStyleFields.size})",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = "${styleSpec.cardWidthPx}×${styleSpec.cardHeightPx} • ${if (styleSpec.isLandscape) "Landscape" else "Portrait"}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp)
                    .testTag("mse_styling_options_inspector"),
                contentPadding = PaddingValues(vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                // Active Template Header Card
                item {
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(42.dp)
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(MaterialTheme.colorScheme.surfaceContainerLowest),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    if (!activeDiscoveredStyle?.iconUrl.isNullOrBlank()) {
                                        AsyncImage(
                                            model = activeDiscoveredStyle?.iconUrl,
                                            contentDescription = styleSpec.shortName,
                                            contentScale = ContentScale.Fit,
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .padding(2.dp),
                                        )
                                    } else {
                                        Icon(
                                            imageVector = Icons.Default.Style,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                        )
                                    }
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = styleSpec.shortName,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = "${archive.document.game}-${archive.document.stylesheet} @ ${styleSpec.cardDpi} DPI",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }

                            if (styleSpec.referencedFonts.isNotEmpty()) {
                                Text(
                                    text = "Fonts: ${styleSpec.referencedFonts.joinToString(", ")}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Button(
                                    onClick = onOpenFontDropdown,
                                    shape = RoundedCornerShape(4.dp),
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(34.dp)
                                        .testTag("style_tab_font_picker"),
                                ) {
                                    Icon(Icons.Default.FontDownload, contentDescription = null, modifier = Modifier.size(15.dp))
                                    Spacer(Modifier.width(5.dp))
                                    Text(
                                        text = if (missingFontCount > 0) "Fonts ($missingFontCount)" else "Fonts",
                                        style = MaterialTheme.typography.labelSmall,
                                        maxLines = 1,
                                    )
                                }
                                OutlinedButton(
                                    onClick = { loadStyleLauncher.launch(arrayOf("*/*")) },
                                    shape = RoundedCornerShape(4.dp),
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                    modifier = Modifier
                                        .height(34.dp)
                                        .testTag("style_tab_load_file"),
                                ) {
                                    Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(15.dp))
                                    Spacer(Modifier.width(5.dp))
                                    Text("Load .mse-style", style = MaterialTheme.typography.labelSmall, maxLines = 1)
                                }
                            }
                        }
                    }
                }

                // Desktop Property Table for `.mse-style` Styling Options
                item {
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                                    .padding(horizontal = 10.dp, vertical = 5.dp),
                            ) {
                                Text(
                                    text = "Option",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.weight(0.42f),
                                )
                                Text(
                                    text = "Value",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.weight(0.58f),
                                )
                            }
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                            if (activeStyleFields.isEmpty()) {
                                Text(
                                    text = "No stylesheet-specific styling fields declared for '${styleSpec.shortName}'.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(10.dp),
                                )
                            } else {
                                activeStyleFields.take(24).forEachIndexed { idx, field ->
                                    val currentVal = currentStylingValues[field.name.lowercase()]
                                        ?: field.initial
                                    val fieldType = field.type.lowercase()
                                    val displayName = field.name.split(' ', '_')
                                        .filter { it.isNotBlank() }
                                        .joinToString(" ") { w -> w.replaceFirstChar { it.uppercase() } }
                                    val rowBg = if (idx % 2 == 1) {
                                        MaterialTheme.colorScheme.surfaceContainerLow
                                    } else {
                                        MaterialTheme.colorScheme.surface
                                    }

                                    when {
                                        fieldType == "boolean" -> {
                                            val isChecked = currentVal.equals("yes", ignoreCase = true) ||
                                                currentVal.equals("true", ignoreCase = true)
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .background(rowBg)
                                                    .padding(horizontal = 10.dp, vertical = 5.dp)
                                                    .testTag("styling_opt_${field.name.replace(' ', '_')}"),
                                                verticalAlignment = Alignment.CenterVertically,
                                            ) {
                                                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                                    Text(
                                                        text = displayName,
                                                        style = MaterialTheme.typography.bodySmall,
                                                        fontWeight = FontWeight.Medium,
                                                    )
                                                    if (field.description.isNotBlank()) {
                                                        Text(
                                                            text = field.description,
                                                            style = MaterialTheme.typography.labelSmall,
                                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                            maxLines = 2,
                                                            overflow = TextOverflow.Ellipsis,
                                                        )
                                                    }
                                                }
                                                Switch(
                                                    checked = isChecked,
                                                    onCheckedChange = { checked ->
                                                        onUpdateStylingOption(field.name, if (checked) "yes" else "no")
                                                    },
                                                )
                                            }
                                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                                        }

                                        fieldType == "choice" && field.choices.isNotEmpty() -> {
                                            Column(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .background(rowBg)
                                                    .padding(horizontal = 10.dp, vertical = 6.dp)
                                                    .testTag("styling_opt_${field.name.replace(' ', '_')}"),
                                                verticalArrangement = Arrangement.spacedBy(4.dp),
                                            ) {
                                                Text(
                                                    text = displayName,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    fontWeight = FontWeight.Medium,
                                                )
                                                Row(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .horizontalScroll(rememberScrollState()),
                                                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                                                ) {
                                                    field.choices.take(12).forEach { choice ->
                                                        FilterChip(
                                                            selected = currentVal.equals(choice, ignoreCase = true),
                                                            onClick = { onUpdateStylingOption(field.name, choice) },
                                                            label = { Text(choice, style = MaterialTheme.typography.labelSmall) },
                                                        )
                                                    }
                                                }
                                            }
                                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                                        }

                                        fieldType != "info" -> {
                                            Box(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .background(rowBg)
                                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                                            ) {
                                                OutlinedTextField(
                                                    value = currentVal,
                                                    onValueChange = { onUpdateStylingOption(field.name, it) },
                                                    label = { Text(displayName) },
                                                    placeholder = field.description.takeIf { it.isNotBlank() }?.let { desc ->
                                                        { Text(desc, maxLines = 1) }
                                                    },
                                                    singleLine = true,
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .testTag("styling_opt_${field.name.replace(' ', '_')}"),
                                                )
                                            }
                                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // Physical 1:1 Card Profile Selector
                item {
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = "Physical 1:1 Card Profile",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                PhysicalCardProfile.entries.forEach { profile ->
                                    FilterChip(
                                        selected = settings.physicalProfile == profile,
                                        onClick = { onUpdatePhysicalProfile(profile) },
                                        label = { Text(profile.label, style = MaterialTheme.typography.labelSmall) },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val isWide = maxWidth >= 680.dp
        if (isWide) {
            Row(modifier = Modifier.fillMaxSize()) {
                styleChooserPane(Modifier.weight(0.48f).fillMaxHeight())
                VerticalDivider(color = MaterialTheme.colorScheme.outline)
                stylingInspectorPane(Modifier.weight(0.52f).fillMaxHeight())
            }
        } else {
            Column(modifier = Modifier.fillMaxSize()) {
                // Compact segmented toggle: Card Style | Styling Options (N)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surfaceContainerLow)
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    listOf(
                        0 to "Card Style (${gameStyles.size})",
                        1 to "Styling Options (${activeStyleFields.size})",
                    ).forEach { (idx, label) ->
                        val active = compactPaneIndex == idx
                        Surface(
                            shape = RoundedCornerShape(4.dp),
                            color = if (active) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                MaterialTheme.colorScheme.surface
                            },
                            border = BorderStroke(
                                1.dp,
                                if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .height(32.dp)
                                .clip(RoundedCornerShape(4.dp))
                                .clickable { compactPaneIndex = idx }
                                .testTag(if (idx == 0) "style_compact_chooser_tab" else "style_compact_options_tab"),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                    color = if (active) {
                                        MaterialTheme.colorScheme.onPrimaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                if (compactPaneIndex == 0) {
                    styleChooserPane(Modifier.weight(1f).fillMaxWidth())
                } else {
                    stylingInspectorPane(Modifier.weight(1f).fillMaxWidth())
                }
            }
        }
    }
}
