package com.wlinus.photobound

import android.graphics.Bitmap
import android.net.Uri
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.ImageView
import android.widget.ScrollView
import android.widget.TextView
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream
import kotlin.math.max
import org.junit.Assume.assumeTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PreviewPipelineTest {

    @Test
    fun previewLongEdgeIsAtMost1100() {
        val app = org.robolectric.RuntimeEnvironment.getApplication()
        val file = File(app.cacheDir, "preview-scale-source.jpg")
        val source = Bitmap.createBitmap(2000, 1200, Bitmap.Config.ARGB_8888)
        source.eraseColor(0xFF204060.toInt())
        try {
            FileOutputStream(file).use {
                assertTrue(source.compress(Bitmap.CompressFormat.JPEG, 90, it))
            }
            val loaded = ImageLoader.loadPreview(app, Uri.fromFile(file), 1100)
            assertNotNull(loaded)
            val scaled = loaded ?: error("preview decode failed")
            try {
                assertTrue(max(scaled.width, scaled.height) <= 1100)
                assertTrue(max(scaled.width, scaled.height) >= 1000)
            } finally {
                scaled.recycle()
            }
        } finally {
            source.recycle()
            file.delete()
        }
    }

    @Test
    fun measurePreviewLoadAndCachedRender() {
        assumeTrue(System.getProperty("photobound.samples") == "true")
        val sourceFile = File("E:/PhotoBound/PHG_0200.JPG")
        assumeTrue(sourceFile.isFile)
        val app = org.robolectric.RuntimeEnvironment.getApplication()
        val uri = Uri.fromFile(sourceFile)

        val loadStart = System.nanoTime()
        val preview = ImageLoader.loadPreview(app, uri, 1100) ?: error("preview decode failed")
        val previewWidth = preview.width
        val previewHeight = preview.height
        val loadMs = (System.nanoTime() - loadStart) / 1_000_000
        val meta = ExifReader.read(app, uri)
        val cfg = AppConfig(
            template = "classic", font = "Barlow", showLogo = true, logoStyle = "color",
            fields = AppConfig.defaultFields().apply { for (key in AppConfig.FIELD_KEYS) put(key, true) }
        )
        val renderer = Renderer(app.assets)
        val times = mutableListOf<Long>()
        try {
            repeat(3) {
                val start = System.nanoTime()
                val output = renderer.render(preview, meta, cfg)
                times.add((System.nanoTime() - start) / 1_000_000)
                output.recycle()
            }
        } finally {
            preview.recycle()
        }
        println(
            "PREVIEW_PERF source=${previewWidth}x${previewHeight} " +
                "loadMs=$loadMs renderMs=${times.joinToString(",")}"
        )
    }

    @Test
    fun fixedPreviewAndExportButtonStayOutsideScroll() {
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        val decor = activity.window.decorView
        val preview = findPreview(decor)
        assertNotNull("未找到固定预览图", preview)
        val scroll = findFirst(decor, ScrollView::class.java)
        assertNotNull("未找到参数滚动区", scroll)
        assertFalse("预览图不应位于参数 ScrollView 内", isDescendant(preview!!, scroll!!))

        val export = findButton(decor, "导出当前")
        assertNotNull("未找到上方导出按钮", export)
        assertFalse("导出按钮不应位于参数 ScrollView 内", isDescendant(export!!, scroll))

        val template = findText(decor, "版式")
        assertNotNull("未找到版式设置", template)
        assertTrue("版式设置应位于滚动区", isDescendant(template!!, scroll))
    }

    private fun findPreview(root: View): ImageView? {
        if (root is ImageView && root.contentDescription == "预览图") return root
        if (root is ViewGroup) {
            for (index in 0 until root.childCount) {
                findPreview(root.getChildAt(index))?.let { return it }
            }
        }
        return null
    }

    private fun findButton(root: View, text: String): Button? {
        if (root is Button && root.text?.toString() == text) return root
        if (root is ViewGroup) {
            for (index in 0 until root.childCount) {
                findButton(root.getChildAt(index), text)?.let { return it }
            }
        }
        return null
    }

    private fun findText(root: View, text: String): TextView? {
        if (root is TextView && root !is Button && root.text?.toString() == text) return root
        if (root is ViewGroup) {
            for (index in 0 until root.childCount) {
                findText(root.getChildAt(index), text)?.let { return it }
            }
        }
        return null
    }

    private fun <T : View> findFirst(root: View, type: Class<T>): T? {
        if (type.isInstance(root)) return type.cast(root)
        if (root is ViewGroup) {
            for (index in 0 until root.childCount) {
                findFirst(root.getChildAt(index), type)?.let { return it }
            }
        }
        return null
    }

    private fun isDescendant(view: View, ancestor: View): Boolean {
        var parent = view.parent
        while (parent is View) {
            if (parent === ancestor) return true
            parent = parent.parent
        }
        return false
    }
}
