package com.swapnil.smart.aaos.ui.screens

import androidx.car.app.CarContext
import androidx.car.app.CarToast
import androidx.car.app.Screen
import androidx.car.app.model.Action
import androidx.car.app.model.ActionStrip
import androidx.car.app.model.CarColor
import androidx.car.app.model.CarIcon
import androidx.car.app.model.GridItem
import androidx.car.app.model.GridTemplate
import androidx.car.app.model.ItemList
import androidx.car.app.model.MessageTemplate
import androidx.car.app.model.Template
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.swapnil.smart.aaos.core.climate.HvacPresenter
import com.swapnil.smart.aaos.core.climate.HvacStatus
import com.swapnil.smart.aaos.core.climate.HvacUiState
import com.swapnil.smart.aaos.core.climate.HvacZone
import com.swapnil.smart.aaos.core.climate.ZoneUiState
import com.swapnil.smart.aaos.ui.AppIcons
import com.swapnil.smart.aaos.vehicle.VehicleControls
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * Climate in Smart AAOS: the same HvacPresenter and VHAL controller as the
 * Compose "Vehicle" app, rendered as a Car App Library template.
 *
 * Why a grid of one seat, not a list of both: every climate change (a tap, the
 * VHAL echo 2 s later, a change from the system bar) calls invalidate(), and
 * this host scrolls a refreshed list back to the top. The first version was a
 * ListTemplate whose rows carried -/+ buttons (~210 px each, ~340 px visible),
 * so tapping A/C further down jumped the list away from the finger. Six tiles
 * of one seat fit on screen with no scrolling, so a refresh moves nothing.
 *
 * Template limits that shaped it (car-app 1.7 bytecode): the header action
 * strip (ACTIONS_CONSTRAINTS_SIMPLE) allows 2 actions but only 1 custom title,
 * so the seat switch is the titled action and cabin power an icon-only one.
 * The host lays out 5 large tiles per row at 1280 px, so 5 tiles never scroll.
 *
 * Climate stays usable while driving: it is a driving function, and every
 * tile is a single glanceable tap.
 */
class ClimateScreen(carContext: CarContext) : Screen(carContext) {

    private val presenter = HvacPresenter(VehicleControls.climate(carContext), lifecycleScope)
    private var state: HvacUiState = presenter.uiState.value
    private var zone = HvacZone.DRIVER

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
            HvacStatus.Connecting -> GridTemplate.Builder()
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
        val z = s.zone(zone) ?: s.zones.firstOrNull()?.also { zone = it.zone }
        val builder = GridTemplate.Builder()
            .setTitle("${if (s.powerOn) "Climate" else "Climate off"}  ·  ${HvacPresenter.zoneLabel(zone)}")
            .setHeaderAction(Action.BACK)

        // Header: cabin power as an icon (green = on) and the seat switch as
        // the one titled action the strip allows. Five tiles is one row on
        // this host, so power cannot be a sixth tile without wrapping.
        val strip = ActionStrip.Builder().addAction(
            Action.Builder()
                .setIcon(if (s.powerOn) AppIcons.tinted(AppIcons.power(), CarColor.GREEN) else AppIcons.power())
                .setOnClickListener { presenter.onPowerToggle() }
                .build()
        )
        val other = s.zones.map { it.zone }.firstOrNull { it != zone }
        if (other != null) {
            strip.addAction(
                Action.Builder()
                    .setTitle(HvacPresenter.zoneLabel(other))
                    .setOnClickListener {
                        zone = other
                        invalidate()
                    }
                    .build()
            )
        }
        builder.setActionStrip(strip.build())

        val tiles = ItemList.Builder()
        if (z != null) zoneTiles(z).forEach(tiles::addItem)
        return builder.setSingleList(tiles.build()).build()
    }

    private fun zoneTiles(z: ZoneUiState): List<GridItem> {
        val on = z.enabled
        val temp = z.setpoint?.let { String.format(Locale.US, "%.1f °C", it) } ?: "–"
        val fan = z.fanSpeed?.let { "Speed $it" } ?: "–"
        // While the zone is off the tiles stay visible but inert, and say why.
        fun text(value: String) = if (on) value else "Zone off"
        return listOf(
            tile("Cooler", text(temp), AppIcons.minus(), on && z.canDecrease) {
                presenter.onTemperatureStep(z.zone, -1)
            },
            tile("Warmer", text(temp), AppIcons.plus(), on && z.canIncrease) {
                presenter.onTemperatureStep(z.zone, +1)
            },
            tile("Fan down", text(fan), AppIcons.fan(up = false), on && z.canFanDown) {
                presenter.onFanStep(z.zone, -1)
            },
            tile("Fan up", text(fan), AppIcons.fan(up = true), on && z.canFanUp) {
                presenter.onFanStep(z.zone, +1)
            },
            tile(
                title = if (z.acOn == true) "A/C on" else "A/C off",
                text = text(if (z.acOn == null) "Not available" else "Tap to switch"),
                icon = if (z.acOn == true) AppIcons.tinted(AppIcons.snowflake(), CarColor.BLUE) else AppIcons.snowflake(),
                enabled = on && z.acOn != null,
            ) { presenter.onAcToggle(z.zone) },
        )
    }

    /** A tile; without [enabled] it has no click listener, so the host shows it inert. */
    private fun tile(
        title: String,
        text: String,
        icon: CarIcon,
        enabled: Boolean,
        onClick: () -> Unit,
    ): GridItem {
        val item = GridItem.Builder()
            .setTitle(title)
            .setText(text)
            .setImage(icon, GridItem.IMAGE_TYPE_LARGE)
        if (enabled) item.setOnClickListener(onClick)
        return item.build()
    }
}
