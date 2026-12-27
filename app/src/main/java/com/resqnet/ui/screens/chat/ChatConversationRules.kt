package com.resqnet.ui.screens.chat

import com.resqnet.data.database.entity.MessageEntity
import com.resqnet.data.model.DeliveryStatus

/**
 * Pure rules behind the chat screens, so the behaviour can be tested without Android.
 *
 * Two problems are handled here:
 *  - a navigation argument that is missing, blank or not URI-safe must never crash the screen, and
 *  - a conversation with no rows must still render a valid, empty list.
 */
object ChatConversationRules {

    /** Conversation key used by the broadcast channel. */
    const val BROADCAST_KEY = "*"

    const val UNKNOWN_NAME = "Unknown device"

    /**
     * Turns a raw navigation argument into a conversation key. A missing or blank argument falls back
     * to the broadcast channel instead of producing an empty query.
     */
    fun peerKey(raw: String?): String {
        val clean = raw?.trim().orEmpty()
        return if (clean.isEmpty()) BROADCAST_KEY else clean
    }

    /** False when the screen was opened without a usable device id. */
    fun isValid(raw: String?): Boolean = !raw.isNullOrBlank()

    fun isBroadcast(peerId: String): Boolean = peerId == BROADCAST_KEY

    fun peerName(peerId: String, knownNames: Map<String, String>): String = when {
        isBroadcast(peerId) -> "Broadcast channel"
        else -> knownNames[peerId] ?: UNKNOWN_NAME
    }

    /** True when the device is in the local directory or currently linked. */
    fun isKnown(peerId: String, knownNames: Map<String, String>): Boolean =
        isBroadcast(peerId) || knownNames.containsKey(peerId)

    /**
     * The conversation list of the Chats screen. An empty message list gives an empty list, never an
     * exception: a first start with no history must open normally.
     */
    fun summarize(
        messages: List<MessageEntity>,
        knownNames: Map<String, String>
    ): List<ConversationSummary> = messages
        .groupBy { peerKey(it.conversationKey) }
        .mapNotNull { (key, list) ->
            val latest = list.maxByOrNull { it.createdAt } ?: return@mapNotNull null
            ConversationSummary(
                peerId = key,
                peerName = peerName(key, knownNames),
                lastBody = latest.body,
                lastAt = latest.createdAt,
                pending = list.count { it.isMine && it.status == DeliveryStatus.QUEUED },
                failed = list.count { it.isMine && it.status == DeliveryStatus.FAILED },
                isBroadcast = isBroadcast(key)
            )
        }
        .sortedByDescending { it.lastAt }
}

/** Guards that stop duplicate chat submissions and overlapping location-share sheets. */
object ChatSendRules {
    fun canStartLocationShare(sending: Boolean, busyShareSheet: Boolean): Boolean =
        !sending && !busyShareSheet
}
