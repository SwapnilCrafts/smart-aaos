package com.swapnil.smart.aaos.core.climate

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

/**
 * Behaves like the VHAL as seen through CarPropertyManager: writes are
 * recorded but NOT applied. Tests call [report] to simulate the VHAL echoing a
 * value, which is exactly the async gap the presenter has to handle.
 */
class FakeHvacController(
    initial: HvacState = HvacState(
        connection = HvacConnection.Connected,
        power = mapOf(HvacZone.DRIVER to true, HvacZone.PASSENGER to true),
        acOn = mapOf(HvacZone.DRIVER to false, HvacZone.PASSENGER to false),
        fanSpeed = mapOf(HvacZone.DRIVER to 3, HvacZone.PASSENGER to 3),
        temperatures = mapOf(HvacZone.DRIVER to 22f, HvacZone.PASSENGER to 22f),
    ),
) : HvacController {

    override val state = MutableStateFlow(initial)

    val temperatureWrites = mutableListOf<Pair<HvacZone, Float>>()
    val fanWrites = mutableListOf<Pair<HvacZone, Int>>()
    val acWrites = mutableListOf<Pair<HvacZone, Boolean>>()
    val powerWrites = mutableListOf<Boolean>()

    /** When set, every write fails with this. */
    var failWith: Exception? = null

    fun report(transform: (HvacState) -> HvacState) = state.update(transform)

    private fun result(): Result<Unit> = failWith?.let { Result.failure(it) } ?: Result.success(Unit)

    override suspend fun setPower(on: Boolean) = result().also { powerWrites += on }
    override suspend fun setAc(zone: HvacZone, on: Boolean) = result().also { acWrites += zone to on }
    override suspend fun setFanSpeed(zone: HvacZone, speed: Int) = result().also { fanWrites += zone to speed }
    override suspend fun setTemperature(zone: HvacZone, celsius: Float) =
        result().also { temperatureWrites += zone to celsius }
}
