package net.prototux.aare.ui.car.myplay

import androidx.compose.ui.graphics.Color
import net.prototux.aare.ui.car.myplay.LyricsStripGlass.over
import org.junit.Assert.assertTrue
import org.junit.Test

/** LY-2 (the dispatcher): both lines keep WCAG AA on the glass over any map, by day and night, whatever the artwork. */
class LyricsStripGlassTest {
    private val maps = listOf(Color.White, Color.Black, Color(0xFFEDE8DC), Color(0xFF1D2433), Color(0xFF3D8BFF), Color(0xFFFFD54F), Color(0xFF4CAF50))
    private val arts = listOf(Color.White, Color.Black, Color(0xFFF05A30), Color(0xFFFFEB3B), Color(0xFF18B2A6), Color(0xFF8F5BFF))

    @Test fun bothLinesKeepAAEverywhereUnderTheText() {
        for (night in listOf(true, false)) for (map in maps) for (art in arts) {
            // Under the words: the glass, and at the right end the wash, each over the map.
            for (under in listOf(LyricsStripGlass.glass(night), LyricsStripGlass.washEnd(night, art))) {
                val bg = under.over(map)
                for ((name, text) in listOf("line" to LyricsStripGlass.line(night), "next" to LyricsStripGlass.next(night))) {
                    val c = LyricsStripGlass.contrast(text, bg)
                    assertTrue("night=$night map=$map art=$art $name: $c", c >= 4.5)
                }
            }
        }
    }
}
