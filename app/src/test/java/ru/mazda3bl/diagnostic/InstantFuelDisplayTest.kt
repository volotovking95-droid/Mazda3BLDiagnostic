package ru.mazda3bl.diagnostic

import org.junit.Assert.assertEquals
import org.junit.Test

class InstantFuelDisplayTest {
    @Test fun directRateWhileDriving() {
        assertEquals("8.0 л/100 км", instantFuelDisplay(6.4, null, 2200.0, 80.0))
    }
    @Test fun stationaryUsesHourlyRate() {
        assertEquals("0.8 л/ч", instantFuelDisplay(0.8, null, 800.0, 0.0))
    }
    @Test fun lowSpeedUsesHourlyRate() {
        assertEquals("1.2 л/ч", instantFuelDisplay(1.2, null, 1000.0, 4.0))
    }
    @Test fun mafEstimateIsMarked() {
        assertEquals("≈1.0 л/ч", instantFuelDisplay(null, 3.0, 800.0, 0.0))
    }
    @Test fun missingDataIsNotZero() {
        assertEquals("—", instantFuelDisplay(null, null, 800.0, 0.0))
        assertEquals("—", instantFuelDisplay(1.0, null, null, 0.0))
    }
    @Test fun stoppedEngine() {
        assertEquals("0.0 л/ч", instantFuelDisplay(null, null, 0.0, 0.0))
    }
}
