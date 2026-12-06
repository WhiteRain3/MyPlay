package net.prototux.aare.car

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** LB-11: this drive so far on the car's speed hub (no route). */
class DriveSoFarTest {
    @Test fun distanceAndMinutes() {
        assertEquals("12.3 km · 18 min", DriveSoFar.text(12.34, 18 * 60_000L + 59_000))
        assertEquals("0.0 km · 1 min", DriveSoFar.text(0.0, 60_000))
    }

    @Test fun hoursAndLongDrives() {
        assertEquals("104 km · 1 h 05", DriveSoFar.text(104.4, 65 * 60_000L))
        assertEquals("99.9 km · 2 h 00", DriveSoFar.text(99.94, 120 * 60_000L))
    }

    @Test fun nothingInTheFirstMinute() {
        assertNull(DriveSoFar.text(0.2, 59_999))
        assertNull("a clock gone back", DriveSoFar.text(1.0, -5_000))
    }

    @Test fun theTallyCountsTheDistance() {
        val t = DriveTally()
        val r = SpeedReading(kmh = 36, from = SpeedReading.From.PHONE, limit = null)
        repeat(100) { t.add(r, 1_000) } // 10 m/s for 100 s
        assertEquals(1.0, t.km, 1e-9)
    }
}
