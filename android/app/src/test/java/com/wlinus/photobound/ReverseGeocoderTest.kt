package com.wlinus.photobound

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ReverseGeocoderTest {

    @Test
    fun photonLabelKeepsRoadDistrictCityProvinceCountry() {
        val properties = JSONObject(
            """
            {
              "street": "贵州省遵义市红花岗区大兴路",
              "district": "中山路街道",
              "city": "遵义市",
              "state": "贵州省",
              "country": "中国"
            }
            """.trimIndent()
        )
        assertEquals(
            "大兴路, 红花岗区, 遵义市, 贵州省, 中国",
            ReverseGeocoder.photonLabel(feature(properties))
        )
    }

    @Test
    fun photonLabelFiltersStreetLevelDistrict() {
        val properties = JSONObject(
            """
            {
              "street": "贵州省遵义市红花岗区大兴路 12号",
              "housenumber": "12号",
              "district": "中山路街道",
              "city": "遵义市",
              "state": "贵州省",
              "country": "中国"
            }
            """.trimIndent()
        )
        val label = ReverseGeocoder.photonLabel(feature(properties))
        assertTrue(label, label.startsWith("大兴路 12号"))
        assertTrue(label, !label.contains("街道"))
    }

    @Test
    fun livePhotonReverseReturnsAddress() {
        assumeTrue(System.getProperty("photobound.network") == "true")
        val app = RuntimeEnvironment.getApplication()
        val result = ReverseGeocoder.reverseDetailed(app, 27.686787, 106.923170, "")
        println("GEOCODE source=${result.source} label=${result.label} error=${result.error}")
        assertTrue("未拿到地址：${result.error}", result.label.isNotEmpty())
        assertTrue("地址缺少遵义：${result.label}", result.label.contains("遵义"))
    }

    private fun feature(properties: JSONObject): JSONObject {
        val feature = JSONObject().put("properties", properties)
        return JSONObject().put("features", org.json.JSONArray().put(feature))
    }
}
