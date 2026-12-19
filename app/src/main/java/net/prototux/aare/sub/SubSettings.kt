package net.prototux.aare.sub

import androidx.core.content.edit
import net.prototux.aare.Settings

/** SB-1: the sub's glyph by the clock on the car screen (on by default; the sheet stays on the dial and the Buttons). Backed up. */
const val KEY_SUB_INDICATOR = "myplay_sub_indicator"
var Settings.myplaySubIndicator: Boolean
    get() = prefs.getBoolean(KEY_SUB_INDICATOR, true)
    set(v) = prefs.edit { putBoolean(KEY_SUB_INDICATOR, v) }
