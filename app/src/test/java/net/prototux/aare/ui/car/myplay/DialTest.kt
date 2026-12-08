package net.prototux.aare.ui.car.myplay

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** DE-1: the owner's dial: stored, read back, swapped, turned. */
class DialTest {
    @Test fun theDefaultIsTheDialAsItWas() {
        assertEquals(DialTarget.Of(World.NAVIGATE), Dial.DEFAULT[DialSlot.UP])
        assertEquals(DialTarget.Of(World.CALLS), Dial.DEFAULT[DialSlot.RIGHT])
        assertEquals(DialTarget.Of(World.SETTINGS), Dial.DEFAULT[DialSlot.DOWN])
        assertEquals(DialTarget.Of(World.MUSIC), Dial.DEFAULT[DialSlot.LEFT])
        assertEquals(DialTarget.Of(World.APPS), Dial.DEFAULT[DialSlot.CENTRE])
        assertEquals(Dial.DEFAULT, Dial.decode(null))
    }

    @Test fun storedAndReadBack() {
        val m = Dial.DEFAULT + mapOf(
            DialSlot.UP to DialTarget.Audiobooks, DialSlot.RIGHT to DialTarget.App("media:com.example:music=1"),
            DialSlot.DOWN to DialTarget.Home, DialSlot.LEFT to DialTarget.Nothing, DialSlot.CENTRE to DialTarget.Lyrics,
        )
        assertEquals(m, Dial.decode(Dial.encode(m)))
        // Unknown parts are skipped; missing places keep the default.
        assertEquals(Dial.DEFAULT + (DialSlot.UP to DialTarget.Home), Dial.decode("up=home;down=bogus;side=world:music;centre=app:"))
        assertNull(DialTarget.byId("world:nowhere"))
    }

    @Test fun swapAndTurn() {
        val s = Dial.swap(Dial.DEFAULT, DialSlot.UP, DialSlot.CENTRE)
        assertEquals(DialTarget.Of(World.APPS), s[DialSlot.UP])
        assertEquals(DialTarget.Of(World.NAVIGATE), s[DialSlot.CENTRE])
        assertEquals(DialSlot.UP, Dial.turn(DialSlot.CENTRE, 1))
        assertEquals(DialSlot.LEFT, Dial.turn(DialSlot.CENTRE, -1))
        assertEquals(DialSlot.DOWN, Dial.turn(DialSlot.CENTRE, 3))
        // Round the dial, then the middle again.
        assertEquals(DialSlot.CENTRE, Dial.turn(DialSlot.LEFT, 1))
        assertEquals(DialSlot.UP, Dial.turn(DialSlot.LEFT, 2))
        assertEquals(DialSlot.LEFT, Dial.turn(DialSlot.UP, -2))
    }

    @Test fun everyChoice() {
        val c = Dial.choices(listOf("media:a", "car:b"))
        assertTrue(World.entries.all { DialTarget.Of(it) in c })
        assertTrue(listOf(DialTarget.Audiobooks, DialTarget.Lyrics, DialTarget.Home, DialTarget.Nothing).all { it in c })
        assertTrue(DialTarget.App("car:b") in c)
    }
}
