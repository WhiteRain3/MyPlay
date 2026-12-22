package net.prototux.aare.ui.car.myplay

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.car.app.OnDoneCallback
import androidx.car.app.model.CarIcon
import androidx.car.app.model.DateTimeWithZone
import androidx.car.app.model.Distance
import androidx.car.app.navigation.model.Destination
import androidx.car.app.navigation.model.Maneuver
import androidx.car.app.navigation.model.NavigationTemplate
import androidx.car.app.navigation.model.RoutingInfo
import androidx.car.app.navigation.model.Step
import androidx.car.app.navigation.model.TravelEstimate
import androidx.car.app.navigation.model.Trip
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import net.prototux.aare.host.templates.LocalTemplateHost
import net.prototux.aare.host.templates.NavigationTemplateView
import net.prototux.aare.host.templates.TRAVEL_ESTIMATE_TAG
import net.prototux.aare.host.templates.TemplateHost
import net.prototux.aare.ui.car.CarLayout
import net.prototux.aare.ui.car.CarScreen
import net.prototux.aare.ui.car.CarShell
import net.prototux.aare.ui.car.PadWalkStates
import net.prototux.aare.ui.car.myplay.orbit.OrbitSkin
import net.prototux.aare.ui.theme.CarTheme
import net.prototux.aare.ui.theme.CarThemes
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.util.Calendar
import java.util.TimeZone

/**
 * ET-2 (the owner, with Waze: the route's time "just goes out of frame"): every place a route's time
 * is drawn during guidance, with long but real values, at the normal and the largest text size:
 * nothing is clipped, cut with "…" or outside its disc or card. Pictures for the review.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w1280dp-h720dp-land-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TripTimeScreensTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    enum class Face { ORBIT_SPEED, ORBIT_PLAIN, DECK, MAPS_CARD }

    /** A route: the time left (s), the arrival's hour and minute, the phone's 12 or 24 hour style. */
    data class Route(val name: String, val leftS: Long, val hour: Int, val minute: Int, val h24: Boolean)

    private val long12 = Route("1h47-1142pm", 107 * 60L, 23, 42, h24 = false)
    private val day24 = Route("23h59-2359", (23 * 60 + 59) * 60L, 23, 59, h24 = true)
    private val twoDays = Route("2d-1142pm", 2 * 24 * 3600L, 23, 42, h24 = false)

    private fun arrivalMs(r: Route) = Calendar.getInstance().apply {
        set(Calendar.HOUR_OF_DAY, r.hour); set(Calendar.MINUTE, r.minute); set(Calendar.SECOND, 0)
        if (timeInMillis < System.currentTimeMillis()) add(Calendar.DAY_OF_MONTH, 1)
    }.timeInMillis

    private fun estimate(meters: Double, seconds: Long, arrivalMs: Long) = TravelEstimate.Builder(
        Distance.create(meters, Distance.UNIT_METERS), DateTimeWithZone.create(arrivalMs, TimeZone.getDefault()),
    ).setRemainingTimeSeconds(seconds).build()

    private fun trip(r: Route) = Trip.Builder()
        .addStep(Step.Builder("Turn").setRoad("Hauptstraße").setManeuver(Maneuver.Builder(Maneuver.TYPE_TURN_NORMAL_RIGHT).build()).build(),
            estimate(350.0, 40, System.currentTimeMillis() + 40_000))
        .addDestination(Destination.Builder().setName("Home").build(), estimate(1_234_000.0, r.leftS, arrivalMs(r)))
        .build()

    private val host = object : TemplateHost {
        override val driving = true
        override var night = true
        override val appLabel = "Waze"
        override fun contentLimit(type: Int) = 6
        override val done = object : OnDoneCallback {}
        override fun back() = Unit
        override fun loadIcon(icon: CarIcon, sizePx: Int): ImageBitmap? = null
        override fun showParkedOnlyMessage() = Unit
        @androidx.compose.runtime.Composable override fun MapSurface(modifier: Modifier) = Unit
        override fun setVisibleArea(left: Int, top: Int, right: Int, bottom: Int) = Unit
        override fun setStableArea(left: Int, top: Int, right: Int, bottom: Int) = Unit
        override fun mapScroll(dx: Float, dy: Float) = Unit
        override fun mapFling(vx: Float, vy: Float) = Unit
        override fun mapScale(focusX: Float, focusY: Float, factor: Float) = Unit
        override fun mapClick(x: Float, y: Float) = Unit
    }

    /** One case on screen: the face, the route, night or day, the text size. */
    data class Case(val face: Face, val r: Route, val night: Boolean, val textScale: Float)

    private var case by androidx.compose.runtime.mutableStateOf<Case?>(null)
    private var content = false

    private fun show(face: Face, r: Route, night: Boolean, textScale: Float) {
        android.provider.Settings.System.putString(androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>().contentResolver,
            android.provider.Settings.System.TIME_12_24, if (r.h24) "24" else "12")
        rule.runOnIdle { case = Case(face, r, night, textScale) }
        if (!content) {
            content = true
            rule.setContent { case?.let { c -> androidx.compose.runtime.key(c) { Screen(c) } } }
        }
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(1_000)
    }

    @androidx.compose.runtime.Composable
    private fun Screen(c: Case) {
        val night = c.night
        val d = LocalDensity.current
        CompositionLocalProvider(LocalDensity provides Density(d.density, d.fontScale * c.textScale)) {
            if (c.face == Face.MAPS_CARD) {
                val template = remember {
                    NavigationTemplate.Builder()
                        .setNavigationInfo(RoutingInfo.Builder().setCurrentStep(
                            Step.Builder("Hauptstraße").setManeuver(Maneuver.Builder(Maneuver.TYPE_TURN_NORMAL_RIGHT).build()).build(),
                            Distance.create(300.0, Distance.UNIT_METERS)).build())
                        .setDestinationTravelEstimate(estimate(1_234_000.0, c.r.leftS, arrivalMs(c.r)))
                        .setActionStrip(androidx.car.app.model.ActionStrip.Builder().addAction(androidx.car.app.model.Action.APP_ICON).build())
                        .build()
                }
                CarTheme(night = night, theme = CarThemes.byId("aare")) {
                    CompositionLocalProvider(LocalTemplateHost provides host, LocalTripTimeShow provides TripTimeShow.BOTH) {
                        Box(Modifier.fillMaxSize().background(if (night) Color(0xFF0B1318) else Color(0xFFDCE3E8))) { NavigationTemplateView(template) }
                    }
                }
            } else {
                val state = remember {
                    PadWalkStates.state(CarLayout.MAP_BEHIND, CarScreen.Dashboard).apply {
                        enginePreview = true; this.night = night; tripTime = TripTimeShow.BOTH; trip = trip(c.r)
                        if (c.face == Face.DECK) engineLanguage = "deck"
                        if (c.face == Face.ORBIT_PLAIN) speedSource = net.prototux.aare.car.SpeedSourceMode.OFF
                    }
                }
                CarTheme(night = state.night, theme = state.theme) {
                    val context = androidx.compose.ui.platform.LocalContext.current
                    CompositionLocalProvider(LocalEngineSources provides remember(state) { EngineSources.of(state, PadWalkStates.NoActions, context) }) {
                        CarShell(state, PadWalkStates.NoActions, appContent = { _, m -> Box(m.background(Color.DarkGray)) },
                            navMap = { _, m -> Box(m.background(if (night) Color(0xFF0B1318) else Color(0xFFDCE3E8))) })
                    }
                }
            }
        }
    }

    /** The part a face draws the route's time in. */
    private fun region(face: Face): Rect = when (face) {
        Face.ORBIT_SPEED, Face.ORBIT_PLAIN -> rule.onNodeWithTag(OrbitSkin.TRIP_RING_TAG, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        Face.DECK -> rule.onNodeWithTag(SLOT_TRIP, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        Face.MAPS_CARD -> rule.onNodeWithTag(TRAVEL_ESTIMATE_TAG, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
    }

    /** Every text in [face]'s part: drawn whole (no overflow, no "…"), inside the part and the screen. Returns what it read. */
    private fun assertNothingClipped(face: Face, what: String): List<String> {
        val area = region(face)
        val screen = rule.onRoot().fetchSemanticsNode().boundsInRoot
        val texts = rule.onRoot(useUnmergedTree = true).fetchSemanticsNode().let { root ->
            buildList { fun walk(n: androidx.compose.ui.semantics.SemanticsNode) { add(n); n.children.forEach(::walk) }; walk(root) }
        }.filter { n -> n.config.getOrNull(SemanticsProperties.Text) != null && n.boundsInRoot.overlaps(area) }
        val read = mutableListOf<String>()
        for (n in texts) {
            val text = n.config[SemanticsProperties.Text].joinToString("")
            read += text
            val b = n.boundsInRoot
            val results = mutableListOf<TextLayoutResult>()
            n.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(results)
            val layout = results.firstOrNull()
            // Its own width (on one line) against the width it was given: wider is cut off.
            val natural = layout?.multiParagraph?.intrinsics?.maxIntrinsicWidth ?: 0f
            assertTrue("$what: \"$text\" needs $natural px, has ${layout?.size?.width}", layout == null || natural <= layout.size.width + 1f)
            assertTrue("$what: \"$text\" is cut", "…" !in text)
            assertTrue("$what: \"$text\" ($b) leaves its part ($area)", b.left >= area.left - 1 && b.right <= area.right + 1)
            if (face == Face.ORBIT_SPEED || face == Face.ORBIT_PLAIN) {
                // Inside the ring's inner circle (the ring is 9 of its 184 units wide): the text's box,
                // at its glyphs' height (the middle 70 % of the line), corner to corner.
                val c = area.center
                val r = area.width / 2f * (1f - 9f / 92f)
                val inset = b.height * 0.15f
                val corners = listOf(androidx.compose.ui.geometry.Offset(b.left, b.top + inset), androidx.compose.ui.geometry.Offset(b.right, b.top + inset),
                    androidx.compose.ui.geometry.Offset(b.left, b.bottom - inset), androidx.compose.ui.geometry.Offset(b.right, b.bottom - inset))
                val far = corners.maxOf { (it - c).getDistance() }
                assertTrue("$what: \"$text\" ($b) reaches the ring (${far.toInt()} px from the middle, inside is ${r.toInt()})", far <= r + 1f)
            }
            assertTrue("$what: \"$text\" ($b) leaves the screen", b.left >= screen.left - 1 && b.right <= screen.right + 1 && b.bottom <= screen.bottom + 1)
        }
        return read
    }

    private fun shot(name: String) {
        val bmp = rule.onRoot().captureToImage().asAndroidBitmap()
        val dir = File("build/reports/myplay-screens/et2").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun check(face: Face, r: Route, textScale: Float, night: Boolean = true, picture: Boolean = false) {
        show(face, r, night, textScale)
        val name = "${face.name.lowercase()}-${r.name}-text${(textScale * 100).toInt()}-${if (night) "night" else "day"}"
        if (picture) shot(name)
        val read = assertNothingClipped(face, name)
        assertTrue("$name: the route's time is shown ($read)", read.any { it.any(Char::isDigit) })
    }

    @Test fun orbitSpeedDisc() { for (r in listOf(long12, day24, twoDays)) for (s in listOf(1f, 1.3f)) check(Face.ORBIT_SPEED, r, s) }
    @Test fun orbitPlainHub() { for (r in listOf(long12, day24, twoDays)) for (s in listOf(1f, 1.3f)) check(Face.ORBIT_PLAIN, r, s) }
    @Test fun deckTrip() { for (r in listOf(long12, day24, twoDays)) for (s in listOf(1f, 1.3f)) check(Face.DECK, r, s) }
    @Test fun mapsAppsTripCard() { for (r in listOf(long12, day24, twoDays)) for (s in listOf(1f, 1.3f)) check(Face.MAPS_CARD, r, s) }

    /** For the review: each face with the longest values at the largest text size, night and day. */
    @Test fun pictures() {
        for (face in Face.entries) for (night in listOf(true, false)) {
            runCatching { check(face, long12, 1.3f, night, picture = true) }
            runCatching { check(face, day24, 1.3f, night, picture = true) }
        }
    }
}
