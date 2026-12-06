package net.prototux.aare.host

/**
 * LB-3: a link sent to the car ("Send to car") while no car is connected, held until a car session
 * has its apps and then opened there. One link, in memory only (it can be private: never saved,
 * never logged), and only for [CarVideo.WAIT_MS] from when it was sent, so it can't open much later.
 */
object PendingCarLink {
    private data class Held(val link: String, val atMs: Long)

    @Volatile private var held: Held? = null

    /** Holds [link], sent at [atMs] (elapsedRealtime); a newer one replaces it. */
    fun hold(link: String, atMs: Long) {
        held = Held(link, atMs)
    }

    /**
     * The link held and when it was sent, when still within [CarVideo.WAIT_MS] of [nowMs]; it is let
     * go either way. Null when none (or too old).
     */
    @Synchronized
    fun take(nowMs: Long): Pair<String, Long>? {
        val h = held ?: return null
        held = null
        val age = nowMs - h.atMs
        return if (age in 0..CarVideo.WAIT_MS) h.link to h.atMs else null
    }

    /** Whether a link is held (for tests and the log; never the link itself). */
    val waiting: Boolean get() = held != null
}
