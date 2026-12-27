package com.resqnet.ui.screens.sos

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.hilt.navigation.compose.hiltViewModel
import com.resqnet.core.Formatters
import com.resqnet.core.TimeUtil
import com.resqnet.data.database.entity.SosAlertEntity
import com.resqnet.data.repository.SosRepository
import com.resqnet.location.LocationActions
import com.resqnet.location.LocationSource
import com.resqnet.location.LocationTarget
import com.resqnet.ui.components.BannerTone
import com.resqnet.ui.components.EmptyState
import com.resqnet.ui.components.InfoBanner
import com.resqnet.ui.components.LabeledRow
import com.resqnet.ui.components.ResqCard
import com.resqnet.ui.components.ResqPage
import com.resqnet.ui.components.SecondaryAction
import com.resqnet.ui.components.StatusPill
import com.resqnet.ui.components.deliveryColor
import com.resqnet.ui.components.deliveryLabel
import com.resqnet.ui.components.priorityColor
import com.resqnet.ui.components.sosStatusColor
import com.resqnet.ui.icons.ResqIcons
import com.resqnet.ui.theme.EmergencyRed
import com.resqnet.ui.theme.TextMuted
import com.resqnet.ui.theme.TextPrimary
import com.resqnet.ui.theme.TextSecondary
import com.resqnet.ui.theme.WarningAmber
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

data class SosAlertDetailState(
    val alert: SosAlertEntity? = null,
    val loading: Boolean = true,
    val error: String? = null
)

@HiltViewModel
class SosAlertDetailViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    sosRepository: SosRepository
) : ViewModel() {

    private val alertId: String = savedStateHandle.get<String>("alertId").orEmpty()
    private val invalidLink = alertId.isBlank()
    private val retryTrigger = MutableStateFlow(0)

    private val resultFlow: Flow<Result<SosAlertEntity?>> = retryTrigger.flatMapLatest {
        if (invalidLink) {
            flowOf<Result<SosAlertEntity?>>(Result.success(null))
        } else {
            sosRepository.observeById(alertId)
                .map<SosAlertEntity?, Result<SosAlertEntity?>> { Result.success(it) }
                .catch { error -> emit(Result.failure(error)) }
        }
    }

    val state: StateFlow<SosAlertDetailState> = resultFlow
        .map { result ->
            val alert = result.getOrNull()
            val error = result.exceptionOrNull()?.let {
                "This emergency alert could not be read (${it.javaClass.simpleName}). Nothing was deleted."
            } ?: when {
                invalidLink -> "This emergency alert link is incomplete."
                alert == null -> "This emergency alert is not stored on this device."
                else -> null
            }
            SosAlertDetailState(alert = alert, loading = false, error = error)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SosAlertDetailState())

    fun retryLoad() {
        retryTrigger.value = retryTrigger.value + 1
    }
}

@Composable
fun SosAlertDetailScreen(
    viewModel: SosAlertDetailViewModel = hiltViewModel(),
    onBack: () -> Unit,
    onOpenLocation: (LocationTarget) -> Unit = {}
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    ResqPage(
        title = "Emergency alert",
        subtitle = "Received SOS detail",
        onBack = onBack
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            val error = state.error
            if (error != null) {
                item {
                    InfoBanner(
                        text = error,
                        tone = BannerTone.DANGER,
                        actionLabel = if (!state.loading) "Retry" else null,
                        onAction = viewModel::retryLoad
                    )
                }
            }
            val alert = state.alert
            if (alert != null) {
                item { SosAlertDetailCard(alert, onOpenLocation) }
            } else if (!state.loading && error == null) {
                item {
                    EmptyState(
                        ResqIcons.Sos,
                        "Alert not found",
                        "The emergency alert is not stored on this device."
                    )
                }
            }
            item { Spacer(Modifier.height(24.dp)) }
        }
    }
}

@Composable
private fun SosAlertDetailCard(
    alert: SosAlertEntity,
    onOpenLocation: (LocationTarget) -> Unit
) {
    val context = LocalContext.current
    val target = remember(alert.id, alert.latitude, alert.longitude, alert.locationTimestamp, alert.locationAccuracyMeters) {
        val lat = alert.latitude
        val lon = alert.longitude
        if (lat != null && lon != null &&
            com.resqnet.location.GeoMath.isValid(lat, lon)
        ) {
            LocationTarget(
                latitude = lat,
                longitude = lon,
                accuracyMeters = alert.locationAccuracyMeters,
                fixTime = alert.locationTimestamp,
                ownerName = if (alert.isMine) "You" else alert.senderName,
                source = LocationSource.SOS,
                markedStale = alert.locationIsStale,
                emergencyId = alert.id
            )
        } else {
            null
        }
    }
    ResqCard(accent = EmergencyRed) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                alert.category.label,
                style = MaterialTheme.typography.titleMedium,
                color = TextPrimary,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f)
            )
            StatusPill(alert.status.label, sosStatusColor(alert.status))
        }
        Spacer(Modifier.height(4.dp))
        Text(
            "RESQNET — SOS EMERGENCY",
            style = MaterialTheme.typography.labelMedium,
            color = EmergencyRed
        )
        Spacer(Modifier.height(8.dp))
        if (alert.description.isNotBlank()) {
            Text(
                alert.description,
                style = MaterialTheme.typography.bodyMedium,
                color = TextPrimary
            )
            Spacer(Modifier.height(6.dp))
        }
        LabeledRow("From", if (alert.isMine) "You" else alert.senderName.ifBlank { "Unknown device" })
        LabeledRow("Received", TimeUtil.dateTime(alert.createdAt))
        LabeledRow("Priority", alert.category.priority.label, priorityColor(alert.category.priority))
        LabeledRow("Location", if (target != null) Formatters.coordinates(target.latitude, target.longitude) else "unavailable")
        if (target != null) {
            LabeledRow("GPS accuracy", Formatters.accuracy(alert.locationAccuracyMeters))
            LabeledRow(
                "GPS signal",
                com.resqnet.location.EmergencyLocationRules.gpsSignalLabel(
                    gpsAvailable = alert.gpsAvailable,
                    hasFix = true,
                    fixFresh = !alert.locationIsStale
                ),
                if (alert.gpsAvailable == false || alert.locationIsStale) WarningAmber else TextPrimary
            )
            LabeledRow(
                "Last updated",
                (alert.locationUpdatedAt ?: alert.createdAt).let {
                    TimeUtil.dateTime(it) + " · " + TimeUtil.relative(it)
                }
            )
            LabeledRow("Altitude", com.resqnet.location.EmergencyLocationRules.formatAltitude(alert.altitudeMeters))
            LabeledRow("Speed", com.resqnet.location.EmergencyLocationRules.formatSpeed(alert.speedMps))
            LabeledRow("Direction", com.resqnet.location.EmergencyLocationRules.formatBearing(alert.bearingDegrees))
            LabeledRow("Battery", com.resqnet.location.EmergencyLocationRules.formatBattery(alert.batteryPercent))
            if (alert.locationIsStale) {
                Spacer(Modifier.height(4.dp))
                InfoBanner(
                    "This is a last known fix from the sender, not their current position.",
                    BannerTone.WARNING
                )
            }
            Spacer(Modifier.height(8.dp))
            SecondaryAction(
                label = "Open map and distance",
                onClick = { onOpenLocation(target) },
                color = EmergencyRed
            )
            Spacer(Modifier.height(6.dp))
            SecondaryAction(
                label = "Copy coordinates",
                onClick = {
                    LocationActions.copyCoordinates(
                        context,
                        LocationActions.coordinatesText(
                            target.latitude,
                            target.longitude,
                            target.ownerLabel()
                        )
                    )
                }
            )
        }
        Spacer(Modifier.height(6.dp))
        LabeledRow("Delivery", deliveryLabel(alert.deliveryStatus), deliveryColor(alert.deliveryStatus))
        if (alert.acknowledgedAt != null) {
            LabeledRow("Acknowledged", TimeUtil.dateTime(alert.acknowledgedAt))
        }
        if (alert.assignedToName != null) {
            LabeledRow("Assigned to", alert.assignedToName)
        }
        if (alert.notes != null) {
            LabeledRow("Rescue notes", alert.notes, TextSecondary)
        }
        if (alert.latitude == null || alert.longitude == null) {
            Text(
                "Location unavailable: this SOS was sent without coordinates.",
                style = MaterialTheme.typography.labelSmall,
                color = WarningAmber
            )
        }
        Spacer(Modifier.height(4.dp))
        Text(
            "Sender role: ${alert.senderRole.label} (self-declared)",
            style = MaterialTheme.typography.labelSmall,
            color = TextMuted
        )
    }
}
