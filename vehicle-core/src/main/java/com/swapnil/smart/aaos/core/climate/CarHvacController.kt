package com.swapnil.smart.aaos.core.climate

import android.car.Car
import android.car.VehicleAreaSeat
import android.car.VehiclePropertyIds
import android.car.hardware.CarPropertyConfig
import android.car.hardware.CarPropertyValue
import android.car.hardware.property.CarPropertyManager
import android.content.Context
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext

/**
 * [HvacController] backed by the Vehicle HAL.
 *
 * Reads come from a CarPropertyManager subscription (push, never polling).
 * Writes go through setProperty and are NOT reflected locally: the VHAL echoes
 * the accepted value back through the same subscription.
 *
 * Area IDs are discovered from each property's CarPropertyConfig instead of
 * being hard-coded. On the AAOS API 35 emulator they are single seats (1 =
 * ROW_1_LEFT, 4 = ROW_1_RIGHT), but production VHALs often define a zone as a
 * *combination* of seat bits (e.g. ROW_1_LEFT|ROW_2_LEFT|ROW_2_CENTER = 0x31),
 * so a driver lookup is "the area containing the ROW_1_LEFT bit", never an
 * equality test against ROW_1_LEFT.
 *
 * Create ONE per process, with the application context: the Car connection
 * lives as long as the process, which for a system app is the intended
 * lifetime. Each app owns that singleton (Hilt in vehicle-hmi, a holder object
 * in Smart AAOS), so this class has no DI annotations.
 */
class CarHvacController(
    context: Context,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) : HvacController {

    private val _state = MutableStateFlow(HvacState())
    override val state: StateFlow<HvacState> = _state.asStateFlow()

    @Volatile private var propertyManager: CarPropertyManager? = null
    @Volatile private var areas = Areas()

    /** Resolved VHAL area per property; null = property not available to us. */
    private data class Areas(
        val power: Map<HvacZone, Int> = emptyMap(),
        val ac: Map<HvacZone, Int> = emptyMap(),
        val fan: Map<HvacZone, Int> = emptyMap(),
        val temperature: Map<HvacZone, Int> = emptyMap(),
    )

    private val callback = object : CarPropertyManager.CarPropertyEventCallback {
        override fun onChangeEvent(value: CarPropertyValue<*>) {
            if (value.propertyStatus != CarPropertyValue.STATUS_AVAILABLE) return
            applyValue(value.propertyId, value.areaId, value.value)
        }

        override fun onErrorEvent(propertyId: Int, areaId: Int) {
            Log.w(TAG, "Error event: ${VehiclePropertyIds.toString(propertyId)} area=$areaId")
        }
    }

    init {
        try {
            Car.createCar(context, null, Car.CAR_WAIT_TIMEOUT_WAIT_FOREVER) { car, ready ->
                if (ready) onCarReady(car) else onCarLost()
            }
        } catch (e: Exception) {
            Log.e(TAG, "Car.createCar failed", e)
            _state.update { it.copy(connection = HvacConnection.Unavailable("No car service on this device")) }
        }
    }

    private fun onCarReady(car: Car) {
        val pm = car.getCarManager(Car.PROPERTY_SERVICE) as? CarPropertyManager
        if (pm == null) {
            markUnavailable("CarPropertyManager unavailable")
            return
        }

        // getCarPropertyConfig returns null both when the vehicle lacks the
        // property and when we lack the permission - the same ambiguity as
        // reads (see FINDINGS.md). Log both causes so the symptom is debuggable.
        val tempConfig = pm.getCarPropertyConfig(VehiclePropertyIds.HVAC_TEMPERATURE_SET)
        val fanConfig = pm.getCarPropertyConfig(VehiclePropertyIds.HVAC_FAN_SPEED)
        val acConfig = pm.getCarPropertyConfig(VehiclePropertyIds.HVAC_AC_ON)
        val powerConfig = pm.getCarPropertyConfig(VehiclePropertyIds.HVAC_POWER_ON)

        if (listOf(tempConfig, fanConfig, acConfig, powerConfig).all { it == null }) {
            markUnavailable(
                "No HVAC properties visible. Is the app platform-signed or a privileged " +
                    "app holding CONTROL_CAR_CLIMATE?"
            )
            return
        }

        val resolved = Areas(
            power = powerConfig?.zoneAreas().orEmpty(),
            ac = acConfig?.zoneAreas().orEmpty(),
            fan = fanConfig?.zoneAreas().orEmpty(),
            temperature = buildMap {
                tempConfig?.areaContaining(VehicleAreaSeat.SEAT_ROW_1_LEFT)?.let { put(HvacZone.DRIVER, it) }
                tempConfig?.areaContaining(VehicleAreaSeat.SEAT_ROW_1_RIGHT)?.let { put(HvacZone.PASSENGER, it) }
            },
        )
        areas = resolved
        propertyManager = pm
        Log.d(TAG, "Resolved areas: $resolved")

        _state.update {
            it.copy(
                connection = HvacConnection.Connected,
                temperatureRange = tempConfig?.let(::temperatureRangeOf) ?: TemperatureRange.DEFAULT,
                fanRange = fanConfig?.let { cfg -> fanRangeOf(cfg, resolved.fan[HvacZone.DRIVER]) } ?: it.fanRange,
            )
        }

        // ON_CHANGE subscriptions deliver the current value immediately after
        // subscribing, so no separate initial getProperty() round is needed.
        listOf(tempConfig, fanConfig, acConfig, powerConfig).filterNotNull().forEach { cfg ->
            val ok = try {
                pm.subscribePropertyEvents(cfg.propertyId, callback)
            } catch (e: Exception) {
                Log.w(TAG, "subscribe ${VehiclePropertyIds.toString(cfg.propertyId)} failed", e)
                false
            }
            Log.d(TAG, "subscribe ${VehiclePropertyIds.toString(cfg.propertyId)} -> $ok")
        }
    }

    private fun onCarLost() {
        // The car service crashed or restarted. CarPropertyManager is invalid
        // now; Car reconnects by itself and calls onCarReady again.
        propertyManager = null
        _state.value = HvacState(connection = HvacConnection.Connecting)
    }

    private fun markUnavailable(reason: String) {
        Log.w(TAG, reason)
        _state.update { it.copy(connection = HvacConnection.Unavailable(reason)) }
    }

    private fun applyValue(propertyId: Int, areaId: Int, value: Any?) {
        val a = areas
        _state.update { s ->
            // A global area maps to both zones, so one event can update two.
            fun <T> Map<HvacZone, T>.merge(areasByZone: Map<HvacZone, Int>, v: T?): Map<HvacZone, T> {
                val zones = areasByZone.filterValues { it == areaId }.keys
                return if (v == null || zones.isEmpty()) this else this + zones.associateWith { v }
            }
            when (propertyId) {
                VehiclePropertyIds.HVAC_POWER_ON ->
                    s.copy(power = s.power.merge(a.power, value as? Boolean))
                VehiclePropertyIds.HVAC_AC_ON ->
                    s.copy(acOn = s.acOn.merge(a.ac, value as? Boolean))
                VehiclePropertyIds.HVAC_FAN_SPEED ->
                    s.copy(fanSpeed = s.fanSpeed.merge(a.fan, (value as? Number)?.toInt()))
                VehiclePropertyIds.HVAC_TEMPERATURE_SET ->
                    s.copy(temperatures = s.temperatures.merge(a.temperature, (value as? Number)?.toFloat()))
                else -> s
            }
        }
    }

    // ── Writes ───────────────────────────────────────────────────────────────

    /** Cabin-wide: switches every zone's power area, returning the first failure. */
    override suspend fun setPower(on: Boolean): Result<Unit> {
        val targets = areas.power.values.distinct()
        if (targets.isEmpty()) {
            return write(Boolean::class.javaObjectType, VehiclePropertyIds.HVAC_POWER_ON, null, on)
        }
        return targets
            .map { write(Boolean::class.javaObjectType, VehiclePropertyIds.HVAC_POWER_ON, it, on) }
            .firstOrNull { it.isFailure } ?: Result.success(Unit)
    }

    override suspend fun setAc(zone: HvacZone, on: Boolean) =
        write(Boolean::class.javaObjectType, VehiclePropertyIds.HVAC_AC_ON, areas.ac[zone], on)

    override suspend fun setFanSpeed(zone: HvacZone, speed: Int) =
        write(Int::class.javaObjectType, VehiclePropertyIds.HVAC_FAN_SPEED, areas.fan[zone], speed)

    override suspend fun setTemperature(zone: HvacZone, celsius: Float) =
        write(
            Float::class.javaObjectType,
            VehiclePropertyIds.HVAC_TEMPERATURE_SET,
            areas.temperature[zone],
            celsius,
        )

    /**
     * setProperty is a synchronous Binder call into the car service, so it runs
     * off the main thread. The boxed class (Float::class.javaObjectType) is
     * passed to match the reads. setProperty itself does not check it: a test
     * write with the primitive Int::class.java also succeeded on the API 35
     * emulator. getProperty(Class, ...) is the call that rejects primitives.
     */
    private suspend fun <T : Any> write(type: Class<T>, propertyId: Int, areaId: Int?, value: T): Result<Unit> =
        withContext(io) {
            val pm = propertyManager
                ?: return@withContext Result.failure(IllegalStateException("Car service not connected"))
            if (areaId == null) {
                return@withContext Result.failure(
                    UnsupportedOperationException("${VehiclePropertyIds.toString(propertyId)} not available")
                )
            }
            try {
                pm.setProperty(type, propertyId, areaId, value)
                Log.d(TAG, "set ${VehiclePropertyIds.toString(propertyId)} area=$areaId -> $value")
                Result.success(Unit)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // IllegalArgumentException (out of range), SecurityException
                // (permission), PropertyNotAvailableException (e.g. HVAC off).
                Log.w(TAG, "set ${VehiclePropertyIds.toString(propertyId)} rejected: ${e.message}")
                Result.failure(e)
            }
        }

    // ── Config helpers ───────────────────────────────────────────────────────

    private fun CarPropertyConfig<*>.areaContaining(seatBit: Int): Int? =
        areaIds.firstOrNull { it and seatBit != 0 }

    /**
     * Area per zone. A property with a single (global) area serves both zones;
     * otherwise a zone without a matching area is left out.
     */
    private fun CarPropertyConfig<*>.zoneAreas(): Map<HvacZone, Int> = buildMap {
        val single = areaIds.singleOrNull()
        (areaContaining(VehicleAreaSeat.SEAT_ROW_1_LEFT) ?: single)?.let { put(HvacZone.DRIVER, it) }
        (areaContaining(VehicleAreaSeat.SEAT_ROW_1_RIGHT) ?: single)?.let { put(HvacZone.PASSENGER, it) }
    }

    // AreaIdConfig.minValue/maxValue are deprecated in API 36 in favour of
    // CarPropertyManager.getMinMaxSupportedValue, which does not exist on API 35
    // (minSdk). Keep the old accessors until minSdk reaches 36.
    @Suppress("DEPRECATION")
    private fun temperatureRangeOf(config: CarPropertyConfig<*>): TemperatureRange {
        TemperatureRange.fromConfigArray(config.configArray)?.let { return it }
        val area = config.areaContaining(VehicleAreaSeat.SEAT_ROW_1_LEFT) ?: return TemperatureRange.DEFAULT
        val areaConfig = config.getAreaIdConfig(area)
        val min = (areaConfig.minValue as? Number)?.toFloat()
        val max = (areaConfig.maxValue as? Number)?.toFloat()
        return if (min != null && max != null && max > min) {
            TemperatureRange(min, max, TemperatureRange.DEFAULT.step)
        } else {
            TemperatureRange.DEFAULT
        }
    }

    @Suppress("DEPRECATION") // see temperatureRangeOf
    private fun fanRangeOf(config: CarPropertyConfig<*>, area: Int?): IntRange? {
        area ?: return null
        val areaConfig = config.getAreaIdConfig(area)
        val min = (areaConfig.minValue as? Number)?.toInt() ?: return null
        val max = (areaConfig.maxValue as? Number)?.toInt() ?: return null
        return if (max > min) min..max else null
    }

    private companion object {
        const val TAG = "SmartAAOS_HVAC"
    }
}
