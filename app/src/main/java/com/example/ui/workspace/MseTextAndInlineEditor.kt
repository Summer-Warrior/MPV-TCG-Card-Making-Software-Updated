package com.example.ui.workspace

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.data.mse.MseCardView
import com.example.ui.editor.CardFieldEditTarget
import java.io.File

/**
 * Formatting actions triggered either by the top Desktop MSE2 Toolbar (`B` / `I` / `★`)
 * or by the inline field editor micro-toolbar.
 */
sealed class MseFormatAction {
    data object Bold : MseFormatAction()
    data object Italic : MseFormatAction()
    data object SymbolTag : MseFormatAction()
    data object CardNameToken : MseFormatAction()
    data class InsertMana(val token: String, val isCostField: Boolean = false) : MseFormatAction()
}

/**
 * Pure selection-wrapping & caret-insertion transform for MSE inline markup tags (`<b>`, `<i>`,
 * `<sym>`, `~`, and mana tokens).
 *
 * - If a text range is selected (`"Flying"`), wraps the selection (`"<b>Flying</b>"`) and places
 *   the caret immediately after the closing tag.
 * - If the caret is collapsed, inserts paired tags (`"<b></b>"`) and places the caret right inside
 *   the tag pair (`<b>|</b>`) so the user can type immediately.
 */
internal fun applyMseFormatToTextFieldValue(
    tfv: TextFieldValue,
    action: MseFormatAction,
): TextFieldValue {
    val text = tfv.text
    val start = tfv.selection.min.coerceIn(0, text.length)
    val end = tfv.selection.max.coerceIn(start, text.length)
    val before = text.substring(0, start)
    val selected = text.substring(start, end)
    val after = text.substring(end)

    return when (action) {
        MseFormatAction.Bold -> wrapWithTag(before, selected, after, "<b>", "</b>")
        MseFormatAction.Italic -> wrapWithTag(before, selected, after, "<i>", "</i>")
        MseFormatAction.SymbolTag -> wrapWithTag(before, selected, after, "<sym>", "</sym>")
        MseFormatAction.CardNameToken -> {
            val inserted = "~"
            val updated = before + inserted + after
            val cursor = before.length + inserted.length
            TextFieldValue(text = updated, selection = TextRange(cursor))
        }
        is MseFormatAction.InsertMana -> {
            val cleanToken = action.token.trim().removePrefix("{").removeSuffix("}")
            val inserted = if (action.isCostField) cleanToken else "{$cleanToken}"
            val updated = before + inserted + after
            val cursor = before.length + inserted.length
            TextFieldValue(text = updated, selection = TextRange(cursor))
        }
    }
}

private fun wrapWithTag(
    before: String,
    selected: String,
    after: String,
    openTag: String,
    closeTag: String,
): TextFieldValue {
    val updated = before + openTag + selected + closeTag + after
    val cursor = if (selected.isEmpty()) {
        before.length + openTag.length
    } else {
        before.length + openTag.length + selected.length + closeTag.length
    }
    return TextFieldValue(text = updated, selection = TextRange(cursor))
}

/**
 * Formats MSE inline markup cleanly into a Jetpack Compose [AnnotatedString]:
 * - Replaces `~` with [cardName] (or `CARDNAME` when blank).
 * - Renders `<i>...</i>` italic and `<b>...</b>` bold.
 * - Renders `<sym>...</sym>`, `{W}{U}{B}{R}{G}{C}{X}{T}{1}`, and raw casting-cost strings
 *   without leaking raw XML tags onto the card.
 * - Strips internal MSE XML helper tags (`<kw-a>`, `<atom-cardname>`, `<soft-line>`, etc.).
 */
internal fun formatMseDisplayText(
    raw: String,
    cardName: String,
    isCastingCostField: Boolean = false,
): AnnotatedString = formatMseDisplayTextInternal(
    raw = raw,
    cardName = cardName,
    isCastingCostField = isCastingCostField,
    useInlineContentPlaceholders = false,
).first

/**
 * Variant for on-card rendering that emits Compose `InlineTextContent` placeholders (`mana_<TOKEN>`)
 * so mana/tap symbols render as real cached upstream PNGs or crisp circular shadowed mana orbs.
 */
internal fun formatMseDisplayTextWithInlineSymbols(
    raw: String,
    cardName: String,
    isCastingCostField: Boolean = false,
): Pair<AnnotatedString, Set<String>> = formatMseDisplayTextInternal(
    raw = raw,
    cardName = cardName,
    isCastingCostField = isCastingCostField,
    useInlineContentPlaceholders = true,
)

private fun formatMseDisplayTextInternal(
    raw: String,
    cardName: String,
    isCastingCostField: Boolean,
    useInlineContentPlaceholders: Boolean,
): Pair<AnnotatedString, Set<String>> {
    if (raw.isEmpty()) return AnnotatedString("") to emptySet()
    val referencedTokens = linkedSetOf<String>()

    if (isCastingCostField && !raw.contains('<') && !raw.contains('{')) {
        val annotated = buildAnnotatedString {
            appendFormattedManaSequence(
                sequence = raw.trim(),
                useInlineContent = useInlineContentPlaceholders,
                referencedTokens = referencedTokens,
            )
        }
        return annotated to referencedTokens
    }

    val safeCardName = cardName.ifBlank { "CARDNAME" }
    val expanded = raw
        .replace("<soft-line>", "\n")
        .replace("</soft-line>", "")
        .replace("<line>", "\n")
        .replace("</line>", "")

    val annotated = buildAnnotatedString {
        var i = 0
        var boldDepth = 0
        var italicDepth = 0
        var inSymTag = false
        val symBuffer = StringBuilder()

        fun activeSpanStyle(): SpanStyle = SpanStyle(
            fontWeight = if (boldDepth > 0) FontWeight.Bold else null,
            fontStyle = if (italicDepth > 0) FontStyle.Italic else null,
        )

        while (i < expanded.length) {
            val ch = expanded[i]
            if (ch == '<') {
                val closeIdx = expanded.indexOf('>', startIndex = i + 1)
                if (closeIdx > i) {
                    val tagRaw = expanded.substring(i + 1, closeIdx).trim().lowercase()
                    when {
                        tagRaw == "i" || tagRaw == "i-auto" || tagRaw == "i-flavor" -> italicDepth++
                        tagRaw == "/i" || tagRaw == "/i-auto" || tagRaw == "/i-flavor" -> {
                            italicDepth = (italicDepth - 1).coerceAtLeast(0)
                        }
                        tagRaw == "b" -> boldDepth++
                        tagRaw == "/b" -> boldDepth = (boldDepth - 1).coerceAtLeast(0)
                        tagRaw == "sym" || tagRaw == "sym-auto" -> {
                            inSymTag = true
                            symBuffer.clear()
                        }
                        tagRaw == "/sym" || tagRaw == "/sym-auto" -> {
                            if (inSymTag) {
                                appendFormattedManaSequence(
                                    sequence = symBuffer.toString(),
                                    useInlineContent = useInlineContentPlaceholders,
                                    referencedTokens = referencedTokens,
                                )
                                symBuffer.clear()
                                inSymTag = false
                            }
                        }
                    }
                    i = closeIdx + 1
                    continue
                }
            }

            if (inSymTag) {
                symBuffer.append(ch)
                i++
                continue
            }

            // Braced mana/tap token like {2}, {W}, {W/U}, {T}
            if (ch == '{') {
                val closeBrace = expanded.indexOf('}', startIndex = i + 1)
                if (closeBrace in (i + 2)..(i + 6)) {
                    val token = expanded.substring(i + 1, closeBrace).trim()
                    if (token.isNotEmpty()) {
                        appendSingleManaBadge(
                            rawToken = token,
                            useInlineContent = useInlineContentPlaceholders,
                            referencedTokens = referencedTokens,
                        )
                        i = closeBrace + 1
                        continue
                    }
                }
            }

            if (ch == '~') {
                val style = activeSpanStyle()
                if (style.fontWeight != null || style.fontStyle != null) {
                    withStyle(style) { append(safeCardName) }
                } else {
                    append(safeCardName)
                }
                i++
                continue
            }

            val style = activeSpanStyle()
            if (style.fontWeight != null || style.fontStyle != null) {
                withStyle(style) { append(ch) }
            } else {
                append(ch)
            }
            i++
        }

        if (inSymTag && symBuffer.isNotEmpty()) {
            appendFormattedManaSequence(
                sequence = symBuffer.toString(),
                useInlineContent = useInlineContentPlaceholders,
                referencedTokens = referencedTokens,
            )
        }
    }
    return annotated to referencedTokens
}

private fun AnnotatedString.Builder.appendFormattedManaSequence(
    sequence: String,
    useInlineContent: Boolean,
    referencedTokens: MutableSet<String>,
) {
    val cleaned = sequence.trim()
    if (cleaned.isEmpty()) return
    var i = 0
    while (i < cleaned.length) {
        val ch = cleaned[i]
        when {
            ch.isWhitespace() -> {
                append(' ')
                i++
            }
            ch == '{' -> {
                val end = cleaned.indexOf('}', i + 1)
                if (end > i + 1) {
                    appendSingleManaBadge(cleaned.substring(i + 1, end), useInlineContent, referencedTokens)
                    i = end + 1
                } else {
                    i++
                }
            }
            ch.isDigit() -> {
                val start = i
                while (i < cleaned.length && cleaned[i].isDigit()) i++
                appendSingleManaBadge(cleaned.substring(start, i), useInlineContent, referencedTokens)
            }
            i + 2 < cleaned.length && cleaned[i + 1] == '/' -> {
                appendSingleManaBadge(cleaned.substring(i, i + 3), useInlineContent, referencedTokens)
                i += 3
            }
            else -> {
                appendSingleManaBadge(ch.toString(), useInlineContent, referencedTokens)
                i++
            }
        }
    }
}

private fun manaVisualSpec(token: String): Triple<Color, Color, String> = when (token) {
    "W" -> Triple(Color(0xFFF6F1D5), Color(0xFF2B2412), "W")
    "U" -> Triple(Color(0xFF9BD2F2), Color(0xFF0B2C4A), "U")
    "B" -> Triple(Color(0xFFB5A9BE), Color(0xFF191220), "B")
    "R" -> Triple(Color(0xFFF3A78E), Color(0xFF4B1209), "R")
    "G" -> Triple(Color(0xFFA2D6B0), Color(0xFF0E341B), "G")
    "C" -> Triple(Color(0xFFD2D5DC), Color(0xFF1F222A), "◇")
    "T" -> Triple(Color(0xFFD8D5CC), Color(0xFF1F1E1A), "↻")
    "Q" -> Triple(Color(0xFF343740), Color(0xFFF4F4F6), "↺")
    "S" -> Triple(Color(0xFFD7ECF6), Color(0xFF15384B), "❄")
    else -> Triple(Color(0xFFD4D0C8), Color(0xFF1C1C20), token)
}

private fun AnnotatedString.Builder.appendSingleManaBadge(
    rawToken: String,
    useInlineContent: Boolean,
    referencedTokens: MutableSet<String>,
) {
    val token = rawToken.trim().uppercase()
    if (token.isEmpty()) return
    val (bg, fg, glyph) = manaVisualSpec(token)
    if (useInlineContent) {
        val inlineId = "mana_$token"
        referencedTokens.add(token)
        appendInlineContent(id = inlineId, alternateText = glyph)
        append("\u200A")
    } else {
        withStyle(
            SpanStyle(
                background = bg,
                color = fg,
                fontWeight = FontWeight.Bold,
            )
        ) {
            append("\u00A0$glyph\u00A0")
        }
        append("\u2009")
    }
}

/**
 * Builds Compose [InlineTextContent] map for mana/tap tokens:
 * - Renders the real cached upstream MSE symbol PNG when present in [cachedSymbols].
 * - Otherwise renders a crisp circular shadowed mana orb (never a blocky rectangular span).
 */
@Composable
internal fun rememberMseInlineManaContent(
    tokens: Set<String>,
    cachedSymbols: Map<String, File>,
    pipSizeSp: TextUnit,
): Map<String, InlineTextContent> {
    if (tokens.isEmpty()) return emptyMap()
    val effectivePipSp = (pipSizeSp.value * 1.06f).coerceIn(9f, 19f).sp
    return remember(tokens, cachedSymbols, effectivePipSp) {
        tokens.associate { token ->
            val symbolFile = cachedSymbols[token]?.takeIf { it.exists() }
            val (bg, fg, glyph) = manaVisualSpec(token)
            val widthSp = if (token.length >= 3) (effectivePipSp.value * 1.25f).sp else effectivePipSp
            "mana_$token" to InlineTextContent(
                placeholder = Placeholder(
                    width = widthSp,
                    height = effectivePipSp,
                    placeholderVerticalAlign = PlaceholderVerticalAlign.TextCenter,
                ),
            ) {
                if (symbolFile != null) {
                    AsyncImage(
                        model = symbolFile,
                        contentDescription = token,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .shadow(1.dp, CircleShape, clip = false)
                            .clip(CircleShape)
                            .background(bg)
                            .border(0.75.dp, Color(0xAA1A1A1F), CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = glyph,
                            fontSize = (effectivePipSp.value * (if (glyph.length > 1) 0.52f else 0.68f)).sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = fg,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
            }
        }
    }
}

internal fun parseHitboxColorOrNull(hex: String?): Color? {
    val clean = hex?.trim()?.removePrefix("#") ?: return null
    if (clean.length != 6 && clean.length != 8) return null
    val parsed = clean.toLongOrNull(16) ?: return null
    return if (clean.length == 6) {
        Color((0xFF000000L or parsed).toInt())
    } else {
        Color(parsed.toInt())
    }
}

internal fun colorLuminance(color: Color): Float =
    (0.2126f * color.red + 0.7152f * color.green + 0.0722f * color.blue).coerceIn(0f, 1f)

/**
 * Resolves the canonical active field key string from a [CardFieldEditTarget] so the
 * card compositor can highlight the exact active field with a subtle MSE dashed focus box.
 */
internal fun activeFieldKeyFromTarget(target: CardFieldEditTarget?): String? = when (target) {
    null -> null
    is CardFieldEditTarget.SingleField -> target.fieldKey.lowercase()
    is CardFieldEditTarget.TypeLine -> "type"
    is CardFieldEditTarget.PowerToughness -> "pt"
}

private data class QuickFieldChip(
    val key: String,
    val label: String,
)

private val QUICK_MSE_FIELD_CHIPS = listOf(
    QuickFieldChip("name", "Name"),
    QuickFieldChip("casting cost", "Cost"),
    QuickFieldChip("type", "Type"),
    QuickFieldChip("rule text", "Rules"),
    QuickFieldChip("flavor text", "Flavor"),
    QuickFieldChip("pt", "P/T"),
    QuickFieldChip("rarity", "Rarity"),
    QuickFieldChip("illustrator", "Artist"),
    QuickFieldChip("notes", "Notes"),
)

private val MANA_QUICK_TOKENS = listOf("W", "U", "B", "R", "G", "1", "X", "T")

/**
 * Live non-obscuring Desktop MSE2 Inline WYSIWYG Field Editor Dock.
 * Sits cleanly beneath the card stage so the card stays 100% visible and updates
 * immediately on every keystroke, with authentic MSE selection-wrapping formatting controls
 * (`B`, `I`, `<sym>`, `~`) wired to both the inline strip and the top Desktop Toolbar.
 */
@Composable
fun MseInlineFieldEditorBar(
    target: CardFieldEditTarget,
    card: MseCardView?,
    onSelectTarget: (CardFieldEditTarget) -> Unit,
    onUpdateCardFields: (Map<String, String?>) -> Unit,
    onDismiss: () -> Unit,
    pendingFormatAction: MseFormatAction? = null,
    onFormatActionConsumed: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val activeKey = activeFieldKeyFromTarget(target)

    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        modifier = modifier
            .fillMaxWidth()
            .testTag("mse_inline_field_editor_bar"),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // Row 1: Quick Field Switcher Tabs + Close
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                    .padding(horizontal = 6.dp, vertical = 3.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    QUICK_MSE_FIELD_CHIPS.forEach { chip ->
                        val isSelected = activeKey == chip.key ||
                            (chip.key == "type" && (activeKey == "super type" || activeKey == "sub type")) ||
                            (chip.key == "pt" && (activeKey == "power" || activeKey == "toughness"))
                        Surface(
                            shape = RoundedCornerShape(3.dp),
                            color = if (isSelected) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.surface
                            },
                            border = BorderStroke(
                                width = 1.dp,
                                color = if (isSelected) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.outlineVariant
                                },
                            ),
                            modifier = Modifier
                                .clip(RoundedCornerShape(3.dp))
                                .clickable {
                                    val nextTarget = when (chip.key) {
                                        "type" -> CardFieldEditTarget.TypeLine(
                                            superType = card?.superType.orEmpty(),
                                            subType = card?.subType.orEmpty(),
                                        )
                                        "pt" -> CardFieldEditTarget.PowerToughness(
                                            power = card?.power.orEmpty(),
                                            toughness = card?.toughness.orEmpty(),
                                        )
                                        else -> CardFieldEditTarget.SingleField(
                                            fieldKey = chip.key,
                                            initialValue = card?.field(chip.key).orEmpty(),
                                        )
                                    }
                                    onSelectTarget(nextTarget)
                                }
                                .testTag("inline_editor_tab_${chip.key.replace(' ', '_')}"),
                        ) {
                            Text(
                                text = chip.label,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                color = if (isSelected) {
                                    MaterialTheme.colorScheme.onPrimary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                            )
                        }
                    }
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .size(26.dp)
                        .testTag("inline_editor_close_button"),
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Close inline editor",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(15.dp),
                    )
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            // Row 2: Live Input Field(s) + Selection-Wrapping MSE Formatting Strip
            when (target) {
                is CardFieldEditTarget.TypeLine -> {
                    val superVal = card?.superType.orEmpty()
                    val subVal = card?.subType.orEmpty()
                    LaunchedEffect(pendingFormatAction) {
                        if (pendingFormatAction != null) onFormatActionConsumed()
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        CompactDesktopInput(
                            label = "Supertype / Type",
                            value = superVal,
                            placeholder = "Creature",
                            onValueChange = { onUpdateCardFields(mapOf("super type" to it)) },
                            testTag = "inline_input_super_type",
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            text = "—",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        CompactDesktopInput(
                            label = "Subtype",
                            value = subVal,
                            placeholder = "Dragon",
                            onValueChange = { onUpdateCardFields(mapOf("sub type" to it)) },
                            testTag = "inline_input_sub_type",
                            modifier = Modifier.weight(1f),
                        )
                    }
                }

                is CardFieldEditTarget.PowerToughness -> {
                    val powerVal = card?.power.orEmpty()
                    val toughVal = card?.toughness.orEmpty()
                    LaunchedEffect(pendingFormatAction) {
                        if (pendingFormatAction != null) onFormatActionConsumed()
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        CompactDesktopInput(
                            label = "Power",
                            value = powerVal,
                            placeholder = "4",
                            onValueChange = { onUpdateCardFields(mapOf("power" to it)) },
                            testTag = "inline_input_power",
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            text = "/",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        CompactDesktopInput(
                            label = "Toughness",
                            value = toughVal,
                            placeholder = "4",
                            onValueChange = { onUpdateCardFields(mapOf("toughness" to it)) },
                            testTag = "inline_input_toughness",
                            modifier = Modifier.weight(1f),
                        )
                    }
                }

                is CardFieldEditTarget.SingleField -> {
                    val key = target.fieldKey
                    val lower = key.lowercase()
                    val currentVal = card?.field(key).orEmpty()
                    val isCostField = lower == "casting cost" || lower == "cost"
                    val isMultiLine = lower.contains("rule") || lower.contains("flavor") ||
                        lower == "text" || lower == "notes" || lower == "effect" || lower == "desc"
                    val showFormatBar = lower == "rule text" || lower == "flavor text" ||
                        isCostField || lower == "text"

                    if (lower == "rarity") {
                        LaunchedEffect(pendingFormatAction) {
                            if (pendingFormatAction != null) onFormatActionConsumed()
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                                .padding(horizontal = 10.dp, vertical = 7.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            listOf("common", "uncommon", "rare", "mythic rare", "basic land", "special").forEach { rar ->
                                val selected = currentVal.equals(rar, ignoreCase = true) ||
                                    (currentVal.isBlank() && rar == "common")
                                Surface(
                                    shape = RoundedCornerShape(4.dp),
                                    color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
                                    border = BorderStroke(
                                        1.dp,
                                        if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                                    ),
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(4.dp))
                                        .clickable { onUpdateCardFields(mapOf("rarity" to rar)) }
                                        .testTag("inline_rarity_${rar.replace(' ', '_')}"),
                                ) {
                                    Text(
                                        text = rar.replaceFirstChar { it.uppercase() },
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                                    )
                                }
                            }
                        }
                    } else {
                        var fieldTfv by remember(key, card?.index) {
                            mutableStateOf(TextFieldValue(text = currentVal, selection = TextRange(currentVal.length)))
                        }
                        LaunchedEffect(currentVal) {
                            if (currentVal != fieldTfv.text) {
                                val clampedStart = fieldTfv.selection.start.coerceIn(0, currentVal.length)
                                val clampedEnd = fieldTfv.selection.end.coerceIn(0, currentVal.length)
                                fieldTfv = TextFieldValue(
                                    text = currentVal,
                                    selection = TextRange(clampedStart, clampedEnd),
                                )
                            }
                        }

                        fun dispatchFormat(action: MseFormatAction) {
                            val next = applyMseFormatToTextFieldValue(fieldTfv, action)
                            fieldTfv = next
                            onUpdateCardFields(mapOf(key to next.text))
                        }

                        LaunchedEffect(pendingFormatAction) {
                            val action = pendingFormatAction ?: return@LaunchedEffect
                            dispatchFormat(action)
                            onFormatActionConsumed()
                        }

                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 5.dp),
                            verticalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            if (showFormatBar) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    if (!isCostField) {
                                        MseFormatMicroButton(
                                            label = "B",
                                            bold = true,
                                            onClick = { dispatchFormat(MseFormatAction.Bold) },
                                        )
                                        MseFormatMicroButton(
                                            label = "I",
                                            italic = true,
                                            onClick = { dispatchFormat(MseFormatAction.Italic) },
                                        )
                                        MseFormatMicroButton(
                                            label = "<sym>",
                                            onClick = { dispatchFormat(MseFormatAction.SymbolTag) },
                                        )
                                        MseFormatMicroButton(
                                            label = "~",
                                            onClick = { dispatchFormat(MseFormatAction.CardNameToken) },
                                        )
                                        Spacer(Modifier.width(4.dp))
                                    }
                                    MANA_QUICK_TOKENS.forEach { token ->
                                        ManaTokenChip(
                                            token = token,
                                            onClick = {
                                                dispatchFormat(
                                                    MseFormatAction.InsertMana(
                                                        token = token,
                                                        isCostField = isCostField,
                                                    )
                                                )
                                            },
                                        )
                                    }
                                }
                            }

                            CompactDesktopTextFieldValueInput(
                                label = key.replaceFirstChar { it.uppercase() },
                                value = fieldTfv,
                                placeholder = "Enter $key…",
                                singleLine = !isMultiLine,
                                onValueChange = { updatedTfv ->
                                    val changedText = updatedTfv.text != fieldTfv.text
                                    fieldTfv = updatedTfv
                                    if (changedText) {
                                        onUpdateCardFields(mapOf(key to updatedTfv.text))
                                    }
                                },
                                testTag = "inline_input_${lower.replace(' ', '_')}",
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CompactDesktopInput(
    label: String,
    value: String,
    placeholder: String,
    onValueChange: (String) -> Unit,
    testTag: String,
    singleLine: Boolean = true,
    modifier: Modifier = Modifier,
) {
    var tfv by remember(testTag) {
        mutableStateOf(TextFieldValue(text = value, selection = TextRange(value.length)))
    }
    LaunchedEffect(value) {
        if (value != tfv.text) {
            tfv = TextFieldValue(text = value, selection = TextRange(value.length))
        }
    }
    CompactDesktopTextFieldValueInput(
        label = label,
        value = tfv,
        placeholder = placeholder,
        onValueChange = { next ->
            val textChanged = next.text != tfv.text
            tfv = next
            if (textChanged) onValueChange(next.text)
        },
        testTag = testTag,
        singleLine = singleLine,
        modifier = modifier,
    )
}

@Composable
private fun CompactDesktopTextFieldValueInput(
    label: String,
    value: TextFieldValue,
    placeholder: String,
    onValueChange: (TextFieldValue) -> Unit,
    testTag: String,
    singleLine: Boolean = true,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Surface(
            shape = RoundedCornerShape(4.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 32.dp, max = if (singleLine) 36.dp else 74.dp),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                contentAlignment = if (singleLine) Alignment.CenterStart else Alignment.TopStart,
            ) {
                if (value.text.isEmpty()) {
                    Text(
                        text = placeholder,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                        maxLines = 1,
                    )
                }
                BasicTextField(
                    value = value,
                    onValueChange = onValueChange,
                    singleLine = singleLine,
                    textStyle = MaterialTheme.typography.bodySmall.copy(
                        color = MaterialTheme.colorScheme.onSurface,
                        lineHeight = 16.sp,
                    ),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag(testTag),
                )
            }
        }
    }
}

@Composable
private fun MseFormatMicroButton(
    label: String,
    bold: Boolean = false,
    italic: Boolean = false,
    onClick: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(3.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .clip(RoundedCornerShape(3.dp))
            .clickable(onClick = onClick),
    ) {
        Text(
            text = label,
            fontSize = 11.sp,
            fontWeight = if (bold) FontWeight.Bold else FontWeight.Medium,
            fontStyle = if (italic) FontStyle.Italic else FontStyle.Normal,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
        )
    }
}

@Composable
private fun ManaTokenChip(
    token: String,
    onClick: () -> Unit,
) {
    val (bg, fg) = when (token) {
        "W" -> Color(0xFFF6F1D5) to Color(0xFF2B2412)
        "U" -> Color(0xFF9BD2F2) to Color(0xFF0B2C4A)
        "B" -> Color(0xFFB5A9BE) to Color(0xFF191220)
        "R" -> Color(0xFFF3A78E) to Color(0xFF4B1209)
        "G" -> Color(0xFFA2D6B0) to Color(0xFF0E341B)
        else -> Color(0xFFD4D0C8) to Color(0xFF1C1C20)
    }
    Box(
        modifier = Modifier
            .size(22.dp)
            .clip(CircleShape)
            .background(bg)
            .border(0.75.dp, Color(0x881A1A1F), CircleShape)
            .clickable(onClick = onClick)
            .testTag("mana_chip_$token"),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = token,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            color = fg,
        )
    }
}
