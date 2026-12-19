package com.swapnil.smart.aaos.core.climate

import kotlin.math.roundToInt

/** Cabin zones this app controls. Mapped to VHAL seat areas at runtime. */
enum class HvacZone { DRIVER, PASSENGER }

/**
 * Valid setpoints for HVAC_TEMPERATURE_SET, in Celsius.
 *
 * The VHAL publishes these in the property's configArray as tenths of a degree:
 * [minC*10, maxC*10, stepC*10, minF*10, maxF*10, stepF*10].
 */
data class TemperatureRange(val min: Float, val max: Float, val step: Float) {

    /** Rounds [celsius] to the nearest valid step and clamps it into range. */
    fun snap(celsius: Float): Float {
        val steps = ((celsius - min) / step).roundToInt()
        return (min + steps * step).coerceIn(min, max)
    }

    companion object {
        /** Used when the VHAL config does not describe a range. */
        val DEFAULT = TemperatureRange(min = 16f, max = 28f, step = 0.5f)

        /** Parses the configArray layout described above, or null if absent. */
        fun fromConfigArray(configArray: List<Int>): TemperatureRange? {
            if (configArray.size < 3 || configArray[2] <= 0) return null
            val min = configArray[0] / 10f
            val max = configArray[1] / 10f
            if (max <= min) return null
            return TemperatureRange(min, max, configArray[2] / 10f)
        }
    }
}

sealed interface HvacConnection {
    data object Connecting : HvacConnection
    data object Connected : HvacConnection
    /** HVAC cannot be used; [reason] is shown to the user and logged. */
    data class Unavailable(val reason: String) : HvacConnection
}

/**
 * Last values *reported by the VHAL*. Null means "not reported (yet)".
 *
 * Nothing in here is written optimistically: a write can be rejected, clamped,
 * or overridden by another controller (physical knobs, rear panel, a phone
 * app), so the VHAL stays the single source of truth.
 */
data class HvacState(
    val connection: HvacConnection = HvacConnection.Connecting,
    /**
     * HVAC_POWER_ON is zoned on most VHALs (on the emulator: area 1 = driver,
     * area 4 = passenger), so one zone can be off while the other runs.
     */
    val power: Map<HvacZone, Boolean> = emptyMap(),
    /** HVAC_AC_ON per zone. Per seat on the emulator (areas 1, 4, 0x10, 0x20, 0x40). */
    val acOn: Map<HvacZone, Boolean> = emptyMap(),
    /** HVAC_FAN_SPEED per zone, also per seat on the emulator. */
    val fanSpeed: Map<HvacZone, Int> = emptyMap(),
    val fanRange: IntRange = 1..6,
    val temperatures: Map<HvacZone, Float> = emptyMap(),
    val temperatureRange: TemperatureRange = TemperatureRange.DEFAULT,
)
