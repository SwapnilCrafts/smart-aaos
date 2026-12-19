package com.swapnil.smart.aaos.hvac.data

import kotlinx.coroutines.flow.StateFlow

/**
 * Climate control, independent of how the car is reached.
 *
 * The production implementation is [CarHvacController] (VHAL via
 * CarPropertyManager); tests use a fake. Keeping android.car out of this
 * interface is what lets the ViewModel be unit-tested on the JVM.
 *
 * Every setter returns once the write is *accepted*, not once it has taken
 * effect: the new value arrives later through [state].
 */
interface HvacController {
    val state: StateFlow<HvacState>

    suspend fun setPower(on: Boolean): Result<Unit>
    suspend fun setAc(on: Boolean): Result<Unit>
    suspend fun setFanSpeed(speed: Int): Result<Unit>
    suspend fun setTemperature(zone: HvacZone, celsius: Float): Result<Unit>
}
