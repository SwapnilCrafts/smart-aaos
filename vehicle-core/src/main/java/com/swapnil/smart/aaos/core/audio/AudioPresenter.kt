package com.swapnil.smart.aaos.core.audio

import com.swapnil.smart.aaos.core.PendingTargets
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

sealed interface AudioStatus {
    data object Connecting : AudioStatus
    data object Ready : AudioStatus
    data class Unavailable(val reason: String) : AudioStatus
}

data class ZoneTab(val id: Int, val label: String)

data class VolumeGroupUi(
    val key: GroupKey,
    val title: String,
    /** Usages routed through the group, e.g. "Media, Game, Unknown". */
    val usages: String,
    /** Shown value: the drag position while the user is moving the slider. */
    val value: Int,
    val min: Int,
    val max: Int,
    val muted: Boolean,
    val enabled: Boolean,
    val attenuated: Boolean,
)

data class AudioUiState(
    val status: AudioStatus = AudioStatus.Connecting,
    val zones: List<ZoneTab> = emptyList(),
    val selectedZone: Int? = null,
    val groups: List<VolumeGroupUi> = emptyList(),
    val message: String? = null,
)

/**
 * Volume groups per audio zone. UI-toolkit neutral, like HvacPresenter.
 *
 * A slider emits dozens of values per second; each would be a Binder call into
 * CarAudioService and a volume change on the amplifier. So dragging only moves
 * a pending value, and one write happens when the finger lifts. Template UIs
 * without a slider use [onVolumeStep], which writes immediately.
 */
class AudioPresenter(
    private val controller: CarAudioController,
    private val scope: CoroutineScope,
) {
    private val pending = PendingTargets<GroupKey, Int>(scope, PENDING_TIMEOUT_MS)
    private val selectedZone = MutableStateFlow<Int?>(null)
    private val message = MutableStateFlow<String?>(null)

    val uiState: StateFlow<AudioUiState> =
        combine(controller.state, pending.values, selectedZone, message, ::toUiState)
            .stateIn(
                scope,
                SharingStarted.WhileSubscribed(5_000),
                toUiState(controller.state.value, emptyMap(), null, null),
            )

    init {
        scope.launch {
            controller.state.collect { reported ->
                pending.confirm { key, target -> reported.group(key)?.volume == target }
            }
        }
    }

    fun onZoneSelected(zoneId: Int) {
        selectedZone.value = zoneId
    }

    fun onVolumeChange(key: GroupKey, value: Int) {
        val group = controller.state.value.group(key) ?: return
        // Still dragging: no timeout yet.
        pending.hold(key, value.coerceIn(group.min, group.max), expire = false)
    }

    fun onVolumeChangeFinished(key: GroupKey) {
        val target = pending[key] ?: return
        if (controller.state.value.group(key)?.volume == target) {
            pending.drop(key) // dragged back to where it was
            return
        }
        pending.startTimeout(key)
        write(key, target)
    }

    /** One step up or down, building on a pending value like HVAC taps do. */
    fun onVolumeStep(key: GroupKey, direction: Int, step: Int = 1) {
        val group = controller.state.value.group(key) ?: return
        val current = pending[key] ?: group.volume
        val target = (current + direction * step).coerceIn(group.min, group.max)
        if (target == current) return
        pending.hold(key, target)
        write(key, target)
    }

    fun onMuteToggle(key: GroupKey) {
        val group = controller.state.value.group(key) ?: return
        scope.launch {
            controller.setMuted(key, !group.muted).onFailure { e ->
                message.value = "Couldn't change mute: ${e.message}"
            }
        }
    }

    fun onMessageShown() {
        message.value = null
    }

    private fun write(key: GroupKey, target: Int) {
        scope.launch {
            controller.setVolume(key, target).onFailure { e ->
                pending.drop(key)
                message.value = "Couldn't change volume: ${e.message}"
            }
        }
    }

    private fun toUiState(
        reported: CarAudioState,
        pendingValues: Map<GroupKey, Int>,
        selected: Int?,
        message: String?,
    ): AudioUiState {
        val status = when (val c = reported.connection) {
            AudioConnection.Connecting -> AudioStatus.Connecting
            AudioConnection.Connected -> AudioStatus.Ready
            is AudioConnection.Unavailable -> AudioStatus.Unavailable(c.reason)
        }
        val zone = reported.zones.firstOrNull { it.id == selected }
            ?: reported.zones.firstOrNull { it.isPrimary }
            ?: reported.zones.firstOrNull()
        return AudioUiState(
            status = status,
            zones = reported.zones.map { ZoneTab(it.id, zoneLabel(it)) },
            selectedZone = zone?.id,
            groups = zone?.groups.orEmpty().map { group ->
                VolumeGroupUi(
                    key = group.key,
                    title = titleFor(group),
                    usages = group.usages.joinToString { AudioUsages.label(it) },
                    value = pendingValues[group.key] ?: group.volume,
                    min = group.min,
                    max = group.max,
                    muted = group.muted,
                    enabled = !group.blocked,
                    attenuated = group.attenuated,
                )
            },
            message = message,
        )
    }

    companion object {
        const val PENDING_TIMEOUT_MS = 2_000L

        /** Most recognisable usage first: that is what a driver thinks the slider is. */
        private val TITLE_PRIORITY = listOf(1, 12, 2, 16, 6, 4, 5, 13, 1000, 1001, 1002, 1003)

        fun zoneLabel(zone: AudioZone): String =
            if (zone.isPrimary) "Cabin" else "Rear ${zone.id}"

        /**
         * Group names are OEM config strings (often just "group 0"), so the
         * title comes from the most important usage routed through the group.
         */
        fun titleFor(group: VolumeGroup): String {
            val usage = TITLE_PRIORITY.firstOrNull { it in group.usages }
            return when {
                usage != null -> AudioUsages.label(usage)
                group.name.isNotBlank() -> group.name
                else -> "Group ${group.id}"
            }
        }
    }
}
