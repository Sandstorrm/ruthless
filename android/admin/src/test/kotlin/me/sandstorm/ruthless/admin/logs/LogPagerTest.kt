package me.sandstorm.ruthless.admin.logs

import java.io.IOException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LogPagerTest {
    /** A fake Server with [total] entries, newest first (ts and seq 1000 down), that answers the way `GET /api/admin/logs` does. */
    private class Fake(var total: Int) {
        val queries = mutableListOf<Map<String, String?>>()
        var fail: IOException? = null

        fun all() = (total downTo 1).map { LogRow("d1", "Tab", "u1", it.toLong(), it * 1000L, "boot") }

        suspend fun fetch(q: Map<String, String?>): List<LogRow> {
            queries += q
            fail?.let { throw it }
            val after = q["cursor"]
            val rows = all().filter { after == null || compareListing(it, all().first { r -> r.cursor == after }) > 0 }
            return rows.take(q["limit"]!!.toInt())
        }
    }

    @Test
    fun loadsAPageAndKnowsThereAreOlderOnes() = runBlocking {
        val server = Fake(250)
        val pager = LogPager(server::fetch)
        pager.start(LogFilter(userId = "u1"))
        assertEquals(100, pager.entries.size)
        assertTrue(pager.more)
        assertFalse(pager.loading)
        assertEquals("101", server.queries.single()["limit"])
        assertEquals("u1", server.queries.single()["userId"])
    }

    @Test
    fun pagesOnWithTheCursorOfTheLastEntryUntilTheEnd() = runBlocking {
        val server = Fake(250)
        val pager = LogPager(server::fetch)
        pager.start(LogFilter())
        pager.loadMore()
        assertEquals(200, pager.entries.size)
        assertEquals("151000.151.d1", server.queries[1]["cursor"])
        assertTrue(pager.more)
        pager.loadMore()
        assertEquals(250, pager.entries.size)
        assertFalse(pager.more)
        assertEquals(250, pager.entries.map { it.key }.toSet().size)
        pager.loadMore() // Nothing left: no request.
        assertEquals(3, server.queries.size)
    }

    @Test
    fun aFailedFirstPageIsReportedAndAFailedLaterPageKeepsTheList() = runBlocking {
        val server = Fake(250)
        server.fail = IOException("Could not reach the Server")
        val pager = LogPager(server::fetch)
        pager.start(LogFilter())
        assertEquals("Could not reach the Server", pager.failure)
        assertTrue(pager.entries.isEmpty())
        assertFalse(pager.loading)

        server.fail = null
        assertNull(pager.refresh()) // A later change recovers it.
        assertNull(pager.failure)
        assertEquals(100, pager.entries.size)

        server.fail = IOException("down")
        pager.loadMore()
        assertEquals("down", pager.moreFailure)
        assertEquals(100, pager.entries.size)
        server.fail = null
        pager.retryMore()
        assertNull(pager.moreFailure)
        assertEquals(200, pager.entries.size)
    }

    @Test
    fun aReloadPutsNewEntriesOnTopAndKeepsTheRest() = runBlocking {
        val server = Fake(250)
        val pager = LogPager(server::fetch)
        pager.start(LogFilter())
        pager.loadMore()
        server.total = 253
        assertNull(pager.refresh())
        assertEquals(203, pager.entries.size)
        assertEquals(253L, pager.entries.first().seq)
        assertEquals(1, pager.entries.count { it.seq == 253L })
        assertTrue(pager.more)
    }

    @Test
    fun aFailedReloadKeepsTheListAndSaysWhy() = runBlocking {
        val server = Fake(5)
        val pager = LogPager(server::fetch)
        pager.start(LogFilter())
        server.fail = IOException("Could not reach the Server")
        assertNotNull(pager.refresh())
        assertEquals(5, pager.entries.size)
        assertFalse(pager.more)
    }

    @Test
    fun startingAgainWithAnotherFilterClearsTheOldEntries() = runBlocking {
        val server = Fake(3)
        val pager = LogPager(server::fetch)
        pager.start(LogFilter())
        server.total = 1
        pager.start(LogFilter(type = "tamper"))
        assertEquals(1, pager.entries.size)
        assertEquals("tamper", server.queries.last()["type"])
        assertEquals("tamper", pager.filter.type)
    }
}
