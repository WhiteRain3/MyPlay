package net.prototux.aare.lyrics

import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import net.prototux.aare.Settings
import net.prototux.aare.media.PlaybackInfo
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Collections

/** LY-1 (the dispatcher's privacy call): songs go to LRCLIB only while the lyrics are open. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LyricsEnginePrivacyTest {
    private val context = ApplicationProvider.getApplicationContext<android.content.Context>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val asked = Collections.synchronizedList(mutableListOf<String>())
    private val playback = MutableStateFlow<PlaybackInfo?>(null)
    private val settings = Settings(context)

    @After fun stop() = scope.cancel()

    private fun song(title: String) = PlaybackInfo("com.example.music", title, "Some Artist", "Album", null, true, 0, 200_000, 1)

    private fun waitFor(ms: Long = 5_000, done: () -> Boolean) {
        val until = System.currentTimeMillis() + ms
        while (!done() && System.currentTimeMillis() < until) Thread.sleep(20)
    }

    @Test fun nothingIsSentUntilTheLyricsAreOpen() {
        java.io.File(context.filesDir, "lyrics").deleteRecursively()
        val engine = LyricsEngine(context, scope, playback, settings) { url -> asked += url; null }
        playback.value = song("First Song")
        Thread.sleep(1_500) // past the settle time
        assertEquals("a song playing with the lyrics closed is not sent", emptyList<String>(), asked.toList())
        engine.viewing(true)
        waitFor { asked.isNotEmpty() }
        assertTrue(asked.first().contains("track_name=First+Song"))
        // While open, the next song is looked up too; closed again, the one after is not.
        playback.value = song("Second Song")
        waitFor { asked.any { "Second+Song" in it } }
        engine.viewing(false)
        val before = asked.size
        playback.value = song("Third Song")
        Thread.sleep(1_500)
        assertEquals(before, asked.size)
    }

    @Test fun localOnlySendsNothingEvenOpen() {
        java.io.File(context.filesDir, "lyrics").deleteRecursively()
        settings.myplayLyricsLocalOnly = true
        try {
            val engine = LyricsEngine(context, scope, playback, settings) { url -> asked += url; null }
            engine.viewing(true)
            playback.value = song("Local Only")
            waitFor(2_000) { engine.state.value == LyricsState.NotFound }
            assertEquals(LyricsState.NotFound, engine.state.value)
            assertEquals(emptyList<String>(), asked.toList())
        } finally {
            settings.myplayLyricsLocalOnly = false
        }
    }
}
