package com.wlinus.photobound

import android.content.Context

/**
 * Persistent settings mirroring the Windows PhotoBound AppConfig.
 */
data class AppConfig(
    var template: String = "classic",
    var font: String = "Barlow",
    var marginScale: Float = 1f,
    var background: String = "#FFFFFF",
    var quality: Int = 95,
    var showLogo: Boolean = true,
    var logoStyle: String = "color",
    var logoScale: Float = 0.85f,
    var locationMode: String = "coords",
    var focalMode: String = "physical",
    var blurAmount: Int = 35,
    var blurDarken: Int = 30,
    val fields: MutableMap<String, Boolean> = defaultFields(),
    var artist: String = "",
    var copyright: String = "",
    var amapKey: String = ""
) {

    fun copyConfig(): AppConfig = copy(fields = LinkedHashMap(fields))

    fun save(context: Context) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit()
            .putString("template", template)
            .putString("font", font)
            .putFloat("margin_scale", marginScale)
            .putString("background", background)
            .putInt("quality", quality)
            .putBoolean("show_logo", showLogo)
            .putString("logo_style", logoStyle)
            .putFloat("logo_scale", logoScale)
            .putString("location_mode", locationMode)
            .putString("focal_mode", focalMode)
            .putInt("blur_amount", blurAmount)
            .putInt("blur_darken", blurDarken)
            .putString("artist", artist)
            .putString("copyright", copyright)
            .putString("amap_key", amapKey)
            .putBoolean("field_lens", fields["lens"] ?: true)
            .putBoolean("field_camera", fields["camera"] ?: true)
            .putBoolean("field_exposure", fields["exposure"] ?: true)
            .putBoolean("field_datetime", fields["datetime"] ?: true)
            .putBoolean("field_location", fields["location"] ?: false)
            .putBoolean("field_copyright", fields["copyright"] ?: false)
            .apply()
    }

    companion object {
        const val PREFS_NAME = "photobound_settings"

        val FOCAL_MODES = listOf("physical", "both", "equivalent")

        val FIELD_KEYS = listOf("lens", "camera", "exposure", "datetime", "location", "copyright")
        val FIELD_LABELS = mapOf(
            "lens" to "镜头型号",
            "camera" to "相机型号",
            "exposure" to "曝光参数",
            "datetime" to "拍摄时间",
            "location" to "位置信息",
            "copyright" to "版权信息"
        )

        fun defaultFields(): MutableMap<String, Boolean> = linkedMapOf(
            "lens" to true,
            "camera" to true,
            "exposure" to true,
            "datetime" to true,
            "location" to false,
            "copyright" to false
        )

        fun load(context: Context): AppConfig {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val cfg = AppConfig()
            cfg.template = prefs.getString("template", cfg.template) ?: cfg.template
            if (cfg.template !in Templates.IDS) cfg.template = "classic"
            cfg.font = prefs.getString("font", cfg.font) ?: cfg.font
            if (cfg.font !in Fonts.FAMILY_IDS) cfg.font = "Barlow"
            cfg.marginScale = (prefs.getFloat("margin_scale", 1f)).coerceIn(0.5f, 2f)
            cfg.background = prefs.getString("background", cfg.background) ?: cfg.background
            cfg.quality = prefs.getInt("quality", 95).coerceIn(70, 100)
            cfg.showLogo = prefs.getBoolean("show_logo", true)
            cfg.logoStyle = prefs.getString("logo_style", "color") ?: "color"
            if (cfg.logoStyle !in listOf("color", "simple")) cfg.logoStyle = "color"
            cfg.logoScale = (prefs.getFloat("logo_scale", 0.85f)).coerceIn(0.7f, 1.3f)
            cfg.locationMode = prefs.getString("location_mode", "coords") ?: "coords"
            if (cfg.locationMode !in listOf("coords", "address")) cfg.locationMode = "coords"
            cfg.focalMode = prefs.getString("focal_mode", "physical") ?: "physical"
            if (cfg.focalMode !in FOCAL_MODES) cfg.focalMode = "physical"
            cfg.blurAmount = prefs.getInt("blur_amount", 35).coerceIn(0, 100)
            cfg.blurDarken = prefs.getInt("blur_darken", 30).coerceIn(0, 100)
            cfg.artist = prefs.getString("artist", "") ?: ""
            cfg.copyright = prefs.getString("copyright", "") ?: ""
            cfg.amapKey = prefs.getString("amap_key", "") ?: ""
            for (key in FIELD_KEYS) {
                cfg.fields[key] = prefs.getBoolean("field_$key", cfg.fields[key] ?: false)
            }
            return cfg
        }
    }
}
