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
    /** The ring closes, the text stays (Back). */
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
 * KB-3 (the owner): the ring holds only characters; the pad does the rest.
 * - Pad left deletes the last character; held, it repeats, and after about a second it clears all.
 * - Pad right searches.
 * - Pad down types a space.
 * - Pad up turns the page: abc, then Abc (the next letter only in capitals, as a phone's shift),
 *   then ABC (capitals until turned again), then 123 (digits and marks), then abc again.
 * - Back leaves the ring and keeps the text (only pad left deletes).
 */
object LetterRing {
    /** A to Z, clockwise from the top. */
    val LETTERS: List<Char> = ('A'..'Z').toList()

    /** The numbers page: the digits (house numbers), then the marks that are in names and addresses. */
    val NUMBERS: List<Char> = ('0'..'9').toList() + listOf('-', '.', ',', '\'', '&', '/')

    /** KB-3: the ring's page, which pad up turns. */
    enum class Page(val label: String) {
        /** Small letters. */
        LOWER("abc"),
        /** The next letter in capitals, then small again (a phone's shift). */
        SHIFT("Abc"),
        /** Capitals until the page is turned again. */
        UPPER("ABC"),
        NUMBERS("123");

        /** Pad up: the page after this one, round. */
        val next: Page get() = entries[(ordinal + 1) % entries.size]
        val numbers: Boolean get() = this == NUMBERS
    }

    /** The keys of [page]. */
    fun keys(page: Page): List<Char> = if (page.numbers) NUMBERS else LETTERS

    /** The key shown on [page]: small letters on abc, capitals on Abc and ABC. */
    fun shown(c: Char, page: Page): Char = if (page == Page.LOWER) c.lowercaseChar() else c

    /** The key [by] steps (a knob detent each; negative: back) from [index], round a ring of [size] keys. */
    fun move(index: Int, by: Int, size: Int = LETTERS.size): Int = Math.floorMod(index + by, size)

    /** Where key [index] of [size] sits, in degrees (0 = right, clockwise; -90 = top), in the middle of its share. */
    fun angleDeg(index: Int, size: Int = LETTERS.size): Float = -90f + 360f / size * (index + 0.5f)

    /** Types [c] as [page] shows it; returns the page after it (Abc goes back to abc after one letter). */
    fun press(c: Char, page: Page, input: LetterRingInput): Page {
        input.type(shown(c, page).toString())
        return if (page == Page.SHIFT) Page.LOWER else page
    }

    /** Pad left: the last character goes. */
    fun delete(input: LetterRingInput) = input.backspace()

    /** Pad left held about a second: the whole text goes (the ring stays open). */
    fun clear(input: LetterRingInput) = repeat(input.query.length) { input.backspace() }

    /** Back: the ring closes, the text stays. */
    fun back(input: LetterRingInput) = input.hide()

    /** Pad left held: deletes repeat after [REPEAT_AFTER_MS], one each [REPEAT_EVERY_MS]; at [CLEAR_AFTER_MS] all goes. */
    const val REPEAT_AFTER_MS = 400L
    const val REPEAT_EVERY_MS = 100L
    const val CLEAR_AFTER_MS = 1_000L
}
