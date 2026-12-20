package com.swapnil.smart.aaos.vehicle

import android.content.Context
import com.swapnil.smart.aaos.core.audio.CarAudioController
import com.swapnil.smart.aaos.core.audio.CarAudioServiceController
import com.swapnil.smart.aaos.core.climate.CarHvacController
import com.swapnil.smart.aaos.core.climate.HvacController

/**
 * Process-wide climate and audio controllers from :vehicle-core.
 *
 * Smart AAOS has no DI framework (the rest of the app uses repository
 * objects), so this holder plays the role Hilt's @Singleton plays in
 * :vehicle-hmi: each controller opens one Car connection and one set of
 * subscriptions, created on first use with the application context and kept
 * for the life of the process. Screens come and go; the connection does not.
 */
object VehicleControls {

    @Volatile private var hvac: HvacController? = null
    @Volatile private var audio: CarAudioController? = null

    fun climate(context: Context): HvacController =
        hvac ?: synchronized(this) {
            hvac ?: CarHvacController(context.applicationContext).also { hvac = it }
        }

    fun audio(context: Context): CarAudioController =
        audio ?: synchronized(this) {
            audio ?: CarAudioServiceController(context.applicationContext).also { audio = it }
        }
}
