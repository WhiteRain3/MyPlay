package net.prototux.aare.ui.car.myplay

import androidx.test.core.app.ApplicationProvider
import net.prototux.aare.Settings
import net.prototux.aare.ui.car.CarUiState
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** DE-1: the car's edit mode: a Settings row per dial place, a push steps it on, saved at once. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class DialRowsTest {
    private val context = ApplicationProvider.getApplicationContext<android.content.Context>()
    private val settings = Settings(context)

    @After fun reset() { settings.myplayDial = Dial.DEFAULT }

    @Test fun aRowPerPlaceThatSteps() {
        val source = CarSettingsSource(context, CarUiState())
        val rows = source.items().filterIsInstance<SettingItem.Choice>().filter { it.id.startsWith("dial_") }
        assertEquals(listOf("dial_up", "dial_right", "dial_down", "dial_left", "dial_centre"), rows.map { it.id })
        val up = rows.first()
        assertEquals(DialTarget.Of(World.NAVIGATE).id, up.selected)
        assertTrue(up.options.any { it.first == DialTarget.Audiobooks.id })
        // A push: the next choice, saved.
        up.select(up.next)
        assertEquals(DialTarget.byId(up.next), settings.myplayDial[DialSlot.UP])
        assertEquals("the others stay", DialTarget.Of(World.CALLS), settings.myplayDial[DialSlot.RIGHT])
    }
}
