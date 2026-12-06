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

    fun formatFocal(meta: PhotoMeta, mode: String): String {
        val physical = meta.focalLength?.takeIf { it != 0.0 }?.let { "${g(it)}mm" } ?: ""
        val equivalent = meta.focalLength35mm?.takeIf { it > 0 }?.let { "${it}mm" } ?: ""
        return when (mode) {
            "both" -> when {
                physical.isNotEmpty() && equivalent.isNotEmpty() -> "$physical ($equivalent eq.)"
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
