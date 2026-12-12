package me.sandstorm.ruthless.core.api

import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

/** What a call returned and the address that answered it. */
data class Served<T>(val address: String, val value: T)

/** An address as stored and compared: no surrounding space, no trailing slash. Blank stays blank. */
fun cleanAddress(address: String): String = address.trim().trimEnd('/')

/** [addresses] cleaned, blanks dropped, repeats removed, order kept. */
fun cleanAddresses(addresses: List<String>): List<String> = addresses.map(::cleanAddress).filter { it.isNotEmpty() }.distinct()

/** How long an address that failed is tried last (schema/IDENTITY.md, "Addresses"). */
const val FAILED_LAST_MS = 60_000L

/** The connect timeout of every address but the last one tried. The last one gets [LAST_CONNECT_TIMEOUT_MS]. */
const val CONNECT_TIMEOUT_MS = 4_000
const val LAST_CONNECT_TIMEOUT_MS = 8_000

/**
 * The Server's ordered list of addresses (schema/IDENTITY.md, "Addresses"). [call] tries them in order and uses the first
 * that answers and passes the identity check ([GuardApi.verifyServer], and every answer's signature when [trust] holds a key).
 * An address that failed in the last [FAILED_LAST_MS] is tried last. A status the Server answered with ([ApiException]) is an
 * answer, so it ends the search; only [IOException]s move on to the next address.
 *
 * One of these is meant to live as long as the pairing so [trust] and the failures it remembers carry across calls.
 */
class ServerSet(addresses: List<String>, val trust: ServerTrust = ServerTrust(), private val now: () -> Long = { System.nanoTime() / 1_000_000 }) {
    @Volatile var addresses: List<String> = cleanAddresses(addresses)
        private set

    private val failedAt = ConcurrentHashMap<String, Long>()

    /** Told when an address answered but failed the identity check ([ServerIdentityException]). */
    @Volatile var onIdentityFailed: ((address: String, reason: String?) -> Unit)? = null

    /** Told when an address got a call through. */
    @Volatile var onWorked: ((address: String) -> Unit)? = null

    /** Replaces the list. What was learned about an address that stays is kept. */
    fun setAddresses(list: List<String>) {
        addresses = cleanAddresses(list)
    }

    /** The order to try now: the configured order, except that addresses that failed within [FAILED_LAST_MS] come last (in their order). */
    fun order(): List<String> {
        val t = now()
        val (recent, rest) = addresses.partition { a -> failedAt[a]?.let { t - it in 0 until FAILED_LAST_MS } == true }
        return rest + recent
    }

    fun markFailed(address: String) { failedAt[address] = now() }

    fun markWorked(address: String) { failedAt.remove(address) }

    /** The connect timeout for the address at [index] of [count] tried. */
    fun connectTimeoutMs(index: Int, count: Int): Int = if (index < count - 1) CONNECT_TIMEOUT_MS else LAST_CONNECT_TIMEOUT_MS

    /**
     * Runs [block] on a client for each address in turn until one gets through, and says which. [token] is the device token
     * (null for pairing). Throws the [ApiException] of the first Server that answered with an error status, or an
     * [IOException] naming every address when none could be used. [block] may run more than once, so it must be safe to repeat.
     */
    fun <T> call(token: String?, block: (GuardApi) -> T): Served<T> {
        val tried = order()
        if (tried.isEmpty()) throw IOException("No Server address is set")
        val problems = ArrayList<String>()
        var last: IOException? = null
        tried.forEachIndexed { i, address ->
            try {
                val value = block(GuardApi(address, token, trust, connectTimeoutMs(i, tried.size)))
                markWorked(address)
                onWorked?.invoke(address)
                return Served(address, value)
            } catch (e: ApiException) {
                markWorked(address)
                onWorked?.invoke(address)
                throw e
            } catch (e: IOException) {
                markFailed(address)
                if (e is ServerIdentityException) onIdentityFailed?.invoke(address, e.message)
                problems += "$address (${e.message ?: e.javaClass.simpleName})"
                last = e
            }
        }
        // One address keeps its own message: callers show it.
        if (tried.size == 1) throw last!!
        throw IOException("No Server address answered: ${problems.joinToString("; ")}", last)
    }
}
