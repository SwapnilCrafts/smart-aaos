package com.swapnil.smart.aaos.core

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Values the user asked for that the car has not confirmed yet.
 *
 * Car writes are asynchronous: setProperty / setGroupVolume return before the
 * VHAL or CarAudioService echoes the new value (over 2 s on the emulator). A
 * screen that only showed reported values would snap back after every tap,
 * and two quick taps would both build on the stale value. So the screen shows
 * the pending target, and a target is dropped when:
 *  - the car reports it ([confirm]),
 *  - the write fails ([drop]), or
 *  - [timeoutMs] passes without either: the car clamped the value or another
 *    controller (a knob, the rear panel) overrode it, and the screen must
 *    follow the car.
 */
internal class PendingTargets<K, V>(
    private val scope: CoroutineScope,
    private val timeoutMs: Long,
) {
    private val _values = MutableStateFlow<Map<K, V>>(emptyMap())
    val values: StateFlow<Map<K, V>> = _values.asStateFlow()

    private val timeouts = mutableMapOf<K, Job>()

    operator fun get(key: K): V? = _values.value[key]

    /**
     * Shows [value] for [key]. With [expire] false the value stays until
     * [startTimeout] - used while a slider is still being dragged.
     */
    fun hold(key: K, value: V, expire: Boolean = true) {
        _values.update { it + (key to value) }
        timeouts.remove(key)?.cancel()
        if (expire) startTimeout(key)
    }

    fun startTimeout(key: K) {
        timeouts.remove(key)?.cancel()
        timeouts[key] = scope.launch {
            delay(timeoutMs)
            timeouts.remove(key)
            _values.update { it - key }
        }
    }

    fun drop(key: K) {
        timeouts.remove(key)?.cancel()
        _values.update { it - key }
    }

    /** Drops every target for which [reached] says the car now reports it. */
    fun confirm(reached: (K, V) -> Boolean) {
        val done = _values.value.filter { (k, v) -> reached(k, v) }.keys
        if (done.isEmpty()) return
        done.forEach { timeouts.remove(it)?.cancel() }
        _values.update { it - done }
    }
}
