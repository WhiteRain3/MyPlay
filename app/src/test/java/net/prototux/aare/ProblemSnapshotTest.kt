package net.prototux.aare

import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.text.SimpleDateFormat
import java.util.Locale

/** BG-1: the "Something went wrong" snapshot: the last minutes of the log, scrubbed, kept on the phone. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ProblemSnapshotTest {
    private val context = ApplicationProvider.getApplicationContext<android.content.Context>()
    private fun at(s: String) = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).parse(s)!!.time

    @Test fun onlyTheLastThreeMinutesOfTheLog() {
        val now = at("2026-12-19 01:55:00")
        val lines = listOf(
            "19/12 01:51:59  too old",
            "19/12 01:52:00  just in",
            "19/12 01:54:59  in",
            "no stamp",
            "18/12 01:54:00  yesterday",
        )
        assertEquals(listOf("19/12 01:52:00  just in", "19/12 01:54:59  in"), ProblemSnapshot.recent(lines, now))
    }

    @Test fun theYearTurnsOverAtNewYear() {
        val now = at("2027-01-01 00:01:00")
        assertEquals(at("2026-12-31 23:59:30"), ProblemSnapshot.stampMs("31/12 23:59:30  x", now))
        assertEquals(listOf("31/12 23:59:30  x"), ProblemSnapshot.recent(listOf("31/12 23:59:30  x"), now))
    }

    @Test fun whatLooksPersonalIsTakenOut() {
        assertEquals("19/12 01:55:00  call from <phone number> ended",
            ProblemSnapshot.scrub("19/12 01:55:00  call from +49 170 1234567 ended"))
        assertEquals("19/12 01:55:00  number <phone number>", ProblemSnapshot.scrub("19/12 01:55:00  number 0170-1234567"))
        assertEquals("mail <e-mail> failed", ProblemSnapshot.scrub("mail anna.k@example.com failed"))
        assertEquals("phone <hardware address>", ProblemSnapshot.scrub("phone 3C:5A:B4:01:02:FF"))
        assertEquals("a pair is one place", "at <place>", ProblemSnapshot.scrub("at 52.520008,13.404954"))
        // The Reviewer: local numbers without + or 0.
        assertEquals("call <phone number> ended", ProblemSnapshot.scrub("call 555 123 4567 ended"))
        assertEquals("call <phone number> ended", ProblemSnapshot.scrub("call 555-123-4567 ended"))
        assertEquals("call <phone number> ended", ProblemSnapshot.scrub("call 15551234567 ended"))
        // A place only as a pair, or named as one; other numbers with decimals stay.
        assertEquals("at <place>", ProblemSnapshot.scrub("at 52.52001 13.40495"))
        assertEquals("fix lat=<place> lon=<place>", ProblemSnapshot.scrub("fix lat=52.5200 lon=13.4049"))
        assertEquals("frame took 0.12345 s, ratio 1.33333", ProblemSnapshot.scrub("frame took 0.12345 s, ratio 1.33333"))
        // Dates, times, versions, counts and epoch times stay.
        val kept = "on 2026-12-19 at 01:55:22, v0.1.82, 12345678 bytes, at 1766109322000 ms, codes [23,66,160], 250 ms"
        assertEquals(kept, ProblemSnapshot.scrub(kept))
        // What the log needs stays: key codes, times, sizes, versions.
        val plain = "19/12 01:55:00  button KEYCODE_DPAD_CENTER press: select (250 ms after the release) [23,66,160] 1234567 bytes v0.1.80"
        assertEquals(plain, ProblemSnapshot.scrub(plain))
    }

    @Test fun aSnapshotHasTheVersionTheScreenAndTheLog() {
        val now = at("2026-12-19 01:55:00")
        val t = ProblemSnapshot.text("app com.waze, driving", listOf("19/12 01:54:00  focus: lost", "19/12 01:40:00  old"), now)
        assertTrue(t, t.contains("MyPlay: ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})"))
        assertTrue(t, t.contains("Taken: 2026-12-19 01:55:00"))
        assertTrue(t, t.contains("Car screen: app com.waze, driving"))
        assertTrue(t, t.contains("19/12 01:54:00  focus: lost"))
        assertFalse(t, t.contains("old"))
    }

    @Test fun savedListedNewestFirstKeptToTwentyReadAndDeleted() {
        val base = at("2026-12-19 01:00:00")
        repeat(ProblemSnapshot.KEEP + 2) { i -> ProblemSnapshot.save(context, "home", emptyList(), base + i * 60_000L) }
        val all = ProblemSnapshot.list(context)
        assertEquals(ProblemSnapshot.KEEP, all.size)
        assertEquals("myplay-problem-20261219-012100.txt", all.first().name)
        assertEquals(base + 2 * 60_000L, all.last().atMs)
        assertTrue(ProblemSnapshot.read(all.first()).startsWith("MyPlay problem snapshot"))
        assertTrue(ProblemSnapshot.delete(all.first()))
        assertEquals(ProblemSnapshot.KEEP - 1, ProblemSnapshot.list(context).size)
    }
}
