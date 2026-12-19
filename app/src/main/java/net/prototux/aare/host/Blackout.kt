package net.prototux.aare.host

import android.view.MotionEvent

/**
 * BO-1: the car screen dark (pure black) while everything else carries on: music, the maps app's
 * voice, calls and the link itself. Only the picture goes; the projection keeps running (a black
 * frame, repeated by the encoder as for any still screen), so the car never sees a change.
 *
 * The gate: while dark, the first key, knob turn or touch only wakes the screen. The rest of that
 * same press (its release), of that touch (to its lift) and the knob's detents in the same flick
 * ([SETTLE_MS]) are swallowed too, so the input that woke never also acts. KA-2 (#4, the knob
 * audit): the media keys ([MEDIA_KEYS]: the wheel's play/pause, next and previous) act at once and
 * leave the screen dark: music is what Blackout is for.
 */
class BlackoutGate(
    private val isOn: () -> Boolean,
    private val wake: () -> Unit,
    private val now: () -> Long,
) {
    /** Keys pressed while dark: their releases are swallowed. */
    private val held = HashSet<Int>()
    /** A touch that woke the screen, swallowed to its lift. */
    private var touching = false
    /** When an input last woke the screen (knob turns and touchpad moves close behind are part of it). */
    private var wokeAt = Long.MIN_VALUE / 2

    /** A key from the car; true when it is the gate's (wakes or finishes a waking press), not for the screen. */
    fun key(code: Int, down: Boolean): Boolean {
        if (code in MEDIA_KEYS && code !in held) return false
        if (isOn()) {
            // A release of a key pressed before the dark is let through: whatever waits for it gets it.
            if (!down) return held.remove(code)
            held += code
            wakeNow()
            return true
        }
        if (code in held) {
            if (!down) held.remove(code)
            return true
        }
        return false
    }

    /** A knob turn; true when it is the gate's. */
    fun turn(): Boolean {
        if (isOn()) { wakeNow(); return true }
        return now() - wokeAt < SETTLE_MS
    }

    /** A touch event ([MotionEvent] action); true when it is the gate's. */
    fun touch(action: Int): Boolean {
        val a = action and MotionEvent.ACTION_MASK
        if (isOn() && a == MotionEvent.ACTION_DOWN) { touching = true; wakeNow(); return true }
        if (touching) {
            if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) touching = false
            return true
        }
        return false
    }

    /** A touchpad report (the car's own pad): any wakes; those right behind are part of it. */
    fun touchpad(): Boolean {
        if (isOn()) { wakeNow(); return true }
        return now() - wokeAt < SETTLE_MS
    }

    private fun wakeNow() {
        wokeAt = now()
        wake()
    }

    companion object {
        /** How long after waking the knob's and the touchpad's next steps still belong to the waking one. */
        const val SETTLE_MS = 400L

        /** KA-2 (#4): keys that act while dark and never wake it (the music's own keys). */
        val MEDIA_KEYS = setOf(
            android.view.KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, android.view.KeyEvent.KEYCODE_MEDIA_PLAY,
            android.view.KeyEvent.KEYCODE_MEDIA_PAUSE, android.view.KeyEvent.KEYCODE_MEDIA_NEXT,
            android.view.KeyEvent.KEYCODE_MEDIA_PREVIOUS, android.view.KeyEvent.KEYCODE_HEADSETHOOK,
        )
    }
}

/**
 * BO-1: whether a new connection starts dark: only when the link dropped while dark and came back
 * within [KEEP_MS] (a reconnect, as the head unit's network lease, DC-2); a fresh connect is awake.
 */
object BlackoutMemory {
    const val KEEP_MS = 120_000L

    private var droppedDarkAt: Long? = null

    /** The link dropped; [dark]: the screen was dark then. */
    @Synchronized fun linkDropped(dark: Boolean, nowMs: Long) { droppedDarkAt = if (dark) nowMs else null }

    /** A connection starts: dark again only when it is a reconnect of a dark one (asked once). */
    @Synchronized fun startDark(nowMs: Long): Boolean {
        val at = droppedDarkAt ?: return false
        droppedDarkAt = null
        return nowMs - at in 0..KEEP_MS
    }
}
