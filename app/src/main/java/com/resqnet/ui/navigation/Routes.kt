package com.resqnet.ui.navigation

import com.resqnet.location.LocationTarget

/** Single place for every navigation route used by the app. */
object Routes {
    const val HOME = "home"
    const val CHATS = "chats"
    const val CHAT = "chat/{peerId}"
    const val DEVICES = "devices"
    const val BLUETOOTH = "bluetooth"
    const val WIFI_DIRECT = "wifi-direct"
    const val MESH = "mesh"
    const val RESCUE = "rescue"
    const val PROFILE = "profile"
    const val SETTINGS = "settings"
    const val SOS = "sos"
    const val SOS_CATEGORIES = "sos/categories"
    const val SOS_HISTORY = "sos-history"
    const val SOS_ALERT = "sos-alert/{alertId}"
    const val BROADCAST = "broadcast"
    const val SAFETY = "safety"
    const val MAP = "map"
    const val OFFLINE_MAPS = "offline-maps"
    const val WALKIE_TALKIE = "walkie-talkie"

    /**
     * Full-screen view of one shared position. Every value is optional in the route, so a malformed
     * or restored link opens the screen and reports that the coordinates are unavailable instead of
     * failing to match any destination.
     */
    const val LOCATION = "location?lat={lat}&lon={lon}&acc={acc}&fix={fix}&owner={owner}" +
        "&source={source}&stale={stale}&eid={eid}"
    const val NOTIFICATIONS = "notifications"
    const val PRIVACY = "privacy"
    const val ABOUT = "about"

    /**
     * A device id goes into a path segment, so it is encoded: an id that contains a reserved
     * character can no longer break the route and crash the navigation call.
     */
    fun chat(peerId: String): String = "chat/${android.net.Uri.encode(peerId)}"

    /** Route to the full-screen map for one reported position. */
    fun location(target: LocationTarget): String = "location?${target.toRouteQuery()}"

    /** Route to one SOS alert detail, used by the emergency notification action. */
    fun sosAlert(alertId: String): String = "sos-alert/${android.net.Uri.encode(alertId)}"
}
