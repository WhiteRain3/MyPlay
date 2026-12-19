package net.prototux.aare.sub

import android.os.Bundle
import androidx.compose.runtime.Immutable

/**
 * SB-1: the sub as AudiSub reports it through its control API (contract version 1, AudiSub's
 * docs/api/myplay-api.md). Built from the state bundle; unknown keys are ignored, missing ones read
 * as unknown. MyPlay never talks Bluetooth: AudiSub does.
 */
@Immutable
data class SubState(
    val connection: Connection,
    /** On, off, or null while unknown. */
    val subOn: Boolean?,
    /** 0..100, or null while unknown. */
    val bass: Int?,
    /** Full bass on, off, or null while unknown or not supported. */
    val bypass: Boolean?,
    /** The controller has Full bass: the Full bass button shows only then. */
    val hasBypass: Boolean,
    /** elapsedRealtime when AudiSub switches Full bass off; 0: no timer. */
    val bypassAutoOffAtElapsedMs: Long,
    /** Full bass (and a preset that turns it on) only after a long press. */
    val bypassRequiresHold: Boolean,
    /** False: no bass, no Full bass, no presets (AudiSub's "Bass knob is wired" is off). */
    val hasBassKnob: Boolean,
    val presets: List<Preset>,
    /** The preset matching the sub now, or -1. */
    val activePreset: Int,
) {
    enum class Connection(val id: String) {
        IDLE("idle"), PERMISSION_NEEDED("permissionNeeded"), BLUETOOTH_OFF("bluetoothOff"), SEARCHING("searching"),
        CONNECTING("connecting"), CONNECTED("connected"), OUT_OF_RANGE("outOfRange");

        companion object { fun byId(id: String?) = entries.firstOrNull { it.id == id } ?: IDLE }
    }

    @Immutable
    data class Preset(val name: String, val subOn: Boolean, val bass: Int, val bypass: Boolean)

    val connected: Boolean get() = connection == Connection.CONNECTED

    /** Full bass's button shows: the knob is wired and the controller has it. */
    val showsBypass: Boolean get() = hasBassKnob && hasBypass

    /** Applying preset [i] turns Full bass on, so it needs the same long press as Full bass when asked. */
    fun presetNeedsHold(i: Int): Boolean = bypassRequiresHold && presets.getOrNull(i)?.bypass == true

    /** Whole seconds until Full bass switches itself off, or null when no timer runs. */
    fun bypassSecondsLeft(nowElapsedMs: Long): Long? =
        bypassAutoOffAtElapsedMs.takeIf { it > 0 && bypass == true }?.let { ((it - nowElapsedMs).coerceAtLeast(0) + 999) / 1000 }

    companion object {
        /** The state from AudiSub's bundle (contract 1). */
        fun from(b: Bundle): SubState {
            val names = b.getStringArray("presetNames").orEmpty()
            val on = b.getBooleanArray("presetSubOn")
            val bass = b.getIntArray("presetBass")
            val bypass = b.getBooleanArray("presetBypass")
            val presets = names.mapIndexed { i, n ->
                Preset(n.orEmpty(), on?.getOrNull(i) ?: false, bass?.getOrNull(i) ?: 0, bypass?.getOrNull(i) ?: false)
            }
            fun tri(key: String): Boolean? = when (b.getInt(key, -1)) { 1 -> true; 0 -> false; else -> null }
            val knob = b.getBoolean("hasBassKnob", false)
            return SubState(
                connection = Connection.byId(b.getString("connection")),
                subOn = tri("subOn"),
                bass = b.getInt("bass", -1).takeIf { it in 0..100 },
                bypass = tri("bypass"),
                hasBypass = b.getBoolean("hasBypass", false),
                bypassAutoOffAtElapsedMs = b.getLong("bypassAutoOffAtElapsedMs", 0L),
                bypassRequiresHold = b.getBoolean("bypassRequiresHold", false),
                hasBassKnob = knob,
                presets = if (knob) presets else emptyList(),
                activePreset = b.getInt("activePreset", -1),
            )
        }
    }
}

/** SB-1: what a command answered (the contract's result codes). */
enum class SubResult(val code: Int) {
    OK(0), NOT_CONNECTED(1), NO_BASS_KNOB(2), INVALID_ARGUMENT(3), BYPASS_ON(4), NO_BYPASS(5),
    /** MyPlay's own: the call failed (AudiSub went away, or refused us). */
    FAILED(-1);

    companion object { fun of(code: Int) = entries.firstOrNull { it.code == code } ?: FAILED }
}

/** SB-1: what the car's Sub glyph and sheet can ask of the sub. Each call is answered on the main thread. */
interface SubControls {
    /** uptimeMillis of MyPlay's last command (0: none), so its answer is not taken for a change made elsewhere. */
    val lastCommandAtMs: Long
    fun setSub(on: Boolean, done: (SubResult) -> Unit = {})
    /** Bass up or down by [delta]; quick turns are joined into one call. */
    fun nudgeBass(delta: Int, done: (SubResult) -> Unit = {})
    fun setBypass(on: Boolean, done: (SubResult) -> Unit = {})
    fun applyPreset(index: Int, done: (SubResult) -> Unit = {})
    fun reconnect(done: (SubResult) -> Unit = {})
}
