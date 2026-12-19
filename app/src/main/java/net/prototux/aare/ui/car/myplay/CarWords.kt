package net.prototux.aare.ui.car.myplay

import android.content.Context
import android.text.format.DateFormat
import net.prototux.aare.R

/**
 * KA-3 (#8): one way to write times on the car, so every screen says them alike: the clock and an
 * arrival time follow the phone's 12/24-hour setting the same way, and "how long ago" reads "now",
 * "2 min ago", "3 h ago", then the date (the calls and the messages used to differ: "2 min. ago").
 */
object CarWords {
    /** A time of day as the car's clocks show it: "H:mm" with the phone on 24 hours, else "h:mm". */
    fun clock(context: Context, ms: Long): String = clock(DateFormat.is24HourFormat(context), ms)

    fun clock(h24: Boolean, ms: Long): String = DateFormat.format(if (h24) "H:mm" else "h:mm", ms).toString()

    /** How long ago [thenMs] was, at [nowMs]. A time in the future reads "now". */
    fun ago(context: Context, thenMs: Long, nowMs: Long = System.currentTimeMillis()): String {
        val min = ((nowMs - thenMs).coerceAtLeast(0) / 60_000).toInt()
        return when {
            min < 1 -> context.getString(R.string.myplay_ago_now)
            min < 60 -> context.getString(R.string.myplay_ago_min, min)
            min < 24 * 60 -> context.getString(R.string.myplay_ago_hours, min / 60)
            else -> DateFormat.getMediumDateFormat(context).format(thenMs)
        }
    }
}
