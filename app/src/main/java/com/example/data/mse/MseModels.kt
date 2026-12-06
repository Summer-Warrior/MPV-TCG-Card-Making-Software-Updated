package com.example.data.mse

/**
 * Lossless AST node for Magic Set Editor 2 tab-indented text files (`set`).
 * Preserves unknown fields, comments, blank lines, ordering, and multiline text verbatim.
 */
sealed class MseLineNode {
    data class CommentOrBlank(val rawLine: String) : MseLineNode()

    data class Entry(
        val key: String,
        val inlineValue: String? = null,
        val multilineValue: List<String> = emptyList(),
        val children: List<MseLineNode> = emptyList(),
        val isBlock: Boolean = false,
    ) : MseLineNode() {
        val textValue: String
            get() = when {
                multilineValue.isNotEmpty() -> multilineValue.joinToString("\n")
                inlineValue != null -> inlineValue
                else -> ""
            }
    }
}

data class MseSetInfo(
    val title: String = "",
    val description: String = "",
    val artist: String = "",
    val copyright: String = "",
    val setCode: String = "",
    val language: String = "EN",
    val borderColor: String = "rgb(0,0,0)",
    val automaticCardNumbers: Boolean = true,
    val symbolFile: String? = null,
)

data class MseKeywordView(
    val index: Int,
    val documentNodeIndex: Int,
    val keyword: String,
    val match: String,
    val reminder: String,
    val rules: String = "",
    val mode: String = "custom",
)

/**
 * Lossless representation of an entire `.mse-set`'s `set` file.
 */
data class MseSetDocument(
    val nodes: List<MseLineNode>,
    val hadUtf8Bom: Boolean = false,
    val lineSeparator: String = "\n",
) {
    val mseVersion: String
        get() = findTopLevelScalar("mse version") ?: "2.0.0"

    val game: String
        get() = findTopLevelScalar("game") ?: "magic"

    val stylesheet: String
        get() = findTopLevelScalar("stylesheet") ?: "m15-altered"

    val setInfo: MseSetInfo
        get() {
            val block = nodes.filterIsInstance<MseLineNode.Entry>()
                .firstOrNull { it.key == "set info" && it.isBlock }
            fun prop(key: String): String = block?.children
                ?.filterIsInstance<MseLineNode.Entry>()
                ?.firstOrNull { it.key == key }
                ?.textValue
                ?: ""
            val autoNumRaw = prop("automatic card numbers").trim().lowercase()
            return MseSetInfo(
                title = prop("title"),
                description = prop("description"),
                artist = prop("artist"),
                copyright = prop("copyright"),
                setCode = prop("set code"),
                language = prop("set language").ifBlank { "EN" },
                borderColor = prop("border color").ifBlank { "rgb(0,0,0)" },
                automaticCardNumbers = autoNumRaw != "no" && autoNumRaw != "false",
                symbolFile = prop("symbol").trim().takeIf { it.isNotEmpty() },
            )
        }

    val setTitle: String
        get() = setInfo.title.takeIf { it.isNotBlank() } ?: "Untitled Set"

    val cards: List<MseCardView>
        get() {
            val result = mutableListOf<MseCardView>()
            var cardIndex = 0
            nodes.forEachIndexed { nodeIndex, node ->
                if (node is MseLineNode.Entry && node.key == "card" && node.isBlock) {
                    result += MseCardView(
                        index = cardIndex++,
                        documentNodeIndex = nodeIndex,
                        entry = node,
                    )
                }
            }
            return result
        }

    val keywords: List<MseKeywordView>
        get() {
            val result = mutableListOf<MseKeywordView>()
            var kwIndex = 0
            nodes.forEachIndexed { nodeIndex, node ->
                if (node is MseLineNode.Entry && node.key == "keyword" && node.isBlock) {
                    fun prop(key: String): String = node.children
                        .filterIsInstance<MseLineNode.Entry>()
                        .firstOrNull { it.key == key }
                        ?.textValue
                        ?: ""
                    result += MseKeywordView(
                        index = kwIndex++,
                        documentNodeIndex = nodeIndex,
                        keyword = prop("keyword"),
                        match = prop("match"),
                        reminder = prop("reminder"),
                        rules = prop("rules"),
                        mode = prop("mode").ifBlank { "custom" },
                    )
                }
            }
            return result
        }

    fun findTopLevelScalar(key: String): String? =
        nodes.filterIsInstance<MseLineNode.Entry>()
            .firstOrNull { it.key == key && !it.isBlock }
            ?.textValue

    fun withTopLevelScalar(key: String, value: String): MseSetDocument {
        val updated = nodes.toMutableList()
        val idx = updated.indexOfFirst { it is MseLineNode.Entry && it.key == key && !it.isBlock }
        val newEntry = MseLineNode.Entry(key = key, inlineValue = value)
        if (idx >= 0) {
            updated[idx] = newEntry
        } else {
            updated.add(0, newEntry)
        }
        return copy(nodes = updated)
    }

    fun withSetInfoUpdated(updatedInfo: MseSetInfo): MseSetDocument {
        val updatedNodes = nodes.toMutableList()
        val idx = updatedNodes.indexOfFirst {
            it is MseLineNode.Entry && it.key == "set info" && it.isBlock
        }
        val existingBlock = if (idx >= 0) {
            updatedNodes[idx] as MseLineNode.Entry
        } else {
            MseLineNode.Entry(key = "set info", isBlock = true)
        }

        val children = existingBlock.children.toMutableList()
        fun upsert(key: String, value: String, allowMultiline: Boolean = false) {
            val childIdx = children.indexOfFirst { it is MseLineNode.Entry && it.key == key }
            val newEntry = if (allowMultiline && value.contains('\n')) {
                MseLineNode.Entry(key = key, multilineValue = value.split("\n"))
            } else {
                MseLineNode.Entry(key = key, inlineValue = value)
            }
            if (childIdx >= 0) {
                children[childIdx] = newEntry
            } else if (value.isNotEmpty() || key == "title" || key == "set code") {
                children.add(newEntry)
            }
        }

        upsert("title", updatedInfo.title)
        upsert("description", updatedInfo.description, allowMultiline = true)
        upsert("artist", updatedInfo.artist)
        upsert("copyright", updatedInfo.copyright)
        upsert("set code", updatedInfo.setCode)
        upsert("set language", updatedInfo.language)
        upsert("border color", updatedInfo.borderColor)
        upsert("automatic card numbers", if (updatedInfo.automaticCardNumbers) "yes" else "no")
        if (!updatedInfo.symbolFile.isNullOrBlank()) {
            upsert("symbol", updatedInfo.symbolFile)
        }

        val newBlock = existingBlock.copy(children = children)
        if (idx >= 0) {
            updatedNodes[idx] = newBlock
        } else {
            val insertAt = updatedNodes.indexOfFirst {
                it is MseLineNode.Entry && it.key == "stylesheet"
            }.let { if (it >= 0) it + 1 else updatedNodes.size }
            updatedNodes.add(insertAt, newBlock)
        }
        return copy(nodes = updatedNodes)
    }

    fun withCardFieldUpdated(cardIndex: Int, fieldKey: String, newValue: String?): MseSetDocument {
        val targetCard = cards.getOrNull(cardIndex) ?: return this
        val cardEntry = targetCard.entry
        val updatedChildren = cardEntry.children.toMutableList()
        val existingIdx = updatedChildren.indexOfFirst {
            it is MseLineNode.Entry && it.key == fieldKey
        }

        // CRITICAL CONTRACT: image field MUST be removed/empty when null or blank.
        if (fieldKey == "image" && newValue.isNullOrBlank()) {
            if (existingIdx >= 0) {
                updatedChildren.removeAt(existingIdx)
            }
        } else {
            val cleanVal = newValue ?: ""
            val isMultiline = cleanVal.contains('\n') ||
                fieldKey in MULTILINE_CARD_FIELDS && cleanVal.isNotEmpty()
            val replacement = if (isMultiline) {
                MseLineNode.Entry(
                    key = fieldKey,
                    inlineValue = null,
                    multilineValue = cleanVal.split("\n"),
                    isBlock = false,
                )
            } else {
                MseLineNode.Entry(
                    key = fieldKey,
                    inlineValue = cleanVal,
                    multilineValue = emptyList(),
                    isBlock = false,
                )
            }
            if (existingIdx >= 0) {
                updatedChildren[existingIdx] = replacement
            } else {
                updatedChildren.add(replacement)
            }
        }

        val updatedNodes = nodes.toMutableList()
        updatedNodes[targetCard.documentNodeIndex] = cardEntry.copy(children = updatedChildren)
        return copy(nodes = updatedNodes)
    }

    fun withAppendedBlankCard(timestampIso: String): MseSetDocument {
        // Strictly NO default card art: `image` is NOT populated and strictly resolves to null.
        val blankCard = MseLineNode.Entry(
            key = "card",
            isBlock = true,
            children = listOf(
                MseLineNode.Entry(key = "has styling", inlineValue = "false"),
                MseLineNode.Entry(key = "notes", inlineValue = ""),
                MseLineNode.Entry(key = "time created", inlineValue = timestampIso),
                MseLineNode.Entry(key = "time modified", inlineValue = timestampIso),
                MseLineNode.Entry(key = "name", inlineValue = ""),
                MseLineNode.Entry(key = "casting cost", inlineValue = ""),
                MseLineNode.Entry(key = "super type", inlineValue = ""),
                MseLineNode.Entry(key = "sub type", inlineValue = ""),
                MseLineNode.Entry(key = "rule text", inlineValue = ""),
                MseLineNode.Entry(key = "flavor text", inlineValue = ""),
                MseLineNode.Entry(key = "power", inlineValue = ""),
                MseLineNode.Entry(key = "toughness", inlineValue = ""),
                MseLineNode.Entry(key = "illustrator", inlineValue = ""),
            ),
        )
        return copy(nodes = nodes + blankCard)
    }

    /**
     * Appends (or inserts after [insertAfterCardIndex]) a card built from key/value fields.
     * STRICT INVARIANT: `image` is ALWAYS stripped unless [preserveExistingImageField] is true
     * (used only when merging an external `.mse-set` card that already carried an embedded art blob).
     */
    fun withAppendedCardFromFields(
        fields: Map<String, String>,
        timestampIso: String,
        insertAfterCardIndex: Int? = null,
        preserveExistingImageField: Boolean = false,
    ): MseSetDocument {
        val children = mutableListOf<MseLineNode>(
            MseLineNode.Entry(key = "has styling", inlineValue = "false"),
            MseLineNode.Entry(key = "time created", inlineValue = timestampIso),
            MseLineNode.Entry(key = "time modified", inlineValue = timestampIso),
        )
        val reserved = setOf("has styling", "time created", "time modified")
        fields.forEach { (key, rawValue) ->
            val cleanKey = key.trim()
            if (cleanKey.isEmpty() || cleanKey in reserved) return@forEach
            if (cleanKey.equals("image", ignoreCase = true) && !preserveExistingImageField) {
                return@forEach
            }
            if (cleanKey.equals("image", ignoreCase = true) && rawValue.isBlank()) {
                return@forEach
            }
            val isMultiline = rawValue.contains('\n') ||
                (cleanKey in MULTILINE_CARD_FIELDS && rawValue.isNotEmpty())
            children += if (isMultiline) {
                MseLineNode.Entry(key = cleanKey, multilineValue = rawValue.split("\n"))
            } else {
                MseLineNode.Entry(key = cleanKey, inlineValue = rawValue)
            }
        }
        val newCard = MseLineNode.Entry(key = "card", isBlock = true, children = children)
        if (insertAfterCardIndex != null) {
            val anchor = cards.getOrNull(insertAfterCardIndex)
            if (anchor != null) {
                val updated = nodes.toMutableList()
                updated.add(anchor.documentNodeIndex + 1, newCard)
                return copy(nodes = updated)
            }
        }
        return copy(nodes = nodes + newCard)
    }

    /**
     * Non-destructively maps existing card field keys to new target keys (e.g., when switching
     * game styles or cross-game Split-Off styles). Never touches `"image"`.
     */
    fun withRemappedCardFields(
        fieldMapping: Map<String, String>,
        skipCanonOriginals: Boolean = true,
    ): MseSetDocument {
        if (fieldMapping.isEmpty()) return this
        val cleanMap = fieldMapping.filter { (src, dst) ->
            src.isNotBlank() && dst.isNotBlank() &&
                !src.equals("image", ignoreCase = true) &&
                !dst.equals("image", ignoreCase = true) &&
                src != dst
        }
        if (cleanMap.isEmpty()) return this

        val updatedNodes = nodes.map { node ->
            if (node is MseLineNode.Entry && node.key == "card" && node.isBlock) {
                val origin = node.children
                    .filterIsInstance<MseLineNode.Entry>()
                    .firstOrNull { it.key == "card origin" }
                    ?.textValue
                    ?.trim()
                if (skipCanonOriginals && origin.equals("CANON_ORIGINAL", ignoreCase = true)) {
                    node
                } else {
                    val existingKeys = node.children
                        .filterIsInstance<MseLineNode.Entry>()
                        .map { it.key }
                        .toMutableSet()
                    val extraMapped = mutableListOf<MseLineNode>()
                    node.children.forEach { child ->
                        if (child is MseLineNode.Entry && !child.isBlock) {
                            val targetKey = cleanMap[child.key]
                            if (targetKey != null && targetKey !in existingKeys && child.textValue.isNotBlank()) {
                                existingKeys += targetKey
                                extraMapped += child.copy(key = targetKey)
                            }
                        }
                    }
                    if (extraMapped.isEmpty()) node else node.copy(children = node.children + extraMapped)
                }
            } else {
                node
            }
        }
        return copy(nodes = updatedNodes)
    }

    fun withDuplicatedCard(cardIndex: Int, timestampIso: String): MseSetDocument {
        val source = cards.getOrNull(cardIndex) ?: return this
        val clonedChildren = source.entry.children.map { node ->
            if (node is MseLineNode.Entry && (node.key == "time created" || node.key == "time modified")) {
                node.copy(inlineValue = timestampIso, multilineValue = emptyList())
            } else {
                node
            }
        }
        val clonedEntry = source.entry.copy(children = clonedChildren)
        val updated = nodes.toMutableList()
        updated.add(source.documentNodeIndex + 1, clonedEntry)
        return copy(nodes = updated)
    }

    fun withDeletedCard(cardIndex: Int): MseSetDocument {
        val target = cards.getOrNull(cardIndex) ?: return this
        val updated = nodes.toMutableList()
        updated.removeAt(target.documentNodeIndex)
        return copy(nodes = updated)
    }

    fun withAddedKeyword(
        keyword: String,
        match: String,
        reminder: String,
        rules: String = "",
        mode: String = "custom",
    ): MseSetDocument {
        val kwBlock = buildKeywordEntry(keyword, match, reminder, rules, mode)
        return copy(nodes = nodes + kwBlock)
    }

    fun withUpdatedKeyword(
        keywordIndex: Int,
        keyword: String,
        match: String,
        reminder: String,
        rules: String = "",
        mode: String = "custom",
    ): MseSetDocument {
        val target = keywords.getOrNull(keywordIndex) ?: return this
        val updated = nodes.toMutableList()
        updated[target.documentNodeIndex] = buildKeywordEntry(keyword, match, reminder, rules, mode)
        return copy(nodes = updated)
    }

    fun withDeletedKeyword(keywordIndex: Int): MseSetDocument {
        val target = keywords.getOrNull(keywordIndex) ?: return this
        val updated = nodes.toMutableList()
        updated.removeAt(target.documentNodeIndex)
        return copy(nodes = updated)
    }

    private fun buildKeywordEntry(
        keyword: String,
        match: String,
        reminder: String,
        rules: String,
        mode: String,
    ): MseLineNode.Entry {
        val children = mutableListOf(
            MseLineNode.Entry(key = "keyword", inlineValue = keyword.trim()),
            MseLineNode.Entry(key = "match", inlineValue = match.trim().ifEmpty { keyword.trim() }),
            MseLineNode.Entry(key = "mode", inlineValue = mode.ifBlank { "custom" }),
        )
        if (reminder.contains('\n')) {
            children.add(MseLineNode.Entry(key = "reminder", multilineValue = reminder.split("\n")))
        } else {
            children.add(MseLineNode.Entry(key = "reminder", inlineValue = reminder.trim()))
        }
        if (rules.isNotBlank()) {
            children.add(MseLineNode.Entry(key = "rules", inlineValue = rules.trim()))
        }
        return MseLineNode.Entry(key = "keyword", isBlock = true, children = children)
    }

    fun stylingValuesFor(stylesheetKey: String): Map<String, String> {
        val stylingBlock = nodes
            .filterIsInstance<MseLineNode.Entry>()
            .firstOrNull { it.key == "styling" && it.isBlock }
            ?: return emptyMap()
        val sheetBlock = stylingBlock.children
            .filterIsInstance<MseLineNode.Entry>()
            .firstOrNull { it.key.equals(stylesheetKey, ignoreCase = true) && it.isBlock }
            ?: return emptyMap()
        val result = linkedMapOf<String, String>()
        sheetBlock.children
            .filterIsInstance<MseLineNode.Entry>()
            .filter { !it.isBlock }
            .forEach { entry ->
                result[entry.key.lowercase()] = entry.textValue
            }
        return result
    }

    fun withStylingOptionUpdated(
        stylesheetId: String,
        optionKey: String,
        optionValue: String,
    ): MseSetDocument {
        val cleanKey = optionKey.trim()
        if (cleanKey.isEmpty()) return this
        val updatedNodes = nodes.toMutableList()
        val stylingIdx = updatedNodes.indexOfFirst {
            it is MseLineNode.Entry && it.key == "styling" && it.isBlock
        }
        val optionEntry = MseLineNode.Entry(key = cleanKey, inlineValue = optionValue)
        if (stylingIdx >= 0) {
            val stylingBlock = updatedNodes[stylingIdx] as MseLineNode.Entry
            val stylingChildren = stylingBlock.children.toMutableList()
            val sheetIdx = stylingChildren.indexOfFirst {
                it is MseLineNode.Entry && it.key.equals(stylesheetId, ignoreCase = true) && it.isBlock
            }
            if (sheetIdx >= 0) {
                val sheetBlock = stylingChildren[sheetIdx] as MseLineNode.Entry
                val sheetChildren = sheetBlock.children.toMutableList()
                val optIdx = sheetChildren.indexOfFirst {
                    it is MseLineNode.Entry && it.key.equals(cleanKey, ignoreCase = true)
                }
                if (optIdx >= 0) {
                    sheetChildren[optIdx] = optionEntry
                } else {
                    sheetChildren.add(optionEntry)
                }
                stylingChildren[sheetIdx] = sheetBlock.copy(children = sheetChildren)
            } else {
                stylingChildren.add(
                    MseLineNode.Entry(
                        key = stylesheetId,
                        isBlock = true,
                        children = listOf(optionEntry),
                    )
                )
            }
            updatedNodes[stylingIdx] = stylingBlock.copy(children = stylingChildren)
        } else {
            val insertAt = updatedNodes.indexOfFirst {
                it is MseLineNode.Entry && it.key == "card"
            }.let { if (it >= 0) it else updatedNodes.size }
            updatedNodes.add(
                insertAt,
                MseLineNode.Entry(
                    key = "styling",
                    isBlock = true,
                    children = listOf(
                        MseLineNode.Entry(
                            key = stylesheetId,
                            isBlock = true,
                            children = listOf(optionEntry),
                        )
                    ),
                ),
            )
        }
        return copy(nodes = updatedNodes)
    }

    fun withStylingFontOverride(stylesheetId: String, fontFamily: String): MseSetDocument =
        withStylingOptionUpdated(stylesheetId, "custom font override", fontFamily)

    companion object {
        val MULTILINE_CARD_FIELDS = setOf("rule text", "flavor text", "notes", "text")
    }
}

/**
 * Typed convenience view over a lossless `card:` block inside [MseSetDocument].
 * Strictly enforces `image` == null when no image filename is stored.
 */
data class MseCardView(
    val index: Int,
    val documentNodeIndex: Int,
    val entry: MseLineNode.Entry,
) {
    fun field(key: String): String =
        entry.children
            .filterIsInstance<MseLineNode.Entry>()
            .firstOrNull { it.key == key }
            ?.textValue
            ?: ""

    val name: String get() = field("name")
    val castingCost: String get() = field("casting cost")
    val superType: String get() = field("super type")
    val subType: String get() = field("sub type")
    val ruleText: String get() = field("rule text")
    val flavorText: String get() = field("flavor text")
    val power: String get() = field("power")
    val toughness: String get() = field("toughness")
    val illustrator: String get() = field("illustrator")
    val rarity: String get() = field("rarity")
    val notes: String get() = field("notes")

    val fullTypeLine: String
        get() = when {
            superType.isNotBlank() && subType.isNotBlank() -> "$superType — $subType"
            superType.isNotBlank() -> superType
            subType.isNotBlank() -> subType
            else -> ""
        }

    val ptSummary: String
        get() = if (power.isNotBlank() || toughness.isNotBlank()) {
            "${power.ifBlank { "0" }} / ${toughness.ifBlank { "0" }}"
        } else {
            ""
        }

    /**
     * Strictly null when no artwork is embedded in the `.mse-set`.
     */
    val image: String?
        get() = field("image").trim().takeIf { it.isNotEmpty() }

    val cardOriginRaw: String
        get() = field("card origin").trim().ifEmpty { "ORIGINAL_OC_CARD" }

    val isCanonOriginal: Boolean
        get() = cardOriginRaw.equals("CANON_ORIGINAL", ignoreCase = true)

    val isFanAlternateVariant: Boolean
        get() = cardOriginRaw.equals("FAN_ALTERNATE_VARIANT", ignoreCase = true)

    val linkedCanonCardId: String?
        get() = field("linked canon card id").trim().takeIf { it.isNotEmpty() }

    val canonSourceId: String?
        get() = field("canon source id").trim().takeIf { it.isNotEmpty() }

    val allEditableFields: Map<String, String>
        get() = entry.children
            .filterIsInstance<MseLineNode.Entry>()
            .filter { !it.isBlock }
            .associate { it.key to it.textValue }
}

/**
 * Complete lossless in-memory `.mse-set` ZIP archive.
 */
data class MseSetArchive(
    val id: String = "set_active",
    val displayName: String,
    val document: MseSetDocument,
    val setEntryName: String = "set",
    val embeddedBlobs: Map<String, ByteArray> = emptyMap(),
    val sourceUri: String? = null,
    val localFilePath: String? = null,
) {
    fun getArtBytes(cardIndex: Int): ByteArray? {
        val imageName = document.cards.getOrNull(cardIndex)?.image ?: return null
        return embeddedBlobs[imageName]
    }
}

/**
 * Parsed `.mse-style` geometry & font descriptor.
 */
data class MseHitbox(
    val field: String,
    val left: Float,
    val top: Float,
    val width: Float,
    val height: Float,
    val zIndex: Int = 0,
    val fontFamily: String? = null,
    val fontSize: Float? = null,
    val fontColorHex: String? = null,
    val alignment: String? = null,
    val isHiddenOrConditional: Boolean = false,
)

data class ParsedMseGameMetadata(
    val gameId: String,
    val shortName: String,
    val fullName: String,
    val iconFile: String?,
    val positionHint: Int,
    val cardWidthPx: Int?,
    val cardHeightPx: Int?,
    val cardDpi: Int?,
)

data class MseStylingField(
    val name: String,
    val type: String = "choice",
    val description: String = "",
    val choices: List<String> = emptyList(),
    val initial: String = "",
)

data class MseStyleSpec(
    val stylesheetId: String,
    val game: String,
    val shortName: String,
    val fullName: String,
    val cardWidthPx: Int,
    val cardHeightPx: Int,
    val cardDpi: Int,
    val hitboxes: List<MseHitbox>,
    val referencedFonts: List<String>,
    val sourceLabel: String,
    val iconFile: String? = null,
    val positionHint: Int = 999,
    val dependsOn: List<String> = emptyList(),
    val baseFrameChoices: Map<String, String> = emptyMap(),
    val defaultFrameImage: String? = null,
    val usesScriptedBackground: Boolean = false,
    val stylingFields: List<MseStylingField> = emptyList(),
    val ptBoxImages: Map<String, String> = emptyMap(),
    val symbolFontPackage: String? = null,
    val includeFiles: List<String> = emptyList(),
    val cardTemplatePrefix: String? = null,
    val cardTemplateSuffix: String? = null,
    val ptTemplatePrefix: String? = null,
    val ptTemplateSuffix: String? = null,
    val cardColorZIndex: Int = 0,
    val rarityHitbox: MseHitbox? = null,
) {
    val isLandscape: Boolean get() = cardWidthPx > cardHeightPx
    val artHitbox: MseHitbox?
        get() = hitboxes.firstOrNull {
            !it.isHiddenOrConditional &&
                (it.field == "image" || it.field == "art" || it.field == "image 1" || it.field == "card image")
        }

    val artAspectRatio: Float
        get() {
            val box = artHitbox
            return if (box != null && box.width > 0f && box.height > 0f) {
                box.width / box.height
            } else {
                316f / 231f
            }
        }

    /**
     * Checks that parsed numeric `.mse-style` bounding boxes are sensible, inside card bounds,
     * and do not collapse onto (0, 0) or collide excessively.
     */
    fun hasValidCompositeGeometry(): Boolean {
        if (cardWidthPx <= 0 || cardHeightPx <= 0) return false
        val usable = hitboxes.filter { box ->
            val key = box.field.lowercase()
            !box.isHiddenOrConditional &&
                key != "border" &&
                key != "border color" &&
                key != "card color" &&
                key != "card color 2" &&
                key != "card color 3" &&
                key != "background" &&
                key != "frame" &&
                key != "alias" &&
                !key.startsWith("loyalty") &&
                box.width >= 10f &&
                box.height >= 8f &&
                box.left >= -20f &&
                box.top >= -20f &&
                box.left < cardWidthPx.toFloat() &&
                box.top < cardHeightPx.toFloat()
        }
        if (usable.size < 2) return false
        // Guard against purely-scripted styles that resolved multiple boxes to (0,0)
        val atOriginCount = usable.count { it.left <= 2f && it.top <= 2f }
        if (atOriginCount >= 2) return false
        return true
    }
}
