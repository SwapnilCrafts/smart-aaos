package com.swapnil.smart.aaos.hvac.audio

import kotlinx.coroutines.flow.StateFlow

/**
 * Car audio volume control, independent of how CarAudioService is reached.
 * Production: [CarAudioServiceController]; tests: a fake.
 *
 * Setters return once CarAudioService accepted the call; the new value comes
 * back through [state] via the volume callback, like the VHAL for HVAC.
 */
interface CarAudioController {
    val state: StateFlow<CarAudioState>

    suspend fun setVolume(key: GroupKey, index: Int): Result<Unit>
    suspend fun setMuted(key: GroupKey, muted: Boolean): Result<Unit>
}
