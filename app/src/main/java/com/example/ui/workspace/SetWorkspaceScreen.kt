package com.example.ui.workspace

import android.net.Uri
import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.AccountTree
import androidx.compose.material.icons.filled.AddBox
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.CompareArrows
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.GridOn
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.MergeType
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.SaveAs
import androidx.compose.material.icons.filled.Style
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.fonts.FontEntry
import com.example.data.mse.CatalogSyncState
import com.example.data.mse.DiscoveredGame
import com.example.data.mse.DiscoveredStyle
import com.example.data.mse.MseSetArchive
import com.example.data.mse.MseSetInfo
import com.example.data.mse.MseStyleSpec
import com.example.data.mse.MseTemplateCatalog
import com.example.data.mse.ResolvedOfflineFrame
import com.example.data.settings.PhysicalCardProfile
import com.example.data.settings.StudioSettings
import com.example.domain.comparison.CardOrigin
import com.example.domain.comparison.SplitOffSetManifest
import com.example.domain.frameworks.UniversalCardFramework
import com.example.domain.telemetry.TelemetryInteractionType
import com.example.ui.BridgeHealthState
import com.example.ui.CardRenderState
import com.example.ui.components.BridgeStatusDotButton
import com.example.ui.fonts.FontDropdownBottomSheet
import com.example.ui.telemetry.CardUsageReportsUiState
import com.example.ui.theme.StatusConnected
import com.example.ui.theme.StatusConnectedContainer
import com.example.ui.theme.StatusOfflineAmber
import java.io.File
import kotlin.math.roundToInt

private enum class MseWorkspaceTab(
    val labelRes: Int,
    val icon: ImageVector,
) {
    CARDS(R.string.tab_cards, Icons.Default.Style),
    STYLE(R.string.tab_style, Icons.Default.Palette),
    SET_INFO(R.string.tab_set_info, Icons.Default.Description),
    KEYWORDS(R.string.tab_keywords, Icons.Default.Bookmark),
    STATS(R.string.tab_stats, Icons.Default.BarChart),
}

/**
 * Main Set Window — Authentic Desktop Magic Set Editor 2 (MSE2) Workspace.
 *
 * Deduplicated 3-Tier Desktop Chrome + Bottom Status Bar:
 * - Tier 1 (40dp): Window Title Bar (`←`, Set Title* — Magic Set Editor, Theme toggle, Bridge Dot, Overflow)
 * - Tier 2 (36dp): Grouped Desktop Icon Toolbar (`Save | Undo | Redo` | `B | I | ★` | `+ | ⧉ | ✕` | `⊞ | TT | PNG | 1:1`)
 * - Tier 3 (34dp): Folder-Style 5-Tab Bar (`Cards | Style | Set Info | Keywords | Stats`)
 * - Bottom (24dp): Slim Desktop Status Bar (`Card X / N • Style • 100% (1:1 IRL) • Frame Source`)
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SetWorkspaceScreen(
    settings: StudioSettings,
    archive: MseSetArchive,
    activeCardIndex: Int,
    hasUnsavedChanges: Boolean,
    canUndo: Boolean,
    canRedo: Boolean,
    styleSpec: MseStyleSpec,
    bridgeHealth: BridgeHealthState,
    renderState: CardRenderState,
    offlineFrame: ResolvedOfflineFrame?,
    cachedSymbols: Map<String, File> = emptyMap(),
    discoveredGames: List<DiscoveredGame>,
    discoveredStyles: List<DiscoveredStyle>,
    catalogSyncState: CatalogSyncState,
    fonts: List<FontEntry>,
    isFontBusy: Boolean,
    resolveLocalFontFile: (String?) -> File?,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onRefreshCatalog: () -> Unit,
    onSelectOfflineFrameVariant: (String) -> Unit,
    onRequestCloseSet: () -> Unit,
    onSaveSet: () -> Unit,
    onSaveSetAndClose: () -> Unit,
    onExportSetUri: (Uri) -> Unit,
    onExportCardPngUri: (Uri) -> Unit = {},
    onImportSetSymbolUri: (Uri) -> Unit = {},
    onLoadStyleUri: (Uri) -> Unit,
    onOpenBridgeSheet: () -> Unit,
    onOpenUpstreamSplits: () -> Unit,
    onOpenBridgeSettings: () -> Unit,
    onOpenNexusHub: () -> Unit = {},
    onSwitchToCardCoder: () -> Unit = {},
    onToggleDarkTheme: (Boolean) -> Unit = {},
    onSelectCard: (Int) -> Unit,
    onAddBlankCard: () -> Unit,
    onDuplicateCard: (Int) -> Unit,
    onDeleteCard: (Int) -> Unit,
    onUpdateCardFields: (Map<String, String?>) -> Unit,
    onEmbedCroppedArt: (ByteArray) -> Unit,
    onClearCardArt: () -> Unit,
    onUpdateSetInfo: (MseSetInfo) -> Unit,
    onSwitchStylesheet: (DiscoveredStyle) -> Unit,
    onAddKeyword: (keyword: String, match: String, reminder: String, rules: String) -> Unit,
    onUpdateKeyword: (index: Int, keyword: String, match: String, reminder: String, rules: String) -> Unit,
    onDeleteKeyword: (index: Int) -> Unit,
    onUpdateCalibrationScale: (Float) -> Unit,
    onToggleCalibrationLock: (Boolean) -> Unit,
    onUpdatePhysicalProfile: (PhysicalCardProfile) -> Unit,
    onApplyReadyFont: (FontEntry) -> Unit,
    onDownloadOpenFont: (FontEntry) -> Unit,
    onImportPurchasedFont: (Uri, String) -> Unit,
    splitOffManifest: SplitOffSetManifest? = null,
    universalFrameworks: List<UniversalCardFramework> = emptyList(),
    activeFramework: UniversalCardFramework? = null,
    usageReportsState: CardUsageReportsUiState = CardUsageReportsUiState(),
    githubPat: String = "",
    onBranchAlternateLoreVariant: (Int) -> Unit = {},
    onOpenSetComparison: () -> Unit = {},
    onCompareWithParentOfficialSet: (SplitOffSetManifest) -> Unit = {},
    onMergeExternalMseSetUri: (Uri, CardOrigin) -> Unit = { _, _ -> },
    onApplyDynamicFieldMapping: (Map<String, String>, UniversalCardFramework?) -> Unit = { _, _ -> },
    onSelectUniversalFramework: (UniversalCardFramework) -> Unit = {},
    onGenerateFrameworkScaffold: (UniversalCardFramework) -> Unit = {},
    onPullUsageReports: (String) -> Unit = {},
    onImportUsageReportUri: (Uri) -> Unit = {},
    onSelectUsageOriginFilter: (CardOrigin?) -> Unit = {},
    onSelectUsageInteractionFilter: (TelemetryInteractionType?) -> Unit = {},
    onUsageSearchQueryChanged: (String) -> Unit = {},
    onEditTelemetryCardInStudio: (String, String) -> Unit = { _, _ -> },
    onBranchTelemetryCardVariant: (String, String) -> Unit = { _, _ -> },
    isDeviceOnline: Boolean = false,
    onSyncFramesOnline: () -> Unit = {},
    onUpdateStylingOption: (optionKey: String, optionValue: String) -> Unit = { _, _ -> },
    modifier: Modifier = Modifier,
) {
    var selectedTabIndex by rememberSaveable { mutableIntStateOf(0) }
    var showFontSheet by remember { mutableStateOf(false) }
    var showOverflowMenu by remember { mutableStateOf(false) }
    var showCalibrationSheet by remember { mutableStateOf(false) }
    var showUnsavedDialog by remember { mutableStateOf(false) }
    var showFieldMapperDialog by remember { mutableStateOf(false) }

    // Desktop MSE2 Workspace Interactive States
    var showFieldGuides by rememberSaveable { mutableStateOf(false) }
    var pendingFormatAction by remember { mutableStateOf<MseFormatAction?>(null) }
    var liveZoomScale by remember { mutableFloatStateOf(1.0f) }
    var snapToIrlTrigger by remember { mutableIntStateOf(0) }

    val activeCard = archive.document.cards.getOrNull(activeCardIndex)

    val missingFontCount = remember(fonts) {
        fonts.count { it.detectedMissingInTemplate && !it.availability.isReady }
    }

    val activeDiscoveredStyle = remember(archive.document.game, archive.document.stylesheet, discoveredStyles) {
        discoveredStyles.firstOrNull {
            it.gameId.equals(archive.document.game, ignoreCase = true) &&
                it.stylesheetId.equals(archive.document.stylesheet, ignoreCase = true)
        }
    }

    val localSelectedFontFile = remember(settings.selectedFontFamily, fonts) {
        resolveLocalFontFile(settings.selectedFontFamily)
    }

    val embeddedSetSymbolBytes = remember(archive.document.setInfo.symbolFile, archive.embeddedBlobs) {
        archive.document.setInfo.symbolFile?.let { archive.embeddedBlobs[it] }
    }

    val exportSetLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/zip"),
    ) { uri: Uri? ->
        if (uri != null) onExportSetUri(uri)
    }

    val exportCardPngLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("image/png"),
    ) { uri: Uri? ->
        if (uri != null) onExportCardPngUri(uri)
    }

    val loadStyleLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri: Uri? ->
        if (uri != null) onLoadStyleUri(uri)
    }

    val mergeExternalSetLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri: Uri? ->
        if (uri != null) onMergeExternalMseSetUri(uri, CardOrigin.ORIGINAL_OC_CARD)
    }

    val launchExportPng = {
        val safeName = (activeCard?.name?.trim()?.takeIf { it.isNotEmpty() } ?: "card_${activeCardIndex + 1}")
            .replace(Regex("[^a-zA-Z0-9_-]+"), "_")
            .trim('_')
            .ifEmpty { "card_${activeCardIndex + 1}" }
        exportCardPngLauncher.launch("$safeName.png")
    }

    val handleBackNavigation = {
        if (hasUnsavedChanges) {
            showUnsavedDialog = true
        } else {
            onRequestCloseSet()
        }
    }

    BackHandler(onBack = handleBackNavigation)

    Column(modifier = modifier.fillMaxSize()) {
        // ---- TIER 1: Slim Desktop Window Title Bar (40dp) ----
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainer,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(40.dp)
                    .padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(
                    onClick = handleBackNavigation,
                    modifier = Modifier
                        .size(34.dp)
                        .testTag("workspace_back_button"),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Back to Welcome Window",
                        modifier = Modifier.size(18.dp),
                    )
                }

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 6.dp),
                ) {
                    val dirtyStar = if (hasUnsavedChanges) "*" else ""
                    Text(
                        text = "${archive.document.setTitle}$dirtyStar — Magic Set Editor",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "${MseTemplateCatalog.displayGameName(archive.document.game, discoveredGames)} • ${styleSpec.shortName}",
                        fontSize = 10.sp,
                        lineHeight = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                IconButton(
                    onClick = { onToggleDarkTheme(!settings.darkTheme) },
                    modifier = Modifier
                        .size(32.dp)
                        .testTag("workspace_theme_toggle"),
                ) {
                    Icon(
                        imageVector = if (settings.darkTheme) Icons.Default.LightMode else Icons.Default.DarkMode,
                        contentDescription = "Toggle Light/Dark Theme",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(17.dp),
                    )
                }

                BridgeStatusDotButton(
                    healthState = bridgeHealth,
                    onClick = onOpenBridgeSheet,
                )

                Box {
                    IconButton(
                        onClick = { showOverflowMenu = true },
                        modifier = Modifier
                            .size(32.dp)
                            .testTag("workspace_overflow_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Default.MoreVert,
                            contentDescription = "More set options",
                            modifier = Modifier.size(18.dp),
                        )
                    }

                    DropdownMenu(
                        expanded = showOverflowMenu,
                        onDismissRequest = { showOverflowMenu = false },
                    ) {
                        DropdownMenuItem(
                            text = { Text("Export Card PNG…") },
                            leadingIcon = { Icon(Icons.Default.Image, contentDescription = null) },
                            onClick = {
                                showOverflowMenu = false
                                launchExportPng()
                            },
                        )
                        DropdownMenuItem(
                            text = { Text("Export .mse-set…") },
                            leadingIcon = { Icon(Icons.Default.SaveAs, contentDescription = null) },
                            onClick = {
                                showOverflowMenu = false
                                exportSetLauncher.launch(archive.displayName.ifBlank { "set.mse-set" })
                            },
                        )
                        DropdownMenuItem(
                            text = { Text("Load .mse-style…") },
                            leadingIcon = { Icon(Icons.Default.Style, contentDescription = null) },
                            onClick = {
                                showOverflowMenu = false
                                loadStyleLauncher.launch(arrayOf("*/*"))
                            },
                        )
                        DropdownMenuItem(
                            text = { Text("Calibrate 1:1 Scale") },
                            leadingIcon = { Icon(Icons.Default.Tune, contentDescription = null) },
                            onClick = {
                                showOverflowMenu = false
                                showCalibrationSheet = true
                            },
                        )
                        HorizontalDivider()
                        DropdownMenuItem(
                            text = { Text("Compare Set vs. Official…") },
                            leadingIcon = { Icon(Icons.Default.CompareArrows, contentDescription = null) },
                            onClick = {
                                showOverflowMenu = false
                                onOpenSetComparison()
                            },
                        )
                        DropdownMenuItem(
                            text = { Text("Merge External .mse-set…") },
                            leadingIcon = { Icon(Icons.Default.MergeType, contentDescription = null) },
                            onClick = {
                                showOverflowMenu = false
                                mergeExternalSetLauncher.launch(arrayOf("application/zip", "application/octet-stream", "*/*"))
                            },
                        )
                        DropdownMenuItem(
                            text = { Text("Style Field Mapper…") },
                            leadingIcon = { Icon(Icons.Default.SwapHoriz, contentDescription = null) },
                            onClick = {
                                showOverflowMenu = false
                                showFieldMapperDialog = true
                            },
                        )
                        HorizontalDivider()
                        DropdownMenuItem(
                            text = { Text("Switch to Card Coder (DataEditorX)") },
                            leadingIcon = { Icon(Icons.Default.Code, contentDescription = null) },
                            onClick = {
                                showOverflowMenu = false
                                onSwitchToCardCoder()
                            },
                        )
                        DropdownMenuItem(
                            text = { Text(if (settings.darkTheme) "Classic MSE Light Theme" else "Dark Drafting Theme") },
                            leadingIcon = {
                                Icon(
                                    imageVector = if (settings.darkTheme) Icons.Default.LightMode else Icons.Default.DarkMode,
                                    contentDescription = null,
                                )
                            },
                            onClick = {
                                showOverflowMenu = false
                                onToggleDarkTheme(!settings.darkTheme)
                            },
                        )
                        HorizontalDivider()
                        DropdownMenuItem(
                            text = { Text("Upstream Splits (MSE & DataEditorX)") },
                            leadingIcon = { Icon(Icons.Default.CloudSync, contentDescription = null) },
                            onClick = {
                                showOverflowMenu = false
                                onOpenUpstreamSplits()
                            },
                        )
                        DropdownMenuItem(
                            text = { Text("Bridge Settings") },
                            leadingIcon = { Icon(Icons.Default.Terminal, contentDescription = null) },
                            onClick = {
                                showOverflowMenu = false
                                onOpenBridgeSettings()
                            },
                        )
                        DropdownMenuItem(
                            text = { Text("Nexus Hub & Engine Sync") },
                            leadingIcon = { Icon(Icons.Default.Hub, contentDescription = null) },
                            onClick = {
                                showOverflowMenu = false
                                onOpenNexusHub()
                            },
                        )
                    }
                }
            }
        }

        // ---- TIER 2: Grouped Desktop MSE2 Compact Icon Toolbar (36dp) ----
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(35.dp)
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    // Group 1: Save | Undo | Redo
                    MseDesktopIconButton(
                        icon = Icons.Default.Save,
                        contentDescription = "Save set",
                        active = hasUnsavedChanges,
                        showAmberDot = hasUnsavedChanges,
                        onClick = onSaveSet,
                        testTag = "workspace_save_button",
                    )
                    MseDesktopIconButton(
                        icon = Icons.AutoMirrored.Filled.Undo,
                        contentDescription = "Undo",
                        enabled = canUndo,
                        onClick = onUndo,
                        testTag = "workspace_undo_button",
                    )
                    MseDesktopIconButton(
                        icon = Icons.AutoMirrored.Filled.Redo,
                        contentDescription = "Redo",
                        enabled = canRedo,
                        onClick = onRedo,
                        testTag = "workspace_redo_button",
                    )

                    MseToolbarDivider()

                    // Group 2: Text Formatting (B | I | ★ Symbol)
                    MseDesktopGlyphButton(
                        glyph = "B",
                        contentDescription = "Bold",
                        fontWeight = FontWeight.ExtraBold,
                        onClick = {
                            selectedTabIndex = MseWorkspaceTab.CARDS.ordinal
                            pendingFormatAction = MseFormatAction.Bold
                        },
                        testTag = "mse_toolbar_bold",
                    )
                    MseDesktopGlyphButton(
                        glyph = "I",
                        contentDescription = "Italic",
                        fontStyle = FontStyle.Italic,
                        fontWeight = FontWeight.SemiBold,
                        onClick = {
                            selectedTabIndex = MseWorkspaceTab.CARDS.ordinal
                            pendingFormatAction = MseFormatAction.Italic
                        },
                        testTag = "mse_toolbar_italic",
                    )
                    MseDesktopGlyphButton(
                        glyph = "★",
                        contentDescription = "Symbol Tag",
                        fontWeight = FontWeight.Bold,
                        onClick = {
                            selectedTabIndex = MseWorkspaceTab.CARDS.ordinal
                            pendingFormatAction = MseFormatAction.SymbolTag
                        },
                        testTag = "mse_toolbar_symbol",
                    )

                    MseToolbarDivider()

                    // Group 3: Card CRUD (+ | ⧉ | ✕)
                    MseDesktopIconButton(
                        icon = Icons.Default.AddBox,
                        contentDescription = "Add Card",
                        onClick = {
                            selectedTabIndex = MseWorkspaceTab.CARDS.ordinal
                            onAddBlankCard()
                        },
                        testTag = "mse_toolbar_add_card",
                    )
                    MseDesktopIconButton(
                        icon = Icons.Default.ContentCopy,
                        contentDescription = "Duplicate Card",
                        enabled = archive.document.cards.isNotEmpty(),
                        onClick = { onDuplicateCard(activeCardIndex) },
                        testTag = "mse_toolbar_duplicate_card",
                    )
                    MseDesktopIconButton(
                        icon = Icons.Default.DeleteOutline,
                        contentDescription = "Delete Card",
                        enabled = archive.document.cards.size > 1,
                        onClick = { onDeleteCard(activeCardIndex) },
                        testTag = "mse_toolbar_delete_card",
                    )

                    MseToolbarDivider()

                    // Group 4: Studio Tools (Field Guides | Fonts | Export PNG | 1:1 Scale)
                    MseDesktopIconButton(
                        icon = Icons.Default.GridOn,
                        contentDescription = "Toggle Field Guides",
                        active = showFieldGuides,
                        onClick = { showFieldGuides = !showFieldGuides },
                        testTag = "mse_toolbar_guides",
                    )
                    MseDesktopToolbarChip(
                        icon = Icons.Default.TextFields,
                        label = if (missingFontCount > 0) "TT ($missingFontCount)" else "TT",
                        active = missingFontCount > 0,
                        onClick = { showFontSheet = true },
                        testTag = "workspace_font_button",
                    )
                    MseDesktopToolbarChip(
                        icon = Icons.Default.Image,
                        label = "PNG",
                        onClick = launchExportPng,
                        testTag = "mse_toolbar_export_png",
                    )
                    MseDesktopToolbarChip(
                        icon = Icons.Default.Tune,
                        label = "1:1",
                        onClick = {
                            snapToIrlTrigger++
                            showCalibrationSheet = true
                        },
                        testTag = "mse_toolbar_scale",
                    )
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            }
        }

        // ---- TIER 3: Folder-Style 5-Tab Bar with Icons (34dp) ----
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column {
                BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                    val minRowWidth = maxWidth
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .widthIn(min = minRowWidth)
                            .padding(start = 6.dp, end = 6.dp, top = 3.dp),
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                        verticalAlignment = Alignment.Bottom,
                    ) {
                        MseWorkspaceTab.entries.forEachIndexed { index, tab ->
                            val selected = selectedTabIndex == index
                            val tabShape = RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp)
                            Surface(
                                shape = tabShape,
                                color = if (selected) {
                                    MaterialTheme.colorScheme.surface
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainerLow
                                },
                                border = BorderStroke(
                                    width = 1.dp,
                                    color = if (selected) {
                                        MaterialTheme.colorScheme.outline
                                    } else {
                                        MaterialTheme.colorScheme.outlineVariant
                                    },
                                ),
                                modifier = Modifier
                                    .weight(1f, fill = false)
                                    .height(if (selected) 33.dp else 30.dp)
                                    .widthIn(min = 62.dp)
                                    .clip(tabShape)
                                    .clickable { selectedTabIndex = index }
                                    .testTag("workspace_tab_${tab.name.lowercase()}"),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
                                ) {
                                    Icon(
                                        imageVector = tab.icon,
                                        contentDescription = null,
                                        tint = if (selected) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                        modifier = Modifier.size(13.dp),
                                    )
                                    Text(
                                        text = stringResource(tab.labelRes),
                                        fontSize = 11.sp,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                        color = if (selected) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                        maxLines = 1,
                                        softWrap = false,
                                    )
                                }
                            }
                        }
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outline)
            }
        }

        // ---- Split-Off Set Lineage Banner (Canon Lore Preservation Guarantee) ----
        if (splitOffManifest != null) {
            val preservedCanonNow = remember(archive.document.cards) {
                archive.document.cards.count { it.isCanonOriginal }
            }
            val expectedCanon = splitOffManifest.preservedCanonCardCount
            val isIntact = preservedCanonNow >= expectedCanon
            Surface(
                color = if (isIntact) StatusConnectedContainer.copy(alpha = 0.72f) else MaterialTheme.colorScheme.errorContainer,
                border = BorderStroke(
                    width = 1.dp,
                    color = if (isIntact) StatusConnected.copy(alpha = 0.55f) else MaterialTheme.colorScheme.error,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("workspace_split_off_banner"),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.AccountTree,
                        contentDescription = "Split-Off Set Lineage",
                        tint = if (isIntact) StatusConnected else MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(15.dp),
                    )
                    Text(
                        text = "Split from: ${splitOffManifest.parentOfficialSetName} • $preservedCanonNow/$expectedCanon Canon Kept",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    FilledTonalButton(
                        onClick = { onCompareWithParentOfficialSet(splitOffManifest) },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                        modifier = Modifier
                            .height(26.dp)
                            .testTag("workspace_compare_parent_button"),
                    ) {
                        Text("Compare", style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }

        // ---- Active MSE Tab Content ----
        Box(modifier = Modifier.weight(1f)) {
            when (MseWorkspaceTab.entries[selectedTabIndex]) {
                MseWorkspaceTab.CARDS -> {
                    CardsTabContent(
                        settings = settings,
                        archive = archive,
                        splitOffManifest = splitOffManifest,
                        activeFramework = activeFramework,
                        activeCardIndex = activeCardIndex,
                        styleSpec = styleSpec,
                        activeDiscoveredStyle = activeDiscoveredStyle,
                        renderState = renderState,
                        offlineFrame = offlineFrame,
                        cachedSymbols = cachedSymbols,
                        localSelectedFontFile = localSelectedFontFile,
                        showCalibrationSheet = showCalibrationSheet,
                        onDismissCalibrationSheet = { showCalibrationSheet = false },
                        onOpenCalibrationSheet = { showCalibrationSheet = true },
                        onJumpToStyleTab = { selectedTabIndex = MseWorkspaceTab.STYLE.ordinal },
                        onSelectOfflineFrameVariant = onSelectOfflineFrameVariant,
                        onSelectCard = onSelectCard,
                        onAddBlankCard = onAddBlankCard,
                        onDuplicateCard = onDuplicateCard,
                        onDeleteCard = onDeleteCard,
                        onBranchAlternateLoreVariant = onBranchAlternateLoreVariant,
                        onUpdateCardFields = onUpdateCardFields,
                        onEmbedCroppedArt = onEmbedCroppedArt,
                        onClearCardArt = onClearCardArt,
                        onUpdateCalibrationScale = onUpdateCalibrationScale,
                        onToggleCalibrationLock = onToggleCalibrationLock,
                        onUpdatePhysicalProfile = onUpdatePhysicalProfile,
                        isDeviceOnline = isDeviceOnline,
                        onLoadLocalStyleUri = onLoadStyleUri,
                        onSyncFramesOnline = onSyncFramesOnline,
                        showFieldGuides = showFieldGuides,
                        pendingFormatAction = pendingFormatAction,
                        onFormatActionConsumed = { pendingFormatAction = null },
                        onZoomScaleChanged = { liveZoomScale = it },
                        snapToIrlTrigger = snapToIrlTrigger,
                    )
                }

                MseWorkspaceTab.STYLE -> {
                    StyleTabContent(
                        archive = archive,
                        styleSpec = styleSpec,
                        settings = settings,
                        discoveredGames = discoveredGames,
                        discoveredStyles = discoveredStyles,
                        universalFrameworks = universalFrameworks,
                        activeFramework = activeFramework,
                        catalogSyncState = catalogSyncState,
                        missingFontCount = missingFontCount,
                        onRefreshCatalog = onRefreshCatalog,
                        onSwitchStylesheet = onSwitchStylesheet,
                        onUpdateStylingOption = onUpdateStylingOption,
                        onSelectUniversalFramework = onSelectUniversalFramework,
                        onGenerateFrameworkScaffold = onGenerateFrameworkScaffold,
                        onOpenFieldMapper = { showFieldMapperDialog = true },
                        onLoadStyleUri = onLoadStyleUri,
                        onUpdatePhysicalProfile = onUpdatePhysicalProfile,
                        onOpenFontDropdown = { showFontSheet = true },
                    )
                }

                MseWorkspaceTab.SET_INFO -> {
                    SetInfoTabContent(
                        setInfo = archive.document.setInfo,
                        embeddedSymbolBytes = embeddedSetSymbolBytes,
                        onUpdateSetInfo = onUpdateSetInfo,
                        onImportSetSymbolUri = onImportSetSymbolUri,
                    )
                }

                MseWorkspaceTab.KEYWORDS -> {
                    KeywordsTabContent(
                        keywords = archive.document.keywords,
                        cards = archive.document.cards,
                        onAddKeyword = onAddKeyword,
                        onUpdateKeyword = onUpdateKeyword,
                        onDeleteKeyword = onDeleteKeyword,
                    )
                }

                MseWorkspaceTab.STATS -> {
                    StatsTabContent(
                        archive = archive,
                        usageReportsState = usageReportsState,
                        githubPat = githubPat,
                        onOpenSetComparison = onOpenSetComparison,
                        onPullUsageReports = onPullUsageReports,
                        onImportUsageReportUri = onImportUsageReportUri,
                        onSelectUsageOriginFilter = onSelectUsageOriginFilter,
                        onSelectUsageInteractionFilter = onSelectUsageInteractionFilter,
                        onUsageSearchQueryChanged = onUsageSearchQueryChanged,
                        onEditTelemetryCardInStudio = { cardId, cardName ->
                            onEditTelemetryCardInStudio(cardId, cardName)
                            selectedTabIndex = MseWorkspaceTab.CARDS.ordinal
                        },
                        onBranchTelemetryCardVariant = { cardId, cardName ->
                            onBranchTelemetryCardVariant(cardId, cardName)
                            selectedTabIndex = MseWorkspaceTab.CARDS.ordinal
                        },
                    )
                }
            }
        }

        // ---- Slim Bottom Desktop MSE2 Status Bar (24dp) ----
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainer,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("mse_bottom_status_bar"),
        ) {
            Column {
                HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(23.dp)
                        .padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    val cardCount = archive.document.cards.size
                    val cardNum = if (cardCount > 0) activeCardIndex + 1 else 0
                    Text(
                        text = "Card $cardNum / $cardCount • ${styleSpec.shortName}",
                        fontSize = 10.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )

                    val zoomPct = (liveZoomScale * 100f).roundToInt()
                    Text(
                        text = "$zoomPct% (1:1 IRL)",
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .clip(RoundedCornerShape(3.dp))
                            .clickable { snapToIrlTrigger++ }
                            .padding(horizontal = 6.dp),
                    )

                    val (sourceLabel, sourceColor) = when {
                        renderState is CardRenderState.Rendered -> "Bridge Online" to StatusConnected
                        offlineFrame?.isLoading == true -> "Loading Frame…" to MaterialTheme.colorScheme.primary
                        offlineFrame?.isFallbackFrame == true -> "M15 Fallback" to StatusOfflineAmber
                        offlineFrame?.activeVariant != null -> "Cached Frame" to StatusConnected
                        else -> "No Frame" to StatusOfflineAmber
                    }
                    Text(
                        text = sourceLabel,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = sourceColor,
                        modifier = Modifier
                            .clip(RoundedCornerShape(3.dp))
                            .clickable {
                                if (offlineFrame?.activeVariant == null && isDeviceOnline) {
                                    onSyncFramesOnline()
                                } else {
                                    showCalibrationSheet = true
                                }
                            }
                            .padding(horizontal = 4.dp),
                    )
                }
            }
        }
    }

    if (showFieldMapperDialog) {
        StyleFieldMapperDialog(
            archive = archive,
            frameworks = universalFrameworks,
            initialTargetFramework = activeFramework,
            onDismiss = { showFieldMapperDialog = false },
            onApplyMapping = { fieldMapping, targetFramework ->
                showFieldMapperDialog = false
                onApplyDynamicFieldMapping(fieldMapping, targetFramework)
            },
        )
    }

    if (showFontSheet) {
        FontDropdownBottomSheet(
            fonts = fonts,
            selectedFontFamily = settings.selectedFontFamily,
            isBusy = isFontBusy,
            onDismiss = { showFontSheet = false },
            onApplyReadyFont = onApplyReadyFont,
            onDownloadOpenFont = onDownloadOpenFont,
            onImportPurchasedFont = onImportPurchasedFont,
        )
    }

    if (showUnsavedDialog) {
        AlertDialog(
            onDismissRequest = { showUnsavedDialog = false },
            title = { Text("Save changes to '${archive.document.setTitle}'?") },
            text = {
                Text(
                    text = "You have unsaved edits in this set. Save before returning to the Welcome Window?",
                    style = MaterialTheme.typography.bodyMedium,
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showUnsavedDialog = false
                        onSaveSetAndClose()
                    }
                ) {
                    Text("Save & Close")
                }
            },
            dismissButton = {
                Row {
                    TextButton(
                        onClick = {
                            showUnsavedDialog = false
                            onRequestCloseSet()
                        }
                    ) {
                        Text("Discard")
                    }
                    TextButton(onClick = { showUnsavedDialog = false }) {
                        Text("Cancel")
                    }
                }
            },
        )
    }
}

@Composable
private fun MseToolbarDivider() {
    Box(
        modifier = Modifier
            .padding(horizontal = 2.dp)
            .width(1.dp)
            .height(20.dp)
            .background(MaterialTheme.colorScheme.outlineVariant),
    )
}

@Composable
private fun MseDesktopIconButton(
    icon: ImageVector,
    contentDescription: String,
    enabled: Boolean = true,
    active: Boolean = false,
    showAmberDot: Boolean = false,
    onClick: () -> Unit,
    testTag: String,
) {
    Surface(
        shape = RoundedCornerShape(3.dp),
        color = if (active) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            width = 1.dp,
            color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
        ),
        modifier = Modifier
            .size(28.dp)
            .clip(RoundedCornerShape(3.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .testTag(testTag),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = when {
                    !enabled -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
                    active -> MaterialTheme.colorScheme.primary
                    else -> MaterialTheme.colorScheme.onSurface
                },
                modifier = Modifier.size(16.dp),
            )
            if (showAmberDot) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .offset(x = (-3).dp, y = 3.dp)
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(StatusOfflineAmber),
                )
            }
        }
    }
}

@Composable
private fun MseDesktopGlyphButton(
    glyph: String,
    contentDescription: String,
    fontWeight: FontWeight = FontWeight.Bold,
    fontStyle: FontStyle = FontStyle.Normal,
    onClick: () -> Unit,
    testTag: String,
) {
    Surface(
        shape = RoundedCornerShape(3.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .size(28.dp)
            .clip(RoundedCornerShape(3.dp))
            .clickable(onClick = onClick)
            .testTag(testTag),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                text = glyph,
                fontSize = 12.sp,
                fontWeight = fontWeight,
                fontStyle = fontStyle,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}

@Composable
private fun MseDesktopToolbarChip(
    icon: ImageVector,
    label: String,
    enabled: Boolean = true,
    active: Boolean = false,
    onClick: () -> Unit,
    testTag: String,
) {
    Surface(
        shape = RoundedCornerShape(3.dp),
        color = if (active) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            width = 1.dp,
            color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
        ),
        modifier = Modifier
            .height(28.dp)
            .clip(RoundedCornerShape(3.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .testTag(testTag),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = if (enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f),
                modifier = Modifier.size(13.dp),
            )
            Text(
                text = label,
                fontSize = 10.5.sp,
                fontWeight = FontWeight.Medium,
                color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f),
                maxLines = 1,
            )
        }
    }
}
