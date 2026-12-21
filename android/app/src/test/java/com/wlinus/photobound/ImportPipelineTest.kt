package com.wlinus.photobound

import android.app.Activity
import android.app.Application
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Bitmap.CompressFormat
import android.net.Uri
import android.os.Looper
import android.provider.MediaStore
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.ImageView
import android.widget.TextView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowAlertDialog
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ImportPipelineTest {

    @Test
    fun contentUriFromPickerImportsAndRendersPreview() {
        val app = RuntimeEnvironment.getApplication()
        val file = createJpeg(app)
        val uri = Uri.parse("content://com.wlinus.photobound.testimages/photo/1")
        // Mimic a picker result: every openInputStream call gets a fresh stream.
        shadowOf(app.contentResolver).registerInputStreamSupplier(uri) { FileInputStream(file) }

        assertEquals("content Uri 应能读取尺寸", 1200, ExifReader.decodeBounds(app, uri).first)
        assertNotNull("content Uri 应能读取 EXIF", ExifReader.read(app, uri))
        assertNotNull("content Uri 应能解码预览", ImageLoader.loadPreview(app, uri, 1100))

        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        activity.importUris(listOf(uri))

        val preview = findPreview(activity.window.decorView)
        assertNotNull("未找到预览图", preview)
        waitUntil("content:// 照片导入后未生成预览：${previewStatus(activity)}") {
            preview!!.drawable != null
        }
        assertNotNull(preview!!.drawable)
        assertEquals("content:// 照片应进入照片列表", "1/1 · 1", findIndexText(activity.window.decorView))
    }

    @Test
    fun addPhotoOffersGalleryAndDocumentEntries() {
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()

        addButton(activity).performClick()
        val dialog = ShadowAlertDialog.getLatestAlertDialog()
        assertNotNull("点击添加照片后未弹出选择菜单", dialog)
        val first = shadowOf(dialog)
        assertEquals("添加照片", first.title.toString())
        assertEquals(listOf("从相册选择", "浏览文件"), first.items?.map { it.toString() })

        first.clickOnItem(0)
        val gallery = shadowOf(activity as Activity).nextStartedActivityForResult
        assertNotNull("从相册选择未发起选择请求", gallery)
        assertEquals(MediaStore.ACTION_PICK_IMAGES, gallery.intent.action)

        addButton(activity).performClick()
        shadowOf(ShadowAlertDialog.getLatestAlertDialog()).clickOnItem(1)
        val document = shadowOf(activity as Activity).nextStartedActivityForResult
        assertNotNull("浏览文件未发起选择请求", document)
        assertEquals(Intent.ACTION_OPEN_DOCUMENT, document.intent.action)
    }

    @Test
    fun cancelledPickerIsSilentlyIgnored() {
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()

        val method = MainActivity::class.java.getDeclaredMethod(
            "onActivityResult",
            Int::class.javaPrimitiveType,
            Int::class.javaPrimitiveType,
            Intent::class.java
        )
        method.isAccessible = true
        method.invoke(activity, 1001, Activity.RESULT_CANCELED, null)

        shadowOf(Looper.getMainLooper()).idle()
        assertNull("取消选择后不应显示预览", findPreview(activity.window.decorView)?.drawable)
        assertEquals(
            "取消选择后仍应显示占位提示",
            "添加照片后在此预览 · 支持单张与批量",
            previewStatus(activity)
        )
    }

    @Test
    fun exifButtonOpensDetailsDialog() {
        val app = RuntimeEnvironment.getApplication()
        val file = createJpeg(app)
        val uri = Uri.parse("content://com.wlinus.photobound.testimages/photo/2")
        shadowOf(app.contentResolver).registerInputStreamSupplier(uri) { FileInputStream(file) }

        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        activity.importUris(listOf(uri))
        waitUntil("查看 EXIF 按钮未启用") {
            findButton(activity.window.decorView, "查看 EXIF")?.isEnabled == true
        }
        findButton(activity.window.decorView, "查看 EXIF")!!.performClick()
        waitUntil("EXIF 详情弹窗未出现") {
            val latest = ShadowAlertDialog.getLatestAlertDialog()
            latest != null && shadowOf(latest).title?.toString()?.startsWith("EXIF") == true
        }
        val dialog = ShadowAlertDialog.getLatestAlertDialog()!!
        val message = shadowOf(dialog).message?.toString().orEmpty()
        assertTrue("EXIF 弹窗缺少相机字段：$message", message.contains("相机"))
        assertTrue("EXIF 弹窗缺少快门次数：$message", message.contains("快门次数"))
        assertTrue(
            "无 MakerNotes 时应明确说明：$message",
            message.contains("未检测到 MakerNotes")
        )
    }

    private fun createJpeg(app: Application): File {
        val file = File(app.cacheDir, "picker-gallery.jpg")
        val bitmap = Bitmap.createBitmap(1200, 900, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(0xFF2F6F8F.toInt())
        try {
            FileOutputStream(file).use {
                assertTrue(bitmap.compress(CompressFormat.JPEG, 90, it))
            }
        } finally {
            bitmap.recycle()
        }
        return file
    }

    private fun previewStatus(activity: MainActivity): String {
        return try {
            val field = MainActivity::class.java.getDeclaredField("previewInfo")
            field.isAccessible = true
            (field.get(activity) as TextView).text?.toString() ?: ""
        } catch (error: Exception) {
            "unknown"
        }
    }

    private fun addButton(activity: Activity): Button {
        val button = findButton(activity.window.decorView, "添加照片")
        assertNotNull("未找到添加照片按钮", button)
        return button!!
    }

    private fun waitUntil(message: String, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 10_000
        while (System.currentTimeMillis() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            if (condition()) return
            Thread.sleep(20)
        }
        throw AssertionError(message)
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
        if (root is Button && root.text?.toString()?.contains(text) == true) return root
        if (root is ViewGroup) {
            for (index in 0 until root.childCount) {
                findButton(root.getChildAt(index), text)?.let { return it }
            }
        }
        return null
    }

    private fun findIndexText(root: View): String? {
        if (root is TextView && root !is Button && root.text?.toString()?.startsWith("1/1") == true) {
            return root.text.toString()
        }
        if (root is ViewGroup) {
            for (index in 0 until root.childCount) {
                findIndexText(root.getChildAt(index))?.let { return it }
            }
        }
        return null
    }
}
