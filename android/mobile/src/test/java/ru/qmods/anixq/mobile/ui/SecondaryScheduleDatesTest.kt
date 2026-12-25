package ru.qmods.anixq.mobile.ui

import java.util.Calendar
import java.util.TimeZone
import org.junit.Assert.*
import org.junit.Test

class SecondaryScheduleDatesTest {
    private fun local(year: Int, month: Int, day: Int, hour: Int, minute: Int, zone: String = "Europe/Moscow") =
        Calendar.getInstance(TimeZone.getTimeZone(zone)).apply { clear(); set(year, month - 1, day, hour, minute, 42) }

    @Test fun midnightAcrossYearIsTomorrow() {
        val now = local(2026, 12, 31, 23, 59)
        assertEquals("Завтра", dayLabel(local(2027, 1, 1, 0, 1).timeInMillis, now))
        assertEquals("Сегодня", dayLabel(local(2026, 12, 31, 0, 1).timeInMillis, now))
        assertNotEquals("Сегодня", dayLabel(local(2026, 12, 30, 23, 59).timeInMillis, now))
    }

    @Test fun tomorrowUsesCalendarDayAcrossSpringClockChange() {
        val zone = "Europe/Berlin"
        assertEquals("Завтра", dayLabel(local(2026, 3, 30, 0, 1, zone).timeInMillis, local(2026, 3, 29, 0, 5, zone)))
    }

    @Test fun exportAcceptsMillisecondsWithoutMultiplyingByThousand() {
        val now = local(2026, 12, 25, 20, 11).timeInMillis
        val end = now + 14 * 86_400_000L
        assertTrue(inUpcomingCalendarWindow(now, now))
        assertTrue(inUpcomingCalendarWindow(end, now))
        assertFalse(inUpcomingCalendarWindow(now - 1, now))
        assertFalse(inUpcomingCalendarWindow(end + 1, now))
    }
}
