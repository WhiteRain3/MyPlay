package net.prototux.aare.ui.car.myplay

import net.prototux.aare.ui.car.myplay.TripTimeFit.Form
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** ET-2: the trip time's fit, with a fixed-width stand-in for the font (10 px a character). */
class TripTimeFitTest {
    private val w: (String) -> Float = { it.length * 10f }
    private val floor = 18f / 26f

    private fun fit(left: String?, arrival: String?, room: Float, two: Boolean = true, previous: Form? = null) =
        TripTimeFit.choose(left, arrival, w, room, two, floor, previous)!!

    @Test fun compactUnits() {
        assertEquals("1h 47m", TripTimeFit.compact("1 h 47 min"))
        assertEquals("23h 59m", TripTimeFit.compact("23 h 59 min"))
        assertEquals("2d", TripTimeFit.compact("2 d"))
        assertEquals("2d 3h", TripTimeFit.compact("2 d 3 h"))
        assertEquals("14m", TripTimeFit.compact("14 min"))
        assertEquals("<1m", TripTimeFit.compact("< 1 min"))
        assertEquals("1h", TripTimeFit.compact("1 h"))
    }

    @Test fun eachStepInTurnAsTheRoomShrinks() {
        val left = "1 h 47 min"; val arrival = "11:42 PM"            // full line 21 chars, compact 17
        assertEquals(Form.FULL, fit(left, arrival, 300f).form)
        assertEquals(listOf("1 h 47 min · 11:42 PM"), fit(left, arrival, 210f).lines)
        fit(left, arrival, 200f).let { assertEquals(Form.COMPACT, it.form); assertEquals(listOf("1h 47m · 11:42 PM"), it.lines) }
        // Two lines: "1 h 47 min" (100) over "11:42 PM" (80).
        fit(left, arrival, 160f).let { assertEquals(Form.TWO_LINES, it.form); assertEquals(listOf("1 h 47 min", "11:42 PM"), it.lines); assertEquals(1f, it.scale) }
        // Too narrow for the full time left on its line: the compact one (60) over the arrival (80).
        fit(left, arrival, 90f).let { assertEquals(Form.TWO_LINES, it.form); assertEquals(listOf("1h 47m", "11:42 PM"), it.lines) }
        // Smaller, down to the floor: two lines need 80 at full size.
        fit(left, arrival, 70f).let { assertEquals(Form.SHRUNK, it.form); assertEquals(70f / 80f, it.scale, 0.001f) }
        // Below the floor: the time left alone.
        fit(left, arrival, 50f).let { assertEquals(Form.LEFT_ONLY, it.form); assertEquals(listOf("1h 47m"), it.lines) }
    }

    @Test fun withoutRoomForTwoLinesItShrinksTheOneLine() {
        fit("1 h 47 min", "11:42 PM", 150f, two = false).let { assertEquals(Form.SHRUNK, it.form); assertEquals(listOf("1h 47m · 11:42 PM"), it.lines) }
        fit("1 h 47 min", "11:42 PM", 100f, two = false).let { assertEquals(Form.LEFT_ONLY, it.form) }
    }

    @Test fun whatIsShownAlwaysFits() {
        val values = listOf("1 h 47 min" to "11:42 PM", "23 h 59 min" to "23:59", "2 d" to "23:59", "2 d 3 h" to "11:42 PM", "14 min" to "18:42", "< 1 min" to "9:05 AM")
        for ((left, arrival) in values) for (room in listOf(60f, 80f, 100f, 130f, 160f, 200f, 260f, 400f)) for (two in listOf(true, false)) {
            val c = fit(left, arrival, room, two)
            val widest = c.lines.maxOf(w) * c.scale
            assertTrue("$left · $arrival in $room: $c", widest <= room + 0.01f)
            assertTrue("never cut: whole texts only", c.lines.all { it in listOf(left, arrival, TripTimeFit.compact(left), "$left · $arrival", "${TripTimeFit.compact(left)} · $arrival") })
            if (c.form != Form.LEFT_ONLY) assertTrue("the floor: $c", c.scale >= floor - 0.001f)
        }
    }

    @Test fun onlyWhatTheSettingShows() {
        fit("1 h 47 min", null, 300f).let { assertEquals(listOf("1 h 47 min"), it.lines) }
        fit(null, "11:42 PM", 300f).let { assertEquals(listOf("11:42 PM"), it.lines) }
        fit("1 h 47 min", null, 80f).let { assertEquals(Form.COMPACT, it.form); assertEquals(listOf("1h 47m"), it.lines) }
        assertNull(TripTimeFit.choose(null, null, w, 100f, true, floor))
    }

    /** Hysteresis: once a smaller form is shown, the better one comes back only with 8 % to spare. */
    @Test fun noJumpingBetweenForms() {
        val left = "1 h 47 min"; val arrival = "11:42 PM"            // full line 210
        assertEquals(Form.FULL, fit(left, arrival, 210f).form)
        assertEquals("just fits, but COMPACT was shown", Form.COMPACT, fit(left, arrival, 210f, previous = Form.COMPACT).form)
        assertEquals(Form.COMPACT, fit(left, arrival, 225f, previous = Form.COMPACT).form)
        assertEquals("fits with 8 % to spare", Form.FULL, fit(left, arrival, 230f, previous = Form.COMPACT).form)
        // Going down needs no margin.
        assertEquals(Form.COMPACT, fit(left, arrival, 200f, previous = Form.FULL).form)
    }

    /** The speed disc's line: low in the ring, under the speed, it has less width than across the middle. */
    @Test fun theRingIsNarrowerLowDown() {
        val o = net.prototux.aare.ui.car.myplay.orbit.OrbitSkin
        val middle = o.hubTimeRoom(83f, above = 0f, line = 30f)
        val under = o.hubTimeRoom(83f, above = 90f, line = 30f)
        val larger = o.hubTimeRoom(83f, above = 117f, line = 39f)
        assertTrue("$middle > $under > $larger", middle > under && under > larger)
        assertTrue(middle <= 166f)
        assertEquals(0f, o.hubTimeRoom(83f, above = 300f, line = 30f), 0f)
    }
}
