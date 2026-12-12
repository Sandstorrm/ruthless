package me.sandstorm.ruthless.core.api

import java.io.IOException
import java.security.KeyFactory
import java.security.SecureRandom
import java.security.Signature
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap

/** An address answered but did not prove it is the Server this Guard trusts (no valid signature, or another key). Nothing secret was sent to it. */
class ServerIdentityException(message: String) : IOException(message)

/**
 * What a Guard needs to tell the real Server from something that merely answers at the same address (schema/IDENTITY.md).
 * Signatures are ECDSA P-256 over SHA-256, travelling as base64 of their DER encoding; the public key as base64 of its
 * DER `SubjectPublicKeyInfo`. Must behave like `server/src/lib/server-key.ts`; `testvectors/server-identity.json` checks both.
 */
object ServerIdentity {
    const val NONCE_HEADER = "X-Ruthless-Nonce"
    const val SIGNATURE_HEADER = "X-Ruthless-Signature"

    /** Label of the first line of what an HTTP answer's signature covers. */
    const val ANSWER_LABEL = "ruthless-v1"

    /** Label of the first line of what a live frame's signature covers. */
    const val LIVE_LABEL = "ruthless-v1-live"

    private val random = SecureRandom()
    private val nonceShape = Regex("[A-Za-z0-9_-]{16,64}")
    private val keys = ConcurrentHashMap<String, java.security.PublicKey>()

    /** A fresh nonce for one request: 16 random bytes in unpadded base64url (22 characters). */
    fun newNonce(): String {
        val bytes = ByteArray(16)
        random.nextBytes(bytes)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }

    fun isValidNonce(nonce: String): Boolean = nonceShape.matches(nonce)

    /** The bytes a signature covers: [label] and [lines] joined with LF, no trailing newline, as UTF-8. */
    fun signedBytes(label: String, lines: List<String>): ByteArray = (listOf(label) + lines).joinToString("\n").toByteArray(Charsets.UTF_8)

    /** True when [signature] is [publicKey]'s signature over [label] and [lines]. Anything malformed is false, never an exception. */
    fun verify(publicKey: String, signature: String, label: String, lines: List<String>): Boolean = verifyBytes(publicKey, signature, signedBytes(label, lines))

    /**
     * True when [signature] covers an HTTP answer: the request's [nonce], the [status] and the exact [body] bytes
     * (empty for 204 and 304). The body is not decoded, so what was signed is what is checked.
     */
    fun verifyAnswer(publicKey: String, signature: String?, nonce: String, status: Int, body: ByteArray): Boolean {
        if (signature == null) return false
        val head = "$ANSWER_LABEL\n$nonce\n$status\n".toByteArray(Charsets.UTF_8)
        return verifyBytes(publicKey, signature, head + body)
    }

    /**
     * Checks a live channel frame, `<signature>\n<json>`, for the connection whose upgrade request carried [nonce].
     * Returns the JSON text, or null when the frame is not signed by [publicKey] for this connection.
     */
    fun openFrame(publicKey: String, nonce: String, frame: String): String? {
        val cut = frame.indexOf('\n')
        if (cut <= 0) return null
        val json = frame.substring(cut + 1)
        return if (verify(publicKey, frame.substring(0, cut), LIVE_LABEL, listOf(nonce, json))) json else null
    }

    private fun verifyBytes(publicKey: String, signature: String, message: ByteArray): Boolean = try {
        if (keys.size > 16) keys.clear()
        val key = keys.getOrPut(publicKey) {
            KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(Base64.getDecoder().decode(publicKey.trim())))
        }
        Signature.getInstance("SHA256withECDSA").run {
            initVerify(key)
            update(message)
            verify(Base64.getDecoder().decode(signature.trim()))
        }
    } catch (e: java.security.GeneralSecurityException) {
        false
    } catch (e: IllegalArgumentException) {
        false
    }
}
