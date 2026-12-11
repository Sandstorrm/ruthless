package me.sandstorm.ruthless.core

import java.io.File
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Test

/** The cases of `schema/testvectors/version-name.json`, which the Server and the Dock check the same way. */
class VersionNameTest {
    @Test fun everyCaseOfTheSharedVectors() {
        val cases = Json.parseToJsonElement(File("../../schema/testvectors/version-name.json").readText()).jsonObject["cases"]!!.jsonArray
        assertEquals(true, cases.isNotEmpty())
        for (c in cases) {
            val o = c.jsonObject
            val releases = o["releases"]!!.jsonPrimitive.content
            val code = o["code"]!!.jsonPrimitive.content.toInt()
            assertEquals("releases \"$releases\", code $code", o["name"]!!.jsonPrimitive.content, VersionName.of(code, releases))
        }
    }
}
