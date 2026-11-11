package me.sandstorm.ruthless.core.log

import java.io.File
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import me.sandstorm.ruthless.core.api.GuardJson
import me.sandstorm.ruthless.core.model.LogEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

/** Checks the same vectors as server/src/lib/logs.test.ts, so the two sides compute identical hashes. */
class LogChainTest {
    private val vectors: JsonObject = Json.parseToJsonElement(File("../../schema/testvectors/log-chain.json").readText()).jsonObject

    @Test fun genesisIsSixtyFourZeros() {
        assertEquals(vectors.getValue("genesis").jsonPrimitive.content, GENESIS_HASH)
    }

    @Test fun canonicalFormMatchesTheVectors() {
        for (c in vectors.getValue("canonical").jsonArray) {
            val o = c.jsonObject
            assertEquals(o.getValue("name").jsonPrimitive.content, o.getValue("canonical").jsonPrimitive.content, canonicalJson(o.getValue("data")))
        }
    }

    @Test fun hashesMatchTheVectors() {
        var prev = GENESIS_HASH
        for (e in vectors.getValue("chain").jsonArray) {
            val entry = GuardJson.decodeFromJsonElement(LogEntry.serializer(), e)
            assertEquals(prev, entry.prevHash)
            assertEquals("seq ${entry.seq}", entry.hash, entry.computeHash())
            prev = entry.hash
        }
    }

    @Test fun buildEntryChains() {
        val a = buildEntry(1, 1000, 5, "boot", buildJsonObject { put("bootCount", 3) }, GENESIS_HASH)
        val b = buildEntry(2, 2000, null, "screen_on", JsonObject(emptyMap()), a.hash)
        assertEquals(a.hash, b.prevHash)
        assertEquals(b.hash, b.computeHash())
    }

    @Test fun refusesWhatTheServerCouldNotReproduce() {
        assertThrows(IllegalArgumentException::class.java) { canonicalJson(JsonPrimitive(1.5)) }
        assertThrows(IllegalArgumentException::class.java) { canonicalJson(JsonPrimitive(1e3)) }
        assertThrows(IllegalArgumentException::class.java) { canonicalJson(JsonPrimitive(9_007_199_254_740_992L)) }
    }

    @Test fun nestedStructuresAreSorted() {
        val data = buildJsonObject { put("b", JsonArray(listOf(JsonPrimitive(2), JsonPrimitive("x")))); put("a", true) }
        assertEquals("""{"a":true,"b":[2,"x"]}""", canonicalJson(data))
    }
}
