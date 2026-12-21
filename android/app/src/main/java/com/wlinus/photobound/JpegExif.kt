package com.wlinus.photobound

import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream

/**
 * Copies the source JPEG APP1/Exif segment byte-for-byte into the exported JPEG.
 * This keeps camera, lens, exposure, GPS, Artist and Copyright untouched.
 */
object JpegExif {

    private val EXIF_HEADER = byteArrayOf(
        'E'.code.toByte(),
        'x'.code.toByte(),
        'i'.code.toByte(),
        'f'.code.toByte(),
        0,
        0
    )

    fun extractFromStream(stream: InputStream): ByteArray? {
        val input = if (stream is BufferedInputStream) stream else BufferedInputStream(stream, 64 * 1024)
        try {
            if (readU16(input) != 0xFFD8) return null
            while (true) {
                var byte = input.read()
                while (byte != 0xFF) {
                    if (byte < 0) return null
                    byte = input.read()
                }
                var marker = input.read()
                while (marker == 0xFF) marker = input.read()
                if (marker < 0) return null
                if (marker == 0x00 || marker == 0x01 || marker in 0xD0..0xD7) continue
                if (marker == 0xD8 || marker == 0xD9 || marker == 0xDA) return null
                val length = readU16(input)
                if (length < 2) return null
                val payload = ByteArray(length - 2)
                if (!readFully(input, payload)) return null
                if (marker == 0xE1 && payload.size >= 6 && startsWithExif(payload)) {
                    val segment = ByteArray(payload.size + 4)
                    segment[0] = 0xFF.toByte()
                    segment[1] = 0xE1.toByte()
                    segment[2] = ((length shr 8) and 0xFF).toByte()
                    segment[3] = (length and 0xFF).toByte()
                    System.arraycopy(payload, 0, segment, 4, payload.size)
                    return segment
                }
            }
        } catch (_: Exception) {
            return null
        }
    }

    fun inject(jpeg: ByteArray, exifSegment: ByteArray?): ByteArray {
        if (exifSegment == null || exifSegment.isEmpty() || jpeg.size < 2 ||
            jpeg[0] != 0xFF.toByte() || jpeg[1] != 0xD8.toByte()
        ) {
            return jpeg
        }
        val out = ByteArrayOutputStream(jpeg.size + exifSegment.size)
        out.write(0xFF)
        out.write(0xD8)
        out.write(exifSegment)
        out.write(jpeg, 2, jpeg.size - 2)
        return out.toByteArray()
    }

    /**
     * Returns a copy of the APP1 segment with the IFD0 Orientation tag set to
     * [orientation]. The decoded pixels are already upright, so exporting the
     * original Orientation value would rotate the image a second time.
     */
    fun withOrientation(exifSegment: ByteArray?, orientation: Int = 1): ByteArray? {
        if (exifSegment == null) return null
        val copy = exifSegment.copyOf()
        val tiffStart = 10 // FF E1 + length + "Exif\0\0"
        if (copy.size < tiffStart + 8) return copy
        val little = copy[tiffStart] == 'I'.code.toByte() &&
            copy[tiffStart + 1] == 'I'.code.toByte()
        val big = copy[tiffStart] == 'M'.code.toByte() &&
            copy[tiffStart + 1] == 'M'.code.toByte()
        if (!little && !big) return copy
        if (readU16(copy, tiffStart + 2, little) != 42) return copy
        val ifd0 = readU32(copy, tiffStart + 4, little) ?: return copy
        val count = readU16(copy, tiffStart + ifd0.toInt(), little) ?: return copy
        if (count <= 0 || count > 512) return copy
        for (index in 0 until count) {
            val entry = tiffStart + ifd0.toInt() + 2 + index * 12
            if (entry + 12 > copy.size) return copy
            if (readU16(copy, entry, little) != 0x0112) continue
            val type = readU16(copy, entry + 2, little) ?: return copy
            when (type) {
                3 -> writeU16(copy, entry + 8, orientation, little)
                4 -> writeU32(copy, entry + 8, orientation.toLong(), little)
            }
            return copy
        }
        return copy
    }

    private fun readU16(bytes: ByteArray, offset: Int, little: Boolean): Int? {
        if (offset < 0 || offset + 2 > bytes.size) return null
        val a = bytes[offset].toInt() and 0xFF
        val b = bytes[offset + 1].toInt() and 0xFF
        return if (little) a or (b shl 8) else (a shl 8) or b
    }

    private fun readU32(bytes: ByteArray, offset: Int, little: Boolean): Long? {
        if (offset < 0 || offset + 4 > bytes.size) return null
        val b0 = bytes[offset].toLong() and 0xFF
        val b1 = bytes[offset + 1].toLong() and 0xFF
        val b2 = bytes[offset + 2].toLong() and 0xFF
        val b3 = bytes[offset + 3].toLong() and 0xFF
        return if (little) b0 or (b1 shl 8) or (b2 shl 16) or (b3 shl 24)
        else (b0 shl 24) or (b1 shl 16) or (b2 shl 8) or b3
    }

    private fun writeU16(bytes: ByteArray, offset: Int, value: Int, little: Boolean) {
        if (offset < 0 || offset + 2 > bytes.size) return
        if (little) {
            bytes[offset] = (value and 0xFF).toByte()
            bytes[offset + 1] = ((value shr 8) and 0xFF).toByte()
        } else {
            bytes[offset] = ((value shr 8) and 0xFF).toByte()
            bytes[offset + 1] = (value and 0xFF).toByte()
        }
    }

    private fun writeU32(bytes: ByteArray, offset: Int, value: Long, little: Boolean) {
        if (offset < 0 || offset + 4 > bytes.size) return
        for (index in 0 until 4) {
            val shift = if (little) index * 8 else (3 - index) * 8
            bytes[offset + index] = ((value shr shift) and 0xFF).toByte()
        }
    }

    private fun startsWithExif(payload: ByteArray): Boolean {
        for (index in EXIF_HEADER.indices) {
            if (payload[index] != EXIF_HEADER[index]) return false
        }
        return true
    }

    private fun readU16(input: InputStream): Int {
        val hi = input.read()
        val lo = input.read()
        if (hi < 0 || lo < 0) return -1
        return (hi shl 8) or lo
    }

    private fun readFully(input: InputStream, buffer: ByteArray): Boolean {
        var offset = 0
        while (offset < buffer.size) {
            val read = input.read(buffer, offset, buffer.size - offset)
            if (read < 0) return false
            offset += read
        }
        return true
    }
}
