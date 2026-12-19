package com.swapnil.smart.aaos.core.climate

import com.swapnil.smart.aaos.core.climate.TemperatureRange
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TemperatureRangeTest {

    private val range = TemperatureRange(min = 16f, max = 28f, step = 0.5f)

    @Test
    fun `snap rounds to the nearest step`() {
        assertEquals(22.5f, range.snap(22.4f))
        assertEquals(22.0f, range.snap(22.2f))
    }

    @Test
    fun `snap clamps into range`() {
        assertEquals(28f, range.snap(31f))
        assertEquals(16f, range.snap(10f))
    }

    @Test
    fun `parses the VHAL configArray in tenths of a degree`() {
        // Reference VHAL: 16.0..28.0 C step 0.5, then the Fahrenheit triple.
        val parsed = TemperatureRange.fromConfigArray(listOf(160, 280, 5, 608, 824, 9))
        assertEquals(TemperatureRange(16f, 28f, 0.5f), parsed)
    }

    @Test
    fun `missing or malformed configArray yields null`() {
        assertNull(TemperatureRange.fromConfigArray(emptyList()))
        assertNull(TemperatureRange.fromConfigArray(listOf(160, 280, 0)))
        assertNull(TemperatureRange.fromConfigArray(listOf(280, 160, 5)))
    }
}
