package com.resqnet.utilities

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Log
import java.io.File
import java.io.FileOutputStream

/**
 * Copies a user-picked profile image into app-private storage and decodes it for display.
 * Storing a local copy avoids holding a content:// permission and keeps the photo out of the
 * shared gallery.
 */
object ProfilePhotoStore {

    fun copyToInternal(context: Context, uri: Uri): String? = runCatching {
        val bitmap = context.contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream)
        } ?: return null

        val scaled = scaleDown(bitmap)
        val target = File(context.filesDir, "profile_photo_${System.currentTimeMillis()}.jpg")
        FileOutputStream(target).use { out ->
            scaled.compress(Bitmap.CompressFormat.JPEG, 88, out)
        }
        if (scaled !== bitmap) scaled.recycle()
        target.absolutePath
    }.onFailure { Log.w("ProfilePhotoStore", "Photo import failed: ${it.javaClass.simpleName}") }
        .getOrNull()

    fun load(path: String?): Bitmap? {
        if (path.isNullOrBlank()) return null
        return runCatching {
            if (!File(path).exists()) null else BitmapFactory.decodeFile(path)
        }.getOrNull()
    }

    fun delete(path: String?) {
        if (path.isNullOrBlank()) return
        runCatching { File(path).delete() }
    }

    private fun scaleDown(bitmap: Bitmap, maxDimension: Int = 512): Bitmap {
        val largest = maxOf(bitmap.width, bitmap.height)
        if (largest <= maxDimension) return bitmap
        val ratio = maxDimension.toFloat() / largest
        return Bitmap.createScaledBitmap(
            bitmap,
            (bitmap.width * ratio).toInt().coerceAtLeast(1),
            (bitmap.height * ratio).toInt().coerceAtLeast(1),
            true
        )
    }
}
