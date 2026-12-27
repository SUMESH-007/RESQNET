package com.resqnet.permissions

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat

/**
 * Single source of truth for runtime permissions. Only permissions that a feature really needs are
 * requested, and each request is explained in the UI before it is made.
 */
object ResqPermissions {

    fun bluetoothPermissions(): List<String> = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        listOf(
            Manifest.permission.BLUETOOTH_SCAN,
            Manifest.permission.BLUETOOTH_CONNECT,
            Manifest.permission.BLUETOOTH_ADVERTISE
        )
    } else {
        listOf(
            Manifest.permission.BLUETOOTH,
            Manifest.permission.BLUETOOTH_ADMIN,
            Manifest.permission.ACCESS_FINE_LOCATION
        )
    }

    /**
     * Android 13 and later do not need location for Wi-Fi Direct: the manifest declares
     * NEARBY_WIFI_DEVICES with `neverForLocation`. Older versions do need location. Location is
     * requested separately for GPS coordinates, so refusing it no longer stops the mesh.
     */
    fun wifiDirectPermissions(): List<String> =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.CINNAMON_BUN) {
            // Android 17 (API 37) blocks local-network TCP/UDP by default; the Wi-Fi Direct
            // transport opens a TCP socket to the group owner's local address, so it needs this.
            listOf(
                Manifest.permission.NEARBY_WIFI_DEVICES,
                Manifest.permission.ACCESS_LOCAL_NETWORK
            )
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            listOf(Manifest.permission.NEARBY_WIFI_DEVICES)
        } else {
            listOf(Manifest.permission.ACCESS_FINE_LOCATION)
        }

    fun notificationPermissions(): List<String> = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        listOf(Manifest.permission.POST_NOTIFICATIONS)
    } else {
        emptyList()
    }

    /** Microphone, used only by the push-to-talk walkie-talkie while the button is held. */
    fun audioPermission(): String = Manifest.permission.RECORD_AUDIO

    fun hasAudioPermission(context: Context): Boolean = granted(context, audioPermission())

    fun locationPermissions(): List<String> = listOf(
        Manifest.permission.ACCESS_FINE_LOCATION,
        Manifest.permission.ACCESS_COARSE_LOCATION
    )

    fun meshPermissions(): List<String> =
        (bluetoothPermissions() + wifiDirectPermissions()).distinct()

    fun allRequestablePermissions(): List<String> =
        (meshPermissions() + locationPermissions() + notificationPermissions()).distinct()

    /** Permissions requested together when the walkie-talkie is opened. */
    fun walkieTalkiePermissions(): List<String> = listOf(audioPermission())

    fun granted(context: Context, permission: String): Boolean =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    fun hasBluetoothPermissions(context: Context): Boolean =
        bluetoothPermissions().all { granted(context, it) }

    fun hasWifiDirectPermissions(context: Context): Boolean =
        wifiDirectPermissions().all { granted(context, it) }

    fun hasLocationPermission(context: Context): Boolean =
        granted(context, Manifest.permission.ACCESS_FINE_LOCATION) ||
            granted(context, Manifest.permission.ACCESS_COARSE_LOCATION)

    fun canPostNotifications(context: Context): Boolean =
        notificationPermissions().all { granted(context, it) }

    fun missingMeshPermissions(context: Context): List<String> =
        meshPermissions().filterNot { granted(context, it) }

    /** Human-readable name used in the privacy screen. */
    fun label(permission: String): String = when (permission) {
        Manifest.permission.BLUETOOTH_SCAN -> "Nearby Bluetooth devices (scan)"
        Manifest.permission.BLUETOOTH_CONNECT -> "Bluetooth connections"
        Manifest.permission.BLUETOOTH_ADVERTISE -> "Bluetooth advertising"
        Manifest.permission.BLUETOOTH -> "Bluetooth (legacy)"
        Manifest.permission.BLUETOOTH_ADMIN -> "Bluetooth administration (legacy)"
        Manifest.permission.NEARBY_WIFI_DEVICES -> "Nearby Wi-Fi devices"
        Manifest.permission.ACCESS_LOCAL_NETWORK -> "Local network access"
        Manifest.permission.ACCESS_FINE_LOCATION -> "Precise location"
        Manifest.permission.ACCESS_COARSE_LOCATION -> "Approximate location"
        Manifest.permission.POST_NOTIFICATIONS -> "Notifications"
        Manifest.permission.RECORD_AUDIO -> "Microphone (walkie-talkie)"
        else -> permission.substringAfterLast('.')
    }

    fun rationale(permission: String): String = when (permission) {
        Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT,
        Manifest.permission.BLUETOOTH_ADVERTISE, Manifest.permission.BLUETOOTH,
        Manifest.permission.BLUETOOTH_ADMIN ->
            "Required to find other RESQNET devices and exchange messages over Bluetooth."

        Manifest.permission.NEARBY_WIFI_DEVICES, Manifest.permission.ACCESS_LOCAL_NETWORK,
        Manifest.permission.ACCESS_FINE_LOCATION ->
            "Required to form a Wi-Fi Direct group and open a local socket to other RESQNET devices. " +
                "Location is also used to attach GPS coordinates to SOS alerts."

        Manifest.permission.POST_NOTIFICATIONS ->
            "Shows incoming SOS alerts and keeps the mesh alive in the background."

        Manifest.permission.RECORD_AUDIO ->
            "Records your voice only while you hold the push-to-talk button."

        else -> "Required for this feature."
    }
}
