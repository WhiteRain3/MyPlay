package net.prototux.aare.car

import android.view.KeyEvent
import net.prototux.aare.car.HostedFocusWalker.Outcome
import net.prototux.aare.car.MirroredKeys.TurnMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** KF-1, LR-1: our own focus in a hosted app (YouTube's page, as the owner had it in the car). */
class HostedFocusTest {
    class FakeNode(
        val name: String,
        override val bounds: NodeBox,
        override val clickable: Boolean = true,
        override val editable: Boolean = false,
        override val description: String? = null,
        override val viewId: String? = null,
        override var text: String? = null,
        override var showingHint: Boolean = false,
        override val hint: String? = null,
        override val visible: Boolean = true,
        override val focusable: Boolean = false,
        val imeEnterWorks: Boolean = true,
    ) : HostedNode {
        override val className: String? = null
        val written = ArrayList<String>()
        var enters = 0
        var clicks = 0
        override fun click(): Boolean { clicks++; return true }
        override fun setText(text: String): Boolean { written += text; this.text = text; showingHint = false; return true }
        override fun imeEnter(): Boolean { if (imeEnterWorks) enters++; return imeEnterWorks }
        override fun scroll(dir: FocusDir) = false
        override fun toString() = name
    }

    private fun box(l: Int, t: Int, r: Int, b: Int) = NodeBox(l, t, r, b)

    // A 1280 x 720 car screen: YouTube's toolbar, its chip row, then the video grid.
    private val back = FakeNode("back", box(8, 8, 72, 72), description = "Navigate up")
    private val field = FakeNode("searchBox", box(88, 8, 900, 72), viewId = "com.google.android.youtube:id/search_box")
    private val camera = FakeNode("camera", box(1060, 8, 1124, 72), description = "Create")
    private val search = FakeNode("search", box(1140, 8, 1204, 72), description = "Search")
    private val avatar = FakeNode("avatar", box(1212, 8, 1272, 72), description = "Account")
    private val explore = FakeNode("explore", box(8, 88, 72, 136))
    private val all = FakeNode("All", box(88, 90, 168, 134))
    private val music = FakeNode("Music", box(176, 90, 276, 134))
    private val gaming = FakeNode("Gaming", box(284, 90, 400, 134))
    private val news = FakeNode("News", box(408, 90, 500, 134))
    private val live = FakeNode("Live", box(1050, 90, 1130, 134))
    private val recent = FakeNode("Recent", box(1140, 90, 1204, 134))
    private val card1 = FakeNode("card1", box(8, 150, 420, 450))
    private val card2 = FakeNode("card2", box(430, 150, 842, 450))
    private val card3 = FakeNode("card3", box(852, 150, 1264, 450))
    private val card4 = FakeNode("card4", box(8, 460, 420, 720))
    private val youtube: List<FakeNode> = listOf(card3, news, back, card1, music, search, camera, explore, all, gaming, live, recent, avatar, field, card2, card4)
    private val boxes = youtube.map { it.bounds }

    private fun go(from: FakeNode, dir: FocusDir): FakeNode? = FocusPicker.inDirection(boxes, from.bounds, dir, youtube.indexOf(from))?.let { youtube[it] }

    @Test fun readingOrderIsToolbarThenChipsThenGrid() {
        val order = FocusPicker.readingOrder(boxes).map { youtube[it].name }
        assertEquals(listOf("back", "searchBox", "camera", "search", "avatar", "explore", "All", "Music", "Gaming", "News", "Live", "Recent",
            "card1", "card2", "card3", "card4"), order)
    }

    @Test fun chipsOfDifferentHeightsAreOneRow() {
        val b = listOf(box(100, 92, 200, 132), box(0, 88, 90, 136), box(210, 90, 300, 134))
        assertEquals(listOf(1, 0, 2), FocusPicker.readingOrder(b))
    }

    @Test fun theKnobStepsInReadingOrderAndStopsAtTheEnds() {
        val order = FocusPicker.readingOrder(boxes)
        assertEquals(order.first(), FocusPicker.step(boxes, null, 1))
        assertEquals(order.last(), FocusPicker.step(boxes, null, -1))
        val recentAt = youtube.indexOf(recent)
        assertEquals(youtube.indexOf(card1), FocusPicker.step(boxes, recentAt, 1))
        assertEquals(youtube.indexOf(live), FocusPicker.step(boxes, recentAt, -1))
        assertNull(FocusPicker.step(boxes, youtube.indexOf(card4), 1))
        assertNull(FocusPicker.step(boxes, youtube.indexOf(back), -1))
        assertNull(FocusPicker.step(emptyList(), null, 1))
    }

    @Test fun fromTheChipsUpReachesTheBackArrowAndTheSearchIcon() {
        assertSame(back, go(explore, FocusDir.UP))
        assertSame(search, go(recent, FocusDir.UP))
        assertSame(camera, go(live, FocusDir.UP))
        assertSame(field, go(gaming, FocusDir.UP))
    }

    @Test fun alongTheToolbarLeftAndRight() {
        assertSame(back, go(field, FocusDir.LEFT))
        assertSame(camera, go(field, FocusDir.RIGHT))
        assertSame(search, go(camera, FocusDir.RIGHT))
        assertSame(avatar, go(search, FocusDir.RIGHT))
        assertSame(search, go(avatar, FocusDir.LEFT))
        assertNull(go(back, FocusDir.LEFT))
        assertNull(go(avatar, FocusDir.RIGHT))
        assertNull(go(search, FocusDir.UP))
    }

    @Test fun alongTheChipsAndDownToTheGrid() {
        assertSame(all, go(explore, FocusDir.RIGHT))
        assertSame(music, go(all, FocusDir.RIGHT))
        assertSame(explore, go(all, FocusDir.LEFT))
        assertSame(live, go(news, FocusDir.RIGHT))
        assertSame(card1, go(explore, FocusDir.DOWN))
        assertSame(card2, go(news, FocusDir.DOWN))
        assertSame(card3, go(recent, FocusDir.DOWN))
        assertSame(card4, go(card1, FocusDir.DOWN))
        assertSame(card1, go(card4, FocusDir.UP))
        assertSame(card2, go(card1, FocusDir.RIGHT))
    }

    @Test fun backDownFromTheToolbarToTheChips() {
        assertSame(explore, go(back, FocusDir.DOWN))
        assertSame(recent, go(search, FocusDir.DOWN))
    }

    @Test fun withNothingInTheBeamTheNearestWins() {
        // The home page's toolbar: only a logo at the left and icons at the right.
        val logo = box(8, 8, 140, 72)
        val cast = box(980, 8, 1060, 72)
        val icon = box(1140, 8, 1204, 72)
        val chip = box(408, 90, 500, 134)
        val b = listOf(logo, cast, icon, chip)
        assertEquals(0, FocusPicker.inDirection(b, chip, FocusDir.UP, 3))
        assertEquals(1, FocusPicker.inDirection(b, box(800, 90, 900, 134), FocusDir.UP))
    }

    @Test fun aRowIsPreferredToSomethingCloserOffTheBeam() {
        val from = box(0, 0, 100, 100)
        val farInBeam = box(400, 0, 500, 100)
        val nearOff = box(120, 200, 220, 300)
        assertEquals(0, FocusPicker.inDirection(listOf(farInBeam, nearOff), from, FocusDir.RIGHT))
    }

    @Test fun theDisplayMapsOntoTheView() {
        assertEquals(box(10, 20, 30, 40), FocusPicker.toView(box(10, 20, 30, 40), 1280, 720, 1280, 720))
        assertEquals(box(5, 10, 15, 20), FocusPicker.toView(box(10, 20, 30, 40), 1280, 720, 640, 360))
    }

    @Test fun placesAreVisibleActionableAndNotThePage() {
        val page = FakeNode("page", box(0, 0, 1280, 720), clickable = false, focusable = true)
        val hidden = FakeNode("hidden", box(0, 0, 10, 10), visible = false)
        val empty = FakeNode("empty", box(5, 5, 5, 30))
        val text = FakeNode("label", box(0, 0, 100, 20), clickable = false)
        val inner = FakeNode("inner", card1.bounds)
        val picked = HostedNodes.pick(listOf(page, hidden, empty, text, card1, inner, field), 1280, 720)
        assertEquals(listOf(card1, field), picked)
    }

    @Test fun searchJumpFindsSearch() {
        assertEquals(youtube.indexOf(search), SearchJump.find(youtube))
        val byId = listOf(card1, FakeNode("s", box(0, 0, 9, 9), viewId = "app:id/menu_search"))
        assertEquals(1, SearchJump.find(byId))
        val loose = listOf(FakeNode("h", box(0, 0, 9, 9), description = "Search history"), card2)
        assertEquals(0, SearchJump.find(loose))
        assertNull(SearchJump.find(listOf(card1, card2)))
        // "Search" described beats an id with search in it.
        assertEquals(youtube.indexOf(search), SearchJump.find(youtube + FakeNode("x", box(0, 600, 9, 609), viewId = "a:id/search_x")))
    }

    @Test fun theWalkerWithTheServiceOnTheKeysOtherwise() {
        assertEquals(KnobRoute.Route.WALKER, KnobRoute.of(serviceOn = true, sdkInt = 30, displayId = 5, places = 3))
        assertEquals(KnobRoute.Route.FORWARD, KnobRoute.of(serviceOn = false, sdkInt = 34, displayId = 5, places = 3))
        assertEquals(KnobRoute.Route.FORWARD, KnobRoute.of(serviceOn = true, sdkInt = 29, displayId = 5, places = 3))
        assertEquals(KnobRoute.Route.FORWARD, KnobRoute.of(serviceOn = true, sdkInt = 34, displayId = -1, places = 3))
        assertEquals(KnobRoute.Route.FORWARD, KnobRoute.of(serviceOn = true, sdkInt = 34, displayId = 5, places = 0))
        assertTrue(KnobRoute.hint(serviceOn = false, shown = false))
        assertFalse(KnobRoute.hint(serviceOn = false, shown = true))
        assertFalse(KnobRoute.hint(serviceOn = true, shown = false))
    }

    private fun walker() = HostedFocusWalker().apply { update(youtube) }
    private fun HostedFocusWalker.tap(code: Int, shift: Boolean = false, at: Long = 0, held: Long = 50): Outcome? {
        key(code, shift, true, at, TurnMode.UP_DOWN)
        return key(code, shift, false, at + held, TurnMode.UP_DOWN)
    }
    private fun HostedFocusWalker.down(code: Int, shift: Boolean = false) = key(code, shift, true, 0, TurnMode.UP_DOWN)

    @Test fun theKnobWalksAndRunsOffTheEndIntoTheApp() {
        val w = walker()
        assertEquals(Outcome.Moved, w.down(KeyEvent.KEYCODE_TAB))
        assertSame(back, w.focus)
        assertEquals(Outcome.Moved, w.down(KeyEvent.KEYCODE_TAB))
        assertSame(field, w.focus)
        assertEquals(Outcome.Moved, w.down(KeyEvent.KEYCODE_TAB, shift = true))
        assertSame(back, w.focus)
        // Before the first place: the app gets the turn as its key, to scroll.
        assertEquals(Outcome.Scroll(back, FocusDir.UP, KeyEvent.KEYCODE_DPAD_UP), w.down(KeyEvent.KEYCODE_TAB, shift = true))
        assertEquals(Outcome.None, w.key(KeyEvent.KEYCODE_TAB, false, false, 0, TurnMode.UP_DOWN))
    }

    @Test fun thePadMovesAndPastTheEdgeTheAppScrolls() {
        val w = walker()
        w.focusOn(recent)
        // The last chip: the row scrolls, never a jump up to the account icon.
        assertEquals(Outcome.Scroll(recent, FocusDir.RIGHT, KeyEvent.KEYCODE_DPAD_RIGHT), w.down(KeyEvent.KEYCODE_DPAD_RIGHT))
        assertEquals(Outcome.Moved, w.down(KeyEvent.KEYCODE_DPAD_UP))
        assertSame(search, w.focus)
        assertNull(w.down(KeyEvent.KEYCODE_BACK))
        assertNull(w.down(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE))
    }

    @Test fun theFirstPadKeyPutsTheFocusOnTheFirstPlace() {
        val w = walker()
        assertEquals(Outcome.Moved, w.down(KeyEvent.KEYCODE_DPAD_DOWN))
        assertSame(back, w.focus)
    }

    @Test fun pushClicksAndHoldingItJumpsToSearch() {
        val w = walker()
        w.focusOn(card2)
        assertEquals(Outcome.Click(card2), w.tap(KeyEvent.KEYCODE_DPAD_CENTER))
        assertEquals(Outcome.Moved, w.tap(KeyEvent.KEYCODE_DPAD_CENTER, held = 900))
        assertSame(search, w.focus)
        assertEquals(Outcome.Click(search), w.tap(KeyEvent.KEYCODE_ENTER, at = 2_000))
    }

    /** KF-1: the button given "Search in the app" (the knob push's hold is Next by default). */
    @Test fun aButtonJumpsToSearch() {
        val w = walker()
        w.focusOn(card4)
        assertTrue(w.jumpToSearch())
        assertSame(search, w.focus)
        val none = HostedFocusWalker().apply { update(listOf(card1, card2)); focusOn(card1) }
        assertFalse(none.jumpToSearch())
        assertSame(card1, none.focus)
        assertEquals(ButtonAction.APP_SEARCH, ButtonAction.byId("app_search"))
    }

    @Test fun pushWithNoFocusGoesToTheApp() {
        assertEquals(Outcome.Forward(KeyEvent.KEYCODE_DPAD_CENTER), walker().tap(KeyEvent.KEYCODE_DPAD_CENTER))
    }

    @Test fun theFocusFollowsItsNodeAcrossReads() {
        val w = walker()
        w.focusOn(search)
        val again = FakeNode("search2", box(1140, 10, 1204, 74), description = "Search")
        w.update(listOf(back, again, card1))
        assertSame(again, w.focus)
        // Gone: the nearest place.
        w.update(listOf(back, card3))
        assertSame(card3, w.focus)
    }

    @Test fun pushOnATextFieldOpensTheRing() {
        val edit = FakeNode("edit", box(100, 12, 880, 68), editable = true, text = "Search YouTube", showingHint = true)
        val w = HostedFocusWalker().apply { update(youtube + edit) }
        w.focusOn(edit)
        assertEquals(Outcome.Text(edit), w.tap(KeyEvent.KEYCODE_DPAD_CENTER))
        // On the box drawn round the field: the field.
        w.focusOn(field)
        assertEquals(Outcome.Text(edit), w.tap(KeyEvent.KEYCODE_DPAD_CENTER))
        assertSame(edit, w.textTarget(field, edit))
        assertNull(w.textTarget(card1, edit))
    }

    @Test fun aClickThatOpensAFieldOpensTheRing() {
        val w = walker()
        val edit = FakeNode("edit", box(100, 12, 880, 68), editable = true)
        assertEquals(Outcome.Text(edit), w.afterClick(edit))
        assertSame(edit, w.focus)
        assertEquals(Outcome.None, w.afterClick(card1))
        assertEquals(Outcome.None, w.afterClick(null))
    }

    @Test fun theRingWritesTheWholeText() {
        val edit = FakeNode("edit", box(0, 0, 10, 10), editable = true, text = "Search YouTube", showingHint = true)
        var enters = 0
        val writer = HostedTextWriter(edit) { enters++ }
        assertEquals("", writer.text)
        assertEquals("Search YouTube", writer.hint)
        writer.type("c"); writer.type("a"); writer.type("t")
        writer.backspace()
        writer.type("r")
        assertEquals(listOf("c", "ca", "cat", "ca", "car"), edit.written)
        assertEquals("car", writer.text)
        writer.submit()
        assertEquals(1, edit.enters)
        assertEquals(0, enters)
    }

    @Test fun theRingStartsFromWhatTheFieldHoldsAndFallsBackToEnter() {
        val edit = FakeNode("edit", box(0, 0, 10, 10), editable = true, text = "lofi", hint = "Search", imeEnterWorks = false)
        var enters = 0
        val writer = HostedTextWriter(edit) { enters++ }
        assertEquals("lofi", writer.text)
        assertEquals("Search", writer.hint)
        writer.backspace(); writer.backspace(); writer.backspace(); writer.backspace(); writer.backspace()
        assertEquals("", writer.text)
        assertEquals(listOf("lof", "lo", "l", ""), edit.written)
        writer.submit()
        assertEquals(1, enters)
    }
}
