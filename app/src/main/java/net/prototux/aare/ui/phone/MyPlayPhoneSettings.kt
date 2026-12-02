package net.prototux.aare.ui.phone

import androidx.core.content.edit
import net.prototux.aare.Settings

/*
 * MyPlay's phone-app settings, as extension properties so Settings.kt is not edited (keys start
 * with "myplay_"; see MyPlayBackupKeys for which ones travel in a settings backup).
 */

/** When the settings were last saved to a file (ms since 1970), or null if never. Not in backups: it belongs to this phone. */
var Settings.myplayBackupLastSaved: Long?
    get() = if (prefs.contains(KEY_BACKUP_LAST_SAVED)) prefs.getLong(KEY_BACKUP_LAST_SAVED, 0) else null
    set(v) = prefs.edit { if (v == null) remove(KEY_BACKUP_LAST_SAVED) else putLong(KEY_BACKUP_LAST_SAVED, v) }

internal const val KEY_BACKUP_LAST_SAVED = "myplay_backup_last_saved"

/** The version whose "What's new" was last shown, or null. Not in backups: it belongs to this install. */
var Settings.myplayWhatsNewSeen: String?
    get() = prefs.getString(KEY_WHATS_NEW_SEEN, null)
    set(v) = prefs.edit { if (v == null) remove(KEY_WHATS_NEW_SEEN) else putString(KEY_WHATS_NEW_SEEN, v) }

internal const val KEY_WHATS_NEW_SEEN = "myplay_whats_new_seen"

/** How the wallpaper photo was placed, darkened and blurred (plan F5). Not in backups: the photo itself is not either. */
var Settings.myplayWallpaperEdit: WallpaperEdit
    get() = WallpaperEdit.decode(prefs.getString(KEY_WALLPAPER_EDIT, null))
    set(v) = prefs.edit { putString(KEY_WALLPAPER_EDIT, v.clamped().encode()) }

internal const val KEY_WALLPAPER_EDIT = "myplay_wallpaper_edit"

/**
 * #1: whether the car sends holds, as the Car check last saw it (null: not checked). Not in
 * backups: it belongs to this car and the check that saw it.
 */
var Settings.myplayCarSendsHolds: Boolean?
    get() = if (prefs.contains(KEY_CAR_SENDS_HOLDS)) prefs.getBoolean(KEY_CAR_SENDS_HOLDS, true) else null
    set(v) = prefs.edit { if (v == null) remove(KEY_CAR_SENDS_HOLDS) else putBoolean(KEY_CAR_SENDS_HOLDS, v) }

internal const val KEY_CAR_SENDS_HOLDS = "myplay_car_sends_holds"

// myplay_new_phone_app (the hidden switch to the rebuilt app, plan §16) is no longer read since chunk 14:
// the rebuilt app is the only one. The key is left in place on phones that set it.

/**
 * The owner was asked once whether to check for updates by itself (plan §5): asked in the first
 * What's new of the new app, or in Setup. The answer goes to check_updates; this only remembers that
 * the question was asked. Not in backups: it belongs to this install.
 */
var Settings.myplayUpdateAsked: Boolean
    get() = prefs.getBoolean(KEY_UPDATE_ASKED, false)
    set(v) = prefs.edit { putBoolean(KEY_UPDATE_ASKED, v) }

internal const val KEY_UPDATE_ASKED = "myplay_update_asked"

/**
 * First-run Setup was finished or left (plan §10). Setup shows only on a fresh install and only until
 * this is set. Not in backups: it belongs to this install.
 */
var Settings.myplaySetupDone: Boolean
    get() = prefs.getBoolean(KEY_SETUP_DONE, false)
    set(v) = prefs.edit { putBoolean(KEY_SETUP_DONE, v) }

internal const val KEY_SETUP_DONE = "myplay_setup_done"

/**
 * KF-1: the one-time note that MyPlay's accessibility now also reads a phone app on the car screen was
 * seen or dismissed. Android may not show the new description to an owner who had the service on before
 * updating. Not in backups: it belongs to this install (on a new phone the service is turned on again,
 * with the description in view).
 */
var Settings.myplayA11yReadsSeen: Boolean
    get() = prefs.getBoolean(KEY_A11Y_READS_SEEN, false)
    set(v) = prefs.edit { putBoolean(KEY_A11Y_READS_SEEN, v) }

internal const val KEY_A11Y_READS_SEEN = "myplay_a11y_reads_seen"

/** KF-1: the note shows only while MyPlay's accessibility service is on, until seen once. */
fun a11yReadsNoteDue(serviceOn: Boolean, seen: Boolean): Boolean = serviceOn && !seen
