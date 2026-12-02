package net.prototux.aare.launch

import android.os.Handler
import android.os.Looper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration

/** VA-8: an app left on the car is kept a while, then let go; one at a time; never one that didn't start. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class HostedAppsTest {
    private class Fake : HostedApps.Launcher {
        override var connected = true
        var detached = 0
        var released = 0
        override fun detach() { detached++ }
        override fun release() { released++ }
    }

    private val apps = HostedApps({ Fake() }, keepMs = 1_000, handler = Handler(Looper.getMainLooper()))

    private fun started(pkg: String) = apps.take(pkg).also { it.displayId = 7 }

    @Test fun comingBackCarriesOn() {
        val yt = started("yt")
        apps.leave(yt)
        assertEquals(1, yt.launcher.detached)
        assertEquals("yt", apps.keptPackage)
        assertSame(yt, apps.take("yt"))
        assertEquals(0, yt.launcher.released)
    }

    @Test fun keptOnlyAWhile() {
        val yt = started("yt")
        apps.leave(yt)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(1_001))
        assertEquals(1, yt.launcher.released)
        assertNull(apps.keptPackage)
        assertNotSame(yt, apps.take("yt"))
    }

    /** SO-1: while its sound plays on (driving), the left app stays past the 2 minutes; taking it again ends that. */
    @Test fun soundOnlyKeepsItWithNoTimeLimit() {
        val yt = started("yt")
        apps.soundOnly = true
        apps.leave(yt)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(10_000))
        assertEquals(0, yt.launcher.released)
        assertEquals("yt", apps.keptPackage)
        assertSame(yt, apps.take("yt"))
        assertEquals(false, apps.soundOnly)
    }

    /** SO-1: sound-only set on an app already kept stops its timer; ending it starts a fresh one. */
    @Test fun soundOnlyOnAKeptAppThenEnded() {
        val yt = started("yt")
        apps.leave(yt)
        apps.soundOnly = true
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(5_000))
        assertEquals(0, yt.launcher.released)
        apps.soundOnly = false
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(1_001))
        assertEquals(1, yt.launcher.released)
    }

    /** SO-2: its own screen opened while still moving keeps it sound-only: leaving again starts no 2-minute drop. */
    @Test fun itsScreenOpenedWhileMovingKeepsSoundOnly() {
        val yt = started("yt")
        apps.soundOnly = true
        apps.leave(yt)
        assertSame(yt, apps.take("yt", keepSoundOnly = true))
        assertEquals(true, apps.soundOnly)
        apps.leave(yt)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(10_000))
        assertEquals(0, yt.launcher.released)
        // Another app: sound-only ends.
        apps.take("box", keepSoundOnly = true)
        assertEquals(false, apps.soundOnly)
    }

    /** SO-3: the tile's stop lets the kept sound-only app go at once. */
    @Test fun dropKeptNowLetsItGo() {
        val yt = started("yt")
        apps.soundOnly = true
        apps.leave(yt)
        apps.dropKeptNow()
        assertEquals(1, yt.launcher.released)
        assertNull(apps.keptPackage)
        assertEquals(false, apps.soundOnly)
    }

    @Test fun oneAppKeptAtATime() {
        val yt = started("yt")
        apps.leave(yt)
        val box = apps.take("box")
        assertEquals("another app: the kept one goes", 1, yt.launcher.released)
        box.displayId = 3
        apps.leave(box)
        assertEquals("box", apps.keptPackage)
    }

    @Test fun anAppThatNeverStartedIsNotKept() {
        val yt = apps.take("yt")
        apps.leave(yt)
        assertEquals(1, yt.launcher.released)
        assertNull(apps.keptPackage)
    }

    @Test fun theCarGoingLetsAllGo() {
        val yt = started("yt")
        apps.leave(yt)
        apps.releaseAll()
        assertEquals(1, yt.launcher.released)
        assertNull(apps.keptPackage)
    }
}
