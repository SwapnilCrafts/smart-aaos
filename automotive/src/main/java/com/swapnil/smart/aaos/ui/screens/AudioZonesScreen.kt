package com.swapnil.smart.aaos.ui.screens

import androidx.car.app.CarContext
import androidx.car.app.CarToast
import androidx.car.app.Screen
import androidx.car.app.model.Action
import androidx.car.app.model.ActionStrip
import androidx.car.app.model.ItemList
import androidx.car.app.model.ListTemplate
import androidx.car.app.model.MessageTemplate
import androidx.car.app.model.Row
import androidx.car.app.model.SectionedItemList
import androidx.car.app.model.Template
import androidx.car.app.versioning.CarAppApiLevels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.swapnil.smart.aaos.core.audio.AudioPresenter
import com.swapnil.smart.aaos.core.audio.AudioStatus
import com.swapnil.smart.aaos.core.audio.AudioUiState
import com.swapnil.smart.aaos.core.audio.VolumeGroupUi
import com.swapnil.smart.aaos.vehicle.VehicleControls
import kotlinx.coroutines.launch

/**
 * Car audio zones and volume groups, from the same AudioPresenter as the
 * Compose app.
 *
 * Templates have no slider, so each group is a row with "-" / "+" actions that
 * step a tenth of the range (AudioPresenter.onVolumeStep writes each step at
 * once, building on the pending value like HVAC taps). Tapping the row toggles
 * mute. One zone is shown at a time; the header action switches zones.
 */
class AudioZonesScreen(carContext: CarContext) : Screen(carContext) {

    private val presenter = AudioPresenter(VehicleControls.audio(carContext), lifecycleScope)
    private var state: AudioUiState = presenter.uiState.value

    private val canAdjust = carContext.carAppApiLevel >= CarAppApiLevels.LEVEL_6

    init {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                presenter.uiState.collect { latest ->
                    latest.message?.let {
                        CarToast.makeText(carContext, it, CarToast.LENGTH_LONG).show()
                        presenter.onMessageShown()
                    }
                    state = latest
                    invalidate()
                }
            }
        }
    }

    override fun onGetTemplate(): Template {
        val s = state
        return when (val status = s.status) {
            AudioStatus.Connecting -> ListTemplate.Builder()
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
        val builder = ListTemplate.Builder()
            .setTitle("Audio  ·  ${current?.label ?: "–"}")
            .setHeaderAction(Action.BACK)

        // Cycle to the next zone; with one zone there is nothing to switch.
        if (s.zones.size > 1) {
            val index = s.zones.indexOf(current)
            val next = s.zones[(index + 1) % s.zones.size]
            builder.setActionStrip(
                ActionStrip.Builder()
                    .addAction(
                        Action.Builder()
                            .setTitle(next.label)
                            .setOnClickListener { presenter.onZoneSelected(next.id) }
                            .build()
                    )
                    .build()
            )
        }

        val rows = ItemList.Builder()
        s.groups.forEach { rows.addItem(groupRow(it)) }
        if (s.groups.isEmpty()) {
            rows.addItem(Row.Builder().setTitle("No volume groups in this zone").build())
        }
        return builder
            .addSectionedList(SectionedItemList.create(rows.build(), "Volume groups"))
            .build()
    }

    private fun groupRow(group: VolumeGroupUi): Row {
        val percent = if (group.max > group.min) {
            (group.value - group.min) * 100 / (group.max - group.min)
        } else 0
        val status = when {
            !group.enabled -> "blocked"
            group.muted -> "muted"
            group.attenuated -> "$percent%  ·  ducked"
            else -> "$percent%"
        }
        val row = Row.Builder()
            .setTitle("${group.title}  ·  $status")
            .addText(group.usages.ifBlank { "No usages" })

        if (group.enabled) {
            row.setOnClickListener { presenter.onMuteToggle(group.key) }
            if (canAdjust) {
                val step = maxOf(1, (group.max - group.min) / 10)
                row.addAction(volumeAction("−", group.value > group.min) {
                    presenter.onVolumeStep(group.key, -1, step)
                })
                row.addAction(volumeAction("+", group.value < group.max) {
                    presenter.onVolumeStep(group.key, +1, step)
                })
            }
        }
        return row.build()
    }

    private fun volumeAction(label: String, enabled: Boolean, onClick: () -> Unit): Action =
        Action.Builder()
            .setTitle(label)
            .setEnabled(enabled)
            .setOnClickListener(onClick)
            .build()
}
