package net.prototux.aare.host.templates

import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** LY-2: the wheel's "Lyrics on home" row, before MyPlay home, saying the state and toggling it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class WheelLyricsRowTest {
    @Test fun theRowSaysTheStateAndToggles() {
        var on = false
        val host = ActionsWheelHost({}, "MyPlay home", "Move map",
            lyricsHomeTitle = { if (on) "Lyrics on home: on" else "Lyrics on home: off" }, toggleLyricsHome = { on = !on })
        val rows = wheelEntries(null, null, host, {}, {})
        assertEquals(listOf(WHEEL_LYRICS_HOME, WHEEL_HOME), rows.map { it.key })
        assertEquals("Lyrics on home: off", rows[0].title)
        rows[0].run()
        assertEquals(true, on)
        assertEquals("Lyrics on home: on", wheelEntries(null, null, host, {}, {})[0].title)
    }

    @Test fun noRowWithoutIt() {
        val rows = wheelEntries(null, null, ActionsWheelHost({}, "MyPlay home", "Move map"), {}, {})
        assertEquals(listOf(WHEEL_HOME), rows.map { it.key })
    }
}
