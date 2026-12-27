package com.resqnet.ui.components

import androidx.compose.ui.graphics.Color
import com.resqnet.location.AccuracyBand
import com.resqnet.location.LocationFreshness
import com.resqnet.ui.theme.EmergencyRed
import com.resqnet.ui.theme.SafeGreen
import com.resqnet.ui.theme.TextMuted
import com.resqnet.ui.theme.WarningAmber

/** Colour for a freshness state: green only for a current fix, amber when recent or old, red when very old. */
fun freshnessColor(freshness: LocationFreshness): Color = when (freshness) {
    LocationFreshness.FRESH -> SafeGreen
    LocationFreshness.RECENT -> WarningAmber
    LocationFreshness.OLD -> WarningAmber
    LocationFreshness.VERY_OLD -> EmergencyRed
    LocationFreshness.UNKNOWN -> TextMuted
}

/** Colour for an accuracy band. Unknown accuracy is never drawn as good. */
fun accuracyColor(band: AccuracyBand): Color = when (band) {
    AccuracyBand.GOOD -> SafeGreen
    AccuracyBand.MODERATE -> WarningAmber
    AccuracyBand.POOR -> EmergencyRed
    AccuracyBand.UNKNOWN -> TextMuted
}
