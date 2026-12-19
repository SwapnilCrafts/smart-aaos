package com.swapnil.smart.aaos.core.climate

import com.swapnil.smart.aaos.core.PendingTargets
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlin.math.abs

sealed interface HvacStatus {
    data object Connecting : HvacStatus
    data object Ready : HvacStatus
    data class Unavailable(val reason: String) : HvacStatus
}

data class ZoneUiState(
    val zone: HvacZone,
    /** What the screen shows: the pending target while a change is in flight. */
    val setpoint: Float?,
    /** False while this zone's HVAC power is off: its controls are inert. */
    val enabled: Boolean,
    val canIncrease: Boolean,
    val canDecrease: Boolean,
    val acOn: Boolean?,
    /** Shown fan speed, pending target included. */
    val fanSpeed: Int?,
    val canFanUp: Boolean,
    val canFanDown: Boolean,
)

data class HvacUiState(
    val status: HvacStatus = HvacStatus.Connecting,
    /** True if any zone is powered. The power button switches the whole cabin. */
    val powerOn: Boolean = false,
    val fanRange: IntRange = 1..6,
    val zones: List<ZoneUiState> = emptyList(),
    val message: String? = null,
) {
    fun zone(zone: HvacZone): ZoneUiState? = zones.firstOrNull { it.zone == zone }
}

/**
 * Turns VHAL state into screen state and taps into writes. UI-toolkit neutral:
 * the Compose app wraps it in a ViewModel (scope = viewModelScope), the Car App
 * Library app owns one per Screen (scope = the Screen's lifecycleScope).
 *
 * Temperature and fan taps go through [PendingTargets]: each tap builds on the
 * pending target, so two quick taps on "+" are two steps, not one step written
 * twice, and the screen shows the target immediately as real HVAC panels do.
 */
class HvacPresenter(
    private val controller: HvacController,
    private val scope: CoroutineScope,
) {
    private val temperatures = PendingTargets<HvacZone, Float>(scope, PENDING_TIMEOUT_MS)
    private val fans = PendingTargets<HvacZone, Int>(scope, PENDING_TIMEOUT_MS)
    private val message = MutableStateFlow<String?>(null)

    val uiState: StateFlow<HvacUiState> =
        combine(controller.state, temperatures.values, fans.values, message, ::toUiState)
            .stateIn(
                scope,
                SharingStarted.WhileSubscribed(5_000),
                toUiState(controller.state.value, emptyMap(), emptyMap(), null),
            )

    init {
        scope.launch {
            controller.state.collect { reported ->
                val tolerance = reported.temperatureRange.step / 2
                temperatures.confirm { zone, target ->
                    reported.temperatures[zone]?.let { abs(it - target) < tolerance } == true
                }
                fans.confirm { zone, target -> reported.fanSpeed[zone] == target }
            }
        }
    }

    fun onTemperatureStep(zone: HvacZone, direction: Int) {
        val reported = controller.state.value
        val current = temperatures[zone] ?: reported.temperatures[zone] ?: return
        val range = reported.temperatureRange
        val target = range.snap(current + direction * range.step)
        if (target == current) return // already at the limit

        temperatures.hold(zone, target)
        scope.launch {
            controller.setTemperature(zone, target).onFailure { e ->
                temperatures.drop(zone)
                message.value = "Couldn't set temperature: ${e.message}"
            }
        }
    }

    fun onFanStep(zone: HvacZone, direction: Int) {
        val reported = controller.state.value
        val current = fans[zone] ?: reported.fanSpeed[zone] ?: return
        val target = (current + direction).coerceIn(reported.fanRange)
        if (target == current) return

        fans.hold(zone, target)
        scope.launch {
            controller.setFanSpeed(zone, target).onFailure { e ->
                fans.drop(zone)
                message.value = "Couldn't change fan speed: ${e.message}"
            }
        }
    }

    fun onAcToggle(zone: HvacZone) {
        val current = controller.state.value.acOn[zone] ?: return
        launchWrite("A/C") { controller.setAc(zone, !current) }
    }

    fun onPowerToggle() {
        val power = controller.state.value.power
        if (power.isEmpty()) return
        // Any zone on -> turn everything off; all off -> turn everything on.
        launchWrite("climate power") { controller.setPower(!power.values.any { it }) }
    }

    fun onMessageShown() {
        message.value = null
    }

    private fun launchWrite(what: String, write: suspend () -> Result<Unit>) {
        scope.launch {
            write().onFailure { e -> message.value = "Couldn't change $what: ${e.message}" }
        }
    }

    private fun toUiState(
        reported: HvacState,
        pendingTemps: Map<HvacZone, Float>,
        pendingFans: Map<HvacZone, Int>,
        message: String?,
    ): HvacUiState {
        val status = when (val c = reported.connection) {
            HvacConnection.Connecting -> HvacStatus.Connecting
            HvacConnection.Connected -> HvacStatus.Ready
            is HvacConnection.Unavailable -> HvacStatus.Unavailable(c.reason)
        }
        val range = reported.temperatureRange
        val fanRange = reported.fanRange
        val zones = HvacZone.entries.mapNotNull { zone ->
            val setpoint = pendingTemps[zone] ?: reported.temperatures[zone]
            val fan = pendingFans[zone] ?: reported.fanSpeed[zone]
            val ac = reported.acOn[zone]
            if (setpoint == null && fan == null && ac == null) return@mapNotNull null
            ZoneUiState(
                zone = zone,
                setpoint = setpoint,
                enabled = reported.power[zone] == true,
                canIncrease = setpoint != null && setpoint < range.max,
                canDecrease = setpoint != null && setpoint > range.min,
                acOn = ac,
                fanSpeed = fan,
                canFanUp = fan != null && fan < fanRange.last,
                canFanDown = fan != null && fan > fanRange.first,
            )
        }
        return HvacUiState(
            status = status,
            powerOn = reported.power.values.any { it },
            fanRange = fanRange,
            zones = zones,
            message = message,
        )
    }

    companion object {
        const val PENDING_TIMEOUT_MS = 2_000L

        fun zoneLabel(zone: HvacZone): String = when (zone) {
            HvacZone.DRIVER -> "Driver"
            HvacZone.PASSENGER -> "Passenger"
        }
    }
}
