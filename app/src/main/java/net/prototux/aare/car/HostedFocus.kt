package net.prototux.aare.car

import android.view.KeyEvent
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * KF-1: a rectangle in the hosted display's pixels. Our own type, not android.graphics.Rect, so
 * the focus logic stays pure and testable without a phone.
 */
data class NodeBox(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val width get() = right - left
    val height get() = bottom - top
    val isEmpty get() = width <= 0 || height <= 0
    val centerX get() = (left + right) / 2f
    val centerY get() = (top + bottom) / 2f
    fun contains(o: NodeBox) = o.left >= left && o.top >= top && o.right <= right && o.bottom <= bottom
}

/**
 * KF-1, LR-1: what the walker and the text writer need of one node of a hosted app. A seam over
 * AccessibilityNodeInfo (MirrorTouchService wraps the real one), so the logic is tested with fakes.
 */
interface HostedNode {
    /** Where it is on the hosted display, in its pixels. */
    val bounds: NodeBox
    val clickable: Boolean
    val focusable: Boolean
    val editable: Boolean
    val visible: Boolean
    val text: String?
    /** LR-1: [text] is the field's hint, not typed text (AccessibilityNodeInfo.isShowingHintText). */
    val showingHint: Boolean
    /** LR-1: the field's hint ("Search YouTube"), if it says one. */
    val hint: String?
    val description: String?
    /** The app's view id ("com.google.android.youtube:id/menu_item_1"), when the app reports ids. */
    val viewId: String?
    val className: String?
    /** ACTION_CLICK; false when the app refused it. */
    fun click(): Boolean
    /** LR-1: ACTION_SET_TEXT with the whole new [text]; false when the app refused it. */
    fun setText(text: String): Boolean
    /** LR-1: ACTION_IME_ENTER (API 30+); false when it could not (older phones, or refused). */
    fun imeEnter(): Boolean
    /** KF-1: scrolls the list it is in towards [dir] (the nearest scrollable parent); false when there is none. */
    fun scroll(dir: FocusDir): Boolean
}

/** KF-1: a d-pad direction. */
enum class FocusDir { UP, DOWN, LEFT, RIGHT;
    companion object {
        fun of(keyCode: Int): FocusDir? = when (keyCode) {
            KeyEvent.KEYCODE_DPAD_UP -> UP
            KeyEvent.KEYCODE_DPAD_DOWN -> DOWN
            KeyEvent.KEYCODE_DPAD_LEFT -> LEFT
            KeyEvent.KEYCODE_DPAD_RIGHT -> RIGHT
            else -> null
        }
    }
}

/**
 * KF-1: the geometry of our own focus in a hosted app (pure). The app's own focus got stuck on
 * YouTube's chip row, so we pick the next node ourselves, from where things are on screen.
 */
object FocusPicker {
    /**
     * The indices of [boxes] in reading order: rows top to bottom, each left to right. A box joins
     * the row above when its middle lies within that row's first box, so a row of chips of
     * slightly different heights stays one row.
     */
    fun readingOrder(boxes: List<NodeBox>): List<Int> {
        val byTop = boxes.indices.sortedWith(compareBy({ boxes[it].top }, { boxes[it].left }))
        val rows = mutableListOf<MutableList<Int>>()
        for (i in byTop) {
            val row = rows.lastOrNull()
            val first = row?.first()?.let { boxes[it] }
            if (row != null && first != null && boxes[i].centerY >= first.top && boxes[i].centerY <= first.bottom) row += i
            else rows += mutableListOf(i)
        }
        return rows.flatMap { r -> r.sortedWith(compareBy({ boxes[it].left }, { boxes[it].top })) }
    }

    /**
     * The knob: the box [by] steps on from [current] in reading order (negative: back). No
     * [current]: the first (or the last, going back). Null past either end, so the caller can let
     * the app scroll.
     */
    fun step(boxes: List<NodeBox>, current: Int?, by: Int): Int? {
        if (boxes.isEmpty()) return null
        val order = readingOrder(boxes)
        if (current == null || current !in boxes.indices) return if (by >= 0) order.first() else order.last()
        val at = order.indexOf(current) + by
        return order.getOrNull(at)
    }

    /**
     * The pad: the nearest box from [from] in [dir], like Android's FocusFinder. A box counts when
     * it lies that way; those that overlap [from] across the move (its "beam") win, nearest first;
     * with none in the beam, the nearest by a distance that weighs the move 13 times the side step
     * (only with [offBeam]). Null when nothing lies that way.
     */
    fun inDirection(boxes: List<NodeBox>, from: NodeBox, dir: FocusDir, skip: Int? = null, offBeam: Boolean = true): Int? {
        val candidates = boxes.indices.filter { it != skip && boxes[it] != from && lies(from, boxes[it], dir) }
        if (candidates.isEmpty()) return null
        val inBeam = candidates.filter { beam(from, boxes[it], dir) }
        if (inBeam.isNotEmpty()) return inBeam.minWith(compareBy({ major(from, boxes[it], dir) }, { minor(from, boxes[it], dir) }))
        if (!offBeam) return null
        return candidates.minBy { val a = major(from, boxes[it], dir).toLong(); val b = minor(from, boxes[it], dir).toLong(); 13 * a * a + b * b }
    }

    /** [to] lies in [dir] of [from] (FocusFinder.isCandidate). */
    internal fun lies(from: NodeBox, to: NodeBox, dir: FocusDir): Boolean = when (dir) {
        FocusDir.LEFT -> (from.right > to.right || from.left >= to.right) && from.left > to.left
        FocusDir.RIGHT -> (from.left < to.left || from.right <= to.left) && from.right < to.right
        FocusDir.UP -> (from.bottom > to.bottom || from.top >= to.bottom) && from.top > to.top
        FocusDir.DOWN -> (from.top < to.top || from.bottom <= to.top) && from.bottom < to.bottom
    }

    /** [to] overlaps [from] across the move (left/right: in height; up/down: in width). */
    internal fun beam(from: NodeBox, to: NodeBox, dir: FocusDir): Boolean = when (dir) {
        FocusDir.LEFT, FocusDir.RIGHT -> to.bottom > from.top && to.top < from.bottom
        FocusDir.UP, FocusDir.DOWN -> to.right > from.left && to.left < from.right
    }

    /** The gap along the move, edge to edge (0 when they touch or overlap). */
    internal fun major(from: NodeBox, to: NodeBox, dir: FocusDir): Int = max(0, when (dir) {
        FocusDir.LEFT -> from.left - to.right
        FocusDir.RIGHT -> to.left - from.right
        FocusDir.UP -> from.top - to.bottom
        FocusDir.DOWN -> to.top - from.bottom
    })

    /** How far apart the middles are across the move. */
    internal fun minor(from: NodeBox, to: NodeBox, dir: FocusDir): Int = when (dir) {
        FocusDir.LEFT, FocusDir.RIGHT -> abs(from.centerY - to.centerY).toInt()
        FocusDir.UP, FocusDir.DOWN -> abs(from.centerX - to.centerX).toInt()
    }

    /** Where [box] (display pixels, display [dw] x [dh]) sits on a view [vw] x [vh] showing that display scaled to fit. */
    fun toView(box: NodeBox, dw: Int, dh: Int, vw: Int, vh: Int): NodeBox {
        if (dw <= 0 || dh <= 0) return box
        val sx = vw.toFloat() / dw
        val sy = vh.toFloat() / dh
        return NodeBox((box.left * sx).toInt(), (box.top * sy).toInt(), (box.right * sx).toInt(), (box.bottom * sy).toInt())
    }
}

/** KF-1: which nodes of a hosted app are places for our focus (pure). */
object HostedNodes {
    /** A node bigger than this share of the display is a container (a list, the page), not a place. */
    const val MAX_SHARE = 0.9f

    /**
     * The places in [all] (as read from the app, outermost first): visible, not empty, something
     * the user acts on (clickable, a text field, or a focusable leaf), not a page-sized container,
     * and one per spot (a clickable card and its clickable inner layer of the same size: the first).
     */
    fun pick(all: List<HostedNode>, displayW: Int, displayH: Int): List<HostedNode> {
        val area = displayW.toLong() * displayH
        val seen = HashSet<NodeBox>()
        return all.filter { n ->
            val b = n.bounds
            n.visible && !b.isEmpty && (n.clickable || n.editable || n.focusable) &&
                (area <= 0 || b.width.toLong() * b.height < MAX_SHARE * area) && seen.add(b)
        }
    }
}

/** KF-1: the long press of the knob's push jumps to search (pure). */
object SearchJump {
    /**
     * The node in [nodes] that looks like search: described "Search" first, then an id with
     * "search" in it, then a description with "search" in it; the first in reading order among
     * equals. Null when none.
     */
    fun find(nodes: List<HostedNode>): Int? {
        fun rank(n: HostedNode): Int? {
            val d = n.description?.trim().orEmpty()
            val id = n.viewId?.substringAfter(":id/")?.lowercase().orEmpty()
            return when {
                d.equals("search", ignoreCase = true) -> 0
                "search" in id -> 1
                d.contains("search", ignoreCase = true) -> 2
                else -> null
            }
        }
        val order = FocusPicker.readingOrder(nodes.map { it.bounds })
        return order.mapNotNull { i -> rank(nodes[i])?.let { i to it } }.minByOrNull { it.second }?.first
    }
}

/** KF-1: who gets the knob and the pad in a hosted app (pure). */
object KnobRoute {
    enum class Route { WALKER, FORWARD }

    /** API 30: an accessibility service reads the windows of other displays (getWindowsOnAllDisplays). */
    const val MIN_SDK = 30

    /**
     * Our walker when MyPlay's accessibility service is on, the phone can read the hosted display
     * and it found places on it; otherwise the keys go into the app as DPAD keys, as before KF-1.
     */
    fun of(serviceOn: Boolean, sdkInt: Int, displayId: Int, places: Int): Route =
        if (serviceOn && sdkInt >= MIN_SDK && displayId >= 0 && places > 0) Route.WALKER else Route.FORWARD

    /** The hint that turning the service on gives a better knob: only with it off, once. */
    fun hint(serviceOn: Boolean, shown: Boolean): Boolean = !serviceOn && !shown
}

/**
 * KF-1: our own focus in a hosted app ("car focus"), moved by the knob and the pad (pure; the
 * screen feeds it the app's places and does what [key] answers). Main thread.
 */
class HostedFocusWalker(private val longPressMs: Long = LONG_PRESS_MS) {
    /** What the screen does after a key. */
    sealed interface Outcome {
        /** The car focus moved (or stayed); redraw the ring. */
        data object Moved : Outcome
        /** Push: click this node (tap its middle if the click is refused). */
        data class Click(val node: HostedNode) : Outcome
        /** LR-1: push on a text field: open the letter ring writing into it. */
        data class Text(val node: HostedNode) : Outcome
        /**
         * Nothing lies that way: scroll the list [node] is in towards [dir] (YouTube's chips, the
         * grid); when it can't, send [keyCode] into the app (down and up).
         */
        data class Scroll(val node: HostedNode?, val dir: FocusDir, val keyCode: Int) : Outcome
        /** Send this key into the app (down and up), as before KF-1. */
        data class Forward(val keyCode: Int) : Outcome
        /** The key was ours, nothing to do. */
        data object None : Outcome
    }

    var places: List<HostedNode> = emptyList()
        private set
    var focus: HostedNode? = null
        private set
    private var centerDownAt = -1L

    /**
     * New places read from the app: the car focus stays on the same node (same id, text and
     * description, nearest), else on the nearest place, so it never just vanishes.
     */
    fun update(places: List<HostedNode>) {
        this.places = places
        val old = focus ?: return
        focus = places.filter { same(it, old) }.minByOrNull { dist(it.bounds, old.bounds) }
            ?: places.minByOrNull { dist(it.bounds, old.bounds) }
    }

    /** Puts the car focus on [node] (a search jump, a text field that took input focus). */
    fun focusOn(node: HostedNode) { focus = node }

    /**
     * A key the car screen got ([down] or up, at [timeMs]); [turn] says what a knob turn is in
     * this app, for the key it sends when the turn runs past the last place. Null: not ours.
     */
    fun key(keyCode: Int, shift: Boolean, down: Boolean, timeMs: Long, turn: MirroredKeys.TurnMode): Outcome? {
        when (keyCode) {
            KeyEvent.KEYCODE_TAB -> {
                if (!down) return Outcome.None
                val boxes = places.map { it.bounds }
                val at = FocusPicker.step(boxes, currentIndex(), if (shift) -1 else 1) ?: run {
                    val code = MirroredKeys.forward(keyCode, shift, turn) ?: return Outcome.None
                    return Outcome.Scroll(focus, FocusDir.of(code) ?: return Outcome.None, code)
                }
                focus = places[at]
                return Outcome.Moved
            }
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                if (down) { if (centerDownAt < 0) centerDownAt = timeMs; return Outcome.None }
                val held = if (centerDownAt < 0) 0 else timeMs - centerDownAt
                centerDownAt = -1
                return press(held)
            }
        }
        val dir = FocusDir.of(keyCode) ?: return null
        if (!down) return Outcome.None
        val from = focus
        if (from == null) {
            val first = FocusPicker.step(places.map { it.bounds }, null, 1) ?: return Outcome.Forward(keyCode)
            focus = places[first]
            return Outcome.Moved
        }
        // Left and right stay in the row (past its end the row scrolls: YouTube's chips); up and
        // down may step aside, so the chips reach the toolbar's icons above them.
        val at = FocusPicker.inDirection(places.map { it.bounds }, from.bounds, dir, skip = currentIndex(), offBeam = dir == FocusDir.UP || dir == FocusDir.DOWN)
            ?: return Outcome.Scroll(from, dir, keyCode)
        focus = places[at]
        return Outcome.Moved
    }

    /** The push let go after [heldMs]: held long, the search jump; else the node, or its text field. */
    fun press(heldMs: Long): Outcome {
        if (heldMs >= longPressMs) return if (jumpToSearch()) Outcome.Moved else Outcome.None
        val f = focus ?: return Outcome.Forward(KeyEvent.KEYCODE_DPAD_CENTER)
        textTarget(f, null)?.let { return Outcome.Text(it) }
        return Outcome.Click(f)
    }

    /** The car focus jumps to the app's search ([SearchJump]); false when it has none in view. */
    fun jumpToSearch(): Boolean {
        val i = SearchJump.find(places) ?: return false
        focus = places[i]
        return true
    }

    /**
     * LR-1: the text field a push on [focus] writes into: the node itself when editable, else the
     * app's input-focused field ([inputFocus]) or a field among the places, lying inside it (a
     * search box drawn round its field). Null: not a text field.
     */
    fun textTarget(focus: HostedNode, inputFocus: HostedNode?): HostedNode? {
        if (focus.editable) return focus
        if (inputFocus != null && inputFocus.editable && focus.bounds.contains(inputFocus.bounds)) return inputFocus
        return places.firstOrNull { it.editable && it !== focus && focus.bounds.contains(it.bounds) }
    }

    /**
     * LR-1: after a click, the app put input focus on [inputFocus] (its search page opened with
     * the field ready): the car focus goes there and the ring opens, as the phone's keyboard would.
     */
    fun afterClick(inputFocus: HostedNode?): Outcome {
        if (inputFocus == null || !inputFocus.editable) return Outcome.None
        focus = places.firstOrNull { it.bounds == inputFocus.bounds } ?: inputFocus
        return Outcome.Text(inputFocus)
    }

    private fun currentIndex(): Int? = focus?.let { f -> places.indexOf(f).takeIf { it >= 0 } }

    private fun same(a: HostedNode, b: HostedNode) =
        a.viewId == b.viewId && a.description == b.description && a.className == b.className && (a.editable || a.text == b.text)

    private fun dist(a: NodeBox, b: NodeBox): Float { val dx = a.centerX - b.centerX; val dy = a.centerY - b.centerY; return dx * dx + dy * dy }

    companion object {
        /** KF-1: a push held this long is the search jump, not a click. */
        const val LONG_PRESS_MS = 600L
    }
}

/**
 * LR-1: the letter ring's keys written into a hosted app's text field: each key sets the field's
 * whole text (ACTION_SET_TEXT); Search sends the IME's enter, or the Enter key when the phone
 * can't ([enterKey]). Pure over [HostedNode].
 */
class HostedTextWriter(private val node: HostedNode, private val enterKey: () -> Unit) {
    /** What the field holds (its hint shown counts as empty). */
    var text: String = if (node.showingHint) "" else node.text.orEmpty()
        private set

    /** The field's hint for the ring's middle, when nothing is typed. */
    val hint: String? get() = node.hint ?: node.text.takeIf { node.showingHint }

    fun type(s: String) { text += s; node.setText(text) }

    fun backspace() {
        if (text.isEmpty()) return
        text = text.dropLast(1)
        node.setText(text)
    }

    /** Search: the IME's enter (API 30+), else the Enter key. */
    fun submit() { if (!node.imeEnter()) enterKey() }
}
