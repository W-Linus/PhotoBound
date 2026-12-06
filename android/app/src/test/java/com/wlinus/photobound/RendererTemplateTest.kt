package com.wlinus.photobound

import android.graphics.Bitmap
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Off-screen render check for all six templates. The source bitmap contains
 * four unique marker pixels; finding them exactly 199 x 119 pixels apart in the
 * output proves the photo was not scaled.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class RendererTemplateTest {

    private lateinit var renderer: Renderer
    private lateinit var source: Bitmap

    private val fill = 0xFF102030.toInt()
    private val topLeft = 0xFF010203.toInt()
    private val topRight = 0xFF040506.toInt()
    private val bottomLeft = 0xFF070809.toInt()
    private val bottomRight = 0xFF0A0B0C.toInt()

    private val meta = PhotoMeta(
        uri = "test",
        width = 240,
        height = 160,
        make = "NIKON CORPORATION",
        model = "NIKON Z 6_2",
        lens = "NIKKOR Z 24-70mm f/2.8 S",
        fNumber = 2.8,
        exposureTime = 1.0 / 250.0,
        iso = 400,
        focalLength = 35.0,
        datetime = "2026-01-02 03:04",
        gpsLat = 31.2304,
        gpsLon = 121.4737,
        location = "南京东路 100, 黄浦区, 上海市, 中国",
        artist = "PhotoBound Test",
        copyright = "2026 PhotoBound Test"
    )

    @Before
    fun setUp() {
        renderer = Renderer(RuntimeEnvironment.getApplication().assets)
        source = Bitmap.createBitmap(240, 160, Bitmap.Config.ARGB_8888)
        source.eraseColor(fill)
        paintMarker(20, 20, topLeft)
        paintMarker(214, 20, topRight)
        paintMarker(20, 134, bottomLeft)
        paintMarker(214, 134, bottomRight)
        assertEquals(topLeft, source.getPixel(22, 22))
    }

    private fun paintMarker(x: Int, y: Int, color: Int) {
        for (dy in 0 until 6) {
            for (dx in 0 until 6) {
                source.setPixel(x + dx, y + dy, color)
            }
        }
    }

    @Test
    fun allTemplatesKeepPhotoAtOriginalPixelSize() {
        val fields = AppConfig.defaultFields().apply {
            for (key in AppConfig.FIELD_KEYS) put(key, true)
        }
        for (id in Templates.IDS) {
            val cfg = AppConfig(template = id, showLogo = false, fields = fields)
            val output = renderer.render(source, meta.copy(), cfg)
            try {
                assertTrue("$id canvas width", output.width >= source.width)
                assertTrue("$id canvas height", output.height > source.height)
                assertPhotoIsOneToOne(output, id)
            } finally {
                output.recycle()
            }
        }
    }

    @Test
    fun logoFontsAndChineseTextRenderWithoutError() {
        val fields = AppConfig.defaultFields().apply {
            for (key in AppConfig.FIELD_KEYS) put(key, true)
        }
        for ((template, style) in listOf("classic" to "color", "dark" to "simple", "blur" to "color")) {
            val cfg = AppConfig(
                template = template, showLogo = true, logoStyle = style, fields = fields
            )
            val output = renderer.render(source, meta.copy(), cfg)
            try {
                assertEquals("$template/$style: photo interior changed", fill,
                    output.getPixel(output.width / 2, output.height / 2))
            } finally {
                output.recycle()
            }
        }
    }

    @Test
    fun focalDisplayModeAffectsAllTemplates() {
        val fields = AppConfig.defaultFields().apply {
            for (key in AppConfig.FIELD_KEYS) put(key, true)
        }
        for (id in Templates.IDS) {
            val physical = AppConfig(
                template = id, showLogo = false, fields = fields, focalMode = "physical"
            )
            val withEquivalent = physical.copy(focalMode = "both")
            val first = renderer.render(source, meta.copy(focalLength35mm = 75), physical)
            val second = renderer.render(source, meta.copy(focalLength35mm = 75), withEquivalent)
            try {
                assertFalse("$id 焦距选项未生效", first.sameAs(second))
            } finally {
                first.recycle()
                second.recycle()
            }
        }
    }

    private fun assertPhotoIsOneToOne(output: Bitmap, template: String) {
        val pixels = IntArray(output.width * output.height)
        output.getPixels(pixels, 0, output.width, 0, 0, output.width, output.height)
        var originX = -1
        var originY = -1
        for (y in 0 until output.height - 114) {
            for (x in 0 until output.width - 194) {
                if (pixels[y * output.width + x] != topLeft) continue
                if (pixels[y * output.width + x + 194] != topRight) continue
                if (pixels[(y + 114) * output.width + x] != bottomLeft) continue
                if (pixels[(y + 114) * output.width + x + 194] != bottomRight) continue
                originX = x
                originY = y
                break
            }
            if (originX >= 0) break
        }
        assertTrue(
            "$template: photo marker block not found (${output.width}x${output.height}, " +
                "p=${Integer.toHexString(output.getPixel(output.width / 2, output.height / 2))})",
            originX >= 0 && originY >= 0
        )
        assertEquals("$template: photo interior changed", fill, output.getPixel(originX + 120, originY + 80))
    }
}
