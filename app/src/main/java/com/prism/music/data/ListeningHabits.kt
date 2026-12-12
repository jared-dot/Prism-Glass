package com.prism.music.data

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** When you listen: by hour and weekday, your longest run of days, and your biggest day. */
class Habits(
    /** Milliseconds listened in each hour of the day, 0 = midnight. */
    val byHour: LongArray,
    /** Milliseconds listened on each weekday, 0 = Monday. */
    val byWeekday: LongArray,
    val longestStreak: Int,
    val biggestDay: LocalDate?,
    val biggestDayMs: Long,
) {
    val peakHour: Int get() = byHour.indices.maxByOrNull { byHour[it] } ?: 20
    val topWeekday: Int get() = byWeekday.indices.maxByOrNull { byWeekday[it] } ?: 5
    private val total: Long get() = byHour.sum().coerceAtLeast(1)
    /** Share of listening between 10 PM and 4 AM. */
    val nightShare: Double get() = (listOf(22, 23, 0, 1, 2, 3).sumOf { byHour[it] }).toDouble() / total
    /** Share of listening between 5 and 9 AM. */
    val morningShare: Double get() = ((5..8).sumOf { byHour[it] }).toDouble() / total
}

inline fun <T> listeningHabits(events: Iterable<T>, zone: ZoneId, timestamp: (T) -> Long, duration: (T) -> Long): Habits {
    val byHour = LongArray(24)
    val byWeekday = LongArray(7)
    val byDay = HashMap<LocalDate, Long>()
    for (e in events) {
        val ms = duration(e)
        val t = Instant.ofEpochMilli(timestamp(e)).atZone(zone)
        byHour[t.hour] += ms
        byWeekday[t.dayOfWeek.value - 1] += ms
        byDay.merge(t.toLocalDate(), ms, Long::plus)
    }
    var longest = 0
    var run = 0
    var prev: LocalDate? = null
    for (d in byDay.keys.sorted()) {
        run = if (prev != null && prev.plusDays(1) == d) run + 1 else 1
        longest = maxOf(longest, run)
        prev = d
    }
    val biggest = byDay.maxByOrNull { it.value }
    return Habits(byHour, byWeekday, longest, biggest?.key, biggest?.value ?: 0)
}
