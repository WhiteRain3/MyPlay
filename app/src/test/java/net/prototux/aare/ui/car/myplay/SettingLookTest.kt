package net.prototux.aare.ui.car.myplay

import androidx.test.core.app.ApplicationProvider
import net.prototux.aare.ui.car.CarLayout
import net.prototux.aare.ui.car.CarScreen
import net.prototux.aare.ui.car.PadWalkStates
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** KA-3 (#5, #6): the Settings world's parts, one icon per setting, and lists that wrap round. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SettingLookTest {
    private val ids: List<String> get() {
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        return listOf(SETTING_CAR) + CarSettingsSource(ctx, PadWalkStates.state(CarLayout.MAP_BEHIND, CarScreen.Dashboard)).items().map { it.id }
    }

    @Test fun listsWrapRound() {
        assertEquals(0, KnobList.step(4, 1, 5))
        assertEquals(4, KnobList.step(0, -1, 5))
        assertEquals(2, KnobList.step(1, 1, 5))
        assertEquals(0, KnobList.step(0, 1, 0)) // an empty list stays put
    }

    @Test fun theRowsComeInTheirPartsWithCarDataFirstAndTheDialLast() {
        val ordered = SettingLook.ordered(ids) { it }
        assertEquals(SETTING_CAR, ordered.first())
        assertEquals(ordered.map { SettingLook.section(it) }.sorted(), ordered.map { SettingLook.section(it) }) // grouped, in order
        assertTrue(ordered.takeLast(5).all { it.startsWith("dial_") })
        // The dial's rows are a few turns back from the top, the list wrapping round.
        assertTrue(ordered.size - ordered.indexOfFirst { it.startsWith("dial_") } <= 5)
        assertEquals(listOf(SettingSection.DRIVING, SettingSection.SCREEN, SettingSection.SOUND, SettingSection.DIAL),
            ordered.map { SettingLook.section(it) }.distinct())
    }

    @Test fun eachSettingHasAnIconOfItsOwn() {
        val icons = ids.filterNot { it.startsWith("dial_") }.associateWith { SettingLook.icon(it) }
        assertEquals("shared icons: $icons", icons.size, icons.values.toSet().size)
        // None falls back to the generic icon an unknown id gets.
        val generic = SettingLook.icon("not_a_setting")
        assertEquals(emptyList<String>(), icons.filterValues { it == generic }.keys.toList())
    }
}
