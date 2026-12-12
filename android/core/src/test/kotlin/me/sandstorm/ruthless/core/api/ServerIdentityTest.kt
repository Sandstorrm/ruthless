package me.sandstorm.ruthless.core.api

import java.io.File
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Checks the same vectors as the Server's server-key.test.ts. */
class ServerIdentityTest {
    private val vectors: JsonObject = Json.parseToJsonElement(File("../../schema/testvectors/server-identity.json").readText()).jsonObject
    private val publicKey = vectors.getValue("publicKey").jsonPrimitive.content

    @Test fun everyVectorVerifiesOrFailsAsSaid() {
        val cases = vectors.getValue("cases").jsonArray
        assertTrue(cases.size >= 8)
        for (c in cases) {
            val o = c.jsonObject
            val lines = o.getValue("lines").jsonArray.map { it.jsonPrimitive.content }
            val ok = ServerIdentity.verify(publicKey, o.getValue("signature").jsonPrimitive.content, o.getValue("label").jsonPrimitive.content, lines)
            assertEquals(o.getValue("name").jsonPrimitive.content, o.getValue("valid").jsonPrimitive.content.toBoolean(), ok)
        }
    }

    @Test fun answerVectorsVerifyAsHttpAnswers() {
        // The answer form (nonce, status, body as bytes) is the same signed text as label + lines.
        for (c in vectors.getValue("cases").jsonArray) {
            val o = c.jsonObject
            if (o.getValue("label").jsonPrimitive.content != ServerIdentity.ANSWER_LABEL) continue
            val lines = o.getValue("lines").jsonArray.map { it.jsonPrimitive.content }
            if (lines.size != 3) continue
            val ok = ServerIdentity.verifyAnswer(publicKey, o.getValue("signature").jsonPrimitive.content, lines[0], lines[1].toInt(), lines[2].toByteArray())
            assertEquals(o.getValue("name").jsonPrimitive.content, o.getValue("valid").jsonPrimitive.content.toBoolean(), ok)
        }
    }

    @Test fun liveFrameVectorOpensAsAFrame() {
        val c = vectors.getValue("cases").jsonArray.map { it.jsonObject }.first { it.getValue("label").jsonPrimitive.content == ServerIdentity.LIVE_LABEL }
        val lines = c.getValue("lines").jsonArray.map { it.jsonPrimitive.content }
        val frame = c.getValue("signature").jsonPrimitive.content + "\n" + lines[1]
        assertEquals(lines[1], ServerIdentity.openFrame(publicKey, lines[0], frame))
        assertNull("another connection's nonce", ServerIdentity.openFrame(publicKey, "AAAAAAAAAAAAAAAAAAAAAA", frame))
        assertNull("changed json", ServerIdentity.openFrame(publicKey, lines[0], frame.replace("sync_policy", "grant_app")))
    }

    @Test fun malformedInputIsFalseNotAnException() {
        assertFalse(ServerIdentity.verify("not a key", "sig", "ruthless-v1", listOf("a")))
        assertFalse(ServerIdentity.verify(publicKey, "%%%", "ruthless-v1", listOf("a")))
        assertFalse(ServerIdentity.verifyAnswer(publicKey, null, "n", 200, ByteArray(0)))
        assertNull(ServerIdentity.openFrame(publicKey, "n", "no line feed here"))
    }

    @Test fun signingAndVerifyingRoundTripAndNoncesAreValidAndDistinct() {
        val keys = newKeyPair()
        val nonce = ServerIdentity.newNonce()
        assertTrue(ServerIdentity.isValidNonce(nonce))
        assertTrue(nonce != ServerIdentity.newNonce())
        val sig = keys.sign("ruthless-v1", listOf(nonce, "200", "{}"))
        assertTrue(ServerIdentity.verifyAnswer(keys.publicBase64(), sig, nonce, 200, "{}".toByteArray()))
        assertFalse(ServerIdentity.verifyAnswer(keys.publicBase64(), sig, nonce, 200, "{ }".toByteArray()))
        assertFalse(ServerIdentity.verifyAnswer(newKeyPair().publicBase64(), sig, nonce, 200, "{}".toByteArray()))
    }
}
