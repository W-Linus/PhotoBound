package com.wlinus.photobound

import android.content.ClipData
import android.content.Intent
import android.net.Uri
import android.provider.MediaStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PhotoImportTest {

    @Test
    fun galleryUsesPhotoPickerOnAndroid13() {
        val intent = PhotoImport.galleryIntent(33)
        assertEquals(MediaStore.ACTION_PICK_IMAGES, intent.action)
        assertEquals("image/*", intent.type)
        assertEquals(100, intent.getIntExtra(MediaStore.EXTRA_PICK_IMAGES_MAX, 0))
    }

    @Test
    fun galleryFallsBackToGetContentBeforeAndroid13() {
        val intent = PhotoImport.galleryIntent(32)
        assertEquals(Intent.ACTION_GET_CONTENT, intent.action)
        assertEquals("image/*", intent.type)
        assertTrue(intent.hasCategory(Intent.CATEGORY_OPENABLE))
        assertTrue(intent.getBooleanExtra(Intent.EXTRA_ALLOW_MULTIPLE, false))
    }

    @Test
    fun documentEntryKeepsSafPicker() {
        val intent = PhotoImport.documentIntent()
        assertEquals(Intent.ACTION_OPEN_DOCUMENT, intent.action)
        assertEquals("image/*", intent.type)
        assertTrue(intent.hasCategory(Intent.CATEGORY_OPENABLE))
        assertTrue(intent.getBooleanExtra(Intent.EXTRA_ALLOW_MULTIPLE, false))
        assertTrue(
            intent.flags and Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION != 0
        )
    }

    @Test
    fun clipDataYieldsAllSelectedUris() {
        val first = Uri.parse("content://media/picker/0/1")
        val second = Uri.parse("content://media/picker/0/2")
        val clip = ClipData.newRawUri("first", first).apply {
            addItem(ClipData.Item(second))
        }
        val data = Intent().apply { clipData = clip }

        assertEquals(listOf(first, second), PhotoImport.urisFromResult(data))
    }

    @Test
    fun singleDataUriIsResolved() {
        val uri = Uri.parse("content://media/picker/0/9")
        val data = Intent().apply { this.data = uri }
        assertEquals(listOf(uri), PhotoImport.urisFromResult(data))
    }

    @Test
    fun cancelledResultYieldsNoUris() {
        assertTrue(PhotoImport.urisFromResult(null).isEmpty())
        assertTrue(PhotoImport.urisFromResult(Intent()).isEmpty())
    }
}
