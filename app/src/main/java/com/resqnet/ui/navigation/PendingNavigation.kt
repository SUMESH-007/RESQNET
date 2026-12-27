package com.resqnet.ui.navigation

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * One-shot navigation request from a notification tap to a screen inside the app.
 * MainActivity fills it from the intent; MainShell consumes it once the user is logged in.
 */
object PendingNavigation {
    private val _openSosAlertId = MutableStateFlow<String?>(null)
    val openSosAlertId: StateFlow<String?> = _openSosAlertId.asStateFlow()

    fun requestOpenSos(alertId: String) {
        if (alertId.isNotBlank()) _openSosAlertId.value = alertId.trim()
    }

    fun consumeOpenSos() {
        _openSosAlertId.value = null
    }
}
