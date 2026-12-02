package net.prototux.aare.transport.wireless

import android.net.ConnectivityManager
import android.net.LinkAddress
import android.net.LinkProperties
import android.net.Network
import androidx.test.core.app.ApplicationProvider
import net.prototux.aare.aap.AapLog
import net.prototux.aare.aap.wireless.JoinResult
import net.prototux.aare.aap.wireless.WifiCredentials
import net.prototux.aare.aap.wireless.WifiSecurity
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowNetwork
import java.net.InetAddress
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit

/**
 * DC-2 (the owner's 02/12 log): one request per head unit network, never a second one for the
 * same network (0.1.68's hold made Android replace the network under the session), kept for a
 * quick reconnect, and dropped for good once the network is lost.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class HeadUnitNetworkTest {
    private val context = ApplicationProvider.getApplicationContext<android.content.Context>()
    private val connectivity = context.getSystemService(ConnectivityManager::class.java)
    private val lines = java.util.Collections.synchronizedList(mutableListOf<String>())
    private val log = object : AapLog {
        override fun i(msg: String) { lines += msg }
        override fun w(msg: String, t: Throwable?) { lines += msg }
        override fun e(msg: String, t: Throwable?) { lines += msg }
    }
    private val creds = WifiCredentials("EW-CP3c808f", "password123", "02:11:22:33:44:55", WifiSecurity.WPA2_PERSONAL, 8, 1)

    @Before fun clean() = HeadUnitNetwork.resetForTest()
    @After fun after() = HeadUnitNetwork.resetForTest()

    private fun filed() = shadowOf(connectivity).networkCallbacks.toSet()

    /** A head unit network with an address, as Android delivers it to the request. */
    private fun headUnitNetwork(id: Int): Network {
        val n = ShadowNetwork.newInstance(id)
        val lp = LinkProperties()
        val la = LinkAddress::class.java.getConstructor(InetAddress::class.java, Int::class.javaPrimitiveType)
            .newInstance(InetAddress.getByName("192.168.43.51"), 24)
        LinkProperties::class.java.getMethod("addLinkAddress", LinkAddress::class.java).invoke(lp, la)
        shadowOf(connectivity).setLinkProperties(n, lp)
        return n
    }

    /** Starts a join and returns it with the callback it filed. */
    private fun startJoin(net: HeadUnitNetwork): Pair<CompletableFuture<JoinResult>, ConnectivityManager.NetworkCallback> {
        val before = filed()
        val result = CompletableFuture.supplyAsync { net.join(creds) }
        val until = System.currentTimeMillis() + 5_000
        while (filed().size == before.size && System.currentTimeMillis() < until) Thread.sleep(10)
        return result to (filed() - before).single()
    }

    @Test fun aJoinedSessionsRequestIsKeptForAQuickReconnect() {
        val net = HeadUnitNetwork(context, log, 5_000)
        val (result, cb) = startJoin(net)
        val n = headUnitNetwork(140)
        cb.onAvailable(n)
        assertTrue(result.get(2, TimeUnit.SECONDS) is JoinResult.Joined)
        net.release()
        assertTrue("kept after the session", cb in filed())
    }

    @Test fun aQuickReconnectReusesTheSameRequestAndNetwork() {
        val first = HeadUnitNetwork(context, log, 5_000)
        val (result, cb) = startJoin(first)
        val n = headUnitNetwork(140)
        cb.onAvailable(n)
        result.get(2, TimeUnit.SECONDS)
        first.release()
        val before = filed()

        val second = HeadUnitNetwork(context, log, 5_000)
        assertTrue(second.join(creds) is JoinResult.Joined)
        assertSame("the very network the request delivered", n, second.network)
        assertEquals("no second request", before, filed())
        assertTrue(lines.any { it.startsWith("wireless: reusing this phone's request") })

        // Lost while the second session has it: the session hears it and the request goes for good.
        var lost = false
        second.onLost = { lost = true }
        cb.onLost(n)
        assertTrue(lost)
        assertFalse(cb in filed())
        // And the next session asks afresh.
        val third = HeadUnitNetwork(context, log, 5_000)
        val (_, cb3) = startJoin(third)
        assertTrue(cb3 !== cb)
        third.release()
    }

    @Test fun aLostKeptRequestIsDroppedAndNeverReused() {
        val net = HeadUnitNetwork(context, log, 5_000)
        val (result, cb) = startJoin(net)
        val n = headUnitNetwork(141)
        cb.onAvailable(n)
        result.get(2, TimeUnit.SECONDS)
        net.release()
        cb.onLost(n)
        assertFalse(cb in filed())
    }

    @Test fun aCancelledJoinLeavesNothingFiled() {
        val before = filed()
        val net = HeadUnitNetwork(context, log, 5_000)
        val (result, _) = startJoin(net)
        net.release()
        assertTrue(result.get(2, TimeUnit.SECONDS) is JoinResult.Failed)
        assertEquals(before, filed())
    }

    @Test fun anInvalidatedNetworkIsNotKept() {
        val net = HeadUnitNetwork(context, log, 5_000)
        val (result, cb) = startJoin(net)
        cb.onAvailable(headUnitNetwork(142))
        result.get(2, TimeUnit.SECONDS)
        net.invalidate() // a socket on it failed with ENONET
        net.release()
        assertFalse(cb in filed())
    }

    @Test fun anotherHeadUnitDropsTheKeptRequest() {
        val net = HeadUnitNetwork(context, log, 5_000)
        val (result, cb) = startJoin(net)
        cb.onAvailable(headUnitNetwork(143))
        result.get(2, TimeUnit.SECONDS)
        net.release()
        val other = HeadUnitNetwork(context, log, 5_000)
        val before = filed()
        val r = CompletableFuture.supplyAsync { other.join(WifiCredentials("Other", "password123", "02:11:22:33:44:66", WifiSecurity.WPA2_PERSONAL, 8, 1)) }
        val until = System.currentTimeMillis() + 5_000
        while (cb in filed() && System.currentTimeMillis() < until) Thread.sleep(10)
        assertFalse(cb in filed())
        other.release()
        r.get(2, TimeUnit.SECONDS)
        assertTrue(before.size >= 1)
    }

    /** The Reviewer's low 1: a new network for a joined session, before onLost(old), ends it too. */
    @Test fun aReplacedNetworkEndsTheSession() {
        val net = HeadUnitNetwork(context, log, 5_000)
        val (result, cb) = startJoin(net)
        val old = headUnitNetwork(150)
        cb.onAvailable(old)
        result.get(2, TimeUnit.SECONDS)
        var lost = false
        net.onLost = { lost = true }
        cb.onAvailable(headUnitNetwork(151))
        assertTrue(lost)
        assertFalse(cb in filed())
        net.release()
    }

    // ---- the pure rules ----

    @Test fun reuseRules() {
        assertEquals(HeadUnitNetwork.Reuse.REUSE, HeadUnitNetwork.reuse("k", lost = false, hasNetwork = true, inUse = false, key = "k"))
        assertEquals(HeadUnitNetwork.Reuse.DROP, HeadUnitNetwork.reuse("k", lost = true, hasNetwork = true, inUse = false, key = "k"))
        assertEquals(HeadUnitNetwork.Reuse.DROP, HeadUnitNetwork.reuse("k", lost = false, hasNetwork = false, inUse = false, key = "k"))
        assertEquals(HeadUnitNetwork.Reuse.DROP, HeadUnitNetwork.reuse("k", lost = false, hasNetwork = true, inUse = false, key = "other"))
        assertEquals(HeadUnitNetwork.Reuse.REQUEST, HeadUnitNetwork.reuse("k", lost = false, hasNetwork = true, inUse = true, key = "k"))
    }

    @Test fun keepAndExistingRules() {
        assertTrue(HeadUnitNetwork.keepOnRelease(joined = true, lost = false))
        assertFalse(HeadUnitNetwork.keepOnRelease(joined = true, lost = true))
        assertFalse(HeadUnitNetwork.keepOnRelease(joined = false, lost = false))
        // A lingering app-private network (gateway 0.0.0.0) is never bound to.
        assertFalse(HeadUnitNetwork.existingUsable(hasDefaultRoute = false))
        assertTrue(HeadUnitNetwork.existingUsable(hasDefaultRoute = true))
    }

    @Test fun enonetMeansTheNetworkIsGone() {
        assertTrue(HeadUnitNetwork.networkGone(java.net.SocketException("Binding socket to network 141 failed: ENONET (Machine is not on the network)")))
        assertTrue(HeadUnitNetwork.networkGone(WirelessException("cannot connect", java.io.IOException("connect failed: ENONET"))))
        assertFalse(HeadUnitNetwork.networkGone(java.io.IOException("connect failed: ECONNABORTED")))
    }
}
