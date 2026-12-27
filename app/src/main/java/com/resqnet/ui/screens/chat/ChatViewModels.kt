package com.resqnet.ui.screens.chat

import android.util.Log
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.withContext
import com.resqnet.data.database.entity.DeviceEntity
import com.resqnet.data.database.entity.MessageEntity
import com.resqnet.data.model.UserRole
import com.resqnet.data.preferences.AppPreferences
import com.resqnet.data.preferences.UserPreferences
import com.resqnet.data.repository.SessionState
import com.resqnet.data.repository.MessageRepository
import com.resqnet.data.repository.PeerRepository
import com.resqnet.data.repository.UserRepository
import com.resqnet.location.GeoMath
import com.resqnet.location.LocationProvider
import com.resqnet.location.LocationSnapshot
import com.resqnet.map.offline.MapAvailability
import com.resqnet.map.offline.MapPackRepository
import com.resqnet.mesh.MeshNetworkManager
import com.resqnet.mesh.TransportPeer
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class ConversationSummary(
    val peerId: String,
    val peerName: String,
    val lastBody: String,
    val lastAt: Long,
    val pending: Int,
    val failed: Int,
    val isBroadcast: Boolean
)

data class ConversationsUiState(
    val conversations: List<ConversationSummary> = emptyList(),
    val peers: List<TransportPeer> = emptyList(),
    val knownDevices: List<DeviceEntity> = emptyList(),
    val myDeviceId: String = "",
    /** Set when the local database could not be read; the screen stays usable. */
    val loadError: String? = null
)

@HiltViewModel
class ConversationsViewModel @Inject constructor(
    private val messageRepository: MessageRepository,
    peerRepository: PeerRepository,
    userRepository: UserRepository,
    private val mesh: MeshNetworkManager
) : ViewModel() {

    /**
     * A database failure must not terminate the app: it becomes a banner on the screen and the list
     * stays empty instead of throwing inside the UI flow.
     */
    private val messages: Flow<Result<List<MessageEntity>>> = messageRepository.observeAll()
        .map<List<MessageEntity>, Result<List<MessageEntity>>> { Result.success(it) }
        .catch { error -> emit(Result.failure(error)) }

    val state: StateFlow<ConversationsUiState> = combine(
        messages,
        peerRepository.observeDevices(),
        mesh.state,
        userRepository.session
    ) { loaded, devices, meshState, session ->
        val nameById = devices.associate { it.deviceId to it.displayName } +
            meshState.peers.associate { it.peerId to it.displayName }
        ConversationsUiState(
            conversations = ChatConversationRules.summarize(loaded.getOrNull().orEmpty(), nameById),
            peers = meshState.peers,
            knownDevices = devices,
            myDeviceId = session.user?.userId ?: "",
            loadError = loaded.exceptionOrNull()?.let {
                "Conversations could not be read on this device (${it.javaClass.simpleName}). " +
                    "Nothing was deleted; try again in a moment."
            }
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ConversationsUiState())

    fun retryQueue() {
        viewModelScope.launch { mesh.retryPending() }
    }
}

data class ChatUiState(
    val peerId: String = "",
    val peerName: String = "",
    val messages: List<MessageEntity> = emptyList(),
    val peerConnected: Boolean = false,
    val isBroadcast: Boolean = false,
    val myRole: UserRole = UserRole.CITIZEN,
    val shareLocation: Boolean = true,
    val error: String? = null,
    val sending: Boolean = false,
    /** False when the peer is neither linked nor in the local device directory. */
    val peerKnown: Boolean = true,
    /** This device's own fix, used to show the straight-line distance to a shared position. */
    val myLocation: LocationSnapshot? = null,
    /** State of the Share Location sheet. CLOSED means no sheet is shown. */
    val shareFlow: LocationShareUi = LocationShareUi(),
    /** Real offline map check for the previewed position; null while it is being checked. */
    val shareMapAvailability: MapAvailability? = null,
    /** Real offline map check per location message, for the bubble preview. */
    val messageMapAvailability: Map<String, MapAvailability> = emptyMap(),
    val locationPermissionGranted: Boolean = false,
    val locationEnabled: Boolean = false,
    /** True when a failed message read can be retried from the error banner. */
    val retryLoadAvailable: Boolean = false
)

private data class ChatRuntime(
    val error: String?,
    val sending: Boolean,
    val myLocation: LocationSnapshot?,
    val shareFlow: LocationShareUi,
    val shareMapAvailability: MapAvailability?,
    val messageMapAvailability: Map<String, MapAvailability>
)

private data class ShareTriple(
    val flow: LocationShareUi,
    val availability: MapAvailability?,
    val messageAvailability: Map<String, MapAvailability>
)

@HiltViewModel
class ChatViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val messageRepository: MessageRepository,
    private val userRepository: UserRepository,
    private val peerRepository: PeerRepository,
    private val mesh: MeshNetworkManager,
    private val locationProvider: LocationProvider,
    private val prefs: UserPreferences,
    private val mapPacks: MapPackRepository
) : ViewModel() {

    private val rawPeerId: String? = savedStateHandle.get<String>("peerId")
    private val peerId: String = ChatConversationRules.peerKey(rawPeerId)
    private val errorState = MutableStateFlow<String?>(null)
    private val sendingState = MutableStateFlow(false)
    private val myLocationState = MutableStateFlow<LocationSnapshot?>(null)
    private val shareFlow = MutableStateFlow(LocationShareUi())
    private val shareAvailability = MutableStateFlow<MapAvailability?>(null)
    private val messageAvailability = MutableStateFlow<Map<String, MapAvailability>>(emptyMap())
    private var shareJob: Job? = null
    private var messageMapJob: Job? = null
    private var lastMessages: List<MessageEntity> = emptyList()
    private val retryTrigger = MutableStateFlow(0)

    /** A read failure is reported in the screen state, never thrown out of the UI flow. */
    private val messagesFlow: Flow<Result<List<MessageEntity>>> = retryTrigger.flatMapLatest {
        messageRepository.observeConversation(peerId)
            .map<List<MessageEntity>, Result<List<MessageEntity>>> { Result.success(it) }
            .catch { error ->
                Log.w(TAG, "Message read failed: ${error.javaClass.simpleName}")
                emit(Result.failure(error))
            }
    }

    // Auxiliary flows must not terminate the Chat state combine if one of them fails. The screen
    // stays open with safe defaults and the failure is logged, not silently ignored.
    private val devicesFlow: Flow<List<DeviceEntity>> = peerRepository.observeDevices()
        .catch { error ->
            Log.w(TAG, "Device list unavailable: ${error.javaClass.simpleName}")
            emit(emptyList())
        }

    private val preferencesFlow: Flow<AppPreferences> = prefs.state
        .catch { error ->
            Log.w(TAG, "Preferences unavailable: ${error.javaClass.simpleName}")
            emit(AppPreferences())
        }

    private val sessionFlow: Flow<SessionState> = userRepository.session
        .catch { error ->
            Log.w(TAG, "Session unavailable: ${error.javaClass.simpleName}")
            emit(SessionState())
        }

    private fun argumentError(): String? = if (ChatConversationRules.isValid(rawPeerId)) {
        null
    } else {
        "This conversation link is incomplete. Go back and open the chat from the Chats list."
    }

    val state: StateFlow<ChatUiState> = combine(
        messagesFlow,
        mesh.state,
        devicesFlow,
        combine(sessionFlow, preferencesFlow) { session, preferences ->
            session to preferences
        },
        combine(
            errorState,
            sendingState,
            myLocationState,
            combine(shareFlow, shareAvailability, messageAvailability) { flow, availability, messageMap ->
                ShareTriple(flow, availability, messageMap)
            }
        ) { error, sending, myLocation, share ->
            ChatRuntime(
                error = error,
                sending = sending,
                myLocation = myLocation,
                shareFlow = share.flow,
                shareMapAvailability = share.availability,
                messageMapAvailability = share.messageAvailability
            )
        }
    ) { loaded, meshState, devices, sessionAndPrefs, status ->
        val (session, preferences) = sessionAndPrefs
        val names = meshState.peers.associate { it.peerId to it.displayName } +
            devices.associate { it.deviceId to it.displayName }
        val loadError = loaded.exceptionOrNull()?.let(ChatResilienceRules::loadErrorMessage)
        ChatUiState(
            peerId = peerId,
            peerName = ChatConversationRules.peerName(peerId, names),
            messages = ChatResilienceRules.messagesOrEmpty(loaded),
            peerKnown = ChatConversationRules.isKnown(peerId, names),
            peerConnected = meshState.peers.any { it.peerId == peerId } ||
                ChatConversationRules.isBroadcast(peerId),
            isBroadcast = ChatConversationRules.isBroadcast(peerId),
            myRole = session.user?.role ?: UserRole.CITIZEN,
            shareLocation = preferences.shareLocation,
            error = status.error ?: loadError ?: argumentError(),
            sending = status.sending,
            myLocation = status.myLocation,
            shareFlow = status.shareFlow,
            shareMapAvailability = status.shareMapAvailability,
            messageMapAvailability = status.messageMapAvailability,
            locationPermissionGranted = locationProvider.hasPermission(),
            locationEnabled = locationProvider.isLocationServiceEnabled(),
            retryLoadAvailable = ChatResilienceRules.isRetryAvailable(loaded.isFailure)
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ChatUiState(peerId = peerId))

    init {
        // A last known fix is enough to show a distance; a fresh one is asked for in the background.
        // Both calls stay off the main thread and every failure becomes state, not a crash. A slow
        // or refused provider must never block or close the screen on a phone with approximate-only
        // or denied location permission.
        viewModelScope.launch {
            val known = attempt("Last known location") {
                withContext(Dispatchers.IO) { locationProvider.lastKnownLocation() }
            }
            if (known != null) myLocationState.value = known
            val fresh = attempt("Location fix") { locationProvider.currentLocation(8_000) }
            if (fresh != null) myLocationState.value = fresh
        }
        // Location message thumbnails need the real tile coverage for their coordinates.
        viewModelScope.launch {
            messagesFlow.collect { result ->
                lastMessages = ChatResilienceRules.messagesOrEmpty(result)
                refreshMessageMapAvailability()
            }
        }
        viewModelScope.launch {
            mapPacks.observeAll()
                .catch { error ->
                    Log.w(TAG, "Map pack list unavailable: ${error.javaClass.simpleName}")
                }
                .collect {
                    attempt("Map pack preparation") {
                        withContext(Dispatchers.IO) { mapPacks.ensureReadablePacks() }
                    }
                    messageAvailability.value = emptyMap()
                    refreshMessageMapAvailability()
                }
        }
    }

    /**
     * Runs one optional step. Cancellation still cancels the ViewModel normally; any other failure
     * is logged and returns null so the rest of the screen keeps working.
     */
    private suspend fun <T> attempt(label: String, block: suspend () -> T): T? =
        ChatResilienceRules.runGuarded(block) { error ->
            Log.w(TAG, "$label failed: ${error.javaClass.simpleName}")
        }

    /** Re-reads the message flow after a database load failure; clears the old error. */
    fun retryLoad() {
        errorState.value = null
        retryTrigger.value = retryTrigger.value + 1
    }

    /** Reads the phone's own position again, so the distances in this chat are as new as possible. */
    fun refreshMyLocation() {
        viewModelScope.launch {
            val fresh = attempt("Location fix") { locationProvider.currentLocation(8_000) }
                ?: attempt("Last known location") {
                    withContext(Dispatchers.IO) { locationProvider.lastKnownLocation() }
                }
            if (fresh != null) myLocationState.value = fresh
        }
    }

    fun send(text: String, onSent: () -> Unit) {
        if (text.isBlank() || sendingState.value) return
        sendingState.value = true
        viewModelScope.launch {
            try {
                val result = attempt("Send message") { mesh.sendChat(peerId, text) }
                if (result == null) {
                    errorState.value = "Message could not be queued"
                } else {
                    result
                        .onSuccess {
                            errorState.value = null
                            try {
                                onSent()
                            } catch (cancel: CancellationException) {
                                throw cancel
                            } catch (callbackError: Exception) {
                                Log.w(TAG, "Send callback failed: ${callbackError.javaClass.simpleName}")
                            }
                        }
                        .onFailure { errorState.value = it.message ?: "Message could not be queued" }
                }
            } finally {
                sendingState.value = false
            }
        }
    }

    // ------------------------------------------------------------ share location preview flow

    /**
     * STEP 1-2: opens the share-location sheet and starts acquiring a real fix. No message row is
     * created, nothing is encrypted into the outbox and nothing is transmitted in this step.
     */
    fun openShareLocation(note: String = "") {
        if (!ChatSendRules.canStartLocationShare(
                sending = sendingState.value,
                busyShareSheet = LocationShareRules.isBusy(shareFlow.value)
            )
        ) {
            return
        }
        shareJob?.cancel()
        shareFlow.value = LocationShareRules.open(note, System.currentTimeMillis())
        shareAvailability.value = null
        startLocationAcquisition()
    }

    private fun startLocationAcquisition() {
        val requestStartedAt = shareFlow.value.startedAt
        shareJob?.cancel()
        shareJob = viewModelScope.launch {
            try {
                val preferences = prefs.current()
                if (!preferences.shareLocation) {
                    failShare("Location sharing is turned off in Settings. Turn it on to share your location. Nothing was sent.")
                    return@launch
                }
                if (!locationProvider.hasPermission()) {
                    failShare("Location permission is not granted. Allow approximate or precise location to preview your position. Nothing was sent.")
                    return@launch
                }
                if (!locationProvider.isLocationServiceEnabled()) {
                    failShare("Location services are off. Enable GPS or network location and try again. Nothing was sent.")
                    return@launch
                }
                // Wait for a real fix (bounded). currentLocation falls back to the newest cached fix,
                // which carries its real timestamp so the preview can label it as old.
                val snapshot = runCatching { locationProvider.currentLocation(10_000) }.getOrNull()
                if (snapshot == null) {
                    failShare(locationProvider.unavailableReason() + " Nothing was sent.")
                    return@launch
                }
                val current = shareFlow.value
                if (current.startedAt != requestStartedAt || current.phase != LocationSharePhase.ACQUIRING) {
                    return@launch // Cancel was tapped while the provider was working.
                }
                val preview = LocationShareRules.withLocation(current, snapshot)
                if (preview.phase != LocationSharePhase.PREVIEW) {
                    failShare("The location provider returned an invalid position. Nothing was sent.")
                    return@launch
                }
                shareFlow.value = preview
                myLocationState.value = snapshot
                val availability = withContext(Dispatchers.IO) {
                    mapPacks.availability(snapshot.latitude, snapshot.longitude, 16)
                }
                val stillPreview = shareFlow.value
                if (stillPreview.startedAt == requestStartedAt &&
                    stillPreview.phase == LocationSharePhase.PREVIEW
                ) {
                    shareAvailability.value = availability
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (error: Exception) {
                failShare(error.message ?: "Location could not be acquired. Nothing was sent.")
            }
        }
    }

    private fun failShare(reason: String) {
        val current = shareFlow.value
        if (current.phase == LocationSharePhase.ACQUIRING ||
            current.phase == LocationSharePhase.SENDING
        ) {
            shareFlow.value = LocationShareRules.fail(current, reason)
        }
    }

    /** Retry after a failure, or refresh the fix while the preview is open. Never sends. */
    fun retryShareLocation() {
        val current = shareFlow.value
        if (!LocationShareRules.canRetry(current)) return
        shareJob?.cancel()
        shareFlow.value = LocationShareRules.open(current.note, System.currentTimeMillis())
        shareAvailability.value = null
        startLocationAcquisition()
    }

    /** Cancel: closes the sheet, cancels the GPS request and discards the fix. Sends nothing. */
    fun dismissShareLocation() {
        if (shareFlow.value.phase == LocationSharePhase.SENDING) return
        shareJob?.cancel()
        shareJob = null
        shareFlow.value = LocationShareUi()
        shareAvailability.value = null
    }

    /**
     * STEP 4: the user tapped Send Location. Produces exactly one message through the existing
     * encrypted outbox and mesh transport. A repeated tap is ignored because the state is SENDING.
     */
    fun confirmShareLocation(onSent: () -> Unit = {}) {
        val (next, request) = LocationShareRules.confirm(shareFlow.value)
        if (request == null) return
        shareFlow.value = next
        sendingState.value = true
        viewModelScope.launch {
            try {
                mesh.sendChat(peerId, request.note, location = request.snapshot)
                    .onSuccess {
                        errorState.value = null
                        myLocationState.value = request.snapshot
                        if (shareFlow.value.phase == LocationSharePhase.SENDING) {
                            shareFlow.value = LocationShareUi()
                            shareAvailability.value = null
                        }
                        onSent()
                    }
                    .onFailure { error ->
                        val reason = error.message
                            ?: "Location message could not be queued. Nothing was sent."
                        val current = shareFlow.value
                        if (current.phase == LocationSharePhase.SENDING) {
                            shareFlow.value = LocationShareRules.fail(current, reason)
                        }
                    }
            } finally {
                sendingState.value = false
            }
        }
    }

    /** Re-queues the message for real; the status only changes once the envelope exists again. */
    fun retry(messageId: String) {
        viewModelScope.launch {
            mesh.resendChat(messageId)
                .onSuccess { errorState.value = null }
                .onFailure { errorState.value = it.message ?: "Message could not be queued again" }
        }
    }

    fun retryAll() {
        viewModelScope.launch {
            val result = attempt("Retry queue") { mesh.retryPending() }
            if (result == null) errorState.value = "Queued messages could not be retried"
        }
    }

    fun clearError() {
        errorState.value = null
    }

    private fun refreshMessageMapAvailability() {
        val locationMessages = lastMessages
            .filter { message ->
                message.latitude != null && message.longitude != null &&
                    GeoMath.isValid(message.latitude, message.longitude)
            }
            .takeLast(30)
        messageMapJob?.cancel()
        if (locationMessages.isEmpty()) {
            messageAvailability.value = emptyMap()
            return
        }
        messageMapJob = viewModelScope.launch {
            val existing = messageAvailability.value
            val next = mutableMapOf<String, MapAvailability>()
            for (message in locationMessages) {
                val known = existing[message.id]
                next[message.id] = known ?: (
                    attempt("Map availability") {
                        mapPacks.availability(message.latitude, message.longitude, 16)
                    } ?: MapAvailability.none()
                    )
            }
            messageAvailability.value = next
        }
    }

    private companion object {
        const val TAG = "ChatViewModel"
    }
}
