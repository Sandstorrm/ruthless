package me.sandstorm.ruthless.core.log

import java.io.IOException
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import me.sandstorm.ruthless.core.model.LogEntry
import me.sandstorm.ruthless.core.model.LogUploadResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class MemoryLogStore : LogStore {
    val rows = ArrayList<LogEntry>()
    private var head = LogHead(0, GENESIS_HASH)
    @Synchronized override fun head() = head
    @Synchronized override fun append(entry: LogEntry) { rows.add(entry); head = LogHead(entry.seq, entry.hash) }
    @Synchronized override fun pending(limit: Int) = rows.take(limit)
    @Synchronized override fun deleteThrough(seq: Long) { rows.removeAll { it.seq <= seq } }
    @Synchronized override fun clear() { rows.clear(); head = LogHead(0, GENESIS_HASH) }
    @Synchronized override fun setHead(head: LogHead) { this.head = head }
}

class LogWriterTest {
    private var now = 1_000L
    private val store = MemoryLogStore()
    private val writer = LogWriter(store, { now++ }, { 50L })

    private fun accept(batch: List<LogEntry>) = LogUploadResult(batch.last().seq, emptyList())

    @Test fun aFreshChainCarriesOnTheChainAServerHolds() {
        assertTrue(writer.isFresh())
        assertTrue(writer.adopt(LogHead(40, "ab".repeat(32))))
        val e = writer.append("token_rotated")
        assertEquals(41L, e.seq)
        assertEquals("ab".repeat(32), e.prevHash)
        assertEquals(e.hash, e.computeHash())
        assertFalse(writer.isFresh())
    }

    @Test fun aChainThatHasEntriesOrNothingToCarryOnFromKeepsItself() {
        assertFalse(writer.adopt(LogHead(0, GENESIS_HASH))) // The server holds nothing: start at 1.
        writer.append("boot")
        assertFalse(writer.adopt(LogHead(40, "ab".repeat(32))))
        assertEquals(1L, store.head().seq)
    }

    @Test fun entriesFormAChain() {
        val a = writer.append("boot", buildJsonObject { put("bootCount", 4) })
        val b = writer.append("screen_on")
        val c = writer.append("screen_off")
        assertEquals(listOf(1L, 2L, 3L), listOf(a, b, c).map { it.seq })
        assertEquals(GENESIS_HASH, a.prevHash)
        assertEquals(a.hash, b.prevHash)
        assertEquals(b.hash, c.prevHash)
        for (e in listOf(a, b, c)) assertEquals(e.hash, e.computeHash())
        assertEquals(50L, a.bootElapsedMs)
    }

    @Test fun flushSendsInBatchesAndDropsConfirmedEntries() {
        repeat(1_200) { writer.append("heartbeat") }
        val sizes = ArrayList<Int>()
        val n = writer.flush { sizes.add(it.size); accept(it) }
        assertEquals(1_200, n)
        assertEquals(listOf(500, 500, 200), sizes)
        assertTrue(store.rows.isEmpty())
    }

    @Test fun theChainContinuesAfterEntriesAreDropped() {
        val a = writer.append("boot")
        writer.flush { accept(it) }
        val b = writer.append("screen_on")
        assertEquals(2L, b.seq)
        assertEquals(a.hash, b.prevHash)
    }

    @Test fun aFailedUploadKeepsEverything() {
        repeat(3) { writer.append("heartbeat") }
        assertThrows(IOException::class.java) { writer.flush { throw IOException("offline") } }
        assertEquals(3, store.rows.size)
    }

    @Test fun onlyWhatTheServerConfirmsIsDropped() {
        repeat(5) { writer.append("heartbeat") }
        writer.flush { LogUploadResult(2, emptyList()) }
        assertEquals(listOf(3L, 4L, 5L), store.rows.map { it.seq })
    }

    @Test fun stopsWhenTheServerMakesNoProgress() {
        repeat(600) { writer.append("heartbeat") }
        var calls = 0
        val n = writer.flush { calls++; LogUploadResult(0, emptyList()) }
        assertEquals(0, n)
        assertEquals(1, calls)
        assertEquals(600, store.rows.size)
    }

    @Test fun resetStartsANewChain() {
        repeat(3) { writer.append("heartbeat") }
        writer.reset()
        val first = writer.append("setup")
        assertEquals(1L, first.seq)
        assertEquals(GENESIS_HASH, first.prevHash)
        assertEquals(listOf(1L), store.rows.map { it.seq })
    }

    @Test fun refusesBadDataWithoutAdvancingTheChain() {
        assertThrows(IllegalArgumentException::class.java) { writer.append("x", buildJsonObject { put("f", 1.5) }) }
        assertEquals(1L, writer.append("x", JsonObject(emptyMap())).seq)
    }
}
