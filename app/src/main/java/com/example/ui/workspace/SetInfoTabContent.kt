package com.example.ui.workspace

import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Image
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.mse.MseSetInfo

private data class BorderPreset(
    val label: String,
    val rgbSpec: String,
    val swatch: Color,
)

private val BORDER_COLOR_PRESETS = listOf(
    BorderPreset("Black", "rgb(0,0,0)", Color(0xFF0E0F13)),
    BorderPreset("White", "rgb(255,255,255)", Color(0xFFF6F6F6)),
    BorderPreset("Silver", "rgb(128,128,128)", Color(0xFF8A8D96)),
    BorderPreset("Gold", "rgb(200,180,0)", Color(0xFFC8B400)),
    BorderPreset("Borderless", "rgb(0,0,0,0)", Color(0xFF2E323C)),
)

/**
 * Authentic Desktop Magic Set Editor 2 `Set Info` Tab:
 * Compact 2-column inspector table (`Label` | `Value`) with hairline dividers,
 * Set Symbol preview (Common / Uncommon / Rare / Mythic + custom PNG import),
 * Automatic Card Numbers toggle, and border color swatch picker.
 */
@Composable
fun SetInfoTabContent(
    setInfo: MseSetInfo,
    embeddedSymbolBytes: ByteArray? = null,
    onUpdateSetInfo: (MseSetInfo) -> Unit,
    onImportSetSymbolUri: (Uri) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    var title by remember(setInfo.title) { mutableStateOf(setInfo.title) }
    var description by remember(setInfo.description) { mutableStateOf(setInfo.description) }
    var artist by remember(setInfo.artist) { mutableStateOf(setInfo.artist) }
    var copyright by remember(setInfo.copyright) { mutableStateOf(setInfo.copyright) }
    var setCode by remember(setInfo.setCode) { mutableStateOf(setInfo.setCode) }
    var language by remember(setInfo.language) { mutableStateOf(setInfo.language) }
    var borderColor by remember(setInfo.borderColor) { mutableStateOf(setInfo.borderColor) }
    var automaticCardNumbers by remember(setInfo.automaticCardNumbers) {
        mutableStateOf(setInfo.automaticCardNumbers)
    }

    val symbolBitmap = remember(embeddedSymbolBytes) {
        embeddedSymbolBytes?.let { bytes ->
            runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap() }.getOrNull()
        }
    }

    val importSymbolLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri: Uri? ->
        if (uri != null) onImportSetSymbolUri(uri)
    }

    fun pushUpdate(
        t: String = title,
        d: String = description,
        a: String = artist,
        c: String = copyright,
        sc: String = setCode,
        lang: String = language,
        bc: String = borderColor,
        autoNum: Boolean = automaticCardNumbers,
    ) {
        onUpdateSetInfo(
            MseSetInfo(
                title = t,
                description = d,
                artist = a,
                copyright = c,
                setCode = sc,
                language = lang,
                borderColor = bc,
                automaticCardNumbers = autoNum,
                symbolFile = setInfo.symbolFile,
            )
        )
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 12.dp),
        contentPadding = PaddingValues(vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            Surface(
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    // Section header
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                            .padding(horizontal = 12.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Set Information",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                    MseFormRow(
                        label = "Title",
                        value = title,
                        placeholder = "Untitled Set",
                        onValueChange = {
                            title = it
                            pushUpdate(t = it)
                        },
                        testTag = "set_info_title",
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))

                    MseFormRow(
                        label = "Description",
                        value = description,
                        placeholder = "Set lore, mechanics, release summary…",
                        singleLine = false,
                        onValueChange = {
                            description = it
                            pushUpdate(d = it)
                        },
                        testTag = "set_info_description",
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))

                    MseFormRow(
                        label = "Set Code",
                        value = setCode,
                        placeholder = "SET",
                        onValueChange = {
                            setCode = it.uppercase().take(8)
                            pushUpdate(sc = setCode)
                        },
                        testTag = "set_info_code",
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))

                    MseFormRow(
                        label = "Language",
                        value = language,
                        placeholder = "EN",
                        onValueChange = {
                            language = it.uppercase().take(6)
                            pushUpdate(lang = language)
                        },
                        testTag = "set_info_language",
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))

                    MseFormRow(
                        label = "Artist",
                        value = artist,
                        placeholder = "Default illustrator",
                        onValueChange = {
                            artist = it
                            pushUpdate(a = it)
                        },
                        testTag = "set_info_artist",
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))

                    MseFormRow(
                        label = "Copyright",
                        value = copyright,
                        placeholder = "™ & © Set Creator",
                        onValueChange = {
                            copyright = it
                            pushUpdate(c = it)
                        },
                        testTag = "set_info_copyright",
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))

                    // ---- Set Symbol Preview Row (Common / Uncommon / Rare / Mythic + Import PNG) ----
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            text = "Set Symbol",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.width(92.dp),
                        )
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                if (symbolBitmap != null) {
                                    Surface(
                                        shape = RoundedCornerShape(4.dp),
                                        color = MaterialTheme.colorScheme.surface,
                                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                        modifier = Modifier.size(34.dp),
                                    ) {
                                        Image(
                                            bitmap = symbolBitmap,
                                            contentDescription = "Custom set symbol",
                                            contentScale = ContentScale.Fit,
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .padding(3.dp),
                                        )
                                    }
                                }
                                listOf(
                                    "common" to "C",
                                    "uncommon" to "U",
                                    "rare" to "R",
                                    "mythic rare" to "M",
                                ).forEach { (rar, shortLabel) ->
                                    Column(
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(2.dp),
                                    ) {
                                        MseRarityEmblemBadge(
                                            rarity = rar,
                                            sizeDp = 20.dp,
                                        )
                                        Text(
                                            text = shortLabel,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                                Spacer(Modifier.weight(1f))
                                OutlinedButton(
                                    onClick = { importSymbolLauncher.launch(arrayOf("image/*")) },
                                    shape = RoundedCornerShape(4.dp),
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                    modifier = Modifier
                                        .height(30.dp)
                                        .testTag("set_info_import_symbol_button"),
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Image,
                                        contentDescription = null,
                                        modifier = Modifier.size(14.dp),
                                    )
                                    Spacer(Modifier.width(4.dp))
                                    Text(
                                        text = if (symbolBitmap != null) "Replace PNG" else "Import PNG",
                                        style = MaterialTheme.typography.labelSmall,
                                    )
                                }
                            }
                            if (!setInfo.symbolFile.isNullOrBlank()) {
                                Text(
                                    text = "Embedded archive symbol: ${setInfo.symbolFile}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))

                    // ---- Automatic Card Numbers Toggle ----
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                            Text(
                                text = "Automatic Card Numbers",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = "Auto-number collector numbers (001/N) in .mse-set export",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = automaticCardNumbers,
                            onCheckedChange = { checked ->
                                automaticCardNumbers = checked
                                pushUpdate(autoNum = checked)
                            },
                            modifier = Modifier.testTag("set_info_auto_card_numbers"),
                        )
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))

                    // Border Color Row with Swatches + Custom RGB
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text(
                                text = "Border Color",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.width(92.dp),
                            )
                            Row(
                                modifier = Modifier
                                    .weight(1f)
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                BORDER_COLOR_PRESETS.forEach { preset ->
                                    val selected = borderColor.equals(preset.rgbSpec, ignoreCase = true)
                                    Surface(
                                        shape = RoundedCornerShape(4.dp),
                                        color = if (selected) {
                                            MaterialTheme.colorScheme.primaryContainer
                                        } else {
                                            MaterialTheme.colorScheme.surface
                                        },
                                        border = BorderStroke(
                                            width = 1.dp,
                                            color = if (selected) {
                                                MaterialTheme.colorScheme.primary
                                            } else {
                                                MaterialTheme.colorScheme.outlineVariant
                                            },
                                        ),
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(4.dp))
                                            .clickable {
                                                borderColor = preset.rgbSpec
                                                pushUpdate(bc = preset.rgbSpec)
                                            },
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(12.dp)
                                                    .clip(RoundedCornerShape(2.dp))
                                                    .background(preset.swatch)
                                                    .border(
                                                        0.8.dp,
                                                        MaterialTheme.colorScheme.outline,
                                                        RoundedCornerShape(2.dp),
                                                    ),
                                            )
                                            Text(
                                                text = preset.label,
                                                style = MaterialTheme.typography.labelSmall,
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        MseFormRow(
                            label = "RGB Value",
                            value = borderColor,
                            placeholder = "rgb(0,0,0)",
                            onValueChange = {
                                borderColor = it
                                pushUpdate(bc = it)
                            },
                            testTag = "set_info_border_rgb",
                            horizontalPadding = 0.dp,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MseFormRow(
    label: String,
    value: String,
    placeholder: String,
    onValueChange: (String) -> Unit,
    testTag: String,
    singleLine: Boolean = true,
    horizontalPadding: androidx.compose.ui.unit.Dp = 12.dp,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = horizontalPadding, vertical = 7.dp),
        verticalAlignment = if (singleLine) Alignment.CenterVertically else Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier
                .width(92.dp)
                .padding(top = if (singleLine) 0.dp else 7.dp),
        )
        Surface(
            shape = RoundedCornerShape(4.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier
                .weight(1f)
                .heightIn(min = if (singleLine) 34.dp else 72.dp),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 7.dp),
                contentAlignment = if (singleLine) Alignment.CenterStart else Alignment.TopStart,
            ) {
                if (value.isEmpty()) {
                    Text(
                        text = placeholder,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f),
                        maxLines = 1,
                    )
                }
                BasicTextField(
                    value = value,
                    onValueChange = onValueChange,
                    singleLine = singleLine,
                    textStyle = MaterialTheme.typography.bodySmall.copy(
                        color = MaterialTheme.colorScheme.onSurface,
                        lineHeight = 17.sp,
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
