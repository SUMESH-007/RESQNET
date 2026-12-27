package com.resqnet.ui.screens.voice

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.resqnet.mesh.MeshNetworkManager
import com.resqnet.mesh.TransportPeer
import com.resqnet.voice.VoiceSessionManager
import com.resqnet.voice.VoiceUiState
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

@HiltViewModel
class WalkieTalkieViewModel @Inject constructor(
    private val voice: VoiceSessionManager,
    mesh: MeshNetworkManager
) : ViewModel() {

    val state: StateFlow<VoiceUiState> = voice.state

    /** Only devices with a real, authenticated link right now. Voice cannot be queued. */
    val peers: StateFlow<List<TransportPeer>> = mesh.state
        .map { it.peers }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    init {
        // With exactly one linked device there is nothing to choose: preselect it. Anything else
        // waits for an explicit choice.
        val only = peers.value.singleOrNull()
        if (only != null) voice.selectPeer(only.peerId, only.displayName)
        voice.refreshPermission()
    }

    fun refreshPermission() = voice.refreshPermission()

    fun selectPeer(peer: TransportPeer) = voice.selectPeer(peer.peerId, peer.displayName)

    /** Called when a press starts. The manager decides whether the channel can be taken. */
    fun press() = voice.startTransmitting()

    fun release() = voice.stopTransmitting()

    fun selectChannel(channel: String) = voice.selectChannel(channel)

    fun setSpeakerEnabled(enabled: Boolean) = voice.setSpeakerEnabled(enabled)

    /** Leaving the screen must close the microphone immediately. */
    fun onScreenLeft() = voice.release()

    override fun onCleared() {
        voice.release()
        super.onCleared()
    }
}
