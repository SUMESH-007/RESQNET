package com.resqnet.location

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast

/**
 * Small platform actions for a set of coordinates.
 *
 * Copying works fully offline. "Open in another map" only hands the coordinates to an app that is
 * already installed; RESQNET does not add an internet map of its own, and it never substitutes
 * different coordinates.
 */
object LocationActions {

    /** Clipboard text: the exact reported pair, six decimals, plus the label. */
    fun coordinatesText(latitude: Double, longitude: Double, label: String? = null): String {
        val pair = String.format(java.util.Locale.US, "%.6f, %.6f", latitude, longitude)
        val clean = label?.trim().orEmpty()
        return if (clean.isEmpty()) pair else "$clean: $pair"
    }

    /** Copies coordinates to the clipboard. Returns false when the clipboard is not available. */
    fun copyCoordinates(context: Context, text: String): Boolean {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            ?: return false
        return runCatching {
            clipboard.setPrimaryClip(ClipData.newPlainText("RESQNET coordinates", text))
            Toast.makeText(context, "Coordinates copied", Toast.LENGTH_SHORT).show()
            true
        }.getOrDefault(false)
    }

    /**
     * Opens the coordinates in an installed map application.
     *
     * Returns false when no app accepted the coordinates, so the UI can say so instead of leaving
     * the tap doing nothing. No web fallback is used: that would need internet.
     */
    fun openInMapApp(context: Context, latitude: Double, longitude: Double, label: String): Boolean {
        if (!GeoMath.isValid(latitude, longitude)) return false
        val query = "$latitude,$longitude(${Uri.encode(label.ifBlank { "RESQNET location" })})"
        val candidates = listOf(
            Uri.parse("geo:$latitude,$longitude?q=$query"),
            Uri.parse("geo:0,0?q=$query")
        )
        for (uri in candidates) {
            val intent = Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            val resolves = runCatching {
                context.packageManager.queryIntentActivities(intent, 0).isNotEmpty()
            }.getOrDefault(false)
            if (!resolves) continue
            val opened = runCatching { context.startActivity(intent) }.isSuccess
            if (opened) return true
        }
        return false
    }
}
