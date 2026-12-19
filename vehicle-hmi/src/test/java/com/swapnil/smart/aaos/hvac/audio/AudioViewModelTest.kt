package com.swapnil.smart.aaos.hvac.audio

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
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AudioViewModelTest {

    private val dispatcher = StandardTestDispatcher()
    private lateinit var controller: FakeCarAudioController
    private lateinit var viewModel: AudioViewModel

    private val media = GroupKey(0, 0)

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        controller = FakeCarAudioController()
        viewModel = AudioViewModel(controller)
    }

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun TestScope.subscribe() {
        backgroundScope.launch { viewModel.uiState.collect() }
        runCurrent()
    }

    private fun shown(key: GroupKey) = viewModel.uiState.value.groups.first { it.key == key }.value

    @Test
    fun `primary zone is selected by default and labelled Cabin`() = runTest(dispatcher) {
        subscribe()
        val state = viewModel.uiState.value
        assertEquals(0, state.selectedZone)
        assertEquals(listOf("Cabin", "Rear 1"), state.zones.map { it.label })
    }

    @Test
    fun `dragging moves the shown value without writing`() = runTest(dispatcher) {
        subscribe()
        viewModel.onVolumeChange(media, 15)
        viewModel.onVolumeChange(media, 22)
        advanceUntilIdle()

        assertEquals(22, shown(media))
        assertTrue(controller.volumeWrites.isEmpty())
    }

    @Test
    fun `releasing the slider writes the final value once`() = runTest(dispatcher) {
        subscribe()
        viewModel.onVolumeChange(media, 15)
        viewModel.onVolumeChange(media, 22)
        viewModel.onVolumeChangeFinished(media)
        advanceUntilIdle()

        assertEquals(listOf(media to 22), controller.volumeWrites)
    }

    @Test
    fun `drag values are clamped to the group range`() = runTest(dispatcher) {
        subscribe()
        viewModel.onVolumeChange(media, 99)
        viewModel.onVolumeChangeFinished(media)
        advanceUntilIdle()

        assertEquals(listOf(media to 40), controller.volumeWrites)
    }

    @Test
    fun `releasing at the original value writes nothing`() = runTest(dispatcher) {
        subscribe()
        viewModel.onVolumeChange(media, 10)
        viewModel.onVolumeChangeFinished(media)
        advanceUntilIdle()

        assertTrue(controller.volumeWrites.isEmpty())
    }

    @Test
    fun `reported value replaces the pending one, then external changes show`() = runTest(dispatcher) {
        subscribe()
        viewModel.onVolumeChange(media, 22)
        viewModel.onVolumeChangeFinished(media)
        runCurrent()

        controller.reportVolume(media, 22)
        runCurrent()
        controller.reportVolume(media, 5) // e.g. the steering-wheel volume key
        runCurrent()

        assertEquals(5, shown(media))
    }

    @Test
    fun `pending value times out if the service settles elsewhere`() = runTest(dispatcher) {
        subscribe()
        viewModel.onVolumeChange(media, 22)
        viewModel.onVolumeChangeFinished(media)
        runCurrent()

        advanceTimeBy(AudioViewModel.PENDING_TIMEOUT_MS + 1)
        runCurrent()

        assertEquals(10, shown(media))
    }

    @Test
    fun `failed write reverts and shows a message`() = runTest(dispatcher) {
        controller.failWith = SecurityException("requires CAR_CONTROL_AUDIO_VOLUME")
        subscribe()
        viewModel.onVolumeChange(media, 22)
        viewModel.onVolumeChangeFinished(media)
        advanceUntilIdle()

        assertEquals(10, shown(media))
        assertNotNull(viewModel.uiState.value.message)
    }

    @Test
    fun `mute toggles the reported state`() = runTest(dispatcher) {
        subscribe()
        viewModel.onMuteToggle(media)
        advanceUntilIdle()

        assertEquals(listOf(media to true), controller.muteWrites)
    }

    @Test
    fun `selecting a rear zone shows its groups`() = runTest(dispatcher) {
        subscribe()
        viewModel.onZoneSelected(1)
        runCurrent()

        assertEquals(listOf(GroupKey(1, 0)), viewModel.uiState.value.groups.map { it.key })
    }

    @Test
    fun `blocked group is disabled`() = runTest(dispatcher) {
        controller.state.value = CarAudioState(
            AudioConnection.Connected,
            listOf(AudioZone(0, listOf(FakeCarAudioController.group(0, 0, blocked = true)))),
        )
        subscribe()

        assertEquals(false, viewModel.uiState.value.groups.single().enabled)
    }

    @Test
    fun `title comes from the most recognisable usage`() {
        val navAndAssistant = FakeCarAudioController.group(0, 1, usages = listOf(16, 12))
        assertEquals("Navigation", AudioViewModel.titleFor(navAndAssistant))

        val noUsages = FakeCarAudioController.group(0, 3)
        assertEquals("group 3", AudioViewModel.titleFor(noUsages))
    }
}
