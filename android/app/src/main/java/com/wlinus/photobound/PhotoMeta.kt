package com.wlinus.photobound

import java.math.BigDecimal
import java.util.Locale
import kotlin.math.abs

data class PhotoMeta(
    val uri: String = "",
    val width: Int = 0,
    val height: Int = 0,
    val make: String = "",
    val model: String = "",
    val lens: String = "",
    val fNumber: Double? = null,
    val exposureTime: Double? = null,
    val iso: Int? = null,
    val focalLength: Double? = null,
    /** 35mm-equivalent focal length from EXIF or derived from the focal plane. */
    val focalLength35mm: Int? = null,
    val exposureBias: Double? = null,
    val meteringMode: Int? = null,
    val whiteBalance: Int? = null,
    val flash: Int? = null,
    val exposureProgram: Int? = null,
    val colorSpace: Int? = null,
    val gpsAltitude: Double? = null,
    val datetime: String = "",
    val artist: String = "",
    val copyright: String = "",
    val gpsLat: Double? = null,
    val gpsLon: Double? = null,
    var location: String = "",
    var brandOverride: String = ""
) {
    val autoBrandKey: String
        get() = BrandDetector.detect(make, model)

    val brandKey: String
        get() = brandOverride.ifEmpty { autoBrandKey }

    val autoBrandName: String
        get() = BrandDetector.NAMES[autoBrandKey] ?: make.trim()

    val brandName: String
        get() = BrandDetector.NAMES[brandKey] ?: make.trim()

    val autoBrandLabel: String
        get() = BrandDetector.LABELS[autoBrandKey] ?: make.trim()

    val brandLabel: String
        get() = BrandDetector.LABELS[brandKey] ?: make.trim()

    val hasGps: Boolean
        get() = gpsLat != null && gpsLon != null

    private fun readableModel(): String {
        var value = model.replace(Regex("\\s+"), " ").trim()
        if (value.uppercase().startsWith("NIKON")) {
            for ((suffix, roman) in listOf("_3" to " III", "_2" to " II")) {
                if (value.endsWith(suffix)) {
                    value = value.dropLast(suffix.length) + roman
                    break
                }
            }
        }
        return value
    }

    val cameraDisplay: String
        get() {
            val readable = readableModel()
            if (readable.isEmpty()) return autoBrandName
            val key = autoBrandName.lowercase(Locale.ROOT)
            if (key.isNotEmpty() && !readable.lowercase(Locale.ROOT).contains(key) &&
                !readable.lowercase(Locale.ROOT).startsWith(key)
            ) {
                return "$autoBrandName $readable".trim()
            }
            return readable
        }

    val lensDisplay: String
        get() = lens.replace(Regex("\\s+"), " ").trim()

    fun coordsText(): String {
        if (!hasGps) return ""
        val lat = gpsLat ?: return ""
        val lon = gpsLon ?: return ""
        return String.format(
            Locale.US,
            "%.6f°%s, %.6f°%s",
            abs(lat), if (lat >= 0) "N" else "S",
            abs(lon), if (lon >= 0) "E" else "W"
        )
    }
}

object MetaFormat {
    /** Python-style %g formatting without trailing zeros. */
    fun g(value: Double): String =
        BigDecimal.valueOf(value).stripTrailingZeros().toPlainString()

    val EXTRA_KEYS = listOf(
        "exposure_bias", "metering", "white_balance", "flash",
        "exposure_program", "color_space", "altitude"
    )

    fun exposureBiasText(value: Double?): String {
        val number = value?.takeIf { it.isFinite() } ?: return ""
        if (abs(number) < 0.05) return "0EV"
        val text = String.format(Locale.US, "%.1f", number).trimEnd('0').trimEnd('.')
        return if (number > 0) "+${text}EV" else "${text}EV"
    }

    fun meteringText(value: Int?, brand: String = ""): String {
        val raw = value ?: return ""
        val labels = when (brand) {
            "nikon" -> listOf("平均测光", "中央重点测光", "点测光", "多点测光", "矩阵测光", "局部测光", "其他")
            "canon" -> listOf("平均测光", "中央重点平均测光", "点测光", "多区测光", "评价测光", "局部测光", "其他")
            "sony" -> listOf("整个屏幕平均测光", "中心测光", "点测光", "多点测光", "多重测光", "局部测光", "其他")
            "fujifilm" -> listOf("平均测光", "中央重点测光", "点测光", "多点测光", "多重测光", "局部测光", "其他")
            "panasonic", "lumix" -> listOf("平均测光", "中央重点测光", "点测光", "多点测光", "多区测光", "局部测光", "其他")
            "olympus", "om" -> listOf("平均测光", "中央重点测光", "点测光", "多点测光", "数码 ESP 测光", "局部测光", "其他")
            "pentax", "ricoh", "leica" -> listOf("平均测光", "中央重点测光", "点测光", "多点测光", "多区测光", "局部测光", "其他")
            "hasselblad" -> listOf("平均测光", "中央重点测光", "点测光", "多点测光", "评价测光", "局部测光", "其他")
            else -> listOf("平均", "中央重点", "点测光", "多点", "图案 / 评价", "局部", "其他")
        }
        return when (raw) {
            in 1..6 -> labels[raw - 1]
            255 -> labels[6]
            else -> ""
        }
    }

    fun whiteBalanceText(value: Int?): String = when (value) {
        0 -> "白平衡 自动"
        1 -> "白平衡 手动"
        else -> ""
    }

    fun flashText(value: Int?): String {
        val raw = value ?: return ""
        if (raw and 0x20 != 0) return "无闪光功能"
        val fired = raw and 0x1 != 0
        val redEye = raw and 0x40 != 0
        return when {
            fired && redEye -> "闪光（防红眼）"
            fired -> "闪光"
            else -> "未闪光"
        }
    }

    fun exposureProgramText(value: Int?): String = when (value) {
        0 -> "未定义"
        1 -> "手动曝光"
        2 -> "程序自动"
        3 -> "光圈优先"
        4 -> "快门优先"
        5 -> "创意程序"
        6 -> "运动程序"
        7 -> "人像模式"
        8 -> "风景模式"
        else -> ""
    }

    fun colorSpaceText(value: Int?): String = when (value) {
        1 -> "sRGB"
        2 -> "Adobe RGB"
        65535 -> "未校准"
        else -> ""
    }

    fun altitudeText(value: Double?): String =
        value?.takeIf { it.isFinite() }?.let { "海拔 ${g(it)}m" } ?: ""

    fun extraValue(key: String, meta: PhotoMeta): String = when (key) {
        "exposure_bias" -> exposureBiasText(meta.exposureBias)
        "metering" -> meteringText(meta.meteringMode, meta.brandKey)
        "white_balance" -> whiteBalanceText(meta.whiteBalance)
        "flash" -> flashText(meta.flash)
        "exposure_program" -> exposureProgramText(meta.exposureProgram)
        "color_space" -> colorSpaceText(meta.colorSpace)
        "altitude" -> altitudeText(meta.gpsAltitude)
        else -> ""
    }

    fun formatFocal(meta: PhotoMeta, mode: String): String {
        val physical = meta.focalLength?.takeIf { it != 0.0 }?.let { "${g(it)}mm" } ?: ""
        val equivalent = meta.focalLength35mm?.takeIf { it > 0 }?.let { "${it}mm" } ?: ""
        return when (mode) {
            "both" -> when {
                // Android 的信息栏字号下单个空格过窄，用两个空格保证括号前有清晰间距。
                physical.isNotEmpty() && equivalent.isNotEmpty() -> "$physical  ($equivalent eq.)"
                physical.isNotEmpty() -> physical
                equivalent.isNotEmpty() -> "$equivalent eq."
                else -> ""
            }
            "equivalent" -> if (equivalent.isNotEmpty()) "$equivalent eq." else physical
            else -> physical
        }
    }

    fun formatExposure(meta: PhotoMeta, focalMode: String = "physical"): String {
        val focal = formatFocal(meta, focalMode)
        val core = mutableListOf<String>()
        meta.fNumber?.takeIf { it != 0.0 }?.let { core.add("f/${g(it)}") }
        meta.exposureTime?.takeIf { it != 0.0 }?.let { seconds ->
            if (seconds >= 1) {
                core.add("${g(seconds)}s")
            } else {
                core.add("1/${Math.round(1 / seconds)}s")
            }
        }
        meta.iso?.takeIf { it != 0 }?.let { core.add("ISO$it") }
        val exposure = core.joinToString("   ")
        return when {
            focal.isNotEmpty() && exposure.isNotEmpty() -> "$focal  $exposure"
            focal.isNotEmpty() -> focal
            else -> exposure
        }
    }

    fun copyrightText(meta: PhotoMeta, cfg: AppConfig): String =
        copyrightText(meta.artist, meta.copyright, cfg.artist, cfg.copyright)

    fun copyrightText(
        metaArtist: String,
        metaCopyright: String,
        cfgArtist: String,
        cfgCopyright: String
    ): String {
        val artist = cfgArtist.trim().ifEmpty { metaArtist.trim() }
        var notice = cfgCopyright.trim().ifEmpty { metaCopyright.trim() }
        notice = notice.trimStart('©', ' ').trim()
        val pieces = listOf(artist, notice).filter { it.isNotEmpty() }
        if (pieces.isEmpty()) return ""
        return "© " + pieces.joinToString(" · ")
    }
}
