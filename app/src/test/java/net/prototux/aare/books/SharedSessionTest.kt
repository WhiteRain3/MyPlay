package net.prototux.aare.books

import android.os.Looper
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaController
import java.util.concurrent.TimeUnit
import net.prototux.aare.dj.Dj
import net.prototux.aare.dj.DjPlayer
import net.prototux.aare.dj.DjProblem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf

/** The audiobooks and Auto DJ take turns in the one media session. */
@RunWith(RobolectricTestRunner::class)
class SharedSessionTest {
    private val app = RuntimeEnvironment.getApplication()

    private fun until(what: String, ok: () -> Boolean) {
        val end = System.nanoTime() + 10_000_000_000L
        while (!ok()) {
            assertTrue("never: $what", System.nanoTime() < end)
            shadowOf(Looper.getMainLooper()).idleFor(20, TimeUnit.MILLISECONDS)
            Thread.sleep(2)
        }
    }

    @Test fun `the player follows what is asked for, and a book keeps its place`() {
        val c = Robolectric.buildService(AudiobookService::class.java).create()
        val service = c.get()
        val session = service.sessionForTest()!!
        val books = session.player as ExoPlayer
        books.setMediaItem(MediaItem.Builder().setMediaId("ch:47:3").setUri("https://example.invalid/a.mp3").build(), 90_000)
        books.playWhenReady = true

        service.useFor(DjPlayer.PLAY)
        assertTrue(session.player is DjPlayer)
        assertFalse("the book is paused, not left running", books.playWhenReady)
        assertEquals(3 to 90_000L, BookStore(app).get("47")!!.let { it.index to it.positionMs })

        service.useFor("dj:song:x")
        val dj = session.player
        service.useFor("ch:47:3")
        assertSame(books, session.player)
        assertEquals("still where it was", 90_000L, books.currentPosition)
        service.useFor(DjPlayer.PLAY)
        assertSame("the same DJ again", dj, session.player)
        c.destroy()
        assertFalse(Dj.state.value.on)
    }

    @Test fun `Auto DJ is started through the session`() {
        val c = Robolectric.buildService(AudiobookService::class.java).create()
        val session = c.get().sessionForTest()!!
        val f = MediaController.Builder(app, session.token).buildAsync()
        until("connected") { f.isDone }
        f.get().apply { setMediaItem(MediaItem.Builder().setMediaId(DjPlayer.PLAY).build()); prepare(); play() }
        // No permission to read music in this test: it says so rather than fail quietly.
        until("asked the DJ") { Dj.state.value.problem == DjProblem.NO_PERMISSION }
        assertTrue(session.player is DjPlayer)
        // A book chosen on the phone takes the session back.
        f.get().setMediaItem(MediaItem.Builder().setMediaId("credit").build())
        until("books again") { session.player is ExoPlayer }
        MediaController.releaseFuture(f)
        c.destroy()
    }
}
