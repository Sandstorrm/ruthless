package me.sandstorm.ruthless.guard

import android.content.Context
import android.net.ConnectivityManager
import android.util.Log
import java.io.IOException
import me.sandstorm.ruthless.core.api.GuardApi
import me.sandstorm.ruthless.core.api.ServerIdentityException
import me.sandstorm.ruthless.core.api.ServerSet
import me.sandstorm.ruthless.core.api.ServerTrust

private const val TAG = "GuardServers"

/**
 * The one [ServerSet] of this process: the pairing's addresses and pinned key (schema/IDENTITY.md), with what has been checked
 * and what has failed remembered across calls. Everything that talks to the Server goes through [of] (or [fresh], for a pairing
 * that is not the stored one yet).
 *
 * A Guard with no key pins the one its Server proves itself with on the first authenticated call that succeeds (trust on
 * first use); that is stored here, in the pairing, and logged as `server_pinned`.
 */
object GuardServers {
    private var shared: ServerSet? = null

    /** The set for the stored pairing, or null when not paired. It follows changes of the stored addresses and key. */
    @Synchronized
    fun of(context: Context): ServerSet? {
        val app = context.applicationContext
        val p = GuardStore(app).pairing ?: return null
        val set = shared ?: build(app, p.addresses, p.serverKey).also { shared = it }
        set.setAddresses(p.addresses)
        set.trust.pin(p.serverKey)
        return set
    }

    /** A set for [addresses] and [key] that nothing is stored for: a pairing or rotation being tried, or an old pairing's last upload. */
    fun fresh(context: Context, addresses: List<String>, key: String?): ServerSet {
        return ServerSet(addresses, ServerTrust(key, networkId(context.applicationContext)))
    }

    /** The hello check for one address against [key] (unpinned: that the address is at least consistent). Null when it passes, else why not. Blocking. */
    fun check(context: Context, address: String, key: String?): String? = try {
        GuardApi(address, null, ServerTrust(key, networkId(context.applicationContext))).verifyServer()
        null
    } catch (e: ServerIdentityException) {
        "that is not this tablet's Server"
    } catch (e: IOException) {
        e.message ?: e.javaClass.simpleName
    }

    private fun build(app: Context, addresses: List<String>, key: String?): ServerSet {
        val trust = ServerTrust(key, networkId(app))
        trust.onLearned = { learned -> pin(app, learned) }
        return ServerSet(addresses, trust).also {
            it.onIdentityFailed = { address, reason -> noteFailure(app, address, reason) }
            it.onWorked = ::noteWorked
        }
    }

    /** The active network's handle, so a check made on one network is not carried to another. */
    private fun networkId(app: Context): () -> Long? {
        val cm = app.getSystemService(ConnectivityManager::class.java)
        return { cm?.activeNetwork?.networkHandle }
    }

    /** Keeps [key] in the pairing when it has none yet. A key already there is never replaced from the network. */
    private fun pin(app: Context, key: String) {
        val store = GuardStore(app)
        val p = store.pairing ?: return
        if (p.serverKey != null) return
        store.pairing = p.copy(serverKey = key)
        Log.i(TAG, "Pinned the Server's key")
        EventLog.record(app, "server_pinned")
    }

    private val reported = HashSet<String>()

    /** Writes `server_check_failed` when [address] fails the identity check, once until it has worked again, so a captive portal does not fill the log. */
    @Synchronized
    fun noteFailure(context: Context, address: String, reason: String?) {
        if (!reported.add(address)) return
        EventLog.record(context, "server_check_failed", "address" to address, "reason" to reason)
    }

    @Synchronized
    fun noteWorked(address: String) {
        reported.remove(address)
    }
}
