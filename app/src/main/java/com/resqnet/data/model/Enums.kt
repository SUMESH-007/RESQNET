package com.resqnet.data.model

/** Locally selected application role. Never implies verification by a real authority. */
enum class UserRole(val label: String, val description: String) {
    CITIZEN(
        "Citizen",
        "Report emergencies, request help and chat with nearby devices."
    ),
    VOLUNTEER(
        "Rescue volunteer",
        "See SOS alerts and update the status of rescues you are handling."
    ),
    COORDINATOR(
        "Rescue coordinator",
        "Assign rescue requests to volunteers and coordinate the response."
    );

    val canCoordinateRescue: Boolean get() = this == VOLUNTEER || this == COORDINATOR
    val canAssignRescue: Boolean get() = this == COORDINATOR

    companion object {
        fun fromWire(value: String?): UserRole =
            entries.firstOrNull { it.name.equals(value, ignoreCase = true) } ?: CITIZEN
    }
}

enum class TransportType(val label: String) {
    BLUETOOTH("Bluetooth"),
    WIFI_DIRECT("Wi-Fi Direct")
}

enum class TransportStatus {
    UNSUPPORTED,
    DISABLED,
    PERMISSION_REQUIRED,
    IDLE,
    SCANNING,
    CONNECTING,
    CONNECTED,
    ERROR
}

enum class MessageType {
    CHAT,
    SOS,
    BROADCAST,
    SAFETY_STATUS,
    ACKNOWLEDGEMENT,
    /** Signed cancellation of an earlier SOS; older peers ignore an unknown kind. */
    SOS_CANCELLATION
}

/** Lifecycle of a message or SOS alert from the point of view of this device. */
enum class DeliveryStatus {
    /** Stored locally, waiting for any reachable participant. */
    QUEUED,
    /** Handed to at least one direct peer (not proof of end-to-end delivery). */
    SENT,
    /** Relayed further into the mesh by this device. */
    FORWARDED,
    /** A destination device acknowledged the envelope. */
    DELIVERED,
    /** Received from another device (inbound). */
    RECEIVED,
    FAILED
}

enum class SosCategory(val label: String, val priority: Priority, val guidance: String) {
    TRAPPED("Trapped", Priority.CRITICAL, "You cannot move or are pinned under debris. Stay calm, conserve battery."),
    MEDICAL("Medical emergency", Priority.CRITICAL, "Life-threatening condition. Include injuries and medicine needs."),
    INJURED("Injured", Priority.HIGH, "You or someone nearby is hurt but stable."),
    FOOD_WATER("Food and water", Priority.MEDIUM, "You are safe but running out of supplies."),
    MISSING_PERSON("Missing person", Priority.HIGH, "Someone is unaccounted for. Include name and last known place."),
    FIRE("Fire emergency", Priority.CRITICAL, "Fire or smoke nearby. Move away and describe the hazard."),
    OTHER("Other emergency", Priority.MEDIUM, "Anything not covered by the categories above.")
}

enum class Priority(val label: String, val rank: Int) {
    CRITICAL("Critical", 3),
    HIGH("High", 2),
    MEDIUM("Medium", 1),
    LOW("Low", 0)
}

enum class SosStatus(val label: String) {
    NEW("New"),
    ACKNOWLEDGED("Acknowledged"),
    RESCUE_ASSIGNED("Rescue assigned"),
    RESCUING("Rescue in progress"),
    RESCUED("Rescued"),
    CLOSED("Closed"),
    CANCELLED("Cancelled");

    val isOpen: Boolean get() = this == NEW || this == ACKNOWLEDGED || this == RESCUE_ASSIGNED || this == RESCUING
    val isFinal: Boolean get() = this == RESCUED || this == CLOSED || this == CANCELLED
}

enum class BroadcastCategory(val label: String, val priority: Priority, val hint: String) {
    DISASTER_WARNING("Disaster warning", Priority.CRITICAL, "General disaster warning for the area"),
    FLOOD_WARNING("Flood warning", Priority.CRITICAL, "Water levels rising, avoid low ground"),
    FIRE_WARNING("Fire warning", Priority.CRITICAL, "Fire spreading, evacuate the area"),
    EVACUATION("Evacuation instruction", Priority.CRITICAL, "Where to go and which route to use"),
    SAFETY_INFO("Safety information", Priority.HIGH, "Shelter, water and first-aid guidance"),
    RESCUE_ANNOUNCEMENT("Rescue announcement", Priority.HIGH, "Rescue team location and instructions")
}

enum class SafetyStatus(val label: String) {
    SAFE("Safe"),
    NEED_HELP("Need help"),
    INJURED("Injured"),
    TRAPPED("Trapped"),
    MISSING("Missing")
}

enum class TrustState {
    UNKNOWN,
    TOFU_PINNED,
    KEY_CHANGED
}

/** Local rescue-authority trust level. Prototype model: no external authority issues these. */
enum class RescueTrustLevel(val label: String) {
    UNVERIFIED("Unverified role"),
    TRUSTED("Trusted on this device"),
    REVOKED("Trust revoked")
}

enum class ConnectionState {
    DISCONNECTED,
    SEARCHING,
    CONNECTED
}

enum class MeshMode {
    STOPPED,
    PERMISSION_REQUIRED,

    /** A scan or a link attempt is running right now. */
    SEARCHING,

    /** Radios are ready, but no peer is connected and no scan is running. */
    READY,
    OPERATIONAL,
    DEGRADED
}
