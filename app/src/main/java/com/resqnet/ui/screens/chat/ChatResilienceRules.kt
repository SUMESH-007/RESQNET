package com.resqnet.ui.screens.chat

import com.resqnet.data.database.entity.MessageEntity

/**
 * Pure rules behind Chat failure handling, so each failure case can be tested on the JVM.
 * All optional failures become readable state; nothing here throws.
 */
object ChatResilienceRules {

    fun loadErrorMessage(error: Throwable): String =
        "Messages could not be read on this device (${error.javaClass.simpleName}). " +
            "Nothing was deleted; tap Retry."

    fun messagesOrEmpty(result: Result<List<MessageEntity>>): List<MessageEntity> =
        result.getOrNull().orEmpty()

    /** Keeps one row per id so a malformed database row can never create duplicate list keys. */
    fun uniqueMessages(messages: List<MessageEntity>): List<MessageEntity> =
        messages.distinctBy { it.id }

    fun isRetryAvailable(loadFailed: Boolean): Boolean = loadFailed

    fun locationStatusLabel(
        permissionGranted: Boolean,
        fineGranted: Boolean,
        serviceEnabled: Boolean
    ): String = when {
        !permissionGranted -> "Location permission not granted"
        !serviceEnabled -> "Location services are off"
        fineGranted -> "Precise location"
        else -> "Approximate location only"
    }

    /** Shown when the phone cannot produce a position; the chat still opens and works. */
    fun locationUnavailableMessage(
        permissionGranted: Boolean,
        fineGranted: Boolean,
        serviceEnabled: Boolean
    ): String = when {
        !permissionGranted ->
            "Location permission is not granted. Chat messages still work; location will be unavailable."
        !serviceEnabled ->
            "Location services are off. Location will be unavailable until they are turned on."
        !fineGranted ->
            "Only approximate location is allowed. No precise GPS fix will be requested."
        else -> "No GPS fix is available right now. Location will be unavailable."
    }

    /**
     * True when a screen re-entry must keep its single ViewModel-owned observers instead of
     * creating a second set. A different peer id is a different conversation and gets its own.
     */
    fun sameConversation(ownerPeerId: String, currentPeerId: String): Boolean =
        ownerPeerId == currentPeerId

    /**
     * Clamps the auto-scroll target to the list that is actually laid out. A list that shrank
     * between a state change and the scroll never produces an out-of-range index.
     */
    fun scrollTarget(messageCount: Int): Int = if (messageCount <= 0) -1 else messageCount - 1

    /**
     * Runs one optional Chat step. Coroutine cancellation is rethrown so the ViewModel lifecycle
     * still cancels it normally; every other failure is reported to [onError] and becomes null.
     */
    suspend fun <T> runGuarded(
        block: suspend () -> T,
        onError: (Exception) -> Unit
    ): T? = try {
        block()
    } catch (cancel: kotlinx.coroutines.CancellationException) {
        throw cancel
    } catch (error: Exception) {
        onError(error)
        null
    }
}
