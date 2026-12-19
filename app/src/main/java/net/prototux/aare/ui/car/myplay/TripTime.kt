package net.prototux.aare.ui.car.myplay

import androidx.core.content.edit
import net.prototux.aare.Settings

/** ET-1: what a route's time shows: the time left, the arrival clock time, or both (the default). */
enum class TripTimeShow(val id: String) {
    LEFT("left"), ARRIVAL("arrival"), BOTH("both");

    val showsLeft: Boolean get() = this != ARRIVAL
    val showsArrival: Boolean get() = this != LEFT

    companion object {
        val DEFAULT = BOTH
        fun byId(id: String?): TripTimeShow = entries.firstOrNull { it.id == id } ?: DEFAULT
    }
}

/** ET-1, pure: the arrival time and the one-line text a route's time is shown as. */
object TripTime {
    /**
     * When the route arrives (epoch ms): the maps app's own arrival when it gives one, else now
     * plus the time left; null when the time left is unknown (then no arrival is shown at all).
     */
    fun arrivalMs(appArrivalMs: Long?, leftSeconds: Long?, nowMs: Long): Long? {
        if (leftSeconds == null || leftSeconds < 0) return null
        return appArrivalMs ?: (nowMs + leftSeconds * 1_000)
    }

    /** "14 min · 18:42", or only the parts [show] wants and there are; null with none. */
    fun line(left: String?, arrival: String?, show: TripTimeShow): String? =
        listOfNotNull(left?.takeIf { show.showsLeft }, arrival?.takeIf { show.showsArrival })
            .joinToString(" · ").ifEmpty { null }
}

/** ET-1: the setting, for the maps apps' own trip cards (the car runtime provides it). */
val LocalTripTimeShow = androidx.compose.runtime.staticCompositionLocalOf { TripTimeShow.DEFAULT }

/** ET-1: the setting's key (backed up), and the setting. */
const val KEY_TRIP_TIME = "myplay_trip_time"
var Settings.myplayTripTime: TripTimeShow
    get() = TripTimeShow.byId(prefs.getString(KEY_TRIP_TIME, null))
    set(v) = prefs.edit { putString(KEY_TRIP_TIME, v.id) }
