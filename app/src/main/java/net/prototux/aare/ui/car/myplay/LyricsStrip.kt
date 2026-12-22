package net.prototux.aare.ui.car.myplay

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * LY-2 (the owner approved the mockups: glass over any maps app, at most 560 wide, a long line carried into
 * the next line's slot; docs/design/lyrics-strip). The owner: the lyrics "could be moved just always up top… next to the alert and sub icons…
 * maybe even better blended with Waze"): the lyrics as a strip in the top row, beside the glyphs, at
 * their height, its place fixed: glyphs coming and going only change its width on its left.
 *
 * Two slots: the line sung (one line, 26 sp down to 18) and under it the next line (20 sp down to
 * 16). A line sung too long for one line at 18 sp carries on in the next line's slot, cut between
 * words, never inside one; what still doesn't fit ends in "…" after a whole word.
 */
object LyricsStripFit {
    const val LINE_MAX_SP = 26f
    const val LINE_MIN_SP = 18f
    const val NEXT_MAX_SP = 20f
    const val NEXT_MIN_SP = 16f

    /** What the strip draws: the [line] at [lineSp], and the [second] slot at [secondSp] ([carried]: the line's end, not the next). */
    data class Fit(val line: String, val lineSp: Float, val second: String, val secondSp: Float, val carried: Boolean)

    /**
     * Fits [current] and [next] into [width] px; [measure] gives a text's width at a size in sp (one
     * line, never wrapped). Pure.
     */
    fun fit(current: String, next: String, width: Float, measure: (String, Float) -> Float): Fit {
        fun largest(text: String, max: Float, min: Float): Float? {
            var sp = max
            while (sp >= min) { if (measure(text, sp) <= width) return sp; sp -= 2f }
            return if (measure(text, min) <= width) min else null
        }
        largest(current, LINE_MAX_SP, LINE_MIN_SP)?.let { sp ->
            val n = largest(next, NEXT_MAX_SP, NEXT_MIN_SP)
            return Fit(current, sp, if (n != null) next else wholeWords(next, NEXT_MIN_SP, width, measure), n ?: NEXT_MIN_SP, carried = false)
        }
        // Too long even at 18 sp: as many whole words as fit, the rest in the second slot.
        val words = current.split(' ').filter { it.isNotEmpty() }
        var cut = 0
        while (cut < words.size && measure(words.take(cut + 1).joinToString(" "), LINE_MIN_SP) <= width) cut++
        if (cut == 0) cut = 1 // a single word wider than the strip: it is cut by the "…" below, not mid-word on screen
        val first = words.take(cut).joinToString(" ")
        val rest = words.drop(cut).joinToString(" ")
        val line = if (measure(first, LINE_MIN_SP) <= width) first else wholeWords(first, LINE_MIN_SP, width, measure)
        return Fit(line, LINE_MIN_SP, wholeWords(rest, LINE_MIN_SP, width, measure), LINE_MIN_SP, carried = true)
    }

    /** [text] at [sp] in [width]: whole, or as many whole words as fit and then "…". */
    fun wholeWords(text: String, sp: Float, width: Float, measure: (String, Float) -> Float): String {
        if (text.isEmpty() || measure(text, sp) <= width) return text
        val words = text.split(' ').filter { it.isNotEmpty() }
        var n = words.size - 1
        while (n > 0 && measure(words.take(n).joinToString(" ") + " …", sp) > width) n--
        return if (n <= 0) "…" else words.take(n).joinToString(" ") + " …"
    }
}

const val LYRICS_STRIP_TAG = "home_lyrics_strip"

/**
 * LY-2: the strip, [width] wide and [height] high (the glyphs' height). In the artwork's colours, as the
 * card was; [glass]: over a map (Waze), a dark see-through glass like Waze's own bars, fading in on its
 * left edge, rather than a solid card.
 */
@Composable
fun LyricsStrip(card: HomeLyricCard, theme: LyricsTheme, width: Dp, height: Dp, glass: Boolean, night: Boolean, modifier: Modifier = Modifier) {
    val swatch = remember(card.songKey, card.art) { card.art?.let { ArtPalette.cached(card.songKey + "#" + System.identityHashCode(it), it) } }
    val target = remember(swatch, theme) { LyricsColours.of(swatch, theme) }
    val ease = tween<Color>(600)
    val accent by animateColorAsState(target.accent, ease, label = "strip accent")
    val lineColour by animateColorAsState(if (glass) (if (night) Color(0xFFF2F4F8) else Color(0xFF0E121B)) else target.line, ease, label = "strip line")
    val nextColour by animateColorAsState(if (glass) (if (night) Color(0xFFAAB3C8) else Color(0xFF3A4458)) else target.next, ease, label = "strip next")
    val top by animateColorAsState(target.top, ease, label = "strip top")
    val shape = RoundedCornerShape(18.dp)
    val glassColour = if (night) Color(0xD90B1318) else Color(0xE6F4F6FA)
    val background = if (glass) {
        // Waze's bars: dark see-through glass; the artwork's colour only as a faint wash from the right.
        Brush.horizontalGradient(0f to glassColour.copy(alpha = 0f), 0.06f to glassColour, 0.75f to glassColour, 1f to top.copy(alpha = if (night) 0.9f else 0.35f).compositeOverGlass(glassColour))
    } else Brush.verticalGradient(listOf(target.top, target.bottom))
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val textWidth = width - 16.dp - 4.dp - 12.dp - 16.dp
    val fit = remember(card.lyric.current, card.lyric.next, textWidth) {
        val w = with(density) { textWidth.toPx() }
        LyricsStripFit.fit(card.lyric.current, card.lyric.next, w) { t, sp ->
            measurer.measure(t, TextStyle(fontSize = sp.sp, fontWeight = FontWeight.Bold), maxLines = 1, softWrap = false).size.width.toFloat()
        }
    }
    Box(
        modifier.width(width).height(height).clip(shape).background(background)
            .let { if (glass) it else it.border(1.5.dp, target.edge, shape) }
            .padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 6.dp)
            .testTag(LYRICS_STRIP_TAG),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(4.dp).fillMaxHeight(0.8f).clip(RoundedCornerShape(2.dp)).background(accent))
            Spacer(Modifier.width(12.dp))
            Column {
                if (card.lyric.gap) {
                    Text("♪ ♪ ♪", style = TextStyle(fontSize = 22.sp, fontWeight = FontWeight.Bold, color = accent), maxLines = 1,
                        modifier = Modifier.testTag(LYRICS_GAP_TAG))
                    if (card.lyric.next.isNotBlank()) Text(LyricsStripFit.wholeWords(card.lyric.next, LyricsStripFit.NEXT_MIN_SP, with(density) { textWidth.toPx() }) { t, sp ->
                        measurer.measure(t, TextStyle(fontSize = sp.sp, fontWeight = FontWeight.Bold), maxLines = 1, softWrap = false).size.width.toFloat() },
                        style = TextStyle(fontSize = LyricsStripFit.NEXT_MIN_SP.sp, fontWeight = FontWeight.Medium, color = nextColour), maxLines = 1, softWrap = false)
                } else {
                    Text(fit.line, style = TextStyle(fontSize = fit.lineSp.sp, lineHeight = (fit.lineSp * 1.15f).sp, fontWeight = FontWeight.Bold, color = lineColour),
                        maxLines = 1, softWrap = false, modifier = Modifier.testTag(HOME_LYRIC_TAG))
                    if (fit.second.isNotEmpty()) Text(fit.second,
                        style = TextStyle(fontSize = fit.secondSp.sp, lineHeight = (fit.secondSp * 1.15f).sp,
                            fontWeight = if (fit.carried) FontWeight.Bold else FontWeight.Medium, color = if (fit.carried) lineColour else nextColour),
                        maxLines = 1, softWrap = false, modifier = Modifier.testTag(LYRICS_NEXT_TAG))
                }
            }
        }
    }
}

private fun Color.compositeOverGlass(glass: Color): Color = Color(androidx.core.graphics.ColorUtils.compositeColors(
    android.graphics.Color.argb((alpha * 255).toInt(), (red * 255).toInt(), (green * 255).toInt(), (blue * 255).toInt()),
    android.graphics.Color.argb((glass.alpha * 255).toInt(), (glass.red * 255).toInt(), (glass.green * 255).toInt(), (glass.blue * 255).toInt()),
))
