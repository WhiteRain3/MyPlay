package net.prototux.aare.service

/**
 * LB-7: the screen-capture consent the service holds, so that a "stopped" callback that comes
 * late from a consent already replaced can't clear the new one (and with it car audio and the
 * phone mirror). Main thread only.
 */
internal class ConsentHolder<T : Any> {
    var current: T? = null
        private set

    /** Holds [next] (or nothing) and gives back the one held before, for the caller to stop. */
    fun replace(next: T?): T? {
        val old = current
        current = next
        return old?.takeIf { it !== next }
    }

    /** [stopped] ended: true (and no longer held) only when it is the one held now. */
    fun stopped(stopped: T): Boolean {
        if (current !== stopped) return false
        current = null
        return true
    }
}

/**
 * LB-8: the foreground-service types to try, in order. Android 14 can refuse the microphone and
 * location types (started from the background), and refuses the media-projection type once the
 * consent is gone; the last try leaves that one out too, so the service still runs in the
 * foreground rather than not at all.
 */
internal fun foregroundAttempts(base: Int, mediaProjectionType: Int, withProjection: Boolean, micType: Int, locationType: Int): List<Int> {
    val types = if (withProjection) base or mediaProjectionType else base
    val tries = mutableListOf(types or micType or locationType, types or micType, types or locationType, types)
    if (withProjection) tries += base
    return tries.distinct()
}
