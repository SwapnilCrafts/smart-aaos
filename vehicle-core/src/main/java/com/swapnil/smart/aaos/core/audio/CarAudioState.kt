package com.swapnil.smart.aaos.core.audio

/** One volume group of one audio zone, as reported by CarAudioService. */
data class VolumeGroup(
    val zoneId: Int,
    val id: Int,
    val name: String,
    val volume: Int,
    val min: Int,
    val max: Int,
    val muted: Boolean,
    /** Blocked by the system (e.g. during a safety-critical sound); not adjustable. */
    val blocked: Boolean,
    /** Temporarily lowered by the system (ducking); the index is still adjustable. */
    val attenuated: Boolean,
    /** AudioAttributes usages routed through this group (USAGE_MEDIA, ...). */
    val usages: List<Int>,
) {
    val key: GroupKey get() = GroupKey(zoneId, id)
}

data class GroupKey(val zoneId: Int, val groupId: Int)

data class AudioZone(val id: Int, val groups: List<VolumeGroup>) {
    /** Zone 0 is always the primary (driver/cabin) zone - CarAudioManager.PRIMARY_AUDIO_ZONE. */
    val isPrimary: Boolean get() = id == PRIMARY_ZONE_ID

    companion object {
        const val PRIMARY_ZONE_ID = 0
    }
}

sealed interface AudioConnection {
    data object Connecting : AudioConnection
    data object Connected : AudioConnection
    data class Unavailable(val reason: String) : AudioConnection
}

data class CarAudioState(
    val connection: AudioConnection = AudioConnection.Connecting,
    val zones: List<AudioZone> = emptyList(),
) {
    fun group(key: GroupKey): VolumeGroup? =
        zones.firstOrNull { it.id == key.zoneId }?.groups?.firstOrNull { it.id == key.groupId }
}

/**
 * Short labels for the usages a car routes. Values 1000+ are the
 * automotive/system usages (@SystemApi constants on AudioAttributes), so they
 * are spelled out here rather than referenced.
 */
object AudioUsages {
    private val labels = mapOf(
        0 to "Unknown",
        1 to "Media",
        2 to "Calls",
        3 to "Call signalling",
        4 to "Alarm",
        5 to "Notification",
        6 to "Ringtone",
        10 to "Notification event",
        11 to "Accessibility",
        12 to "Navigation",
        13 to "System sounds",
        14 to "Game",
        16 to "Assistant",
        17 to "Call assistant",
        1000 to "Emergency",
        1001 to "Safety",
        1002 to "Vehicle status",
        1003 to "Announcement",
    )

    fun label(usage: Int): String = labels[usage] ?: "Usage $usage"
}
