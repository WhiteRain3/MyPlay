package net.prototux.aare.mirror

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** KF-1: the accessibility reading never touches the phone's own screen (display 0). */
class HostedA11yTest {
    @Test fun onlyAHostedDisplayIsEverRead() {
        assertFalse("the phone's own screen", HostedA11y.readable(0, 35))
        assertFalse("no display", HostedA11y.readable(-1, 35))
        assertTrue("a virtual display", HostedA11y.readable(7, 35))
        assertFalse("before Android 11", HostedA11y.readable(7, 29))
    }
}
