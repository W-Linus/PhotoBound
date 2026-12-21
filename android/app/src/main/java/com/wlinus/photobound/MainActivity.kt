package com.wlinus.photobound

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.app.ProgressDialog
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.OpenableColumns
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.util.LruCache
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Spinner
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

class MainActivity : Activity() {

    private data class PhotoItem(val uri: Uri, var displayName: String) {
        var meta: PhotoMeta? = null
        @Volatile
        var geocodeStarted = false
    }

    private lateinit var cfg: AppConfig
    private lateinit var renderer: Renderer
    private val photos = mutableListOf<PhotoItem>()
    private var currentIndex = -1
    private var ready = false
    private var bindingBrand = false

    private val ioExecutor: ExecutorService = Executors.newCachedThreadPool()
    private val previewExecutor: ExecutorService = Executors.newSingleThreadExecutor()
    private val geocodeExecutor: ExecutorService = Executors.newSingleThreadExecutor()
    private val exportExecutor: ExecutorService = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())
    @Volatile
    private var previewToken = 0
    private val previewDebounce = Runnable { renderPreviewNow() }
    private var currentPreview: Bitmap? = null
    private val previewSources = object : LruCache<String, Bitmap>(48 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount / 1024
    }

    private var exporting = false
    private var pendingExportCurrent: Boolean? = null
    private var lastAmapKey = ""
    private var progress: ProgressDialog? = null

    private lateinit var previewImage: ImageView
    private lateinit var previewInfo: TextView
    private lateinit var photoInfo: TextView
    private lateinit var indexText: TextView
    private lateinit var addButton: Button
    private lateinit var removeButton: Button
    private lateinit var clearButton: Button
    private lateinit var exifButton: Button
    private lateinit var prevButton: Button
    private lateinit var nextButton: Button
    private lateinit var templateSpinner: Spinner
    private lateinit var templateDesc: TextView
    private lateinit var fontSpinner: Spinner
    private lateinit var marginSeek: SeekBar
    private lateinit var marginValue: TextView
    private lateinit var bgHexEdit: EditText
    private lateinit var logoSwitch: Switch
    private lateinit var logoStyleSpinner: Spinner
    private lateinit var logoScaleSeek: SeekBar
    private lateinit var logoScaleValue: TextView
    private lateinit var brandSpinner: Spinner
    private lateinit var brandHint: TextView
    private val fieldChecks = LinkedHashMap<String, CheckBox>()
    private lateinit var locationSpinner: Spinner
    private lateinit var focalSpinner: Spinner
    private lateinit var geocodeStatus: TextView
    private lateinit var amapEdit: EditText
    private lateinit var copyrightSummary: TextView
    private lateinit var qualitySeek: SeekBar
    private lateinit var qualityValue: TextView
    private lateinit var exportCurrentButton: Button
    private lateinit var exportBatchButton: Button
    private lateinit var blurSeek: SeekBar
    private lateinit var blurValue: TextView
    private lateinit var darkenSeek: SeekBar
    private lateinit var darkenValue: TextView
    private lateinit var blurLabel: TextView
    private lateinit var darkenLabel: TextView
    private lateinit var blurHint: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        cfg = AppConfig.load(this)
        lastAmapKey = cfg.amapKey
        renderer = Renderer(assets)
        buildUi()
        bindConfigToUi()
        setContentView(previewRoot)
        window.decorView.post { ready = true }
    }

    private lateinit var previewRoot: LinearLayout

    // ------------------------------------------------------------------
    // UI construction
    // ------------------------------------------------------------------
    private fun buildUi() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(UiKit.PAGE_BG)
        }
        root.addView(buildHeader())
        // The preview lives outside the ScrollView so parameter scrolling never hides it.
        root.addView(buildPreviewCard())
        val scroll = ScrollView(this).apply { isFillViewport = true }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(UiKit.dp(this@MainActivity, 12), UiKit.dp(this@MainActivity, 2),
                UiKit.dp(this@MainActivity, 12), UiKit.dp(this@MainActivity, 24))
        }
        scroll.addView(content)
        root.addView(scroll, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
        ))
        previewRoot = root

        content.addView(buildPhotoCard())
        content.addView(buildTemplateCard())
        content.addView(buildFontCard())
        content.addView(buildAppearanceCard())
        content.addView(buildFieldsCard())
        content.addView(buildCopyrightCard())
        content.addView(buildExportCard())

        content.addView(UiKit.text(
            this, AppInfo.AUTHOR_NAME + " · " + AppInfo.AUTHOR_EMAIL,
            12.5f, UiKit.TEXT_TERTIARY
        ).apply {
            gravity = Gravity.CENTER
            setPadding(0, UiKit.dp(this@MainActivity, 22), 0, 0)
        })
        content.addView(UiKit.text(
            this, "软件作者信息仅用于界面展示，不写入照片",
            11.5f, UiKit.TEXT_TERTIARY
        ).apply {
            gravity = Gravity.CENTER
            setPadding(0, UiKit.dp(this@MainActivity, 4), 0, 0)
        })
    }

    private fun buildHeader(): LinearLayout {
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(UiKit.CARD_BG)
            setPadding(UiKit.dp(this@MainActivity, 16), UiKit.dp(this@MainActivity, 12),
                UiKit.dp(this@MainActivity, 12), UiKit.dp(this@MainActivity, 12))
        }
        val titles = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        titles.addView(UiKit.text(this, "PhotoBound", 22f, UiKit.TEXT_PRIMARY, true))
        titles.addView(UiKit.text(
            this, "v${AppInfo.VERSION} · 照片信息边框", 12f, UiKit.TEXT_SECONDARY
        ).apply { setPadding(0, UiKit.dp(this@MainActivity, 2), 0, 0) })
        header.addView(titles)
        header.addView(UiKit.weightSpacer(this))
        header.addView(UiKit.text(this, "关于", 15f, UiKit.ACCENT, true).apply {
            setPadding(UiKit.dp(this@MainActivity, 14), UiKit.dp(this@MainActivity, 8),
                UiKit.dp(this@MainActivity, 10), UiKit.dp(this@MainActivity, 8))
            setOnClickListener {
                startActivity(Intent(this@MainActivity, AboutActivity::class.java))
            }
        })
        return header
    }

    private fun buildPreviewCard(): LinearLayout {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(UiKit.dp(this@MainActivity, 8), UiKit.dp(this@MainActivity, 8),
                UiKit.dp(this@MainActivity, 8), UiKit.dp(this@MainActivity, 8))
            background = UiKit.rounded(this@MainActivity, UiKit.PREVIEW_BG, 16)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                setMargins(UiKit.dp(this@MainActivity, 12), UiKit.dp(this@MainActivity, 8),
                    UiKit.dp(this@MainActivity, 12), UiKit.dp(this@MainActivity, 4))
            }
        }
        val toolRow = UiKit.row(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(UiKit.dp(this@MainActivity, 8), 0,
                UiKit.dp(this@MainActivity, 8), 0)
        }
        toolRow.addView(UiKit.text(this, "预览", 13f, UiKit.TEXT_SECONDARY, true))
        toolRow.addView(UiKit.weightSpacer(this))
        exifButton = UiKit.button(this, "ⓘ  查看 EXIF", true).apply {
            textSize = 14.5f
            minHeight = UiKit.dp(this@MainActivity, 44)
            setPadding(UiKit.dp(this@MainActivity, 18), 0,
                UiKit.dp(this@MainActivity, 18), 0)
            isEnabled = false
            alpha = 0.5f
            setOnClickListener { showExifDialog() }
        }
        toolRow.addView(exifButton, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, UiKit.dp(this@MainActivity, 44)
        ))
        card.addView(toolRow, UiKit.matchParams(this, 6))

        previewImage = ImageView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, UiKit.dp(this@MainActivity, 200)
            )
            scaleType = ImageView.ScaleType.FIT_CENTER
            setBackgroundColor(UiKit.PREVIEW_BG)
            contentDescription = "预览图"
        }
        card.addView(previewImage)
        previewInfo = UiKit.text(this, "添加照片后在此预览 · 支持单张与批量", 11.5f, 0xFF9AA0A6.toInt()).apply {
            setPadding(UiKit.dp(this@MainActivity, 8), UiKit.dp(this@MainActivity, 8),
                UiKit.dp(this@MainActivity, 8), UiKit.dp(this@MainActivity, 2))
            maxLines = 2
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        card.addView(previewInfo)

        val actions = UiKit.row(this)
        exportCurrentButton = UiKit.button(this, "导出当前", true)
        exportBatchButton = UiKit.button(this, "批量导出全部")
        actions.addView(exportCurrentButton, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        actions.addView(exportBatchButton, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
            marginStart = UiKit.dp(this@MainActivity, 8)
        })
        card.addView(actions, UiKit.matchParams(this, 8))
        exportCurrentButton.setOnClickListener { requestExport(currentOnly = true) }
        exportBatchButton.setOnClickListener { requestExport(currentOnly = false) }
        setExportButtonsEnabled(true)
        return card
    }

    private fun buildPhotoCard(): LinearLayout {
        val card = UiKit.section(this, "照片")
        val firstRow = UiKit.row(this)
        addButton = UiKit.button(this, "添加照片", true)
        removeButton = UiKit.button(this, "移除当前")
        clearButton = UiKit.button(this, "清空")
        firstRow.addView(addButton, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.5f))
        firstRow.addView(removeButton, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
            marginStart = UiKit.dp(this@MainActivity, 8)
        })
        firstRow.addView(clearButton, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
            marginStart = UiKit.dp(this@MainActivity, 8)
        })
        card.addView(firstRow, UiKit.matchParams(this, 12))

        val secondRow = UiKit.row(this)
        prevButton = UiKit.button(this, "‹ 上一张")
        nextButton = UiKit.button(this, "下一张 ›")
        indexText = UiKit.text(this, "未选择照片", 13.5f, UiKit.TEXT_SECONDARY).apply {
            gravity = Gravity.CENTER
        }
        secondRow.addView(prevButton, LinearLayout.LayoutParams(UiKit.dp(this@MainActivity, 92), ViewGroup.LayoutParams.WRAP_CONTENT))
        secondRow.addView(indexText, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
            marginStart = UiKit.dp(this@MainActivity, 8)
            marginEnd = UiKit.dp(this@MainActivity, 8)
        })
        secondRow.addView(nextButton, LinearLayout.LayoutParams(UiKit.dp(this@MainActivity, 92), ViewGroup.LayoutParams.WRAP_CONTENT))
        card.addView(secondRow, UiKit.matchParams(this, 8))

        photoInfo = UiKit.text(this, "未选择照片", 12.5f, UiKit.TEXT_TERTIARY)
        card.addView(photoInfo, UiKit.matchParams(this, 8))

        addButton.setOnClickListener { showImportDialog() }
        removeButton.setOnClickListener { removeCurrent() }
        clearButton.setOnClickListener { clearPhotos() }
        prevButton.setOnClickListener { selectPhoto(currentIndex - 1) }
        nextButton.setOnClickListener { selectPhoto(currentIndex + 1) }
        return card
    }

    private fun buildTemplateCard(): LinearLayout {
        val card = UiKit.section(this, "版式")
        templateSpinner = spinner(Templates.ITEMS.map { it.name })
        card.addView(templateSpinner, UiKit.matchParams(this, 12))
        templateDesc = UiKit.text(this, "", 12.5f, UiKit.TEXT_SECONDARY)
        card.addView(templateDesc, UiKit.matchParams(this, 6))
        templateSpinner.onItemSelectedListener = simpleListener { position ->
            if (!ready) return@simpleListener
            val id = Templates.ITEMS[position].id
            templateDesc.text = Templates.descriptionOf(id)
            if (id == cfg.template) return@simpleListener
            val old = cfg.template
            val lightBackgrounds = setOf("#FFFFFF", "#FAF7F2", "#EFEFEF", "#F5F5F5")
            if (id == "dark" && cfg.background.uppercase() in lightBackgrounds) {
                setBackgroundValue("#141414", refresh = false)
            } else if (old == "dark" && id != "dark" && cfg.background.uppercase() == "#141414") {
                setBackgroundValue("#FFFFFF", refresh = false)
            }
            cfg.template = id
            updateBlurControls()
            cfg.save(this)
            refreshPreview()
        }
        return card
    }

    private fun buildFontCard(): LinearLayout {
        val card = UiKit.section(this, "字体")
        fontSpinner = spinner(Fonts.ITEMS.map { "${it.label}  ·  ${it.description}" })
        card.addView(fontSpinner, UiKit.matchParams(this, 12))
        fontSpinner.onItemSelectedListener = simpleListener { position ->
            if (!ready) return@simpleListener
            val id = Fonts.ITEMS[position].id
            if (id == cfg.font) return@simpleListener
            cfg.font = id
            cfg.save(this)
            refreshPreview()
        }
        return card
    }

    private fun buildAppearanceCard(): LinearLayout {
        val card = UiKit.section(this, "外观")

        val marginRow = UiKit.row(this)
        val marginLabel = UiKit.text(this, "边距", 14f, UiKit.TEXT_PRIMARY)
        marginSeek = SeekBar(this).apply {
            min = 50
            max = 200
        }
        marginValue = UiKit.text(this, "100%", 13f, UiKit.TEXT_SECONDARY).apply {
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
            minWidth = UiKit.dp(this@MainActivity, 48)
        }
        marginRow.addView(marginLabel, LinearLayout.LayoutParams(UiKit.dp(this@MainActivity, 52), ViewGroup.LayoutParams.WRAP_CONTENT))
        marginRow.addView(marginSeek, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        marginRow.addView(marginValue)
        card.addView(marginRow, UiKit.matchParams(this, 12))
        marginSeek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                marginValue.text = "$progress%"
                if (!ready || !fromUser) return
                cfg.marginScale = progress / 100f
                cfg.save(this@MainActivity)
                refreshPreview()
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })

        card.addView(UiKit.text(this, "背景色", 14f, UiKit.TEXT_PRIMARY), UiKit.matchParams(this, 14))
        val swatchRow = UiKit.row(this)
        for (color in listOf("#FFFFFF", "#FAF7F2", "#EFEFEF", "#141414")) {
            val swatch = View(this).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(android.graphics.Color.parseColor(color))
                    setStroke(UiKit.dp(this@MainActivity, 1), 0xFFC7C9CE.toInt())
                }
                layoutParams = LinearLayout.LayoutParams(
                    UiKit.dp(this@MainActivity, 34), UiKit.dp(this@MainActivity, 34)
                ).apply { marginEnd = UiKit.dp(this@MainActivity, 10) }
                setOnClickListener { setBackgroundValue(color) }
            }
            swatchRow.addView(swatch)
        }
        card.addView(swatchRow, UiKit.matchParams(this, 8))

        val hexRow = UiKit.row(this)
        bgHexEdit = EditText(this).apply {
            hint = "#RRGGBB"
            textSize = 14f
            inputType = InputType.TYPE_CLASS_TEXT
            setSingleLine(true)
        }
        val applyBg = UiKit.button(this, "应用")
        hexRow.addView(bgHexEdit, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        hexRow.addView(applyBg, LinearLayout.LayoutParams(UiKit.dp(this@MainActivity, 76), ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            marginStart = UiKit.dp(this@MainActivity, 8)
        })
        card.addView(hexRow, UiKit.matchParams(this, 8))
        applyBg.setOnClickListener {
            val value = bgHexEdit.text.toString().trim()
            if (!Regex("^#?[0-9a-fA-F]{6}$").matches(value)) {
                Toast.makeText(this, "请输入 #RRGGBB 格式的颜色", Toast.LENGTH_SHORT).show()
            } else {
                setBackgroundValue(if (value.startsWith("#")) value else "#$value")
            }
        }

        logoSwitch = Switch(this).apply {
            text = "显示品牌 Logo"
            textSize = 14f
            setTextColor(UiKit.TEXT_PRIMARY)
            isChecked = true
        }
        card.addView(logoSwitch, UiKit.matchParams(this, 16))
        logoSwitch.setOnCheckedChangeListener { _, checked ->
            if (!ready) return@setOnCheckedChangeListener
            cfg.showLogo = checked
            cfg.save(this)
            refreshPreview()
        }

        val styleRow = UiKit.row(this)
        styleRow.addView(UiKit.text(this, "Logo 风格", 14f, UiKit.TEXT_PRIMARY), LinearLayout.LayoutParams(UiKit.dp(this@MainActivity, 82), ViewGroup.LayoutParams.WRAP_CONTENT))
        logoStyleSpinner = spinner(listOf("彩色徽标", "简约字标"))
        styleRow.addView(logoStyleSpinner, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        card.addView(styleRow, UiKit.matchParams(this, 14))
        logoStyleSpinner.onItemSelectedListener = simpleListener { position ->
            if (!ready) return@simpleListener
            val style = if (position == 1) "simple" else "color"
            if (style == cfg.logoStyle) return@simpleListener
            cfg.logoStyle = style
            cfg.save(this)
            refreshPreview()
        }

        val logoSizeRow = UiKit.row(this)
        logoSizeRow.addView(UiKit.text(this, "Logo 尺寸", 14f, UiKit.TEXT_PRIMARY), LinearLayout.LayoutParams(UiKit.dp(this@MainActivity, 82), ViewGroup.LayoutParams.WRAP_CONTENT))
        logoScaleSeek = SeekBar(this).apply {
            min = 70
            max = 130
        }
        logoScaleValue = UiKit.text(this, "85%", 13f, UiKit.TEXT_SECONDARY).apply {
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
            minWidth = UiKit.dp(this@MainActivity, 48)
        }
        logoSizeRow.addView(logoScaleSeek, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        logoSizeRow.addView(logoScaleValue)
        card.addView(logoSizeRow, UiKit.matchParams(this, 10))
        logoScaleSeek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                logoScaleValue.text = "$progress%"
                if (!ready || !fromUser) return
                cfg.logoScale = progress / 100f
                cfg.save(this@MainActivity)
                refreshPreview()
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })

        val brandRow = UiKit.row(this)
        brandRow.addView(UiKit.text(this, "品牌", 14f, UiKit.TEXT_PRIMARY), LinearLayout.LayoutParams(UiKit.dp(this@MainActivity, 52), ViewGroup.LayoutParams.WRAP_CONTENT))
        brandSpinner = spinner(listOf("自动识别") + BrandDetector.OPTIONS.map { it.second })
        brandRow.addView(brandSpinner, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        card.addView(brandRow, UiKit.matchParams(this, 14))
        brandHint = UiKit.text(this, "选择照片后可手动指定品牌。", 12.5f, UiKit.TEXT_TERTIARY)
        card.addView(brandHint, UiKit.matchParams(this, 6))
        brandSpinner.onItemSelectedListener = simpleListener { position ->
            if (!ready || bindingBrand) return@simpleListener
            val item = currentItem() ?: return@simpleListener
            val key = if (position <= 0) "" else BrandDetector.OPTIONS[position - 1].first
            item.meta?.brandOverride = key
            updateBrandHint()
            refreshPreview()
        }

        val blurRow = UiKit.row(this)
        blurLabel = UiKit.text(this, "模糊量", 14f, UiKit.TEXT_PRIMARY)
        blurSeek = SeekBar(this).apply { max = 100 }
        blurValue = UiKit.text(this, "35%", 13f, UiKit.TEXT_SECONDARY).apply {
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
            minWidth = UiKit.dp(this@MainActivity, 48)
        }
        blurRow.addView(blurLabel, LinearLayout.LayoutParams(UiKit.dp(this@MainActivity, 66), ViewGroup.LayoutParams.WRAP_CONTENT))
        blurRow.addView(blurSeek, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        blurRow.addView(blurValue)
        card.addView(blurRow, UiKit.matchParams(this, 14))
        blurSeek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                blurValue.text = "$progress%"
                if (!ready || !fromUser) return
                cfg.blurAmount = progress
                cfg.save(this@MainActivity)
                refreshPreview()
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })

        val darkenRow = UiKit.row(this)
        darkenLabel = UiKit.text(this, "加暗量", 14f, UiKit.TEXT_PRIMARY)
        darkenSeek = SeekBar(this).apply { max = 100 }
        darkenValue = UiKit.text(this, "30%", 13f, UiKit.TEXT_SECONDARY).apply {
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
            minWidth = UiKit.dp(this@MainActivity, 48)
        }
        darkenRow.addView(darkenLabel, LinearLayout.LayoutParams(UiKit.dp(this@MainActivity, 66), ViewGroup.LayoutParams.WRAP_CONTENT))
        darkenRow.addView(darkenSeek, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        darkenRow.addView(darkenValue)
        card.addView(darkenRow, UiKit.matchParams(this, 8))
        darkenSeek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                darkenValue.text = "$progress%"
                if (!ready || !fromUser) return
                cfg.blurDarken = progress
                cfg.save(this@MainActivity)
                refreshPreview()
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })
        blurHint = UiKit.text(this, "仅「模糊背景」版式生效，背景始终取自当前照片。", 12f, UiKit.TEXT_TERTIARY)
        card.addView(blurHint, UiKit.matchParams(this, 6))
        return card
    }

    private fun buildFieldsCard(): LinearLayout {
        val card = UiKit.section(this, "显示字段")
        val keys = AppConfig.FIELD_KEYS
        var row = UiKit.row(this)
        for ((index, key) in keys.withIndex()) {
            if (index % 2 == 0) row = UiKit.row(this)
            val check = CheckBox(this).apply {
                text = AppConfig.FIELD_LABELS[key]
                textSize = 14f
                setTextColor(UiKit.TEXT_PRIMARY)
            }
            fieldChecks[key] = check
            row.addView(check, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            check.setOnCheckedChangeListener { _, checked ->
                if (!ready) return@setOnCheckedChangeListener
                cfg.fields[key] = checked
                updateLocationEnabled()
                cfg.save(this)
                if (key == "location" && checked) {
                    currentItem()?.let { maybeGeocode(it) }
                }
                refreshPreview()
            }
            if (index % 2 == 1 || index == keys.lastIndex) {
                card.addView(row, UiKit.matchParams(this, if (index < 2) 10 else 4))
            }
        }

        val locationRow = UiKit.row(this)
        locationRow.addView(UiKit.text(this, "位置显示", 14f, UiKit.TEXT_PRIMARY), LinearLayout.LayoutParams(UiKit.dp(this@MainActivity, 82), ViewGroup.LayoutParams.WRAP_CONTENT))
        locationSpinner = spinner(listOf("经纬度坐标", "逆地理编码（联网）"))
        locationRow.addView(locationSpinner, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        card.addView(locationRow, UiKit.matchParams(this, 14))
        locationSpinner.onItemSelectedListener = simpleListener { position ->
            if (!ready) return@simpleListener
            val mode = if (position == 1) "address" else "coords"
            if (mode == cfg.locationMode) return@simpleListener
            cfg.locationMode = mode
            cfg.save(this)
            currentItem()?.let { maybeGeocode(it) }
            refreshPreview()
        }

        val focalRow = UiKit.row(this)
        focalRow.addView(UiKit.text(this, "焦距显示", 14f, UiKit.TEXT_PRIMARY), LinearLayout.LayoutParams(UiKit.dp(this@MainActivity, 82), ViewGroup.LayoutParams.WRAP_CONTENT))
        focalSpinner = spinner(listOf("物理焦距", "物理 + 等效 135", "仅等效 135"))
        focalRow.addView(focalSpinner, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        card.addView(focalRow, UiKit.matchParams(this, 14))
        focalSpinner.onItemSelectedListener = simpleListener { position ->
            if (!ready) return@simpleListener
            val mode = AppConfig.FOCAL_MODES.getOrElse(position) { "physical" }
            if (mode == cfg.focalMode) return@simpleListener
            cfg.focalMode = mode
            cfg.save(this)
            refreshPreview()
        }
        card.addView(UiKit.text(
            this, "等效 135 优先读取 EXIF，缺失时按传感器参数推算，仍无法确定则只显示物理焦距。",
            12f, UiKit.TEXT_TERTIARY
        ), UiKit.matchParams(this, 6))

        val keyRow = UiKit.row(this)
        keyRow.addView(UiKit.text(this, "高德 Key", 14f, UiKit.TEXT_PRIMARY), LinearLayout.LayoutParams(UiKit.dp(this@MainActivity, 82), ViewGroup.LayoutParams.WRAP_CONTENT))
        amapEdit = EditText(this).apply {
            hint = "可选，填写后优先走高德"
            textSize = 14f
            inputType = InputType.TYPE_CLASS_TEXT
            setSingleLine(true)
            setText(cfg.amapKey)
        }
        keyRow.addView(amapEdit, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        card.addView(keyRow, UiKit.matchParams(this, 10))

        geocodeStatus = UiKit.text(this, "", 12f, UiKit.TEXT_TERTIARY).apply {
            maxLines = 3
            ellipsize = android.text.TextUtils.TruncateAt.END
            setPadding(0, UiKit.dp(this@MainActivity, 8), 0, 0)
        }
        card.addView(geocodeStatus, UiKit.matchParams(this, 2))
        amapEdit.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                if (!ready) return
                cfg.amapKey = s?.toString()?.trim().orEmpty()
                cfg.save(this@MainActivity)
            }
        })
        amapEdit.setOnFocusChangeListener { _, hasFocus ->
            if (!hasFocus && ready) {
                val key = amapEdit.text.toString().trim()
                if (key != lastAmapKey) {
                    lastAmapKey = key
                    for (item in photos) {
                        item.meta?.location = ""
                        item.geocodeStarted = false
                    }
                    currentItem()?.let { maybeGeocode(it) }
                    refreshPreview()
                }
            }
        }

        card.addView(UiKit.text(
            this,
            "默认用 OpenStreetMap（Photon 优先、Nominatim 备用）按原始 GPS 解析道路、门牌、区、市、省、国；填写高德开放平台「Web 服务」Key 后优先走高德，失败自动回退。",
            12f, UiKit.TEXT_TERTIARY
        ), UiKit.matchParams(this, 6))
        return card
    }

    private fun buildCopyrightCard(): LinearLayout {
        val card = UiKit.section(this, "版权信息")
        copyrightSummary = UiKit.text(this, "", 13f, UiKit.TEXT_SECONDARY)
        card.addView(copyrightSummary, UiKit.matchParams(this, 10))
        val edit = UiKit.button(this, "编辑版权信息…")
        card.addView(edit, UiKit.matchParams(this, 10))
        edit.setOnClickListener {
            startActivity(Intent(this, CopyrightActivity::class.java))
        }
        card.addView(UiKit.text(
            this, "开启「版权信息」字段后在边框显示；留空时自动回退到照片 EXIF。",
            12f, UiKit.TEXT_TERTIARY
        ), UiKit.matchParams(this, 6))
        return card
    }

    private fun buildExportCard(): LinearLayout {
        val card = UiKit.section(this, "导出")
        val qualityRow = UiKit.row(this)
        qualityRow.addView(UiKit.text(this, "JPEG 质量", 14f, UiKit.TEXT_PRIMARY), LinearLayout.LayoutParams(UiKit.dp(this@MainActivity, 76), ViewGroup.LayoutParams.WRAP_CONTENT))
        qualitySeek = SeekBar(this).apply {
            min = 70
            max = 100
        }
        qualityValue = UiKit.text(this, "95%", 13f, UiKit.TEXT_SECONDARY).apply {
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
            minWidth = UiKit.dp(this@MainActivity, 48)
        }
        qualityRow.addView(qualitySeek, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        qualityRow.addView(qualityValue)
        card.addView(qualityRow, UiKit.matchParams(this, 12))
        qualitySeek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                qualityValue.text = "$progress%"
                if (!ready) return
                cfg.quality = progress
                cfg.save(this@MainActivity)
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })
        card.addView(UiKit.text(
            this, "保持原分辨率 · 高质量 JPEG · 保留原始 EXIF",
            12.5f, UiKit.TEXT_TERTIARY
        ), UiKit.matchParams(this, 6))

        card.addView(UiKit.text(
            this, "导出按钮位于上方预览区，随时可直接导出，无需调整参数。",
            12.5f, UiKit.TEXT_TERTIARY
        ), UiKit.matchParams(this, 8))
        card.addView(UiKit.text(
            this,
            "Android 10+ 保存到相册 Pictures/PhotoBound；Android 8–9 授权后保存到公共图片目录，未授权时保存到应用图片目录。",
            12f, UiKit.TEXT_TERTIARY
        ), UiKit.matchParams(this, 8))
        return card
    }

    private fun spinner(items: List<String>): Spinner =
        Spinner(this).apply {
            adapter = ArrayAdapter(
                this@MainActivity,
                android.R.layout.simple_spinner_item,
                items
            ).apply { setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item) }
        }

    private fun simpleListener(onSelected: (Int) -> Unit) = object : android.widget.AdapterView.OnItemSelectedListener {
        override fun onItemSelected(parent: android.widget.AdapterView<*>?, view: View?, position: Int, id: Long) {
            onSelected(position)
        }
        override fun onNothingSelected(parent: android.widget.AdapterView<*>?) {}
    }

    // ------------------------------------------------------------------
    // config <-> UI
    // ------------------------------------------------------------------
    private fun bindConfigToUi() {
        templateSpinner.setSelection(Templates.IDS.indexOf(cfg.template).coerceAtLeast(0), false)
        templateDesc.text = Templates.descriptionOf(cfg.template)
        fontSpinner.setSelection(Fonts.FAMILY_IDS.indexOf(cfg.font).coerceAtLeast(0), false)
        marginSeek.progress = (cfg.marginScale * 100).roundToInt().coerceIn(50, 200)
        marginValue.text = "${marginSeek.progress}%"
        bgHexEdit.setText(cfg.background)
        logoSwitch.isChecked = cfg.showLogo
        logoStyleSpinner.setSelection(if (cfg.logoStyle == "simple") 1 else 0, false)
        logoScaleSeek.progress = (cfg.logoScale * 100).roundToInt().coerceIn(70, 130)
        logoScaleValue.text = "${logoScaleSeek.progress}%"
        blurSeek.progress = cfg.blurAmount
        blurValue.text = "${cfg.blurAmount}%"
        darkenSeek.progress = cfg.blurDarken
        darkenValue.text = "${cfg.blurDarken}%"
        for ((key, check) in fieldChecks) {
            check.isChecked = cfg.fields[key] == true
        }
        locationSpinner.setSelection(if (cfg.locationMode == "address") 1 else 0, false)
        focalSpinner.setSelection(AppConfig.FOCAL_MODES.indexOf(cfg.focalMode).coerceAtLeast(0), false)
        amapEdit.setText(cfg.amapKey)
        qualitySeek.progress = cfg.quality
        qualityValue.text = "${cfg.quality}%"
        updateLocationEnabled()
        updateBlurControls()
        updateBrandControls()
        updateCopyrightSummary()
        updatePhotoInfo()
    }

    private fun updateBlurControls() {
        val enabled = cfg.template == "blur"
        for (view in listOf(blurSeek, blurValue, blurLabel, darkenSeek, darkenValue, darkenLabel, blurHint)) {
            view.isEnabled = enabled
            view.alpha = if (enabled) 1f else 0.45f
        }
    }

    private fun updateLocationEnabled() {
        val enabled = fieldChecks["location"]?.isChecked == true
        locationSpinner.isEnabled = enabled
        locationSpinner.alpha = if (enabled) 1f else 0.45f
    }

    private fun updateBrandControls() {
        bindingBrand = true
        val item = currentItem()
        if (item == null) {
            brandSpinner.isEnabled = false
            brandSpinner.setSelection(0, false)
        } else {
            brandSpinner.isEnabled = true
            val override = item.meta?.brandOverride.orEmpty()
            val index = if (override.isEmpty()) 0 else {
                BrandDetector.OPTIONS.indexOfFirst { it.first == override }.let { if (it < 0) 0 else it + 1 }
            }
            brandSpinner.setSelection(index, false)
        }
        bindingBrand = false
        updateBrandHint()
    }

    private fun updateBrandHint() {
        val item = currentItem()
        if (item == null) {
            brandHint.text = "选择照片后可手动指定品牌。"
            return
        }
        val meta = item.meta
        val auto = meta?.autoBrandLabel?.ifEmpty { "未识别" } ?: "读取中…"
        val override = meta?.brandOverride.orEmpty()
        brandHint.text = if (override.isNotEmpty()) {
            "手动指定：${BrandDetector.LABELS[override] ?: override.uppercase()}（自动识别：$auto）"
        } else {
            "自动识别：$auto"
        }
    }

    private fun updateCopyrightSummary() {
        val artist = cfg.artist.trim()
        val copyright = cfg.copyright.trim()
        copyrightSummary.text = when {
            artist.isEmpty() && copyright.isEmpty() -> "未设置作者 / 版权，边框将使用照片 EXIF 内容。"
            else -> "作者：${artist.ifEmpty { "（使用 EXIF）" }}\n版权：${copyright.ifEmpty { "（使用 EXIF）" }}"
        }
    }

    private fun setBackgroundValue(value: String, refresh: Boolean = true) {
        val normalized = value.trim().let { if (it.startsWith("#")) it else "#$it" }.uppercase()
        cfg.background = normalized
        if (::bgHexEdit.isInitialized) bgHexEdit.setText(normalized)
        cfg.save(this)
        if (refresh && ready) refreshPreview()
    }

    // ------------------------------------------------------------------
    // photo list
    // ------------------------------------------------------------------
    private fun showImportDialog() {
        AlertDialog.Builder(this)
            .setTitle("添加照片")
            .setItems(arrayOf("从相册选择", "浏览文件")) { _, which ->
                when (which) {
                    0 -> launchGalleryPicker()
                    1 -> launchDocumentPicker()
                }
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun launchGalleryPicker() {
        try {
            startActivityForResult(PhotoImport.galleryIntent(), REQ_GALLERY)
        } catch (_: ActivityNotFoundException) {
            // Some devices ship without the photo picker; fall back to the old picker.
            try {
                startActivityForResult(PhotoImport.fallbackGalleryIntent(), REQ_GALLERY)
            } catch (_: ActivityNotFoundException) {
                Toast.makeText(this, "当前设备没有可用的相册选择器", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun launchDocumentPicker() {
        try {
            startActivityForResult(PhotoImport.documentIntent(), REQ_DOCUMENT)
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(this, "当前设备没有可用的文件选择器", Toast.LENGTH_SHORT).show()
        }
    }

    @Deprecated("Activity result is used to keep the app free of AndroidX dependencies.")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQ_GALLERY && requestCode != REQ_DOCUMENT) return
        if (resultCode != RESULT_OK) return
        val uris = PhotoImport.urisFromResult(data)
        if (uris.isNotEmpty()) importUris(uris)
    }

    internal fun importUris(uris: List<Uri>) {
        val existing = photos.map { it.uri.toString() }.toSet()
        val added = mutableListOf<PhotoItem>()
        for (uri in uris) {
            val key = uri.toString()
            if (key in existing) continue
            try {
                contentResolver.takePersistableUriPermission(
                    uri, Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            } catch (_: Exception) {
                // Some providers do not offer persistable grants.
            }
            val item = PhotoItem(uri, displayName(uri))
            photos.add(item)
            added.add(item)
        }
        if (added.isEmpty()) return
        if (currentIndex == -1) {
            selectPhoto(0)
        } else {
            updatePhotoInfo()
        }
        for (item in added) loadMeta(item)
        setExportButtonsEnabled(true)
    }

    private fun displayName(uri: Uri): String {
        try {
            contentResolver.query(
                uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (index >= 0) {
                        val value = cursor.getString(index)
                        if (!value.isNullOrBlank()) return value
                    }
                }
            }
        } catch (_: Exception) {
            // Fall back to the URI path.
        }
        return uri.lastPathSegment?.substringAfterLast('/')?.ifBlank { null } ?: "photo"
    }

    private fun showExifDialog() {
        val item = currentItem() ?: return
        val dialog = ProgressDialog(this).apply {
            setMessage("正在读取 EXIF…")
            setCancelable(true)
            show()
        }
        ioExecutor.execute {
            val meta = item.meta ?: ExifReader.read(this, item.uri)
            val rows = ExifReader.details(this, item.uri, meta)
            mainHandler.post {
                if (isFinishing) return@post
                dialog.dismiss()
                AlertDialog.Builder(this)
                    .setTitle("EXIF · ${item.displayName}")
                    .setMessage(rows.joinToString("\n") { "${it.first}：${it.second}" })
                    .setPositiveButton("关闭", null)
                    .show()
            }
        }
    }

    private fun loadMeta(item: PhotoItem) {
        ioExecutor.execute {
            val meta = ExifReader.read(this, item.uri)
            item.meta = meta
            mainHandler.post {
                if (currentItem() === item) {
                    updatePhotoInfo()
                    updateBrandControls()
                    maybeGeocode(item)
                    refreshPreview(0)
                }
            }
        }
    }

    private fun currentItem(): PhotoItem? =
        if (currentIndex in photos.indices) photos[currentIndex] else null

    private fun selectPhoto(index: Int) {
        if (photos.isEmpty()) {
            currentIndex = -1
            clearPreview()
            return
        }
        currentIndex = index.coerceIn(0, photos.size - 1)
        updatePhotoInfo()
        updateBrandControls()
        setExportButtonsEnabled(true)
        val item = currentItem()
        if (item != null && item.meta == null) {
            previewInfo.text = "正在读取照片信息…"
            loadMeta(item)
        } else {
            item?.let { maybeGeocode(it) }
            refreshPreview(0)
        }
    }

    private fun removeCurrent() {
        if (currentIndex !in photos.indices) return
        photos.removeAt(currentIndex)
        if (photos.isEmpty()) {
            currentIndex = -1
            clearPreview()
        } else {
            selectPhoto(min(currentIndex, photos.size - 1))
        }
    }

    private fun clearPhotos() {
        photos.clear()
        currentIndex = -1
        previewSources.evictAll()
        clearPreview()
        setExportButtonsEnabled(true)
    }

    private fun updatePhotoInfo() {
        if (!::indexText.isInitialized) return
        val item = currentItem()
        if (item == null) {
            indexText.text = "未选择照片"
            photoInfo.text = "未选择照片"
            updateGeocodeStatus()
            return
        }
        indexText.text = "${currentIndex + 1}/${photos.size} · ${item.displayName}"
        val meta = item.meta
        if (meta == null) {
            photoInfo.text = "正在读取照片信息…"
            updateGeocodeStatus()
            return
        }
        val bits = mutableListOf<String>()
        if (meta.width > 0 && meta.height > 0) bits.add("${meta.width} × ${meta.height}")
        if (meta.cameraDisplay.isNotEmpty()) bits.add(meta.cameraDisplay)
        if (meta.datetime.isNotEmpty()) bits.add(meta.datetime)
        if (meta.make.isEmpty() && meta.model.isEmpty()) bits.add("未检测到 EXIF")
        photoInfo.text = bits.joinToString("  ·  ")
        updateGeocodeStatus()
    }

    private fun clearPreview() {
        previewToken++
        mainHandler.removeCallbacks(previewDebounce)
        previewImage.setImageDrawable(null)
        currentPreview?.recycle()
        currentPreview = null
        previewInfo.text = "添加照片后在此预览 · 支持单张与批量"
        updatePhotoInfo()
        updateBrandControls()
        updateGeocodeStatus()
        setExportButtonsEnabled(true)
    }

    // ------------------------------------------------------------------
    // preview
    // ------------------------------------------------------------------
    private fun maybeGeocode(item: PhotoItem) {
        val meta = item.meta
        if (meta == null) {
            updateGeocodeStatus()
            return
        }
        if (cfg.fields["location"] != true || cfg.locationMode != "address") {
            updateGeocodeStatus()
            return
        }
        if (!meta.hasGps) {
            setGeocodeStatus("照片没有 GPS 信息，无法解析地址。", true)
            return
        }
        if (meta.location.isNotEmpty()) {
            setGeocodeStatus("已解析位置：${meta.location}")
            return
        }
        if (item.geocodeStarted) {
            setGeocodeStatus("正在解析位置…")
            return
        }
        val lat = meta.gpsLat ?: return
        val lon = meta.gpsLon ?: return
        item.geocodeStarted = true
        setGeocodeStatus("正在解析位置…（OpenStreetMap，超时会自动重试备用线路）")
        val key = cfg.amapKey
        geocodeExecutor.execute {
            val result = ReverseGeocoder.reverseDetailed(this, lat, lon, key)
            mainHandler.post {
                item.geocodeStarted = false
                if (result.label.isNotEmpty()) {
                    meta.location = result.label
                    if (currentItem() === item) {
                        if (cfg.fields["location"] == true && cfg.locationMode == "address") {
                            setGeocodeStatus("已解析位置（${result.source}）：${result.label}")
                        } else {
                            updateGeocodeStatus()
                        }
                        previewInfo.text = "已解析位置：${result.label}"
                        refreshPreview(0)
                    }
                } else if (currentItem() === item) {
                    val reason = result.error.ifBlank { "位置服务未返回地址" }
                    setGeocodeStatus("位置解析失败：$reason", true)
                    previewInfo.text = "位置解析失败：$reason"
                }
            }
        }
    }

    private fun updateGeocodeStatus() {
        if (!::geocodeStatus.isInitialized) return
        val item = currentItem()
        val meta = item?.meta
        when {
            cfg.fields["location"] != true ->
                setGeocodeStatus("位置字段未启用，边框不显示位置。")
            cfg.locationMode != "address" -> {
                val coords = meta?.coordsText().orEmpty()
                setGeocodeStatus(
                    if (coords.isNotEmpty()) "位置显示：$coords（经纬度坐标）"
                    else "位置显示：经纬度坐标"
                )
            }
            item == null -> setGeocodeStatus("添加照片后可解析地址。")
            meta == null -> setGeocodeStatus("正在读取照片信息…")
            item.geocodeStarted -> setGeocodeStatus("正在解析位置…")
            meta.location.isNotEmpty() -> setGeocodeStatus("已解析位置：${meta.location}")
            !meta.hasGps -> setGeocodeStatus("照片没有 GPS 信息，无法解析地址。", true)
            else -> setGeocodeStatus("尚未解析位置；可重新选择「逆地理编码」重试。")
        }
    }

    private fun setGeocodeStatus(message: String, error: Boolean = false) {
        if (!::geocodeStatus.isInitialized) return
        geocodeStatus.text = message
        geocodeStatus.setTextColor(
            if (error) 0xFFB42318.toInt() else UiKit.TEXT_TERTIARY
        )
    }

    // ------------------------------------------------------------------
    // preview
    // ------------------------------------------------------------------
    /**
     * Coalesces rapid configuration changes, invalidates older renders and
     * enqueues the latest one on a single background thread.
     */
    private fun refreshPreview(delayMs: Long = PREVIEW_DEBOUNCE_MS) {
        val item = currentItem()
        if (item == null) {
            clearPreview()
            return
        }
        if (item.meta == null) {
            loadMeta(item)
            return
        }
        previewToken++
        mainHandler.removeCallbacks(previewDebounce)
        if (delayMs <= 0L) {
            renderPreviewNow()
        } else {
            mainHandler.postDelayed(previewDebounce, delayMs)
        }
    }

    private fun renderPreviewNow() {
        val token = previewToken
        val item = currentItem() ?: return
        val meta = item.meta ?: return
        val snapshot = cfg.copyConfig()
        previewInfo.text = "正在生成预览…"
        previewExecutor.execute {
            if (isFinishing || token != previewToken) return@execute
            val key = item.uri.toString()
            val source = previewSources.get(key)
                ?: ImageLoader.loadPreview(this, item.uri, PREVIEW_LONG_EDGE)?.also {
                    previewSources.put(key, it)
                }
            if (source == null) {
                mainHandler.post {
                    if (token == previewToken) previewInfo.text = "无法读取这张照片"
                }
                return@execute
            }
            if (isFinishing || token != previewToken) return@execute
            val result = try {
                renderer.render(source, meta, snapshot)
            } catch (error: Throwable) {
                mainHandler.post {
                    if (token == previewToken) {
                        previewInfo.text = "预览生成失败：${error.message}"
                    }
                }
                return@execute
            }
            if (token != previewToken) {
                result.recycle()
                return@execute
            }
            mainHandler.post {
                if (token != previewToken || isFinishing) {
                    result.recycle()
                    return@post
                }
                previewImage.setImageBitmap(result)
                currentPreview?.recycle()
                currentPreview = result
                previewInfo.text =
                    "实时预览 · ${result.width} × ${result.height} · 导出保持原分辨率"
            }
        }
    }

    // ------------------------------------------------------------------
    // export
    // ------------------------------------------------------------------
    private fun requestExport(currentOnly: Boolean) {
        if (exporting) {
            Toast.makeText(this, "当前已有导出任务正在进行", Toast.LENGTH_SHORT).show()
            return
        }
        if (currentOnly && currentItem() == null) {
            Toast.makeText(this, "请先添加并选择一张照片", Toast.LENGTH_SHORT).show()
            return
        }
        if (!currentOnly && photos.isEmpty()) {
            Toast.makeText(this, "请先添加照片", Toast.LENGTH_SHORT).show()
            return
        }
        if (Build.VERSION.SDK_INT <= 28 &&
            checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            pendingExportCurrent = currentOnly
            requestPermissions(
                arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE), REQ_PERMISSION
            )
            return
        }
        doExport(currentOnly)
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_PERMISSION) {
            val pending = pendingExportCurrent
            pendingExportCurrent = null
            if (pending != null) doExport(pending)
        }
    }

    private fun doExport(currentOnly: Boolean) {
        val items = if (currentOnly) listOfNotNull(currentItem()) else photos.toList()
        if (items.isEmpty()) return
        val snapshot = cfg.copyConfig()
        exporting = true
        setExportButtonsEnabled(false)
        val dialog = ProgressDialog(this).apply {
            setTitle("PhotoBound 导出")
            setMessage("正在导出 0/${items.size}")
            setProgressStyle(ProgressDialog.STYLE_HORIZONTAL)
            max = items.size
            progress = 0
            isIndeterminate = false
            setCancelable(false)
            show()
        }
        progress = dialog
        exportExecutor.execute {
            var written = 0
            var lastPath = ""
            val errors = mutableListOf<String>()
            for ((index, item) in items.withIndex()) {
                var source: Bitmap? = null
                var canvas: Bitmap? = null
                try {
                    val meta = (item.meta ?: ExifReader.read(this, item.uri)).copy()
                    if (snapshot.fields["location"] == true &&
                        snapshot.locationMode == "address" &&
                        meta.hasGps && meta.location.isEmpty()
                    ) {
                        val location = ReverseGeocoder.reverse(
                            this, meta.gpsLat!!, meta.gpsLon!!, snapshot.amapKey
                        )
                        if (location.isNotEmpty()) {
                            meta.location = location
                            item.geocodeStarted = true
                            mainHandler.post { item.meta?.location = location }
                        }
                    }
                    val exif = ExportStore.extractExif(this, item.uri)
                    source = ImageLoader.load(this, item.uri, null)
                        ?: throw IllegalStateException("无法解码照片")
                    canvas = renderer.render(source, meta, snapshot)
                    val stem = item.displayName.substringBeforeLast('.', item.displayName)
                        .ifBlank { "photo" }
                    lastPath = ExportStore.saveJpeg(
                        this, canvas, "${stem}_${snapshot.template}", snapshot.quality, exif
                    )
                    written++
                } catch (error: Throwable) {
                    errors.add("${item.displayName}: ${error.message ?: error.javaClass.simpleName}")
                } finally {
                    canvas?.recycle()
                    source?.recycle()
                }
                val done = index + 1
                mainHandler.post {
                    if (!isFinishing) {
                        dialog.progress = done
                        dialog.setMessage("正在导出 $done/${items.size}")
                    }
                }
            }
            mainHandler.post {
                if (!isFinishing) {
                    dialog.dismiss()
                    exporting = false
                    setExportButtonsEnabled(true)
                    showExportResult(written, errors, lastPath)
                }
            }
        }
    }

    private fun setExportButtonsEnabled(enabled: Boolean) {
        if (!::exportCurrentButton.isInitialized || !::exportBatchButton.isInitialized) return
        val canCurrent = enabled && currentItem() != null
        val canBatch = enabled && photos.isNotEmpty()
        exportCurrentButton.isEnabled = canCurrent
        exportBatchButton.isEnabled = canBatch
        exportCurrentButton.alpha = if (canCurrent) 1f else 0.5f
        exportBatchButton.alpha = if (canBatch) 1f else 0.5f
        if (::exifButton.isInitialized) {
            val canExif = enabled && currentItem() != null
            exifButton.isEnabled = canExif
            exifButton.alpha = if (canExif) 1f else 0.5f
        }
    }

    private fun showExportResult(written: Int, errors: List<String>, lastPath: String) {
        val message = buildString {
            append("已导出 $written 张照片")
            if (lastPath.isNotEmpty()) {
                append("\n\n保存位置：\n")
                append(lastPath)
            }
            if (errors.isNotEmpty()) {
                append("\n\n以下照片导出失败：\n")
                append(errors.take(6).joinToString("\n"))
            }
        }
        AlertDialog.Builder(this)
            .setTitle(if (written > 0) "导出完成" else "导出失败")
            .setMessage(message)
            .setPositiveButton("好", null)
            .show()
    }

    // ------------------------------------------------------------------
    // lifecycle
    // ------------------------------------------------------------------
    override fun onResume() {
        super.onResume()
        if (!ready) return
        val latest = AppConfig.load(this)
        if (latest.artist != cfg.artist || latest.copyright != cfg.copyright ||
            latest.amapKey != cfg.amapKey
        ) {
            cfg.artist = latest.artist
            cfg.copyright = latest.copyright
            cfg.amapKey = latest.amapKey
            updateCopyrightSummary()
            refreshPreview()
        }
    }

    override fun onDestroy() {
        mainHandler.removeCallbacksAndMessages(null)
        if (isFinishing) {
            previewSources.evictAll()
            ioExecutor.shutdownNow()
            previewExecutor.shutdownNow()
            geocodeExecutor.shutdownNow()
            exportExecutor.shutdown()
        }
        super.onDestroy()
    }

    companion object {
        private const val REQ_GALLERY = 1001
        private const val REQ_PERMISSION = 1002
        private const val REQ_DOCUMENT = 1003
        private const val PREVIEW_LONG_EDGE = 1100
        private const val PREVIEW_DEBOUNCE_MS = 140L
    }
}
