package com.wlinus.photobound

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Shader
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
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
import java.io.FileOutputStream

/**
 * Manual 1.0.3 sample generator:
 * gradlew testDebugUnitTest --tests "*ReleaseSamplesTest*" -Dphotobound.samples=true
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ReleaseSamplesTest {

    @Test
    fun renderPortraitOrientationSamples() {
        assumeTrue(System.getProperty("photobound.samples") == "true")
        val app = RuntimeEnvironment.getApplication()
        val outDir = File("E:/PhotoBound/android/dist/samples/1.0.3").apply { mkdirs() }

        val upright = Bitmap.createBitmap(720, 1080, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(upright)
        val sky = Paint().apply {
            shader = LinearGradient(
                0f, 0f, 0f, 1080f,
                intArrayOf(0xFF2F6F9F.toInt(), 0xFFE9B36C.toInt(), 0xFF4A3B2A.toInt()),
                floatArrayOf(0f, 0.62f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, 720f, 1080f, sky)
        val accent = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x33FFFFFF }
        canvas.drawCircle(360f, 430f, 210f, accent)
        val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 64f
            isFakeBoldText = true
        }
        canvas.drawText("PHOTO TOP", 120f, 130f, text)
        val small = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xCCFFFFFF.toInt()
            textSize = 34f
        }
        canvas.drawText("PhotoBound 1.0.3 · 竖图方向验证", 120f, 185f, small)

        // Orientation 6 means "rotate 90° clockwise to display", so the stored
        // pixels are the upright scene rotated 90° counter-clockwise.
        val matrix = Matrix().apply { postRotate(270f) }
        val stored = Bitmap.createBitmap(upright, 0, 0, 720, 1080, matrix, true)
        upright.recycle()

        val sourceFile = File(outDir, "source-portrait-orientation6.jpg")
        FileOutputStream(sourceFile).use {
            check(stored.compress(Bitmap.CompressFormat.JPEG, 96, it))
        }
        stored.recycle()

        val exif = ExifInterface(sourceFile.absolutePath)
        exif.setAttribute(ExifInterface.TAG_ORIENTATION, "6")
        exif.setAttribute(ExifInterface.TAG_MAKE, "NIKON CORPORATION")
        exif.setAttribute(ExifInterface.TAG_MODEL, "NIKON Z 6_2")
        exif.setAttribute(ExifInterface.TAG_LENS_MODEL, "NIKKOR Z 50mm f/1.8 S")
        exif.setAttribute(ExifInterface.TAG_FOCAL_LENGTH, "50/1")
        exif.setAttribute(ExifInterface.TAG_FOCAL_LENGTH_IN_35MM_FILM, "50")
        exif.setAttribute(ExifInterface.TAG_F_NUMBER, "1.8")
        exif.setAttribute(ExifInterface.TAG_EXPOSURE_TIME, "0.005")
        exif.setAttribute(ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY, "200")
        exif.setAttribute(ExifInterface.TAG_EXPOSURE_BIAS_VALUE, "-2/3")
        exif.setAttribute(ExifInterface.TAG_METERING_MODE, "5")
        exif.setAttribute(ExifInterface.TAG_WHITE_BALANCE, "0")
        exif.setAttribute(ExifInterface.TAG_FLASH, "16")
        exif.setAttribute(ExifInterface.TAG_EXPOSURE_PROGRAM, "3")
        exif.setAttribute(ExifInterface.TAG_COLOR_SPACE, "1")
        exif.setAttribute(ExifInterface.TAG_DATETIME_ORIGINAL, "2026:12:21 10:20:30")
        exif.setAttribute(ExifInterface.TAG_GPS_LATITUDE, "27/1,41/1,13/1")
        exif.setAttribute(ExifInterface.TAG_GPS_LATITUDE_REF, "N")
        exif.setAttribute(ExifInterface.TAG_GPS_LONGITUDE, "106/1,55/1,12/1")
        exif.setAttribute(ExifInterface.TAG_GPS_LONGITUDE_REF, "E")
        exif.setAttribute(ExifInterface.TAG_GPS_ALTITUDE, "880/1")
        exif.setAttribute(ExifInterface.TAG_GPS_ALTITUDE_REF, "0")
        exif.setAttribute(ExifInterface.TAG_SOFTWARE, "PhotoBound Android 1.0.3")
        exif.setAttribute(ExifInterface.TAG_ARTIST, "W_Linus BH8PHG")
        exif.setAttribute(ExifInterface.TAG_COPYRIGHT, "© 2026 W_Linus BH8PHG")
        exif.saveAttributes()

        val uri = Uri.fromFile(sourceFile)
        val meta = ExifReader.read(app, uri)
        val photo = ImageLoader.load(app, uri) ?: error("cannot decode $sourceFile")
        println("SAMPLE_SOURCE ${sourceFile.absolutePath} stored=1080x720 shown=${photo.width}x${photo.height}")
        val renderer = Renderer(app.assets)
        try {
            for (template in Templates.IDS) {
                val fields = AppConfig.defaultFields().apply {
                    for (key in AppConfig.FIELD_KEYS) put(key, true)
                }
                val cfg = AppConfig(
                    template = template,
                    font = "Barlow",
                    background = "#FFFFFF",
                    locationMode = "coords",
                    focalMode = "both",
                    showLogo = true,
                    logoStyle = "color",
                    fields = fields
                )
                var output: Bitmap? = null
                try {
                    output = renderer.render(photo, meta, cfg)
                    val jpeg = ByteArrayOutputStream().use { buffer ->
                        check(output.compress(Bitmap.CompressFormat.JPEG, 95, buffer))
                        buffer.toByteArray()
                    }
                    val segment = FileInputStream(sourceFile).use { JpegExif.extractFromStream(it) }
                    val bytes = JpegExif.inject(jpeg, JpegExif.withOrientation(segment, 1))
                    val target = File(outDir, "portrait-orientation6-$template.jpg")
                    target.writeBytes(bytes)
                    println("SAMPLE ${target.absolutePath} ${output.width}x${output.height} ${target.length()} bytes")
                } finally {
                    output?.recycle()
                }
            }
        } finally {
            photo.recycle()
        }
    }
}
