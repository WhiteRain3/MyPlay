package net.prototux.aare.host

import net.prototux.aare.DiagLog
import net.prototux.aare.ui.car.myplay.LaneHints

/**
 * LN-1: the lanes maps apps send, raw, in the drive log: each distinct set once per connection
 * (LaneHints.describe: the lanes' direction shapes, which are recommended, whether a picture came
 * too). Always on, unlike the debug nav-text check: nothing of the road or any place is in it.
 */
object LaneLog {
    private const val MAX_LINES = 40
    private val seen = HashSet<String>()

    /** [app]'s lanes from [where] ("turn card", "trip"). Never throws. */
    fun note(app: String, where: String, step: () -> androidx.car.app.navigation.model.Step?) {
        runCatching {
            val d = LaneHints.describe(step()) ?: return
            val line = "lanes ($app, $where): $d"
            synchronized(seen) { if (seen.size < MAX_LINES && seen.add(line)) DiagLog.add(line) }
        }
    }

    /** A new connection to the car: log again from the start. */
    fun reset() = synchronized(seen) { seen.clear() }
}
