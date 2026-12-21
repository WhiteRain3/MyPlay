package net.prototux.aare.host.templates

import android.content.Context
import androidx.car.app.model.CarColor
import androidx.car.app.model.CarText
import androidx.car.app.model.DateTimeWithZone
import androidx.car.app.navigation.model.Lane
import androidx.car.app.navigation.model.LaneDirection
import androidx.car.app.navigation.model.Maneuver
import androidx.car.app.navigation.model.MessageInfo
import androidx.car.app.navigation.model.NavigationTemplate
import androidx.car.app.navigation.model.RoutingInfo
import androidx.car.app.navigation.model.Step
import androidx.car.app.navigation.model.TravelEstimate
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DirectionsBoat
import androidx.compose.material.icons.rounded.ForkLeft
import androidx.compose.material.icons.rounded.ForkRight
import androidx.compose.material.icons.rounded.Merge
import androidx.compose.material.icons.rounded.Navigation
import androidx.compose.material.icons.rounded.Place
import androidx.compose.material.icons.rounded.RampLeft
import androidx.compose.material.icons.rounded.RampRight
import androidx.compose.material.icons.rounded.RoundaboutLeft
import androidx.compose.material.icons.rounded.RoundaboutRight
import androidx.compose.material.icons.rounded.Straight
import androidx.compose.material.icons.rounded.Train
import androidx.compose.material.icons.rounded.TurnLeft
import androidx.compose.material.icons.rounded.TurnRight
import androidx.compose.material.icons.rounded.TurnSharpLeft
import androidx.compose.material.icons.rounded.TurnSharpRight
import androidx.compose.material.icons.rounded.TurnSlightLeft
import androidx.compose.material.icons.rounded.TurnSlightRight
import androidx.compose.material.icons.rounded.UTurnLeft
import androidx.compose.material.icons.rounded.UTurnRight
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import net.prototux.aare.R
import net.prototux.aare.ui.theme.LocalCarDimens
import java.time.ZoneOffset
import java.util.Date
import java.util.TimeZone

/**
 * NavigationTemplate: the app's map, the turn card (maneuver, distance, cue, lanes, next step)
 * or a message card top start, the trip estimate bottom start, and the action strips.
 */
/**
 * MyPlay (O9): true where MyPlay's own screen already shows the next turn over this map (ORBIT's
 * and DECK's home): the turn card drawn from the app's routing info is then left out, so the map
 * is not covered twice. Messages (rerouting, arrived) still show.
 */
internal val LocalOwnTurnShown = androidx.compose.runtime.staticCompositionLocalOf { false }

@Composable
internal fun NavigationTemplateView(t: NavigationTemplate) {
    val compact = LocalCompactMap.current
    // in the dashboard card only the turn card stays, so the map keeps most of the card
    MapScaffold(t.actionStrip, t.mapActionStrip, t.panModeDelegate, inCompact = true, wheel = true) {
        val info = t.navigationInfo
        val estimate = t.destinationTravelEstimate.takeIf { !compact }
        val width = if (narrow) maxWidth else panelWidth()
        val top = Modifier.align(Alignment.TopStart).width(width)
        // Look C (18, 19): where MyPlay's skin draws the maps app's messages, they go to it instead of a card.
        val messageSink = net.prototux.aare.ui.car.myplay.LocalNavMessageSink.current
        if (messageSink != null) MessageToSkin(info, messageSink)
        when (info) {
            is RoutingInfo -> if (messageSink != null && routingLoading(info)) Unit
                else if (LocalOwnTurnShown.current) LanesToSkin(info)
                else if (compact) CompactRoutingCard(info, t.backgroundColor, top.obstructsMap()) else RoutingCard(info, t.backgroundColor, top.obstructsMap())
            is MessageInfo -> if (messageSink == null) MessageInfoCard(info, t.backgroundColor, top.obstructsMap())
        }
        if (estimate != null) {
            // narrow screens: leave room for the map action strip at the bottom end
            val w = if (narrow) maxWidth - MapActionStripRoom else width
            TravelEstimateCard(estimate, Modifier.align(Alignment.BottomStart).width(w).obstructsMap())
        }
    }
}

/** Colours of the turn card: the app's background colour, or our accent container. */
@Composable
private fun turnCardColors(background: CarColor?): Pair<Color, Color> {
    val scheme = MaterialTheme.colorScheme
    return if (background.isSet()) {
        val bg = carColor(background, scheme.primaryContainer)
        bg to contentColorOn(bg)
    } else {
        scheme.primaryContainer to scheme.onPrimaryContainer
    }
}

@Composable
private fun RoutingCard(info: RoutingInfo, background: CarColor?, modifier: Modifier) {
    val (bg, fg) = turnCardColors(background)
    val r = LocalCarDimens.current.cardRadius
    Column(modifier.shadow(8.dp, RoundedCornerShape(r)).clip(RoundedCornerShape(r)).background(bg)) {
        val step = info.currentStep
        if (info.isLoading || step == null) {
            Box(Modifier.fillMaxWidth().height(140.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(Modifier.size(48.dp), color = fg, strokeWidth = 5.dp)
            }
            return@Column
        }
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            ManeuverIcon(step.maneuver, 76.dp, fg)
            Spacer(Modifier.width(18.dp))
            Column(Modifier.weight(1f)) {
                info.currentDistance?.let { d ->
                    Text(
                        CarFormat.distance(d.displayDistance, d.displayUnit),
                        style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.SemiBold, fontSize = 36.sp, lineHeight = 42.sp),
                        color = fg,
                        maxLines = 1,
                    )
                }
                val cue = if (!CarText.isNullOrEmpty(step.cue)) step.cue else step.road
                CarTextView(cue, style = MaterialTheme.typography.titleLarge, color = fg, maxLines = 2)
            }
        }
        val dim = Color.Black.copy(alpha = 0.16f)
        LanesStrip(step, fg, dim)
        info.junctionImage?.let { junction ->
            Box(Modifier.fillMaxWidth().background(dim).padding(12.dp), contentAlignment = Alignment.Center) {
                CarIconView(junction, 160.dp, widthFactor = 2f, shape = MaterialTheme.shapes.small)
            }
        }
        info.nextStep?.let { next -> NextStepStrip(next, fg, dim) }
    }
}

/**
 * The dashboard card's turn card: one slim row (arrow, distance, road), no lanes, junction or
 * next step, so the small card stays mostly map. The full card is a tap away.
 */
@Composable
private fun CompactRoutingCard(info: RoutingInfo, background: CarColor?, modifier: Modifier) {
    val (bg, fg) = turnCardColors(background)
    val r = LocalCarDimens.current.cardRadius
    val step = info.currentStep
    Row(
        modifier.shadow(6.dp, RoundedCornerShape(r)).clip(RoundedCornerShape(r)).background(bg)
            .heightIn(min = 64.dp).padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (info.isLoading || step == null) {
            CircularProgressIndicator(Modifier.size(32.dp), color = fg, strokeWidth = 4.dp)
            return@Row
        }
        ManeuverIcon(step.maneuver, 44.dp, fg)
        Spacer(Modifier.width(12.dp))
        info.currentDistance?.let { d ->
            Text(
                CarFormat.distance(d.displayDistance, d.displayUnit),
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold),
                color = fg,
                maxLines = 1,
            )
            Spacer(Modifier.width(12.dp))
        }
        val cue = if (!CarText.isNullOrEmpty(step.cue)) step.cue else step.road
        CarTextView(cue, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, color = fg, maxLines = 1)
    }
}

/** Whether a routing info is still working out the way (no turn to show yet). */
private fun routingLoading(info: RoutingInfo): Boolean = info.isLoading || info.currentStep == null

/**
 * Look C (18, 19): the template's message handed to MyPlay's skin: a MessageInfo (with its image,
 * or the spinner when it has none), or the spinner while the way is worked out; nothing otherwise.
 * Taken back when the template goes.
 */
@Composable
private fun MessageToSkin(info: androidx.car.app.navigation.model.NavigationTemplate.NavigationInfo?, sink: (net.prototux.aare.ui.car.myplay.NavMessage?) -> Unit) {
    val host = LocalTemplateHost.current
    // NM-1: keyed on what the message says (not the info object, which every resend of the template
    // makes new), so a resend neither decodes the icon again nor hands the skin a new message.
    // The image's key is worked out once per image object (a bitmap's is a hash of its pixels).
    val image = (info as? MessageInfo)?.image
    val imageKey = remember(image?.let { Same(it) }, host.night) { image?.let { contentKey(it, host.night) ?: Same(it) } }
    val key: Any? = when (info) {
        is MessageInfo -> listOf("message", info.title?.toString(), info.text?.toString(), imageKey)
        is RoutingInfo -> if (routingLoading(info)) "loading" else null
        else -> null
    }
    val message = remember(key) { when (info) {
        is MessageInfo -> {
            val icon = info.image?.let { host.loadIcon(it, 168) }
            net.prototux.aare.ui.car.myplay.NavMessage(
                info.title?.toString()?.takeIf { it.isNotBlank() }, info.text?.toString()?.takeIf { it.isNotBlank() },
                icon, loading = icon == null,
            )
        }
        is RoutingInfo -> if (routingLoading(info)) net.prototux.aare.ui.car.myplay.NavMessage(null, null, null, loading = true) else null
        else -> null
    } }
    androidx.compose.runtime.DisposableEffect(message, sink) {
        sink(message)
        onDispose { sink(null) }
    }
}

/** MyPlay (lanes on ORBIT): the turn card is the skin's, so its lanes go to the skin (LocalLaneSink). */
@Composable
private fun LanesToSkin(info: RoutingInfo) {
    val sink = net.prototux.aare.ui.car.myplay.LocalLaneSink.current ?: return
    // LN-1: the app's own lanes picture is loaded here, where its template host is, and handed over ready.
    val sizePx = with(androidx.compose.ui.platform.LocalDensity.current) { 240.dp.roundToPx() }
    val image = rememberCarIconImage(info.currentStep?.lanesImage, sizePx)
    val lanes = net.prototux.aare.ui.car.myplay.LaneHints.of(info.currentStep).copy(image = image)
    androidx.compose.runtime.DisposableEffect(lanes, sink) {
        sink(lanes)
        onDispose { sink(net.prototux.aare.ui.car.myplay.LaneSet.NONE) }
    }
}

@Composable
private fun LanesStrip(step: Step, fg: Color, bg: Color) {
    val lanesImage = step.lanesImage
    val lanes = step.lanes
    if (lanesImage == null && lanes.isEmpty()) return
    Box(Modifier.fillMaxWidth().background(bg).padding(horizontal = 16.dp, vertical = 8.dp), contentAlignment = Alignment.Center) {
        if (lanesImage != null) {
            CarIconView(lanesImage, 44.dp, widthFactor = 6f, monochromeTint = fg)
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) { lanes.forEach { LaneIcon(it, fg) } }
        }
    }
}

@Composable
private fun LaneIcon(lane: Lane, fg: Color) {
    val directions = lane.directions
    val recommended = directions.firstOrNull { it.isRecommended }
    val shown = recommended ?: directions.firstOrNull()
    val tint = if (recommended != null) fg else fg.copy(alpha = 0.35f)
    // LN-1: a lane MyPlay has no arrow for is a neutral lane, never a guessed arrow.
    val vector = laneVector(shown?.shape ?: LaneDirection.SHAPE_UNKNOWN)
    if (vector != null) Icon(vector, contentDescription = null, tint = tint, modifier = Modifier.size(40.dp))
    else NeutralLane(40.dp, tint)
}

@Composable
private fun NextStepStrip(next: Step, fg: Color, bg: Color) {
    Row(
        Modifier.fillMaxWidth().background(bg).heightIn(min = 56.dp).padding(horizontal = 20.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(stringResource(R.string.nav_next_step_then), style = MaterialTheme.typography.labelLarge, color = fg.copy(alpha = 0.8f))
        Spacer(Modifier.width(12.dp))
        ManeuverIcon(next.maneuver, 32.dp, fg)
        Spacer(Modifier.width(12.dp))
        CarTextView(if (!CarText.isNullOrEmpty(next.cue)) next.cue else next.road, Modifier.weight(1f), style = MaterialTheme.typography.labelLarge, color = fg)
    }
}

/** The app's maneuver icon, or a Material arrow for the maneuver type (with roundabout exit). */
@Composable
private fun ManeuverIcon(maneuver: Maneuver?, size: Dp, fg: Color) {
    val icon = maneuver?.icon
    if (icon != null) {
        CarIconView(icon, size, monochromeTint = fg)
        return
    }
    Box(Modifier.size(size)) {
        Icon(maneuverVector(maneuver?.type ?: Maneuver.TYPE_UNKNOWN), null, tint = fg, modifier = Modifier.size(size))
        val exit = maneuver?.roundaboutExitNumber ?: 0
        if (exit > 0 && size >= 48.dp) {
            Box(
                Modifier.align(Alignment.BottomEnd).size(size * 0.38f).clip(CircleShape).background(fg),
                contentAlignment = Alignment.Center,
            ) {
                Text(exit.toString(), fontSize = 16.sp, fontWeight = FontWeight.Bold, color = contentColorOn(fg))
            }
        }
    }
}

internal fun maneuverVector(type: Int): ImageVector = when (type) {
    Maneuver.TYPE_STRAIGHT, Maneuver.TYPE_NAME_CHANGE -> Icons.Rounded.Straight
    Maneuver.TYPE_KEEP_LEFT, Maneuver.TYPE_TURN_SLIGHT_LEFT -> Icons.Rounded.TurnSlightLeft
    Maneuver.TYPE_KEEP_RIGHT, Maneuver.TYPE_TURN_SLIGHT_RIGHT -> Icons.Rounded.TurnSlightRight
    Maneuver.TYPE_TURN_NORMAL_LEFT -> Icons.Rounded.TurnLeft
    Maneuver.TYPE_TURN_NORMAL_RIGHT -> Icons.Rounded.TurnRight
    Maneuver.TYPE_TURN_SHARP_LEFT -> Icons.Rounded.TurnSharpLeft
    Maneuver.TYPE_TURN_SHARP_RIGHT -> Icons.Rounded.TurnSharpRight
    Maneuver.TYPE_U_TURN_LEFT, Maneuver.TYPE_ON_RAMP_U_TURN_LEFT -> Icons.Rounded.UTurnLeft
    Maneuver.TYPE_U_TURN_RIGHT, Maneuver.TYPE_ON_RAMP_U_TURN_RIGHT -> Icons.Rounded.UTurnRight
    Maneuver.TYPE_ON_RAMP_SLIGHT_LEFT, Maneuver.TYPE_ON_RAMP_NORMAL_LEFT, Maneuver.TYPE_ON_RAMP_SHARP_LEFT,
    Maneuver.TYPE_OFF_RAMP_SLIGHT_LEFT, Maneuver.TYPE_OFF_RAMP_NORMAL_LEFT,
    -> Icons.Rounded.RampLeft
    Maneuver.TYPE_ON_RAMP_SLIGHT_RIGHT, Maneuver.TYPE_ON_RAMP_NORMAL_RIGHT, Maneuver.TYPE_ON_RAMP_SHARP_RIGHT,
    Maneuver.TYPE_OFF_RAMP_SLIGHT_RIGHT, Maneuver.TYPE_OFF_RAMP_NORMAL_RIGHT,
    -> Icons.Rounded.RampRight
    Maneuver.TYPE_FORK_LEFT -> Icons.Rounded.ForkLeft
    Maneuver.TYPE_FORK_RIGHT -> Icons.Rounded.ForkRight
    Maneuver.TYPE_MERGE_LEFT, Maneuver.TYPE_MERGE_RIGHT, Maneuver.TYPE_MERGE_SIDE_UNSPECIFIED -> Icons.Rounded.Merge
    // clockwise roundabouts are driven on the left (UK, Japan...)
    Maneuver.TYPE_ROUNDABOUT_ENTER_AND_EXIT_CW, Maneuver.TYPE_ROUNDABOUT_ENTER_AND_EXIT_CW_WITH_ANGLE,
    Maneuver.TYPE_ROUNDABOUT_ENTER_CW, Maneuver.TYPE_ROUNDABOUT_EXIT_CW,
    -> Icons.Rounded.RoundaboutLeft
    Maneuver.TYPE_ROUNDABOUT_ENTER_AND_EXIT_CCW, Maneuver.TYPE_ROUNDABOUT_ENTER_AND_EXIT_CCW_WITH_ANGLE,
    Maneuver.TYPE_ROUNDABOUT_ENTER_CCW, Maneuver.TYPE_ROUNDABOUT_EXIT_CCW,
    -> Icons.Rounded.RoundaboutRight
    Maneuver.TYPE_FERRY_BOAT, Maneuver.TYPE_FERRY_BOAT_LEFT, Maneuver.TYPE_FERRY_BOAT_RIGHT -> Icons.Rounded.DirectionsBoat
    Maneuver.TYPE_FERRY_TRAIN, Maneuver.TYPE_FERRY_TRAIN_LEFT, Maneuver.TYPE_FERRY_TRAIN_RIGHT -> Icons.Rounded.Train
    Maneuver.TYPE_DESTINATION, Maneuver.TYPE_DESTINATION_STRAIGHT, Maneuver.TYPE_DESTINATION_LEFT,
    Maneuver.TYPE_DESTINATION_RIGHT,
    -> Icons.Rounded.Place
    else -> Icons.Rounded.Navigation // DEPART, UNKNOWN
}

/** A lane's arrow for its LaneDirection shape; null for one MyPlay has no arrow for (unknown, or a new one). */
internal fun laneVector(shape: Int): ImageVector? = when (shape) {
    LaneDirection.SHAPE_STRAIGHT -> Icons.Rounded.Straight
    LaneDirection.SHAPE_SLIGHT_LEFT -> Icons.Rounded.TurnSlightLeft
    LaneDirection.SHAPE_SLIGHT_RIGHT -> Icons.Rounded.TurnSlightRight
    LaneDirection.SHAPE_NORMAL_LEFT -> Icons.Rounded.TurnLeft
    LaneDirection.SHAPE_NORMAL_RIGHT -> Icons.Rounded.TurnRight
    LaneDirection.SHAPE_SHARP_LEFT -> Icons.Rounded.TurnSharpLeft
    LaneDirection.SHAPE_SHARP_RIGHT -> Icons.Rounded.TurnSharpRight
    LaneDirection.SHAPE_U_TURN_LEFT -> Icons.Rounded.UTurnLeft
    LaneDirection.SHAPE_U_TURN_RIGHT -> Icons.Rounded.UTurnRight
    else -> null
}

/** LN-1: a lane with no arrow MyPlay can draw: a plain upright bar, [size] high, in [tint]. */
@Composable
internal fun NeutralLane(size: androidx.compose.ui.unit.Dp, tint: Color, modifier: Modifier = Modifier) {
    Box(modifier.size(size), contentAlignment = Alignment.Center) {
        Box(Modifier.size(width = size * 0.14f, height = size * 0.62f).clip(RoundedCornerShape(size * 0.07f)).background(tint)
            .testTag(NEUTRAL_LANE_TAG))
    }
}

internal const val NEUTRAL_LANE_TAG = "neutral_lane"

@Composable
private fun MessageInfoCard(info: MessageInfo, background: CarColor?, modifier: Modifier) {
    val (bg, fg) = turnCardColors(background)
    val r = LocalCarDimens.current.cardRadius
    Row(
        modifier.shadow(8.dp, RoundedCornerShape(r)).clip(RoundedCornerShape(r)).background(bg).padding(20.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        info.image?.let {
            CarIconView(it, 64.dp, monochromeTint = fg)
            Spacer(Modifier.width(18.dp))
        }
        Column(Modifier.weight(1f)) {
            CarTextView(info.title, style = MaterialTheme.typography.titleLarge, color = fg, maxLines = 2)
            CarTextView(info.text, style = MaterialTheme.typography.bodyMedium, color = fg.copy(alpha = 0.85f), maxLines = 3)
        }
    }
}

/** ET-2: the maps app's trip card at the bottom (arrival, time left and distance). */
const val TRAVEL_ESTIMATE_TAG = "nav_travel_estimate"
const val TRAVEL_ARRIVAL_TAG = "nav_travel_arrival"
const val TRAVEL_LEFT_TAG = "nav_travel_left"

/** Arrival time, remaining time and distance, trip text: one calm line of glanceable facts. */
@Composable
private fun TravelEstimateCard(estimate: TravelEstimate, modifier: Modifier) {
    val scheme = MaterialTheme.colorScheme
    val context = LocalContext.current
    val r = LocalCarDimens.current.cardRadius
    // ET-1: the time left and the arrival as the setting says; the app's own arrival, else now plus
    // the time left (the card is drawn again on each update); none when the time left is unknown.
    val show = net.prototux.aare.ui.car.myplay.LocalTripTimeShow.current
    val leftSeconds = estimate.remainingTimeSeconds.takeIf { it >= 0 }
    val arrival = remember(estimate.arrivalTimeAtDestination, leftSeconds, show) {
        if (!show.showsArrival || leftSeconds == null) null
        else estimate.arrivalTimeAtDestination?.let { arrivalText(it, context) }
            ?: net.prototux.aare.ui.car.myplay.TripTime.arrivalMs(null, leftSeconds, System.currentTimeMillis())
                ?.let { android.text.format.DateFormat.getTimeFormat(context).format(Date(it)) }
    }
    val remaining = leftSeconds?.takeIf { show.showsLeft }?.let { CarFormat.duration(it) }
    val distance = estimate.remainingDistance?.let { CarFormat.distance(it.displayDistance, it.displayUnit) }
    Row(
        modifier.shadow(8.dp, RoundedCornerShape(r)).clip(RoundedCornerShape(r)).background(scheme.surfaceContainer)
            .heightIn(min = LocalCarDimens.current.touchTarget).testTag(TRAVEL_ESTIMATE_TAG).padding(horizontal = 22.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // ET-2 (the owner, with Waze: the time "just goes out of frame"): each line measured into the
        // card's room: the arrival, then "1 h 47 min · 1234 km" (compact units, then smaller down to
        // 18 sp, then the time left alone). The time left keeps the app's colour.
        androidx.compose.foundation.layout.BoxWithConstraints(Modifier.weight(1f)) {
            val room = maxWidth
            Column {
                if (arrival != null) {
                    net.prototux.aare.ui.car.myplay.FittedTripTime(null, arrival, MaterialTheme.typography.headlineSmall.copy(color = scheme.onSurface),
                        room, twoLines = false, 18.sp, TRAVEL_ARRIVAL_TAG, horizontalAlignment = Alignment.Start)
                }
                if (remaining != null || distance != null) {
                    net.prototux.aare.ui.car.myplay.FittedTripTime(remaining, distance,
                        MaterialTheme.typography.titleMedium.copy(color = carColor(estimate.remainingTimeColor, scheme.primary)),
                        room, twoLines = false, 18.sp, TRAVEL_LEFT_TAG, horizontalAlignment = Alignment.Start,
                        otherColor = carColor(estimate.remainingDistanceColor, scheme.onSurfaceVariant))
                }
            }
        }
        val tripText = estimate.tripText
        val tripIcon = estimate.tripIcon
        if (tripIcon != null || tripText != null) {
            Spacer(Modifier.width(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                tripIcon?.let { CarIconView(it, 32.dp, monochromeTint = scheme.onSurfaceVariant) }
                if (tripIcon != null && tripText != null) Spacer(Modifier.width(8.dp))
                CarTextView(tripText, style = MaterialTheme.typography.labelLarge, color = scheme.onSurfaceVariant, maxLines = 2)
            }
        }
    }
}

/** "14:32", or "14:32 CET" when the destination is in another time zone than the phone. */
private fun arrivalText(dt: DateTimeWithZone, context: Context): String {
    val millis = dt.timeSinceEpochMillis
    val zone = TimeZone.getTimeZone(ZoneOffset.ofTotalSeconds(dt.zoneOffsetSeconds))
    val format = android.text.format.DateFormat.getTimeFormat(context).apply { timeZone = zone }
    val text = format.format(Date(millis))
    val local = TimeZone.getDefault().getOffset(millis) == dt.zoneOffsetSeconds * 1000
    return if (local) text else "$text ${dt.zoneShortName}"
}
