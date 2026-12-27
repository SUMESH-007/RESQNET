package com.resqnet.ui.screens.auth

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.resqnet.data.model.UserRole
import com.resqnet.data.repository.SessionState
import com.resqnet.data.repository.UserRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class AuthUiState(
    val busy: Boolean = false,
    val error: String? = null,
    val info: String? = null
)

@HiltViewModel
class SessionViewModel @Inject constructor(
    private val userRepository: UserRepository
) : ViewModel() {

    val session: StateFlow<SessionState> = userRepository.session
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SessionState())

    private val _uiState = MutableStateFlow(AuthUiState())
    val uiState: StateFlow<AuthUiState> = _uiState.asStateFlow()

    fun register(
        displayName: String,
        role: UserRole,
        contactName: String,
        contactPhone: String,
        pin: String,
        confirmPin: String,
        photoPath: String?
    ) {
        if (pin != confirmPin) {
            _uiState.value = AuthUiState(error = "PINs do not match")
            return
        }
        _uiState.value = AuthUiState(busy = true)
        viewModelScope.launch {
            userRepository.register(
                displayName = displayName,
                role = role,
                contactName = contactName.ifBlank { null },
                contactPhone = contactPhone.ifBlank { null },
                pin = pin,
                photoPath = photoPath
            ).onSuccess {
                _uiState.value = AuthUiState(info = "Local profile created on this device")
            }.onFailure {
                _uiState.value = AuthUiState(error = it.message ?: "Could not create the profile")
            }
        }
    }

    fun login(pin: String) {
        if (pin.isBlank()) {
            _uiState.value = AuthUiState(error = "Enter your PIN")
            return
        }
        _uiState.value = AuthUiState(busy = true)
        viewModelScope.launch {
            userRepository.login(pin)
                .onSuccess { _uiState.value = AuthUiState() }
                .onFailure { _uiState.value = AuthUiState(error = it.message ?: "Login failed") }
        }
    }

    fun logout() {
        viewModelScope.launch { userRepository.logout() }
    }

    fun clearMessages() {
        _uiState.value = _uiState.value.copy(error = null, info = null)
    }
}
