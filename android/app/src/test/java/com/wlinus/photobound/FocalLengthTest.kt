package com.wlinus.photobound

import android.graphics.Bitmap
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FocalLengthTest {

    private fun writeJpeg(name: String): File {
        val app = RuntimeEnvironment.getApplication()
        val file = File(app.cacheDir, name)
        val bitmap = Bitmap.createBitmap(600, 400, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(0xFF335577.toInt())
        try {
            FileOutputStream(file).use {
                check(bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it))
            }
        } finally {
            bitmap.recycle()
        }
        return file
    }

    @Test
    fun usesExifFocalLengthIn35mmFilmTagFirst() {
        val file = writeJpeg("focal-tag.jpg")
        val exif = ExifInterface(file.absolutePath)
        exif.setAttribute(ExifInterface.TAG_FOCAL_LENGTH, "50/1")
        exif.setAttribute(ExifInterface.TAG_FOCAL_LENGTH_IN_35MM_FILM, "75")
        exif.saveAttributes()

        val meta = ExifReader.read(RuntimeEnvironment.getApplication(), Uri.fromFile(file))
        assertEquals(50.0, meta.focalLength ?: 0.0, 0.001)
        assertEquals(75, meta.focalLength35mm)
        assertEquals("50mm  (75mm eq.)", MetaFormat.formatFocal(meta, "both"))
    }

    @Test
    fun derivesEquivalentFromFocalPlaneWhenTagMissing() {
        val file = writeJpeg("focal-plane.jpg")
        val exif = ExifInterface(file.absolutePath)
        exif.setAttribute(ExifInterface.TAG_FOCAL_LENGTH, "50/1")
        // 600 x 400 px at 500/3 px per cm -> 36 x 24 mm sensor, crop factor 1.0.
        exif.setAttribute(ExifInterface.TAG_FOCAL_PLANE_X_RESOLUTION, "500/3")
        exif.setAttribute(ExifInterface.TAG_FOCAL_PLANE_Y_RESOLUTION, "500/3")
        exif.setAttribute(ExifInterface.TAG_FOCAL_PLANE_RESOLUTION_UNIT, "3")
        exif.saveAttributes()

        val meta = ExifReader.read(RuntimeEnvironment.getApplication(), Uri.fromFile(file))
        assertEquals(50, meta.focalLength35mm)
        assertEquals("50mm  (50mm eq.)", MetaFormat.formatFocal(meta, "both"))
        assertEquals("50mm eq.", MetaFormat.formatFocal(meta, "equivalent"))
    }

    @Test
    fun noEquivalentSourcesKeepsPhysicalFocalOnly() {
        val file = writeJpeg("focal-physical.jpg")
        val exif = ExifInterface(file.absolutePath)
        exif.setAttribute(ExifInterface.TAG_FOCAL_LENGTH, "35/1")
        exif.saveAttributes()

        val meta = ExifReader.read(RuntimeEnvironment.getApplication(), Uri.fromFile(file))
        assertNull(meta.focalLength35mm)
        assertEquals("35mm", MetaFormat.formatFocal(meta, "physical"))
        assertEquals("35mm", MetaFormat.formatFocal(meta, "both"))
        assertEquals("35mm", MetaFormat.formatFocal(meta, "equivalent"))
    }

    @Test
    fun focalDisplayPreferencePersists() {
        val app = RuntimeEnvironment.getApplication()
        AppConfig(focalMode = "equivalent").save(app)
        assertEquals("equivalent", AppConfig.load(app).focalMode)
    }
}
