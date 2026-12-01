package com.example.core.domain

import com.example.data.local.SchedulePeriodEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.ZoneId
import java.time.ZonedDateTime

class ScheduleEngineTest {

    private val defaultPeriods = listOf(
        SchedulePeriodEntity(
            id = 1,
            label = "Overnight",
            startMinuteOfDay = 19 * 60,
            endMinuteOfDay = 2 * 60,
            daysOfWeekMask = 0b1111111,
            isEnabled = true
        ),
        SchedulePeriodEntity(
            id = 2,
            label = "Midday",
            startMinuteOfDay = 12 * 60,
            endMinuteOfDay = 16 * 60,
            daysOfWeekMask = 0b1111111,
            isEnabled = true
        )
    )

    @Test
    fun `normal midday period active inside bounds and inactive at end boundary`() {
        val inside = ZonedDateTime.of(2026, 11, 2, 13, 30, 0, 0, ZoneId.of("UTC"))
        val atEnd = ZonedDateTime.of(2026, 11, 2, 16, 0, 0, 0, ZoneId.of("UTC"))
        val outside = ZonedDateTime.of(2026, 11, 2, 17, 0, 0, 0, ZoneId.of("UTC"))

        assertTrue(ScheduleEngine.isProtectionActiveAt(defaultPeriods, inside))
        assertFalse(ScheduleEngine.isProtectionActiveAt(defaultPeriods, atEnd))
        assertFalse(ScheduleEngine.isProtectionActiveAt(defaultPeriods, outside))
    }

    @Test
    fun `overnight period crosses midnight cleanly using starting day mask`() {
        // Enable ONLY Monday (bit 0 = 1)
        val mondayOnly = listOf(
            SchedulePeriodEntity(
                id = 1,
                label = "Monday Night",
                startMinuteOfDay = 19 * 60,
                endMinuteOfDay = 2 * 60,
                daysOfWeekMask = 1 shl (DayOfWeek.MONDAY.value - 1),
                isEnabled = true
            )
        )
        // 2026-11-02 is Monday
        val mondayNight = ZonedDateTime.of(2026, 11, 2, 23, 30, 0, 0, ZoneId.of("UTC"))
        // Tuesday 01:30 belongs to Monday's overnight period
        val tuesdayEarly = ZonedDateTime.of(2026, 11, 3, 1, 30, 0, 0, ZoneId.of("UTC"))
        // Tuesday 02:00 is end boundary (inactive)
        val tuesdayAfterEnd = ZonedDateTime.of(2026, 11, 3, 2, 0, 0, 0, ZoneId.of("UTC"))
        // Tuesday 20:00 is inactive because Tuesday is disabled
        val tuesdayNight = ZonedDateTime.of(2026, 11, 3, 20, 0, 0, 0, ZoneId.of("UTC"))

        assertTrue(ScheduleEngine.isProtectionActiveAt(mondayOnly, mondayNight))
        assertTrue(ScheduleEngine.isProtectionActiveAt(mondayOnly, tuesdayEarly))
        assertFalse(ScheduleEngine.isProtectionActiveAt(mondayOnly, tuesdayAfterEnd))
        assertFalse(ScheduleEngine.isProtectionActiveAt(mondayOnly, tuesdayNight))
    }

    @Test
    fun `overlapping periods and master switch behave accurately`() {
        val overlapping = listOf(
            SchedulePeriodEntity(label = "A", startMinuteOfDay = 10 * 60, endMinuteOfDay = 14 * 60, isEnabled = true),
            SchedulePeriodEntity(label = "B", startMinuteOfDay = 13 * 60, endMinuteOfDay = 18 * 60, isEnabled = true)
        )
        val t = ZonedDateTime.of(2026, 11, 2, 15, 0, 0, 0, ZoneId.of("UTC"))
        assertTrue(ScheduleEngine.isProtectionActiveAt(overlapping, t, masterProtectionEnabled = true))
        assertFalse(ScheduleEngine.isProtectionActiveAt(overlapping, t, masterProtectionEnabled = false))
    }

    @Test
    fun `next boundary adapts across timezone shifts`() {
        val cairoZone = ZoneId.of("Africa/Cairo")
        val now = ZonedDateTime.of(2026, 11, 2, 11, 0, 0, 0, cairoZone)
        val boundary = ScheduleEngine.nextBoundaryAfter(defaultPeriods, now)
        assertNotNull(boundary)
        assertEquals(12, boundary!!.hour)
        assertEquals(0, boundary.minute)
        assertEquals(cairoZone, boundary.zone)
    }
}
