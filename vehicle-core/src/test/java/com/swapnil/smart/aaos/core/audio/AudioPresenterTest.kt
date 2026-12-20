package com.swapnil.smart.aaos.core.audio

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AudioPresenterTest {

    private val controller = FakeCarAudioController()
    private lateinit var presenter: AudioPresenter

    private val media = GroupKey(0, 0)

    /** Starts the presenter in backgroundScope and keeps a uiState collector alive. */
    private fun TestScope.subscribe() {
        presenter = AudioPresenter(controller, backgroundScope)
        backgroundScope.launch { presenter.uiState.collect() }
        runCurrent()
    }

    private fun shown(key: GroupKey) = presenter.uiState.value.groups.first { it.key == key }.value

    @Test
    fun `primary zone is selected by default and labelled Cabin`() = runTest {
        subscribe()
        val state = presenter.uiState.value
        assertEquals(0, state.selectedZone)
        assertEquals(listOf("Cabin", "Rear 1"), state.zones.map { it.label })
    }

    @Test
    fun `dragging moves the shown value without writing`() = runTest {
        subscribe()
        presenter.onVolumeChange(media, 15)
        presenter.onVolumeChange(media, 22)
        runCurrent()

        assertEquals(22, shown(media))
        assertTrue(controller.volumeWrites.isEmpty())
    }

    @Test
    fun `releasing the slider writes the final value once`() = runTest {
        subscribe()
        presenter.onVolumeChange(media, 15)
        presenter.onVolumeChange(media, 22)
        presenter.onVolumeChangeFinished(media)
        runCurrent()

        assertEquals(listOf(media to 22), controller.volumeWrites)
    }

    @Test
    fun `drag values are clamped to the group range`() = runTest {
        subscribe()
        presenter.onVolumeChange(media, 99)
        presenter.onVolumeChangeFinished(media)
        runCurrent()

        assertEquals(listOf(media to 40), controller.volumeWrites)
    }

    @Test
    fun `releasing at the original value writes nothing`() = runTest {
        subscribe()
        presenter.onVolumeChange(media, 10)
        presenter.onVolumeChangeFinished(media)
        runCurrent()

        assertTrue(controller.volumeWrites.isEmpty())
    }

    @Test
    fun `reported value replaces the pending one, then external changes show`() = runTest {
        subscribe()
        presenter.onVolumeChange(media, 22)
        presenter.onVolumeChangeFinished(media)
        runCurrent()

        controller.reportVolume(media, 22)
        runCurrent()
        controller.reportVolume(media, 5) // e.g. the steering-wheel volume key
        runCurrent()

        assertEquals(5, shown(media))
    }

    @Test
    fun `pending value times out if the service settles elsewhere`() = runTest {
        subscribe()
        presenter.onVolumeChange(media, 22)
        presenter.onVolumeChangeFinished(media)
        runCurrent()

        advanceTimeBy(AudioPresenter.PENDING_TIMEOUT_MS + 1)
        runCurrent()

        assertEquals(10, shown(media))
    }

    @Test
    fun `failed write reverts and shows a message`() = runTest {
        controller.failWith = SecurityException("requires CAR_CONTROL_AUDIO_VOLUME")
        subscribe()
        presenter.onVolumeChange(media, 22)
        presenter.onVolumeChangeFinished(media)
        runCurrent()

        assertEquals(10, shown(media))
        assertNotNull(presenter.uiState.value.message)
    }

    @Test
    fun `mute toggles the reported state`() = runTest {
        subscribe()
        presenter.onMuteToggle(media)
        runCurrent()

        assertEquals(listOf(media to true), controller.muteWrites)
    }

    @Test
    fun `selecting a rear zone shows its groups`() = runTest {
        subscribe()
        presenter.onZoneSelected(1)
        runCurrent()

        assertEquals(listOf(GroupKey(1, 0)), presenter.uiState.value.groups.map { it.key })
    }

    @Test
    fun `blocked group is disabled`() = runTest {
        controller.state.value = CarAudioState(
            AudioConnection.Connected,
            listOf(AudioZone(0, listOf(FakeCarAudioController.group(0, 0, blocked = true)))),
        )
        subscribe()

        assertEquals(false, presenter.uiState.value.groups.single().enabled)
    }

    @Test
    fun `volume steps write at once and build on the pending value`() = runTest {
        subscribe()
        presenter.onVolumeStep(media, +1, step = 4)
        presenter.onVolumeStep(media, +1, step = 4)
        runCurrent()

        assertEquals(listOf(media to 14, media to 18), controller.volumeWrites)
        assertEquals(18, shown(media))
    }

    @Test
    fun `volume step stops at the group limit`() = runTest {
        controller.reportVolume(media, 40)
        subscribe()
        presenter.onVolumeStep(media, +1)
        runCurrent()

        assertTrue(controller.volumeWrites.isEmpty())
    }

    @Test
    fun `title comes from the most recognisable usage`() {
        val navAndAssistant = FakeCarAudioController.group(0, 1, usages = listOf(16, 12))
        assertEquals("Navigation", AudioPresenter.titleFor(navAndAssistant))

        val noUsages = FakeCarAudioController.group(0, 3)
        assertEquals("group 3", AudioPresenter.titleFor(noUsages))
    }
}
