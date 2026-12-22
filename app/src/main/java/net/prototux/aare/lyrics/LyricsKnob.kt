package net.prototux.aare.lyrics

/**
 * LY-1: the knob in the lyrics view. A turn browses the lines (following the song again
 * [FOLLOW_MS] after the last turn); a push jumps the song to the line shown; a turn while the
 * push is held nudges the timing by [NUDGE_STEP_MS]; Back closes (the caller's). Pure.
 */
class LyricsKnob(private val followMs: Long = FOLLOW_MS) {
    sealed interface Action {
        data object None : Action
        data class Seek(val ms: Long) : Action
        data class Nudge(val deltaMs: Long) : Action
    }

    /** The line being browsed; null: following the song. */
    var browse: Int? = null
        private set
    private var browsedAt = 0L
    private var heldAt = -1L
    /** The push is held (a turn now nudges this song's timing). */
    val held: Boolean get() = heldAt >= 0
    private var turnedWhileHeld = false

    /** A turn by [dir] at [t] over [count] lines, the song now at [current]. */
    fun turn(dir: Int, t: Long, count: Int, current: Int): Action {
        if (heldAt >= 0) { turnedWhileHeld = true; return Action.Nudge(dir * NUDGE_STEP_MS) }
        if (count <= 0) return Action.None
        browse = ((browse ?: current.coerceAtLeast(0)) + dir).coerceIn(0, count - 1)
        browsedAt = t
        return Action.None
    }

    fun pushDown(t: Long) { if (heldAt < 0) { heldAt = t; turnedWhileHeld = false } }

    /**
     * The push let go: the song to the line shown ([lines] synced), unless the push was held to
     * nudge. Following again afterwards.
     */
    fun pushUp(lyrics: Lrc.Lyrics?, current: Int, offsetMs: Long): Action {
        // A release whose push wasn't ours (the push that opened the lyrics, or one that went
        // elsewhere) does nothing (the Reviewer: it jumped the song back on opening).
        if (heldAt < 0) { browse = null; return Action.None }
        val nudged = turnedWhileHeld
        heldAt = -1
        turnedWhileHeld = false
        if (nudged) return Action.None
        val at = browse ?: current
        browse = null
        if (lyrics == null || !lyrics.synced) return Action.None
        val line = lyrics.lines.getOrNull(at) ?: return Action.None
        return Action.Seek((line.timeMs + offsetMs).coerceAtLeast(0))
    }

    /** The line to show at [t]: the browsed one, or [current] once browsing has rested [followMs]. */
    fun shown(current: Int, t: Long): Int {
        val b = browse ?: return current
        if (t - browsedAt >= followMs) { browse = null; return current }
        return b
    }

    companion object {
        const val FOLLOW_MS = 5_000L
        const val NUDGE_STEP_MS = LyricsEngine.NUDGE_STEP_MS
    }
}
