package com.swapnil.smart.aaos.hvac.audio

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

/** Records writes without applying them; [reportVolume] simulates the service's callback. */
class FakeCarAudioController(
    initial: CarAudioState = CarAudioState(
        connection = AudioConnection.Connected,
        zones = listOf(
            AudioZone(0, listOf(group(0, 0, usages = listOf(1, 14)), group(0, 1, usages = listOf(12, 16)))),
            AudioZone(1, listOf(group(1, 0, usages = listOf(1)))),
        ),
    ),
) : CarAudioController {

    override val state = MutableStateFlow(initial)

    val volumeWrites = mutableListOf<Pair<GroupKey, Int>>()
    val muteWrites = mutableListOf<Pair<GroupKey, Boolean>>()
    var failWith: Exception? = null

    fun reportVolume(key: GroupKey, volume: Int) = state.update { s ->
        s.copy(zones = s.zones.map { zone ->
            zone.copy(groups = zone.groups.map { if (it.key == key) it.copy(volume = volume) else it })
        })
    }

    private fun result(): Result<Unit> = failWith?.let { Result.failure(it) } ?: Result.success(Unit)

    override suspend fun setVolume(key: GroupKey, index: Int) = result().also { volumeWrites += key to index }
    override suspend fun setMuted(key: GroupKey, muted: Boolean) = result().also { muteWrites += key to muted }

    companion object {
        fun group(zone: Int, id: Int, volume: Int = 10, usages: List<Int> = emptyList(), blocked: Boolean = false) =
            VolumeGroup(
                zoneId = zone, id = id, name = "group $id", volume = volume, min = 0, max = 40,
                muted = false, blocked = blocked, attenuated = false, usages = usages,
            )
    }
}
