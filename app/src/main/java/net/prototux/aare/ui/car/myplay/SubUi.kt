package net.prototux.aare.ui.car.myplay

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Speaker
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import net.prototux.aare.R
import net.prototux.aare.sub.SubResult
import net.prototux.aare.sub.SubState

/**
 * SB-1: the sub on the car screen, through AudiSub. A small glyph by the clock (on or off, the
 * level as a thin arc, Full bass in the warning colour with its countdown, hollow while the sub is
 * out of reach), and a compact sheet driven by the knob: turn for the bass, push for on and off,
 * the presets and Full bass on the pad. Drawn in the skin's colours; ORBIT and DECK draw it at their
 * own scale.
 */
object SubUi {
    /** The glyph's look for [s] (pure, tested). */
    enum class GlyphLook { OFF, ON, FULL_BASS, AWAY }

    fun glyphLook(s: SubState): GlyphLook = when {
        !s.connected -> GlyphLook.AWAY
        s.bypass == true -> GlyphLook.FULL_BASS
        s.subOn == true -> GlyphLook.ON
        else -> GlyphLook.OFF
    }

    /** The sheet's stops: the level arc, then each preset, then Full bass. */
    const val ARC = "sub_arc"
    const val BYPASS = "sub_bypass"
    fun presetStop(i: Int) = "sub_preset_$i"
    fun presetOf(stop: String?): Int? = stop?.removePrefix("sub_preset_")?.takeIf { stop.startsWith("sub_preset_") }?.toIntOrNull()

    /** The chips' stops in order, for the pad and the knob on the chip row. */
    fun chipStops(s: SubState): List<String> =
        s.presets.indices.map(::presetStop) + listOfNotNull(BYPASS.takeIf { s.showsBypass })

    /** A long press needed for [stop] now: Full bass going on, or a preset that turns it on, when AudiSub asks for it. */
    fun needsHold(s: SubState, stop: String): Boolean = when (stop) {
        BYPASS -> s.bypassRequiresHold && s.bypass != true
        else -> presetOf(stop)?.let(s::presetNeedsHold) ?: false
    }

    /** How long a touch must hold (the contract's long press). */
    const val HOLD_MS = 1_500L
    /** How long an armed Full bass waits for the second push (the dispatcher's two steps on keys). */
    const val ARM_MS = 3_000L
    /** The sheet closes by itself this long after the last input (SB-2: 8 s; every detent and push starts it again). */
    const val IDLE_CLOSE_MS = 8_000L

    /**
     * The knob's acceleration: detents closer than [FAST_MS] apart are a quick turn, and its steps
     * grow the longer it goes on (1, 1, 2, 2, 3, 3, 3, then 5). Main thread.
     */
    class Accel(private val now: () -> Long) {
        private var lastMs = Long.MIN_VALUE
        private var streak = 0
        fun step(): Int {
            val t = now()
            streak = if (lastMs != Long.MIN_VALUE && t - lastMs <= FAST_MS) streak + 1 else 0
            lastMs = t
            return when { streak < 2 -> 1; streak < 4 -> 2; streak < 7 -> 3; else -> 5 }
        }

        companion object { const val FAST_MS = 120L }
    }

    /** The words for a command that was not done, or null when it was. */
    fun problemWords(r: SubResult): Int? = when (r) {
        SubResult.OK -> null
        SubResult.NOT_CONNECTED -> R.string.myplay_sub_not_connected
        SubResult.NO_BASS_KNOB -> R.string.myplay_sub_no_bass_knob
        SubResult.BYPASS_ON -> R.string.myplay_sub_bypass_on_level
        SubResult.NO_BYPASS -> R.string.myplay_sub_no_bypass
        SubResult.INVALID_ARGUMENT, SubResult.FAILED -> R.string.myplay_sub_failed
    }

    fun connectionWords(c: SubState.Connection): Int = when (c) {
        SubState.Connection.CONNECTED -> R.string.myplay_sub_connected
        SubState.Connection.SEARCHING, SubState.Connection.CONNECTING -> R.string.myplay_sub_searching
        SubState.Connection.OUT_OF_RANGE -> R.string.myplay_sub_out_of_range
        SubState.Connection.BLUETOOTH_OFF -> R.string.myplay_sub_bluetooth_off
        SubState.Connection.PERMISSION_NEEDED -> R.string.myplay_sub_permission
        SubState.Connection.IDLE -> R.string.myplay_sub_not_connected
    }

    /**
     * What changed between [old] and [new] that a short note on the car screen should say (a change
     * made elsewhere: on the phone, in AudiSub, by a preset), or null for none. The sub's own
     * connection coming and going is not said.
     */
    fun changeNote(old: SubState?, new: SubState?, words: (Int, Any?) -> String): String? {
        if (old == null || new == null || !old.connected || !new.connected) return null
        return when {
            new.bypass != old.bypass && new.bypass != null -> words(if (new.bypass) R.string.myplay_sub_note_bypass_on else R.string.myplay_sub_note_bypass_off, null)
            new.subOn != old.subOn && new.subOn != null -> words(if (new.subOn) R.string.myplay_sub_note_on else R.string.myplay_sub_note_off, null)
            new.activePreset != old.activePreset && new.activePreset >= 0 -> words(R.string.myplay_sub_note_preset, new.presets.getOrNull(new.activePreset)?.name.orEmpty())
            new.bass != old.bass && new.bass != null -> words(R.string.myplay_sub_note_bass, new.bass)
            else -> null
        }
    }

    /** "0:42": the Full bass countdown. */
    fun countdown(seconds: Long): String = "%d:%02d".format(seconds / 60, seconds % 60)
}

/** SB-1: the colours the sub is drawn in (the skin's, plus its warning colour for Full bass). */
data class SubColours(val text: Color, val dim: Color, val track: Color, val accent: Color, val warning: Color, val card: Color, val onAccent: Color)

const val SUB_GLYPH_TAG = "sub_glyph"
const val SUB_SHEET_TAG = "sub_sheet"
const val SUB_ARMED_TAG = "sub_armed"
fun subChipTag(stop: String) = "sub_chip_$stop"

/**
 * SB-1: the glyph's face, [size] across: the speaker, and round it the level as a thin arc (on),
 * a track only (off), the warning colour with the countdown under it (Full bass), or a hollow dim
 * ring (out of reach: searching, out of range, Bluetooth off).
 */
@Composable
fun SubGlyphFace(sub: SubState, nowElapsedMs: Long, colours: SubColours, size: Dp, modifier: Modifier = Modifier) {
    val look = SubUi.glyphLook(sub)
    val words = stringResource(R.string.myplay_sub)
    Column(modifier.testTag(SUB_GLYPH_TAG).semantics { contentDescription = "$words ${look.name.lowercase()}" }, horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(size), contentAlignment = Alignment.Center) {
            val stroke = size.value * 0.07f
            Canvas(Modifier.fillMaxSize()) {
                val w = stroke * density
                val inset = w / 2
                val arc = Size(this.size.width - w, this.size.height - w)
                when (look) {
                    SubUi.GlyphLook.AWAY -> drawArc(colours.dim, 0f, 360f, false, Offset(inset, inset), arc, style = Stroke(w * 0.6f,
                        pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(w * 1.6f, w * 1.2f))))
                    else -> {
                        drawArc(colours.track, 135f, 270f, false, Offset(inset, inset), arc, style = Stroke(w, cap = StrokeCap.Round))
                        val level = (sub.bass ?: 0) / 100f
                        val c = if (look == SubUi.GlyphLook.FULL_BASS) colours.warning else colours.text
                        val sweep = if (look == SubUi.GlyphLook.FULL_BASS) 270f else 270f * level
                        if (look != SubUi.GlyphLook.OFF && sweep > 0f) drawArc(c, 135f, sweep, false, Offset(inset, inset), arc, style = Stroke(w, cap = StrokeCap.Round))
                    }
                }
            }
            val tint = when (look) {
                SubUi.GlyphLook.ON -> colours.text
                SubUi.GlyphLook.FULL_BASS -> colours.warning
                SubUi.GlyphLook.OFF, SubUi.GlyphLook.AWAY -> colours.dim
            }
            Icon(Icons.Rounded.Speaker, null, Modifier.size(size * 0.5f).alpha(if (look == SubUi.GlyphLook.AWAY) 0.6f else 1f), tint = tint)
        }
        if (look == SubUi.GlyphLook.FULL_BASS) sub.bypassSecondsLeft(nowElapsedMs)?.let { s ->
            Text(SubUi.countdown(s), style = TextStyle(fontSize = (size.value * 0.3f).sp, fontWeight = FontWeight.Bold, color = colours.warning), maxLines = 1)
        }
    }
}

/**
 * SB-1: what the sheet shows besides the sub: the ring's stop; [holdStop]'s ring at [holdProgress]
 * (a touch hold filling, or, [armed], the 3 s for the second push draining); a problem's words.
 */
data class SubSheetView(val ringed: String, val holdStop: String?, val holdProgress: Float, val problem: Int?, val armed: Boolean = false)

/**
 * SB-1: the compact Sub sheet: the connection, the level arc with the bass and on/off in its middle,
 * the preset chips and Full bass (with its hold ring and countdown), and a hint line. Taps: the arc
 * turns the sub on and off; a chip applies its preset (pressed and held where AudiSub asks for the
 * long press, [onHold]).
 */
@Composable
fun SubSheetFace(
    sub: SubState, view: SubSheetView, nowElapsedMs: Long, colours: SubColours,
    onTapArc: () -> Unit, onTapChip: (String) -> Unit, onHold: (String, Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(28.dp)
    Column(
        modifier.testTag(SUB_SHEET_TAG).width(620.dp).clip(shape).background(colours.card).border(2.dp, colours.track, shape).padding(28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.myplay_sub), style = TextStyle(fontSize = 34.sp, fontWeight = FontWeight.ExtraBold, color = colours.text))
            Spacer(Modifier.width(16.dp))
            Text(stringResource(SubUi.connectionWords(sub.connection)), style = TextStyle(fontSize = 22.sp, color = colours.dim), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.height(16.dp))
        val arcOn = view.ringed == SubUi.ARC
        Box(
            Modifier.size(230.dp).clip(CircleShape).let { if (arcOn) it.border(4.dp, colours.accent, CircleShape) else it }
                .testTag(subChipTag(SubUi.ARC)).pointerInput(Unit) { detectTapGestures { onTapArc() } },
            contentAlignment = Alignment.Center,
        ) {
            val on = sub.subOn == true
            Canvas(Modifier.fillMaxSize().padding(18.dp)) {
                val w = 14.dp.toPx()
                val inset = w / 2
                val arc = Size(size.width - w, size.height - w)
                drawArc(colours.track, 135f, 270f, false, Offset(inset, inset), arc, style = Stroke(w, cap = StrokeCap.Round))
                val level = (sub.bass ?: 0) / 100f
                val full = sub.bypass == true
                if (sub.hasBassKnob && (on || full)) drawArc(if (full) colours.warning else colours.accent, 135f, if (full) 270f else 270f * level, false,
                    Offset(inset, inset), arc, style = Stroke(w, cap = StrokeCap.Round))
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                if (sub.hasBassKnob) Text(sub.bass?.toString() ?: "–", style = TextStyle(fontSize = 64.sp, fontWeight = FontWeight.ExtraBold, color = if (on) colours.text else colours.dim))
                Text(stringResource(if (on) R.string.myplay_sub_on else R.string.myplay_sub_off), style = TextStyle(fontSize = 24.sp, fontWeight = FontWeight.Bold, color = if (on) colours.accent else colours.dim))
            }
        }
        val chips = SubUi.chipStops(sub)
        if (chips.isNotEmpty()) {
            Spacer(Modifier.height(18.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                chips.forEach { stop ->
                    val i = SubUi.presetOf(stop)
                    val bypass = stop == SubUi.BYPASS
                    val active = if (bypass) sub.bypass == true else i == sub.activePreset
                    val ringed = view.ringed == stop
                    val chipShape = RoundedCornerShape(22.dp)
                    val fill = when { bypass && active -> colours.warning; active -> colours.accent; else -> colours.track }
                    val text = if (active) colours.onAccent else colours.text
                    Box(
                        Modifier.height(56.dp).clip(chipShape).background(fill)
                            // The ring along the chip's foot: a touch hold filling, or the 3 s for the second push draining.
                            .drawWithContent {
                                drawContent()
                                if (view.holdStop == stop) {
                                    val h = 8.dp.toPx()
                                    drawRect(if (view.armed) colours.warning else colours.text, Offset(0f, size.height - h),
                                        Size(size.width * view.holdProgress.coerceIn(0f, 1f), h))
                                }
                            }
                            .let { if (ringed) it.border(4.dp, colours.text, chipShape) else it }
                            .testTag(subChipTag(stop))
                            .pointerInput(stop) {
                                detectTapGestures(
                                    onPress = {
                                        if (SubUi.needsHold(sub, stop)) {
                                            onHold(stop, true)
                                            val released = tryAwaitRelease()
                                            onHold(stop, false)
                                            if (!released) return@detectTapGestures
                                        }
                                    },
                                    onTap = { if (!SubUi.needsHold(sub, stop)) onTapChip(stop) },
                                )
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Row(Modifier.padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                            val label = if (bypass) stringResource(R.string.myplay_sub_bypass) else sub.presets[i!!].name
                            Text(label, style = TextStyle(fontSize = 22.sp, fontWeight = FontWeight.Bold, color = text), maxLines = 1, overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.widthIn(max = 180.dp))
                            if (bypass) sub.bypassSecondsLeft(nowElapsedMs)?.let {
                                Spacer(Modifier.width(8.dp))
                                Text(SubUi.countdown(it), style = TextStyle(fontSize = 22.sp, fontWeight = FontWeight.Bold, color = text), maxLines = 1)
                            }
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(14.dp))
        val armedPreset = view.holdStop?.let(SubUi::presetOf)?.let { sub.presets.getOrNull(it)?.name }
        if (view.problem == null && view.armed) {
            Text(if (armedPreset != null) stringResource(R.string.myplay_sub_hint_armed_preset, armedPreset) else stringResource(R.string.myplay_sub_hint_armed),
                style = TextStyle(fontSize = 22.sp, fontWeight = FontWeight.Bold, color = colours.warning), maxLines = 2,
                modifier = Modifier.testTag(SUB_ARMED_TAG))
            return@Column
        }
        val hint = view.problem ?: when {
            view.holdStop != null -> R.string.myplay_sub_hint_holding
            view.ringed == SubUi.ARC && chips.isNotEmpty() -> R.string.myplay_sub_hint_arc
            view.ringed == SubUi.ARC -> R.string.myplay_sub_hint_arc_only
            SubUi.needsHold(sub, view.ringed) -> R.string.myplay_sub_hint_hold
            else -> R.string.myplay_sub_hint_chips
        }
        Text(stringResource(hint), style = TextStyle(fontSize = 20.sp, color = if (view.problem != null) colours.warning else colours.dim), maxLines = 2)
    }
}
