package com.swapnil.smart.aaos.hvac.audio

import android.car.media.CarAudioManager
import android.media.AudioAttributes
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Method

/**
 * Typed access to CarAudioManager's @SystemApi surface.
 *
 * Why reflection: the public SDK stub (platforms/android-36/optional/
 * android.car.jar) ships only isAudioFeatureEnabled and the volume callback.
 * Zones, volume groups and setGroupVolume are @SystemApi, so they are absent
 * at compile time - even though they exist on every AAOS device (confirmed by
 * dexdump of /system/framework/android.car.jar on the API 35 emulator).
 *
 * At run time a platform-signed app is exempt from hidden-API enforcement,
 * so the calls succeed; the caller still needs CAR_CONTROL_AUDIO_VOLUME /
 * CAR_CONTROL_AUDIO_SETTINGS. Inside an AOSP tree the same code would compile
 * directly against the system SDK (`sdk_version: "system_current"` in
 * Android.bp) and this class would disappear.
 *
 * Everything reflective is confined here so the rest of the app is typed.
 * Methods are resolved once, eagerly, so a platform mismatch fails at
 * connect time with a clear message instead of on the first slider move.
 */
class CarAudioSystemApi(private val manager: CarAudioManager) {

    private val cls = CarAudioManager::class.java
    private val int = Int::class.javaPrimitiveType!!
    private val bool = Boolean::class.javaPrimitiveType!!

    private val getAudioZoneIds = cls.method("getAudioZoneIds")
    private val getVolumeGroupInfosForZone = cls.method("getVolumeGroupInfosForZone", int)
    private val getVolumeGroupInfo = cls.method("getVolumeGroupInfo", int, int)
    private val setGroupVolume = cls.method("setGroupVolume", int, int, int, int)
    private val setVolumeGroupMute = cls.method("setVolumeGroupMute", int, int, bool, int)

    fun zoneIds(): List<Int> =
        (call(getAudioZoneIds) as List<*>).map { (it as Number).toInt() }

    fun volumeGroups(zoneId: Int): List<VolumeGroup> =
        (call(getVolumeGroupInfosForZone, zoneId) as List<*>).map { toVolumeGroup(it!!) }

    fun volumeGroup(zoneId: Int, groupId: Int): VolumeGroup =
        toVolumeGroup(call(getVolumeGroupInfo, zoneId, groupId)!!)

    /** flags = 0: no system volume UI; this screen is the UI. */
    fun setGroupVolume(zoneId: Int, groupId: Int, index: Int) {
        call(setGroupVolume, zoneId, groupId, index, 0)
    }

    fun setGroupMuted(zoneId: Int, groupId: Int, muted: Boolean) {
        call(setVolumeGroupMute, zoneId, groupId, muted, 0)
    }

    /** Maps android.car.media.CarVolumeGroupInfo (also @SystemApi) by its getters. */
    private fun toVolumeGroup(info: Any): VolumeGroup {
        fun <T> get(name: String): T {
            @Suppress("UNCHECKED_CAST")
            return info.javaClass.getMethod(name).invoke(info) as T
        }
        val attributes: List<*> = get("getAudioAttributes")
        return VolumeGroup(
            zoneId = get("getZoneId"),
            id = get("getId"),
            name = get<String?>("getName").orEmpty(),
            volume = get("getVolumeGainIndex"),
            min = get("getMinVolumeGainIndex"),
            max = get("getMaxVolumeGainIndex"),
            muted = get("isMuted"),
            blocked = get("isBlocked"),
            attenuated = get("isAttenuated"),
            usages = attributes.filterIsInstance<AudioAttributes>().map { it.usage }.distinct(),
        )
    }

    private fun Class<*>.method(name: String, vararg params: Class<*>): Method =
        try {
            getMethod(name, *params)
        } catch (e: NoSuchMethodException) {
            throw UnsupportedOperationException(
                "CarAudioManager.$name not found - car platform older than API 34?", e
            )
        }

    /** Unwraps reflection so callers see the real SecurityException etc. */
    private fun call(method: Method, vararg args: Any): Any? =
        try {
            method.invoke(manager, *args)
        } catch (e: InvocationTargetException) {
            throw e.targetException
        }
}
