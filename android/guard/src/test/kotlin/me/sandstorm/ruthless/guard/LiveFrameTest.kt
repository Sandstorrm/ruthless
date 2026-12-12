package me.sandstorm.ruthless.guard

import java.security.KeyPairGenerator
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.util.Base64
import me.sandstorm.ruthless.core.api.ServerIdentity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LiveFrameTest {
    private val pair = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()
    private val key = Base64.getEncoder().encodeToString(pair.public.encoded)
    private val nonce = "bm9uY2UtMTIzNDU2Nzg5MA"
    private val json = """{"type":"command","command":{"id":"c1","type":"sync_policy"}}"""

    private fun frame(n: String = nonce, text: String = json): String {
        val sig = Signature.getInstance("SHA256withECDSA").run {
            initSign(pair.private)
            update(ServerIdentity.signedBytes(ServerIdentity.LIVE_LABEL, listOf(n, text)))
            Base64.getEncoder().encodeToString(sign())
        }
        return "$sig\n$text"
    }

    @Test fun aSignedFrameYieldsItsJson() = assertEquals(json, acceptFrame(key, nonce, frame()))

    @Test fun anUnsignedFrameIsDroppedWhenAKeyIsHeld() = assertNull(acceptFrame(key, nonce, json))

    @Test fun aFrameSignedForAnotherConnectionIsDropped() = assertNull(acceptFrame(key, nonce, frame(n = "QUFBQUFBQUFBQUFBQUFBQQ")))

    @Test fun aChangedFrameIsDropped() = assertNull(acceptFrame(key, nonce, frame().replace("sync_policy", "grant_app")))

    @Test fun aFrameSignedByAnotherKeyIsDropped() {
        val other = Base64.getEncoder().encodeToString(KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair().public.encoded)
        assertNull(acceptFrame(other, nonce, frame()))
    }

    @Test fun anUnpinnedGuardAcceptsPlainJson() = assertEquals(json, acceptFrame(null, nonce, json))
}
