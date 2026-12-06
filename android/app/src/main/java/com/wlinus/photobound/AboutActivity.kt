package com.wlinus.photobound

import android.app.Activity
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView

class AboutActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(UiKit.PAGE_BG)
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(UiKit.CARD_BG)
            setPadding(UiKit.dp(this@AboutActivity, 8), UiKit.dp(this@AboutActivity, 10),
                UiKit.dp(this@AboutActivity, 16), UiKit.dp(this@AboutActivity, 10))
        }
        header.addView(UiKit.text(this, "‹ 返回", 15f, UiKit.ACCENT, true).apply {
            setPadding(UiKit.dp(this@AboutActivity, 10), UiKit.dp(this@AboutActivity, 8),
                UiKit.dp(this@AboutActivity, 12), UiKit.dp(this@AboutActivity, 8))
            setOnClickListener { finish() }
        })
        header.addView(UiKit.text(this, "关于 PhotoBound", 18f, UiKit.TEXT_PRIMARY, true))
        root.addView(header)

        val scroll = ScrollView(this)
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(UiKit.dp(this@AboutActivity, 20), UiKit.dp(this@AboutActivity, 28),
                UiKit.dp(this@AboutActivity, 20), UiKit.dp(this@AboutActivity, 28))
        }

        content.addView(ImageView(this).apply {
            setImageResource(R.mipmap.ic_launcher)
            layoutParams = LinearLayout.LayoutParams(
                UiKit.dp(this@AboutActivity, 84), UiKit.dp(this@AboutActivity, 84)
            )
        })

        content.addView(UiKit.text(this, "PhotoBound", 26f, UiKit.TEXT_PRIMARY, true).apply {
            gravity = Gravity.CENTER
            setPadding(0, UiKit.dp(this@AboutActivity, 14), 0, 0)
        })

        content.addView(UiKit.text(
            this, "版本 ${AppInfo.VERSION} · Android", 14f, UiKit.TEXT_SECONDARY
        ).apply {
            gravity = Gravity.CENTER
            setPadding(0, UiKit.dp(this@AboutActivity, 6), 0, 0)
        })

        content.addView(UiKit.text(
            this,
            "读取照片 EXIF，为照片添加相机、镜头、曝光参数、拍摄时间、位置与版权信息边框，并保持原始分辨率导出。",
            14f, UiKit.TEXT_SECONDARY
        ).apply {
            gravity = Gravity.CENTER
            setPadding(0, UiKit.dp(this@AboutActivity, 20), 0, 0)
        })

        val authorCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(UiKit.dp(this@AboutActivity, 18), UiKit.dp(this@AboutActivity, 18),
                UiKit.dp(this@AboutActivity, 18), UiKit.dp(this@AboutActivity, 18))
            background = UiKit.rounded(this@AboutActivity, UiKit.CARD_BG, 14)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = UiKit.dp(this@AboutActivity, 24) }
        }
        authorCard.addView(UiKit.text(this, "软件作者", 13f, UiKit.TEXT_TERTIARY).apply {
            gravity = Gravity.CENTER
        })
        authorCard.addView(UiKit.text(
            this, AppInfo.AUTHOR_NAME, 17f, UiKit.TEXT_PRIMARY, true
        ).apply {
            gravity = Gravity.CENTER
            setPadding(0, UiKit.dp(this@AboutActivity, 8), 0, 0)
        })
        authorCard.addView(UiKit.text(
            this, AppInfo.AUTHOR_EMAIL, 14f, UiKit.ACCENT
        ).apply {
            gravity = Gravity.CENTER
            setPadding(0, UiKit.dp(this@AboutActivity, 4), 0, 0)
        })
        authorCard.addView(UiKit.text(
            this, "作者信息仅用于软件界面展示，不会写入照片或成品 EXIF。",
            12.5f, UiKit.TEXT_TERTIARY
        ).apply {
            gravity = Gravity.CENTER
            setPadding(0, UiKit.dp(this@AboutActivity, 12), 0, 0)
        })
        content.addView(authorCard)

        content.addView(UiKit.text(
            this,
            "品牌 Logo 商标归各品牌所有，仅用于照片信息识别。字体 Barlow / Inter / Montserrat / Manrope 遵循各自开源授权。",
            12.5f, UiKit.TEXT_TERTIARY
        ).apply {
            gravity = Gravity.CENTER
            setPadding(UiKit.dp(this@AboutActivity, 6), UiKit.dp(this@AboutActivity, 18),
                UiKit.dp(this@AboutActivity, 6), 0)
        })

        scroll.addView(content)
        root.addView(scroll, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
        ))
        setContentView(root)
    }
}
