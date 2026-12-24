package ru.mazda3bl.diagnostic
import org.junit.Assert.*
import org.junit.Test

class SampleStatsTest {
    @Test fun computesMeanAndExtrema() {
        var stats: SampleStats? = null
        listOf(0.0, 10.0, 20.0).forEach { stats = recordSample(stats, it) }
        val s = stats!!
        assertEquals(3L, s.count)
        assertEquals(0.0, s.min, 0.0001)
        assertEquals(20.0, s.max, 0.0001)
        assertEquals(10.0, s.mean, 0.0001)
    }
    @Test fun skipsMissingAndNonFiniteSamples() {
        assertNull(recordSample(null, null))
        assertNull(recordSample(null, Double.NaN))
        val s = recordSample(null, 12.0)
        assertEquals(s, recordSample(s, Double.POSITIVE_INFINITY))
        assertEquals(s, recordSample(s, null))
    }
    @Test fun supportsNegativeTemperatures() {
        val s = recordSample(recordSample(null, -20.0), -10.0)!!
        assertEquals(-15.0, s.mean, 0.0001)
    }
}
