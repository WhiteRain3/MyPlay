package net.prototux.aare.mirror

import android.accessibilityservice.AccessibilityService
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction
import androidx.annotation.RequiresApi
import net.prototux.aare.car.FocusDir
import net.prototux.aare.car.HostedNode
import net.prototux.aare.car.HostedNodes
import net.prototux.aare.car.NodeBox

/**
 * KF-1, LR-1: the thin part over Android's accessibility for a phone app on the car screen. It
 * reads the nodes of the hosted app's display (API 30+: the windows of every display) through
 * MyPlay's accessibility service, and wraps each in [HostedNode]; what to do with them is pure
 * (net.prototux.aare.car.HostedFocusWalker). Needs a phone and the service on, so untested here.
 */
internal object HostedA11y {
    /** A big page has some hundreds of nodes; past these we stop rather than stall the car's knob. */
    private const val MAX_NODES = 1_500
    private const val MAX_DEPTH = 60

    /**
     * KF-1 (the Reviewer): which displays may ever be read: only a hosted (virtual) one, never 0,
     * the phone's own screen, and only from API 30 (the windows of every display).
     */
    internal fun readable(displayId: Int, sdk: Int): Boolean = sdk >= Build.VERSION_CODES.R && displayId > 0

    /** The places for our focus on [displayId] ([w] x [h] pixels); empty without the service, before API 30, or nothing read. */
    fun places(displayId: Int, w: Int, h: Int): List<HostedNode> {
        val service = MirrorTouchService.instance ?: return emptyList()
        if (!readable(displayId, Build.VERSION.SDK_INT)) return emptyList()
        val all = ArrayList<HostedNode>()
        runCatching {
            for (root in roots(service, displayId)) collect(root, 0, all)
        }
        return HostedNodes.pick(all, w, h)
    }

    /** LR-1: the hosted app's text field with input focus on [displayId], if any. */
    fun inputFocus(displayId: Int): HostedNode? {
        val service = MirrorTouchService.instance ?: return null
        if (!readable(displayId, Build.VERSION.SDK_INT)) return null
        return runCatching {
            roots(service, displayId).firstNotNullOfOrNull { it.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) }
                ?.takeIf { it.isEditable }?.let(::Node)
        }.getOrNull()
    }

    /**
     * KF-2: the log line saying whether the service can see [displayId] at all: counts only, never
     * any text. Read the same way as [places] (visible nodes, same caps), so it says what the knob gets.
     */
    fun censusLine(displayId: Int): String {
        val service = MirrorTouchService.instance ?: return net.prototux.aare.car.HostedCensus.notRead(displayId, "service off")
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return net.prototux.aare.car.HostedCensus.notRead(displayId, "Android older than 11")
        if (!readable(displayId, Build.VERSION.SDK_INT)) return net.prototux.aare.car.HostedCensus.notRead(displayId, "not a phone app's display")
        return runCatching { census(service, displayId).line() }
            .getOrElse { net.prototux.aare.car.HostedCensus.notRead(displayId, "error ${it.javaClass.simpleName}") }
    }

    @RequiresApi(Build.VERSION_CODES.R)
    private fun census(service: AccessibilityService, displayId: Int): net.prototux.aare.car.HostedCensus {
        val all = service.windowsOnAllDisplays
        val seen = (0 until all.size()).map { all.keyAt(it) }
        val windows = all.get(displayId).orEmpty()
        val nodes = ArrayList<HostedNode>()
        for (w in windows) w.root?.let { collect(it, 0, nodes) }
        return net.prototux.aare.car.HostedCensus(
            displayId = displayId, seenDisplays = seen, windows = windows.size, nodes = nodes.size,
            focusables = nodes.count { it.focusable }, clickables = nodes.count { it.clickable },
            editables = nodes.count { it.editable }, capped = nodes.size >= MAX_NODES,
        )
    }

    @RequiresApi(Build.VERSION_CODES.R)
    private fun roots(service: AccessibilityService, displayId: Int): List<AccessibilityNodeInfo> =
        service.windowsOnAllDisplays.get(displayId).orEmpty().mapNotNull { it.root }

    /** Outermost first, so a clickable card comes before its inner layers ([HostedNodes.pick] keeps the first). */
    private fun collect(n: AccessibilityNodeInfo, depth: Int, out: MutableList<HostedNode>) {
        if (out.size >= MAX_NODES || depth > MAX_DEPTH) return
        if (!n.isVisibleToUser) return
        out += Node(n)
        for (i in 0 until n.childCount) {
            val c = runCatching { n.getChild(i) }.getOrNull() ?: continue
            collect(c, depth + 1, out)
        }
    }

    /** One node of the hosted app, read once (its bounds and texts) when wrapped. */
    private class Node(private val info: AccessibilityNodeInfo) : HostedNode {
        override val bounds: NodeBox = Rect().also(info::getBoundsInScreen).let { NodeBox(it.left, it.top, it.right, it.bottom) }
        override val clickable = info.isClickable
        override val focusable = info.isFocusable
        override val editable = info.isEditable
        override val visible = info.isVisibleToUser
        override val text: String? = info.text?.toString()
        override val showingHint = info.isShowingHintText
        override val hint: String? = info.hintText?.toString()
        override val description: String? = info.contentDescription?.toString()
        override val viewId: String? = info.viewIdResourceName
        override val className: String? = info.className?.toString()

        override fun click(): Boolean = act { info.performAction(AccessibilityNodeInfo.ACTION_CLICK) }

        override fun setText(text: String): Boolean = act {
            info.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, Bundle().apply {
                putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
            })
        }

        override fun imeEnter(): Boolean =
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && act { info.performAction(AccessibilityAction.ACTION_IME_ENTER.id) }

        override fun scroll(dir: FocusDir): Boolean = act {
            val exact = when (dir) {
                FocusDir.UP -> AccessibilityAction.ACTION_SCROLL_UP
                FocusDir.DOWN -> AccessibilityAction.ACTION_SCROLL_DOWN
                FocusDir.LEFT -> AccessibilityAction.ACTION_SCROLL_LEFT
                FocusDir.RIGHT -> AccessibilityAction.ACTION_SCROLL_RIGHT
            }
            val sideways = dir == FocusDir.LEFT || dir == FocusDir.RIGHT
            // The nearest parent that scrolls that way: one offering the directional action, else
            // one shaped like it (a row of chips is wide and low), so Right on a card of the grid
            // never scrolls the grid down.
            var p: AccessibilityNodeInfo? = info
            var hops = 0
            while (p != null && hops++ < MAX_DEPTH) {
                if (p.isScrollable) {
                    if (p.actionList.any { it.id == exact.id }) return@act p.performAction(exact.id)
                    val r = Rect().also(p::getBoundsInScreen)
                    if (sideways == (r.width() > 2 * r.height())) {
                        val forward = dir == FocusDir.DOWN || dir == FocusDir.RIGHT
                        return@act p.performAction(if (forward) AccessibilityNodeInfo.ACTION_SCROLL_FORWARD else AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD)
                    }
                }
                p = p.parent
            }
            false
        }

        /** The node may have gone with the page (the app moved on): then the action is simply refused. */
        private inline fun act(block: () -> Boolean): Boolean = runCatching { info.refresh(); block() }.getOrDefault(false)
    }
}
