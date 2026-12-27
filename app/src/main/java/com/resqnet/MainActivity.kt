package com.resqnet

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.resqnet.ui.navigation.PendingNavigation
import com.resqnet.ui.navigation.ResqRoot
import com.resqnet.ui.theme.ResqNetTheme
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        handleNavigationIntent(intent)
        setContent {
            ResqNetTheme {
                ResqRoot()
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleNavigationIntent(intent)
    }

    /** Opens the SOS detail screen when the user taps "View Emergency" on an SOS notification. */
    private fun handleNavigationIntent(intent: Intent?) {
        val alertId = intent?.getStringExtra(EXTRA_OPEN_SOS_ALERT_ID)?.trim().orEmpty()
        if (alertId.isNotEmpty()) {
            PendingNavigation.requestOpenSos(alertId)
            intent?.removeExtra(EXTRA_OPEN_SOS_ALERT_ID)
        }
    }

    companion object {
        const val EXTRA_OPEN_SOS_ALERT_ID = "com.resqnet.extra.OPEN_SOS_ALERT_ID"
    }
}
