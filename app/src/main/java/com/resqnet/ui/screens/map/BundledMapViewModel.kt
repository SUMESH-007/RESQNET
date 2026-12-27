package com.resqnet.ui.screens.map

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.resqnet.map.offline.BundledMapInstaller
import com.resqnet.map.offline.BundledMapState
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Exposes the bundled map setup state to the app start screen and its banners. */
@HiltViewModel
class BundledMapViewModel @Inject constructor(
    private val installer: BundledMapInstaller
) : ViewModel() {
    val state: StateFlow<BundledMapState> = installer.state

    fun retry() {
        viewModelScope.launch { installer.installIfNeeded(force = true) }
    }

    fun dismissMessage() = installer.dismissMessage()
}
