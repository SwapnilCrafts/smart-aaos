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
import androidx.car.app.model.Toggle
import androidx.car.app.versioning.CarAppApiLevels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.swapnil.smart.aaos.core.climate.HvacPresenter
import com.swapnil.smart.aaos.core.climate.HvacStatus
import com.swapnil.smart.aaos.core.climate.HvacUiState
import com.swapnil.smart.aaos.core.climate.ZoneUiState
import com.swapnil.smart.aaos.vehicle.VehicleControls
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * Climate in Smart AAOS: the same HvacPresenter and VHAL controller as the
 * Compose "Vehicle" app, rendered as a Car App Library template.
 *
 * Template rules that shaped the layout (car-app 1.7, checked in its bytecode):
 *  - a Row takes at most 2 custom actions, so temperature and fan are each a
 *    row with "-" and "+";
 *  - a Row with a Toggle can carry no actions and no click listener, so A/C
 *    is its own toggle row;
 *  - six rows total keeps the screen within the list limit hosts apply while
 *    driving, so cabin power lives in the header action strip.
 *
 * Climate stays usable while driving: it is a driving function, and the rows
 * are glanceable single taps, which is what distraction optimisation asks for.
 */
class ClimateScreen(carContext: CarContext) : Screen(carContext) {

    private val presenter = HvacPresenter(VehicleControls.climate(carContext), lifecycleScope)
    private var state: HvacUiState = presenter.uiState.value

    /** Row actions need Car API 6. Older hosts get a read-only screen. */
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
            HvacStatus.Connecting -> ListTemplate.Builder()
                .setTitle("Climate")
                .setHeaderAction(Action.BACK)
                .setLoading(true)
                .build()
            is HvacStatus.Unavailable -> MessageTemplate.Builder(status.reason)
                .setTitle("Climate unavailable")
                .setHeaderAction(Action.BACK)
                .build()
            HvacStatus.Ready -> climateTemplate(s)
        }
    }

    private fun climateTemplate(s: HvacUiState): Template {
        val builder = ListTemplate.Builder()
            .setTitle(if (s.powerOn) "Climate" else "Climate  ·  off")
            .setHeaderAction(Action.BACK)
            .setActionStrip(
                ActionStrip.Builder()
                    .addAction(
                        Action.Builder()
                            .setTitle(if (s.powerOn) "Turn off" else "Turn on")
                            .setOnClickListener { presenter.onPowerToggle() }
                            .build()
                    )
                    .build()
            )
        s.zones.forEach { zone ->
            builder.addSectionedList(
                SectionedItemList.create(zoneRows(zone), HvacPresenter.zoneLabel(zone.zone))
            )
        }
        return builder.build()
    }

    private fun zoneRows(zone: ZoneUiState): ItemList {
        val off = if (zone.enabled) "" else "  ·  zone off"
        val temperature = Row.Builder()
            .setTitle(zone.setpoint?.let { String.format(Locale.US, "%.1f °C", it) } ?: "–")
            .addText("Temperature$off")
        val fan = Row.Builder()
            .setTitle("Fan  ${zone.fanSpeed ?: "–"}")
            .addText("Speed$off")
        if (canAdjust) {
            temperature
                .addAction(step("−", zone.enabled && zone.canDecrease) { presenter.onTemperatureStep(zone.zone, -1) })
                .addAction(step("+", zone.enabled && zone.canIncrease) { presenter.onTemperatureStep(zone.zone, +1) })
            fan
                .addAction(step("−", zone.enabled && zone.canFanDown) { presenter.onFanStep(zone.zone, -1) })
                .addAction(step("+", zone.enabled && zone.canFanUp) { presenter.onFanStep(zone.zone, +1) })
        }

        val ac = Row.Builder().setTitle("A/C")
        if (zone.acOn != null) {
            ac.setToggle(
                Toggle.Builder { presenter.onAcToggle(zone.zone) }
                    .setChecked(zone.acOn == true)
                    .apply { if (canAdjust) setEnabled(zone.enabled) } // Car API 5+
                    .build()
            )
        } else {
            ac.addText("Not available")
        }

        return ItemList.Builder()
            .addItem(temperature.build())
            .addItem(fan.build())
            .addItem(ac.build())
            .build()
    }

    private fun step(label: String, enabled: Boolean, onClick: () -> Unit): Action =
        Action.Builder()
            .setTitle(label)
            .setEnabled(enabled)
            .setOnClickListener(onClick)
            .build()
}
