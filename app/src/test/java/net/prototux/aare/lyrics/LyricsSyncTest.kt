package net.prototux.aare.lyrics

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** LS-1: the lyrics' delay estimate (smoothing, routes, the stored corrections). */
class LyricsSyncTest {
    @After fun back() { LyricsSync.resetForTest() }

    @Test fun theSyncModesNudgeIsPerRouteAndBounded() {
        LyricsSync.resetForTest()
        LyricsSync.routeIs(LyricsSync.CAR)
        assertEquals(75L, LyricsSync.nudge(3))
        assertEquals(LyricsSync.CAR_FIXED_MS + 75, LyricsSync.offsetMs(0))
        LyricsSync.routeIs(LyricsSync.PHONE)
        assertEquals(0L, LyricsSync.correction)
        assertEquals(-2_000L, LyricsSync.nudge(-1_000))
        LyricsSync.routeIs(LyricsSync.CAR)
        assertEquals(75L, LyricsSync.correction)
        assertEquals("+75 ms", syncLabel(75)); assertEquals("\u221250 ms", syncLabel(-50)); assertEquals("0 ms", syncLabel(0))
    }

    @Test fun nothingShownBeforeASample() {
        assertNull(LatencyFilter().shown(0))
    }

    @Test fun theFirstSampleIsShownAtOnce() {
        val f = LatencyFilter()
        f.add(300, 1_000)
        assertEquals(300L, f.shown(1_000))
    }

    @Test fun oneOddSampleDoesNotMoveIt() {
        val f = LatencyFilter()
        for (t in 0L until 5_000L step 1_000) f.add(300, t)
        f.add(900, 5_000) // a spike: the median stays 300
        assertEquals(300L, f.shown(5_000))
        assertEquals(300L, f.shown(7_000))
    }

    @Test fun smallChangesAreIgnored() {
        val f = LatencyFilter()
        f.add(300, 0)
        for (t in 1_000L..9_000L step 1_000) f.add(330, t) // 30 ms off: under the 40 ms threshold
        assertEquals(300L, f.shown(10_000))
    }

    @Test fun aLastingChangeGlidesOverASecond() {
        val f = LatencyFilter()
        f.add(300, 0)
        f.add(500, 1_000) // the median (the upper of two) is now 500: it moves, from 1 s
        f.add(500, 2_000)
        assertEquals(300L, f.shown(1_000))
        assertEquals(400L, f.shown(1_500))
        assertEquals(500L, f.shown(2_000))
        assertEquals(500L, f.shown(9_000))
    }

    @Test fun oldSamplesLeaveTheWindow() {
        val f = LatencyFilter()
        for (t in 0L..9_000L step 1_000) f.add(500, t)
        for (t in 10_000L..20_000L step 1_000) f.add(200, t) // after 10 s only the 200s are left
        assertEquals(200L, f.shown(30_000))
    }

    @Test fun aRestartKeepsTheShownValueUntilNewSamples() {
        val f = LatencyFilter()
        for (t in 0L..4_000L step 1_000) f.add(500, t)
        f.restart(5_000)
        assertEquals(500L, f.shown(5_000))
        f.add(200, 5_500) // the old samples are gone: the first new one decides
        assertEquals(200L, f.shown(7_000))
    }

    @Test fun eachRouteHasItsDefault() {
        LyricsSync.routeIs(LyricsSync.PHONE)
        assertEquals(0L, LyricsSync.offsetMs(0))
        LyricsSync.routeIs(LyricsSync.bluetoothRoute("Some speaker"))
        assertEquals(LyricsSync.BLUETOOTH_DEFAULT_MS, LyricsSync.offsetMs(0))
        LyricsSync.routeIs(LyricsSync.CAR)
        assertEquals(LyricsSync.CAR_FIXED_MS, LyricsSync.offsetMs(0))
        LyricsSync.sample(420, 1_000)
        assertEquals(420L, LyricsSync.offsetMs(1_000))
    }

    @Test fun aNewRouteForgetsTheOldEstimate() {
        LyricsSync.routeIs(LyricsSync.CAR)
        LyricsSync.sample(600, 0)
        LyricsSync.routeIs(LyricsSync.PHONE)
        LyricsSync.routeIs(LyricsSync.CAR)
        assertEquals(LyricsSync.CAR_FIXED_MS, LyricsSync.offsetMs(0))
    }

    @Test fun theBluetoothKeyIsAHashNotTheName() {
        val k = LyricsSync.bluetoothRoute("Jo's Headphones")
        assertTrue(k.matches(Regex("bt:[0-9a-f]{8}")))
        assertFalse(k.contains("Jo", ignoreCase = true))
        assertEquals(k, LyricsSync.bluetoothRoute("Jo's Headphones"))
        // Another install (another salt): another key for the same name.
        LyricsSync.resetForTest(salt = "another install")
        assertFalse(k == LyricsSync.bluetoothRoute("Jo's Headphones"))
    }

    @Test fun correctionsRoundTripAndAreBounded() {
        val m = mapOf("car" to 75L, "bt:1a2b3c4d" to -50L, LyricsSync.PHONE to 0L)
        assertEquals(m, LyricsSync.decode(LyricsSync.encode(m)))
        assertEquals("bt:1a2b3c4d=-50;car=75;phone=0", LyricsSync.encode(m))
        assertEquals(mapOf("car" to 2_000L), LyricsSync.decode("car=99999;junk;=5;bt:x=abc"))
        assertEquals(emptyMap<String, Long>(), LyricsSync.decode(null))
        assertEquals(emptyMap<String, Long>(), LyricsSync.decode(""))
    }
}

/** LS-1: settings files (org.json, so on Robolectric). */
@org.junit.runner.RunWith(org.robolectric.RobolectricTestRunner::class)
@org.robolectric.annotation.Config(sdk = [35])
class LyricsSyncFileTest {
    /** LS-1 (the dispatcher): a settings file carries the car's and the phone's corrections, never a Bluetooth device's. */
    @Test fun bluetoothCorrectionsStayOutOfSettingsFiles() {
        val stored = "bt:1a2b3c4d=-50;car=75;phone=25"
        val file = net.prototux.aare.SettingsBackup.export(mapOf(KEY_LYRICS_SYNC to stored))
        val text = file.toString()
        assertFalse(text, text.contains("bt:"))
        assertTrue(text, text.contains("car=75;phone=25"))
        // Only Bluetooth: the key is left out.
        assertFalse(net.prototux.aare.SettingsBackup.export(mapOf(KEY_LYRICS_SYNC to "bt:1a2b3c4d=-50")).toString().contains(KEY_LYRICS_SYNC))
        // A file that has one anyway (older, or edited): it isn't taken in.
        val back = net.prototux.aare.SettingsBackup.import(net.prototux.aare.SettingsBackup.export(mapOf(KEY_LYRICS_SYNC to "car=75")).apply {
            getJSONObject("settings").getJSONObject(KEY_LYRICS_SYNC).put("v", stored)
        })
        assertEquals("car=75;phone=25", back.values[KEY_LYRICS_SYNC])
    }
}
