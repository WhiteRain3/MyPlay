package net.prototux.aare.ui.phone.next

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import kotlinx.coroutines.Dispatchers

/**
 * The DJ pages read storage on [LocalDjIo]. In tests that is the composition's own thread, so their
 * data is there as soon as the page is composed, on any machine; waiting on the IO threads timed out on CI.
 */
internal fun ComposeContentTestRule.setDjContent(content: @Composable () -> Unit) =
    setContent { CompositionLocalProvider(LocalDjIo provides Dispatchers.Unconfined, content = content) }
