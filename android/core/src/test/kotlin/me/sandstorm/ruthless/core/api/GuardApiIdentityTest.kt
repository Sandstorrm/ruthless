package me.sandstorm.ruthless.core.api

import java.io.IOException
import me.sandstorm.ruthless.core.model.Heartbeat
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Test

class GuardApiIdentityTest {
    private val servers = mutableListOf<FakeServer>()
    private fun server(build: FakeServer.() -> Unit = {}) = FakeServer().also { it.build(); servers += it }

    @After fun stop() = servers.forEach { it.stop() }

    private fun GuardApi.beat() = sendHeartbeat(Heartbeat(50, false))

    @Test fun pinnedChecksHelloBeforeTheTokenAndSendsNonces() {
        val s = server()
        GuardApi(s.url, "tok", ServerTrust(s.key)).beat()
        assertEquals(listOf("/v1/hello", "/v1/device/heartbeat"), s.seen.map { it.path })
        assertNull(s.seen[0].authorization)
        assertEquals("Bearer tok", s.seen[1].authorization)
        assertTrue(s.seen.all { it.nonce != null && ServerIdentity.isValidNonce(it.nonce) })
        assertTrue(s.seen[0].nonce != s.seen[1].nonce)
    }

    @Test fun aServerWithAnotherKeyNeverSeesTheToken() {
        val fake = server() // Someone answering at the address who is not the Server this Guard pinned.
        val e = assertThrows(IOException::class.java) { GuardApi(fake.url, "secret-token", ServerTrust(newKeyPair().publicBase64())).beat() }
        assertTrue(e !is ApiException)
        assertTrue(fake.withToken.isEmpty())
        assertEquals(listOf("/v1/hello"), fake.seen.map { it.path })
    }

    @Test fun aServerThatDoesNotSignNeverSeesTheToken() {
        val fake = server { signs = false }
        assertThrows(IOException::class.java) { GuardApi(fake.url, "secret-token", ServerTrust(fake.key)).beat() }
        assertTrue(fake.withToken.isEmpty())
    }

    @Test fun aServerWhoseHelloFailsNeverSeesTheTokenOrThePairingToken() {
        val fake = server { reply = { 200 to "{}" } }
        val trust = ServerTrust(newKeyPair().publicBase64())
        assertThrows(IOException::class.java) { GuardApi(fake.url, null, trust).pair("pairing-secret") }
        assertEquals(listOf("/v1/hello"), fake.seen.map { it.path })
    }

    @Test fun pinnedAnswerWithoutAValidSignatureIsAnIoExceptionNotAnHttpStatus() {
        val fake = server()
        val trust = ServerTrust(fake.key)
        GuardApi(fake.url, "tok", trust).beat() // Hello passes and is remembered.
        fake.reply = { 401 to """{"error":"x"}""" }
        fake.signs = false
        val e = assertThrows(IOException::class.java) { GuardApi(fake.url, "tok", trust).beat() }
        assertTrue("an unsigned error answer is not trusted as a status", e !is ApiException)
    }

    @Test fun aSignedErrorStatusIsAnApiException() {
        val s = server { reply = { 401 to """{"error":"invalid_token"}""" } }
        val e = assertThrows(ApiException::class.java) { GuardApi(s.url, "tok", ServerTrust(s.key)).beat() }
        assertEquals(401, e.status)
    }

    @Test fun aSignedNotModifiedHasAnEmptyBody() {
        val s = server { reply = { 304 to "" } }
        assertEquals(PolicyPull.NotModified, GuardApi(s.url, "tok", ServerTrust(s.key)).pullPolicy(3))
    }

    @Test fun helloIsRememberedForTwoMinutesAndEndsWithTheNetwork() {
        val s = server()
        var clock = 0L
        var network: Long? = 1
        val trust = ServerTrust(s.key, { network }, { clock })
        fun helloCount() = s.seen.count { it.path == "/v1/hello" }
        GuardApi(s.url, "tok", trust).beat()
        GuardApi(s.url, "tok", trust).beat()
        assertEquals(1, helloCount())
        clock += HELLO_VALID_MS - 1
        GuardApi(s.url, "tok", trust).beat()
        assertEquals(1, helloCount())
        clock += 2
        GuardApi(s.url, "tok", trust).beat()
        assertEquals("after 2 minutes", 2, helloCount())
        network = 2
        GuardApi(s.url, "tok", trust).beat()
        assertEquals("after a change of network", 3, helloCount())
        network = null
        GuardApi(s.url, "tok", trust).beat()
        assertEquals("with no network at all", 4, helloCount())
    }

    @Test fun aFailedHelloIsNotRemembered() {
        val s = server()
        val trust = ServerTrust(s.key)
        s.signs = false
        assertThrows(IOException::class.java) { GuardApi(s.url, "tok", trust).beat() }
        s.signs = true
        GuardApi(s.url, "tok", trust).beat()
        assertEquals(1, s.withToken.size)
    }

    @Test fun unpinnedLearnsTheKeyOnlyAfterAnAuthenticatedCallSucceeded() {
        val s = server()
        val trust = ServerTrust()
        val told = mutableListOf<String>()
        trust.onLearned = { told += it }
        s.reply = { 401 to "" }
        assertThrows(ApiException::class.java) { GuardApi(s.url, "tok", trust).beat() }
        assertNull("a refused token proves nothing", trust.learned)
        s.reply = { 204 to "" }
        GuardApi(s.url, "tok", trust).beat()
        assertEquals(s.key, trust.learned)
        assertEquals(listOf(s.key), told)
        GuardApi(s.url, "tok", trust).beat()
        assertEquals("told once", 1, told.size)

        // Pinned with what was learned, the same Server is accepted and an impostor is not.
        val pinned = ServerTrust(trust.learned)
        GuardApi(s.url, "tok", pinned).beat()
        val impostor = server()
        assertThrows(IOException::class.java) { GuardApi(impostor.url, "tok", pinned).beat() }
        assertTrue(impostor.withToken.isEmpty())
    }

    @Test fun unpinnedHoldsAnswersToTheKeyHelloReported() {
        val s = server { reply = { 204 to "" } }
        val trust = ServerTrust()
        GuardApi(s.url, "tok", trust).beat()
        // The same address stops signing: the answer no longer verifies under what hello said.
        s.signs = false
        val e = assertThrows(IOException::class.java) { GuardApi(s.url, "tok", trust).beat() }
        assertTrue(e !is ApiException)
    }

    @Test fun unpinnedHelloThatDoesNotVerifyIsRefused() {
        val s = server { reportedKey = newKeyPair().publicBase64() } // Reports a key it does not sign with.
        assertThrows(IOException::class.java) { GuardApi(s.url, "tok", ServerTrust()).beat() }
        assertTrue(s.withToken.isEmpty())
    }

    @Test fun unpinnedSecondAddressWithAnotherKeyIsRefusedOnceOneWasLearned() {
        val a = server()
        val b = server()
        val trust = ServerTrust()
        GuardApi(a.url, "tok", trust).beat()
        assertEquals(a.key, trust.learned)
        assertThrows(IOException::class.java) { GuardApi(b.url, "tok", trust).beat() }
        assertTrue(b.withToken.isEmpty())
    }

    @Test fun anOlderServerWithoutHelloStillWorksUnpinnedAndLearnsNothing() {
        val s = server { noHello = true; signs = false }
        val trust = ServerTrust()
        GuardApi(s.url, "tok", trust).beat()
        assertNull(trust.learned)
        assertEquals(1, s.withToken.size)
    }

    @Test fun pairingUnpinnedLearnsTheKeyFromTheSignedAnswer() {
        val s = server { reply = { 200 to """{"deviceId":"d","userId":"u","deviceToken":"t"}""" } }
        val trust = ServerTrust()
        val r = GuardApi(s.url, null, trust).pair("one-time")
        assertEquals("t", r.deviceToken)
        assertEquals(s.key, trust.learned)
    }

    @Test fun theScreenshotUploadObeysTheHelloRule() {
        val fake = server { reply = { 200 to "{}" } }
        assertThrows(IOException::class.java) { GuardApi(fake.url, "secret", ServerTrust(newKeyPair().publicBase64())).uploadScreenshot("c1", byteArrayOf(1, 2, 3)) }
        assertTrue(fake.withToken.isEmpty())

        val s = server { reply = { 200 to "{}" } }
        GuardApi(s.url, "secret", ServerTrust(s.key)).uploadScreenshot("c1", byteArrayOf(1, 2, 3))
        assertEquals(listOf("/v1/hello", "/v1/device/screenshot?commandId=c1"), s.seen.map { it.path })
        assertEquals("Bearer secret", s.seen[1].authorization)
    }
}
