package com.resqnet.map.offline

import android.content.Context
import android.os.StatFs
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/** Where map packs live, and how much space they use. */
data class MapStorageStats(
    val totalBytes: Long,
    val usedByPacksBytes: Long,
    val freeBytes: Long
) {
    fun totalText(): String = formatBytes(totalBytes)
    fun usedText(): String = formatBytes(usedByPacksBytes)
    fun freeText(): String = formatBytes(freeBytes)

    companion object {
        fun formatBytes(bytes: Long): String {
            if (bytes <= 0L) return "0 MB"
            val megabytes = bytes / (1024.0 * 1024.0)
            return when {
                megabytes < 1.0 -> "less than 1 MB"
                megabytes < 1024.0 -> String.format(java.util.Locale.US, "%.1f MB", megabytes)
                else -> String.format(java.util.Locale.US, "%.2f GB", megabytes / 1024.0)
            }
        }
    }
}

/**
 * File storage for offline map packs.
 *
 * The files live in app-specific external storage (`Android/data/<package>/files/map_packs`), which
 * needs no storage permission and is removed when the app is uninstalled. They are deliberately
 * outside the encrypted SQLCipher chat database: map tiles are public map data, and large blobs do
 * not belong in a message database.
 */
@Singleton
class MapPackStorage @Inject constructor(
    @ApplicationContext context: Context
) {
    /** Prefers external app storage, falls back to internal storage on unusual devices. */
    val directory: File = run {
        val external = context.getExternalFilesDir(null)
        val base = external ?: context.filesDir
        File(base, "map_packs").apply { if (!exists()) mkdirs() }
    }

    fun packFile(fileName: String): File = File(directory, fileName)

    fun partFile(fileName: String): File = File(directory, "$fileName.part")

    /** Every finished pack file, readable by osmdroid. Corrupt or partial files are not returned. */
    fun installedFiles(): List<File> = runCatching {
        directory.listFiles()
            ?.filter { it.isFile && it.name.endsWith(".mbtiles", ignoreCase = true) && it.length() > 0 }
            ?.sortedBy { it.name }
            .orEmpty()
    }.getOrDefault(emptyList())

    fun storageStats(usedBytes: Long): MapStorageStats {
        val total: Long
        val free: Long
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.JELLY_BEAN_MR2) {
            val stat = StatFs(directory.path)
            total = stat.blockCountLong * stat.blockSizeLong
            free = stat.availableBlocksLong * stat.blockSizeLong
        } else {
            @Suppress("DEPRECATION")
            val stat = StatFs(directory.path)
            @Suppress("DEPRECATION")
            total = stat.blockCount.toLong() * stat.blockSize.toLong()
            @Suppress("DEPRECATION")
            free = stat.availableBlocks.toLong() * stat.blockSize.toLong()
        }
        return MapStorageStats(
            totalBytes = total,
            usedByPacksBytes = usedBytes,
            freeBytes = free
        )
    }

    /** Deletes both the finished file and any partial file. Never touches anything outside the directory. */
    fun deleteFiles(fileName: String): Boolean {
        val safe = File(directory, File(fileName).name)
        if (safe.parentFile != directory) return false
        var removed = true
        if (safe.exists() && !safe.delete()) removed = false
        val part = partFile(safe.name)
        if (part.exists() && !part.delete()) removed = false
        return removed
    }

    /** Deletes partial files that no map pack record points at any more. */
    fun removeOrphanParts(knownNames: Set<String>) {
        runCatching {
            directory.listFiles()
                ?.filter { it.isFile && it.name.endsWith(".part") }
                ?.forEach { part ->
                    val owner = part.name.removeSuffix(".part")
                    if (owner !in knownNames) part.delete()
                }
        }
    }
}
