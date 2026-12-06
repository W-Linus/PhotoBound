package com.wlinus.photobound

/**
 * Brand detection ported one-to-one from the Windows PhotoBound exif_reader.
 * Pentax always wins over Ricoh Imaging, and LUMIX is kept separate from Panasonic.
 */
object BrandDetector {

    val NAMES = mapOf(
        "nikon" to "NIKON",
        "canon" to "CANON",
        "sony" to "SONY",
        "fujifilm" to "FUJIFILM",
        "leica" to "LEICA",
        "panasonic" to "PANASONIC",
        "lumix" to "LUMIX",
        "olympus" to "OLYMPUS",
        "om" to "OM SYSTEM",
        "pentax" to "PENTAX",
        "ricoh" to "RICOH",
        "hasselblad" to "HASSELBLAD",
        "dji" to "DJI",
        "apple" to "APPLE",
        "samsung" to "SAMSUNG",
        "huawei" to "HUAWEI",
        "honor" to "HONOR",
        "xiaomi" to "XIAOMI",
        "oppo" to "OPPO",
        "vivo" to "VIVO",
        "oneplus" to "ONEPLUS",
        "realme" to "REALME",
        "google" to "GOOGLE",
        "motorola" to "MOTOROLA",
        "nothing" to "NOTHING",
        "nokia" to "NOKIA"
    )

    val LABELS = mapOf(
        "nikon" to "Nikon",
        "canon" to "Canon",
        "sony" to "Sony",
        "fujifilm" to "Fujifilm",
        "leica" to "Leica",
        "panasonic" to "Panasonic",
        "lumix" to "Lumix",
        "olympus" to "Olympus",
        "om" to "OM System",
        "pentax" to "Pentax",
        "ricoh" to "Ricoh",
        "hasselblad" to "Hasselblad",
        "dji" to "DJI",
        "apple" to "Apple",
        "samsung" to "Samsung",
        "huawei" to "Huawei",
        "honor" to "Honor",
        "xiaomi" to "Xiaomi",
        "oppo" to "OPPO",
        "vivo" to "vivo",
        "oneplus" to "OnePlus",
        "realme" to "realme",
        "google" to "Google",
        "motorola" to "Motorola",
        "nothing" to "Nothing",
        "nokia" to "Nokia"
    )

    val OPTIONS = listOf(
        "nikon" to "Nikon",
        "canon" to "Canon",
        "sony" to "Sony",
        "fujifilm" to "Fujifilm",
        "leica" to "Leica",
        "panasonic" to "Panasonic",
        "lumix" to "LUMIX",
        "ricoh" to "Ricoh",
        "pentax" to "Pentax",
        "olympus" to "Olympus",
        "om" to "OM System",
        "hasselblad" to "Hasselblad",
        "dji" to "DJI",
        "apple" to "Apple",
        "samsung" to "Samsung",
        "huawei" to "Huawei",
        "honor" to "Honor",
        "xiaomi" to "Xiaomi",
        "oppo" to "OPPO",
        "vivo" to "vivo",
        "oneplus" to "OnePlus",
        "realme" to "realme",
        "google" to "Google",
        "motorola" to "Motorola",
        "nothing" to "Nothing",
        "nokia" to "Nokia"
    )

    private val PHONE_MAKE_TOKENS = listOf(
        "apple" to listOf("APPLE"),
        "honor" to listOf("HONOR"),
        "huawei" to listOf("HUAWEI"),
        "samsung" to listOf("SAMSUNG"),
        "xiaomi" to listOf("XIAOMI", "REDMI", "POCO"),
        "oppo" to listOf("OPPO"),
        "vivo" to listOf("VIVO"),
        "oneplus" to listOf("ONEPLUS", "ONE PLUS"),
        "realme" to listOf("REALME"),
        "google" to listOf("GOOGLE"),
        "motorola" to listOf("MOTOROLA"),
        "nothing" to listOf("NOTHING"),
        "nokia" to listOf("NOKIA")
    )

    private val PANASONIC_LUMIX_MODEL = Regex(
        "^(?:DMC|DC|GH|GX|LX|TZ|FZ|GF|GM|S[15]|G(?:10|85|95|[1-9]))"
    )
    private val RICOH_GR_MODEL = Regex(
        "\\bGR(?:\\s*(?:I{1,3}[Xx]?|IV|V|DIGITAL|\\d+))?\\b"
    )

    fun detect(make: String?, model: String?): String {
        val makeU = (make ?: "").uppercase()
        val modelU = (model ?: "").uppercase()
        val text = "$makeU $modelU"

        if ("PENTAX" in text) return "pentax"
        if ("RICOH" in text) return "ricoh"
        if (RICOH_GR_MODEL.containsMatchIn(modelU)) return "ricoh"

        if ("LUMIX" in text) return "lumix"
        if ("PANASONIC" in text) {
            val compact = modelU.replace(Regex("[^A-Z0-9]"), "")
            if (PANASONIC_LUMIX_MODEL.containsMatchIn(compact)) return "lumix"
            return "panasonic"
        }

        if ("OM DIGITAL" in makeU || "OM SYSTEM" in makeU) return "om"
        if ("OLYMPUS" in text) return "olympus"

        for ((key, tokens) in PHONE_MAKE_TOKENS) {
            if (tokens.any { it in makeU }) return key
        }

        for ((key, tokens) in listOf(
            "nikon" to listOf("NIKON"),
            "canon" to listOf("CANON"),
            "sony" to listOf("SONY"),
            "fujifilm" to listOf("FUJIFILM"),
            "leica" to listOf("LEICA"),
            "hasselblad" to listOf("HASSELBLAD"),
            "dji" to listOf("DJI")
        )) {
            if (tokens.any { it in text }) return key
        }

        if ("IPHONE" in text || "IPAD" in text) return "apple"
        if (modelU.startsWith("SM-")) return "samsung"
        if ("HONOR" in text) return "honor"
        if ("HUAWEI" in text) return "huawei"
        if (listOf("REDMI", "POCO").any { it in modelU }) return "xiaomi"
        if (modelU.startsWith("CPH")) return "oppo"
        if ("VIVO" in text) return "vivo"
        if ("ONEPLUS" in text || "ONE PLUS" in text) return "oneplus"
        if (modelU.startsWith("RMX")) return "realme"
        if ("PIXEL" in text) return "google"
        if (modelU.startsWith("MOTO") || modelU.startsWith("XT")) return "motorola"
        if ("NOTHING" in text) return "nothing"
        if ("NOKIA" in text || modelU.startsWith("TA-")) return "nokia"
        return ""
    }
}
