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

    @Test fun agoIsAndroidsOwnInThePhonesLanguage() {
        // The one call the calls, the messages and the notifications share (KA-3 review: localised, not English-only).
        val android = { t: Long -> android.text.format.DateUtils.getRelativeTimeSpanString(t, now, android.text.format.DateUtils.MINUTE_IN_MILLIS,
            android.text.format.DateUtils.FORMAT_ABBREV_RELATIVE).toString() }
        assertEquals(android(now - 120_000), CarWords.ago(now - 120_000, now))
        assertEquals(android(now - 3 * 3_600_000L), CarWords.ago(now - 3 * 3_600_000L, now))
        assertEquals(CarWords.ago(now, now), CarWords.ago(now + 60_000, now)) // a clock a little ahead reads as now
    }

    @Test fun anArrivalIsThePhonesOwnTimeFormat() {
        // With AM/PM on 12 hours, as the maps app's trip card writes it; 24-hour phones unchanged.
        assertEquals(android.text.format.DateFormat.getTimeFormat(ctx).format(now), CarWords.arrival(ctx, now))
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
