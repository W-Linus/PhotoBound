package com.wlinus.photobound

import android.graphics.Bitmap
import org.junit.Assert.assertEquals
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

    private val renderer by lazy { Renderer(RuntimeEnvironment.getApplication().assets) }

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
    fun extraExifLineSitsDirectlyBelowExposureLine() {
        val enriched = meta.copy(
            exposureBias = -2.0 / 3.0,
            meteringMode = 5,
            whiteBalance = 0,
            flash = 16,
            exposureProgram = 3,
            colorSpace = 1,
            gpsAltitude = 880.0
        )
        val expectedExtra = MetaFormat.EXTRA_KEYS.mapNotNull {
            MetaFormat.extraValue(it, enriched).takeIf { value -> value.isNotEmpty() }
        }.joinToString("  ·  ")
        val expectedExposure = MetaFormat.formatExposure(enriched, "both")
        val fields = AppConfig.defaultFields().apply {
            for (key in AppConfig.FIELD_KEYS) put(key, true)
        }
        for (template in listOf("classic", "dark", "top_bottom", "magazine")) {
            val source = Bitmap.createBitmap(800, 600, Bitmap.Config.ARGB_8888)
            source.eraseColor(0xFF505860.toInt())
            try {
                val cfg = AppConfig(
                    template = template, showLogo = true,
                    fields = LinkedHashMap<String, Boolean>(fields), focalMode = "both"
                )
                renderer.recordLayoutForTest = true
                val output = renderer.render(source, enriched, cfg)
                try {
                    val drawn = renderer.drawnTextsForTest.toList()
                    val exposureIndex = drawn.indexOf(expectedExposure)
                    val extraIndex = drawn.indexOf(expectedExtra)
                    assertTrue("$template 未绘制曝光行：$drawn", exposureIndex >= 0)
                    assertTrue("$template 未绘制附加参数行：$drawn", extraIndex >= 0)
                    assertEquals(
                        "$template 附加参数应紧随曝光行",
                        exposureIndex + 1, extraIndex
                    )
                } finally {
                    output.recycle()
                }
            } finally {
                source.recycle()
            }
        }
        renderer.recordLayoutForTest = false
    }

    @Test
    fun blurFooterIsCompactWithoutTruncation() {
        val source = Bitmap.createBitmap(720, 1080, Bitmap.Config.ARGB_8888)
        source.eraseColor(0xFF405060.toInt())
        try {
            val defaults = AppConfig.defaultFields().apply {
                for (key in AppConfig.FIELD_KEYS) put(key, true)
            }
            val plain = AppConfig(template = "blur", showLogo = true, fields = defaults)
            val plainOutput = renderer.render(source, meta, plain)
            try {
                val margin = (plainOutput.width - source.width) / 2
                val footer = plainOutput.height - margin - source.height
                assertTrue("模糊背景默认信息区仍偏高：$footer", footer <= 50)
            } finally {
                plainOutput.recycle()
            }

            val enriched = meta.copy(
                exposureBias = -2.0 / 3.0,
                meteringMode = 5,
                whiteBalance = 0,
                flash = 16,
                exposureProgram = 3,
                colorSpace = 1,
                gpsAltitude = 880.0
            )
            val withExtras = AppConfig(template = "blur", showLogo = true, fields = defaults)
            renderer.recordLayoutForTest = true
            val extraOutput = renderer.render(source, enriched, withExtras)
            try {
                val margin = (extraOutput.width - source.width) / 2
                val footer = extraOutput.height - margin - source.height
                assertTrue("模糊背景附加参数后信息区过高：$footer", footer <= 62)
                val drawn = renderer.drawnTextsForTest.toList()
                assertTrue("模糊背景曝光行未完整绘制", drawn.contains(MetaFormat.formatExposure(enriched)))
            } finally {
                extraOutput.recycle()
            }
            renderer.recordLayoutForTest = false
        } finally {
            source.recycle()
        }
    }

    @Test
    fun extremeContentFitsAllTemplatesAndWidths() {
        val extreme = PhotoMeta(
            width = 1600,
            height = 1200,
            make = "NIKON CORPORATION",
            model = "NIKON Z 9 EXTREME MIRRORLESS CAMERA BODY WITH VERTICAL GRIP",
            lens = "NIKKOR Z 100-400mm f/4.5-5.6 VR S TELECONVERTER Z 2.0x",
            fNumber = 5.6,
            exposureTime = 1.0 / 800.0,
            iso = 6400,
            focalLength = 400.0,
            focalLength35mm = 800,
            datetime = "2026-12-21 17:30:45",
            gpsLat = 27.68694,
            gpsLon = 106.92,
            location = "中国 贵州省 遵义市 红花岗区 大兴路 中山路街道 附近 某小区 3 栋 2 单元",
            copyright = "© 2026 W_Linus BH8PHG",
            exposureBias = -2.0 / 3.0,
            meteringMode = 5,
            whiteBalance = 1,
            flash = 16,
            exposureProgram = 3,
            colorSpace = 1,
            gpsAltitude = 8848.86
        )
        val fields = AppConfig.defaultFields().apply {
            for (key in AppConfig.FIELD_KEYS) put(key, true)
        }
        val expectedExposure = MetaFormat.formatExposure(extreme, "both")
        val expectedExtra = MetaFormat.EXTRA_KEYS.mapNotNull {
            MetaFormat.extraValue(it, extreme).takeIf { value -> value.isNotEmpty() }
        }.joinToString("  ·  ")
        for (width in listOf(320, 720, 1600)) {
            val source = Bitmap.createBitmap(width, (width * 1.2).toInt(), Bitmap.Config.ARGB_8888)
            source.eraseColor(0xFF405060.toInt())
            try {
                for (template in Templates.IDS) {
                    val cfg = AppConfig(
                        template = template, showLogo = true,
                        fields = LinkedHashMap<String, Boolean>(fields), focalMode = "both"
                    )
                    renderer.recordLayoutForTest = true
                    val output = renderer.render(source, extreme, cfg)
                    try {
                        val drawn = renderer.drawnTextsForTest.toList()
                        val joined = drawn.joinToString(" ")
                        assertFalse("$template/${width}px 出现省略号", joined.contains("…"))
                        assertTrue(
                            "$template/${width}px 曝光行不完整",
                            joined.contains(expectedExposure)
                        )
                        assertTrue(
                            "$template/${width}px 附加参数行不完整",
                            joined.contains(expectedExtra)
                        )
                        assertTrue(
                            "$template/${width}px 镜头信息不完整",
                            joined.contains(extreme.lensDisplay)
                        )
                        assertTrue(
                            "$template/${width}px 机型信息不完整",
                            joined.contains(extreme.model)
                        )
                        assertTrue("$template/${width}px 照片被压缩", output.width >= width)
                        assertTrue(
                            "$template/${width}px 输出高度异常",
                            output.height >= (width * 1.2).toInt()
                        )
                        if (template !in listOf("thin", "blur")) {
                            val exposureIndex = drawn.indexOf(expectedExposure)
                            val extraIndex = drawn.indexOf(expectedExtra)
                            assertTrue(
                                "$template/${width}px 附加行未紧跟曝光行",
                                extraIndex == exposureIndex + 1
                            )
                        }
                    } finally {
                        output.recycle()
                    }
                }
            } finally {
                source.recycle()
            }
        }
        renderer.recordLayoutForTest = false
    }

    @Test
    fun completeFocalInformationAcrossTemplatesAndWidths() {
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
