package me.sandstorm.ruthless.guard

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.os.SystemClock
import android.util.Log
import java.security.MessageDigest
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import me.sandstorm.ruthless.core.api.GuardJson
import me.sandstorm.ruthless.core.log.GENESIS_HASH
import me.sandstorm.ruthless.core.log.LogHead
import me.sandstorm.ruthless.core.log.LogStore
import me.sandstorm.ruthless.core.log.LogWriter
import me.sandstorm.ruthless.core.model.LogEntry

private const val TAG = "GuardEventLog"

/** More than this many unsent entries and the oldest go, which the server then sees as a gap. About two months of heartbeats. */
private const val MAX_QUEUED = 100_000L
private const val TRIM_BATCH = 1_000L

/**
 * The queue of log entries waiting for upload, in a small SQLite database in device-protected storage so it works
 * from boot. The chain head sits in its own row and survives deletes.
 */
class SqliteLogStore(context: Context, name: String = "events.db") : LogStore {
    private val db: SQLiteDatabase = Helper(
        if (context.isDeviceProtectedStorage) context else context.createDeviceProtectedStorageContext(), name,
    ).writableDatabase

    override fun head(): LogHead = db.rawQuery("SELECT seq, hash FROM head WHERE id = 1", null).use {
        if (it.moveToFirst()) LogHead(it.getLong(0), it.getString(1)) else LogHead(0, GENESIS_HASH)
    }

    override fun append(entry: LogEntry) {
        db.beginTransaction()
        try {
            db.insertOrThrow("entries", null, ContentValues().apply {
                put("seq", entry.seq); put("ts", entry.ts); put("boot", entry.bootElapsedMs); put("type", entry.type)
                put("data", GuardJson.encodeToString(JsonObject.serializer(), entry.data))
                put("prev_hash", entry.prevHash); put("hash", entry.hash)
            })
            db.execSQL("INSERT OR REPLACE INTO head (id, seq, hash) VALUES (1, ?, ?)", arrayOf<Any?>(entry.seq, entry.hash))
            val oldest = db.rawQuery("SELECT MIN(seq) FROM entries", null).use { if (it.moveToFirst()) it.getLong(0) else entry.seq }
            if (entry.seq - oldest >= MAX_QUEUED) {
                Log.w(TAG, "Queue is full, dropping the oldest $TRIM_BATCH entries")
                db.execSQL("DELETE FROM entries WHERE seq < ?", arrayOf<Any?>(oldest + TRIM_BATCH))
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    override fun pending(limit: Int): List<LogEntry> =
        db.rawQuery("SELECT seq, ts, boot, type, data, prev_hash, hash FROM entries ORDER BY seq LIMIT ?", arrayOf(limit.toString())).use { c ->
            buildList {
                while (c.moveToNext()) {
                    add(LogEntry(
                        seq = c.getLong(0), ts = c.getLong(1), bootElapsedMs = if (c.isNull(2)) null else c.getLong(2), type = c.getString(3),
                        data = GuardJson.decodeFromString(JsonObject.serializer(), c.getString(4)), prevHash = c.getString(5), hash = c.getString(6),
                    ))
                }
            }
        }

    override fun deleteThrough(seq: Long) {
        db.execSQL("DELETE FROM entries WHERE seq <= ?", arrayOf<Any?>(seq))
    }

    override fun setHead(head: LogHead) {
        db.execSQL("INSERT OR REPLACE INTO head (id, seq, hash) VALUES (1, ?, ?)", arrayOf<Any?>(head.seq, head.hash))
    }

    override fun clear() {
        db.beginTransaction()
        try {
            db.execSQL("DELETE FROM entries")
            db.execSQL("DELETE FROM head")
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    private class Helper(context: Context, name: String) : SQLiteOpenHelper(context, name, null, 1) {
        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL("CREATE TABLE entries (seq INTEGER PRIMARY KEY, ts INTEGER NOT NULL, boot INTEGER, type TEXT NOT NULL, data TEXT NOT NULL, prev_hash TEXT NOT NULL, hash TEXT NOT NULL)")
            db.execSQL("CREATE TABLE head (id INTEGER PRIMARY KEY, seq INTEGER NOT NULL, hash TEXT NOT NULL)")
        }

        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
    }
}

/**
 * The Guard's log, one chain per Server it has talked to. A tablet that moves between Servers (the dev one and the real
 * one, by whichever Dock it is plugged into) keeps each Server's chain unbroken: entries go to the chain of the Server the
 * Guard is paired with at the time, and coming back to a Server resumes where that Server's chain left off. Every module
 * writes through [record].
 */
object EventLog {
    private val writers = HashMap<String, LogWriter>()

    /** The log of the Server the Guard is paired with now. */
    fun get(context: Context): LogWriter = synchronized(this) {
        val app = context.applicationContext
        val name = databaseName(GuardStore(app), GuardStore(app).pairing?.serverUrl)
        // Entries are stamped with the trusted clock, so a clock set back offline does not put them out of order.
        writers.getOrPut(name) { LogWriter(SqliteLogStore(app, name), { GuardClock.now(app) }, SystemClock::elapsedRealtime) }
    }

    /**
     * The first Server the Guard logs for keeps the original `events.db`, so a Guard updated from before this existed
     * carries on its chain; every other Server gets a file of its own.
     */
    internal fun databaseName(store: GuardStore, server: String?): String {
        if (server == null) return "events.db"
        val owner = store.legacyLogServer ?: server.also { store.legacyLogServer = it }
        if (owner == server) return "events.db"
        val hash = MessageDigest.getInstance("SHA-256").digest(server.toByteArray()).take(6).joinToString("") { "%02x".format(it) }
        return "events-$hash.db"
    }

    /**
     * Writes an entry and never throws: a logging fault must not take down enforcement.
     * [data] values may be String, Boolean, Int, Long or null.
     */
    fun record(context: Context, type: String, vararg data: Pair<String, Any?>) {
        try {
            get(context).append(type, jsonOf(*data))
        } catch (e: RuntimeException) {
            Log.e(TAG, "Could not log $type", e)
        }
    }
}

fun jsonOf(vararg pairs: Pair<String, Any?>): JsonObject = JsonObject(pairs.associate { (k, v) -> k to jsonValue(v) })

private fun jsonValue(v: Any?): JsonElement = when (v) {
    null -> JsonNull
    is String -> JsonPrimitive(v)
    is Boolean -> JsonPrimitive(v)
    is Int -> JsonPrimitive(v)
    is Long -> JsonPrimitive(v)
    is Collection<*> -> JsonArray(v.map(::jsonValue))
    else -> throw IllegalArgumentException("Unsupported log value ${v.javaClass}")
}
