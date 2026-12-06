package com.wlinus.photobound

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import kotlin.math.max
import kotlin.math.roundToInt

object ImageLoader {

    fun load(context: Context, uri: Uri, maxWidth: Int? = null): Bitmap? {
        return try {
            val bounds = ExifReader.decodeBounds(context, uri)
            var sample = 1
            if (maxWidth != null && bounds.first > maxWidth) {
                while (bounds.first / (sample * 2) >= maxWidth) sample *= 2
            }
            val options = BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            var bitmap = context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, options)
            } ?: return null

            val orientation = ExifReader.readOrientation(context, uri)
            bitmap = applyOrientation(bitmap, orientation)

            if (maxWidth != null && bitmap.width > maxWidth) {
                val height = max(1, (bitmap.height.toFloat() * maxWidth / bitmap.width).roundToInt())
                val scaled = Bitmap.createScaledBitmap(bitmap, maxWidth, height, true)
                if (scaled !== bitmap) bitmap.recycle()
                bitmap = scaled
            }
            bitmap
        } catch (_: OutOfMemoryError) {
            null
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Loads a bitmap whose longest edge is no larger than [maxLongEdge]. Used by
     * the interactive preview only; export still calls [load] with no limit.
     */
    fun loadPreview(context: Context, uri: Uri, maxLongEdge: Int = 1100): Bitmap? {
        if (maxLongEdge <= 0) return null
        return try {
            val bounds = ExifReader.decodeBounds(context, uri)
            var sample = 1
            val longEdge = max(bounds.first, bounds.second)
            if (longEdge > 0) {
                while (longEdge / (sample * 2) >= maxLongEdge) sample *= 2
            }
            val options = BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            var bitmap = context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, options)
            } ?: return null

            val orientation = ExifReader.readOrientation(context, uri)
            bitmap = applyOrientation(bitmap, orientation)

            val currentLongEdge = max(bitmap.width, bitmap.height)
            if (currentLongEdge > maxLongEdge) {
                val scale = maxLongEdge.toFloat() / currentLongEdge
                val width = max(1, (bitmap.width * scale).roundToInt())
                val height = max(1, (bitmap.height * scale).roundToInt())
                val scaled = Bitmap.createScaledBitmap(bitmap, width, height, true)
                if (scaled !== bitmap) bitmap.recycle()
                bitmap = scaled
            }
            bitmap
        } catch (_: OutOfMemoryError) {
            null
        } catch (_: Exception) {
            null
        }
    }

    fun applyOrientation(source: Bitmap, orientation: Int): Bitmap {
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.setScale(-1f, 1f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.setRotate(180f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.setScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrix.setRotate(90f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.setRotate(90f)
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrix.setRotate(270f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.setRotate(270f)
            else -> return source
        }
        return try {
            val rotated = Bitmap.createBitmap(
                source, 0, 0, source.width, source.height, matrix, true
            )
            if (rotated !== source) source.recycle()
            rotated
        } catch (_: OutOfMemoryError) {
            source
        } catch (_: Exception) {
            source
        }
    }
}
