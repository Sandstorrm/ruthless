package me.sandstorm.ruthless.core.api

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.security.KeyPairGenerator
import java.security.KeyPair
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.util.Base64
import java.util.concurrent.CopyOnWriteArrayList

fun newKeyPair(): KeyPair = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()

fun KeyPair.publicBase64(): String = Base64.getEncoder().encodeToString(public.encoded)

fun KeyPair.sign(label: String, lines: List<String>): String =
    Base64.getEncoder().encodeToString(Signature.getInstance("SHA256withECDSA").run {
        initSign(private)
        update(ServerIdentity.signedBytes(label, lines))
        sign()
    })

/** What the fake Server saw of one request. */
data class Seen(val method: String, val path: String, val authorization: String?, val nonce: String?)

/**
 * A Server on a free local port for the client tests. It signs its answers with [keys] the way schema/IDENTITY.md says,
 * and records every request, so a test can check that no token reached it. [reply] decides non-hello answers.
 */
class FakeServer(
    val keys: KeyPair = newKeyPair(),
    /** Whether answers carry a signature at all. */
    var signs: Boolean = true,
    /** The key `/v1/hello` reports, when it is not the one that signs. */
    var reportedKey: String? = null,
    /** Answers `/v1/hello` with 404, like a Server from before identity. */
    var noHello: Boolean = false,
    var reply: (Seen) -> Pair<Int, String> = { Seen -> 204 to "" },
) {
    private val http = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
    val seen = CopyOnWriteArrayList<Seen>()
    val url: String get() = "http://127.0.0.1:${http.address.port}"
    val key: String get() = keys.publicBase64()

    init {
        http.createContext("/") { ex -> answer(ex) }
        http.start()
    }

    fun stop() = http.stop(0)

    /** Requests that carried a token. */
    val withToken: List<Seen> get() = seen.filter { it.authorization != null }

    private fun answer(ex: HttpExchange) {
        val s = Seen(ex.requestMethod, ex.requestURI.toString(), ex.requestHeaders.getFirst("Authorization"), ex.requestHeaders.getFirst(ServerIdentity.NONCE_HEADER))
        seen += s
        ex.requestBody.readBytes()
        val (status, body) = when {
            s.path == "/v1/hello" && noHello -> 404 to ""
            s.path == "/v1/hello" -> 200 to """{"serverKey":"${reportedKey ?: key}","version":81}"""
            else -> reply(s)
        }
        if (signs && s.nonce != null) ex.responseHeaders.add(ServerIdentity.SIGNATURE_HEADER, keys.sign(ServerIdentity.ANSWER_LABEL, listOf(s.nonce, status.toString(), body)))
        val bytes = body.toByteArray(Charsets.UTF_8)
        ex.responseHeaders.add("Content-Type", "application/json")
        ex.sendResponseHeaders(status, if (bytes.isEmpty() || status == 204 || status == 304) -1 else bytes.size.toLong())
        if (bytes.isNotEmpty() && status != 204 && status != 304) ex.responseBody.use { it.write(bytes) } else ex.close()
    }
}
