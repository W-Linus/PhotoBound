package com.wlinus.photobound

import android.graphics.Bitmap
import android.net.Uri
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream

/**
 * Manual full-resolution sample generator. Run with:
 * gradlew testDebugUnitTest --tests "*SampleRenderTest*" -Dphotobound.samples=true
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SampleRenderTest {

    private data class Job(
        val source: String,
        val output: String,
        val config: AppConfig
    )

    @Test
    fun renderFullResolutionSamples() {
        assumeTrue(System.getProperty("photobound.samples") == "true")
        println("SAMPLE maxHeap=${Runtime.getRuntime().maxMemory() / 1024 / 1024}MB")
        val app = RuntimeEnvironment.getApplication()
        val renderer = Renderer(app.assets)
        val outDir = File("E:/PhotoBound/android/dist/samples").apply { mkdirs() }
        val fields = AppConfig.defaultFields().apply {
            for (key in AppConfig.FIELD_KEYS) put(key, true)
        }

        val jobs = listOf(
            Job(
                "PHG_0200.JPG", "classic-color-logo.jpg",
                AppConfig(
                    template = "classic", font = "Barlow", background = "#FFFFFF",
                    locationMode = "coords", showLogo = true, logoStyle = "color",
                    logoScale = 0.90f, fields = LinkedHashMap(fields)
                )
            ),
            Job(
                "PHG_0751.jpg", "dark-simple-wordmark.jpg",
                AppConfig(
                    template = "dark", font = "Montserrat", background = "#141414",
                    locationMode = "coords", showLogo = true, logoStyle = "simple",
                    logoScale = 0.95f, fields = LinkedHashMap(fields)
                )
            ),
            Job(
                "PHG_0621.JPG", "blur-background.jpg",
                AppConfig(
                    template = "blur", font = "Inter", background = "#FFFFFF",
                    locationMode = "coords", showLogo = true, logoStyle = "color",
                    logoScale = 0.90f, fields = LinkedHashMap(fields)
                )
            )
        )

        for (job in jobs) {
            val source = File("E:/PhotoBound", job.source)
            check(source.isFile) { "missing source: $source" }
            val uri = Uri.fromFile(source)
            val meta = ExifReader.read(app, uri)
            val photo = ImageLoader.load(app, uri)
                ?: error("could not decode $source")
            var output: Bitmap? = null
            try {
                output = renderer.render(photo, meta, job.config)
                val target = File(outDir, job.output)
                val jpeg = ByteArrayOutputStream()
                check(output.compress(Bitmap.CompressFormat.JPEG, 95, jpeg)) {
                    "JPEG compression failed for $target"
                }
                val exif = FileInputStream(source).use { JpegExif.extractFromStream(it) }
                val bytes = JpegExif.inject(jpeg.toByteArray(), exif)
                target.writeBytes(bytes)
                println(
                    "SAMPLE ${target.absolutePath} " +
                        "${output.width}x${output.height} ${target.length()} bytes " +
                        "source=${photo.width}x${photo.height}"
                )
            } finally {
                output?.recycle()
                photo.recycle()
                System.gc()
            }
        }
    }
}
