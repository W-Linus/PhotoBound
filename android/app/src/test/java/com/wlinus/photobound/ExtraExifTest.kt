package com.wlinus.photobound

import android.graphics.Bitmap
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ExtraExifTest {

    private val app = RuntimeEnvironment.getApplication()

    private fun createJpeg(): File {
        val file = File(app.cacheDir, "extra-exif.jpg")
        val bitmap = Bitmap.createBitmap(120, 80, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(0xFF506070.toInt())
        try {
            FileOutputStream(file).use {
                check(bitmap.compress(Bitmap.CompressFormat.JPEG, 95, it))
            }
        } finally {
            bitmap.recycle()
        }
        val exif = ExifInterface(file.absolutePath)
        exif.setAttribute(ExifInterface.TAG_MAKE, "NIKON CORPORATION")
        exif.setAttribute(ExifInterface.TAG_MODEL, "NIKON Z 6_2")
        exif.setAttribute(ExifInterface.TAG_LENS_MODEL, "NIKKOR Z 24-70mm f/2.8 S")
        exif.setAttribute(ExifInterface.TAG_FOCAL_LENGTH, "50/1")
        exif.setAttribute(ExifInterface.TAG_FOCAL_LENGTH_IN_35MM_FILM, "75")
        exif.setAttribute(ExifInterface.TAG_F_NUMBER, "2.8")
        exif.setAttribute(ExifInterface.TAG_APERTURE_VALUE, "2.8")
        exif.setAttribute(ExifInterface.TAG_EXPOSURE_TIME, "0.004")
        exif.setAttribute(ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY, "400")
        exif.setAttribute(ExifInterface.TAG_EXPOSURE_BIAS_VALUE, "-2/3")
        exif.setAttribute(ExifInterface.TAG_METERING_MODE, "5")
        exif.setAttribute(ExifInterface.TAG_WHITE_BALANCE, "0")
        exif.setAttribute(ExifInterface.TAG_FLASH, "65")
        exif.setAttribute(ExifInterface.TAG_EXPOSURE_PROGRAM, "3")
        exif.setAttribute(ExifInterface.TAG_COLOR_SPACE, "1")
        exif.setAttribute(ExifInterface.TAG_GPS_LATITUDE, "31/1,13/1,49/1")
        exif.setAttribute(ExifInterface.TAG_GPS_LATITUDE_REF, "N")
        exif.setAttribute(ExifInterface.TAG_GPS_LONGITUDE, "121/1,28/1,25/1")
        exif.setAttribute(ExifInterface.TAG_GPS_LONGITUDE_REF, "E")
        exif.setAttribute(ExifInterface.TAG_GPS_ALTITUDE, "1234")
        exif.setAttribute(ExifInterface.TAG_GPS_ALTITUDE_REF, "0")
        exif.setAttribute(ExifInterface.TAG_DATETIME_ORIGINAL, "2026:01:02 03:04:05")
        exif.setAttribute(ExifInterface.TAG_SOFTWARE, "PhotoBound Test")
        exif.setAttribute(ExifInterface.TAG_ARTIST, "Tester")
        exif.setAttribute(ExifInterface.TAG_COPYRIGHT, "2026 Tester")
        exif.setAttribute(ExifInterface.TAG_ORIENTATION, "1")
        exif.saveAttributes()
        return file
    }

    @Test
    fun extraTagsAreParsedAndFormatted() {
        val meta = ExifReader.read(app, Uri.fromFile(createJpeg()))
        assertEquals(2.8, meta.fNumber ?: 0.0, 0.001)
        assertEquals(-2.0 / 3.0, meta.exposureBias ?: 0.0, 0.001)
        assertEquals(5, meta.meteringMode)
        assertEquals(0, meta.whiteBalance)
        assertEquals(65, meta.flash)
        assertEquals(3, meta.exposureProgram)
        assertEquals(1, meta.colorSpace)
        assertNull("测试 JPEG 未写入海拔时不应猜值", meta.gpsAltitude)
        assertEquals("海拔 -12m", MetaFormat.altitudeText(-12.0))
        assertEquals("海拔 1234m", MetaFormat.altitudeText(1234.0))

        assertEquals("-0.7EV", MetaFormat.extraValue("exposure_bias", meta))
        assertEquals("矩阵测光", MetaFormat.extraValue("metering", meta))
        assertEquals("白平衡 自动", MetaFormat.extraValue("white_balance", meta))
        assertEquals("闪光（防红眼）", MetaFormat.extraValue("flash", meta))
        assertEquals("光圈优先", MetaFormat.extraValue("exposure_program", meta))
        assertEquals("sRGB", MetaFormat.extraValue("color_space", meta))
        assertEquals("海拔 1234m", MetaFormat.extraValue("altitude", meta.copy(gpsAltitude = 1234.0)))
    }

    @Test
    fun detailsDialogListsCompleteExif() {
        val file = createJpeg()
        val uri = Uri.fromFile(file)
        val meta = ExifReader.read(app, uri).copy(gpsAltitude = 1234.0)
        val rows = ExifReader.details(app, uri, meta).toMap()

        assertEquals("NIKON CORPORATION NIKON Z 6_2", rows["相机"])
        assertEquals("50mm  (75mm eq.)", rows["焦距"])
        assertEquals("f/2.8", rows["光圈"])
        assertEquals("1/250s", rows["快门"])
        assertEquals("400", rows["ISO"])
        assertEquals("-0.7EV", rows["曝光补偿"])
        assertEquals("光圈优先", rows["曝光程序"])
        assertEquals("矩阵测光", rows["测光模式"])
        assertEquals("白平衡 自动", rows["白平衡"])
        assertEquals("闪光（防红眼）", rows["闪光灯"])
        assertEquals("sRGB", rows["色彩空间"])
        assertEquals("2026-01-02 03:04", rows["拍摄时间"])
        assertEquals("31.230278°N, 121.473611°E", rows["GPS 坐标"])
        assertEquals("海拔 1234m", rows["海拔"])
        assertEquals("正常", rows["方向"])
        assertEquals("PhotoBound Test", rows["软件"])
        assertEquals("Tester", rows["Artist（作者）"])
        assertEquals("2026 Tester", rows["Copyright（版权）"])
        assertEquals("120 × 80", rows["像素尺寸"])
        assertEquals("未检测到 MakerNotes", rows["快门次数"])
    }

    @Test
    fun extraFieldsDefaultOffAndPersist() {
        val defaults = AppConfig.defaultFields()
        for (key in MetaFormat.EXTRA_KEYS) {
            assertFalse("$key 应默认关闭", defaults[key] ?: true)
        }
        assertTrue(defaults["lens"] == true)
        assertTrue(defaults["camera"] == true)
        assertTrue(defaults["exposure"] == true)
        assertTrue(defaults["datetime"] == true)

        val cfg = AppConfig()
        cfg.fields["metering"] = true
        cfg.fields["altitude"] = true
        cfg.save(app)
        val loaded = AppConfig.load(app)
        assertTrue(loaded.fields["metering"] == true)
        assertTrue(loaded.fields["altitude"] == true)
        assertFalse(loaded.fields["flash"] == true)
    }
}
