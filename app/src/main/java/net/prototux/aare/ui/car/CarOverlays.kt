package net.prototux.aare.ui.car

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * KA-4 and FC-1 (the owner: Menu closed some panels and not others; and "I don't have to wait for the
 * 5 seconds to unfocus that selection"): one rule for the car screen's Back and Menu, in order:
 * 1. an overlay is open (a sheet, a panel, a card, the letter ring, a map wheel): it closes, and that
 *    is all (Back closes it through its own handler; a short Menu does the same as Back here);
 * 2. else the home's focus ring is showing ([focusShown]): it goes ([clearFocus]), and that is all;
 *    the next turn or pad key shows it again where it was;
 * 3. else the key does its usual job (Back back, Menu home or the apps; a held Menu the assistant).
 * Main thread. Overlays register with [OverlayBackHandler] while they are open.
 */
object CarOverlays {
    /** The overlays open now, oldest first, by name (for the log); the last is on top. */
    val open = mutableStateListOf<String>()

    /** The top overlay's name, or null when none is open. */
    val top: String? get() = open.lastOrNull()

    /** FC-1: the home's focus ring is showing (the engine says so). */
    var focusShown by mutableStateOf(false)

    /** FC-1: hides the home's focus ring (the engine sets it while it is on screen). */
    var clearFocus: (() -> Unit)? = null

    /** What a short Back or Menu should do first ([Step.NORMAL]: its usual job). */
    enum class Step { CLOSE_OVERLAY, CLEAR_FOCUS, NORMAL }

    /** The rule, pure: an open overlay, then a showing focus ring, then the usual job. */
    fun step(overlayOpen: Boolean, focusShown: Boolean): Step = when {
        overlayOpen -> Step.CLOSE_OVERLAY
        focusShown -> Step.CLEAR_FOCUS
        else -> Step.NORMAL
    }
}

/**
 * KA-4: a [BackHandler] for an overlay named [name], which also tells [CarOverlays] it is open while
 * [enabled], so a short Menu closes it too (CarInputs) and the log can say which one.
 */
@Composable
fun OverlayBackHandler(name: String, enabled: Boolean, onBack: () -> Unit) {
    BackHandler(enabled = enabled, onBack = onBack)
    DisposableEffect(name, enabled) {
        if (enabled) CarOverlays.open.add(name)
        onDispose { if (enabled) CarOverlays.open.remove(name) }
    }
}

/** KA-4: tells [CarOverlays] an overlay named [name] is open while [open], where its Back handler does more than close it. */
@Composable
fun RegisterOverlay(name: String, open: Boolean) {
    DisposableEffect(name, open) {
        if (open) CarOverlays.open.add(name)
        onDispose { if (open) CarOverlays.open.remove(name) }
    }
}
