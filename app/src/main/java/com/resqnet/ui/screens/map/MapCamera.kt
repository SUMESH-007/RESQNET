package com.resqnet.ui.screens.map

/**
 * Keeps the map camera under control.
 *
 * The map used to call `setCenter()` on every recomposition while staying at a world-level zoom, so
 * it never settled on the device's own position and the user could not pan. This helper focuses a
 * new fix exactly once, then leaves the camera alone until another fix arrives or the user asks for
 * the position again with [reset].
 */
class MapCamera {

    private var focusedKey: String? = null

    /** The point to move to when this fix has not been focused yet, otherwise null. */
    fun focusFor(latitude: Double, longitude: Double, timestamp: Long): Pair<Double, Double>? {
        val key = "$latitude,$longitude,$timestamp"
        if (key == focusedKey) return null
        focusedKey = key
        return latitude to longitude
    }

    fun reset() {
        focusedKey = null
    }
}
