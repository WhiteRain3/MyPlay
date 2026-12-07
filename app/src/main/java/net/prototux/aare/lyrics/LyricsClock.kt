package net.prototux.aare.lyrics

/**
 * LY-1: where the song is now, carried on smoothly from the player's last report (its position,
 * speed and when it said so), as Android's PlaybackState gives them. Pure; times from outside.
 */
data class LyricsClock(
    /** The position the player last reported. */
    val positionMs: Long,
    /** When it reported it (SystemClock.elapsedRealtime()); 0: unknown. */
    val updatedAtMs: Long,
    /** 1.0 playing at normal speed; 0 when paused. */
    val speed: Float,
    val playing: Boolean,
    val durationMs: Long = 0,
) {
    /** The position at [nowMs], never past the end, never before the start. */
    fun at(nowMs: Long): Long {
        if (!playing || updatedAtMs <= 0) return positionMs.coerceAtLeast(0)
        val s = if (speed > 0f) speed else 1f
        val p = positionMs + ((nowMs - updatedAtMs).coerceAtLeast(0) * s).toLong()
        return if (durationMs > 0) p.coerceIn(0, durationMs) else p.coerceAtLeast(0)
    }

    /** Whether [next] is a jump (a seek, a new song) rather than the same run continuing (within [toleranceMs]). */
    fun jumped(next: LyricsClock, toleranceMs: Long = 1_500): Boolean =
        kotlin.math.abs(at(next.updatedAtMs) - next.positionMs) > toleranceMs
}
