package com.resqnet.core

import android.content.Context
import android.os.Build
import android.util.Log
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Records the last uncaught exception to a plain text file on this device.
 *
 * Physical phones are not always attached to a computer, so a crash that only happens on one model
 * used to leave no evidence. This handler keeps the full stack trace in a file the user can send,
 * and still passes the crash to the system handler, so nothing is hidden or swallowed.
 *
 * The file lives in the app's own external files directory:
 *   Android/data/<package>/files/diagnostics/last-crash.txt
 */
object CrashReporter {

    private const val TAG = "ResqNetCrash"
    private const val DIRECTORY = "diagnostics"
    private const val FILE_NAME = "last-crash.txt"

    fun install(context: Context) {
        val app = context.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        runCatching {
            Thread.setDefaultUncaughtExceptionHandler { thread, error ->
                runCatching { write(app, thread, error) }
                previous?.uncaughtException(thread, error)
            }
        }
    }

    /** The last recorded report, or null when this installation has not crashed. */
    fun lastReport(context: Context): String? = runCatching {
        val file = file(context)
        if (file.isFile) file.readText().ifBlank { null } else null
    }.getOrNull()

    fun clear(context: Context) {
        runCatching { file(context).delete() }
    }

    private fun file(context: Context): File {
        val base = context.getExternalFilesDir(null) ?: context.filesDir
        return File(File(base, DIRECTORY), FILE_NAME)
    }

    private fun write(context: Context, thread: Thread, error: Throwable) {
        val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
        val text = buildString {
            appendLine("RESQNET crash report")
            appendLine("time: $stamp")
            appendLine("app: ${context.packageName}")
            appendLine("android: ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
            appendLine("device: ${Build.MANUFACTURER} ${Build.MODEL}")
            appendLine("thread: ${thread.name}")
            appendLine()
            appendLine(Log.getStackTraceString(error))
        }
        val target = file(context)
        target.parentFile?.mkdirs()
        target.writeText(text)
        Log.e(TAG, "Uncaught exception recorded to ${target.absolutePath}", error)
    }
}
