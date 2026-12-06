package com.wlinus.photobound

import android.content.ClipData
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.MediaStore

/**
 * Builds the two supported import entry points and normalizes their results.
 * Photo Picker is used from Android 13 (API 33); older devices use the
 * system content picker. The document picker (SAF) is kept separately.
 */
object PhotoImport {

    fun galleryIntent(): Intent = galleryIntent(Build.VERSION.SDK_INT)

    internal fun galleryIntent(sdk: Int): Intent =
        if (sdk >= 33) photoPickerIntent() else fallbackGalleryIntent()

    fun photoPickerIntent(): Intent = Intent(MediaStore.ACTION_PICK_IMAGES).apply {
        type = "image/*"
        putExtra(MediaStore.EXTRA_PICK_IMAGES_MAX, 100)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }

    fun fallbackGalleryIntent(): Intent = Intent(Intent.ACTION_GET_CONTENT).apply {
        addCategory(Intent.CATEGORY_OPENABLE)
        type = "image/*"
        putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }

    fun documentIntent(): Intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
        addCategory(Intent.CATEGORY_OPENABLE)
        type = "image/*"
        putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
        addFlags(
            Intent.FLAG_GRANT_READ_URI_PERMISSION or
                Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION
        )
    }

    fun urisFromResult(data: Intent?): List<Uri> {
        if (data == null) return emptyList()
        val result = mutableListOf<Uri>()
        val clip = data.clipData
        if (clip != null) {
            for (index in 0 until clip.itemCount) {
                clip.getItemAt(index)?.uri?.let { result.add(it) }
            }
        } else {
            data.data?.let { result.add(it) }
        }
        return result.distinct()
    }
}
