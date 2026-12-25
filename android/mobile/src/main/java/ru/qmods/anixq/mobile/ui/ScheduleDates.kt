package ru.qmods.anixq.mobile.ui

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** Schedule timestamps are Java epoch milliseconds on Android 6 and later. */
internal fun inUpcomingCalendarWindow(at: Long, now: Long) = at in now..(now + 14L * 86_400_000)

fun dayLabel(at: Long, today: Calendar = Calendar.getInstance()): String {
    val date = Calendar.getInstance(today.timeZone).apply { timeInMillis = at }
    fun sameDay(first: Calendar, second: Calendar) = first.get(Calendar.YEAR) == second.get(Calendar.YEAR) &&
        first.get(Calendar.DAY_OF_YEAR) == second.get(Calendar.DAY_OF_YEAR)
    return when {
        sameDay(date, today) -> "Сегодня"
        sameDay(date, (today.clone() as Calendar).apply { add(Calendar.DATE, 1) }) -> "Завтра"
        else -> SimpleDateFormat("EEEE, d MMMM", Locale("ru")).apply { timeZone = today.timeZone }
            .format(Date(at)).replaceFirstChar { it.uppercase() }
    }
}
