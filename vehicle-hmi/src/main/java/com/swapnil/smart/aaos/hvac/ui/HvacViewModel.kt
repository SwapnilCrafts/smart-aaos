package com.swapnil.smart.aaos.hvac.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.swapnil.smart.aaos.hvac.data.HvacConnection
import com.swapnil.smart.aaos.hvac.data.HvacController
import com.swapnil.smart.aaos.hvac.data.HvacState
import com.swapnil.smart.aaos.hvac.data.HvacZone
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject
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
    /** False while this zone's HVAC power is off. */
    val enabled: Boolean,
    val canIncrease: Boolean,
    val canDecrease: Boolean,
)

data class HvacUiState(
    val status: HvacStatus = HvacStatus.Connecting,
    /** True if any zone is powered. The power button switches the whole cabin. */
    val powerOn: Boolean = false,
    /** A/C and fan follow the driver zone's power, as they act on its area. */
    val cabinControlsEnabled: Boolean = false,
    val acOn: Boolean = false,
    val fanSpeed: Int? = null,
    val canFanUp: Boolean = false,
    val canFanDown: Boolean = false,
    val zones: List<ZoneUiState> = emptyList(),
    val message: String? = null,
)

/**
 * Turns VHAL state into screen state and taps into writes.
 *
 * Pending setpoints: setProperty returns before the VHAL echoes the new value,
 * so two quick taps on "+" would both read the old temperature and both write
 * old+0.5 - one step instead of two. Each tap therefore builds on the pending
 * target, and the screen shows that target immediately (as real HVAC panels
 * do). A pending value is dropped when the VHAL reports it, when the write
 * fails, or after [PENDING_TIMEOUT_MS] if the VHAL settled on something else
 * (clamped, or overridden by another controller).
 */
@HiltViewModel
class HvacViewModel @Inject constructor(
    private val controller: HvacController,
) : ViewModel() {

    private val pending = MutableStateFlow<Map<HvacZone, Float>>(emptyMap())
    private val message = MutableStateFlow<String?>(null)
    private val pendingTimeouts = mutableMapOf<HvacZone, Job>()

    val uiState: StateFlow<HvacUiState> =
        combine(controller.state, pending, message, ::toUiState)
            .stateIn(
                viewModelScope,
                SharingStarted.WhileSubscribed(5_000),
                toUiState(controller.state.value, emptyMap(), null),
            )

    init {
        viewModelScope.launch {
            controller.state.collect { reported ->
                val tolerance = reported.temperatureRange.step / 2
                pending.update { targets ->
                    targets.filterNot { (zone, target) ->
                        reported.temperatures[zone]?.let { abs(it - target) < tolerance } == true
                    }
                }
            }
        }
    }

    fun onTemperatureStep(zone: HvacZone, direction: Int) {
        val reported = controller.state.value
        val current = pending.value[zone] ?: reported.temperatures[zone] ?: return
        val range = reported.temperatureRange
        val target = range.snap(current + direction * range.step)
        if (target == current) return // already at the limit

        pending.update { it + (zone to target) }
        pendingTimeouts.remove(zone)?.cancel()
        pendingTimeouts[zone] = viewModelScope.launch {
            delay(PENDING_TIMEOUT_MS)
            pending.update { it - zone }
        }

        viewModelScope.launch {
            controller.setTemperature(zone, target).onFailure { e ->
                pending.update { it - zone }
                message.value = "Couldn't set temperature: ${e.message}"
            }
        }
    }

    fun onFanStep(direction: Int) {
        val reported = controller.state.value
        val current = reported.fanSpeed ?: return
        val target = (current + direction).coerceIn(reported.fanRange)
        if (target == current) return
        launchWrite("fan speed") { controller.setFanSpeed(target) }
    }

    fun onAcToggle() {
        val current = controller.state.value.acOn ?: return
        launchWrite("A/C") { controller.setAc(!current) }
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
        viewModelScope.launch {
            write().onFailure { e -> message.value = "Couldn't change $what: ${e.message}" }
        }
    }

    private fun toUiState(
        reported: HvacState,
        pendingTargets: Map<HvacZone, Float>,
        message: String?,
    ): HvacUiState {
        val status = when (val c = reported.connection) {
            HvacConnection.Connecting -> HvacStatus.Connecting
            HvacConnection.Connected -> HvacStatus.Ready
            is HvacConnection.Unavailable -> HvacStatus.Unavailable(c.reason)
        }
        val range = reported.temperatureRange
        val zones = HvacZone.entries.mapNotNull { zone ->
            val setpoint = pendingTargets[zone] ?: reported.temperatures[zone] ?: return@mapNotNull null
            ZoneUiState(
                zone = zone,
                setpoint = setpoint,
                enabled = reported.power[zone] == true,
                canIncrease = setpoint < range.max,
                canDecrease = setpoint > range.min,
            )
        }
        val fan = reported.fanSpeed
        return HvacUiState(
            status = status,
            powerOn = reported.power.values.any { it },
            cabinControlsEnabled = reported.power[HvacZone.DRIVER] == true,
            acOn = reported.acOn == true,
            fanSpeed = fan,
            canFanUp = fan != null && fan < reported.fanRange.last,
            canFanDown = fan != null && fan > reported.fanRange.first,
            zones = zones,
            message = message,
        )
    }

    companion object {
        const val PENDING_TIMEOUT_MS = 2_000L
    }
}
