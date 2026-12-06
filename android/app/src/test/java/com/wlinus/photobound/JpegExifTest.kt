package com.wlinus.photobound

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

class JpegExifTest {

    private fun segment(payload: ByteArray): ByteArray {
        val length = payload.size + 2
        return byteArrayOf(
            0xFF.toByte(), 0xE1.toByte(),
            ((length shr 8) and 0xFF).toByte(), (length and 0xFF).toByte()
        ) + payload
    }

    private fun fakeJpeg(exif: ByteArray?): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(byteArrayOf(0xFF.toByte(), 0xD8.toByte()))
        if (exif != null) out.write(exif)
        out.write(byteArrayOf(0xFF.toByte(), 0xDA.toByte(), 0x00, 0x02, 0x11, 0x22))
        out.write(byteArrayOf(0xFF.toByte(), 0xD9.toByte()))
        return out.toByteArray()
    }

    @Test
    fun extractsApp1ExifSegmentByteForByte() {
        val payload = "Exif\u0000\u0000".toByteArray(Charsets.ISO_8859_1) +
            byteArrayOf(0x01, 0x02, 0x03, 0x04, 0x05)
        val exif = segment(payload)
        val extracted = JpegExif.extractFromStream(ByteArrayInputStream(fakeJpeg(exif)))
        assertArrayEquals(exif, extracted)
    }

    @Test
    fun ignoresJpegWithoutExif() {
        assertEquals(null, JpegExif.extractFromStream(ByteArrayInputStream(fakeJpeg(null))))
    }

    @Test
    fun injectsExifRightAfterSoi() {
        val payload = "Exif\u0000\u0000".toByteArray(Charsets.ISO_8859_1) + byteArrayOf(9, 8, 7)
        val exif = segment(payload)
        val jpeg = fakeJpeg(null)
        val result = JpegExif.inject(jpeg, exif)
        assertTrue(result.size == jpeg.size + exif.size)
        assertEquals(0xFF, result[0].toInt() and 0xFF)
        assertEquals(0xD8, result[1].toInt() and 0xFF)
        assertArrayEquals(exif, result.copyOfRange(2, 2 + exif.size))
        assertArrayEquals(jpeg.copyOfRange(2, jpeg.size), result.copyOfRange(2 + exif.size, result.size))
    }

    @Test
    fun injectWithoutExifReturnsOriginalBytes() {
        val jpeg = fakeJpeg(null)
        assertArrayEquals(jpeg, JpegExif.inject(jpeg, null))
    }
}
