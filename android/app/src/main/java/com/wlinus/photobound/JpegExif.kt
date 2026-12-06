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
