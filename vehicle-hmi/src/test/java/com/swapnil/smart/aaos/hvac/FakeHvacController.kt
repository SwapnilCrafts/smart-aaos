package com.swapnil.smart.aaos.hvac

import com.swapnil.smart.aaos.hvac.data.HvacConnection
import com.swapnil.smart.aaos.hvac.data.HvacController
import com.swapnil.smart.aaos.hvac.data.HvacState
import com.swapnil.smart.aaos.hvac.data.HvacZone
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

/**
 * Behaves like the VHAL as seen through CarPropertyManager: writes are
 * recorded but NOT applied. Tests call [report] to simulate the VHAL echoing a
 * value, which is exactly the async gap the ViewModel has to handle.
 */
class FakeHvacController(
    initial: HvacState = HvacState(
        connection = HvacConnection.Connected,
        power = mapOf(HvacZone.DRIVER to true, HvacZone.PASSENGER to true),
        acOn = false,
        fanSpeed = 3,
        temperatures = mapOf(HvacZone.DRIVER to 22f, HvacZone.PASSENGER to 22f),
    ),
) : HvacController {

    override val state = MutableStateFlow(initial)

    val temperatureWrites = mutableListOf<Pair<HvacZone, Float>>()
    val fanWrites = mutableListOf<Int>()
    val acWrites = mutableListOf<Boolean>()
    val powerWrites = mutableListOf<Boolean>()

    /** When set, every write fails with this. */
    var failWith: Exception? = null

    fun report(transform: (HvacState) -> HvacState) = state.update(transform)

    private fun result(): Result<Unit> = failWith?.let { Result.failure(it) } ?: Result.success(Unit)

    override suspend fun setPower(on: Boolean) = result().also { powerWrites += on }
    override suspend fun setAc(on: Boolean) = result().also { acWrites += on }
    override suspend fun setFanSpeed(speed: Int) = result().also { fanWrites += speed }
    override suspend fun setTemperature(zone: HvacZone, celsius: Float) =
        result().also { temperatureWrites += zone to celsius }
}
