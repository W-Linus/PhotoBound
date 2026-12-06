package com.wlinus.photobound

import android.app.Activity
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast

class CopyrightActivity : Activity() {

    private lateinit var artistEdit: EditText
    private lateinit var copyrightEdit: EditText
    private lateinit var cfg: AppConfig

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        cfg = AppConfig.load(this)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(UiKit.PAGE_BG)
        }

        root.addView(buildHeader())

        val scroll = ScrollView(this)
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(UiKit.dp(this@CopyrightActivity, 14), UiKit.dp(this@CopyrightActivity, 6),
                UiKit.dp(this@CopyrightActivity, 14), UiKit.dp(this@CopyrightActivity, 20))
        }

        val hintCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(UiKit.dp(this@CopyrightActivity, 14), UiKit.dp(this@CopyrightActivity, 14),
                UiKit.dp(this@CopyrightActivity, 14), UiKit.dp(this@CopyrightActivity, 14))
            background = UiKit.rounded(this@CopyrightActivity, UiKit.CARD_BG, 14)
            addView(UiKit.text(
                this@CopyrightActivity,
                "画面上的「署名 / 版权」为独立配置，只影响信息边框文字。留空时自动使用照片 EXIF 中的 Artist / Copyright；导出照片的 EXIF 不会被改写。",
                13.5f, UiKit.TEXT_SECONDARY
            ))
        }
        content.addView(hintCard)

        val formCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(UiKit.dp(this@CopyrightActivity, 14), UiKit.dp(this@CopyrightActivity, 14),
                UiKit.dp(this@CopyrightActivity, 14), UiKit.dp(this@CopyrightActivity, 16))
            background = UiKit.rounded(this@CopyrightActivity, UiKit.CARD_BG, 14)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = UiKit.dp(this@CopyrightActivity, 10) }
        }

        formCard.addView(UiKit.text(this, "作者 / 署名", 14f, UiKit.TEXT_PRIMARY, true))
        artistEdit = EditText(this).apply {
            hint = "留空则使用照片 EXIF 作者"
            textSize = 15f
            inputType = InputType.TYPE_CLASS_TEXT
            setText(cfg.artist)
            setSingleLine(true)
            setPadding(0, UiKit.dp(this@CopyrightActivity, 8), 0, UiKit.dp(this@CopyrightActivity, 8))
        }
        formCard.addView(artistEdit)

        formCard.addView(UiKit.spacer(this, 14))
        formCard.addView(UiKit.text(this, "版权内容", 14f, UiKit.TEXT_PRIMARY, true))
        copyrightEdit = EditText(this).apply {
            hint = "留空则使用照片 EXIF 版权"
            textSize = 15f
            inputType = InputType.TYPE_CLASS_TEXT
            setText(cfg.copyright)
            setSingleLine(true)
            setPadding(0, UiKit.dp(this@CopyrightActivity, 8), 0, UiKit.dp(this@CopyrightActivity, 8))
        }
        formCard.addView(copyrightEdit)

        formCard.addView(UiKit.spacer(this, 10))
        formCard.addView(UiKit.text(
            this,
            "示例：作者填「W_Linus BH8PHG」，版权填「2026 保留所有权利」，边框显示为 © W_Linus BH8PHG · 2026 保留所有权利",
            12.5f, UiKit.TEXT_TERTIARY
        ))
        content.addView(formCard)

        val save = UiKit.button(this, "保存", true).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = UiKit.dp(this@CopyrightActivity, 16) }
            setOnClickListener {
                save()
                Toast.makeText(this@CopyrightActivity, "版权信息已保存", Toast.LENGTH_SHORT).show()
                finish()
            }
        }
        content.addView(save)

        scroll.addView(content)
        root.addView(scroll, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
        ))
        setContentView(root)
    }

    private fun buildHeader(): LinearLayout {
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(UiKit.CARD_BG)
            setPadding(UiKit.dp(this@CopyrightActivity, 8), UiKit.dp(this@CopyrightActivity, 10),
                UiKit.dp(this@CopyrightActivity, 16), UiKit.dp(this@CopyrightActivity, 10))
        }
        val back = UiKit.text(this, "‹ 返回", 15f, UiKit.ACCENT, true).apply {
            setPadding(UiKit.dp(this@CopyrightActivity, 10), UiKit.dp(this@CopyrightActivity, 8),
                UiKit.dp(this@CopyrightActivity, 12), UiKit.dp(this@CopyrightActivity, 8))
            setOnClickListener { finish() }
        }
        header.addView(back)
        header.addView(UiKit.text(this, "版权信息配置", 18f, UiKit.TEXT_PRIMARY, true))
        header.addView(UiKit.weightSpacer(this))
        return header
    }

    private fun save() {
        cfg.artist = artistEdit.text.toString().trim()
        cfg.copyright = copyrightEdit.text.toString().trim()
        cfg.save(this)
    }

    override fun onPause() {
        super.onPause()
        save()
    }
}
