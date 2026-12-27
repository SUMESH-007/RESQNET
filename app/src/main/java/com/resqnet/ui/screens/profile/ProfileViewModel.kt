package com.resqnet.ui.screens.profile

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.resqnet.data.database.entity.UserEntity
import com.resqnet.data.model.UserRole
import com.resqnet.data.repository.UserRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class ProfileUiState(
    val user: UserEntity? = null,
    val message: String? = null,
    val messageIsError: Boolean = false,
    val saving: Boolean = false
)

@HiltViewModel
class ProfileViewModel @Inject constructor(
    private val userRepository: UserRepository
) : ViewModel() {

    private val message = MutableStateFlow<Pair<String?, Boolean>>(null to false)
    private val saving = MutableStateFlow(false)

    val state: StateFlow<ProfileUiState> = combine(
        userRepository.observeCurrentUser(),
        combine(message, saving) { m, s -> m to s }
    ) { user, runtime ->
        val (msg, isSaving) = runtime
        ProfileUiState(
            user = user,
            message = msg.first,
            messageIsError = msg.second,
            saving = isSaving
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ProfileUiState())

    fun save(
        displayName: String,
        role: UserRole,
        contactName: String,
        contactPhone: String,
        photoPath: String?
    ) {
        saving.value = true
        viewModelScope.launch {
            userRepository.updateProfile(
                displayName = displayName,
                role = role,
                contactName = contactName.ifBlank { null },
                contactPhone = contactPhone.ifBlank { null },
                photoPath = photoPath
            ).onSuccess {
                message.value = "Profile updated on this device." to false
            }.onFailure {
                message.value = (it.message ?: "Profile could not be updated") to true
            }
            saving.value = false
        }
    }

    fun dismissMessage() {
        message.value = null to false
    }
}
