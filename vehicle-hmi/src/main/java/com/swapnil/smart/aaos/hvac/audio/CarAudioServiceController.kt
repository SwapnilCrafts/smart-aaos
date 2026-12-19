package com.swapnil.smart.aaos.hvac.audio

import android.car.Car
import android.car.media.CarAudioManager
import android.content.Context
import android.util.Log
import com.swapnil.smart.aaos.hvac.di.IoDispatcher
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * [CarAudioController] backed by CarAudioService.
 *
 * Every CarAudioManager call is a synchronous Binder transaction into the car
 * service, so all of them run on [io]. Change notifications come from the
 * public CarVolumeCallback; on each one only the affected group is re-read.
 */
@Singleton
class CarAudioServiceController @Inject constructor(
    @ApplicationContext context: Context,
    @IoDispatcher private val io: CoroutineDispatcher,
) : CarAudioController {

    private val _state = MutableStateFlow(CarAudioState())
    override val state: StateFlow<CarAudioState> = _state.asStateFlow()

    private val scope = CoroutineScope(SupervisorJob() + io)

    @Volatile private var api: CarAudioSystemApi? = null
    private var audioManager: CarAudioManager? = null

    private val volumeCallback = object : CarAudioManager.CarVolumeCallback() {
        override fun onGroupVolumeChanged(zoneId: Int, groupId: Int, flags: Int) = refresh(zoneId, groupId)
        override fun onGroupMuteChanged(zoneId: Int, groupId: Int, flags: Int) = refresh(zoneId, groupId)
    }

    init {
        try {
            Car.createCar(context, null, Car.CAR_WAIT_TIMEOUT_WAIT_FOREVER) { car, ready ->
                if (ready) onCarReady(car) else onCarLost()
            }
        } catch (e: Exception) {
            Log.e(TAG, "Car.createCar failed", e)
            markUnavailable("No car service on this device")
        }
    }

    private fun onCarReady(car: Car) {
        val manager = car.getCarManager(Car.AUDIO_SERVICE) as? CarAudioManager
            ?: return markUnavailable("CarAudioManager unavailable")

        if (!manager.isAudioFeatureEnabled(CarAudioManager.AUDIO_FEATURE_DYNAMIC_ROUTING)) {
            // Without dynamic routing there are no zones or car volume groups;
            // the car behaves like a phone with one stream volume.
            return markUnavailable("Dynamic audio routing is disabled on this car")
        }

        val systemApi = try {
            CarAudioSystemApi(manager)
        } catch (e: UnsupportedOperationException) {
            return markUnavailable(e.message ?: "Car audio system API missing")
        }

        scope.launch {
            try {
                val zones = systemApi.zoneIds().sorted().map { zoneId ->
                    AudioZone(zoneId, systemApi.volumeGroups(zoneId))
                }
                api = systemApi
                audioManager = manager
                _state.value = CarAudioState(AudioConnection.Connected, zones)
                Log.d(TAG, "Loaded ${zones.size} zones: " +
                    zones.joinToString { z -> "zone ${z.id}=${z.groups.size} groups" })
                manager.registerCarVolumeCallback(volumeCallback)
            } catch (e: SecurityException) {
                markUnavailable("Permission denied: ${e.message}. Platform-sign the app " +
                    "or grant CAR_CONTROL_AUDIO_VOLUME via a privapp allowlist.")
            } catch (e: Exception) {
                Log.e(TAG, "Loading audio zones failed", e)
                markUnavailable("Could not read audio zones: ${e.message}")
            }
        }
    }

    private fun onCarLost() {
        api = null
        audioManager = null
        _state.value = CarAudioState(AudioConnection.Connecting)
    }

    private fun markUnavailable(reason: String) {
        Log.w(TAG, reason)
        _state.update { it.copy(connection = AudioConnection.Unavailable(reason)) }
    }

    private fun refresh(zoneId: Int, groupId: Int) {
        val systemApi = api ?: return
        scope.launch {
            val fresh = try {
                systemApi.volumeGroup(zoneId, groupId)
            } catch (e: Exception) {
                Log.w(TAG, "Re-reading zone $zoneId group $groupId failed: ${e.message}")
                return@launch
            }
            _state.update { s ->
                s.copy(zones = s.zones.map { zone ->
                    if (zone.id != zoneId) zone
                    else zone.copy(groups = zone.groups.map { if (it.id == groupId) fresh else it })
                })
            }
        }
    }

    override suspend fun setVolume(key: GroupKey, index: Int) = call("setGroupVolume $key -> $index") {
        it.setGroupVolume(key.zoneId, key.groupId, index)
    }

    override suspend fun setMuted(key: GroupKey, muted: Boolean) = call("setGroupMuted $key -> $muted") {
        it.setGroupMuted(key.zoneId, key.groupId, muted)
    }

    private suspend fun call(what: String, block: (CarAudioSystemApi) -> Unit): Result<Unit> =
        withContext(io) {
            val systemApi = api
                ?: return@withContext Result.failure(IllegalStateException("Car audio not connected"))
            try {
                block(systemApi)
                Log.d(TAG, what)
                Result.success(Unit)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "$what rejected: ${e.message}")
                Result.failure(e)
            }
        }

    private companion object {
        const val TAG = "SmartAAOS_Audio"
    }
}
