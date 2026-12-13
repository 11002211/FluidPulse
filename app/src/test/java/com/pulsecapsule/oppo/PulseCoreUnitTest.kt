package com.pulsecapsule.oppo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class PulseCoreUnitTest {

    @Test
    fun batteryPowerCalculation_matchesExpectedWatts() {
        val voltageMv = 4170
        val currentMa = -374
        val watts = (voltageMv / 1000.0) * (abs(currentMa) / 1000.0)
        assertEquals(1.56, watts, 0.01)
    }

    @Test
    fun batteryRowAdapter_fromEventsFormatsCorrectly() {
        val rows = BatteryRowAdapter.fromEvents(
            listOf(
                BatteryEventRow(
                    id = 1L,
                    timestamp = 1_700_000_000_000L,
                    level = 85,
                    isCharging = true,
                    tempTenths = 336,
                    voltageMv = 4170,
                    currentMa = 1200
                )
            )
        )
        assertEquals(1, rows.size)
        assertEquals("Şarj", rows[0].colStatus)
        assertEquals("%85", rows[0].colLevel)
        assertEquals("33.6°C", rows[0].colTemp)
        assertTrue(rows[0].isPositive)
    }

    @Test
    fun batteryRowAdapter_fromSessionsFormatsPositiveGain() {
        val rows = BatteryRowAdapter.fromSessions(
            listOf(
                ChargeSessionRow(
                    id = 2L,
                    startTs = 1_700_000_000_000L,
                    endTs = 1_700_000_600_000L,
                    startLevel = 40,
                    endLevel = 65,
                    maxTempTenths = 365,
                    plugType = "AC",
                    avgWattTenths = 180
                )
            )
        )
        assertEquals(1, rows.size)
        assertEquals("+%25", rows[0].colLevel)
        assertEquals("36.5°C", rows[0].colTemp)
        assertTrue(rows[0].colPower.contains("18.0W"))
    }

    @Test
    fun uiTableRow_diffEqualityWorks() {
        val a = UiTableRow("12:00", "Şarj", true, "%80", "32.0°C", "10.0W")
        val b = UiTableRow("12:00", "Şarj", true, "%80", "32.0°C", "10.0W")
        val c = UiTableRow("12:00", "Şarj", true, "%81", "32.0°C", "10.0W")
        assertEquals(a, b)
        assertNotEquals(a, c)
    }
}
