package com.swapnil.smart.aaos.core.climate

import kotlinx.coroutines.flow.StateFlow

/**
 * Climate control, independent of how the car is reached.
 *
 * The production implementation is [CarHvacController] (VHAL via
 * CarPropertyManager); tests use a fake. Keeping android.car out of this
 * interface is what lets [HvacPresenter] be unit-tested on the JVM.
 *
 * Every setter returns once the write is *accepted*, not once it has taken
 * effect: the new value arrives later through [state].
 */
interface HvacController {
    val state: StateFlow<HvacState>

    /** Cabin-wide: every zone's power area. */
    suspend fun setPower(on: Boolean): Result<Unit>
    suspend fun setAc(zone: HvacZone, on: Boolean): Result<Unit>
    suspend fun setFanSpeed(zone: HvacZone, speed: Int): Result<Unit>
    suspend fun setTemperature(zone: HvacZone, celsius: Float): Result<Unit>
}
