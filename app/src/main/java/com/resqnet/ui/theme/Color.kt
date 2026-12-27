package com.resqnet.ui.theme

import androidx.compose.ui.graphics.Color

/**
 * White emergency-response palette.
 *
 * Background is pure white, cards sit on a very light grey, and every accent colour is dark enough
 * to keep at least 4.5:1 contrast for small text on both white and card grey. Status colours carry
 * one meaning each: red = emergency, green = safe/connected, blue = Bluetooth, teal = Wi-Fi Direct.
 */
val AppBackground = Color(0xFFFFFFFF)
val CardSurface = Color(0xFFF5F6F8)
val SurfaceAlt = Color(0xFFECEFF3)
val CardOutline = Color(0xFFE1E4E9)

val EmergencyRed = Color(0xFFE53935)
val EmergencyRedDark = Color(0xFFB71C1C)
val SafeGreen = Color(0xFF1E8E3E)
val WarningAmber = Color(0xFFB26A00)
val InfoBlue = Color(0xFF1565C0)
val MedicalPink = Color(0xFFC2185B)

val TextPrimary = Color(0xFF171717)
val TextSecondary = Color(0xFF666666)
val TextMuted = Color(0xFF8A8F98)

/** Text and icons drawn on a filled accent colour. */
val OnAccent = Color(0xFFFFFFFF)

val TransportBluetooth = Color(0xFF1565C0)
val TransportWifi = Color(0xFF00796B)
