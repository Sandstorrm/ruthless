package me.sandstorm.ruthless.admin.logs

import java.io.File
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The cases of `schema/testvectors/log-format.json`, made by the panel's `describeEvent` (`server/src/lib/log-format.ts`,
 * checked against the same file by `log-format.vectors.test.ts`). The Kotlin port has to read every case the same way.
 */
class LogFormatVectorsTest {
    private val cases = Json.parseToJsonElement(File("../../schema/testvectors/log-format.json").readText()).jsonObject["cases"]!!.jsonArray
    private val app = { pkg: String -> if (pkg == "com.duolingo") "Duolingo" else pkg }

    @Test
    fun readsEveryCaseLikeThePanel() {
        assertTrue(cases.size > 100)
        val wrong = mutableListOf<String>()
        for (c in cases) {
            val o = c.jsonObject
            val type = o["type"]!!.jsonPrimitive.content
            val data = o["data"]!!.jsonObject
            val want = o["expected"]!!.jsonObject
            val got = describeEvent(type, data, app)
            val tone = when (got.tone) { EventTone.Info -> "info"; EventTone.Bad -> "bad"; EventTone.Quiet -> "quiet" }
            val expected = listOf(want["label"]!!.jsonPrimitive.content, want["summary"]!!.jsonPrimitive.content, want["tone"]!!.jsonPrimitive.content)
            if (listOf(got.label, got.summary, tone) != expected) wrong += "$type $data\n   want $expected\n   got  ${listOf(got.label, got.summary, tone)}"
        }
        assertEquals("Cases that read differently:\n" + wrong.joinToString("\n"), 0, wrong.size)
    }

    @Test
    fun coversEveryEventTypeTheFilterLists() {
        val covered = cases.map { it.jsonObject["type"]!!.jsonPrimitive.content }.toSet()
        assertEquals(emptyList<String>(), EVENT_TYPES.filter { it !in covered })
    }
}
