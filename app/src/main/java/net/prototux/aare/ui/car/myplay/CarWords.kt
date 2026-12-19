package net.prototux.aare.ui.car.myplay

import android.content.Context
import android.text.format.DateFormat
import android.text.format.DateUtils

/**
 * KA-3 (#8): one way to write times on the car, so every screen says them alike. The clocks follow
 * the phone's 12/24-hour setting; an arrival time is the phone's own time format (with AM/PM on 12
 * hours, as the maps app's trip card shows it); "how long ago" is Android's own, in the phone's
 * language, the same call for the calls, the messages and the notifications.
 */
object CarWords {
    /** A clock: "H:mm" with the phone on 24 hours, else "h:mm" (the clock's own width, no AM/PM). */
    fun clock(context: Context, ms: Long): String = clock(DateFormat.is24HourFormat(context), ms)

    fun clock(h24: Boolean, ms: Long): String = DateFormat.format(if (h24) "H:mm" else "h:mm", ms).toString()

    /** An arrival time as the phone writes times (12 h with AM/PM, or 24 h), like the maps app's trip card. */
    fun arrival(context: Context, ms: Long): String = DateFormat.getTimeFormat(context).format(ms)

    /** How long ago [thenMs] was, at [nowMs], in the phone's language. A time a little ahead (a clock off) reads as now. */
    fun ago(thenMs: Long, nowMs: Long = System.currentTimeMillis()): String =
        DateUtils.getRelativeTimeSpanString(minOf(thenMs, nowMs), nowMs, DateUtils.MINUTE_IN_MILLIS, DateUtils.FORMAT_ABBREV_RELATIVE).toString()
}
