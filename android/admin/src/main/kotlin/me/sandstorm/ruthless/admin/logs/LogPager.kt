package me.sandstorm.ruthless.admin.logs

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import me.sandstorm.ruthless.admin.ui.readable

/**
 * The entries of the Logs list: the first page, then older pages as the list is scrolled (endless paging), and a reload
 * of the first page when the Server says something changed, which keeps what was paged in below it.
 * [fetch] runs `GET /api/admin/logs` with the query it is given. Every call takes the lock, and an answer that arrives
 * after [start] chose another filter is dropped, so a slow request never puts old entries under new filters.
 */
class LogPager(
    private val fetch: suspend (Map<String, String?>) -> List<LogRow>,
    private val now: () -> Long = System::currentTimeMillis,
) {
    var filter by mutableStateOf(LogFilter())
        private set
    var entries by mutableStateOf<List<LogRow>>(emptyList())
        private set

    /** Older entries exist beyond the last one loaded. */
    var more by mutableStateOf(false)
        private set

    /** The first page is loading and there is nothing to show yet. */
    var loading by mutableStateOf(true)
        private set

    /** The first page could not be read (and nothing is shown): the reason. */
    var failure by mutableStateOf<String?>(null)
        private set
    var loadingMore by mutableStateOf(false)
        private set

    /** The next page could not be read: the reason. The list shows Try again instead of asking again by itself. */
    var moreFailure by mutableStateOf<String?>(null)
        private set

    private val lock = Mutex()
    private var generation = 0

    /** Shows [filter]'s first page. Call it when the screen opens and whenever the filter changes. */
    suspend fun start(filter: LogFilter) {
        val gen = ++generation
        this.filter = filter
        entries = emptyList()
        more = false
        loading = true
        failure = null
        moreFailure = null
        loadingMore = false
        lock.withLock {
            if (gen != generation) return
            try {
                val page = fetch(filter.query(now(), PAGE + 1))
                if (gen != generation) return
                entries = page.take(PAGE)
                more = page.size > PAGE
            } catch (e: CancellationException) {
                throw e
            } catch (e: IOException) {
                if (gen == generation) failure = e.readable()
            }
            if (gen == generation) loading = false
        }
    }

    /**
     * Reads the first page again (pull to refresh, or a change on the Server). New entries appear on top, the older ones
     * already loaded stay. Returns null, or why it failed; the list keeps what it has.
     */
    suspend fun refresh(): String? {
        val gen = generation
        if (loading && entries.isEmpty()) return null
        return lock.withLock {
            if (gen != generation) return null
            val at = now()
            try {
                val page = fetch(filter.query(at, PAGE + 1))
                if (gen != generation) return null
                val merged = mergeFirstPage(entries, more, page.take(PAGE), page.size > PAGE, filter.range.since(at))
                entries = merged.entries
                more = merged.more
                failure = null
                null
            } catch (e: CancellationException) {
                throw e
            } catch (e: IOException) {
                if (gen == generation) e.readable() else null
            }
        }
    }

    /** Reads the page after the last entry. Does nothing while one is coming or when there are no older ones. */
    suspend fun loadMore() {
        val gen = generation
        if (!more || loading || loadingMore) return
        loadingMore = true
        moreFailure = null
        try {
            lock.withLock {
                if (gen != generation || !more) return
                val last = entries.lastOrNull() ?: return
                try {
                    val page = fetch(filter.query(now(), PAGE + 1, last.cursor))
                    if (gen != generation) return
                    val known = entries.mapTo(HashSet()) { it.key }
                    entries = entries + page.take(PAGE).filter { it.key !in known }
                    more = page.size > PAGE
                } catch (e: CancellationException) {
                    throw e
                } catch (e: IOException) {
                    if (gen == generation) moreFailure = e.readable()
                }
            }
        } finally {
            if (gen == generation) loadingMore = false
        }
    }

    /** Asks for the failed page again. */
    suspend fun retryMore() {
        moreFailure = null
        loadMore()
    }
}
