package com.wlinus.photobound

import android.graphics.Bitmap
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Guards against clipped camera / focal information. A long camera name plus
 * the 35mm-equivalent label is rendered in all six templates at several canvas
 * widths; every exposure line must be drawn in full, never with an ellipsis.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class RendererTextFitTest {

    private lateinit var renderer: Renderer

    private val meta = PhotoMeta(
        width = 640,
        height = 480,
        make = "Canon",
        model = "Canon EOS R5 Mark II Mirrorless Digital Camera",
        lens = "RF24-105mm F4 L IS USM",
        fNumber = 4.0,
        exposureTime = 1.0 / 125.0,
        iso = 400,
        focalLength = 50.0,
        focalLength35mm = 75,
        datetime = "2026-01-02 03:04"
    )

    @Test
    fun completeFocalInformationAcrossTemplatesAndWidths() {
        renderer = Renderer(RuntimeEnvironment.getApplication().assets)
        val fields = AppConfig.defaultFields().apply {
            for (key in AppConfig.FIELD_KEYS) put(key, true)
        }
        for (width in listOf(320, 640, 1600)) {
            val height = (width * 3) / 4
            val source = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            source.eraseColor(0xFF405060.toInt())
            try {
                for (template in Templates.IDS) {
                    for (mode in listOf("both", "equivalent")) {
                        val cfg = AppConfig(
                            template = template,
                            showLogo = true,
                            fields = LinkedHashMap(fields),
                            focalMode = mode
                        )
                        val expected = MetaFormat.formatExposure(meta, mode)
                        renderer.recordLayoutForTest = true
                        val output = renderer.render(source, meta, cfg)
                        try {
                            val drawn = renderer.drawnTextsForTest.toList()
                            assertFalse(
                                "$template/${width}px/$mode 仍出现省略号",
                                drawn.any { it.contains("…") }
                            )
                            assertTrue(
                                "$template/${width}px/$mode 曝光信息未完整绘制：$drawn",
                                drawn.contains(expected)
                            )
                            assertTrue(
                                "$template/${width}px/$mode 字号缩放异常",
                                renderer.minTextScaleForTest > 0f &&
                                    renderer.minTextScaleForTest <= 1f
                            )
                            assertTrue(
                                "$template/${width}px/$mode 画布尺寸异常",
                                output.width >= width && output.height >= height
                            )
                        } finally {
                            output.recycle()
                        }
                    }
                }
            } finally {
                source.recycle()
            }
        }
        renderer.recordLayoutForTest = false
    }
}
