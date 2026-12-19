package net.prototux.aare.ui.phone.next

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import net.prototux.aare.Settings
import net.prototux.aare.SettingsBackup
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** SV-1: the settings file round-trips, carries nothing personal, previews what changes, and refuses a newer format plainly. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h2400dp-xxhdpi")
class NextBackupPreviewTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val settings get() = Settings(ApplicationProvider.getApplicationContext())

    /** A value of the right type for every setting a file may carry (the wallpaper not "custom": its photo isn't in the file). */
    private fun sample(): Map<String, Any> = SettingsBackup.ALLOWED.mapValues { (key, type) ->
        when (type) {
            SettingsBackup.Type.STRING -> "v-$key"
            SettingsBackup.Type.BOOLEAN -> true
            SettingsBackup.Type.INT -> 7
            SettingsBackup.Type.LONG -> 9_000_000_000L
            SettingsBackup.Type.FLOAT -> 1.5f
            SettingsBackup.Type.STRING_SET -> setOf("a.b", "c.d")
        }
    }

    @Test fun everySettingRoundTripsThroughTheFileText() {
        val s = settings
        s.prefs.edit().clear().commit()
        s.restore(sample())
        val text = SettingsBackup.export(s.all).toString(2)

        s.prefs.edit().clear().commit()
        val read = readBackup(text, s.all) as BackupRead.Ready
        assertEquals(emptyList<String>(), read.imported.skipped)
        s.restore(read.imported.values)
        assertEquals(sample(), s.all.filterKeys { it in SettingsBackup.ALLOWED })
        // Loaded back onto the phone it came from, nothing changes.
        assertEquals(0, (readBackup(text, s.all) as BackupRead.Ready).preview.total)
    }

    @Test fun nothingPersonalOrSecretIsEverInTheFile() {
        val personal = mapOf(
            "myplay_places" to "Home|1 Example Street|51.5,-0.1",
            "myplay_home_address" to "1 Example Street",
            "myplay_parked_spot" to "51.5,-0.1",
            "myplay_parked_here" to "51.5,-0.1",
            "phone_bt_address" to "AA:BB:CC:DD:EE:FF",
            "cert_expiry_dismissed" to "2026-12-01",
            "myplay_backup_last_saved" to 1L,
            "myplay_debug_nav_text" to "Turn left onto Example Street",
            "hu_server" to true,
        )
        val s = settings
        s.prefs.edit().clear().commit()
        s.restore(sample() + personal)
        val text = SettingsBackup.export(s.all).toString()
        personal.keys.forEach { assertFalse("$it is in the file", text.contains("\"$it\"")) }
        assertFalse(text.contains("Example Street"))
        assertFalse(text.contains("AA:BB:CC"))
        // And by name: nothing that looks like a place, an address, a secret or a history may be allowed.
        val risky = Regex("place|address|parked|token|password|secret|cert|history|_pin|bt_")
        assertEquals(emptyList<String>(), SettingsBackup.ALLOWED.keys.filter { risky.containsMatchIn(it) })
    }

    @Test fun thePreviewCountsChangesByPartAndTheEntriesLeftOut() {
        val file = JSONObject().put("aareSettings", 1).put("settings", JSONObject()
            .put("myplay_dial", JSONObject().put("t", "s").put("v", "up=audiobooks"))
            .put("myplay_lyrics", JSONObject().put("t", "b").put("v", false))
            .put("myplay_lyrics_home", JSONObject().put("t", "b").put("v", true))
            .put("wireless", JSONObject().put("t", "b").put("v", true)) // the same as now: not a change
            .put("myplay_places", JSONObject().put("t", "s").put("v", "Home")) // not allowed: left out
            .put("some_future_setting", JSONObject().put("t", "b").put("v", true))) // unknown: left out
        val read = readBackup(file.toString(), mapOf("wireless" to true)) as BackupRead.Ready
        assertEquals(mapOf(BackupArea.DIAL to 1, BackupArea.LYRICS to 2), read.preview.changes)
        assertEquals(3, read.preview.total)
        assertEquals(2, read.preview.leftOut)
        assertEquals(4, read.preview.loadable)
        assertFalse("myplay_places" in read.imported.values)
    }

    @Test fun aNewerFileIsToldApartFromABrokenOne() {
        val newer = JSONObject().put("aareSettings", SettingsBackup.FORMAT_VERSION + 1).put("settings", JSONObject())
        assertEquals(BackupRead.Newer(SettingsBackup.FORMAT_VERSION + 1), readBackup(newer.toString(), emptyMap()))
        assertEquals(BackupRead.Broken, readBackup("not json", emptyMap()))
        assertEquals(BackupRead.Broken, readBackup("{\"something\":1}", emptyMap()))
    }

    @Test fun everyAllowedSettingHasAPartOrOther() {
        // Not a rule that each must have a named part, only that none crashes; the count shows what falls to Other.
        val other = SettingsBackup.ALLOWED.keys.filter { backupAreaOf(it) == BackupArea.OTHER }
        assertTrue("too many in Other options: $other", other.size <= 3)
    }

    @Test fun theSheetShowsThePartsAndLoads() {
        var loads = 0
        rule.setContent { NextBackupPreviewSheet(BackupPreview(mapOf(BackupArea.DIAL to 1, BackupArea.LYRICS to 2), 1), { loads++ }, {}) }
        rule.onNodeWithText("Load these settings?").assertExists()
        rule.onNodeWithText("Settings that change: 3. This can't be undone.").assertExists()
        rule.onNodeWithText("Dial").assertExists()
        rule.onNodeWithText("Lyrics").assertExists()
        rule.onNodeWithText("1 left out as unknown or blocked").assertExists()
        rule.onNode(hasText("Load") and hasClickAction()).performClick()
        assertEquals(1, loads)
    }

    @Test fun nothingToChangeCannotBeLoaded() {
        rule.setContent { NextBackupPreviewSheet(BackupPreview(emptyMap(), 0), {}, {}) }
        rule.onNodeWithText("Nothing changes: they match this phone").assertExists()
        rule.onNode(hasText("Load") and hasClickAction()).assertIsNotEnabled()
    }

    @Test fun aFileWithNothingUsableSaysSoNotThatItMatches() {
        rule.setContent { NextBackupPreviewSheet(BackupPreview(emptyMap(), 4), {}, {}) }
        rule.onNodeWithText("Nothing in it that this MyPlay can load").assertExists()
        rule.onNodeWithText("Nothing changes: they match this phone").assertDoesNotExist()
        rule.onNodeWithText("4 left out as unknown or blocked").assertExists()
    }

    @Test fun loadableButMatchingSaysItMatchesEvenWithSomeLeftOut() {
        // SV-1 review nit: some entries loadable (all the same as now) and some left out is "they match".
        rule.setContent { NextBackupPreviewSheet(BackupPreview(emptyMap(), 2, loadable = 5), {}, {}) }
        rule.onNodeWithText("Nothing changes: they match this phone").assertExists()
        rule.onNodeWithText("2 left out as unknown or blocked").assertExists()
    }

    @Test fun aNewerFileSaysSo() {
        rule.setContent { NextBackupNewerSheet {} }
        rule.onNodeWithText("From a newer MyPlay").assertExists()
        rule.onNodeWithText("Nothing was changed", substring = true).assertExists()
    }
}
