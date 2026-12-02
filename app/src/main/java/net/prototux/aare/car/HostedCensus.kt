package net.prototux.aare.car

/**
 * KF-2 (the dispatcher): whether MyPlay's accessibility can see a phone app on the car, for the
 * connection log, so the owner's first log answers it. Counts only: never any text, label or id.
 */
data class HostedCensus(
    val displayId: Int,
    /** The displays Android lets the service see windows on (0 is the phone's own screen). */
    val seenDisplays: List<Int>,
    val windows: Int,
    val nodes: Int,
    val focusables: Int,
    val clickables: Int,
    val editables: Int,
    /** Stopped counting at the cap (a very big page). */
    val capped: Boolean,
) {
    /** The log line. Pure. */
    fun line(): String = buildString {
        append("phone app accessibility: display ").append(displayId)
        append(" (service sees displays ").append(seenDisplays.sorted().joinToString(",").ifEmpty { "none" }).append("): ")
        if (windows == 0) { append("no windows on it"); return@buildString }
        append(windows).append(if (windows == 1) " window, " else " windows, ")
        append(nodes).append(if (capped) "+ nodes, " else " nodes, ")
        append(focusables).append(" focusable, ").append(clickables).append(" clickable, ")
        append(editables).append(if (editables == 1) " text field" else " text fields")
    }

    companion object {
        /** When nothing could be read at all: [why] is ours ("service off", "Android older than 11"…). Pure. */
        fun notRead(displayId: Int, why: String): String = "phone app accessibility: display $displayId not read ($why)"
    }
}
