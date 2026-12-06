package com.example.ui.workspace

import android.net.Uri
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CompareArrows
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.mse.MseCardView
import com.example.data.mse.MseSetArchive
import com.example.domain.comparison.CardOrigin
import com.example.domain.telemetry.TelemetryInteractionType
import com.example.ui.telemetry.CardUsageReportsContent
import com.example.ui.telemetry.CardUsageReportsUiState

private enum class MseStatsDimension(val label: String) {
    COST("Mana Cost"),
    COLOR("Color"),
    TYPE("Card Type"),
    RARITY("Rarity"),
    POWER("Power"),
    TOUGHNESS("Toughness"),
    COLOR_X_COST("Color × Cost"),
}

private data class StatBucket(
    val label: String,
    val count: Int,
    val color: Color,
)

private data class ColorCostMatrixRow(
    val colorLabel: String,
    val swatch: Color,
    val countsByCost: IntArray, // indices 0..6 (0,1,2,3,4,5,6+)
    val rowTotal: Int,
)

private data class SetStatistics(
    val totalCards: Int,
    val cardsWithArt: Int,
    val namedCards: Int,
    val averageCost: Double,
    val colorBuckets: List<StatBucket>,
    val typeBuckets: List<StatBucket>,
    val rarityBuckets: List<StatBucket>,
    val powerBuckets: List<StatBucket>,
    val toughnessBuckets: List<StatBucket>,
    val costCurve: List<StatBucket>,
    val colorCostMatrix: List<ColorCostMatrixRow>,
    val matrixColTotals: IntArray,
)

/**
 * Authentic Desktop Magic Set Editor 2 `Statistics` Tab:
 * - Left sidebar dimension selector on wide screens (`>= 680.dp`), chip strip on phones.
 * - Dimensions: `Mana Cost`, `Color`, `Card Type`, `Rarity`, `Power`, `Toughness`, and `Color × Cost` 2D Matrix.
 * - Preserves `Usage & Interactions` telemetry sub-tab and Official Set Comparison launcher.
 */
@Composable
fun StatsTabContent(
    archive: MseSetArchive,
    usageReportsState: CardUsageReportsUiState = CardUsageReportsUiState(),
    githubPat: String = "",
    onOpenSetComparison: () -> Unit = {},
    onPullUsageReports: (String) -> Unit = {},
    onImportUsageReportUri: (Uri) -> Unit = {},
    onSelectUsageOriginFilter: (CardOrigin?) -> Unit = {},
    onSelectUsageInteractionFilter: (TelemetryInteractionType?) -> Unit = {},
    onUsageSearchQueryChanged: (String) -> Unit = {},
    onEditTelemetryCardInStudio: (cardId: String, cardName: String) -> Unit = { _, _ -> },
    onBranchTelemetryCardVariant: (cardId: String, cardName: String) -> Unit = { _, _ -> },
    modifier: Modifier = Modifier,
) {
    val cards = archive.document.cards
    val stats = remember(cards) { computeSetStatistics(cards) }
    var subTab by remember { mutableIntStateOf(0) } // 0 = Set Stats, 1 = Usage & Interactions
    var selectedDimension by remember { mutableStateOf(MseStatsDimension.COST) }

    Column(modifier = modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surfaceContainerLow)
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = subTab == 0,
                    onClick = { subTab = 0 },
                    label = { Text("Set Stats") },
                    modifier = Modifier.testTag("stats_subtab_set"),
                )
                FilterChip(
                    selected = subTab == 1,
                    onClick = { subTab = 1 },
                    label = {
                        Text(
                            if (usageReportsState.dashboard.totalReportsCount > 0) {
                                "Usage (${usageReportsState.dashboard.totalReportsCount})"
                            } else {
                                "Usage & Interactions"
                            }
                        )
                    },
                    modifier = Modifier.testTag("stats_subtab_usage"),
                )
            }

            FilledTonalButton(
                onClick = onOpenSetComparison,
                shape = RoundedCornerShape(4.dp),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                modifier = Modifier.testTag("stats_compare_set_button"),
            ) {
                Icon(Icons.Default.CompareArrows, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Compare Set", style = MaterialTheme.typography.labelSmall, maxLines = 1)
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

        if (subTab == 1) {
            CardUsageReportsContent(
                uiState = usageReportsState,
                githubPat = githubPat,
                hasActiveSetOpen = true,
                onPullFromGitHub = onPullUsageReports,
                onImportFromUri = onImportUsageReportUri,
                onSelectOriginFilter = onSelectUsageOriginFilter,
                onSelectInteractionFilter = onSelectUsageInteractionFilter,
                onSearchQueryChanged = onUsageSearchQueryChanged,
                onEditCardInStudio = onEditTelemetryCardInStudio,
                onBranchCardVariant = onBranchTelemetryCardVariant,
                modifier = Modifier.weight(1f),
            )
            return
        }

        val activeBuckets = when (selectedDimension) {
            MseStatsDimension.COST -> stats.costCurve
            MseStatsDimension.COLOR -> stats.colorBuckets
            MseStatsDimension.TYPE -> stats.typeBuckets
            MseStatsDimension.RARITY -> stats.rarityBuckets
            MseStatsDimension.POWER -> stats.powerBuckets
            MseStatsDimension.TOUGHNESS -> stats.toughnessBuckets
            MseStatsDimension.COLOR_X_COST -> stats.costCurve
        }

        BoxWithConstraints(modifier = Modifier.weight(1f).fillMaxWidth()) {
            val isWide = maxWidth >= 680.dp

            val chartBody: @Composable (Modifier) -> Unit = { bodyMod ->
                LazyColumn(
                    modifier = bodyMod
                        .padding(horizontal = 12.dp)
                        .testTag("stats_tab_list"),
                    contentPadding = PaddingValues(vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    // ---- Top Summary KPI Strip ----
                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            MetricTile(
                                label = "Cards",
                                value = stats.totalCards.toString(),
                                modifier = Modifier.weight(1f),
                            )
                            MetricTile(
                                label = "Named",
                                value = "${stats.namedCards}/${stats.totalCards}",
                                modifier = Modifier.weight(1f),
                            )
                            MetricTile(
                                label = "With Art",
                                value = "${stats.cardsWithArt}/${stats.totalCards}",
                                modifier = Modifier.weight(1f),
                            )
                            MetricTile(
                                label = "Avg Cost",
                                value = if (stats.averageCost > 0.0) "%.1f".format(stats.averageCost) else "—",
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }

                    // ---- Compact Dimension Selector Strip (only when not wide sidebar) ----
                    if (!isWide) {
                        item {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                MseStatsDimension.entries.forEach { dim ->
                                    FilterChip(
                                        selected = selectedDimension == dim,
                                        onClick = { selectedDimension = dim },
                                        label = { Text(dim.label, style = MaterialTheme.typography.labelSmall) },
                                        modifier = Modifier.testTag("stats_dim_${dim.name.lowercase()}"),
                                    )
                                }
                            }
                        }
                    }

                    if (selectedDimension == MseStatsDimension.COLOR_X_COST) {
                        // ---- Classic Desktop MSE2 2D Color × Cost Cross-Tabulation Matrix ----
                        item {
                            ColorCostMatrixCard(
                                rows = stats.colorCostMatrix,
                                colTotals = stats.matrixColTotals,
                                grandTotal = stats.totalCards,
                            )
                        }
                    } else {
                        // ---- Active Dimension Vertical Bar Chart ----
                        item {
                            Surface(
                                shape = MaterialTheme.shapes.medium,
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(
                                    modifier = Modifier.padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Text(
                                        text = "${selectedDimension.label} Chart",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                    val maxBucket = activeBuckets.maxOfOrNull { it.count }?.coerceAtLeast(1) ?: 1
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(132.dp),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalAlignment = Alignment.Bottom,
                                    ) {
                                        activeBuckets.take(8).forEach { bucket ->
                                            val heightFraction = (bucket.count.toFloat() / maxBucket.toFloat()).coerceIn(0f, 1f)
                                            Column(
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .fillMaxHeight(),
                                                horizontalAlignment = Alignment.CenterHorizontally,
                                                verticalArrangement = Arrangement.Bottom,
                                            ) {
                                                Text(
                                                    text = if (bucket.count > 0) bucket.count.toString() else "",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.primary,
                                                )
                                                Spacer(Modifier.height(3.dp))
                                                Box(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .weight(1f),
                                                    contentAlignment = Alignment.BottomCenter,
                                                ) {
                                                    Box(
                                                        modifier = Modifier
                                                            .fillMaxWidth(0.76f)
                                                            .fillMaxHeight(
                                                                if (bucket.count == 0) 0.04f else heightFraction.coerceAtLeast(0.10f)
                                                            )
                                                            .clip(RoundedCornerShape(topStart = 3.dp, topEnd = 3.dp))
                                                            .background(
                                                                if (bucket.count > 0) bucket.color
                                                                else MaterialTheme.colorScheme.outlineVariant
                                                            ),
                                                    )
                                                }
                                                Spacer(Modifier.height(5.dp))
                                                Text(
                                                    text = bucket.label.take(7),
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    textAlign = TextAlign.Center,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        // ---- Active Dimension Detailed Breakdown Table ----
                        item {
                            DistributionCard(
                                title = "${selectedDimension.label} Breakdown",
                                buckets = activeBuckets,
                                total = stats.totalCards,
                            )
                        }
                    }
                }
            }

            if (isWide) {
                Row(modifier = Modifier.fillMaxSize()) {
                    // Classic Desktop MSE2 164dp Left Dimension Sidebar
                    Column(
                        modifier = Modifier
                            .width(164.dp)
                            .fillMaxHeight()
                            .background(MaterialTheme.colorScheme.surface),
                    ) {
                        Text(
                            text = "Dimensions",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                                .padding(horizontal = 10.dp, vertical = 7.dp),
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        MseStatsDimension.entries.forEach { dim ->
                            val selected = selectedDimension == dim
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(
                                        if (selected) MaterialTheme.colorScheme.primaryContainer
                                        else MaterialTheme.colorScheme.surface
                                    )
                                    .clickable { selectedDimension = dim }
                                    .padding(horizontal = 10.dp, vertical = 9.dp)
                                    .testTag("stats_dim_${dim.name.lowercase()}"),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = dim.label,
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                                    color = if (selected) {
                                        MaterialTheme.colorScheme.onPrimaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.onSurface
                                    },
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                        }
                    }
                    VerticalDivider(color = MaterialTheme.colorScheme.outline)
                    chartBody(Modifier.weight(1f).fillMaxHeight())
                }
            } else {
                chartBody(Modifier.fillMaxSize())
            }
        }
    }
}

@Composable
private fun ColorCostMatrixCard(
    rows: List<ColorCostMatrixRow>,
    colTotals: IntArray,
    grandTotal: Int,
) {
    val costHeaders = listOf("0", "1", "2", "3", "4", "5", "6+")
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("stats_color_cost_matrix"),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Text(
                text = "Color × Mana Cost Matrix",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            // Header row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Color",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1.6f),
                )
                costHeaders.forEach { h ->
                    Text(
                        text = h,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.weight(0.7f),
                    )
                }
                Text(
                    text = "Σ",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                    textAlign = TextAlign.End,
                    modifier = Modifier.weight(0.8f),
                )
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            rows.forEachIndexed { idx, row ->
                val bg = if (idx % 2 == 1) {
                    MaterialTheme.colorScheme.surfaceContainerLow
                } else {
                    MaterialTheme.colorScheme.surface
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(bg)
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        modifier = Modifier.weight(1.6f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(row.swatch),
                        )
                        Text(
                            text = row.colorLabel,
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    row.countsByCost.forEach { c ->
                        Text(
                            text = if (c > 0) c.toString() else "·",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = if (c > 0) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (c > 0) {
                                MaterialTheme.colorScheme.onSurface
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
                            },
                            textAlign = TextAlign.Center,
                            modifier = Modifier.weight(0.7f),
                        )
                    }
                    Text(
                        text = row.rowTotal.toString(),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary,
                        textAlign = TextAlign.End,
                        modifier = Modifier.weight(0.8f),
                    )
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
            }

            // Column totals row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Total",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1.6f),
                )
                colTotals.forEach { t ->
                    Text(
                        text = t.toString(),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.weight(0.7f),
                    )
                }
                Text(
                    text = grandTotal.toString(),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                    textAlign = TextAlign.End,
                    modifier = Modifier.weight(0.8f),
                )
            }
        }
    }
}

@Composable
private fun MetricTile(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 6.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun DistributionCard(
    title: String,
    buckets: List<StatBucket>,
    total: Int,
) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(9.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )

            val denominator = total.coerceAtLeast(1)
            buckets.forEach { bucket ->
                val ratio = (bucket.count.toFloat() / denominator.toFloat()).coerceIn(0f, 1f)
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(7.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(bucket.color),
                            )
                            Text(
                                text = bucket.label,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                        Text(
                            text = "${bucket.count} (${(ratio * 100).toInt()}%)",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(3.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                    ) {
                        if (ratio > 0f) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(ratio.coerceAtLeast(0.03f))
                                    .fillMaxHeight()
                                    .clip(RoundedCornerShape(3.dp))
                                    .background(bucket.color),
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun computeSetStatistics(cards: List<MseCardView>): SetStatistics {
    var withArt = 0
    var named = 0
    var costSum = 0
    var costCount = 0

    val colorOrder = listOf("White", "Blue", "Black", "Red", "Green", "Multicolor", "Colorless")
    val colorCounts = linkedMapOf<String, Int>().apply {
        colorOrder.forEach { put(it, 0) }
    }
    val matrixGrid = linkedMapOf<String, IntArray>().apply {
        colorOrder.forEach { put(it, IntArray(7)) }
    }
    val matrixColTotals = IntArray(7)

    val rarityCounts = linkedMapOf(
        "Common" to 0,
        "Uncommon" to 0,
        "Rare" to 0,
        "Mythic" to 0,
        "Land / Special" to 0,
    )

    val typeCounts = linkedMapOf<String, Int>()
    val curve = IntArray(7) // 0, 1, 2, 3, 4, 5, 6+
    val powerCurve = IntArray(7) // 0, 1, 2, 3, 4, 5, 6+
    val toughnessCurve = IntArray(7) // 0, 1, 2, 3, 4, 5, 6+

    for (card in cards) {
        if (card.image != null) withArt++
        if (card.name.isNotBlank()) named++

        val costStr = card.castingCost.trim()
        val parsedCmc = parseManaValue(costStr)
        val cmcBucketIdx = parsedCmc.coerceIn(0, 6)
        if (costStr.isNotEmpty()) {
            costSum += parsedCmc
            costCount++
            curve[cmcBucketIdx]++
        }

        val explicitColor = card.field("card color").lowercase()
        val colorBucket = classifyColor(explicitColor, costStr)
        colorCounts[colorBucket] = (colorCounts[colorBucket] ?: 0) + 1
        matrixGrid[colorBucket]?.let { rowArr ->
            rowArr[cmcBucketIdx]++
        }
        matrixColTotals[cmcBucketIdx]++

        val typeBucket = classifyType(card.superType)
        typeCounts[typeBucket] = (typeCounts[typeBucket] ?: 0) + 1

        val rarBucket = classifyRarity(card.rarity)
        rarityCounts[rarBucket] = (rarityCounts[rarBucket] ?: 0) + 1

        val powerInt = card.power.trim().toIntOrNull()
        if (powerInt != null) {
            powerCurve[powerInt.coerceIn(0, 6)]++
        }

        val toughnessInt = card.toughness.trim().toIntOrNull()
        if (toughnessInt != null) {
            toughnessCurve[toughnessInt.coerceIn(0, 6)]++
        }
    }

    val colorPalette = mapOf(
        "White" to Color(0xFFE8DFC0),
        "Blue" to Color(0xFF4F93D1),
        "Black" to Color(0xFF7B6994),
        "Red" to Color(0xFFD45B49),
        "Green" to Color(0xFF479B65),
        "Multicolor" to Color(0xFFD4A84B),
        "Colorless" to Color(0xFF8C97A8),
    )

    val rarityPalette = mapOf(
        "Common" to Color(0xFF9AA3B0),
        "Uncommon" to Color(0xFF7CA4C4),
        "Rare" to Color(0xFFD4A84B),
        "Mythic" to Color(0xFFD9643A),
        "Land / Special" to Color(0xFF7B6994),
    )

    val colorBuckets = colorCounts.entries.map { (k, v) ->
        StatBucket(label = k, count = v, color = colorPalette[k] ?: Color(0xFF8C97A8))
    }

    val rarityBuckets = rarityCounts.entries.map { (k, v) ->
        StatBucket(label = k, count = v, color = rarityPalette[k] ?: Color(0xFF8C97A8))
    }

    val typePalette = listOf(
        Color(0xFFD4A84B),
        Color(0xFF5D9BD5),
        Color(0xFF5BB37D),
        Color(0xFFE07A5F),
        Color(0xFF9C7EC8),
        Color(0xFF7F95A8),
    )
    val typeBuckets = typeCounts.entries
        .sortedByDescending { it.value }
        .mapIndexed { idx, (label, count) ->
            StatBucket(label = label, count = count, color = typePalette[idx % typePalette.size])
        }
        .ifEmpty {
            listOf(StatBucket(label = "Untyped", count = cards.size, color = typePalette[0]))
        }

    val costLabels = listOf("0", "1", "2", "3", "4", "5", "6+")
    val costBuckets = costLabels.mapIndexed { idx, lbl ->
        StatBucket(label = lbl, count = curve[idx], color = Color(0xFFD4A84B))
    }
    val powerBuckets = costLabels.mapIndexed { idx, lbl ->
        StatBucket(label = lbl, count = powerCurve[idx], color = Color(0xFFD45B49))
    }
    val toughnessBuckets = costLabels.mapIndexed { idx, lbl ->
        StatBucket(label = lbl, count = toughnessCurve[idx], color = Color(0xFF4F93D1))
    }
    val colorCostMatrix = colorOrder.map { colorName ->
        val arr = matrixGrid[colorName] ?: IntArray(7)
        ColorCostMatrixRow(
            colorLabel = colorName,
            swatch = colorPalette[colorName] ?: Color(0xFF8C97A8),
            countsByCost = arr,
            rowTotal = arr.sum(),
        )
    }

    return SetStatistics(
        totalCards = cards.size,
        cardsWithArt = withArt,
        namedCards = named,
        averageCost = if (costCount > 0) costSum.toDouble() / costCount.toDouble() else 0.0,
        colorBuckets = colorBuckets,
        typeBuckets = typeBuckets,
        rarityBuckets = rarityBuckets,
        powerBuckets = powerBuckets,
        toughnessBuckets = toughnessBuckets,
        costCurve = costBuckets,
        colorCostMatrix = colorCostMatrix,
        matrixColTotals = matrixColTotals,
    )
}

internal fun parseManaValue(rawCost: String): Int {
    if (rawCost.isBlank()) return 0
    val cleaned = rawCost.replace("{", " ").replace("}", " ").trim()
    var total = 0
    val numberRegex = Regex("\\d+")
    val symbolLetters = Regex("[WUBRGCS]")
    if (rawCost.contains("{")) {
        val tokens = Regex("\\{([^}]+)\\}").findAll(rawCost).map { it.groupValues[1].trim() }.toList()
        for (tok in tokens) {
            val asInt = tok.toIntOrNull()
            when {
                asInt != null -> total += asInt
                tok.equals("X", ignoreCase = true) -> Unit
                tok.contains("/") -> total += 1
                tok.isNotEmpty() -> total += 1
            }
        }
    } else {
        numberRegex.findAll(cleaned).forEach { m ->
            total += m.value.toIntOrNull() ?: 0
        }
        total += symbolLetters.findAll(cleaned.uppercase()).count()
    }
    return total.coerceAtLeast(0)
}

private fun classifyColor(explicitColor: String, castingCost: String): String {
    val active = mutableSetOf<String>()
    if (explicitColor.isNotBlank()) {
        if (explicitColor.contains("white")) active.add("White")
        if (explicitColor.contains("blue")) active.add("Blue")
        if (explicitColor.contains("black")) active.add("Black")
        if (explicitColor.contains("red")) active.add("Red")
        if (explicitColor.contains("green")) active.add("Green")
        if (explicitColor.contains("multi") || explicitColor.contains("gold")) return "Multicolor"
    }
    if (active.isEmpty() && castingCost.isNotBlank()) {
        val upper = castingCost.uppercase()
        if (upper.contains('W')) active.add("White")
        if (upper.contains('U')) active.add("Blue")
        if (upper.contains('B')) active.add("Black")
        if (upper.contains('R')) active.add("Red")
        if (upper.contains('G')) active.add("Green")
    }
    return when {
        active.size >= 2 -> "Multicolor"
        active.size == 1 -> active.first()
        else -> "Colorless"
    }
}

private fun classifyRarity(raw: String): String {
    return when (raw.trim().lowercase()) {
        "mythic rare", "mythic", "m" -> "Mythic"
        "rare", "r" -> "Rare"
        "uncommon", "u" -> "Uncommon"
        "basic land", "land", "special", "l", "s" -> "Land / Special"
        else -> "Common"
    }
}

private fun classifyType(superType: String): String {
    val low = superType.trim().lowercase()
    return when {
        low.isEmpty() -> "Untyped"
        low.contains("creature") -> "Creature"
        low.contains("instant") -> "Instant"
        low.contains("sorcery") -> "Sorcery"
        low.contains("artifact") -> "Artifact"
        low.contains("enchantment") -> "Enchantment"
        low.contains("planeswalker") -> "Planeswalker"
        low.contains("land") -> "Land"
        low.contains("monster") -> "Monster"
        low.contains("spell") -> "Spell"
        low.contains("trap") -> "Trap"
        low.contains("trainer") -> "Trainer"
        else -> superType.trim().split(' ').firstOrNull()?.replaceFirstChar { it.uppercase() } ?: "Other"
    }
}
