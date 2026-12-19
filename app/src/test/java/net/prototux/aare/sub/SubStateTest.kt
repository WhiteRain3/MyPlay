package net.prototux.aare.sub

import android.os.Bundle
import androidx.test.core.app.ApplicationProvider
import net.prototux.aare.DiagLog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** SB-1: AudiSub's state bundle (contract 1), the signing pin, and the joined knob turns. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SubStateTest {
    private fun bundle(knob: Boolean = true) = Bundle().apply {
        putInt("apiVersion", 1)
        putString("connection", "connected")
        putInt("subOn", 1)
        putInt("bass", 62)
        putInt("bypass", 0)
        putBoolean("hasBypass", true)
        putLong("bypassAutoOffAtElapsedMs", 0)
        putBoolean("bypassRequiresHold", true)
        putBoolean("hasBassKnob", knob)
        putStringArray("presetNames", arrayOf("Quiet", "Drive", "Party"))
        putBooleanArray("presetSubOn", booleanArrayOf(true, true, true))
        putIntArray("presetBass", intArrayOf(20, 55, 90))
        putBooleanArray("presetBypass", booleanArrayOf(false, false, true))
        putInt("activePreset", 1)
        putBoolean("linkHeld", true)
        putLong("lastSeenElapsedMs", 1234)
        putString("aKeyFromANewerAudiSub", "ignored")
    }

    @Test fun theBundleReads() {
        val s = SubState.from(bundle())
        assertEquals(SubState.Connection.CONNECTED, s.connection)
        assertTrue(s.connected)
        assertEquals(true, s.subOn)
        assertEquals(62, s.bass)
        assertEquals(false, s.bypass)
        assertTrue(s.showsBypass)
        assertEquals(listOf("Quiet", "Drive", "Party"), s.presets.map { it.name })
        assertEquals(SubState.Preset("Party", true, 90, true), s.presets[2])
        assertEquals(1, s.activePreset)
        assertTrue("a preset that turns Full bass on needs the hold", s.presetNeedsHold(2))
        assertFalse(s.presetNeedsHold(1))
    }

    @Test fun unknownsAndMissingKeys() {
        val s = SubState.from(Bundle().apply { putString("connection", "outOfRange"); putInt("subOn", -1); putInt("bass", -1); putInt("bypass", -1) })
        assertEquals(SubState.Connection.OUT_OF_RANGE, s.connection)
        assertNull(s.subOn); assertNull(s.bass); assertNull(s.bypass)
        assertFalse(s.hasBassKnob); assertFalse(s.showsBypass)
        assertTrue(s.presets.isEmpty())
        assertEquals(SubState.Connection.IDLE, SubState.from(Bundle().apply { putString("connection", "somethingNew") }).connection)
    }

    @Test fun noBassKnobHidesBassFullBassAndPresets() {
        val s = SubState.from(bundle(knob = false))
        assertFalse(s.showsBypass)
        assertTrue(s.presets.isEmpty())
    }

    @Test fun theFullBassCountdown() {
        val s = SubState.from(bundle().apply { putInt("bypass", 1); putLong("bypassAutoOffAtElapsedMs", 100_000) })
        assertEquals(30L, s.bypassSecondsLeft(70_000))
        assertEquals(1L, s.bypassSecondsLeft(99_500))
        assertEquals(0L, s.bypassSecondsLeft(120_000))
        assertNull(SubState.from(bundle()).bypassSecondsLeft(70_000))
    }

    @Test fun onlyAudiSubsOneKey() {
        assertTrue(SubLink.pinned(listOf(SubLink.AUDISUB_CERT_SHA256)))
        assertTrue(SubLink.pinned(listOf(SubLink.AUDISUB_CERT_SHA256.uppercase())))
        assertFalse("ours is not AudiSub's", SubLink.pinned(listOf("5c39f23994ffbdb49e073d1c1393ea0af9768db3ba481b64b735c363ee7943c1")))
        assertFalse("a second signer", SubLink.pinned(listOf(SubLink.AUDISUB_CERT_SHA256, "00")))
        assertFalse(SubLink.pinned(emptyList()))
    }

    @Test fun quickTurnsAreJoined() {
        val j = SubLink.BassJoiner()
        assertTrue("the first turn queues a send", j.add(1))
        assertFalse(j.add(2))
        assertFalse(j.add(-1))
        assertEquals(2, j.take())
        assertTrue("after the send, the next turn queues again", j.add(3))
        assertEquals(3, j.take())
    }

    /** An app under AudiSub's name signed with another key: refused, one log line, never bound. */
    @Test fun anotherAppUnderAudiSubsNameIsRefused() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val info = android.content.pm.PackageInfo().apply {
            packageName = SubLink.AUDISUB_PACKAGE
            applicationInfo = android.content.pm.ApplicationInfo().apply { packageName = SubLink.AUDISUB_PACKAGE }
            @Suppress("DEPRECATION")
            signatures = arrayOf(android.content.pm.Signature(byteArrayOf(1, 2, 3, 4)))
        }
        shadowOf(context.packageManager).installPackage(info)
        assertEquals(SubLink.Absent.WRONG_SIGNER, SubLink.refusal(context.packageManager))
        val logBefore = DiagLog.lines.value.size
        val link = SubLink(context) {}
        link.start()
        assertTrue(shadowOf(context as android.app.Application).boundServiceConnections.isEmpty())
        assertEquals(logBefore + 1, DiagLog.lines.value.size)
        assertTrue(DiagLog.lines.value.last().endsWith("sub: AudiSub not used: signed with another key"))
        link.stop()
    }

    /** No AudiSub (most owners): nothing bound, nothing shown, nothing logged. */
    @Test fun withoutAudiSubNothingHappens() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        assertEquals(SubLink.Absent.NOT_INSTALLED, SubLink.refusal(context.packageManager))
        val states = mutableListOf<SubState?>()
        val logBefore = DiagLog.lines.value.size
        val link = SubLink(context) { states += it }
        link.start()
        assertTrue(shadowOf(context as android.app.Application).boundServiceConnections.isEmpty())
        var answered: SubResult? = null
        link.setSub(true) { answered = it }
        assertEquals(SubResult.FAILED, answered)
        link.stop()
        shadowOf(android.os.Looper.getMainLooper()).idle()
        assertEquals(listOf<SubState?>(null), states)
        assertEquals(logBefore, DiagLog.lines.value.size)
    }
}
