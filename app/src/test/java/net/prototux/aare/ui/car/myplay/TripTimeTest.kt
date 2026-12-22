package net.prototux.aare.ui.car.myplay

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.car.app.model.DateTimeWithZone
import androidx.car.app.model.Distance
import androidx.car.app.navigation.model.Destination
import androidx.car.app.navigation.model.Maneuver
import androidx.car.app.navigation.model.Step
import androidx.car.app.navigation.model.TravelEstimate
import androidx.car.app.navigation.model.Trip
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import net.prototux.aare.ui.car.CarLayout
import net.prototux.aare.ui.car.CarScreen
import net.prototux.aare.ui.car.CarShell
import net.prototux.aare.ui.car.CarUiState
import net.prototux.aare.ui.car.PadWalkStates
import net.prototux.aare.ui.theme.CarTheme
import net.prototux.aare.ui.car.myplay.orbit.OrbitSkin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** ET-1: the arrival time beside the time left, as the setting says; worked out when the app gives none. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TripTimeTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private val hhmm = SimpleDateFormat("HH:mm", Locale.UK).apply { timeZone = TimeZone.getTimeZone("UTC") }
    private val time: (Long) -> String = { hhmm.format(Date(it)) }
    /** 18:00 UTC. */
    private val now = 1_700_000_000_000L - 1_700_000_000_000L % 86_400_000 + 18 * 3_600_000

    /** A TravelEstimate always carries an arrival, so "the app gave none" is checked through TripTime.arrivalMs directly. */
    private fun estimate(meters: Double, seconds: Long, arrivalMs: Long) = TravelEstimate.Builder(
        Distance.create(meters, Distance.UNIT_METERS),
        DateTimeWithZone.create(arrivalMs, TimeZone.getTimeZone("UTC")),
    ).setRemainingTimeSeconds(seconds).build()

    private fun trip(seconds: Long, arrivalMs: Long) = Trip.Builder()
        .addStep(Step.Builder("Turn").setRoad("Hauptstraße").setManeuver(Maneuver.Builder(Maneuver.TYPE_TURN_NORMAL_RIGHT).build()).build(),
            estimate(350.0, 40, now + 40_000))
        .addDestination(Destination.Builder().setName("Home").build(), estimate(9_400.0, seconds, arrivalMs))
        .build()

    @Test fun theArrivalIsTheAppsElseNowPlusTheTimeLeftAndNoneWithoutTheTimeLeft() {
        assertEquals(now + 840_000, TripTime.arrivalMs(null, 840, now))
        assertEquals("the app's own wins", 123L, TripTime.arrivalMs(123L, 840, now))
        assertNull("time left unknown: no arrival", TripTime.arrivalMs(123L, null, now))
        assertNull(TripTime.arrivalMs(null, -1, now))
    }

    @Test fun theLineFollowsTheSetting() {
        assertEquals("14 min · 18:42", TripTime.line("14 min", "18:42", TripTimeShow.BOTH))
        assertEquals("14 min", TripTime.line("14 min", "18:42", TripTimeShow.LEFT))
        assertEquals("18:42", TripTime.line("14 min", "18:42", TripTimeShow.ARRIVAL))
        assertEquals("14 min", TripTime.line("14 min", null, TripTimeShow.BOTH))
        assertNull(TripTime.line(null, null, TripTimeShow.BOTH))
        assertEquals(TripTimeShow.BOTH, TripTimeShow.byId(null))
        assertEquals(TripTimeShow.ARRIVAL, TripTimeShow.byId("arrival"))
    }

    @Test fun theHomesTripSlotFollowsTheSetting() {
        val state = PadWalkStates.state(CarLayout.MAP_BEHIND, CarScreen.Dashboard).apply { trip = trip(840, now + 840_000) }
        val both = HomeSlots.from(state, time, now).trip!!
        assertEquals("18:14", both.arrival); assertEquals("14 min", both.timeLeft)
        state.tripTime = TripTimeShow.LEFT
        HomeSlots.from(state, time, now).trip!!.let { assertNull(it.arrival); assertEquals("14 min", it.timeLeft) }
        state.tripTime = TripTimeShow.ARRIVAL
        HomeSlots.from(state, time, now).trip!!.let { assertEquals("18:14", it.arrival); assertNull(it.timeLeft) }
    }

    @Test fun anUnknownTimeLeftHidesTheArrival() {
        val state = PadWalkStates.state(CarLayout.MAP_BEHIND, CarScreen.Dashboard).apply { trip = trip(-1, now + 840_000) }
        HomeSlots.from(state, time, now).trip!!.let { assertNull(it.arrival); assertNull(it.timeLeft); assertEquals("9.4 km", it.distanceLeft) } // KA-3: metres from 1 km up read as km
    }

    private fun show(deck: Boolean, show: TripTimeShow, speed: Boolean = true, leftS: Long = 840, arrivalMs: Long? = null, h24: Boolean = true): CarUiState {
        // The phone's 12 or 24 hour style, set each time (it would carry over from the test before).
        android.provider.Settings.System.putString(androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>().contentResolver,
            android.provider.Settings.System.TIME_12_24, if (h24) "24" else "12")
        val state = PadWalkStates.state(CarLayout.MAP_BEHIND, CarScreen.Dashboard).apply {
            enginePreview = true; night = true; tripTime = show
            if (deck) engineLanguage = "deck"
            if (!speed) speedSource = net.prototux.aare.car.SpeedSourceMode.OFF
            trip = trip(leftS, arrivalMs ?: (System.currentTimeMillis() + leftS * 1_000))
        }
        rule.setContent {
            CarTheme(night = state.night, theme = state.theme) {
                val context = androidx.compose.ui.platform.LocalContext.current
                CompositionLocalProvider(LocalEngineSources provides remember(state) { EngineSources.of(state, PadWalkStates.NoActions, context) }) {
                    CarShell(state, PadWalkStates.NoActions, appContent = { _, m -> Box(m.background(Color.DarkGray)) },
                        navMap = { _, m -> Box(m.background(Color(0xFF0B1318))) })
                }
            }
        }
        rule.waitForIdle()
        return state
    }

    private fun shot(name: String) {
        rule.mainClock.advanceTimeBy(1_000)
        val bmp = rule.onNodeWithTag(ENGINE_TAG).captureToImage().asAndroidBitmap()
        val dir = File("build/reports/myplay-screens").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test @Config(qualifiers = "w1280dp-h720dp-land-mdpi")
    fun orbitsSpeedHubShowsBoth() {
        show(deck = false, show = TripTimeShow.BOTH)
        // ET-2: whole, or with its units shortened ("14m"), as it fits.
        assertTrue(rule.onAllNodes(androidx.compose.ui.test.hasText("14 min · ", substring = true).or(androidx.compose.ui.test.hasText("14m · ", substring = true))).fetchSemanticsNodes().isNotEmpty())
        shot("trip-time-orbit-both-1280x720")
    }

    @Test @Config(qualifiers = "w1280dp-h720dp-land-mdpi")
    fun orbitsPlainHubShowsTheTimeLeftAloneWhenSet() {
        show(deck = false, show = TripTimeShow.LEFT, speed = false)
        rule.onNodeWithText("14 min").assertExists()
        shot("trip-time-orbit-left-no-speed-1280x720")
    }

    @Test @Config(qualifiers = "w1280dp-h720dp-land-mdpi")
    fun deckShowsBoth() {
        show(deck = true, show = TripTimeShow.BOTH)
        rule.onNodeWithText("14 min", substring = true).assertExists()
        shot("trip-time-deck-both-1280x720")
    }

    /** "1 h 25 min · 10:31 AM": in the phone's 12 or 24 hour style; never below the floor. */
    private fun longRoute(h24: Boolean, name: String): String {
        android.provider.Settings.System.putString(androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>().contentResolver,
            android.provider.Settings.System.TIME_12_24, if (h24) "24" else "12")
        val arrival = java.util.Calendar.getInstance().apply { set(java.util.Calendar.HOUR_OF_DAY, 10); set(java.util.Calendar.MINUTE, 31); set(java.util.Calendar.SECOND, 0) }.timeInMillis
        show(deck = false, show = TripTimeShow.BOTH, leftS = 85 * 60, arrivalMs = arrival, h24 = h24)
        shot(name)
        val o = net.prototux.aare.ui.car.myplay.orbit.OrbitSkin
        return TripTimeFit.Form.entries.first { l ->
            rule.onAllNodes(androidx.compose.ui.test.hasTestTag(o.HUB_TIME_TAG + "_" + l.name.lowercase()), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
        }.name
    }

    /** ET-2: one line on the speed disc (two reached into the ring); here too long at 18 sp, so the time left alone. */
    @Test @Config(qualifiers = "w1280dp-h720dp-land-mdpi")
    fun aLongRouteIn12HourStyle() {
        val layout = longRoute(h24 = false, name = "trip-time-orbit-long-12h-1280x720")
        assertEquals("LEFT_ONLY", layout)
        rule.onNodeWithText("1h 25m").assertExists()
    }

    @Test @Config(qualifiers = "w1280dp-h720dp-land-mdpi")
    fun aLongRouteIn24HourStyle() {
        // ET-2: "1h 25m · 10:31" is wider than the ring's inside even at 18 sp: the time left alone.
        val layout = longRoute(h24 = true, name = "trip-time-orbit-long-24h-1280x720")
        assertTrue("one line, never two: $layout", layout != "TWO_LINES")
        rule.onNodeWithText("1h 25m", substring = true).assertExists()
    }
}
