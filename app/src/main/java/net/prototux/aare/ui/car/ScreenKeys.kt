package net.prototux.aare.ui.car

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.input.key.Key
import net.prototux.aare.car.ButtonAction

/**
 * DJ-1 (the control-first hook): a car screen that is not one of the engine's own places (the DJ screens, and
 * later others) takes the car's controls while it is up, with no change to the engine for each screen:
 *
 * - **Turn, push and pad** go to the top screen ([Screen.onKey]: true = taken). Only a ringing call comes before
 *   it (its buttons must always answer). It is modal: what it leaves, nothing under it takes (the home's ring
 *   doesn't move behind it).
 * - **Back and a short Menu** reach it through [OverlayBackHandler] (KA-4): [ScreenKeyHandler] registers both.
 * - **A short Menu** goes to [Screen.onMenu] first, where the screen has a use for it; it closes nothing then.
 * - **Play/pause, next and previous** (a wheel key, or a push that means one) go to [Screen.onMedia] first.
 * - **Pushes** act at once (no wait for a double or triple push) unless the screen says [Screen.pushesWait].
 *
 * The last screen registered is on top. Main thread.
 */
object ScreenKeys {
    class Screen(
        val name: String, val pushesWait: Boolean,
        val onMenu: (() -> Boolean)? = null,
        val onMedia: ((ButtonAction) -> Boolean)? = null,
        /** The keys go on to whatever has the focus in it (the letter ring), not to [onKey]. */
        val toFocused: Boolean = false,
        val onKey: (Key, Boolean) -> Boolean,
    )

    private val screens = mutableStateListOf<Screen>()

    /** The screen on top, or null. */
    val top: Screen? get() = screens.lastOrNull()

    /** The engine asks first (after a ringing call): true when the top screen took [key]. */
    fun key(key: Key, shift: Boolean): Boolean = top?.onKey?.invoke(key, shift) == true

    /** The car side: a short Menu, before the overlays; true when the top screen took it. */
    fun menu(): Boolean = top?.onMenu?.invoke() == true

    /** The car side: play/pause, next or previous, before the player; true when the top screen took it. */
    fun media(action: ButtonAction): Boolean = top?.onMedia?.invoke(action) == true

    /** The car side: a push must act at once (no double or triple wait) while a screen that doesn't wait is up. */
    val plainPushes: Boolean get() = top?.let { !it.pushesWait } == true

    internal fun add(s: Screen) { screens.add(s) }
    internal fun remove(s: Screen) { screens.remove(s) }
}

/**
 * DJ-1: while [enabled], the screen [name] gets the car's turn, push and pad first ([onKey]: true = taken),
 * and Back or a short Menu runs [onBack] (which should close it or step back in it). [pushesWait]: the screen
 * uses double or triple pushes, so a single push waits for them.
 */
@Composable
fun ScreenKeyHandler(
    name: String, enabled: Boolean, pushesWait: Boolean = false, onBack: () -> Unit,
    onMenu: (() -> Boolean)? = null, onMedia: ((ButtonAction) -> Boolean)? = null, toFocused: Boolean = false,
    onKey: (Key, Boolean) -> Boolean,
) {
    val keys = rememberUpdatedState(onKey)
    val menu = rememberUpdatedState(onMenu)
    val media = rememberUpdatedState(onMedia)
    OverlayBackHandler(name, enabled, onBack)
    DisposableEffect(name, enabled, pushesWait, toFocused) {
        val s = ScreenKeys.Screen(name, pushesWait, { menu.value?.invoke() == true }, { a -> media.value?.invoke(a) == true }, toFocused) { k, shift -> keys.value(k, shift) }
        if (enabled) ScreenKeys.add(s)
        onDispose { if (enabled) ScreenKeys.remove(s) }
    }
}
