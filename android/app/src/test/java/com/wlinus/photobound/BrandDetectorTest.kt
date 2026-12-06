package com.wlinus.photobound

import org.junit.Assert.assertEquals
import org.junit.Test

class BrandDetectorTest {

    @Test
    fun pentaxWinsOverRicohImaging() {
        assertEquals("pentax", BrandDetector.detect("RICOH IMAGING COMPANY, LTD.", "PENTAX K-3 Mark III"))
    }

    @Test
    fun ricohGrIsRicoh() {
        assertEquals("ricoh", BrandDetector.detect("RICOH IMAGING COMPANY, LTD.", "GR III"))
    }

    @Test
    fun lumixAndPanasonicAreSeparate() {
        assertEquals("lumix", BrandDetector.detect("Panasonic", "DC-GH5"))
        assertEquals("lumix", BrandDetector.detect("Panasonic", "DMC-LX100"))
        assertEquals("lumix", BrandDetector.detect("Panasonic", "S5M2"))
        assertEquals("panasonic", BrandDetector.detect("Panasonic", "HC-VX980"))
    }

    @Test
    fun olympusAndOmSystem() {
        assertEquals("olympus", BrandDetector.detect("OLYMPUS CORPORATION", "E-M1 Mark III"))
        assertEquals("om", BrandDetector.detect("OM Digital Solutions", "OM-1"))
    }

    @Test
    fun cameraBrands() {
        assertEquals("nikon", BrandDetector.detect("NIKON CORPORATION", "NIKON Z 6_2"))
        assertEquals("canon", BrandDetector.detect("Canon", "Canon EOS R5"))
        assertEquals("sony", BrandDetector.detect("SONY", "ILCE-7M4"))
        assertEquals("fujifilm", BrandDetector.detect("FUJIFILM", "X-T5"))
        assertEquals("leica", BrandDetector.detect("Leica Camera AG", "M11"))
        assertEquals("hasselblad", BrandDetector.detect("Hasselblad", "X2D 100C"))
        assertEquals("dji", BrandDetector.detect("DJI", "FC3411"))
    }

    @Test
    fun phoneBrandsUseMakeAndModelPrefixes() {
        assertEquals("apple", BrandDetector.detect("Apple", "iPhone 15 Pro"))
        assertEquals("samsung", BrandDetector.detect("", "SM-G991B"))
        assertEquals("honor", BrandDetector.detect("HONOR", "BVL-AN00"))
        assertEquals("huawei", BrandDetector.detect("HUAWEI", "ALN-AL00"))
        assertEquals("xiaomi", BrandDetector.detect("", "REDMI 13C"))
        assertEquals("oppo", BrandDetector.detect("", "CPH2609"))
        assertEquals("vivo", BrandDetector.detect("vivo", "V2309A"))
        assertEquals("oneplus", BrandDetector.detect("OnePlus", "PJD110"))
        assertEquals("realme", BrandDetector.detect("", "RMX3830"))
        assertEquals("google", BrandDetector.detect("Google", "Pixel 8 Pro"))
        assertEquals("motorola", BrandDetector.detect("", "XT2343-3"))
        assertEquals("nothing", BrandDetector.detect("Nothing", "A065"))
        assertEquals("nokia", BrandDetector.detect("", "TA-1053"))
    }

    @Test
    fun unknownBrandIsEmpty() {
        assertEquals("", BrandDetector.detect("", ""))
    }
}
