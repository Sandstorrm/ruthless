package me.sandstorm.ruthless.admin.pairing

import me.sandstorm.ruthless.admin.net.AdminJson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PairingPayloadTest {
    @Test
    fun `the pairing code is the JSON the Guard's scanner reads`() {
        // Same text as JSON.stringify({ ruthless: "pair", server, token }) in server-url.ts: this order, no spaces, slashes as they are.
        assertEquals("""{"ruthless":"pair","server":"http://10.0.0.32:3100","token":"t0k_en-1"}""", pairingPayload("http://10.0.0.32:3100", "t0k_en-1"))
    }

    @Test
    fun `the pairing code carries the server list and key only when there are several or one is known`() {
        // Same order as the Server's pairingPayload: ruthless, server, servers, key, token.
        assertEquals(
            """{"ruthless":"pair","server":"http://a:1","servers":["http://a:1","https://b"],"key":"KEY=","token":"t"}""",
            pairingPayload("http://a:1", "t", listOf("http://a:1", "https://b"), "KEY="),
        )
        assertEquals("""{"ruthless":"pair","server":"http://a:1","token":"t"}""", pairingPayload("http://a:1", "t", listOf("http://a:1"), null))
        assertEquals("""{"ruthless":"pair","server":"http://a:1","key":"K","token":"t"}""", pairingPayload("http://a:1", "t", emptyList(), "K"))
        assertEquals("""{"ruthless":"pair","server":"http://a:1","token":"t"}""", pairingPayload("http://a:1", "t", emptyList(), " "))
    }

    @Test
    fun `the server url setting gives the first address and the list`() {
        val s = AdminJson.decodeFromString(ServerUrlSetting.serializer(), """{"serverUrl":"http://a:1","serverUrls":["http://a:1","https://b"],"serverKey":"K"}""")
        assertEquals("http://a:1", s.primary)
        assertEquals(listOf("http://a:1", "https://b"), s.serverUrls)
        assertEquals("K", s.serverKey)
        assertEquals("http://x", AdminJson.decodeFromString(ServerUrlSetting.serializer(), """{"serverUrl":"http://x"}""").primary)
        assertNull(AdminJson.decodeFromString(ServerUrlSetting.serializer(), """{"serverUrl":null,"serverUrls":[]}""").primary)
    }

    @Test
    fun `the APK link is the server and the hosted path`() {
        assertEquals("https://r.example.com/v1/guard.apk", guardApkUrl("https://r.example.com"))
        assertEquals("http://host/base/v1/guard.apk", guardApkUrl("http://host/base"))
    }

    @Test
    fun `loopback addresses are told apart from reachable ones`() {
        assertTrue(isLoopback("http://localhost:3100"))
        assertTrue(isLoopback("http://app.localhost"))
        assertTrue(isLoopback("http://127.0.0.1:3100"))
        assertTrue(isLoopback("http://[::1]:3100"))
        assertFalse(isLoopback("http://10.0.0.32:3100"))
        assertFalse(isLoopback("https://ruthless.example.com"))
        assertFalse(isLoopback("not a url"))
    }

    @Test
    fun `account types are named and hidden ones explained`() {
        assertEquals("A new tablet. Ready to set up.", needText("new"))
        assertEquals("Google account is signed in. Remove it in Settings > Accounts, or factory reset, so the Guard can become Device Owner.", needText("accounts", listOf("com.google")))
        val two = needText("accounts", listOf("com.google", "com.facebook.auth.login"))
        assertTrue(two.startsWith("Google, Facebook accounts are signed in. Remove them"))
        assertTrue(two.contains("Settings hides an account"))
    }

    @Test
    fun `a Dock's tablets decode and only unpaired ones on online Docks are offered`() {
        val json = """{"docks":[
          {"id":"d1","name":"storm","online":true,"tablets":[
            {"dockId":"d1","serial":"A1","adbSerial":"x","state":"device","name":null,"model":"SM-X610","androidVersion":"16","batteryPercent":80,"charging":true,"accountTypes":null,"guardVersion":null,"busy":null,"need":"new","known":null,"firstSeenAt":1},
            {"dockId":"d1","serial":"B2","name":"Anna","need":"set_up","known":{"id":"dev","name":"Anna's Tablet","userId":"u"}}]},
          {"id":"d2","online":false,"tablets":[{"dockId":"d2","serial":"C3","need":"new"}]}]}"""
        val docks = AdminJson.decodeFromString(DockInfos.serializer(), json).docks
        val offered = unpairedTablets(docks)
        assertEquals(listOf("A1"), offered.map { it.serial })
        assertEquals("SM-X610", offered.single().displayName())
        assertNull(docks[0].tablets[1].model)
        assertEquals("Anna", docks[0].tablets[1].displayName())
    }

    @Test
    fun `a pairing token answer and the setup code answer decode`() {
        assertEquals(PairingToken("tok", 12L), AdminJson.decodeFromString(PairingToken.serializer(), """{"pairingToken":"tok","expiresAt":12}"""))
        assertEquals(SetupQr("{}", true), AdminJson.decodeFromString(SetupQr.serializer(), """{"payload":"{}","wifi":true}"""))
    }
}
