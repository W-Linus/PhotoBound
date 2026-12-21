package com.wlinus.photobound

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException

object ExportStore {

    fun extractExif(context: Context, uri: Uri): ByteArray? = try {
        context.contentResolver.openInputStream(uri)?.use { JpegExif.extractFromStream(it) }
    } catch (_: Exception) {
        null
    }

    fun saveJpeg(
        context: Context,
        bitmap: Bitmap,
        baseName: String,
        quality: Int,
        exifSegment: ByteArray?
    ): String {
        val compressed = ByteArrayOutputStream().use { output ->
            bitmap.compress(Bitmap.CompressFormat.JPEG, quality.coerceIn(70, 100), output)
            output.toByteArray()
        }
        val data = JpegExif.inject(compressed, JpegExif.withOrientation(exifSegment, 1))
        val fileName = "$baseName.jpg"
        return if (Build.VERSION.SDK_INT >= 29) {
            saveToMediaStore(context, fileName, data)
        } else {
            saveLegacy(context, fileName, data)
        }
    }

    private fun saveToMediaStore(context: Context, fileName: String, data: ByteArray): String {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/PhotoBound")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val collection = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val uri = resolver.insert(collection, values)
            ?: throw IOException("无法创建相册文件")
        try {
            resolver.openOutputStream(uri)?.use { it.write(data) }
                ?: throw IOException("无法写入相册文件")
            val done = ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }
            resolver.update(uri, done, null, null)
        } catch (error: Exception) {
            resolver.delete(uri, null, null)
            throw error
        }
        return "Pictures/PhotoBound/$fileName"
    }

    private fun saveLegacy(context: Context, fileName: String, data: ByteArray): String {
        val granted = context.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) ==
            PackageManager.PERMISSION_GRANTED
        if (granted) {
            try {
                val pictures = Environment.getExternalStoragePublicDirectory(
                    Environment.DIRECTORY_PICTURES
                )
                val directory = File(pictures, "PhotoBound")
                if (directory.mkdirs() || directory.isDirectory) {
                    val file = uniqueFile(directory, fileName)
                    file.writeBytes(data)
                    MediaScannerConnection.scanFile(
                        context, arrayOf(file.absolutePath), arrayOf("image/jpeg"), null
                    )
                    return file.absolutePath
                }
            } catch (_: Exception) {
                // Fall through to the app-specific directory.
            }
        }
        val base = context.getExternalFilesDir(Environment.DIRECTORY_PICTURES)
            ?: File(context.filesDir, "Pictures")
        val directory = File(base, "PhotoBound")
        directory.mkdirs()
        val file = uniqueFile(directory, fileName)
        file.writeBytes(data)
        return file.absolutePath
    }

    private fun uniqueFile(directory: File, fileName: String): File {
        val candidate = File(directory, fileName)
        if (!candidate.exists()) return candidate
        val stem = fileName.substringBeforeLast('.')
        val extension = fileName.substringAfterLast('.', "jpg")
        for (index in 2 until 1000) {
            val next = File(directory, "$stem ($index).$extension")
            if (!next.exists()) return next
        }
        return candidate
    }
}
