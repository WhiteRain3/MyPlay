package net.prototux.aare.ui.car.myplay

import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** KA-3 (#8): one way to write times on every car screen. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class CarWordsTest {
    private val ctx get() = ApplicationProvider.getApplicationContext<android.content.Context>()
    private val now = 1_800_000_000_000L

    @Test fun agoReadsTheSameEverywhere() {
        assertEquals("now", CarWords.ago(ctx, now - 20_000, now))
        assertEquals("now", CarWords.ago(ctx, now + 60_000, now)) // a clock a little ahead
        assertEquals("2 min ago", CarWords.ago(ctx, now - 120_000, now))
        assertEquals("59 min ago", CarWords.ago(ctx, now - 59 * 60_000L, now))
        assertEquals("3 h ago", CarWords.ago(ctx, now - 3 * 3_600_000L, now))
    }

    @Test fun theClockFollowsTheTwelveOrTwentyFourHourSetting() {
        val utc = java.util.TimeZone.getDefault()
        java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone("UTC"))
        try {
            val t = 1_800_000_000_000L // 08:00 UTC
            assertEquals("8:00", CarWords.clock(true, t))
            assertEquals("8:00", CarWords.clock(false, t))
            assertEquals("20:00", CarWords.clock(true, t + 12 * 3_600_000L))
            assertEquals("8:00", CarWords.clock(false, t + 12 * 3_600_000L))
        } finally {
            java.util.TimeZone.setDefault(utc)
        }
    }
}
