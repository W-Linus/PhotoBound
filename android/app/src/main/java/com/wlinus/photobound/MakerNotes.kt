package com.wlinus.photobound

import java.util.Locale

/**
 * Vendor MakerNote shutter-count parsing shared with the Windows implementation.
 * See docs/EXIF-shutter-count.md. Values that fail range checks are treated as
 * unavailable; nothing is guessed from neighbouring bytes.
 */
object MakerNotes {

    data class ShutterCounts(
        val total: Int? = null,
        val mechanical: Int? = null,
        val totalLabel: String = "总快门数",
        val hasMakerNotes: Boolean = false
    )

    private const val TAG_EXIF_IFD = 0x8769
    private const val TAG_MAKER_NOTE = 0x927C
    private const val MAX_COUNT = 20_000_000L

    private data class Note(val bytes: ByteArray, val absolute: Int)

    private data class Main(
        val segment: ByteArray,
        val tiffStart: Int,
        val little: Boolean,
        val note: Note?
    )

    private data class Entry(
        val tag: Int,
        val type: Int,
        val count: Int,
        val entryAbs: Int
    )

    fun shutterCounts(exifSegment: ByteArray?, make: String, model: String): ShutterCounts {
        val main = parseMain(exifSegment) ?: return ShutterCounts()
        val note = main.note ?: return ShutterCounts()
        val brand = BrandDetector.detect(make, model)
        val counts = when (brand) {
            "nikon" -> nikon(note)
            "canon" -> canon(main, note, model)
            "sony" -> sony(main, note, model)
            "fujifilm" -> fuji(note)
            "pentax" -> pentax(note)
            else -> ShutterCounts()
        }
        return counts.copy(hasMakerNotes = true)
    }

    private fun parseMain(segment: ByteArray?): Main? {
        if (segment == null || segment.size < 18) return null
        val tiffStart = 10 // FF E1 + length + "Exif\0\0"
        if (segment.size < tiffStart + 8) return null
        val little = segment[tiffStart] == 'I'.code.toByte() &&
            segment[tiffStart + 1] == 'I'.code.toByte()
        val big = segment[tiffStart] == 'M'.code.toByte() &&
            segment[tiffStart + 1] == 'M'.code.toByte()
        if (!little && !big) return null
        if (u16(segment, tiffStart + 2, little) != 42) return null
        val ifd0 = u32(segment, tiffStart + 4, little)?.toInt() ?: return null
        if (ifd0 <= 0 || ifd0 >= segment.size) return null
        val exifPointer = findEntry(segment, tiffStart + ifd0, TAG_EXIF_IFD, little)
            ?: return null
        val exifIfd = u32(segment, exifPointer.entryAbs + 8, little)?.toInt() ?: return null
        if (exifIfd <= 0) return null
        val makerEntry = findEntry(segment, tiffStart + exifIfd, TAG_MAKER_NOTE, little)
            ?: return null
        if (makerEntry.count <= 0 || makerEntry.count > segment.size) return null
        val dataStart = if (makerEntry.count <= 4) {
            makerEntry.entryAbs + 8
        } else {
            val offset = u32(segment, makerEntry.entryAbs + 8, little)?.toInt() ?: return null
            tiffStart + offset
        }
        if (dataStart < 0 || dataStart + makerEntry.count > segment.size) return null
        val note = segment.copyOfRange(dataStart, dataStart + makerEntry.count)
        return Main(segment, tiffStart, little, Note(note, dataStart))
    }

    // ---------------------------------------------------------------- Nikon

    private fun nikon(note: Note): ShutterCounts {
        val bytes = note.bytes
        if (bytes.size < 18) return ShutterCounts()
        if (!startsWith(bytes, 0, "Nikon\u0000")) return ShutterCounts()
        val little = bytes[10] == 'I'.code.toByte() && bytes[11] == 'I'.code.toByte()
        val big = bytes[10] == 'M'.code.toByte() && bytes[11] == 'M'.code.toByte()
        if (!little && !big) return ShutterCounts()
        if (u16(bytes, 12, little) != 42) return ShutterCounts()
        val ifdOffset = u32(bytes, 14, little)?.toInt() ?: return ShutterCounts()
        val entries = parseIfd(bytes, 10 + ifdOffset, little) ?: return ShutterCounts()
        val total = entries.firstOrNull { it.tag == 0x00A7 }?.let { inlineU32(bytes, it, little) }
        val mechanical = entries.firstOrNull { it.tag == 0x0037 }?.let { inlineU32(bytes, it, little) }
        return ShutterCounts(
            total = validTotal(total),
            mechanical = validMechanical(mechanical)
        )
    }

    // ---------------------------------------------------------------- Canon

    private fun canon(main: Main, note: Note, model: String): ShutterCounts {
        val entries = parseIfd(note.bytes, 0, main.little) ?: return ShutterCounts()
        val cameraInfo = entries.firstOrNull { it.tag == 0x000D } ?: return ShutterCounts()
        val offset = u32(note.bytes, cameraInfo.entryAbs + 8, main.little)?.toInt()
            ?: return ShutterCounts()
        val dataStart = main.tiffStart + offset - note.absolute
        if (dataStart < 0 || dataStart >= note.bytes.size) return ShutterCounts()
        val candidates = canonOffsets(model)
        if (candidates.isEmpty()) return ShutterCounts()
        val value = candidates.firstNotNullOfOrNull { candidate ->
            if (candidate + 4 > cameraInfo.count) return@firstNotNullOfOrNull null
            val raw = u32(note.bytes, dataStart + candidate, main.little)
                ?: return@firstNotNullOfOrNull null
            validTotal(raw + canonBias(model))
        } ?: return ShutterCounts()
        return ShutterCounts(total = value)
    }

    private fun canonBias(model: String): Long {
        val upper = model.uppercase(Locale.ROOT)
        return if ("1D MARK III" in upper || "1DS MARK III" in upper) 1L else 0L
    }

    private fun canonOffsets(model: String): List<Int> {
        val m = model.uppercase(Locale.ROOT).replace(Regex("\\s+"), " ")
        if ("R5 MARK II" in m || "R6 MARK III" in m || "R50 V" in m ||
            Regex("\\bEOS R1\\b").containsMatchIn(m)
        ) {
            return emptyList()
        }
        return when {
            "G5 X MARK II" in m -> listOf(0x0293)
            "1D MARK III" in m || "1DS MARK III" in m -> listOf(0x0176)
            "R6 MARK II" in m || "EOS R8" in m || "EOS R50" in m -> listOf(0x0D29)
            "EOS RP" in m -> listOf(0x0960, 0x095C)
            "R100" in m -> listOf(0x0ACF)
            "EOS R7" in m || "EOS R10" in m -> listOf(0x0C93)
            "EOS R3" in m -> listOf(0x0FA9)
            "EOS R5" in m || "EOS R6" in m -> listOf(0x0AF1)
            else -> emptyList()
        }
    }

    // ----------------------------------------------------------------- Sony

    private fun sony(main: Main, note: Note, model: String): ShutterCounts {
        val bytes = note.bytes
        if (bytes.size < 16) return ShutterCounts()
        if (!startsWith(bytes, 0, "SONY")) return ShutterCounts()
        val entries = parseIfd(bytes, 12, main.little) ?: return ShutterCounts()
        val block = entries.firstOrNull { it.tag == 0x9050 } ?: return ShutterCounts()
        val offset = u32(bytes, block.entryAbs + 8, main.little)?.toInt()
            ?: return ShutterCounts()
        val start = main.tiffStart + offset - note.absolute
        if (start < 0 || start >= bytes.size) return ShutterCounts()
        val table = sonyTable(model) ?: return ShutterCounts()
        if (start + table.offset + 4 > bytes.size) return ShutterCounts()
        if (table.requireZeroPrefix) {
            if (start + 5 > bytes.size) return ShutterCounts()
            for (index in 0 until 5) {
                if (bytes[start + index].toInt() != 0) return ShutterCounts()
            }
        }
        val raw = u32(bytes, start + table.offset, main.little) ?: return ShutterCounts()
        val masked = raw and 0x00FFFFFFL
        return if (table.mechanical) {
            ShutterCounts(mechanical = validMechanical(masked))
        } else {
            ShutterCounts(total = validTotal(masked))
        }
    }

    private data class SonyTable(val offset: Int, val mechanical: Boolean, val requireZeroPrefix: Boolean)

    private fun sonyTable(model: String): SonyTable? {
        val normalized = model.uppercase(Locale.ROOT)
            .replace(" ", "")
            .removePrefix("ILCE-")
            .removePrefix("ILCA-")
            .removePrefix("ILME-")
        if (model.uppercase(Locale.ROOT).startsWith("NEX") ||
            model.uppercase(Locale.ROOT).startsWith("SLT")
        ) {
            return SonyTable(0x32, false, false)
        }
        return when (normalized) {
            "6700", "7CM2", "7CR", "FX2", "ZV-E1", "ZV-E10M2" ->
                SonyTable(0x0A, true, false)
            "1M2", "7RM6" -> SonyTable(0x0A, true, true)
            "1", "7M4", "7RM5", "7SM3", "FX3" -> SonyTable(0x3A, false, false)
            "6100", "6300", "6400", "6500", "6600", "7C", "7M3", "7RM2", "7RM3",
            "7RM4", "7SM2", "9", "9M2", "99M2", "ZV-E10" ->
                SonyTable(0x3A, false, false)
            "3000", "3500", "5000", "5100", "6000", "7", "7M2", "7R", "7S", "QX1",
            "68", "77M2" -> SonyTable(0x32, false, false)
            else -> null
        }
    }

    // ------------------------------------------------------------- Fujifilm

    private fun fuji(note: Note): ShutterCounts {
        val bytes = note.bytes
        if (bytes.size < 12 || !startsWith(bytes, 0, "FUJIFILM")) return ShutterCounts()
        val ifd = u32(bytes, 8, true)?.toInt() ?: return ShutterCounts()
        if (ifd <= 0 || ifd >= bytes.size) return ShutterCounts()
        val entries = parseIfd(bytes, ifd, true) ?: return ShutterCounts()
        val entry = entries.firstOrNull { it.tag == 0x1438 } ?: return ShutterCounts()
        if (entry.count != 1) return ShutterCounts()
        val raw = u16(bytes, entry.entryAbs + 8, true) ?: return ShutterCounts()
        val total = validTotal((raw and 0x7FFF).toLong()) ?: return ShutterCounts()
        return ShutterCounts(total = total, totalLabel = "拍摄张数（ImageCount）")
    }

    // ---------------------------------------------------------------- Pentax

    private fun pentax(note: Note): ShutterCounts {
        val bytes = note.bytes
        if (bytes.size < 12) return ShutterCounts()
        val ifdStart: Int
        val little: Boolean
        when {
            startsWith(bytes, 0, "AOC\u0000") -> {
                little = endian(bytes, 4)
                ifdStart = 6
            }
            startsWith(bytes, 0, "PENTAX") -> {
                little = endian(bytes, 8)
                ifdStart = 10
            }
            else -> return ShutterCounts()
        }
        val entries = parseIfd(bytes, ifdStart, little) ?: return ShutterCounts()
        val dateEntry = entries.firstOrNull { it.tag == 0x0006 } ?: return ShutterCounts()
        val timeEntry = entries.firstOrNull { it.tag == 0x0007 } ?: return ShutterCounts()
        val encEntry = entries.firstOrNull { it.tag == 0x005D } ?: return ShutterCounts()
        if (encEntry.count < 4) return ShutterCounts()
        val date = bigU32(bytes, dateEntry.entryAbs + 8) ?: return ShutterCounts()
        val time = bigU24(bytes, timeEntry.entryAbs + 8) ?: return ShutterCounts()
        val encrypted = bigU32(bytes, encEntry.entryAbs + 8) ?: return ShutterCounts()
        val decrypted = (encrypted xor date xor ((0xFFFFFFFFL - time) and 0xFFFFFFFFL)) and 0xFFFFFFFFL
        val mechanical = validMechanical(decrypted) ?: return ShutterCounts()
        return ShutterCounts(mechanical = mechanical)
    }

    private fun endian(bytes: ByteArray, offset: Int): Boolean {
        if (offset + 2 > bytes.size) return true
        return bytes[offset] == 'I'.code.toByte() && bytes[offset + 1] == 'I'.code.toByte()
    }

    // --------------------------------------------------------------- shared

    private fun validTotal(value: Long?): Int? {
        if (value == null) return null
        if (value <= 0 || value > MAX_COUNT) return null
        if (value == 0xFFFFL || value == 0xFFFFFFFFL) return null
        return value.toInt()
    }

    private fun validMechanical(value: Long?): Int? {
        if (value == null) return null
        if (value < 0 || value > MAX_COUNT) return null
        if (value == 0xFFFFL || value == 0xFFFFFFFFL) return null
        return value.toInt()
    }

    private fun parseIfd(bytes: ByteArray, start: Int, little: Boolean): List<Entry>? {
        val count = u16(bytes, start, little) ?: return null
        if (count <= 0 || count > 512) return null
        val result = ArrayList<Entry>(count)
        for (index in 0 until count) {
            val entry = start + 2 + index * 12
            if (entry + 12 > bytes.size) return null
            result.add(
                Entry(
                    u16(bytes, entry, little) ?: return null,
                    u16(bytes, entry + 2, little) ?: return null,
                    u32(bytes, entry + 4, little)?.toInt() ?: return null,
                    entry
                )
            )
        }
        return result
    }

    private fun findEntry(bytes: ByteArray, ifdStart: Int, tag: Int, little: Boolean): Entry? =
        parseIfd(bytes, ifdStart, little)?.firstOrNull { it.tag == tag }

    private fun inlineU32(bytes: ByteArray, entry: Entry, little: Boolean): Long? {
        if (entry.count != 1) return null
        return when (entry.type) {
            3 -> u16(bytes, entry.entryAbs + 8, little)?.toLong()
            4 -> u32(bytes, entry.entryAbs + 8, little)
            else -> null
        }
    }

    private fun bigU32(bytes: ByteArray, offset: Int): Long? {
        if (offset < 0 || offset + 4 > bytes.size) return null
        var value = 0L
        for (index in 0 until 4) {
            value = (value shl 8) or (bytes[offset + index].toLong() and 0xFF)
        }
        return value
    }

    private fun bigU24(bytes: ByteArray, offset: Int): Long? {
        if (offset < 0 || offset + 3 > bytes.size) return null
        var value = 0L
        for (index in 0 until 3) {
            value = (value shl 8) or (bytes[offset + index].toLong() and 0xFF)
        }
        return value shl 8
    }

    private fun startsWith(bytes: ByteArray, offset: Int, text: String): Boolean {
        if (offset < 0 || offset + text.length > bytes.size) return false
        for (index in text.indices) {
            if (bytes[offset + index] != text[index].code.toByte()) return false
        }
        return true
    }

    private fun u16(bytes: ByteArray, offset: Int, little: Boolean): Int? {
        if (offset < 0 || offset + 2 > bytes.size) return null
        val a = bytes[offset].toInt() and 0xFF
        val b = bytes[offset + 1].toInt() and 0xFF
        return if (little) a or (b shl 8) else (a shl 8) or b
    }

    private fun u32(bytes: ByteArray, offset: Int, little: Boolean): Long? {
        if (offset < 0 || offset + 4 > bytes.size) return null
        val b0 = bytes[offset].toLong() and 0xFF
        val b1 = bytes[offset + 1].toLong() and 0xFF
        val b2 = bytes[offset + 2].toLong() and 0xFF
        val b3 = bytes[offset + 3].toLong() and 0xFF
        return if (little) b0 or (b1 shl 8) or (b2 shl 16) or (b3 shl 24)
        else (b0 shl 24) or (b1 shl 16) or (b2 shl 8) or b3
    }
}
