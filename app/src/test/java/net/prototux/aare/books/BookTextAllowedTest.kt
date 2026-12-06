package net.prototux.aare.books

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.createComposeRule
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** AB-1: a book's text shows only where the car screen says it's parked; nowhere else by default. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class BookTextAllowedTest {
    @get:Rule val compose = createComposeRule()

    @Test fun offUnlessTheCarSaysParked() {
        val seen = mutableListOf<Boolean>()
        compose.setContent {
            seen += LocalBookTextAllowed.current
            CompositionLocalProvider(LocalBookTextAllowed provides true) { seen += LocalBookTextAllowed.current }
            CompositionLocalProvider(LocalBookTextAllowed provides false) { seen += LocalBookTextAllowed.current }
        }
        compose.waitForIdle()
        assertEquals(listOf(false, true, false), seen.take(3))
    }
}
