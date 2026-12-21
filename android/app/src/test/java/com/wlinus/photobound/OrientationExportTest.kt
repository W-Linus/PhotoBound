package com.wlinus.photobound

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import kotlin.math.abs

/**
 * A portrait photo is stored landscape with Orientation 6/8. Decoding must
 * rotate the pixels upright, every template must paste that upright bitmap
 * 1:1, and the exported EXIF Orientation must be normalized to 1 so viewers do
 * not rotate the finished frame a second time.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class OrientationExportTest {

    private val app = RuntimeEnvironment.getApplication()
    private val red = 0xFFD02020.toInt()
    private val green = 0xFF20A040.toInt()
    private val blue = 0xFF2040C0.toInt()
    private val yellow = 0xFFE0C020.toInt()

    private fun createRotatedJpeg(orientation: Int): File {
        val file = File(app.cacheDir, "orientation-$orientation.jpg")
        val source = Bitmap.createBitmap(120, 80, Bitmap.Config.ARGB_8888)
        for (y in 0 until 80) {
            for (x in 0 until 120) {
                val color = when {
                    x < 60 && y < 40 -> red
                    x >= 60 && y < 40 -> green
                    x < 60 -> blue
                    else -> yellow
                }
                source.setPixel(x, y, color)
            }
        }
        try {
            FileOutputStream(file).use { assertTrue(source.compress(Bitmap.CompressFormat.JPEG, 95, it)) }
        } finally {
            source.recycle()
        }
        val exif = ExifInterface(file.absolutePath)
        exif.setAttribute(ExifInterface.TAG_ORIENTATION, orientation.toString())
        exif.setAttribute(ExifInterface.TAG_MAKE, "NIKON CORPORATION")
        exif.setAttribute(ExifInterface.TAG_MODEL, "NIKON Z 6_2")
        exif.setAttribute(ExifInterface.TAG_SOFTWARE, "PhotoBound Test")
        exif.saveAttributes()
        return file
    }

    @Test
    fun orientation6And8DecodeUpright() {
        val six = load(createRotatedJpeg(6))
        assertColor(blue, dominant(six, 0.25, 0.25))
        assertColor(red, dominant(six, 0.75, 0.25))
        assertColor(yellow, dominant(six, 0.25, 0.75))
        assertColor(green, dominant(six, 0.75, 0.75))
        six.recycle()

        val eight = load(createRotatedJpeg(8))
        assertColor(green, dominant(eight, 0.25, 0.25))
        assertColor(yellow, dominant(eight, 0.75, 0.25))
        assertColor(red, dominant(eight, 0.25, 0.75))
        assertColor(blue, dominant(eight, 0.75, 0.75))
        eight.recycle()
    }

    @Test
    fun allTemplatesPasteUprightPhotoWithoutResizing() {
        val loaded = load(createRotatedJpeg(6))
        assertEquals(80, loaded.width)
        assertEquals(120, loaded.height)
        paintMarkers(loaded)
        val renderer = Renderer(app.assets)
        val fields = AppConfig.defaultFields()
        try {
            for (template in Templates.IDS) {
                val cfg = AppConfig(template = template, showLogo = false, fields = fields)
                val output = renderer.render(loaded, PhotoMeta(width = 80, height = 120), cfg)
                try {
                    val topLeft = bounds(output, 0xFF010203.toInt())
                    val topRight = bounds(output, 0xFF040506.toInt())
                    val bottomLeft = bounds(output, 0xFF070809.toInt())
                    val bottomRight = bounds(output, 0xFF0A0B0C.toInt())
                    assertNotNull("$template 缺少左上标记", topLeft)
                    assertNotNull("$template 缺少右上标记", topRight)
                    assertNotNull("$template 缺少左下标记", bottomLeft)
                    assertNotNull("$template 缺少右下标记", bottomRight)
                    // No additional rotation: marker order matches the decoded bitmap.
                    assertTrue("$template 左上标记位置错误", topLeft!!.first < topRight!!.first)
                    assertTrue("$template 上排标记位置错误", topLeft.second < bottomLeft!!.second)
                    // 1:1 photo area: marker distance equals the decoded bitmap layout.
                    assertEquals("$template 横向尺寸被缩放", 54f, topRight.first - topLeft.first, 1.5f)
                    assertEquals("$template 纵向尺寸被缩放", 94f, bottomLeft.second - topLeft.second, 1.5f)
                } finally {
                    output.recycle()
                }
            }
        } finally {
            loaded.recycle()
        }
    }

    @Test
    fun exportedExifOrientationIsNormalizedAndOtherTagsKept() {
        val source = createRotatedJpeg(6)
        val segment = FileInputStream(source).use { JpegExif.extractFromStream(it) }
        assertNotNull("缺少 EXIF 段", segment)
        val original = ExifInterface(source.absolutePath)
        assertEquals(ExifInterface.ORIENTATION_ROTATE_90,
            original.getAttributeInt(ExifInterface.TAG_ORIENTATION, 1))
        assertEquals("NIKON CORPORATION", original.getAttribute(ExifInterface.TAG_MAKE))

        val upright = load(source)
        val jpeg = ByteArrayOutputStream().use { output ->
            assertTrue(upright.compress(Bitmap.CompressFormat.JPEG, 95, output))
            output.toByteArray()
        }
        upright.recycle()
        val exported = JpegExif.inject(jpeg, JpegExif.withOrientation(segment, 1))
        val check = ExifInterface(ByteArrayInputStream(exported))
        assertEquals(ExifInterface.ORIENTATION_NORMAL,
            check.getAttributeInt(ExifInterface.TAG_ORIENTATION, 1))
        assertEquals("NIKON CORPORATION", check.getAttribute(ExifInterface.TAG_MAKE))
        assertEquals("PhotoBound Test", check.getAttribute(ExifInterface.TAG_SOFTWARE))
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(exported, 0, exported.size, bounds)
        assertEquals(80, bounds.outWidth)
        assertEquals(120, bounds.outHeight)
    }

    private fun load(file: File): Bitmap {
        val bitmap = ImageLoader.load(app, Uri.fromFile(file))
        assertNotNull("无法解码 ${file.name}", bitmap)
        return bitmap!!
    }

    private fun assertColor(expected: Int, actual: Int, tolerance: Int = 70) {
        val difference = maxOf(
            abs(Color.red(expected) - Color.red(actual)),
            abs(Color.green(expected) - Color.green(actual)),
            abs(Color.blue(expected) - Color.blue(actual))
        )
        assertTrue(
            "颜色不符 expected=#" + Integer.toHexString(expected) +
                " actual=#" + Integer.toHexString(actual),
            difference <= tolerance
        )
    }

    private fun dominant(bitmap: Bitmap, fx: Double, fy: Double): Int {
        val x = (bitmap.width * fx).toInt().coerceIn(2, bitmap.width - 3)
        val y = (bitmap.height * fy).toInt().coerceIn(2, bitmap.height - 3)
        val pixels = IntArray(81)
        var index = 0
        for (dy in -4..4) {
            for (dx in -4..4) {
                pixels[index++] = bitmap.getPixel(
                    (x + dx).coerceIn(0, bitmap.width - 1),
                    (y + dy).coerceIn(0, bitmap.height - 1)
                )
            }
        }
        val redSum = pixels.sumOf { Color.red(it) }
        val greenSum = pixels.sumOf { Color.green(it) }
        val blueSum = pixels.sumOf { Color.blue(it) }
        return Color.rgb(redSum / pixels.size, greenSum / pixels.size, blueSum / pixels.size)
    }

    private fun paintMarkers(bitmap: Bitmap) {
        val colors = listOf(
            0xFF010203.toInt() to Pair(10, 10),
            0xFF040506.toInt() to Pair(bitmap.width - 16, 10),
            0xFF070809.toInt() to Pair(10, bitmap.height - 16),
            0xFF0A0B0C.toInt() to Pair(bitmap.width - 16, bitmap.height - 16)
        )
        for ((color, point) in colors) {
            for (dy in 0 until 6) {
                for (dx in 0 until 6) {
                    bitmap.setPixel(point.first + dx, point.second + dy, color)
                }
            }
        }
    }

    private fun bounds(bitmap: Bitmap, color: Int): Pair<Float, Float>? {
        var minX = Int.MAX_VALUE
        var minY = Int.MAX_VALUE
        var maxX = -1
        var maxY = -1
        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        for (y in 0 until bitmap.height) {
            for (x in 0 until bitmap.width) {
                if (pixels[y * bitmap.width + x] == color) {
                    if (x < minX) minX = x
                    if (x > maxX) maxX = x
                    if (y < minY) minY = y
                    if (y > maxY) maxY = y
                }
            }
        }
        if (maxX < 0) return null
        return Pair((minX + maxX) / 2f, (minY + maxY) / 2f)
    }
}
