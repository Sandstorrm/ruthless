package me.sandstorm.ruthless.core.api

import java.io.IOException
import java.net.ServerSocket
import me.sandstorm.ruthless.core.model.Heartbeat
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ServerSetTest {
    private val servers = mutableListOf<FakeServer>()
    private fun server(build: FakeServer.() -> Unit = {}) = FakeServer().also { it.build(); servers += it }

    @After fun stop() = servers.forEach { it.stop() }

    /** An address nothing listens on: connecting is refused at once. */
    private fun dead(): String = ServerSocket(0).use { "http://127.0.0.1:${it.localPort}" }

    private fun GuardApi.beat() = sendHeartbeat(Heartbeat(50, false))

    @Test fun addressesAreTriedInOrderAndTheFirstThatAnswersWins() {
        val a = server()
        val b = server()
        val set = ServerSet(listOf(a.url + "/", b.url), ServerTrust(a.key))
        val served = set.call("tok") { it.beat() }
        assertEquals(a.url, served.address)
        assertTrue(b.seen.isEmpty())
    }

    @Test fun anAddressThatDoesNotAnswerFallsThroughToTheNext() {
        val b = server()
        val down = dead()
        val set = ServerSet(listOf(down, b.url), ServerTrust(b.key))
        assertEquals(b.url, set.call("tok") { it.beat() }.address)
    }

    @Test fun anAddressThatFailsTheCheckIsSkippedWithoutSendingItTheToken() {
        val impostor = server() // Another key.
        val real = server()
        val set = ServerSet(listOf(impostor.url, real.url), ServerTrust(real.key))
        val served = set.call("tok") { it.beat() }
        assertEquals(real.url, served.address)
        assertTrue(impostor.withToken.isEmpty())
        assertEquals(1, real.withToken.size)
    }

    @Test fun anAddressThatFailedIsTriedLastForSixtySeconds() {
        val real = server()
        val down = dead()
        var clock = 0L
        val set = ServerSet(listOf(down, real.url), ServerTrust(real.key), { clock })
        assertEquals(listOf(down, real.url), set.order())
        set.call("tok") { it.beat() } // down fails, real answers.
        assertEquals(listOf(real.url, down), set.order())
        clock += FAILED_LAST_MS - 1
        assertEquals(listOf(real.url, down), set.order())
        clock += 2
        assertEquals(listOf(down, real.url), set.order())
    }

    @Test fun aRecoveredAddressGoesBackToItsPlace() {
        val a = server()
        val b = server()
        val set = ServerSet(listOf(a.url, b.url), ServerTrust(a.key))
        set.markFailed(a.url)
        assertEquals(listOf(b.url, a.url), set.order())
        set.markWorked(a.url)
        assertEquals(listOf(a.url, b.url), set.order())
    }

    @Test fun connectTimeoutIsFourSecondsOnAllButTheLast() {
        val set = ServerSet(listOf("http://a", "http://b", "http://c"))
        assertEquals(listOf(4_000, 4_000, 8_000), (0..2).map { set.connectTimeoutMs(it, 3) })
        assertEquals(8_000, set.connectTimeoutMs(0, 1))
    }

    @Test fun aStatusFromTheServerEndsTheSearch() {
        val a = server { reply = { 401 to "" } }
        val b = server()
        val set = ServerSet(listOf(a.url, b.url), ServerTrust(a.key))
        val e = assertThrows(ApiException::class.java) { set.call("tok") { it.beat() } }
        assertEquals(401, e.status)
        assertTrue(b.seen.isEmpty())
    }

    @Test fun whenNothingAnswersTheErrorNamesEveryAddress() {
        val x = dead()
        val y = dead()
        val e = assertThrows(IOException::class.java) { ServerSet(listOf(x, y)).call("tok") { it.beat() } }
        assertTrue(e.message!!.contains(x) && e.message!!.contains(y))
        assertThrows(IOException::class.java) { ServerSet(emptyList()).call("tok") { it.beat() } }
    }

    @Test fun listsAreCleanedAndKeepTheirOrder() {
        assertEquals(listOf("http://a:1", "https://b"), cleanAddresses(listOf(" http://a:1/ ", "", "https://b", "http://a:1")))
    }

    @Test fun unpinnedLearningWorksThroughTheSet() {
        val s = server()
        val trust = ServerTrust()
        ServerSet(listOf(s.url), trust).call("tok") { it.beat() }
        assertEquals(s.key, trust.learned)
    }
}
