package com.resqnet.ui.screens.settings

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.resqnet.core.MeshConstants
import com.resqnet.data.model.UserRole
import com.resqnet.data.preferences.AppPreferences
import com.resqnet.data.preferences.UserPreferences
import com.resqnet.data.repository.UserRepository
import com.resqnet.data.repository.RetentionPlan
import com.resqnet.data.repository.RetentionRepository
import com.resqnet.mesh.MeshNetworkManager
import com.resqnet.mesh.MeshState
import com.resqnet.service.MeshService
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class SettingsUiState(
    val preferences: AppPreferences = AppPreferences(),
    val displayName: String = "",
    val role: UserRole = UserRole.CITIZEN,
    val mesh: MeshState = MeshState(),
    val retentionPlan: RetentionPlan? = null,
    val message: String? = null,
    val messageIsError: Boolean = false,
    val busy: Boolean = false
)

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val prefs: UserPreferences,
    private val userRepository: UserRepository,
    private val retention: RetentionRepository,
    mesh: MeshNetworkManager,
    @ApplicationContext private val context: Context
) : ViewModel() {

    private val message = MutableStateFlow<Pair<String?, Boolean>>(null to false)
    private val busy = MutableStateFlow(false)
    private val plan = MutableStateFlow<RetentionPlan?>(null)

    val state: StateFlow<SettingsUiState> = combine(
        prefs.state,
        userRepository.session,
        mesh.state,
        combine(message, busy) { m, b -> m to b },
        plan
    ) { preferences, session, meshState, runtime, retentionPlan ->
        val (msg, isBusy) = runtime
        SettingsUiState(
            preferences = preferences,
            displayName = session.user?.displayName ?: preferences.displayName,
            role = session.user?.role ?: preferences.role,
            mesh = meshState,
            retentionPlan = retentionPlan,
            message = msg.first,
            messageIsError = msg.second,
            busy = isBusy
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SettingsUiState())

    init {
        refreshRetentionPlan()
    }

    fun refreshRetentionPlan() {
        viewModelScope.launch { plan.value = runCatching { retention.plan() }.getOrNull() }
    }

    fun setRetentionDays(days: Int) {
        viewModelScope.launch {
            prefs.setRetentionDays(days)
            refreshRetentionPlan()
            message.value = (
                if (days <= 0) "History is kept until you delete it."
                else "History older than $days days can be deleted. Pending alerts and queued " +
                    "messages are always kept."
                ) to false
        }
    }

    /** Explicit, confirmed deletion. Nothing is removed by this call unless the user asked for it. */
    fun deleteEligibleNow() {
        viewModelScope.launch {
            val result = runCatching { retention.apply() }.getOrNull()
            refreshRetentionPlan()
            message.value = if (result == null) {
                "Retention is set to keep everything, so nothing was deleted." to true
            } else {
                "Deleted ${result.messages} message(s), ${result.alerts} alert(s) and " +
                    "${result.cancellations} cancellation record(s). Pending records were kept." to false
            }
        }
    }

    fun setShareLocation(enabled: Boolean) = run { viewModelScope.launch { prefs.setShareLocation(enabled) } }

    fun setAutoForward(enabled: Boolean) = run { viewModelScope.launch { prefs.setAutoForward(enabled) } }

    fun setNotificationsEnabled(enabled: Boolean) =
        run { viewModelScope.launch { prefs.setNotificationsEnabled(enabled) } }

    fun setDefaultTtl(ttl: Int) = run {
        viewModelScope.launch {
            prefs.setDefaultTtl(ttl)
            message.value = ("Hop limit set to $ttl. New messages relay through up to $ttl devices.") to false
        }
    }

    fun setNetworkPassphrase(passphrase: String) {
        val trimmed = passphrase.trim()
        if (trimmed.length < 8) {
            message.value = "The network passphrase must be at least 8 characters." to true
            return
        }
        viewModelScope.launch {
            prefs.setNetworkPassphrase(trimmed)
            message.value = ("Mesh passphrase changed. Devices must use the same passphrase to read " +
                "broadcast content.") to false
        }
    }

    fun setMeshServiceEnabled(enabled: Boolean) {
        viewModelScope.launch {
            prefs.setMeshServiceEnabled(enabled)
            if (enabled) {
                MeshService.startIfPermitted(context)
            } else {
                runCatching { context.stopService(MeshService.stopIntent(context)) }
            }
        }
    }

    fun changePin(currentPin: String, newPin: String, confirmPin: String) {
        if (newPin != confirmPin) {
            message.value = "The new PINs do not match." to true
            return
        }
        busy.value = true
        viewModelScope.launch {
            userRepository.changePin(currentPin, newPin)
                .onSuccess { message.value = "PIN changed." to false }
                .onFailure { message.value = (it.message ?: "PIN could not be changed") to true }
            busy.value = false
        }
    }

    fun logout() {
        viewModelScope.launch {
            userRepository.logout()
            runCatching { context.stopService(MeshService.stopIntent(context)) }
        }
    }

    fun eraseProfile() {
        busy.value = true
        viewModelScope.launch {
            runCatching { context.stopService(MeshService.stopIntent(context)) }
            userRepository.eraseLocalProfile()
            busy.value = false
            message.value = "The local profile and preferences were erased." to false
        }
    }

    fun dismissMessage() {
        message.value = null to false
    }

    fun maxTtl(): Int = MeshConstants.MAX_TTL
}
