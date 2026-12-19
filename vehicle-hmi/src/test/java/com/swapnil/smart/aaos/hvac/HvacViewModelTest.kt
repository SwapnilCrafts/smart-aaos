package com.swapnil.smart.aaos.hvac

import com.swapnil.smart.aaos.hvac.data.HvacConnection
import com.swapnil.smart.aaos.hvac.data.HvacZone
import com.swapnil.smart.aaos.hvac.ui.HvacStatus
import com.swapnil.smart.aaos.hvac.ui.HvacViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class HvacViewModelTest {

    private val dispatcher = StandardTestDispatcher()
    private lateinit var controller: FakeHvacController
    private lateinit var viewModel: HvacViewModel

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        controller = FakeHvacController()
        viewModel = HvacViewModel(controller)
    }

    @After
    fun tearDown() = Dispatchers.resetMain()

    /** uiState is WhileSubscribed, so a test has to keep a collector alive. */
    private fun TestScope.subscribe() {
        backgroundScope.launch { viewModel.uiState.collect() }
        runCurrent()
    }

    private fun setpoint(zone: HvacZone) = viewModel.uiState.value.zones.first { it.zone == zone }.setpoint

    @Test
    fun `temperature up writes one step above the reported value`() = runTest(dispatcher) {
        subscribe()

        viewModel.onTemperatureStep(HvacZone.DRIVER, +1)
        advanceUntilIdle()

        assertEquals(listOf(HvacZone.DRIVER to 22.5f), controller.temperatureWrites)
    }

    @Test
    fun `rapid taps build on the pending target, not the stale reported value`() = runTest(dispatcher) {
        subscribe()

        // The VHAL has not echoed anything between the two taps.
        viewModel.onTemperatureStep(HvacZone.DRIVER, +1)
        viewModel.onTemperatureStep(HvacZone.DRIVER, +1)
        runCurrent()

        assertEquals(listOf(HvacZone.DRIVER to 22.5f, HvacZone.DRIVER to 23f), controller.temperatureWrites)
        assertEquals(23f, setpoint(HvacZone.DRIVER))
    }

    @Test
    fun `no write at the top of the range`() = runTest(dispatcher) {
        controller.report { it.copy(temperatures = mapOf(HvacZone.DRIVER to 28f)) }
        subscribe()

        viewModel.onTemperatureStep(HvacZone.DRIVER, +1)
        advanceUntilIdle()

        assertTrue(controller.temperatureWrites.isEmpty())
        assertEquals(false, viewModel.uiState.value.zones.single().canIncrease)
    }

    @Test
    fun `pending setpoint clears once the VHAL reports it`() = runTest(dispatcher) {
        subscribe()
        viewModel.onTemperatureStep(HvacZone.DRIVER, +1)
        runCurrent()

        controller.report { it.copy(temperatures = it.temperatures + (HvacZone.DRIVER to 22.5f)) }
        runCurrent()
        // Another controller (e.g. a physical knob) now moves it; the screen must follow.
        controller.report { it.copy(temperatures = it.temperatures + (HvacZone.DRIVER to 20f)) }
        runCurrent()

        assertEquals(20f, setpoint(HvacZone.DRIVER))
    }

    @Test
    fun `pending setpoint times out if the VHAL settles elsewhere`() = runTest(dispatcher) {
        subscribe()
        viewModel.onTemperatureStep(HvacZone.DRIVER, +1)
        runCurrent()
        assertEquals(22.5f, setpoint(HvacZone.DRIVER))

        // The VHAL never reports 22.5 (clamped or overridden).
        advanceTimeBy(HvacViewModel.PENDING_TIMEOUT_MS + 1)
        runCurrent()

        assertEquals(22f, setpoint(HvacZone.DRIVER))
    }

    @Test
    fun `failed write reverts the setpoint and surfaces a message`() = runTest(dispatcher) {
        controller.failWith = IllegalArgumentException("out of range")
        subscribe()

        viewModel.onTemperatureStep(HvacZone.DRIVER, +1)
        advanceUntilIdle()

        assertEquals(22f, setpoint(HvacZone.DRIVER))
        assertNotNull(viewModel.uiState.value.message)

        viewModel.onMessageShown()
        runCurrent()
        assertNull(viewModel.uiState.value.message)
    }

    @Test
    fun `fan speed is clamped to the VHAL range`() = runTest(dispatcher) {
        controller.report { it.copy(fanSpeed = 6, fanRange = 1..6) }
        subscribe()

        viewModel.onFanStep(+1)
        viewModel.onFanStep(-1)
        advanceUntilIdle()

        assertEquals(listOf(5), controller.fanWrites)
        assertEquals(false, viewModel.uiState.value.canFanUp)
    }

    @Test
    fun `toggles write the inverse of the reported value`() = runTest(dispatcher) {
        subscribe()

        viewModel.onAcToggle()
        viewModel.onPowerToggle()
        advanceUntilIdle()

        assertEquals(listOf(true), controller.acWrites)
        assertEquals(listOf(false), controller.powerWrites)
    }

    @Test
    fun `zoned power - one zone off disables only that zone, button turns all off`() = runTest(dispatcher) {
        // Observed on the emulator: switching the driver area off from the system
        // bar leaves the passenger zone running.
        controller.report { it.copy(power = mapOf(HvacZone.DRIVER to false, HvacZone.PASSENGER to true)) }
        subscribe()

        val state = viewModel.uiState.value
        assertEquals(false, state.zones.first { it.zone == HvacZone.DRIVER }.enabled)
        assertEquals(true, state.zones.first { it.zone == HvacZone.PASSENGER }.enabled)
        assertEquals(false, state.cabinControlsEnabled)
        assertEquals(true, state.powerOn)

        viewModel.onPowerToggle()
        advanceUntilIdle()
        assertEquals(listOf(false), controller.powerWrites)
    }

    @Test
    fun `unavailable connection carries its reason to the screen`() = runTest(dispatcher) {
        controller.report { it.copy(connection = HvacConnection.Unavailable("no permission")) }
        subscribe()

        assertEquals(HvacStatus.Unavailable("no permission"), viewModel.uiState.value.status)
    }
}
