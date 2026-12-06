package net.prototux.aare.car

import android.view.KeyEvent

/**
 * KP-1 (the owner: YouTube's controls hide before the knob can reach them): while a phone app on
 * the car plays video, the knob is its player, through the app's own media session, needing none of
 * its on-screen controls:
 * - a push plays or pauses; a turn (or left and right) seeks back or on by [seekStepMs];
 * - a double push shows the app's own controls and hands the knob to the focus walker there;
 * - up or down hands the knob to the focus walker too ([Mode.FOCUS]);
 * - [idleBackMs] after the last input in focus mode, the knob is the player again.
 * With no session for the app ([player] false), every key goes on as before ([Action.Pass]).
 * Pure; the caller runs [due] when [pendingUntil] passes (a single push waits for a second one).
 */
class PlayerKnob(
    private val doubleMs: Long = DOUBLE_MS,
    private val idleBackMs: Long = IDLE_BACK_MS,
) {
    enum class Mode { PLAYER, FOCUS }

    sealed interface Action {
        data object PlayPause : Action
        data class Seek(val deltaMs: Long) : Action
        /** Show the app's controls and give the knob to the walker (a double push, or up or down). */
        data object ToFocus : Action
        /** Not the player's key: the walker's, or into the app, as before KP-1. */
        data object Pass : Action
        /** Taken, nothing to do now (a key's up, or a push waiting to see if a second comes). */
        data object None : Action
    }

    var mode = Mode.PLAYER
        private set
    /** When the knob was last used (any key), for the overlay and the return to the player. */
    var lastInputAt = -1L
        private set
    private var pushAt = -1L
    private val held = HashSet<Int>()

    /** When a waiting single push becomes a play or pause ([due]); -1: none waiting. */
    val pendingUntil: Long get() = if (pushAt < 0) -1 else pushAt + doubleMs

    /**
     * A key at [t] (uptime ms). [player]: the app has a session playing (or just paused) now.
     * Back and keys the player doesn't know are always [Action.Pass].
     */
    fun key(keyCode: Int, shift: Boolean, down: Boolean, t: Long, player: Boolean, seekStepMs: Long): Action {
        if (!player) { mode = Mode.PLAYER; pushAt = -1; return Action.Pass }
        if (keyCode !in KNOB_KEYS) return Action.Pass
        lastInputAt = t
        // A key's up goes where its down went: a down taken here keeps its up here (also after
        // that down switched to focus mode), and an up of a down the walker had stays the walker's.
        if (!down) return if (held.remove(keyCode)) Action.None else Action.Pass
        if (mode == Mode.FOCUS) return Action.Pass
        held += keyCode
        return when (keyCode) {
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER ->
                if (pushAt >= 0 && t - pushAt <= doubleMs) { pushAt = -1; toFocus() } else { pushAt = t; Action.None }
            KeyEvent.KEYCODE_TAB -> Action.Seek(if (shift) -seekStepMs else seekStepMs)
            KeyEvent.KEYCODE_DPAD_LEFT -> Action.Seek(-seekStepMs)
            KeyEvent.KEYCODE_DPAD_RIGHT -> Action.Seek(seekStepMs)
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> toFocus()
            else -> Action.Pass
        }
    }

    private fun toFocus(): Action {
        mode = Mode.FOCUS
        pushAt = -1
        return Action.ToFocus
    }

    /** At [now]: a single push whose second never came plays or pauses. */
    fun due(now: Long): Action {
        if (pushAt < 0 || now - pushAt <= doubleMs) return Action.None
        pushAt = -1
        return Action.PlayPause
    }

    /** At [now]: true when focus mode ended by itself ([idleBackMs] without input) and the knob is the player again. */
    fun idle(now: Long, player: Boolean): Boolean {
        if (mode != Mode.FOCUS || !player || lastInputAt < 0 || now - lastInputAt < idleBackMs) return false
        mode = Mode.PLAYER
        held.clear()
        return true
    }

    companion object {
        const val DOUBLE_MS = 300L
        const val IDLE_BACK_MS = 8_000L
        /** The overlay fades this long after the last input. */
        const val OVERLAY_MS = 4_000L
        const val SEEK_DEFAULT_MS = 10_000L
        /** A paused video still counts as the player this long after it last played. */
        const val PAUSED_KEEP_MS = 120_000L

        private val KNOB_KEYS = setOf(
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER, KeyEvent.KEYCODE_TAB,
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT,
        )

        /** Whether the app's session makes the knob its player: playing, or paused within [PAUSED_KEEP_MS] of playing. */
        fun isPlayer(playing: Boolean, lastPlayingAt: Long, now: Long): Boolean =
            playing || (lastPlayingAt >= 0 && now - lastPlayingAt <= PAUSED_KEEP_MS)

        /** Where a seek by [deltaMs] lands: from the position now (extrapolated while playing), within the video. */
        fun seekTarget(positionMs: Long, sampledAtMs: Long, playing: Boolean, durationMs: Long, deltaMs: Long, nowMs: Long): Long {
            val at = positionMs + if (playing && sampledAtMs > 0) (nowMs - sampledAtMs).coerceAtLeast(0) else 0
            val to = at + deltaMs
            return if (durationMs > 0) to.coerceIn(0, durationMs) else to.coerceAtLeast(0)
        }

        /** A player's own play or pause button (YouTube's "Play video", "Pause video"), from its accessibility labels. */
        fun isPlayerControl(description: String?, viewId: String?): Boolean =
            viewId?.contains("play_pause", ignoreCase = true) == true ||
                description?.trim()?.let { PLAY_PAUSE.matches(it) } == true

        private val PLAY_PAUSE = Regex("(?i)(play|pause)( video)?")

        /** Without the service, how long the app's controls are taken to stay up after a wake. */
        const val CONTROLS_GUESS_MS = 3_000L
        /** With it, the least time between two wakes (a read refreshes every half second). */
        const val WAKE_GAP_MS = 700L

        /**
         * Whether to wake the app's controls (a tap on the video) for a knob input now. A tap while
         * they show hides them, so: with the service reading the app, only while no player control
         * shows; without it, only once they have surely hidden again since the last wake.
         */
        fun shouldWake(serviceReads: Boolean, controlsShown: Boolean, lastWakeAt: Long, now: Long): Boolean = when {
            lastWakeAt < 0 -> !serviceReads || !controlsShown
            serviceReads -> !controlsShown && now - lastWakeAt >= WAKE_GAP_MS
            else -> now - lastWakeAt >= CONTROLS_GUESS_MS
        }

        /**
         * Whether the app's controls may be woken at all (the Reviewer's KP-1 HOLD): with a session,
         * only while it plays (a paused video keeps its controls up, and a tap could play it again);
         * with none, only for a video app.
         */
        fun mayWake(hasSession: Boolean, playing: Boolean, videoApp: Boolean): Boolean =
            if (hasSession) playing else videoApp

        /**
         * Where the wake tap goes on a [w] x [h] display: the middle of the top third, clear of the
         * player's central play, pause and skip buttons (the Reviewer: never the centre).
         */
        fun wakePoint(w: Int, h: Int): Pair<Float, Float> = w * 0.5f to h * WAKE_Y

        /** How far down the wake tap goes: above the central controls, below the top bar. */
        const val WAKE_Y = 0.3f

        /** "1:02:03" or "4:05". */
        fun clock(ms: Long): String {
            val s = (ms.coerceAtLeast(0) / 1000)
            val h = s / 3600
            val m = (s % 3600) / 60
            val sec = s % 60
            return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%d:%02d".format(m, sec)
        }
    }
}

/** KP-1: how far a knob turn seeks in a phone app's video, in seconds: 10 or 30. */
var net.prototux.aare.Settings.myplayHostedSeekSeconds: Int
    get() = prefs.getInt("myplay_hosted_seek_s", 10).let { if (it == 30) 30 else 10 }
    set(v) = prefs.edit().putInt("myplay_hosted_seek_s", if (v == 30) 30 else 10).apply()
