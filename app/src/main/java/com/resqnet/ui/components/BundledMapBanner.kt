package com.resqnet.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.resqnet.map.offline.BundledMapState
import com.resqnet.map.offline.BundledMapStatus
import com.resqnet.ui.theme.CardSurface
import com.resqnet.ui.theme.InfoBlue
import com.resqnet.ui.theme.TextPrimary
import com.resqnet.ui.theme.TextSecondary

/**
 * Shows the progress and result of the bundled Coimbatore offline map setup.
 * It is visible while the pack is checked, copied or validated, and shows a clear success or
 * error message afterwards. Nothing is shown on later launches when the pack is already ready.
 */
@Composable
fun BundledMapBanner(
    state: BundledMapState,
    onRetry: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    when {
        state.isWorking -> {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = CardSurface,
                shadowElevation = 2.dp,
                modifier = modifier.fillMaxWidth()
            ) {
                Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                    Text(
                        state.message ?: "Installing the Coimbatore offline map…",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextPrimary
                    )
                    Spacer(Modifier.height(6.dp))
                    LinearProgressIndicator(
                        progress = { state.progress },
                        modifier = Modifier.fillMaxWidth(),
                        color = InfoBlue
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "Coimbatore map · ${(state.progress * 100).toInt()}%",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary
                    )
                }
            }
        }

        state.status == BundledMapStatus.FAILED && state.message != null -> {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = Color.White,
                shadowElevation = 2.dp,
                modifier = modifier.fillMaxWidth()
            ) {
                InfoBanner(
                    text = state.message,
                    tone = BannerTone.DANGER,
                    actionLabel = "Try again",
                    onAction = onRetry
                )
            }
        }

        state.status == BundledMapStatus.INSTALLED && state.message != null -> {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = Color.White,
                shadowElevation = 2.dp,
                modifier = modifier.fillMaxWidth()
            ) {
                InfoBanner(
                    text = state.message,
                    tone = BannerTone.SUCCESS,
                    actionLabel = "OK",
                    onAction = onDismiss
                )
            }
        }
    }
}
