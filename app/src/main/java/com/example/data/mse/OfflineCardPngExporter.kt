package com.example.data.mse

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.util.Log
import java.io.File
import java.io.OutputStream
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Pure Android Bitmap + Canvas offline PNG exporter for MSE cards.
 *
 * STRICT GUARDRAILS:
 * - Composites ONLY real cached `.mse-style` frame PNGs (and optional P/T overlay PNGs / symbol PNGs).
 *   Never draws simulated/fake card frames: returns failure if no real frame image is cached.
 * - Strictly draws artwork ONLY when [embeddedArtBytes] is non-null (`card.image != null`).
 */
object OfflineCardPngExporter {

    private const val TAG = "OfflineCardPngExporter"
    private val MSE_TAG_REGEX = Regex("</?[a-zA-Z0-9_-]+[^>]*>")
    private val MANA_TOKEN_REGEX = Regex("\\{([^}]+)\\}|([WUBRGCXSTQ]|\\d+)")

    fun exportToOutputStream(
        card: MseCardView,
        styleSpec: MseStyleSpec,
        variant: FrameVariantOption?,
        embeddedArtBytes: ByteArray?,
        setSymbolBytes: ByteArray?,
        cachedSymbols: Map<String, File>,
        localFontFile: File?,
        outputStream: OutputStream,
    ): Result<Pair<Int, Int>> = runCatching {
        val framePath = variant?.localFilePath
        if (framePath.isNullOrBlank()) {
            throw IllegalStateException(
                "No real card frame PNG cached locally yet. Tap Sync Frames while online, load a .mse-style ZIP, or connect the Termux MSE Bridge."
            )
        }
        val frameFile = File(framePath)
        if (!frameFile.exists() || frameFile.length() == 0L) {
            throw IllegalStateException("Cached card frame file is missing on disk. Tap Sync Frames to refresh.")
        }
        val frameBitmap = BitmapFactory.decodeFile(frameFile.absolutePath)
            ?: throw IllegalStateException("Could not decode cached card frame image.")

        val outW = styleSpec.cardWidthPx.coerceIn(200, 1800)
        val outH = styleSpec.cardHeightPx.coerceIn(200, 2400)
        val bitmap = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        val artBitmap = embeddedArtBytes?.let { bytes ->
            runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size) }
                .onFailure { Log.w(TAG, "Failed to decode embedded art bytes: ${it.message}") }
                .getOrNull()
        }
        val ptBitmap = variant.ptBoxLocalFilePath?.let { path ->
            File(path).takeIf { it.exists() && it.length() > 0L }?.let { f ->
                runCatching { BitmapFactory.decodeFile(f.absolutePath) }
                    .onFailure { Log.w(TAG, "Failed to decode cached P/T overlay: ${it.message}") }
                    .getOrNull()
            }
        }
        val setSymbolBitmap = setSymbolBytes?.let { bytes ->
            runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size) }
                .onFailure { Log.w(TAG, "Failed to decode set symbol bytes: ${it.message}") }
                .getOrNull()
        }

        val scaleX = outW.toFloat() / styleSpec.cardWidthPx.coerceAtLeast(1).toFloat()
        val scaleY = outH.toFloat() / styleSpec.cardHeightPx.coerceAtLeast(1).toFloat()
        val fontScale = min(scaleX, scaleY)

        val baseTypeface = localFontFile?.takeIf { it.exists() }?.let { file ->
            runCatching { Typeface.createFromFile(file) }.getOrNull()
        } ?: Typeface.SERIF

        val useStyleGeometry = styleSpec.hasValidCompositeGeometry()
        val artBox = if (useStyleGeometry) {
            styleSpec.artHitbox ?: defaultArtHitbox(styleSpec)
        } else {
            defaultArtHitbox(styleSpec)
        }

        val artRect = RectF(
            artBox.left * scaleX,
            artBox.top * scaleY,
            (artBox.left + artBox.width) * scaleX,
            (artBox.top + artBox.height) * scaleY,
        )

        val artBehindFrame = artBox.zIndex <= styleSpec.cardColorZIndex ||
            hasTransparentArtWindow(frameBitmap, artBox, styleSpec.cardWidthPx, styleSpec.cardHeightPx)

        val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        val fullCardRect = RectF(0f, 0f, outW.toFloat(), outH.toFloat())

        if (artBehindFrame && artBitmap != null) {
            drawCenterCroppedBitmap(canvas, artBitmap, artRect, bitmapPaint)
        }

        canvas.drawBitmap(frameBitmap, null, fullCardRect, bitmapPaint)

        if (!artBehindFrame && artBitmap != null) {
            drawCenterCroppedBitmap(canvas, artBitmap, artRect, bitmapPaint)
        }

        // Optional real P/T box overlay
        val ptBox = findHitbox(styleSpec, "pt")
            ?: findHitbox(styleSpec, "power")
            ?: defaultPtHitbox(styleSpec)
        if (card.ptSummary.isNotBlank() && ptBitmap != null) {
            val isFullCardOverlay = ptBitmap.width >= 250 || ptBitmap.height >= 300
            if (isFullCardOverlay) {
                canvas.drawBitmap(ptBitmap, null, fullCardRect, bitmapPaint)
            } else {
                val ptRect = RectF(
                    (ptBox.left - 8f) * scaleX,
                    (ptBox.top - 4f) * scaleY,
                    (ptBox.left + ptBox.width + 8f) * scaleX,
                    (ptBox.top + ptBox.height + 4f) * scaleY,
                )
                canvas.drawBitmap(ptBitmap, null, ptRect, bitmapPaint)
            }
        }

        // Optional custom embedded set symbol in rarity hitbox
        val rarityBox = styleSpec.rarityHitbox ?: findHitbox(styleSpec, "rarity")
        if (setSymbolBitmap != null && rarityBox != null && rarityBox.width > 4f && rarityBox.height > 4f) {
            val symRect = RectF(
                rarityBox.left * scaleX,
                rarityBox.top * scaleY,
                (rarityBox.left + rarityBox.width) * scaleX,
                (rarityBox.top + rarityBox.height) * scaleY,
            )
            drawFitInsideBitmap(canvas, setSymbolBitmap, symRect, bitmapPaint)
        }

        // Draw card text fields at authentic style hitboxes
        val nameBox = (if (useStyleGeometry) findHitbox(styleSpec, "name") else null)
            ?: MseHitbox("name", styleSpec.cardWidthPx * 0.08f, styleSpec.cardHeightPx * 0.055f, styleSpec.cardWidthPx * 0.65f, styleSpec.cardHeightPx * 0.055f, fontSize = 16f)
        val costBox = (if (useStyleGeometry) findHitbox(styleSpec, "casting cost") else null)
            ?: MseHitbox("casting cost", styleSpec.cardWidthPx * 0.64f, styleSpec.cardHeightPx * 0.055f, styleSpec.cardWidthPx * 0.28f, styleSpec.cardHeightPx * 0.052f, fontSize = 14f)
        val typeBox = (if (useStyleGeometry) findHitbox(styleSpec, "type") ?: findHitbox(styleSpec, "super type") else null)
            ?: MseHitbox("type", styleSpec.cardWidthPx * 0.08f, styleSpec.cardHeightPx * 0.565f, styleSpec.cardWidthPx * 0.74f, styleSpec.cardHeightPx * 0.05f, fontSize = 13f)
        val rulesBox = (if (useStyleGeometry) findHitbox(styleSpec, "rule text") ?: findHitbox(styleSpec, "text") else null)
            ?: MseHitbox("rule text", styleSpec.cardWidthPx * 0.085f, styleSpec.cardHeightPx * 0.635f, styleSpec.cardWidthPx * 0.83f, styleSpec.cardHeightPx * 0.27f, fontSize = 13f)

        val nameText = cleanMseText(card.name, card.name)
        if (nameText.isNotBlank()) {
            drawSingleLineField(
                canvas = canvas,
                text = nameText,
                hitbox = nameBox,
                scaleX = scaleX,
                scaleY = scaleY,
                fontScale = fontScale,
                typeface = Typeface.create(baseTypeface, Typeface.BOLD),
                defaultFontPx = 16f,
                alignRight = false,
            )
        }

        if (card.castingCost.isNotBlank()) {
            drawCastingCost(
                canvas = canvas,
                cost = card.castingCost,
                hitbox = costBox,
                scaleX = scaleX,
                scaleY = scaleY,
                cachedSymbols = cachedSymbols,
                bitmapPaint = bitmapPaint,
            )
        }

        val typeText = cleanMseText(card.fullTypeLine, card.name)
        if (typeText.isNotBlank()) {
            drawSingleLineField(
                canvas = canvas,
                text = typeText,
                hitbox = typeBox,
                scaleX = scaleX,
                scaleY = scaleY,
                fontScale = fontScale,
                typeface = Typeface.create(baseTypeface, Typeface.BOLD),
                defaultFontPx = 13f,
                alignRight = false,
            )
        }

        val combinedRules = buildString {
            val rulesClean = cleanMseText(card.ruleText, card.name)
            val flavorClean = cleanMseText(card.flavorText, card.name)
            if (rulesClean.isNotBlank()) append(rulesClean)
            if (flavorClean.isNotBlank()) {
                if (isNotEmpty()) append("\n\n")
                append(flavorClean)
            }
        }
        if (combinedRules.isNotBlank()) {
            drawMultilineField(
                canvas = canvas,
                text = combinedRules,
                hitbox = rulesBox,
                scaleX = scaleX,
                scaleY = scaleY,
                fontScale = fontScale,
                typeface = baseTypeface,
                defaultFontPx = 12.5f,
            )
        }

        if (card.ptSummary.isNotBlank()) {
            val ptText = card.ptSummary.replace(" ", "")
            drawSingleLineField(
                canvas = canvas,
                text = ptText,
                hitbox = ptBox,
                scaleX = scaleX,
                scaleY = scaleY,
                fontScale = fontScale,
                typeface = Typeface.create(baseTypeface, Typeface.BOLD),
                defaultFontPx = 14f,
                alignRight = false,
                centerHorizontal = true,
            )
        }

        val illustratorBox = findHitbox(styleSpec, "illustrator")
            ?: MseHitbox("illustrator", styleSpec.cardWidthPx * 0.10f, styleSpec.cardHeightPx * 0.935f, styleSpec.cardWidthPx * 0.55f, styleSpec.cardHeightPx * 0.04f, fontSize = 9.5f, fontColorHex = "#FFFFFF")
        if (card.illustrator.isNotBlank()) {
            drawSingleLineField(
                canvas = canvas,
                text = card.illustrator,
                hitbox = illustratorBox,
                scaleX = scaleX,
                scaleY = scaleY,
                fontScale = fontScale,
                typeface = baseTypeface,
                defaultFontPx = 9.5f,
                alignRight = false,
            )
        }

        val ok = bitmap.compress(Bitmap.CompressFormat.PNG, 100, outputStream)
        bitmap.recycle()
        frameBitmap.recycle()
        artBitmap?.recycle()
        ptBitmap?.recycle()
        setSymbolBitmap?.recycle()

        if (!ok) {
            throw IllegalStateException("PNG compression failed.")
        }
        outW to outH
    }

    private fun drawSingleLineField(
        canvas: Canvas,
        text: String,
        hitbox: MseHitbox,
        scaleX: Float,
        scaleY: Float,
        fontScale: Float,
        typeface: Typeface,
        defaultFontPx: Float,
        alignRight: Boolean,
        centerHorizontal: Boolean = false,
    ) {
        val left = hitbox.left * scaleX
        val top = hitbox.top * scaleY
        val width = max(24f, hitbox.width * scaleX)
        val height = max(14f, hitbox.height * scaleY)

        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            this.typeface = typeface
            color = parseHexColor(hitbox.fontColorHex)
            textSize = (hitbox.fontSize ?: defaultFontPx).coerceIn(8f, 34f) * fontScale * 1.15f
            textAlign = when {
                centerHorizontal -> Paint.Align.CENTER
                alignRight -> Paint.Align.RIGHT
                else -> Paint.Align.LEFT
            }
        }
        // Shrink to fit width cleanly
        while (paint.measureText(text) > width && paint.textSize > 9f * fontScale) {
            paint.textSize -= 0.8f * fontScale
        }
        val fm = paint.fontMetrics
        val baselineY = top + (height - (fm.descent - fm.ascent)) / 2f - fm.ascent
        val drawX = when {
            centerHorizontal -> left + width / 2f
            alignRight -> left + width
            else -> left
        }
        canvas.save()
        canvas.clipRect(left - 2f, top - 2f, left + width + 2f, top + height + 2f)
        canvas.drawText(text, drawX, baselineY, paint)
        canvas.restore()
    }

    private fun drawMultilineField(
        canvas: Canvas,
        text: String,
        hitbox: MseHitbox,
        scaleX: Float,
        scaleY: Float,
        fontScale: Float,
        typeface: Typeface,
        defaultFontPx: Float,
    ) {
        val left = hitbox.left * scaleX
        val top = hitbox.top * scaleY
        val width = max(40, (hitbox.width * scaleX).roundToInt())
        val height = max(24f, hitbox.height * scaleY)

        var textSizePx = (hitbox.fontSize ?: defaultFontPx).coerceIn(8.5f, 24f) * fontScale * 1.08f
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            this.typeface = typeface
            color = parseHexColor(hitbox.fontColorHex)
            textSize = textSizePx
        }
        var layout = StaticLayout.Builder.obtain(text, 0, text.length, paint, width)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setLineSpacing(0f, 1.08f)
            .setIncludePad(false)
            .build()
        while (layout.height > height && textSizePx > 7.5f * fontScale) {
            textSizePx -= 0.7f * fontScale
            paint.textSize = textSizePx
            layout = StaticLayout.Builder.obtain(text, 0, text.length, paint, width)
                .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                .setLineSpacing(0f, 1.06f)
                .setIncludePad(false)
                .build()
        }
        canvas.save()
        canvas.clipRect(left, top, left + width, top + height)
        canvas.translate(left, top)
        layout.draw(canvas)
        canvas.restore()
    }

    private fun drawCastingCost(
        canvas: Canvas,
        cost: String,
        hitbox: MseHitbox,
        scaleX: Float,
        scaleY: Float,
        cachedSymbols: Map<String, File>,
        bitmapPaint: Paint,
    ) {
        val tokens = MANA_TOKEN_REGEX.findAll(cost.trim().uppercase()).mapNotNull { m ->
            val raw = m.groupValues[1].ifBlank { m.groupValues[2] }.trim()
            raw.takeIf { it.isNotEmpty() }
        }.toList()
        if (tokens.isEmpty()) return

        val left = hitbox.left * scaleX
        val top = hitbox.top * scaleY
        val width = max(24f, hitbox.width * scaleX)
        val height = max(14f, hitbox.height * scaleY)
        val pipSize = min(height * 0.88f, (width / tokens.size.coerceAtLeast(1)) - 2f).coerceIn(10f, 26f * scaleY)
        val gap = 2f * scaleX
        val totalW = tokens.size * pipSize + (tokens.size - 1) * gap
        var curX = (left + width - totalW).coerceAtLeast(left)
        val curY = top + (height - pipSize) / 2f

        val circlePaint = Paint(Paint.ANTI_ALIAS_FLAG)
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = max(1f, pipSize * 0.08f)
            color = Color.argb(170, 20, 20, 24)
        }
        val labelPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
            textSize = pipSize * 0.66f
        }

        tokens.forEach { tok ->
            val rect = RectF(curX, curY, curX + pipSize, curY + pipSize)
            val symFile = cachedSymbols[tok.lowercase()]
            val symBmp = symFile?.takeIf { it.exists() }?.let { f ->
                runCatching { BitmapFactory.decodeFile(f.absolutePath) }.getOrNull()
            }
            if (symBmp != null) {
                canvas.drawBitmap(symBmp, null, rect, bitmapPaint)
                symBmp.recycle()
            } else {
                val (bgColor, fgColor) = manaColors(tok)
                val cx = rect.centerX()
                val cy = rect.centerY()
                val r = pipSize / 2f
                circlePaint.color = bgColor
                canvas.drawCircle(cx, cy, r, circlePaint)
                canvas.drawCircle(cx, cy, r, borderPaint)
                labelPaint.color = fgColor
                val fm = labelPaint.fontMetrics
                val by = cy - (fm.ascent + fm.descent) / 2f
                canvas.drawText(tok, cx, by, labelPaint)
            }
            curX += pipSize + gap
        }
    }

    private fun manaColors(token: String): Pair<Int, Int> = when (token.uppercase()) {
        "W" -> Color.rgb(248, 243, 212) to Color.rgb(28, 24, 18)
        "U" -> Color.rgb(179, 214, 245) to Color.rgb(16, 36, 62)
        "B" -> Color.rgb(184, 174, 178) to Color.rgb(20, 16, 20)
        "R" -> Color.rgb(245, 178, 152) to Color.rgb(66, 20, 12)
        "G" -> Color.rgb(168, 216, 178) to Color.rgb(16, 52, 24)
        else -> Color.rgb(206, 204, 202) to Color.rgb(24, 24, 28)
    }

    private fun drawCenterCroppedBitmap(canvas: Canvas, src: Bitmap, dst: RectF, paint: Paint) {
        val srcW = src.width.toFloat().coerceAtLeast(1f)
        val srcH = src.height.toFloat().coerceAtLeast(1f)
        val dstRatio = dst.width() / dst.height().coerceAtLeast(1f)
        val srcRatio = srcW / srcH
        val cropRect = if (srcRatio > dstRatio) {
            val newW = srcH * dstRatio
            val dx = (srcW - newW) / 2f
            Rect(dx.roundToInt(), 0, (dx + newW).roundToInt(), src.height)
        } else {
            val newH = srcW / dstRatio
            val dy = (srcH - newH) / 2f
            Rect(0, dy.roundToInt(), src.width, (dy + newH).roundToInt())
        }
        canvas.drawBitmap(src, cropRect, dst, paint)
    }

    private fun drawFitInsideBitmap(canvas: Canvas, src: Bitmap, dst: RectF, paint: Paint) {
        val scale = min(dst.width() / src.width.coerceAtLeast(1), dst.height() / src.height.coerceAtLeast(1))
        val drawW = src.width * scale
        val drawH = src.height * scale
        val left = dst.left + (dst.width() - drawW) / 2f
        val top = dst.top + (dst.height() - drawH) / 2f
        canvas.drawBitmap(src, null, RectF(left, top, left + drawW, top + drawH), paint)
    }

    private fun hasTransparentArtWindow(
        frameBitmap: Bitmap,
        artBox: MseHitbox,
        cardW: Int,
        cardH: Int,
    ): Boolean {
        if (!frameBitmap.hasAlpha() || cardW <= 0 || cardH <= 0) return false
        val sx = frameBitmap.width.toFloat() / cardW.toFloat()
        val sy = frameBitmap.height.toFloat() / cardH.toFloat()
        val sampleCoords = listOf(
            0.5f to 0.5f,
            0.25f to 0.25f,
            0.75f to 0.25f,
            0.25f to 0.75f,
            0.75f to 0.75f,
        )
        var transparentCount = 0
        for ((fx, fy) in sampleCoords) {
            val px = ((artBox.left + artBox.width * fx) * sx).roundToInt().coerceIn(0, frameBitmap.width - 1)
            val py = ((artBox.top + artBox.height * fy) * sy).roundToInt().coerceIn(0, frameBitmap.height - 1)
            val alpha = Color.alpha(frameBitmap.getPixel(px, py))
            if (alpha < 220) transparentCount++
        }
        return transparentCount >= 3
    }

    private fun findHitbox(spec: MseStyleSpec, field: String): MseHitbox? =
        spec.hitboxes.firstOrNull { !it.isHiddenOrConditional && it.field.equals(field, ignoreCase = true) }

    private fun defaultArtHitbox(spec: MseStyleSpec): MseHitbox = MseHitbox(
        field = "image",
        left = spec.cardWidthPx * 0.077f,
        top = spec.cardHeightPx * 0.115f,
        width = spec.cardWidthPx * 0.846f,
        height = spec.cardHeightPx * 0.44f,
    )

    private fun defaultPtHitbox(spec: MseStyleSpec): MseHitbox = MseHitbox(
        field = "pt",
        left = spec.cardWidthPx * 0.76f,
        top = spec.cardHeightPx * 0.892f,
        width = spec.cardWidthPx * 0.16f,
        height = spec.cardHeightPx * 0.055f,
        fontSize = 14f,
    )

    private fun cleanMseText(raw: String, cardName: String): String {
        val replacedName = raw.replace("~", cardName.ifBlank { "this card" })
        return MSE_TAG_REGEX.replace(replacedName, "").trim()
    }

    private fun parseHexColor(hex: String?): Int {
        if (hex.isNullOrBlank()) return Color.rgb(24, 24, 28)
        return runCatching { Color.parseColor(hex.trim()) }.getOrDefault(Color.rgb(24, 24, 28))
    }
}
