package net.prototux.aare.transport.wireless

import android.net.ConnectivityManager
import androidx.test.core.app.ApplicationProvider
import net.prototux.aare.aap.AapLog
import net.prototux.aare.aap.wireless.WifiCredentials
import net.prototux.aare.aap.wireless.WifiSecurity
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowNetwork

/** DC-1: the request that holds a lingering head unit network never outlives the session. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class HeadUnitNetworkTest {
    private val context = ApplicationProvider.getApplicationContext<android.content.Context>()
    private val connectivity = context.getSystemService(ConnectivityManager::class.java)
    private val log = object : AapLog {
        override fun i(msg: String) {}
        override fun w(msg: String, t: Throwable?) {}
        override fun e(msg: String, t: Throwable?) {}
    }
    private val creds = WifiCredentials("EW-CP3c808f", "password123", "02:11:22:33:44:55", WifiSecurity.WPA2_PERSONAL, 8, 1)

    private fun filed() = shadowOf(connectivity).networkCallbacks.size

    @Test fun aHoldIsDroppedOnRelease() {
        val net = HeadUnitNetwork(context, log, 5_000)
        val before = filed()
        net.hold(creds, ShadowNetwork.newInstance(7))
        assertEquals(before + 1, filed())
        net.release()
        assertEquals(before, filed())
    }

    /** The Reviewer's race: release() ran before hold() filed its request; hold must drop it itself. */
    @Test fun aHoldAfterReleaseLeavesNothingFiled() {
        val net = HeadUnitNetwork(context, log, 5_000)
        val before = filed()
        net.release()
        net.hold(creds, ShadowNetwork.newInstance(7))
        assertEquals(before, filed())
    }
}
