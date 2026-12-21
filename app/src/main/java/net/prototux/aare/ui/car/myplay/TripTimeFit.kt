package net.prototux.aare.ui.car.myplay

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.isSpecified

/**
 * ET-2 (the owner, with Waze: the route's time "just goes out of frame"): how a route's time is fitted
 * into the room it has, by measuring, never by guessing. Pure: the caller measures each text at full
 * size ([width], in px) against the room it really has ([room], in px).
 *
 * The steps, in order, until one fits:
 * 1. [Form.FULL] "1 h 47 min · 11:42 PM" on one line;
 * 2. [Form.COMPACT] the units shortened, "1h 47m · 11:42 PM";
 * 3. [Form.TWO_LINES] the time left above the arrival, when there is height for two lines;
 * 4. [Form.SHRUNK] the shortest of those made smaller, never below the floor ([floorScale]);
 * 5. [Form.LEFT_ONLY] the time left alone (compact), smaller only if it must be.
 *
 * Never clipped and never cut mid-number: what is shown fits whole. Hysteresis: a form better than the
 * one shown before ([previous]) is taken again only when it fits with [margin] to spare, so a time
 * that changes every minute does not jump between forms.
 */
object TripTimeFit {
    enum class Form { FULL, COMPACT, TWO_LINES, SHRUNK, LEFT_ONLY }

    /** What to draw: [lines] (one or two) at [scale] of the full size, in [form]. */
    data class Choice(val form: Form, val lines: List<String>, val scale: Float)

    /** Room to spare before a better form is taken again (8 %). */
    const val MARGIN = 0.08f

    /** "1 h 47 min" → "1h 47m", "2 d 3 h" → "2d 3h", "< 1 min" → "<1m" (CarFormat.duration's words, shortened). */
    fun compact(duration: String): String = duration
        .replace("< 1 min", "<1m")
        .replace(Regex("(\\d) d\\b"), "$1d")
        .replace(Regex("(\\d) h\\b"), "$1h")
        .replace(Regex("(\\d) min\\b"), "$1m")

    /**
     * The form for [left] (the time left, as CarFormat.duration says it) and [arrival] (the clock time),
     * either of which may be absent (the Trip time setting, or unknown). [twoLines]: there is height
     * for two lines. [floorScale]: the smallest scale allowed (the 18 sp floor over the full size).
     */
    fun choose(
        left: String?, arrival: String?, width: (String) -> Float, room: Float,
        twoLines: Boolean, floorScale: Float, previous: Form? = null, margin: Float = MARGIN,
    ): Choice? {
        if (left == null && arrival == null) return null
        val shortLeft = left?.let(::compact)
        fun line(l: String?) = listOfNotNull(l, arrival).joinToString(" · ")
        // A better form than the one shown is taken only with room to spare (hysteresis).
        fun fits(form: Form, needed: Float): Boolean {
            val limit = if (previous != null && form < previous) room * (1 - margin) else room
            return needed <= limit
        }
        fun widest(lines: List<String>) = lines.maxOf(width)

        val full = listOf(line(left))
        if (fits(Form.FULL, widest(full))) return Choice(Form.FULL, full, 1f)
        val compactLine = listOf(line(shortLeft))
        if (shortLeft != left && fits(Form.COMPACT, widest(compactLine))) return Choice(Form.COMPACT, compactLine, 1f)
        val two = if (twoLines && left != null && arrival != null) listOf(if (width(left) <= room) left else shortLeft!!, arrival) else null
        if (two != null && fits(Form.TWO_LINES, widest(two))) return Choice(Form.TWO_LINES, two, 1f)
        // Smaller: the shortest of the one line and the two lines, while it stays at the floor or above.
        val shrinkable = listOfNotNull(compactLine, two?.let { listOf(shortLeft!!, arrival!!) }).minBy(::widest)
        val scale = room / widest(shrinkable)
        val lowest = if (previous != null && Form.SHRUNK < previous) floorScale / (1 - margin) else floorScale
        if (scale >= lowest) return Choice(Form.SHRUNK, shrinkable, scale.coerceAtMost(1f))
        // The time left alone (or the arrival, when it is all there is), smaller only if it must be.
        val alone = shortLeft ?: arrival!!
        val w = width(alone)
        return Choice(Form.LEFT_ONLY, listOf(alone), if (w <= room || w <= 0f) 1f else room / w)
    }
}

/**
 * ET-2: [left] and [other] (the arrival, or the distance) fitted into [room] by measuring them with
 * [style] ([TripTimeFit.choose]), drawn as one or two lines, never below [floor]. The form shown
 * last is kept for the hysteresis. [secondStyle]: the second of two lines (quieter), else [style].
 * Tagged "[tag]_<form>" for the tests.
 */
@Composable
fun FittedTripTime(
    left: String?, other: String?, style: TextStyle, room: Dp, twoLines: Boolean, floor: TextUnit, tag: String,
    modifier: Modifier = Modifier, secondStyle: TextStyle = style,
    horizontalAlignment: Alignment.Horizontal = Alignment.CenterHorizontally,
    /** The part after " · " on one line in its own colour (the maps app's distance), when given. */
    otherColor: androidx.compose.ui.graphics.Color? = null,
) {
    val measurer = rememberTextMeasurer()
    val roomPx = with(LocalDensity.current) { room.toPx() }
    val shown = remember { arrayOfNulls<TripTimeFit.Form>(1) }
    val floorScale = if (style.fontSize.isSpecified && floor.isSpecified) (floor.value / style.fontSize.value).coerceAtMost(1f) else 1f
    val choice = remember(left, other, style, roomPx, twoLines, floorScale) {
        TripTimeFit.choose(left, other, { measurer.measure(it, style, maxLines = 1, softWrap = false).size.width.toFloat() },
            roomPx, twoLines, floorScale, previous = shown[0])
    } ?: return
    shown[0] = choice.form
    fun scaled(s: TextStyle) = s.copy(
        fontSize = if (s.fontSize.isSpecified) s.fontSize * choice.scale else s.fontSize,
        lineHeight = if (s.lineHeight.isSpecified) s.lineHeight * choice.scale else s.lineHeight,
    )
    Column(modifier.testTag("${tag}_${choice.form.name.lowercase()}"), horizontalAlignment = horizontalAlignment) {
        choice.lines.forEachIndexed { i, line ->
            val split = line.indexOf(" · ")
            if (otherColor != null && split >= 0) {
                val text = androidx.compose.ui.text.buildAnnotatedString {
                    append(line.substring(0, split + 3))
                    pushStyle(androidx.compose.ui.text.SpanStyle(color = otherColor)); append(line.substring(split + 3)); pop()
                }
                Text(text, style = scaled(style), maxLines = 1, softWrap = false)
            } else Text(line, style = scaled(if (i == 0) style else secondStyle), maxLines = 1, softWrap = false)
        }
    }
}
