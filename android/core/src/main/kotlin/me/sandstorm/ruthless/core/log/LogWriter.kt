package me.sandstorm.ruthless.core.log

import kotlinx.serialization.json.JsonObject
import me.sandstorm.ruthless.core.model.LogEntry
import me.sandstorm.ruthless.core.model.LogUploadResult

/** The newest entry written. [seq] is 0 and [hash] is [GENESIS_HASH] before the first. */
data class LogHead(val seq: Long, val hash: String)

/**
 * Where entries wait for upload. Must be safe to call from several threads. The head has to survive
 * [deleteThrough], because the chain carries on after acknowledged entries are gone.
 */
interface LogStore {
    fun head(): LogHead
    /** Stores [entry] and makes it the head, in one atomic step. */
    fun append(entry: LogEntry)
    /** Oldest first. */
    fun pending(limit: Int): List<LogEntry>
    fun deleteThrough(seq: Long)
    /** Forgets every entry and the head, so the next entry is the first of a new chain. */
    fun clear()
    /** Makes [head] the head without an entry behind it. Only used on a store with no entries (see [LogWriter.adopt]). */
    fun setHead(head: LogHead)
}

const val UPLOAD_BATCH = 500

/**
 * Writes the hash chain (schema/LOGS.md). Time comes in as functions so tests don't need a clock, and so the
 * boot-relative clock of plan step 13 can replace the wall clock.
 */
class LogWriter(private val store: LogStore, private val nowMs: () -> Long, private val elapsedMs: () -> Long) {
    private val lock = Any()

    /** Throws [IllegalArgumentException] if [data] holds something the server could not hash the same way. */
    fun append(type: String, data: JsonObject = JsonObject(emptyMap())): LogEntry = synchronized(lock) {
        val head = store.head()
        val entry = buildEntry(head.seq + 1, nowMs(), elapsedMs(), type, data, head.hash)
        store.append(entry)
        entry
    }

    /**
     * Starts a new chain: the next entry is seq 1 after [GENESIS_HASH]. For a Guard that is paired as a new device, which
     * the server knows only from its first entry; carrying the old numbers over would read as entries missing.
     */
    fun reset() = synchronized(lock) { store.clear() }

    /** True while nothing was ever written to this chain: no head and nothing waiting. */
    fun isFresh(): Boolean = synchronized(lock) { store.head().seq == 0L && store.pending(1).isEmpty() }

    /**
     * Carries on a chain the server already holds for this device: the next entry is [head]`.seq + 1` after [head]`.hash`.
     * For a Guard that has switched to a server it keeps a chain for from now on (one chain per server, so each server
     * sees an unbroken run). Only a fresh chain can take it; returns whether it did.
     */
    fun adopt(head: LogHead): Boolean = synchronized(lock) {
        if (head.seq <= 0L || store.head().seq != 0L || store.pending(1).isNotEmpty()) return false
        store.setHead(head)
        true
    }

    /**
     * Sends everything pending through [send], a batch at a time, and drops what the server confirms.
     * Stops at the first exception from [send] (the rest stays queued). Returns the number of entries confirmed.
     */
    fun flush(send: (List<LogEntry>) -> LogUploadResult): Int {
        var confirmed = 0
        while (true) {
            val batch = store.pending(UPLOAD_BATCH)
            if (batch.isEmpty()) return confirmed
            val result = send(batch)
            val through = minOf(result.acceptedThroughSeq, batch.last().seq)
            if (through < batch.first().seq) return confirmed // No progress. Try again next time.
            store.deleteThrough(through)
            confirmed += batch.count { it.seq <= through }
            if (batch.size < UPLOAD_BATCH) return confirmed
        }
    }
}
