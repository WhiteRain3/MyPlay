package net.prototux.aare.ui.car.myplay

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier

/**
 * Look C (design 10): parked search typed with the knob on a ring of letters, in place of the
 * on-screen keyboard. A hosted app's SearchTemplate hands its text and what to do with each key
 * ([type], [backspace], [submit], [hide]: the same as the keyboard's KeyboardSink); the skin
 * draws the ring ([MyPlaySkin.letterRing]). Only shown where the keyboard would be, so never while
 * driving.
 */
class LetterRingInput(
    /** What has been typed so far. */
    val query: String,
    /** The field's hint while nothing is typed (the app's searchHint). */
    val hint: String,
    /** How many places the app has found for [query] so far; null while it has said nothing. */
    val found: Int?,
    val type: (String) -> Unit,
    val backspace: () -> Unit,
    /** Search: the app is told, and the ring closes onto the results. */
    val submit: () -> Unit,
    /** The ring closes, the text stays (Back with nothing typed). */
    val hide: () -> Unit,
    /**
     * LR-2: true while something over the app holds the knob (a ringing call, a notice with
     * buttons): Back is then its, not the ring's. Read as state, so the ring follows it. Set by the
     * app frame.
     */
    val held: () -> Boolean = { false },
) {
    /** The same input, held while [held] says so. */
    fun heldBy(held: () -> Boolean) = LetterRingInput(query, hint, found, type, backspace, submit, hide, held)
}

/** Where a SearchTemplate finds the skin's letter ring; null: the plain keyboard. Provided by the app frame. */
val LocalLetterRing = staticCompositionLocalOf<(@Composable (LetterRingInput, Modifier) -> Unit)?> { null }

/**
 * The ring's keys and how the knob moves on them (pure, for the skin and the tests).
 *
 * KA-2 (the owner): the ring holds only characters. The rest is on keys round it: Back deletes the
 * last character (with nothing typed it closes the ring; held, it clears the text), pad right
 * searches, pad up types a space, pad down turns the ring between letters and numbers.
 */
object LetterRing {
    /** A to Z, clockwise from the top. */
    val LETTERS: List<Char> = ('A'..'Z').toList()

    /** Pad down's other ring: the digits (house numbers), then the marks that are in names and addresses. */
    val NUMBERS: List<Char> = ('0'..'9').toList() + listOf('-', '.', ',', '\'', '&', '/')

    /** The keys of the ring shown: [numbers] or the letters. */
    fun keys(numbers: Boolean): List<Char> = if (numbers) NUMBERS else LETTERS

    /** The key [by] steps (a knob detent each; negative: back) from [index], round a ring of [size] keys. */
    fun move(index: Int, by: Int, size: Int = LETTERS.size): Int = Math.floorMod(index + by, size)

    /** Where key [index] of [size] sits, in degrees (0 = right, clockwise; -90 = top), in the middle of its share. */
    fun angleDeg(index: Int, size: Int = LETTERS.size): Float = -90f + 360f / size * (index + 0.5f)

    /** Types [c] (a letter in lower case, as the design's field shows). */
    fun press(c: Char, input: LetterRingInput) = input.type(c.lowercaseChar().toString())

    /** Back: deletes the last character; with nothing typed, closes the ring. */
    fun back(input: LetterRingInput) = if (input.query.isEmpty()) input.hide() else input.backspace()

    /** Back held: the whole text goes (the ring stays open). */
    fun clear(input: LetterRingInput) = repeat(input.query.length) { input.backspace() }
}
