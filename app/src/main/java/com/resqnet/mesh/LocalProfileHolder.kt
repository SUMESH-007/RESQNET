package com.resqnet.mesh

import com.resqnet.data.model.UserRole
import com.resqnet.data.repository.UserRepository
import com.resqnet.security.LocalProfile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/** Keeps the values advertised during a handshake in sync with the local profile. */
@Singleton
class LocalProfileHolder @Inject constructor(
    userRepository: UserRepository,
    scope: CoroutineScope
) {
    @Volatile
    private var profile: LocalProfile = LocalProfile("RESQNET device", UserRole.CITIZEN)

    init {
        scope.launch {
            userRepository.observeCurrentUser().collect { user ->
                if (user != null) {
                    profile = LocalProfile(user.displayName, user.role)
                }
            }
        }
    }

    fun current(): LocalProfile = profile

    fun update(displayName: String, role: UserRole) {
        profile = LocalProfile(displayName, role)
    }
}
