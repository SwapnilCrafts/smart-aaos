package com.swapnil.smart.aaos.core.climate

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class HvacPresenterTest {

    private val controller = FakeHvacController()
    private lateinit var presenter: HvacPresenter

    /**
     * The presenter runs in backgroundScope (it collects forever, like a
     * ViewModel), and uiState is WhileSubscribed, so a collector is kept alive.
     */
    private fun TestScope.start() {
        presenter = HvacPresenter(controller, backgroundScope)
        backgroundScope.launch { presenter.uiState.collect() }
        runCurrent()
    }

    private fun zone(zone: HvacZone) = presenter.uiState.value.zone(zone)!!

    @Test
    fun `temperature up writes one step above the reported value`() = runTest {
        start()

        presenter.onTemperatureStep(HvacZone.DRIVER, +1)
        runCurrent()

        assertEquals(listOf(HvacZone.DRIVER to 22.5f), controller.temperatureWrites)
    }

    @Test
    fun `rapid taps build on the pending target, not the stale reported value`() = runTest {
        start()

        // The VHAL has not echoed anything between the two taps.
        presenter.onTemperatureStep(HvacZone.DRIVER, +1)
        presenter.onTemperatureStep(HvacZone.DRIVER, +1)
        runCurrent()

        assertEquals(listOf(HvacZone.DRIVER to 22.5f, HvacZone.DRIVER to 23f), controller.temperatureWrites)
        assertEquals(23f, zone(HvacZone.DRIVER).setpoint)
    }

    @Test
    fun `no write at the top of the range`() = runTest {
        controller.report { it.copy(temperatures = mapOf(HvacZone.DRIVER to 28f)) }
        start()

        presenter.onTemperatureStep(HvacZone.DRIVER, +1)
        runCurrent()

        assertTrue(controller.temperatureWrites.isEmpty())
        assertEquals(false, zone(HvacZone.DRIVER).canIncrease)
    }

    @Test
    fun `pending setpoint clears once the VHAL reports it`() = runTest {
        start()
        presenter.onTemperatureStep(HvacZone.DRIVER, +1)
        runCurrent()

        controller.report { it.copy(temperatures = it.temperatures + (HvacZone.DRIVER to 22.5f)) }
        runCurrent()
        // Another controller (e.g. a physical knob) now moves it; the screen must follow.
        controller.report { it.copy(temperatures = it.temperatures + (HvacZone.DRIVER to 20f)) }
        runCurrent()

        assertEquals(20f, zone(HvacZone.DRIVER).setpoint)
    }

    @Test
    fun `pending setpoint times out if the VHAL settles elsewhere`() = runTest {
        start()
        presenter.onTemperatureStep(HvacZone.DRIVER, +1)
        runCurrent()
        assertEquals(22.5f, zone(HvacZone.DRIVER).setpoint)

        // The VHAL never reports 22.5 (clamped or overridden).
        advanceTimeBy(HvacPresenter.PENDING_TIMEOUT_MS + 1)
        runCurrent()

        assertEquals(22f, zone(HvacZone.DRIVER).setpoint)
    }

    @Test
    fun `failed write reverts the setpoint and surfaces a message`() = runTest {
        controller.failWith = IllegalArgumentException("out of range")
        start()

        presenter.onTemperatureStep(HvacZone.DRIVER, +1)
        runCurrent()

        assertEquals(22f, zone(HvacZone.DRIVER).setpoint)
        assertNotNull(presenter.uiState.value.message)

        presenter.onMessageShown()
        runCurrent()
        assertNull(presenter.uiState.value.message)
    }

    @Test
    fun `fan speed is per zone and clamped to the VHAL range`() = runTest {
        controller.report { it.copy(fanSpeed = mapOf(HvacZone.DRIVER to 6, HvacZone.PASSENGER to 2), fanRange = 1..6) }
        start()

        presenter.onFanStep(HvacZone.DRIVER, +1) // already at max: no write
        presenter.onFanStep(HvacZone.PASSENGER, +1)
        runCurrent()

        assertEquals(listOf(HvacZone.PASSENGER to 3), controller.fanWrites)
        assertEquals(false, zone(HvacZone.DRIVER).canFanUp)
        assertEquals(true, zone(HvacZone.PASSENGER).canFanUp)
    }

    @Test
    fun `rapid fan taps build on the pending speed`() = runTest {
        start()

        presenter.onFanStep(HvacZone.DRIVER, +1)
        presenter.onFanStep(HvacZone.DRIVER, +1)
        runCurrent()

        assertEquals(listOf(HvacZone.DRIVER to 4, HvacZone.DRIVER to 5), controller.fanWrites)
        assertEquals(5, zone(HvacZone.DRIVER).fanSpeed)
        assertEquals(3, zone(HvacZone.PASSENGER).fanSpeed)
    }

    @Test
    fun `A-C toggles only the chosen zone`() = runTest {
        controller.report { it.copy(acOn = mapOf(HvacZone.DRIVER to false, HvacZone.PASSENGER to true)) }
        start()

        presenter.onAcToggle(HvacZone.DRIVER)
        presenter.onAcToggle(HvacZone.PASSENGER)
        runCurrent()

        assertEquals(listOf(HvacZone.DRIVER to true, HvacZone.PASSENGER to false), controller.acWrites)
    }

    @Test
    fun `power toggle writes the inverse of the reported value`() = runTest {
        start()

        presenter.onPowerToggle()
        runCurrent()

        assertEquals(listOf(false), controller.powerWrites)
    }

    @Test
    fun `zoned power - one zone off disables only that zone, button turns all off`() = runTest {
        // Observed on the emulator: switching the driver area off from the system
        // bar leaves the passenger zone running.
        controller.report { it.copy(power = mapOf(HvacZone.DRIVER to false, HvacZone.PASSENGER to true)) }
        start()

        assertEquals(false, zone(HvacZone.DRIVER).enabled)
        assertEquals(true, zone(HvacZone.PASSENGER).enabled)
        assertEquals(true, presenter.uiState.value.powerOn)

        presenter.onPowerToggle()
        runCurrent()
        assertEquals(listOf(false), controller.powerWrites)
    }

    @Test
    fun `unavailable connection carries its reason to the screen`() = runTest {
        controller.report { it.copy(connection = HvacConnection.Unavailable("no permission")) }
        start()

        assertEquals(HvacStatus.Unavailable("no permission"), presenter.uiState.value.status)
    }
}
