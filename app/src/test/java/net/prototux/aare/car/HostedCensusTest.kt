package net.prototux.aare.car

import org.junit.Assert.assertEquals
import org.junit.Test

/** KF-2: the log line of what accessibility sees of a phone app on the car: counts only. */
class HostedCensusTest {
    @Test fun countsAndTheDisplaysItSees() {
        val c = HostedCensus(5, listOf(5, 0), windows = 2, nodes = 143, focusables = 37, clickables = 52, editables = 1, capped = false)
        assertEquals(
            "phone app accessibility: display 5 (service sees displays 0,5): 2 windows, 143 nodes, 37 focusable, 52 clickable, 1 text field",
            c.line(),
        )
    }

    @Test fun noWindowsOnTheAppsDisplay() {
        val c = HostedCensus(7, listOf(0), 0, 0, 0, 0, 0, false)
        assertEquals("phone app accessibility: display 7 (service sees displays 0): no windows on it", c.line())
    }

    @Test fun cappedAndNoDisplays() {
        val c = HostedCensus(3, emptyList(), 1, 1500, 9, 9, 0, capped = true)
        assertEquals(
            "phone app accessibility: display 3 (service sees displays none): 1 window, 1500+ nodes, 9 focusable, 9 clickable, 0 text fields",
            c.line(),
        )
    }

    @Test fun notRead() {
        assertEquals("phone app accessibility: display 4 not read (service off)", HostedCensus.notRead(4, "service off"))
    }
}
