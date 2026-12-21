package com.wlinus.photobound

import org.junit.Assert.assertEquals
import org.junit.Test

class MetaFormatTest {

    @Test
    fun exposureFormattingMatchesDesktop() {
        val meta = PhotoMeta(
            fNumber = 2.8,
            exposureTime = 1.0 / 250.0,
            iso = 400,
            focalLength = 35.0
        )
        assertEquals("35mm  f/2.8   1/250s   ISO400", MetaFormat.formatExposure(meta))
    }

    @Test
    fun longExposureUsesSeconds() {
        val meta = PhotoMeta(fNumber = 8.0, exposureTime = 2.0, iso = 100, focalLength = 24.0)
        assertEquals("24mm  f/8   2s   ISO100", MetaFormat.formatExposure(meta))
    }

    @Test
    fun focalDisplayModes() {
        val meta = PhotoMeta(focalLength = 50.0, focalLength35mm = 75)
        assertEquals("50mm", MetaFormat.formatFocal(meta, "physical"))
        assertEquals("50mm  (75mm eq.)", MetaFormat.formatFocal(meta, "both"))
        assertEquals("75mm eq.", MetaFormat.formatFocal(meta, "equivalent"))
    }

    @Test
    fun focalModesFallBackToPhysicalWithoutEquivalent() {
        val meta = PhotoMeta(focalLength = 50.0)
        assertEquals("50mm", MetaFormat.formatFocal(meta, "physical"))
        assertEquals("50mm", MetaFormat.formatFocal(meta, "both"))
        assertEquals("50mm", MetaFormat.formatFocal(meta, "equivalent"))
    }

    @Test
    fun exposureShowsEquivalentLabelWhenConfigured() {
        val meta = PhotoMeta(
            fNumber = 1.8,
            exposureTime = 1.0 / 200.0,
            iso = 100,
            focalLength = 50.0,
            focalLength35mm = 75
        )
        assertEquals(
            "50mm  (75mm eq.)  f/1.8   1/200s   ISO100",
            MetaFormat.formatExposure(meta, "both")
        )
        assertEquals(
            "75mm eq.  f/1.8   1/200s   ISO100",
            MetaFormat.formatExposure(meta, "equivalent")
        )
    }

    @Test
    fun copyrightFallsBackToExifAndStripsLeadingNotice() {
        val meta = PhotoMeta(artist = "EXIF Artist", copyright = "© 2024 EXIF")
        val cfg = AppConfig(artist = "", copyright = "")
        assertEquals("© EXIF Artist · 2024 EXIF", MetaFormat.copyrightText(meta, cfg))
    }

    @Test
    fun copyrightConfigurationOverridesExif() {
        val meta = PhotoMeta(artist = "EXIF Artist", copyright = "EXIF Copyright")
        val cfg = AppConfig(artist = "W_Linus BH8PHG", copyright = "保留所有权利")
        assertEquals("© W_Linus BH8PHG · 保留所有权利", MetaFormat.copyrightText(meta, cfg))
    }

    @Test
    fun emptyCopyrightDisappears() {
        assertEquals("", MetaFormat.copyrightText("", "", "", ""))
    }

    @Test
    fun coordinateTextUsesSixDecimalsAndHemisphere() {
        val meta = PhotoMeta(gpsLat = 31.2304, gpsLon = -121.4737)
        assertEquals("31.230400°N, 121.473700°W", meta.coordsText())
    }
}
