package com.swapnil.smart.aaos.ui.screens

import androidx.car.app.CarContext
import androidx.car.app.CarToast
import androidx.car.app.Screen
import androidx.car.app.model.Action
import androidx.car.app.model.ActionStrip
import androidx.car.app.model.CarColor
import androidx.car.app.model.GridItem
import androidx.car.app.model.GridTemplate
import androidx.car.app.model.ItemList
import androidx.car.app.model.MessageTemplate
import androidx.car.app.model.Template
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.swapnil.smart.aaos.core.audio.AudioPresenter
import com.swapnil.smart.aaos.core.audio.AudioStatus
import com.swapnil.smart.aaos.core.audio.AudioUiState
import com.swapnil.smart.aaos.core.audio.GroupKey
import com.swapnil.smart.aaos.core.audio.VolumeGroupUi
import com.swapnil.smart.aaos.ui.AppIcons
import com.swapnil.smart.aaos.vehicle.VehicleControls
import kotlinx.coroutines.launch

/**
 * Car audio zones and volume groups, from the same AudioPresenter as the
 * Compose app.
 *
 * Grids, never lists, for the same reason as ClimateScreen: each volume change
 * calls invalidate() and this host scrolls a refreshed list back to the top,
 * so a list of rows with -/+ buttons jumped away from the finger. Here a zone
 * is one row of tiles (one per volume group; 4 in the cabin, 2 per rear zone),
 * and a group opens [VolumeGroupScreen]: quieter, louder, mute. Nothing
 * scrolls, so a refresh moves nothing.
 */
class AudioZonesScreen(carContext: CarContext) : Screen(carContext) {

    /** Shared with VolumeGroupScreen; lives while this screen is on the stack. */
    private val presenter = AudioPresenter(VehicleControls.audio(carContext), lifecycleScope)
    private var state: AudioUiState = presenter.uiState.value

    init {
        collectInto(this, presenter) { state = it }
    }

    override fun onGetTemplate(): Template {
        val s = state
        return when (val status = s.status) {
            AudioStatus.Connecting -> GridTemplate.Builder()
                .setTitle("Audio")
                .setHeaderAction(Action.BACK)
                .setLoading(true)
                .build()
            is AudioStatus.Unavailable -> MessageTemplate.Builder(status.reason)
                .setTitle("Audio zones unavailable")
                .setHeaderAction(Action.BACK)
                .build()
            AudioStatus.Ready -> zoneTemplate(s)
        }
    }

    private fun zoneTemplate(s: AudioUiState): Template {
        val current = s.zones.firstOrNull { it.id == s.selectedZone }
        val builder = GridTemplate.Builder()
            .setTitle("Audio  ·  ${current?.label ?: "–"}")
            .setHeaderAction(Action.BACK)

        builderStrip(s)?.let { builder.setActionStrip(it) }

        if (s.groups.isEmpty()) {
            return MessageTemplate.Builder("No volume groups in this zone")
                .setTitle("Audio  ·  ${current?.label ?: "–"}")
                .setHeaderAction(Action.BACK)
                .apply { builderStrip(s)?.let { setActionStrip(it) } }
                .build()
        }

        val tiles = ItemList.Builder()
        s.groups.forEach { group ->
            val item = GridItem.Builder()
                .setTitle(group.title)
                .setText(levelText(group))
                .setImage(speakerIcon(group), GridItem.IMAGE_TYPE_LARGE)
            if (group.enabled) {
                item.setOnClickListener {
                    screenManager.push(VolumeGroupScreen(carContext, presenter, group.key))
                }
            }
            tiles.addItem(item.build())
        }
        return builder.setSingleList(tiles.build()).build()
    }

    /** Cycles to the next zone; null with one zone, as there is nothing to switch. */
    private fun builderStrip(s: AudioUiState): ActionStrip? {
        if (s.zones.size < 2) return null
        val current = s.zones.firstOrNull { it.id == s.selectedZone }
        val next = s.zones[(s.zones.indexOf(current) + 1) % s.zones.size]
        return ActionStrip.Builder()
            .addAction(
                Action.Builder()
                    .setTitle(next.label)
                    .setOnClickListener { presenter.onZoneSelected(next.id) }
                    .build()
            )
            .build()
    }

    companion object {
        fun percent(group: VolumeGroupUi): Int =
            if (group.max > group.min) (group.value - group.min) * 100 / (group.max - group.min) else 0

        fun levelText(group: VolumeGroupUi): String = when {
            !group.enabled -> "Blocked"
            group.muted -> "Muted"
            group.attenuated -> "${percent(group)}%  ·  ducked"
            else -> "${percent(group)}%"
        }

        fun speakerIcon(group: VolumeGroupUi) =
            if (group.muted) AppIcons.tinted(AppIcons.speaker(muted = true), CarColor.RED)
            else AppIcons.speaker(muted = false)

        /** Mirrors the presenter's uiState into [screen] while it is STARTED. */
        fun collectInto(screen: Screen, presenter: AudioPresenter, onState: (AudioUiState) -> Unit) {
            screen.lifecycleScope.launch {
                screen.repeatOnLifecycle(Lifecycle.State.STARTED) {
                    presenter.uiState.collect { latest ->
                        latest.message?.let {
                            CarToast.makeText(screen.carContext, it, CarToast.LENGTH_LONG).show()
                            presenter.onMessageShown()
                        }
                        onState(latest)
                        screen.invalidate()
                    }
                }
            }
        }
    }
}

/**
 * One volume group: quieter, louder, mute. Three tiles, no scrolling.
 * Each step is a tenth of the group's range, written at once through
 * AudioPresenter.onVolumeStep (it builds on the pending value, so fast taps add up).
 */
class VolumeGroupScreen(
    carContext: CarContext,
    private val presenter: AudioPresenter,
    private val key: GroupKey,
) : Screen(carContext) {

    private var state: AudioUiState = presenter.uiState.value

    init {
        AudioZonesScreen.collectInto(this, presenter) { state = it }
    }

    override fun onGetTemplate(): Template {
        val group = state.groups.firstOrNull { it.key == key }
            ?: return MessageTemplate.Builder("This volume group is no longer available")
                .setTitle("Audio")
                .setHeaderAction(Action.BACK)
                .build()

        val step = maxOf(1, (group.max - group.min) / 10)
        val enabled = group.enabled
        val zone = state.zones.firstOrNull { it.id == key.zoneId }?.label ?: "Zone ${key.zoneId}"

        fun tile(title: String, icon: androidx.car.app.model.CarIcon, active: Boolean, onClick: () -> Unit) =
            GridItem.Builder()
                .setTitle(title)
                .setText(AudioZonesScreen.levelText(group))
                .setImage(icon, GridItem.IMAGE_TYPE_LARGE)
                .apply { if (active) setOnClickListener(onClick) }
                .build()

        val tiles = ItemList.Builder()
            .addItem(tile("Quieter", AppIcons.minus(), enabled && group.value > group.min) {
                presenter.onVolumeStep(key, -1, step)
            })
            .addItem(tile("Louder", AppIcons.plus(), enabled && group.value < group.max) {
                presenter.onVolumeStep(key, +1, step)
            })
            .addItem(tile(if (group.muted) "Unmute" else "Mute", AudioZonesScreen.speakerIcon(group), enabled) {
                presenter.onMuteToggle(key)
            })
            .build()

        return GridTemplate.Builder()
            .setTitle("${group.title}  ·  $zone")
            .setHeaderAction(Action.BACK)
            .setSingleList(tiles)
            .build()
    }
}
