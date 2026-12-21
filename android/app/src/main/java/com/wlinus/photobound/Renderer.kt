package com.wlinus.photobound

import android.content.res.AssetManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Port of photobound/renderer.py. Every template keeps the photo at its exact
 * pixel size; only the surrounding information border is added.
 */
class Renderer(private val assets: AssetManager) {

    data class Palette(
        val bg: Int,
        val primary: Int,
        val secondary: Int,
        val tertiary: Int,
        val hairline: Int,
        val photoEdge: Int
    )

    private class TextLine(
        val text: String,
        val font: Paint,
        val cjk: Paint,
        val fill: Int
    )

    private val typefaceCache = HashMap<Pair<String, Int>, Typeface>()
    private val cjkTypefaceCache = HashMap<Boolean, Typeface>()
    private val logoCache = HashMap<String, Bitmap?>()
    private val filterPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

    /** Test hooks: recorded only when [recordLayoutForTest] is enabled. */
    internal var recordLayoutForTest = false
    internal val drawnTextsForTest = mutableListOf<String>()
    internal var minTextScaleForTest = 1f

    // ------------------------------------------------------------------
    // public API
    // ------------------------------------------------------------------
    fun render(
        photo: Bitmap,
        meta: PhotoMeta,
        cfg: AppConfig,
        maxWidth: Int? = null
    ): Bitmap {
        if (recordLayoutForTest) {
            drawnTextsForTest.clear()
            minTextScaleForTest = 1f
        }
        var source = photo
        var temporary: Bitmap? = null
        if (maxWidth != null && photo.width > maxWidth) {
            val height = max(1, (photo.height.toFloat() * maxWidth / photo.width).roundToInt())
            temporary = Bitmap.createScaledBitmap(photo, maxWidth, height, true)
            source = temporary
        }
        val result = when (cfg.template) {
            "top_bottom" -> topBottom(source, meta, cfg)
            "thin" -> thin(source, meta, cfg)
            "magazine" -> magazine(source, meta, cfg)
            "dark" -> classic(source, meta, cfg, true)
            "blur" -> blur(source, meta, cfg)
            else -> classic(source, meta, cfg, false)
        }
        if (temporary != null && temporary !== result) temporary.recycle()
        return result
    }

    // ------------------------------------------------------------------
    // colour / type helpers
    // ------------------------------------------------------------------
    private fun rgb(value: String?): Int {
        var text = (value ?: "#FFFFFF").trim().removePrefix("#")
        if (text.length == 3) text = text.map { "$it$it" }.joinToString("")
        return try {
            Color.rgb(
                text.substring(0, 2).toInt(16),
                text.substring(2, 4).toInt(16),
                text.substring(4, 6).toInt(16)
            )
        } catch (_: Exception) {
            Color.WHITE
        }
    }

    private fun buildPalette(background: String?): Palette {
        val bg = rgb(background)
        val luminance = (0.2126 * Color.red(bg) + 0.7152 * Color.green(bg) + 0.0722 * Color.blue(bg)) / 255.0
        return if (luminance > 0.55) {
            Palette(bg, 0xFF181818.toInt(), 0xFF707070.toInt(), 0xFF969696.toInt(),
                0xFFD8D8D8.toInt(), 0xFFE8E8E8.toInt())
        } else {
            Palette(bg, 0xFFF6F6F6.toInt(), 0xFFB2B2B2.toInt(), 0xFF8C8C8C.toInt(),
                0xFF3E3E3E.toInt(), 0xFF464646.toInt())
        }
    }

    private fun onDark(palette: Palette): Boolean =
        (0.2126 * Color.red(palette.bg) + 0.7152 * Color.green(palette.bg) +
            0.0722 * Color.blue(palette.bg)) / 255.0 < 0.55

    private fun typeface(family: String, weight: Int): Typeface {
        val resolvedFamily = if (family in Fonts.FAMILY_IDS) family else "Barlow"
        val resolvedWeight = if (weight >= 600) 700 else 400
        return typefaceCache.getOrPut(resolvedFamily to resolvedWeight) {
            try {
                when (resolvedFamily) {
                    "Barlow" -> Typeface.createFromAsset(
                        assets,
                        if (resolvedWeight == 700) "fonts/Barlow-Bold.ttf"
                        else "fonts/Barlow-Regular.ttf"
                    )
                    "Inter" -> variableTypeface("fonts/Inter-Variable.ttf", resolvedWeight)
                    "Montserrat" -> variableTypeface("fonts/Montserrat-Variable.ttf", resolvedWeight)
                    "Manrope" -> variableTypeface("fonts/Manrope-Variable.ttf", resolvedWeight)
                    else -> Typeface.DEFAULT
                }
            } catch (_: Exception) {
                Typeface.DEFAULT
            }
        }
    }

    private fun variableTypeface(path: String, weight: Int): Typeface {
        return try {
            Typeface.Builder(assets, path)
                .setFontVariationSettings("'wght' $weight")
                .build()
        } catch (_: Exception) {
            Typeface.createFromAsset(assets, path)
        }
    }

    private fun cjkTypeface(bold: Boolean): Typeface =
        cjkTypefaceCache.getOrPut(bold) {
            Typeface.create("sans-serif", if (bold) Typeface.BOLD else Typeface.NORMAL)
        }

    private fun line(cfg: AppConfig, text: String, size: Float, bold: Boolean, fill: Int): TextLine {
        val px = max(6f, size.roundToInt().toFloat())
        val latin = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            typeface = typeface(cfg.font, if (bold) 700 else 400)
            textSize = px
            color = fill
        }
        val cjk = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            typeface = cjkTypeface(bold)
            textSize = px
            color = fill
        }
        return TextLine(text, latin, cjk, fill)
    }

    private fun isCjk(ch: Char): Boolean {
        val code = ch.code
        return (code in 0x2E80..0x9FFF) ||
            (code in 0xF900..0xFAFF) ||
            (code in 0xFE30..0xFE4F) ||
            (code in 0xFF00..0xFFEF)
    }

    private fun runs(text: String): List<Pair<String, Boolean>> {
        val result = mutableListOf<Pair<String, Boolean>>()
        val current = StringBuilder()
        var flag: Boolean? = null
        for (ch in text) {
            val cjk = isCjk(ch)
            if (current.isNotEmpty() && flag != null && cjk != flag) {
                result.add(current.toString() to flag)
                current.setLength(0)
            }
            current.append(ch)
            flag = cjk
        }
        if (current.isNotEmpty()) result.add(current.toString() to (flag ?: false))
        return result
    }

    private fun measure(text: String, font: Paint, cjk: Paint): Float {
        if (text.isEmpty()) return 0f
        var width = 0f
        for ((run, isCjkRun) in runs(text)) {
            width += (if (isCjkRun) cjk else font).measureText(run)
        }
        return width
    }

    private fun lineMetrics(line: TextLine): Pair<Float, Float> {
        val latin = line.font.fontMetrics
        val chinese = line.cjk.fontMetrics
        return Pair(max(-latin.ascent, -chinese.ascent), max(latin.descent, chinese.descent))
    }

    private fun lineHeight(line: TextLine): Int {
        val (ascent, descent) = lineMetrics(line)
        return (ascent + descent).roundToInt()
    }

    private fun blockHeight(lines: List<TextLine>, gap: Float): Int {
        val visible = lines.filter { it.text.isNotEmpty() }
        if (visible.isEmpty()) return 0
        var height = visible.sumOf { lineHeight(it) }
        height += gap.roundToInt() * (visible.size - 1)
        return height
    }

    /**
     * Shrinks every line in a block by the same factor until the widest line
     * fits [maxWidth]. Truncating with an ellipsis is never allowed because the
     * exported border must show the complete camera and focal information.
     */
    private fun fitScale(lines: List<TextLine>, maxWidth: Float?): Float {
        if (maxWidth == null || maxWidth <= 0f) return 1f
        var scale = 1f
        for (line in lines) {
            val width = measure(line.text, line.font, line.cjk)
            if (width > maxWidth) {
                scale = min(scale, maxWidth / width * 0.999f)
            }
        }
        return scale.coerceAtLeast(0.05f)
    }

    private fun scaleLines(lines: List<TextLine>, scale: Float) {
        if (scale >= 0.999f) return
        for (line in lines) {
            line.font.textSize *= scale
            line.cjk.textSize *= scale
        }
    }

    /**
     * Uses one shared scale for every block in an info bar so the left and
     * right columns never jump to different font sizes.
     */
    private fun fitAndScale(blocks: List<Pair<List<TextLine>, Float>>): Float {
        var scale = 1f
        for ((lines, maxWidth) in blocks) {
            val visible = lines.filter { it.text.isNotEmpty() }
            if (visible.isNotEmpty()) scale = min(scale, fitScale(visible, maxWidth))
        }
        for ((lines, _) in blocks) scaleLines(lines, scale)
        return scale
    }

    private fun drawLines(
        canvas: Canvas,
        lines: List<TextLine>,
        top: Int,
        gap: Float,
        x: Int? = null,
        align: String = "left",
        maxWidth: Float? = null,
        rightEdge: Int? = null
    ): Int {
        val visible = lines.filter { it.text.isNotEmpty() }
        if (visible.isEmpty()) return 0
        val scale = fitScale(visible, maxWidth)
        if (recordLayoutForTest) {
            minTextScaleForTest = min(minTextScaleForTest, scale)
        }
        var y = top.toFloat()
        for ((index, line) in visible.withIndex()) {
            if (scale < 1f) {
                line.font.textSize *= scale
                line.cjk.textSize *= scale
            }
            val (ascent, descent) = lineMetrics(line)
            val text = line.text
            if (recordLayoutForTest) drawnTextsForTest.add(text)
            val width = measure(text, line.font, line.cjk)
            var cursor = when (align) {
                "right" -> (rightEdge ?: x ?: 0) - width
                "center" -> (x ?: 0) - width / 2f
                else -> (x ?: 0).toFloat()
            }
            val baseline = y + ascent
            for ((run, isCjkRun) in runs(text)) {
                val paint = if (isCjkRun) line.cjk else line.font
                paint.color = line.fill
                canvas.drawText(run, cursor, baseline, paint)
                cursor += paint.measureText(run)
            }
            y += ascent + descent
            if (index < visible.size - 1) y += gap.roundToInt()
        }
        var total = visible.sumOf { lineHeight(it) }
        total += gap.roundToInt() * (visible.size - 1)
        return total
    }

    // ------------------------------------------------------------------
    // content
    // ------------------------------------------------------------------
    private fun fields(meta: PhotoMeta, cfg: AppConfig): Map<String, String> {
        val enabled = cfg.fields
        var location = ""
        if (enabled["location"] == true) {
            location = if (cfg.locationMode == "address" && meta.location.isNotEmpty()) {
                meta.location
            } else {
                meta.coordsText()
            }
        }
        return mapOf(
            "lens" to if (enabled["lens"] == true) meta.lensDisplay else "",
            "camera" to if (enabled["camera"] == true) meta.cameraDisplay else "",
            "exposure" to if (enabled["exposure"] == true) MetaFormat.formatExposure(meta, cfg.focalMode) else "",
            "datetime" to if (enabled["datetime"] == true) meta.datetime else "",
            "location" to location,
            "copyright" to if (enabled["copyright"] == true) MetaFormat.copyrightText(meta, cfg) else "",
            "extra" to extraText(meta, cfg)
        )
    }

    private fun extraText(meta: PhotoMeta, cfg: AppConfig): String =
        MetaFormat.EXTRA_KEYS.mapNotNull { key ->
            if (cfg.fields[key] == true) {
                MetaFormat.extraValue(key, meta).takeIf { it.isNotEmpty() }
            } else {
                null
            }
        }.joinToString("  ·  ")

    private fun compactLines(
        cfg: AppConfig,
        fields: Map<String, String>,
        primarySize: Float,
        secondarySize: Float,
        smallSize: Float,
        palette: Palette
    ): List<TextLine> {
        val lines = mutableListOf<TextLine>()
        val exposure = fields["exposure"] ?: ""
        if (exposure.isNotEmpty()) {
            lines.add(line(cfg, exposure, primarySize, true, palette.primary))
        }
        val extra = fields["extra"].orEmpty()
        if (extra.isNotEmpty()) {
            lines.add(line(cfg, extra, smallSize, false, palette.tertiary))
        }
        val secondary = listOfNotNull(
            fields["lens"].takeIf { !it.isNullOrEmpty() },
            fields["camera"].takeIf { !it.isNullOrEmpty() },
            fields["datetime"].takeIf { !it.isNullOrEmpty() }
        ).joinToString("  ·  ")
        if (secondary.isNotEmpty()) {
            lines.add(line(cfg, secondary, secondarySize, false, palette.secondary))
        }
        val tertiary = listOfNotNull(
            fields["location"].takeIf { !it.isNullOrEmpty() },
            fields["copyright"].takeIf { !it.isNullOrEmpty() }
        ).joinToString("  ·  ")
        if (tertiary.isNotEmpty()) {
            lines.add(line(cfg, tertiary, smallSize, false, palette.tertiary))
        }
        return lines
    }

    // ------------------------------------------------------------------
    // logo
    // ------------------------------------------------------------------
    private fun logoSource(key: String, style: String): Bitmap? {
        if (key.isEmpty()) return null
        val resolvedKey = if (key == "olympus") "om" else key
        val cacheKey = "$resolvedKey:$style"
        if (logoCache.containsKey(cacheKey)) return logoCache[cacheKey]
        val suffix = if (style == "simple") "_wordmark" else ""
        val path = "logos/$resolvedKey$suffix.png"
        val bitmap = try {
            assets.open(path).use { stream ->
                val options = BitmapFactory.Options().apply {
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                }
                BitmapFactory.decodeStream(stream, null, options)
            }
        } catch (_: Exception) {
            null
        }
        val result = bitmap?.let { cropAlpha(it) }
        logoCache[cacheKey] = result
        return result
    }

    private fun cropAlpha(source: Bitmap): Bitmap {
        val width = source.width
        val height = source.height
        val pixels = IntArray(width * height)
        source.getPixels(pixels, 0, width, 0, 0, width, height)
        var minX = width
        var minY = height
        var maxX = -1
        var maxY = -1
        for (y in 0 until height) {
            for (x in 0 until width) {
                if (Color.alpha(pixels[y * width + x]) > 0) {
                    if (x < minX) minX = x
                    if (x > maxX) maxX = x
                    if (y < minY) minY = y
                    if (y > maxY) maxY = y
                }
            }
        }
        if (maxX < minX || maxY < minY) return source
        if (minX == 0 && minY == 0 && maxX == width - 1 && maxY == height - 1) return source
        val cropped = Bitmap.createBitmap(source, minX, minY, maxX - minX + 1, maxY - minY + 1)
        if (cropped !== source) source.recycle()
        return cropped
    }

    private fun tintedLogo(source: Bitmap, color: Int): Bitmap {
        val tinted = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(tinted)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            colorFilter = PorterDuffColorFilter(color, PorterDuff.Mode.SRC_IN)
        }
        canvas.drawBitmap(source, 0f, 0f, paint)
        return tinted
    }

    private fun prepareLogo(
        meta: PhotoMeta,
        cfg: AppConfig,
        palette: Palette,
        maxWidth: Float,
        maxHeight: Float,
        darkBackground: Boolean
    ): Bitmap? {
        if (!cfg.showLogo) return null
        val style = if (cfg.logoStyle == "simple") "simple" else "color"
        val source = logoSource(meta.brandKey, style) ?: return null
        val sizeScale = cfg.logoScale.coerceIn(0.7f, 1.3f)
        val targetWidth = maxWidth * sizeScale
        val targetHeight = maxHeight * sizeScale
        val scale = max(
            min(targetWidth / source.width, targetHeight / source.height),
            0.01f
        )
        val width = max(1, (source.width * scale).roundToInt())
        val height = max(1, (source.height * scale).roundToInt())
        val logo = Bitmap.createScaledBitmap(source, width, height, true)
        if (style == "simple") {
            val tinted = tintedLogo(logo, palette.primary)
            if (tinted !== logo) logo.recycle()
            return tinted
        }
        if (!darkBackground) return logo

        val pad = max(2, (height * 0.10f).roundToInt())
        val card = Bitmap.createBitmap(width + 2 * pad, height + 2 * pad, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(card)
        val radius = max(2f, (height + 2 * pad) * 0.14f)
        val background = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
        canvas.drawRoundRect(
            RectF(0f, 0f, card.width.toFloat(), card.height.toFloat()),
            radius,
            radius,
            background
        )
        canvas.drawBitmap(logo, pad.toFloat(), pad.toFloat(), filterPaint)
        logo.recycle()
        return card
    }

    private fun pasteLogo(canvas: Canvas, logo: Bitmap, x: Int, y: Int) {
        canvas.drawBitmap(logo, x.toFloat(), y.toFloat(), filterPaint)
    }

    // ------------------------------------------------------------------
    // templates
    // ------------------------------------------------------------------
    private fun classic(
        photo: Bitmap,
        meta: PhotoMeta,
        cfg: AppConfig,
        dark: Boolean
    ): Bitmap {
        val w = photo.width
        val h = photo.height
        val margin = max(2, (w * (if (dark) 0.030 else 0.020) * cfg.marginScale).roundToInt())
        val palette = buildPalette(cfg.background)
        val isDark = onDark(palette)

        val primarySize = w * 0.0155f
        val secondarySize = w * 0.0122f
        val smallSize = w * 0.0106f
        val fields = fields(meta, cfg)

        val left = mutableListOf<TextLine>()
        if (fields["lens"].orEmpty().isNotEmpty()) {
            left.add(line(cfg, fields["lens"]!!, primarySize, true, palette.primary))
        }
        if (fields["camera"].orEmpty().isNotEmpty()) {
            left.add(line(cfg, fields["camera"]!!, secondarySize, false, palette.secondary))
        }
        if (fields["location"].orEmpty().isNotEmpty()) {
            left.add(line(cfg, fields["location"]!!, smallSize, false, palette.tertiary))
        }
        if (fields["copyright"].orEmpty().isNotEmpty()) {
            left.add(line(cfg, fields["copyright"]!!, smallSize, false, palette.tertiary))
        }

        val right = mutableListOf<TextLine>()
        if (fields["exposure"].orEmpty().isNotEmpty()) {
            right.add(line(cfg, fields["exposure"]!!, primarySize, true, palette.primary))
        }
        if (fields["extra"].orEmpty().isNotEmpty()) {
            right.add(line(cfg, fields["extra"]!!, smallSize, false, palette.tertiary))
        }
        if (fields["datetime"].orEmpty().isNotEmpty()) {
            right.add(line(cfg, fields["datetime"]!!, secondarySize, false, palette.secondary))
        }

        val gap = w * 0.0055f
        val rawBlock = max(blockHeight(left, gap), blockHeight(right, gap))
        val padTop = (w * (if (dark) 0.020 else 0.010)).roundToInt()
        val padBottom = (w * (if (dark) 0.026 else 0.028)).roundToInt()
        var barHeight = max(padTop + rawBlock + padBottom, (w * 0.045).roundToInt())

        val rightEdge = margin + w - (w * 0.008).roundToInt()
        val rightWidth = (w * 0.255).roundToInt()
        val rightX = rightEdge - rightWidth
        val dividerX = rightX - (w * 0.014).roundToInt()

        val logoMaxHeight = min(w * 0.044f, max(w * 0.02f, barHeight - w * 0.016f))
        val logo = prepareLogo(meta, cfg, palette, w * 0.17f, logoMaxHeight, isDark)
        val logoWidth = logo?.width ?: 0
        val logoHeight = logo?.height ?: 0
        val logoX: Int
        if (logo != null) {
            val logoRight = if (right.isNotEmpty()) dividerX - (w * 0.012).roundToInt() else rightEdge
            logoX = logoRight - logoWidth
        } else {
            logoX = 0
        }

        var leftMax = if (logo != null) {
            logoX - (w * 0.012).roundToInt() - margin
        } else if (right.isNotEmpty()) {
            rightX - (w * 0.03).roundToInt() - margin
        } else {
            rightEdge - margin
        }
        leftMax = max((w * 0.2).toInt(), leftMax)
        fitAndScale(
            listOf(
                left to leftMax.toFloat(),
                right to (rightEdge - rightX).toFloat()
            )
        )
        val leftBlockHeight = blockHeight(left, gap)
        val rightBlockHeight = blockHeight(right, gap)
        val blockHeight = max(leftBlockHeight, rightBlockHeight)
        barHeight = max(
            padTop + max(blockHeight, logoHeight) + padBottom,
            (w * 0.045).roundToInt()
        )

        val canvasBitmap = Bitmap.createBitmap(
            w + 2 * margin, margin + h + barHeight, Bitmap.Config.ARGB_8888
        )
        val canvas = Canvas(canvasBitmap)
        canvas.drawColor(palette.bg)
        if (dark) {
            pasteRounded(canvas, photo, margin, margin, max(2, (w * 0.006).roundToInt()))
        } else {
            canvas.drawBitmap(photo, margin.toFloat(), margin.toFloat(), filterPaint)
        }

        val barTop = margin + h
        val contentHeight = max(blockHeight, logoHeight)
        val contentTop = barTop + (barHeight - contentHeight) / 2
        val textTop = contentTop + (contentHeight - blockHeight) / 2
        if (dark) {
            val accentHeight = max(1, (w * 0.0016).roundToInt())
            val accent = Paint().apply { color = palette.primary }
            canvas.drawRect(
                margin.toFloat(),
                (barTop + (w * 0.007).roundToInt()).toFloat(),
                (margin + (w * 0.075).roundToInt()).toFloat(),
                (barTop + (w * 0.007).roundToInt() + accentHeight).toFloat(),
                accent
            )
        }

        drawLines(
            canvas, left, textTop, gap, x = margin,
            maxWidth = leftMax.toFloat()
        )
        drawLines(
            canvas, right, textTop, gap, x = rightX,
            maxWidth = (rightEdge - rightX).toFloat()
        )

        if (logo != null) {
            val logoY = contentTop + (contentHeight - logoHeight) / 2
            pasteLogo(canvas, logo, logoX, logoY)
        }

        if (logo != null && right.isNotEmpty()) {
            val lineTop = contentTop + (w * 0.003).roundToInt()
            val lineBottom = contentTop + contentHeight - (w * 0.003).roundToInt()
            val hairlineWidth = max(1, (w * 0.0009).roundToInt())
            val divider = Paint().apply { color = palette.hairline }
            canvas.drawRect(
                dividerX.toFloat(), lineTop.toFloat(),
                (dividerX + hairlineWidth).toFloat(), lineBottom.toFloat(), divider
            )
        }
        logo?.recycle()
        return canvasBitmap
    }

    private fun topBottom(photo: Bitmap, meta: PhotoMeta, cfg: AppConfig): Bitmap {
        val w = photo.width
        val h = photo.height
        val margin = max(2, (w * 0.020f * cfg.marginScale).roundToInt())
        val palette = buildPalette(cfg.background)
        val isDark = onDark(palette)
        val fields = fields(meta, cfg)

        val primarySize = w * 0.0155f
        val secondarySize = w * 0.0140f
        val smallSize = w * 0.0110f

        val logo = prepareLogo(meta, cfg, palette, w * 0.17f, w * 0.040f, isDark)
        val logoWidth = logo?.width ?: 0
        val logoHeight = logo?.height ?: 0

        val topLeft = mutableListOf<TextLine>()
        if (fields["camera"].orEmpty().isNotEmpty()) {
            topLeft.add(line(cfg, fields["camera"]!!, secondarySize, true, palette.primary))
        }
        if (fields["location"].orEmpty().isNotEmpty()) {
            topLeft.add(line(cfg, fields["location"]!!, smallSize, false, palette.tertiary))
        }
        val topRight = mutableListOf<TextLine>()
        if (fields["datetime"].orEmpty().isNotEmpty()) {
            topRight.add(line(cfg, fields["datetime"]!!, secondarySize, false, palette.secondary))
        }
        if (fields["copyright"].orEmpty().isNotEmpty()) {
            topRight.add(line(cfg, fields["copyright"]!!, smallSize, false, palette.tertiary))
        }

        val gap = w * 0.0055f
        val textX = margin + (if (logo != null) logoWidth + (w * 0.018).roundToInt() else 0)
        val rightEdge = margin + w - (w * 0.008).roundToInt()
        val leftWidth = if (topRight.isNotEmpty()) {
            rightEdge - textX - (w * 0.26).roundToInt()
        } else {
            rightEdge - textX
        }
        fitAndScale(
            listOf(
                topLeft to max((w * 0.2).toInt(), leftWidth).toFloat(),
                topRight to w * 0.30f
            )
        )
        val topBlockHeight = max(
            max(blockHeight(topLeft, gap), blockHeight(topRight, gap)),
            logoHeight
        )
        val topHeight = max((w * 0.062).roundToInt(), (w * 0.018).roundToInt() * 2 + topBlockHeight)

        val bottomLeft = mutableListOf<TextLine>()
        if (fields["lens"].orEmpty().isNotEmpty()) {
            bottomLeft.add(line(cfg, fields["lens"]!!, primarySize, true, palette.primary))
        }
        val bottomRight = mutableListOf<TextLine>()
        if (fields["exposure"].orEmpty().isNotEmpty()) {
            bottomRight.add(line(cfg, fields["exposure"]!!, primarySize, true, palette.primary))
        }
        val bottomExtra = fields["extra"].orEmpty().takeIf { it.isNotEmpty() }?.let {
            line(cfg, it, smallSize, false, palette.tertiary)
        }
        val bottomBlocks = mutableListOf<Pair<List<TextLine>, Float>>(
            bottomLeft to w * 0.56f,
            bottomRight to w * 0.38f
        )
        if (bottomExtra != null) bottomBlocks.add(listOf(bottomExtra) to w * 0.62f)
        fitAndScale(bottomBlocks)
        val bottomLeftHeight = blockHeight(bottomLeft, gap)
        val exposureHeight = blockHeight(bottomRight, gap)
        val extraHeight = bottomExtra?.let { lineHeight(it) } ?: 0
        val rightHeight = exposureHeight + if (bottomExtra != null) gap.roundToInt() + extraHeight else 0
        val bottomBlockHeight = max(bottomLeftHeight, rightHeight)
        val bottomHeight = max(
            (w * 0.062).roundToInt(),
            (w * 0.020).roundToInt() * 2 + bottomBlockHeight
        )

        val canvasBitmap = Bitmap.createBitmap(
            w + 2 * margin, topHeight + h + bottomHeight, Bitmap.Config.ARGB_8888
        )
        val canvas = Canvas(canvasBitmap)
        canvas.drawColor(palette.bg)
        canvas.drawBitmap(photo, margin.toFloat(), topHeight.toFloat(), filterPaint)

        val hairlinePaint = Paint().apply { color = palette.hairline }
        val hair = max(1, (w * 0.0008).roundToInt())
        canvas.drawRect(
            margin.toFloat(), (topHeight - hair).toFloat(),
            (margin + w).toFloat(), (topHeight - 1).toFloat(), hairlinePaint
        )
        canvas.drawRect(
            margin.toFloat(), (topHeight + h).toFloat(),
            (margin + w).toFloat(), (topHeight + h + hair - 1).toFloat(), hairlinePaint
        )

        val leftBlockHeight = blockHeight(topLeft, gap)
        drawLines(
            canvas, topLeft, (topHeight - leftBlockHeight) / 2, gap,
            x = textX, maxWidth = max((w * 0.2).toInt(), leftWidth).toFloat()
        )
        val rightBlockHeight = blockHeight(topRight, gap)
        drawLines(
            canvas, topRight, (topHeight - rightBlockHeight) / 2, gap,
            align = "right", rightEdge = rightEdge, maxWidth = w * 0.30f
        )

        if (logo != null) {
            pasteLogo(canvas, logo, margin, (topHeight - logoHeight) / 2)
        }

        val bottomTop = topHeight + h
        val bottomContentTop = bottomTop + (bottomHeight - bottomBlockHeight) / 2
        drawLines(
            canvas, bottomLeft, bottomContentTop, gap,
            x = margin, maxWidth = w * 0.56f
        )
        if (bottomRight.isNotEmpty()) {
            drawLines(
                canvas, bottomRight, bottomContentTop, gap,
                align = "right", rightEdge = rightEdge, maxWidth = w * 0.38f
            )
        }
        if (bottomExtra != null) {
            drawLines(
                canvas, listOf(bottomExtra), bottomContentTop + exposureHeight + gap.roundToInt(), 0f,
                align = "right", rightEdge = rightEdge, maxWidth = w * 0.62f
            )
        }
        logo?.recycle()
        return canvasBitmap
    }

    private fun thin(photo: Bitmap, meta: PhotoMeta, cfg: AppConfig): Bitmap {
        val w = photo.width
        val h = photo.height
        val margin = max(2, (w * 0.013f * cfg.marginScale).roundToInt())
        val palette = buildPalette(cfg.background)
        val isDark = onDark(palette)
        val fields = fields(meta, cfg)

        val primarySize = w * 0.0108f
        val secondarySize = w * 0.0098f
        val smallSize = w * 0.0092f
        val gap = w * 0.0035f

        val logo = prepareLogo(meta, cfg, palette, w * 0.12f, w * 0.030f, isDark)
        val logoHeight = logo?.height ?: 0

        val lines = compactLines(cfg, fields, primarySize, secondarySize, smallSize, palette)
        fitAndScale(listOf(lines to w * 0.60f))
        val block = blockHeight(lines, gap)
        val padTop = (w * 0.010).roundToInt()
        val padBottom = (w * 0.013).roundToInt()
        val stripHeight = max((w * 0.052).roundToInt(), padTop + max(block, logoHeight) + padBottom)

        val canvasBitmap = Bitmap.createBitmap(
            w + 2 * margin, margin + h + stripHeight, Bitmap.Config.ARGB_8888
        )
        val canvas = Canvas(canvasBitmap)
        canvas.drawColor(palette.bg)
        canvas.drawBitmap(photo, margin.toFloat(), margin.toFloat(), filterPaint)

        val hair = max(1, (w * 0.0008).roundToInt())
        canvas.drawRect(
            margin.toFloat(), (margin + h).toFloat(),
            (margin + w).toFloat(), (margin + h + hair - 1).toFloat(),
            Paint().apply { color = palette.hairline }
        )

        val contentHeight = max(block, logoHeight)
        val contentTop = margin + h + (stripHeight - contentHeight) / 2
        val textTop = contentTop + (contentHeight - block) / 2
        drawLines(
            canvas, lines, textTop, gap,
            align = "center", x = margin + w / 2, maxWidth = w * 0.60f
        )
        if (logo != null) {
            pasteLogo(canvas, logo, margin, contentTop + (contentHeight - logoHeight) / 2)
        }
        logo?.recycle()
        return canvasBitmap
    }

    private fun blur(photo: Bitmap, meta: PhotoMeta, cfg: AppConfig): Bitmap {
        val w = photo.width
        val h = photo.height
        val margin = max((w * 0.030).roundToInt(), (w * 0.055f * cfg.marginScale).roundToInt())
        val palette = Palette(
            0xFF121214.toInt(), 0xFFF8F8F8.toInt(), 0xFFD2D2D4.toInt(),
            0xFFA8A8AC.toInt(), Color.WHITE, Color.WHITE
        )
        val fields = fields(meta, cfg)

        val primarySize = w * 0.0125f
        val secondarySize = w * 0.0102f
        val smallSize = w * 0.0092f
        val gap = w * 0.0025f

        val logo = prepareLogo(meta, cfg, palette, w * 0.12f, w * 0.030f, true)
        val logoHeight = logo?.height ?: 0

        // Blur template uses a compact footer: exposure, optional extra info,
        // then one merged detail line instead of separate secondary rows.
        val lines = mutableListOf<TextLine>()
        if (fields["exposure"].orEmpty().isNotEmpty()) {
            lines.add(line(cfg, fields["exposure"]!!, primarySize, true, palette.primary))
        }
        if (fields["extra"].orEmpty().isNotEmpty()) {
            lines.add(line(cfg, fields["extra"]!!, smallSize, false, palette.tertiary))
        }
        val detail = listOfNotNull(
            fields["lens"].takeIf { !it.isNullOrEmpty() },
            fields["camera"].takeIf { !it.isNullOrEmpty() },
            fields["datetime"].takeIf { !it.isNullOrEmpty() }
        ).joinToString("  ·  ")
        if (detail.isNotEmpty()) {
            lines.add(line(cfg, detail, secondarySize, false, palette.secondary))
        }
        val footerNote = listOfNotNull(
            fields["location"].takeIf { !it.isNullOrEmpty() },
            fields["copyright"].takeIf { !it.isNullOrEmpty() }
        ).joinToString("  ·  ")
        if (footerNote.isNotEmpty()) {
            lines.add(line(cfg, footerNote, smallSize, false, palette.tertiary))
        }

        fitAndScale(listOf(lines to w * 0.66f))
        val block = blockHeight(lines, gap)
        val padTop = (w * 0.008).roundToInt()
        val padBottom = (w * 0.010).roundToInt()
        val footerHeight = max((w * 0.055).roundToInt(), padTop + max(block, logoHeight) + padBottom)

        val canvasWidth = w + 2 * margin
        val canvasHeight = margin + h + footerHeight
        val canvasBitmap = blurredBackground(
            photo, canvasWidth, canvasHeight, cfg.blurAmount, cfg.blurDarken
        )
        val canvas = Canvas(canvasBitmap)
        canvas.drawBitmap(photo, margin.toFloat(), margin.toFloat(), filterPaint)

        val contentHeight = max(block, logoHeight)
        val contentTop = margin + h + (footerHeight - contentHeight) / 2
        val textTop = contentTop + (contentHeight - block) / 2
        drawLines(
            canvas, lines, textTop, gap,
            align = "center", x = canvasWidth / 2, maxWidth = w * 0.66f
        )
        if (logo != null) {
            pasteLogo(canvas, logo, margin, contentTop + (contentHeight - logoHeight) / 2)
        }
        logo?.recycle()
        return canvasBitmap
    }

    private fun magazine(photo: Bitmap, meta: PhotoMeta, cfg: AppConfig): Bitmap {
        val w = photo.width
        val h = photo.height
        val palette = buildPalette(cfg.background)
        val isDark = onDark(palette)
        val fields = fields(meta, cfg)

        val side = max((w * 0.028).roundToInt(), (w * 0.050f * cfg.marginScale).roundToInt())
        val logo = prepareLogo(meta, cfg, palette, w * 0.20f, w * 0.036f, isDark)
        val logoHeight = logo?.height ?: 0
        val top = max((w * 0.062).roundToInt(), logoHeight + (w * 0.032).roundToInt())

        val primarySize = w * 0.0205f
        val secondarySize = w * 0.0125f
        val smallSize = w * 0.0106f
        val gap = w * 0.007f

        val left = mutableListOf<TextLine>()
        if (fields["lens"].orEmpty().isNotEmpty()) {
            left.add(line(cfg, fields["lens"]!!, primarySize, true, palette.primary))
        }
        if (fields["camera"].orEmpty().isNotEmpty()) {
            left.add(line(cfg, fields["camera"]!!, secondarySize, false, palette.secondary))
        }
        if (fields["copyright"].orEmpty().isNotEmpty()) {
            left.add(line(cfg, fields["copyright"]!!, smallSize, false, palette.tertiary))
        }

        val right = mutableListOf<TextLine>()
        if (fields["exposure"].orEmpty().isNotEmpty()) {
            right.add(line(cfg, fields["exposure"]!!, primarySize * 0.66f, true, palette.primary))
        }
        if (fields["extra"].orEmpty().isNotEmpty()) {
            right.add(line(cfg, fields["extra"]!!, smallSize, false, palette.tertiary))
        }
        if (fields["datetime"].orEmpty().isNotEmpty()) {
            right.add(line(cfg, fields["datetime"]!!, secondarySize, false, palette.secondary))
        }
        if (fields["location"].orEmpty().isNotEmpty()) {
            right.add(line(cfg, fields["location"]!!, smallSize, false, palette.tertiary))
        }

        fitAndScale(
            listOf(
                left to w * 0.55f,
                right to w * 0.34f
            )
        )
        val block = max(blockHeight(left, gap), blockHeight(right, gap))
        val ruleY = top + h + (w * 0.026).roundToInt()
        val textTop = ruleY + (w * 0.030).roundToInt()
        val bottomHeight = (w * 0.026).roundToInt() + (w * 0.030).roundToInt() +
            block + (w * 0.040).roundToInt()

        val canvasBitmap = Bitmap.createBitmap(
            w + 2 * side, top + h + bottomHeight, Bitmap.Config.ARGB_8888
        )
        val canvas = Canvas(canvasBitmap)
        canvas.drawColor(palette.bg)
        canvas.drawBitmap(photo, side.toFloat(), top.toFloat(), filterPaint)

        val hair = max(1, (w * 0.0008).roundToInt())
        canvas.drawRect(
            side.toFloat(), ruleY.toFloat(),
            (side + w).toFloat(), (ruleY + hair - 1).toFloat(),
            Paint().apply { color = palette.hairline }
        )

        drawLines(canvas, left, textTop, gap, x = side, maxWidth = w * 0.55f)
        if (right.isNotEmpty()) {
            drawLines(
                canvas, right, textTop, gap,
                align = "right", rightEdge = side + w, maxWidth = w * 0.34f
            )
        }
        if (logo != null) {
            pasteLogo(canvas, logo, side, (top - logoHeight) / 2)
        }
        logo?.recycle()
        return canvasBitmap
    }

    // ------------------------------------------------------------------
    // photo helpers
    // ------------------------------------------------------------------
    private fun pasteRounded(canvas: Canvas, photo: Bitmap, x: Int, y: Int, radius: Int) {
        val path = Path()
        path.addRoundRect(
            RectF(
                x.toFloat(), y.toFloat(),
                (x + photo.width).toFloat(), (y + photo.height).toFloat()
            ),
            radius.toFloat(), radius.toFloat(), Path.Direction.CW
        )
        canvas.save()
        canvas.clipPath(path)
        canvas.drawBitmap(photo, x.toFloat(), y.toFloat(), filterPaint)
        canvas.restore()
    }

    private fun blurredBackground(
        photo: Bitmap,
        width: Int,
        height: Int,
        blurAmount: Int,
        darkenAmount: Int
    ): Bitmap {
        val smallWidth = min(900, max(360, width / 5))
        val smallHeight = max(1, (height.toFloat() * smallWidth / width).roundToInt())
        val small = centerCrop(photo, smallWidth, smallHeight)
        val clampedBlur = blurAmount.coerceIn(0, 100)
        var blurred: Bitmap = small
        if (clampedBlur > 0) {
            val radius = max(1, (smallWidth * 0.0008f * clampedBlur).roundToInt())
            blurred = stackBlur(small, radius)
            if (blurred !== small) small.recycle()
        }
        val desaturated = desaturate(blurred)
        if (desaturated !== blurred) blurred.recycle()
        val background = Bitmap.createScaledBitmap(desaturated, width, height, true)
        if (background !== desaturated) desaturated.recycle()

        val clampedDarken = darkenAmount.coerceIn(0, 100)
        if (clampedDarken > 0) {
            val canvas = Canvas(background)
            val alpha = (0.0065f * clampedDarken * 255f).roundToInt().coerceIn(0, 255)
            canvas.drawColor(Color.argb(alpha, 8, 9, 12))
        }
        return background
    }

    private fun centerCrop(photo: Bitmap, targetWidth: Int, targetHeight: Int): Bitmap {
        val target = Bitmap.createBitmap(targetWidth, targetHeight, Bitmap.Config.ARGB_8888)
        val scale = max(
            targetWidth.toFloat() / photo.width,
            targetHeight.toFloat() / photo.height
        )
        val cropWidth = (targetWidth / scale).roundToInt().coerceAtMost(photo.width)
        val cropHeight = (targetHeight / scale).roundToInt().coerceAtMost(photo.height)
        val left = (photo.width - cropWidth) / 2
        val top = (photo.height - cropHeight) / 2
        val canvas = Canvas(target)
        canvas.drawBitmap(
            photo,
            Rect(left, top, left + cropWidth, top + cropHeight),
            Rect(0, 0, targetWidth, targetHeight),
            filterPaint
        )
        return target
    }

    private fun desaturate(source: Bitmap): Bitmap {
        val output = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            colorFilter = ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(0.78f) })
        }
        canvas.drawBitmap(source, 0f, 0f, paint)
        return output
    }

    private fun stackBlur(source: Bitmap, radius: Int): Bitmap {
        val width = source.width
        val height = source.height
        val pixels = IntArray(width * height)
        source.getPixels(pixels, 0, width, 0, 0, width, height)
        val temp = IntArray(width * height)
        var current = pixels
        var other = temp
        val clampedRadius = min(radius, max(1, min(width, height) / 2))
        repeat(3) {
            boxBlurPass(current, other, width, height, clampedRadius, true)
            boxBlurPass(other, current, width, height, clampedRadius, false)
        }
        val output = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        output.setPixels(current, 0, width, 0, 0, width, height)
        return output
    }

    private fun boxBlurPass(
        source: IntArray,
        target: IntArray,
        width: Int,
        height: Int,
        radius: Int,
        horizontal: Boolean
    ) {
        val div = radius * 2 + 1
        if (horizontal) {
            for (y in 0 until height) {
                val row = y * width
                var sumA = 0
                var sumR = 0
                var sumG = 0
                var sumB = 0
                for (offset in -radius..radius) {
                    val pixel = source[row + offset.coerceIn(0, width - 1)]
                    sumA += Color.alpha(pixel)
                    sumR += Color.red(pixel)
                    sumG += Color.green(pixel)
                    sumB += Color.blue(pixel)
                }
                for (x in 0 until width) {
                    target[row + x] = Color.argb(sumA / div, sumR / div, sumG / div, sumB / div)
                    val remove = source[row + (x - radius).coerceIn(0, width - 1)]
                    val add = source[row + (x + radius + 1).coerceIn(0, width - 1)]
                    sumA += Color.alpha(add) - Color.alpha(remove)
                    sumR += Color.red(add) - Color.red(remove)
                    sumG += Color.green(add) - Color.green(remove)
                    sumB += Color.blue(add) - Color.blue(remove)
                }
            }
        } else {
            for (x in 0 until width) {
                var sumA = 0
                var sumR = 0
                var sumG = 0
                var sumB = 0
                for (offset in -radius..radius) {
                    val pixel = source[offset.coerceIn(0, height - 1) * width + x]
                    sumA += Color.alpha(pixel)
                    sumR += Color.red(pixel)
                    sumG += Color.green(pixel)
                    sumB += Color.blue(pixel)
                }
                for (y in 0 until height) {
                    target[y * width + x] = Color.argb(
                        sumA / div, sumR / div, sumG / div, sumB / div
                    )
                    val remove = source[(y - radius).coerceIn(0, height - 1) * width + x]
                    val add = source[(y + radius + 1).coerceIn(0, height - 1) * width + x]
                    sumA += Color.alpha(add) - Color.alpha(remove)
                    sumR += Color.red(add) - Color.red(remove)
                    sumG += Color.green(add) - Color.green(remove)
                    sumB += Color.blue(add) - Color.blue(remove)
                }
            }
        }
    }
}
