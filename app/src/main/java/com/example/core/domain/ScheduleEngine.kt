package com.example.core.domain

import com.example.data.local.SchedulePeriodEntity
import java.time.DayOfWeek
import java.time.ZonedDateTime

object ScheduleEngine {

    fun isDayEnabled(daysMask: Int, dayOfWeek: DayOfWeek): Boolean {
        val bit = 1 shl (dayOfWeek.value - 1) // Monday = 0 .. Sunday = 6
        return (daysMask and bit) != 0
    }

    fun toggleDay(daysMask: Int, dayOfWeek: DayOfWeek): Int {
        val bit = 1 shl (dayOfWeek.value - 1)
        return daysMask xor bit
    }

    /**
     * Evaluates whether ANY enabled period is active at [dateTime].
     * Properly handles:
     * - Normal periods (startMinute < endMinute, e.g. 12:00 - 16:00)
     * - Overnight periods crossing midnight (startMinute > endMinute, e.g. 19:00 - 02:00)
     *   where [00:00, endMinute) on day D belongs to the period that started on day D-1!
     * - Full 24h periods (startMinute == endMinute)
     * - Overlapping periods (union of all enabled periods)
     */
    fun isProtectionActiveAt(
        periods: List<SchedulePeriodEntity>,
        dateTime: ZonedDateTime,
        masterProtectionEnabled: Boolean = true
    ): Boolean {
        if (!masterProtectionEnabled) return false
        val currentMinute = dateTime.hour * 60 + dateTime.minute
        val today = dateTime.dayOfWeek
        val yesterday = today.minus(1)

        return periods.any { period ->
            if (!period.isEnabled || period.daysOfWeekMask == 0) return@any false

            val start = period.startMinuteOfDay
            val end = period.endMinuteOfDay

            when {
                start == end -> {
                    // Full 24-hour window on enabled days
                    isDayEnabled(period.daysOfWeekMask, today)
                }
                start < end -> {
                    // Same calendar day window: [start, end)
                    isDayEnabled(period.daysOfWeekMask, today) &&
                        currentMinute >= start && currentMinute < end
                }
                else -> {
                    // Overnight window crossing midnight: [start, 1440) on startDay, [0, end) on nextDay
                    val activeEveningToday = isDayEnabled(period.daysOfWeekMask, today) &&
                        currentMinute >= start
                    val activeAfterMidnightFromYesterday = isDayEnabled(period.daysOfWeekMask, yesterday) &&
                        currentMinute < end
                    activeEveningToday || activeAfterMidnightFromYesterday
                }
            }
        }
    }

    /**
     * Computes the next exact boundary transition (start or end of any enabled period)
     * strictly after [from], searching up to 8 days ahead.
     */
    fun nextBoundaryAfter(
        periods: List<SchedulePeriodEntity>,
        from: ZonedDateTime
    ): ZonedDateTime? {
        val enabled = periods.filter { it.isEnabled && it.daysOfWeekMask != 0 }
        if (enabled.isEmpty()) return null

        val candidates = mutableListOf<ZonedDateTime>()
        val baseDate = from.toLocalDate()
        val zone = from.zone

        for (dayOffset in -1L..8L) {
            val date = baseDate.plusDays(dayOffset)
            val dow = date.dayOfWeek
            for (period in enabled) {
                val start = period.startMinuteOfDay
                val end = period.endMinuteOfDay

                if (isDayEnabled(period.daysOfWeekMask, dow)) {
                    val startDt = date.atTime(start / 60, start % 60).atZone(zone)
                    if (startDt.isAfter(from)) candidates.add(startDt)

                    if (start < end) {
                        val endDt = date.atTime(end / 60, end % 60).atZone(zone)
                        if (endDt.isAfter(from)) candidates.add(endDt)
                    } else if (start > end) {
                        // Overnight period ends on date + 1 at endMinute
                        val nextDayEndDt = date.plusDays(1).atTime(end / 60, end % 60).atZone(zone)
                        if (nextDayEndDt.isAfter(from)) candidates.add(nextDayEndDt)
                    }
                }
            }
        }

        return candidates.minOrNull()
    }

    /**
     * Builds a 7 (Mon..Sun) x 24 (0..23 hour) boolean grid showing whether each hour
     * intersects with at least one enabled protection period.
     */
    fun buildWeeklyPreviewGrid(periods: List<SchedulePeriodEntity>): List<List<Boolean>> {
        val baseMonday = ZonedDateTime.now().with(DayOfWeek.MONDAY).withHour(0).withMinute(0).withSecond(0).withNano(0)
        return (0 until 7).map { dayIdx ->
            val dayDt = baseMonday.plusDays(dayIdx.toLong())
            (0 until 24).map { hour ->
                // Check start and midpoint of the hour so partial hours show clearly
                val atHourStart = dayDt.withHour(hour).withMinute(0)
                val atHourMid = dayDt.withHour(hour).withMinute(30)
                isProtectionActiveAt(periods, atHourStart, true) ||
                    isProtectionActiveAt(periods, atHourMid, true)
            }
        }
    }

    fun formatMinuteOfDay(minuteOfDay: Int): String {
        val normalized = ((minuteOfDay % 1440) + 1440) % 1440
        val h = normalized / 60
        val m = normalized % 60
        return "%02d:%02d".format(h, m)
    }

    fun formatPeriodRange(period: SchedulePeriodEntity): String {
        val suffix = if (period.endMinuteOfDay <= period.startMinuteOfDay && period.startMinuteOfDay != period.endMinuteOfDay) {
            " (+1d)"
        } else ""
        return "${formatMinuteOfDay(period.startMinuteOfDay)} – ${formatMinuteOfDay(period.endMinuteOfDay)}$suffix"
    }
}
