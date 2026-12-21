package com.wlinus.photobound

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import java.io.InputStream
import kotlin.math.abs

/** Reads the EXIF fields PhotoBound displays. Missing EXIF never throws. */
object ExifReader {

    fun openExif(context: Context, uri: Uri): ExifInterface? = try {
        context.contentResolver.openInputStream(uri)?.use { ExifInterface(it) }
    } catch (_: Exception) {
        null
    }

    fun read(context: Context, uri: Uri): PhotoMeta {
        val bounds = decodeBounds(context, uri)
        val exif = openExif(context, uri)
        if (exif == null) {
            return PhotoMeta(
                uri = uri.toString(),
                width = bounds.first,
                height = bounds.second
            )
        }
        try {
            val make = clean(exif.getAttribute(ExifInterface.TAG_MAKE))
            val model = clean(exif.getAttribute(ExifInterface.TAG_MODEL))
            var lens = clean(exif.getAttribute(ExifInterface.TAG_LENS_MODEL))
            if (lens.isEmpty()) {
                lens = lensFromSpec(exif.getAttribute(ExifInterface.TAG_LENS_SPECIFICATION))
            }

            var fNumber = positive(exif.getAttributeDouble(ExifInterface.TAG_F_NUMBER, -1.0))
            if (fNumber == null) {
                fNumber = positive(exif.getAttributeDouble(ExifInterface.TAG_APERTURE_VALUE, -1.0))
            }

            val exposure = positive(exif.getAttributeDouble(ExifInterface.TAG_EXPOSURE_TIME, -1.0))
            val iso = readIso(exif)
            val focal = positive(exif.getAttributeDouble(ExifInterface.TAG_FOCAL_LENGTH, -1.0))
            val focal35 = readFocalLength35mm(exif, focal, bounds.first, bounds.second)
            val bias = readDoubleTag(exif, ExifInterface.TAG_EXPOSURE_BIAS_VALUE)
            val metering = readIntTag(exif, ExifInterface.TAG_METERING_MODE)
            val whiteBalance = readIntTag(exif, ExifInterface.TAG_WHITE_BALANCE)
            val flash = readIntTag(exif, ExifInterface.TAG_FLASH)
            val exposureProgram = readIntTag(exif, ExifInterface.TAG_EXPOSURE_PROGRAM)
            val colorSpace = readIntTag(exif, ExifInterface.TAG_COLOR_SPACE)
            val altitude = readAltitude(exif)

            val rawDate = clean(exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL))
                .ifEmpty { clean(exif.getAttribute(ExifInterface.TAG_DATETIME)) }
            val dateText = formatDate(rawDate)

            val gps = readGps(exif)

            val orientation = try {
                exif.getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL
                )
            } catch (_: Exception) {
                ExifInterface.ORIENTATION_NORMAL
            }
            val rotated = orientation in 5..8
            val width = if (rotated) bounds.second else bounds.first
            val height = if (rotated) bounds.first else bounds.second

            return PhotoMeta(
                uri = uri.toString(),
                width = width,
                height = height,
                make = make,
                model = model,
                lens = lens,
                fNumber = fNumber,
                exposureTime = exposure,
                iso = iso,
                focalLength = focal,
                focalLength35mm = focal35,
                exposureBias = bias,
                meteringMode = metering,
                whiteBalance = whiteBalance,
                flash = flash,
                exposureProgram = exposureProgram,
                colorSpace = colorSpace,
                gpsAltitude = altitude,
                datetime = dateText,
                artist = clean(exif.getAttribute(ExifInterface.TAG_ARTIST)),
                copyright = clean(exif.getAttribute(ExifInterface.TAG_COPYRIGHT)),
                gpsLat = gps?.first,
                gpsLon = gps?.second
            )
        } catch (_: Exception) {
            return PhotoMeta(uri = uri.toString(), width = bounds.first, height = bounds.second)
        }
    }

    fun readOrientation(context: Context, uri: Uri): Int {
        val exif = openExif(context, uri) ?: return ExifInterface.ORIENTATION_NORMAL
        return try {
            exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
        } catch (_: Exception) {
            ExifInterface.ORIENTATION_NORMAL
        }
    }

    fun decodeBounds(context: Context, uri: Uri): Pair<Int, Int> {
        return try {
            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, options)
            }
            Pair(maxOf(0, options.outWidth), maxOf(0, options.outHeight))
        } catch (_: Exception) {
            Pair(0, 0)
        }
    }

    private fun readGps(exif: ExifInterface): Pair<Double, Double>? {
        val latText = clean(exif.getAttribute(ExifInterface.TAG_GPS_LATITUDE))
        val lonText = clean(exif.getAttribute(ExifInterface.TAG_GPS_LONGITUDE))
        if (latText.isNotEmpty() && lonText.isNotEmpty()) {
            val lat = dms(latText)
            val lon = dms(lonText)
            if (lat != null && lon != null) {
                val signedLat = if (clean(exif.getAttribute(ExifInterface.TAG_GPS_LATITUDE_REF))
                        .uppercase() == "S"
                ) -lat else lat
                val signedLon = if (clean(exif.getAttribute(ExifInterface.TAG_GPS_LONGITUDE_REF))
                        .uppercase() == "W"
                ) -lon else lon
                if (abs(signedLat) <= 90.0 && abs(signedLon) <= 180.0) {
                    return Pair(signedLat, signedLon)
                }
            }
        }
        return try {
            val fallback = FloatArray(2)
            if (exif.getLatLong(fallback) &&
                abs(fallback[0].toDouble()) <= 90.0 &&
                abs(fallback[1].toDouble()) <= 180.0
            ) {
                Pair(fallback[0].toDouble(), fallback[1].toDouble())
            } else {
                null
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun dms(text: String): Double? {
        val parts = text.split(",").map { parseRational(it.trim()) ?: return null }
        return when (parts.size) {
            0 -> null
            1 -> parts[0]
            2 -> parts[0] + parts[1] / 60.0
            else -> parts[0] + parts[1] / 60.0 + parts[2] / 3600.0
        }
    }

    private fun parseRational(text: String): Double? {
        val parts = text.split("/")
        val numerator = parts[0].toDoubleOrNull() ?: return null
        if (parts.size == 1) return numerator
        val denominator = parts[1].toDoubleOrNull() ?: return null
        return if (denominator == 0.0) null else numerator / denominator
    }

    private fun readIso(exif: ExifInterface): Int? {
        for (tag in listOf(
            ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY,
            ExifInterface.TAG_ISO_SPEED_RATINGS
        )) {
            try {
                val value = exif.getAttributeInt(tag, 0)
                if (value > 0) return value
            } catch (_: Exception) {
                // Try the next tag.
            }
        }
        return null
    }

    private fun lensFromSpec(raw: String?): String {
        val text = clean(raw)
        if (text.isEmpty()) return ""
        val tokens = Regex("[0-9]+(?:\\.[0-9]+)?(?:/[0-9]+(?:\\.[0-9]+)?)?").findAll(text)
            .mapNotNull { token ->
                val parts = token.value.split("/")
                val number = when (parts.size) {
                    1 -> parts[0].toDoubleOrNull()
                    2 -> parts[0].toDoubleOrNull()?.div(parts[1].toDoubleOrNull() ?: 0.0)
                    else -> null
                }
                number?.takeIf { it > 0 }
            }
            .toList()
        if (tokens.size < 4) return ""
        return try {
            val focal = if (tokens[0] != tokens[1]) {
                "${MetaFormat.g(tokens[0])}-${MetaFormat.g(tokens[1])}mm"
            } else {
                "${MetaFormat.g(tokens[0])}mm"
            }
            val aperture = if (tokens[2] != tokens[3]) {
                "f/${MetaFormat.g(tokens[2])}-${MetaFormat.g(tokens[3])}"
            } else {
                "f/${MetaFormat.g(tokens[2])}"
            }
            "$focal $aperture"
        } catch (_: Exception) {
            ""
        }
    }

    private fun formatDate(raw: String): String {
        if (raw.isEmpty()) return ""
        var index = 0
        val builder = StringBuilder(raw.replace('T', ' '))
        var replaced = 0
        while (index < builder.length && replaced < 2) {
            if (builder[index] == ':') {
                builder.setCharAt(index, '-')
                replaced++
            }
            index++
        }
        return builder.toString().take(16)
    }

    /**
     * Uses the EXIF 35mm-equivalent tag when present, otherwise derives it from
     * the focal plane resolution and the stored pixel dimensions. Returns null
     * when neither source is usable; never guesses a crop factor.
     */
    private fun readFocalLength35mm(
        exif: ExifInterface,
        focal: Double?,
        pixelWidth: Int,
        pixelHeight: Int
    ): Int? {
        val tagged = try {
            exif.getAttributeInt(ExifInterface.TAG_FOCAL_LENGTH_IN_35MM_FILM, 0)
        } catch (_: Exception) {
            0
        }
        if (tagged > 0) return tagged

        val physical = focal ?: return null
        if (pixelWidth <= 0 || pixelHeight <= 0) return null
        val xResolution = positive(
            exif.getAttributeDouble(ExifInterface.TAG_FOCAL_PLANE_X_RESOLUTION, -1.0)
        ) ?: return null
        val yResolution = positive(
            exif.getAttributeDouble(ExifInterface.TAG_FOCAL_PLANE_Y_RESOLUTION, -1.0)
        ) ?: return null
        val unitMm = when (
            try {
                exif.getAttributeInt(ExifInterface.TAG_FOCAL_PLANE_RESOLUTION_UNIT, 0)
            } catch (_: Exception) {
                0
            }
        ) {
            2 -> 25.4   // inch
            3 -> 10.0   // centimetre
            else -> return null
        }
        val sensorWidth = pixelWidth / xResolution * unitMm
        val sensorHeight = pixelHeight / yResolution * unitMm
        val diagonal = kotlin.math.hypot(sensorWidth, sensorHeight)
        if (!diagonal.isFinite() || diagonal <= 0.0) return null
        val equivalent = physical * 43.266615 / diagonal
        if (!equivalent.isFinite() || equivalent <= 0.0) return null
        return Math.round(equivalent).toInt()
    }

    /** Human-readable rows for the "查看 EXIF" dialog. */
    fun details(context: Context, uri: Uri, meta: PhotoMeta): List<Pair<String, String>> {
        val exif = openExif(context, uri)
        val rows = mutableListOf<Pair<String, String>>()
        fun add(label: String, value: String) {
            rows.add(label to value.ifBlank { "未提供" })
        }
        add("相机", listOf(meta.make, meta.model).filter { it.isNotEmpty() }.joinToString(" "))
        add("镜头", meta.lensDisplay)
        add("焦距", MetaFormat.formatFocal(meta, "both"))
        add("光圈", meta.fNumber?.takeIf { it != 0.0 }
            ?.let { "f/${MetaFormat.g(it)}" } ?: "")
        add("快门", meta.exposureTime?.takeIf { it != 0.0 }?.let { seconds ->
            if (seconds >= 1) "${MetaFormat.g(seconds)}s"
            else "1/${Math.round(1 / seconds)}s"
        } ?: "")
        add("ISO", meta.iso?.takeIf { it != 0 }?.toString() ?: "")
        add("曝光补偿", MetaFormat.exposureBiasText(meta.exposureBias))
        add("曝光程序", MetaFormat.exposureProgramText(meta.exposureProgram))
        add("测光模式", MetaFormat.meteringText(meta.meteringMode, meta.brandKey))
        add("白平衡", MetaFormat.whiteBalanceText(meta.whiteBalance))
        add("闪光灯", MetaFormat.flashText(meta.flash))
        add("色彩空间", MetaFormat.colorSpaceText(meta.colorSpace))
        add("拍摄时间", meta.datetime)
        add("GPS 坐标", meta.coordsText())
        add("海拔", MetaFormat.altitudeText(meta.gpsAltitude))
        val orientation = try {
            exif?.getAttributeInt(
                ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL
            ) ?: ExifInterface.ORIENTATION_NORMAL
        } catch (_: Exception) {
            ExifInterface.ORIENTATION_NORMAL
        }
        add("方向", orientationText(orientation))
        add("软件", clean(exif?.getAttribute(ExifInterface.TAG_SOFTWARE)))
        add("Artist（作者）", meta.artist)
        add("Copyright（版权）", meta.copyright)
        add("像素尺寸", if (meta.width > 0 && meta.height > 0)
            "${meta.width} × ${meta.height}" else "")
        val counts = try {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                MakerNotes.shutterCounts(
                    JpegExif.extractFromStream(stream), meta.make, meta.model
                )
            }
        } catch (_: Exception) {
            null
        } ?: MakerNotes.ShutterCounts()
        when {
            !counts.hasMakerNotes -> rows.add("快门次数" to "未检测到 MakerNotes")
            counts.total == null && counts.mechanical == null ->
                rows.add("快门次数" to "该机型不支持或未提供")
            else -> {
                counts.total?.let { rows.add(counts.totalLabel to it.toString()) }
                counts.mechanical?.let { rows.add("机械快门数" to it.toString()) }
            }
        }
        return rows
    }

    fun orientationText(value: Int): String = when (value) {
        2 -> "水平镜像"
        3 -> "旋转 180°"
        4 -> "垂直镜像"
        5 -> "水平镜像后顺时针 90°"
        6 -> "顺时针 90°"
        7 -> "水平镜像后逆时针 90°"
        8 -> "逆时针 90°"
        else -> "正常"
    }

    private fun readIntTag(exif: ExifInterface, tag: String): Int? = try {
        val value = exif.getAttributeInt(tag, -1)
        if (value >= 0) value else null
    } catch (_: Exception) {
        null
    }

    private fun readDoubleTag(exif: ExifInterface, tag: String): Double? = try {
        val value = exif.getAttributeDouble(tag, Double.NaN)
        if (value.isFinite()) value else null
    } catch (_: Exception) {
        null
    }

    private fun readAltitude(exif: ExifInterface): Double? {
        val raw = readDoubleTag(exif, ExifInterface.TAG_GPS_ALTITUDE) ?: return null
        val ref = readIntTag(exif, ExifInterface.TAG_GPS_ALTITUDE_REF) ?: 0
        return if (ref == 1) -raw else raw
    }

    private fun positive(value: Double): Double? =
        if (value.isFinite() && value > 0) value else null

    private fun clean(value: String?): String =
        (value ?: "").replace("\u0000", "").trim()
}
