package net.prototux.aare.video

import android.view.KeyEvent

/** The car screen's window as key dispatch sees it (a seam for tests). */
internal interface CarKeyWindow {
    val inTouchMode: Boolean
    fun leaveTouchMode()
    fun dispatch(event: KeyEvent): Boolean
}

/**
 * Hands [event] to the car screen's window [w]. True when the window used the key, or the key
 * took it out of touch mode.
 *
 * Injected keys skip the view root's input stages, which is where a navigation key normally takes
 * a window out of touch mode. Left in it, Compose stays in touch input mode, where clickables
 * can't take focus, so a rotary knob or D-pad would have nothing to move to. So a navigation key
 * takes the window out of touch mode first: only navigation keys, so a stray steering-wheel key on
 * a touch screen doesn't bring up focus highlights; and checked every time, as the window manager
 * may put it back in touch mode.
 *
 * FP-1: the key is then still delivered. It used to be used up in leaving touch mode, as the
 * platform does, so the first press after connecting did nothing (and its release arrived with no
 * press). With nothing focused yet, Compose's first navigation key just puts the ring on the first
 * item, so the first detent still shows the ring rather than skipping past it; a push acts at once.
 */
internal fun dispatchCarKey(w: CarKeyWindow, event: KeyEvent): Boolean {
    var leftTouchMode = false
    if (event.action == KeyEvent.ACTION_DOWN && isCarNavigationKey(event.keyCode) && w.inTouchMode) {
        w.leaveTouchMode()
        leftTouchMode = !w.inTouchMode
    }
    return w.dispatch(event) || leftTouchMode
}

/** Keys that move or use focus, as in the platform's own check for leaving touch mode. */
internal fun isCarNavigationKey(code: Int) = when (code) {
    KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT,
    KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_TAB, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER,
    KeyEvent.KEYCODE_PAGE_UP, KeyEvent.KEYCODE_PAGE_DOWN, KeyEvent.KEYCODE_MOVE_HOME, KeyEvent.KEYCODE_MOVE_END -> true
    else -> false
}
