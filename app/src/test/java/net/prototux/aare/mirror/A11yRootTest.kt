package net.prototux.aare.mirror

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** KF-2: root adds MyPlay's service to the list and keeps every other entry. */
class A11yRootTest {
    private val me = "io.github.whiterain3.myplay/net.prototux.aare.mirror.MirrorTouchService"

    @Test fun anEmptyOrUnsetListGetsJustOurs() {
        assertEquals(me, A11yRoot.merged(null, me))
        assertEquals(me, A11yRoot.merged("", me))
        assertEquals(me, A11yRoot.merged("null", me))
    }

    @Test fun otherServicesAreKeptInOrder() {
        val other = "com.a/.Svc:com.b/com.b.Other"
        assertEquals("$other:$me", A11yRoot.merged(other, me))
    }

    @Test fun alreadyThereIsNotAddedTwice() {
        assertEquals("com.a/.Svc:$me", A11yRoot.merged("com.a/.Svc:$me", me))
        // The short form of the same service counts as there.
        assertEquals("com.x/.S", A11yRoot.merged("com.x/.S", "com.x/com.x.S"))
    }

    @Test fun emptyEntriesAndSpacesAreDropped() {
        assertEquals("com.a/.Svc:$me", A11yRoot.merged(" com.a/.Svc:: ", me))
    }

    @Test fun holdsEitherForm() {
        assertTrue(A11yRoot.holds("com.a/.Svc:$me", me))
        assertTrue(A11yRoot.holds("com.x/.S", "com.x/com.x.S"))
        assertFalse(A11yRoot.holds("null", me))
        assertFalse(A11yRoot.holds(null, me))
    }

    @Test fun onlyPlainNamesGoToTheShell() {
        assertTrue(A11yRoot.shellSafe("com.a/.Svc:$me:com.b/com.b.Outer\$Inner"))
        assertFalse(A11yRoot.shellSafe("com.a/.S'; rm -rf /"))
        assertFalse(A11yRoot.shellSafe("com.a/.S vc"))
        assertFalse(A11yRoot.shellSafe(""))
        // ASCII only (the Reviewer): a non-ASCII letter is refused too.
        assertFalse(A11yRoot.shellSafe("com.é/.S"))
    }

    @Test fun theValueIsTheLastNonBlankLine() {
        assertEquals("com.a/.S", A11yRoot.lastLine("Notice\ncom.a/.S\n\n"))
        assertEquals("", A11yRoot.lastLine(""))
    }

    @Test fun theCommandWritesTheListAndTurnsAccessibilityOn() {
        assertEquals(
            "settings put secure enabled_accessibility_services '$me' && settings put secure accessibility_enabled 1",
            A11yRoot.putCommand(me),
        )
    }
}
