package net.prototux.aare.ui.car.myplay

import androidx.car.app.navigation.model.Lane
import androidx.car.app.navigation.model.LaneDirection
import androidx.car.app.navigation.model.Step
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.ImageBitmap

/**
 * MyPlay (the owner's request, 2026-11-23): the lanes for the next turn on ORBIT, when the maps app
 * sends them (androidx.car.app Step.lanes, in its Trip or its navigation template's turn card).
 * Nothing is shown, and nothing changes, when it sends none. [shape] is the LaneDirection shape the
 * lane is drawn with (the recommended direction if it has one, else its first), [recommended]
 * whether the app recommends it.
 */
data class LaneHint(val shape: Int, val recommended: Boolean)

/**
 * LN-1: one source's lanes for the next turn: the app's own picture of them ([image],
 * Step.lanesImage, loaded by the turn card where the app's template host is) when it sends one,
 * which is drawn as it is, and its lanes as [hints].
 */
data class LaneSet(val hints: List<LaneHint> = emptyList(), val image: ImageBitmap? = null) {
    val isEmpty: Boolean get() = hints.isEmpty() && image == null

    companion object { val NONE = LaneSet() }
}

object LaneHints {
    /** More lanes than this are not drawn (a sign of something odd; the arrows would be too small). */
    const val MAX = 8

    fun from(lanes: List<Lane>?): List<LaneHint> {
        if (lanes.isNullOrEmpty() || lanes.size > MAX) return emptyList()
        return lanes.map { lane ->
            val dirs = lane.directions
            val rec = dirs.firstOrNull { it.isRecommended }
            LaneHint((rec ?: dirs.firstOrNull())?.shape ?: LaneDirection.SHAPE_UNKNOWN, rec != null)
        }.takeIf { hints -> hints.any { it.recommended } }.orEmpty()
    }

    /**
     * LN-1: a step's lanes as hints. Its picture needs the app's template host to load, so only the
     * turn card adds it (NavigationUi's LanesToSkin); a trip's picture is not drawn, its arrows are.
     */
    fun of(step: Step?): LaneSet = if (step == null) LaneSet.NONE else LaneSet(from(step.lanes))

    /**
     * LN-1: the lanes to show. The turn card's first: it is what the maps app draws for the
     * driver itself. The trip's (sent for the car's own displays) only when the card has none.
     */
    fun pick(trip: LaneSet, template: LaneSet): LaneSet = if (!template.isEmpty) template else trip

    /** LN-1: the shapes MyPlay draws an arrow for; anything else is a neutral lane, never a guessed arrow. */
    fun known(shape: Int): Boolean = shape in LaneDirection.SHAPE_STRAIGHT..LaneDirection.SHAPE_U_TURN_RIGHT

    /**
     * LN-1, for the log: a step's lanes as the app sent them, raw: each lane's direction shapes
     * (LaneDirection's numbers), "*" on a recommended one, and whether a picture came too; null
     * with neither. Nothing else of the step (no road, no place).
     */
    fun describe(step: Step?): String? {
        if (step == null) return null
        val lanes = step.lanes
        val image = step.lanesImage != null
        if (lanes.isEmpty() && !image) return null
        val each = lanes.joinToString(" ") { l -> "[" + l.directions.joinToString(",") { d -> "${d.shape}" + if (d.isRecommended) "*" else "" } + "]" }
        return "${lanes.size} lanes $each".trimEnd() + if (image) ", picture" else ", no picture"
    }
}

/**
 * Where the hosted maps app's turn card hands its lanes while the skin draws the turn itself
 * (provided by the engine round the home map, as [LocalMapAlertSink]); unset, nothing is handed.
 */
val LocalLaneSink = staticCompositionLocalOf<((LaneSet) -> Unit)?> { null }
