package com.wlinus.photobound

object Templates {
    data class Item(val id: String, val name: String, val description: String)

    val ITEMS = listOf(
        Item("classic", "经典底栏", "白色边框 + 底部双栏信息，最接近参考图"),
        Item("top_bottom", "上下双栏", "顶部品牌栏 + 底部参数栏"),
        Item("thin", "居中细边", "细白边 + 底部紧凑参数"),
        Item("magazine", "杂志留白", "大留白 + 杂志式底部标题"),
        Item("dark", "暗色版", "深色底 + 圆角照片 + 高对比文字"),
        Item("blur", "模糊背景", "照片自身放大模糊铺底 + 居中画面 + 底部居中信息")
    )

    val IDS: List<String> = ITEMS.map { it.id }

    fun nameOf(id: String): String = ITEMS.firstOrNull { it.id == id }?.name ?: id

    fun descriptionOf(id: String): String = ITEMS.firstOrNull { it.id == id }?.description ?: ""
}

object Fonts {
    data class Item(val id: String, val label: String, val description: String)

    val ITEMS = listOf(
        Item("Barlow", "Barlow", "几何无衬线 · 简洁"),
        Item("Inter", "Inter", "界面无衬线 · 中性"),
        Item("Montserrat", "Montserrat", "现代几何 · 醒目"),
        Item("Manrope", "Manrope", "圆润无衬线 · 轻盈")
    )

    val FAMILY_IDS: List<String> = ITEMS.map { it.id }

    fun labelOf(id: String): String = ITEMS.firstOrNull { it.id == id }?.label ?: id
}

object AppInfo {
    const val VERSION = "1.0.2"
    const val AUTHOR_NAME = "W_Linus BH8PHG"
    const val AUTHOR_EMAIL = "bh8phg@qq.com"
}
