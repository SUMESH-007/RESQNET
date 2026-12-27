package com.resqnet.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import com.resqnet.core.TimeUtil
import com.resqnet.data.database.entity.SosAlertEntity
import com.resqnet.notifications.RescueNotifier
import com.resqnet.notifications.SosAlertRules
import com.resqnet.ui.icons.ResqIcons
import com.resqnet.ui.theme.EmergencyRedDark
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.StateFlow
import javax.inject.Inject

/** Holds the accepted SOS alerts that still need a red in-app alert on this device. */
@HiltViewModel
class SosAlertHostViewModel @Inject constructor(
    private val notifier: RescueNotifier
) : ViewModel() {
    val alerts: StateFlow<List<SosAlertEntity>> = notifier.pendingInAppAlerts

    fun dismiss(alertId: String) = notifier.dismissInAppAlert(alertId)
}

/**
 * Highly visible red in-app SOS alert. It is shown on every RESQNET screen, including Chat, so a
 * new emergency is noticed even when the user is not viewing SOS or the notification shade.
 */
@Composable
fun SosEmergencyOverlay(
    alert: SosAlertEntity,
    onViewEmergency: () -> Unit,
    onDismiss: () -> Unit
) {
    val content = SosAlertRules.content(alert)
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = EmergencyRedDark,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
        ) {
            Column(Modifier.padding(18.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        ResqIcons.Sos,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(26.dp)
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        content.title,
                        style = MaterialTheme.typography.titleMedium,
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                Spacer(Modifier.height(10.dp))
                Text(
                    "Emergency assistance requested.",
                    style = MaterialTheme.typography.titleSmall,
                    color = Color.White
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    "From: ${content.sender}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.White
                )
                Text(
                    "Received: ${TimeUtil.dateTime(content.receivedAt)}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.White
                )
                Text(
                    "Category: ${content.categoryLabel}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.White
                )
                if (content.description.isNotBlank()) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        content.description,
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color.White
                    )
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    content.locationLine(),
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.White
                )
                Spacer(Modifier.height(14.dp))
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = Color.White,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClickLabel = "View Emergency") { onViewEmergency() }
                ) {
                    Row(
                        Modifier.padding(vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = androidx.compose.foundation.layout.Arrangement.Center
                    ) {
                        Text(
                            "View Emergency",
                            style = MaterialTheme.typography.titleSmall,
                            color = EmergencyRedDark,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = Color.Transparent,
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.7f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClickLabel = "Dismiss alert") { onDismiss() }
                ) {
                    Row(
                        Modifier.padding(vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = androidx.compose.foundation.layout.Arrangement.Center
                    ) {
                        Text(
                            "Dismiss",
                            style = MaterialTheme.typography.titleSmall,
                            color = Color.White
                        )
                    }
                }
            }
        }
    }
}
