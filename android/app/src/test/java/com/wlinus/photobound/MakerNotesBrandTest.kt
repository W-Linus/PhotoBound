package com.wlinus.photobound

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream

/**
 * Constructed MakerNote fixtures mirror docs/EXIF-shutter-count.md so every
 * supported brand path and the unsupported-brand fallback are exercised.
 */
class MakerNotesBrandTest {

    @Test
    fun nikonReportsTotalAndMechanical() {
        val counts = MakerNotes.shutterCounts(
            segment(nikonNote(total = 12345, mechanical = 0)),
            "NIKON CORPORATION", "NIKON Z 9"
        )
        assertTrue(counts.hasMakerNotes)
        assertEquals(12345, counts.total)
        assertEquals(0, counts.mechanical)

        val totalOnly = MakerNotes.shutterCounts(
            segment(nikonNote(total = 888, mechanical = null)),
            "NIKON CORPORATION", "NIKON D850"
        )
        assertEquals(888, totalOnly.total)
        assertNull(totalOnly.mechanical)
    }

    @Test
    fun nikonRangeChecksRejectInvalidValues() {
        for (invalid in listOf(0xFFFF, -1)) {
            val counts = MakerNotes.shutterCounts(
                segment(nikonNote(total = invalid, mechanical = invalid)),
                "NIKON", "NIKON Z 6"
            )
            assertNull(counts.total)
            assertNull(counts.mechanical)
        }
        val tooLarge = 20_000_001
        val counts = MakerNotes.shutterCounts(
            segment(nikonNote(total = tooLarge, mechanical = tooLarge)),
            "NIKON", "NIKON Z 6"
        )
        assertNull(counts.total)
        assertNull(counts.mechanical)
    }

    @Test
    fun canonUsesModelSpecificCameraInfoOffsets() {
        val r5 = MakerNotes.shutterCounts(
            segment(canonNote(0x0AF1, 4321)), "Canon", "Canon EOS R5"
        )
        assertEquals(4321, r5.total)

        val r6m2 = MakerNotes.shutterCounts(
            segment(canonNote(0x0D29, 7654)), "Canon", "Canon EOS R6 Mark II"
        )
        assertEquals(7654, r6m2.total)

        val rp = MakerNotes.shutterCounts(
            segment(canonNote(0x095C, 321)), "Canon", "Canon EOS RP"
        )
        assertEquals(321, rp.total)

        val r7 = MakerNotes.shutterCounts(
            segment(canonNote(0x0C93, 1000)), "Canon", "Canon EOS R7"
        )
        assertEquals(1000, r7.total)

        val r100 = MakerNotes.shutterCounts(
            segment(canonNote(0x0ACF, 2000)), "Canon", "Canon EOS R100"
        )
        assertEquals(2000, r100.total)

        val r3 = MakerNotes.shutterCounts(
            segment(canonNote(0x0FA9, 3000)), "Canon", "Canon EOS R3"
        )
        assertEquals(3000, r3.total)

        val g5 = MakerNotes.shutterCounts(
            segment(canonNote(0x0293, 4000)), "Canon", "Canon PowerShot G5 X Mark II"
        )
        assertEquals(4000, g5.total)

        val oneD = MakerNotes.shutterCounts(
            segment(canonNote(0x0176, 100)), "Canon", "Canon EOS-1D Mark III"
        )
        assertEquals(101, oneD.total)
    }

    @Test
    fun canonModelsWithoutFieldAreUnsupported() {
        val counts = MakerNotes.shutterCounts(
            segment(canonNote(0x0AF1, 9999)), "Canon", "Canon EOS R5 Mark II"
        )
        assertTrue(counts.hasMakerNotes)
        assertNull(counts.total)
        assertNull(counts.mechanical)
    }

    @Test
    fun sonySelectsSubTableByModel() {
        val a = MakerNotes.shutterCounts(
            segment(sonyNote(0x32, 6000)), "SONY", "ILCE-6000"
        )
        assertEquals(6000, a.total)

        val b = MakerNotes.shutterCounts(
            segment(sonyNote(0x3A, 7000)), "SONY", "ILCE-7M3"
        )
        assertEquals(7000, b.total)

        val c = MakerNotes.shutterCounts(
            segment(sonyNote(0x3A, 8000)), "SONY", "ILCE-1"
        )
        assertEquals(8000, c.total)

        val d = MakerNotes.shutterCounts(
            segment(sonyNote(0x0A, 9000)), "SONY", "ILCE-6700"
        )
        assertNull(d.total)
        assertEquals(9000, d.mechanical)
    }

    @Test
    fun sonyRequiresZeroPrefixForNewestMechanicalTable() {
        val blocked = MakerNotes.shutterCounts(
            segment(sonyNote(0x0A, 1234, ByteArray(5) { 1 })), "SONY", "ILCE-1M2"
        )
        assertNull(blocked.mechanical)

        val valid = MakerNotes.shutterCounts(
            segment(sonyNote(0x0A, 1234, ByteArray(5))), "SONY", "ILCE-1M2"
        )
        assertEquals(1234, valid.mechanical)
    }

    @Test
    fun fujifilmMasksImageCount() {
        val counts = MakerNotes.shutterCounts(
            segment(fujiNote(0x8123)), "FUJIFILM", "X-T5"
        )
        assertEquals(0x123, counts.total)
        assertEquals("拍摄张数（ImageCount）", counts.totalLabel)
    }

    @Test
    fun pentaxDecryptsShutterCount() {
        val counts = MakerNotes.shutterCounts(
            segment(pentaxNote(5555)), "PENTAX", "PENTAX K-3"
        )
        assertNull(counts.total)
        assertEquals(5555, counts.mechanical)
    }

    @Test
    fun unsupportedBrandsReportMakerNotesWithoutCounts() {
        for ((make, model) in listOf(
            "Panasonic" to "DC-GH5",
            "LUMIX" to "DC-S5M2",
            "OLYMPUS" to "E-M1 Mark III",
            "OM Digital Solutions" to "OM-1",
            "RICOH" to "GR III",
            "LEICA" to "M11",
            "HASSELBLAD" to "X2D 100C"
        )) {
            val counts = MakerNotes.shutterCounts(
                segment("$make\u0000note".toByteArray(Charsets.ISO_8859_1)), make, model
            )
            assertTrue("$make 应有 MakerNotes", counts.hasMakerNotes)
            assertNull("$make 不应给出总快门数", counts.total)
            assertNull("$make 不应给出机械快门数", counts.mechanical)
        }
    }

    @Test
    fun missingMakerNotesIsReportedSeparately() {
        val counts = MakerNotes.shutterCounts(null, "Canon", "EOS R5")
        assertFalse(counts.hasMakerNotes)
        assertNull(counts.total)
        assertNull(counts.mechanical)
    }

    @Test
    fun meteringNamesFollowBrandTable() {
        assertEquals("矩阵测光", MetaFormat.meteringText(5, "nikon"))
        assertEquals("评价测光", MetaFormat.meteringText(5, "canon"))
        assertEquals("多重测光", MetaFormat.meteringText(5, "sony"))
        assertEquals("多重测光", MetaFormat.meteringText(5, "fujifilm"))
        assertEquals("多区测光", MetaFormat.meteringText(5, "panasonic"))
        assertEquals("多区测光", MetaFormat.meteringText(5, "lumix"))
        assertEquals("数码 ESP 测光", MetaFormat.meteringText(5, "olympus"))
        assertEquals("数码 ESP 测光", MetaFormat.meteringText(5, "om"))
        assertEquals("多区测光", MetaFormat.meteringText(5, "pentax"))
        assertEquals("多区测光", MetaFormat.meteringText(5, "ricoh"))
        assertEquals("多区测光", MetaFormat.meteringText(5, "leica"))
        assertEquals("评价测光", MetaFormat.meteringText(5, "hasselblad"))
        assertEquals("图案 / 评价", MetaFormat.meteringText(5, ""))
        assertEquals("整个屏幕平均测光", MetaFormat.meteringText(1, "sony"))
        assertEquals("中央重点平均测光", MetaFormat.meteringText(2, "canon"))
        assertEquals("多区测光", MetaFormat.meteringText(4, "canon"))
        assertEquals("其他", MetaFormat.meteringText(255, "nikon"))
        assertEquals("", MetaFormat.meteringText(7, "nikon"))
    }

    // ------------------------------------------------------------- fixtures

    private fun segment(note: ByteArray): ByteArray {
        val tiff = ByteArrayOutputStream()
        tiff.write("II".toByteArray(Charsets.ISO_8859_1))
        tiff.write(le16(42))
        tiff.write(le32(8))
        // IFD0 with Exif IFD pointer at offset 26.
        tiff.write(le16(1))
        tiff.write(le16(0x8769))
        tiff.write(le16(4))
        tiff.write(le32(1))
        tiff.write(le32(26))
        tiff.write(le32(0))
        // Exif IFD with MakerNote at offset 44.
        tiff.write(le16(1))
        tiff.write(le16(0x927C))
        tiff.write(le16(7))
        tiff.write(le32(note.size))
        tiff.write(le32(44))
        tiff.write(le32(0))
        tiff.write(note)
        return wrap(tiff.toByteArray())
    }

    private fun wrap(tiff: ByteArray): ByteArray {
        val payload = "Exif\u0000\u0000".toByteArray(Charsets.ISO_8859_1) + tiff
        val length = payload.size + 2
        val segment = ByteArray(payload.size + 4)
        segment[0] = 0xFF.toByte()
        segment[1] = 0xE1.toByte()
        segment[2] = ((length shr 8) and 0xFF).toByte()
        segment[3] = (length and 0xFF).toByte()
        System.arraycopy(payload, 0, segment, 4, payload.size)
        return segment
    }

    private fun nikonNote(total: Int?, mechanical: Int?): ByteArray {
        val entries = listOfNotNull(
            total?.let { 0x00A7 to it },
            mechanical?.let { 0x0037 to it }
        )
        val out = ByteArrayOutputStream()
        out.write("Nikon\u0000".toByteArray(Charsets.ISO_8859_1))
        out.write(byteArrayOf(0x02, 0x10, 0, 0))
        out.write("II".toByteArray(Charsets.ISO_8859_1))
        out.write(le16(42))
        out.write(le32(8))
        out.write(le16(entries.size))
        for ((tag, value) in entries) {
            out.write(le16(tag))
            out.write(le16(4))
            out.write(le32(1))
            out.write(le32(value))
        }
        out.write(le32(0))
        return out.toByteArray()
    }

    private fun canonNote(valueOffset: Int, value: Int): ByteArray {
        val block = ByteArray(valueOffset + 4)
        putLe32(block, valueOffset, value)
        val out = ByteArrayOutputStream()
        out.write(le16(1))
        out.write(le16(0x000D))
        out.write(le16(7))
        out.write(le32(block.size))
        out.write(le32(44 + 18))
        out.write(le32(0))
        out.write(block)
        return out.toByteArray()
    }

    private fun sonyNote(offset: Int, value: Int, prefix: ByteArray = ByteArray(5)): ByteArray {
        val block = ByteArray(maxOf(offset + 4, 5))
        System.arraycopy(prefix, 0, block, 0, minOf(prefix.size, 5))
        putLe32(block, offset, value and 0x00FFFFFF)
        val out = ByteArrayOutputStream()
        out.write("SONY DSC ".toByteArray(Charsets.ISO_8859_1))
        out.write(byteArrayOf(0, 0, 0))
        out.write(le16(1))
        out.write(le16(0x9050))
        out.write(le16(7))
        out.write(le32(block.size))
        out.write(le32(44 + 12 + 18))
        out.write(le32(0))
        out.write(block)
        return out.toByteArray()
    }

    private fun fujiNote(raw: Int): ByteArray {
        val out = ByteArrayOutputStream()
        out.write("FUJIFILM".toByteArray(Charsets.ISO_8859_1))
        out.write(le32(12))
        out.write(le16(1))
        out.write(le16(0x1438))
        out.write(le16(3))
        out.write(le32(1))
        out.write(le16(raw))
        out.write(le16(0))
        out.write(le32(0))
        return out.toByteArray()
    }

    private fun pentaxNote(target: Int): ByteArray {
        val date = 0x12345678L
        val time = 0x01020300L
        val encrypted = (target.toLong() xor date xor ((0xFFFFFFFFL - time) and 0xFFFFFFFFL)) and 0xFFFFFFFFL
        val out = ByteArrayOutputStream()
        out.write("AOC\u0000".toByteArray(Charsets.ISO_8859_1))
        out.write("II".toByteArray(Charsets.ISO_8859_1))
        out.write(le16(3))
        out.write(pentaxEntry(0x0006, bigU32Bytes(date)))
        out.write(pentaxEntry(0x0007, byteArrayOf(0x01, 0x02, 0x03, 0)))
        out.write(pentaxEntry(0x005D, bigU32Bytes(encrypted)))
        out.write(le32(0))
        return out.toByteArray()
    }

    private fun pentaxEntry(tag: Int, value: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(le16(tag))
        out.write(le16(7))
        out.write(le32(value.size))
        out.write(value)
        while (out.size() % 12 != 0 || out.size() < 12) out.write(0)
        return out.toByteArray()
    }

    private fun bigU32Bytes(value: Long): ByteArray {
        val out = ByteArrayOutputStream()
        for (shift in intArrayOf(24, 16, 8, 0)) {
            out.write(((value ushr shift) and 0xFF).toInt())
        }
        return out.toByteArray()
    }

    private fun putLe32(target: ByteArray, offset: Int, value: Int) {
        target[offset] = (value and 0xFF).toByte()
        target[offset + 1] = ((value shr 8) and 0xFF).toByte()
        target[offset + 2] = ((value shr 16) and 0xFF).toByte()
        target[offset + 3] = ((value shr 24) and 0xFF).toByte()
    }

    private fun le16(value: Int): ByteArray =
        byteArrayOf((value and 0xFF).toByte(), ((value shr 8) and 0xFF).toByte())

    private fun le32(value: Int): ByteArray =
        byteArrayOf(
            (value and 0xFF).toByte(),
            ((value shr 8) and 0xFF).toByte(),
            ((value shr 16) and 0xFF).toByte(),
            ((value shr 24) and 0xFF).toByte()
        )
}
