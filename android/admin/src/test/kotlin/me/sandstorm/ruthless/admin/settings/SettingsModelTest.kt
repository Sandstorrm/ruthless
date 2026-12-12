package me.sandstorm.ruthless.admin.settings

import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import me.sandstorm.ruthless.admin.net.AdminJson
import me.sandstorm.ruthless.admin.versionLabel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsModelTest {
    // ---- Server URL ----
    @Test fun serverUrlIsCleanedLikeTheServerDoesIt() {
        assertEquals("http://192.168.1.10:3010", ServerUrlRules.parse(" http://192.168.1.10:3010/ "))
        assertEquals("https://panel.example.com/ruthless", ServerUrlRules.parse("https://Panel.Example.com/ruthless//"))
        assertEquals("http://host", ServerUrlRules.parse("http://host:80"))
        assertEquals("https://host", ServerUrlRules.parse("https://host:443/"))
    }

    @Test fun serverUrlRefusesWhatTabletsCannotUse() {
        assertNull(ServerUrlRules.parse(""))
        assertNull(ServerUrlRules.parse("192.168.1.10:3010"))
        assertNull(ServerUrlRules.parse("ftp://host"))
        assertNull(ServerUrlRules.parse("http://user:pw@host"))
        assertNull(ServerUrlRules.parse("http://host?x=1"))
        assertNull(ServerUrlRules.parse("http://host#top"))
        assertNull(ServerUrlRules.parse("not a url"))
    }

    @Test fun loopbackAddressesAreSpottedAndOthersAreNot() {
        assertTrue(ServerUrlRules.isLoopback("http://localhost:3010"))
        assertTrue(ServerUrlRules.isLoopback("http://app.localhost"))
        assertTrue(ServerUrlRules.isLoopback("http://127.0.0.1:3010"))
        assertTrue(ServerUrlRules.isLoopback("http://[::1]:3010"))
        assertFalse(ServerUrlRules.isLoopback("http://192.168.1.10:3010"))
        assertFalse(ServerUrlRules.isLoopback("https://ruthless.example.com"))
    }

    // ---- Server URL list ----
    @Test fun addressLabelsAreServerUrlAloneAndNumberedWhenThereAreSeveral() {
        assertEquals("Server URL", ServerUrlList.label(0, 1))
        assertEquals("Server URL 1", ServerUrlList.label(0, 2))
        assertEquals("Server URL 3", ServerUrlList.label(2, 3))
    }

    @Test fun addressesMoveUpAndDownAndStayInTheList() {
        val l = listOf("a", "b", "c")
        assertEquals(listOf("b", "a", "c"), ServerUrlList.move(l, 1, -1))
        assertEquals(listOf("a", "c", "b"), ServerUrlList.move(l, 1, 1))
        assertEquals(l, ServerUrlList.move(l, 0, -1))
        assertEquals(l, ServerUrlList.move(l, 2, 1))
        assertEquals(l, ServerUrlList.move(l, 5, 1))
        assertEquals(listOf("a", "c"), ServerUrlList.remove(l, 1))
    }

    @Test fun savingCleansEachEntryKeepsOrderAndDropsBlanks() {
        val r = ServerUrlList.check(listOf(" http://192.168.1.10:3010/ ", "", "https://Panel.Example.com/")) as ServerUrlList.Checked.Ok
        assertEquals(listOf("http://192.168.1.10:3010", "https://panel.example.com"), r.urls)
        assertEquals(ServerUrlList.Checked.Ok(emptyList()), ServerUrlList.check(listOf("", " ")))
    }

    @Test fun aBadOrRepeatedEntryIsRefusedByItsLabel() {
        val bad = ServerUrlList.check(listOf("http://a:1", "ftp://b")) as ServerUrlList.Checked.Bad
        assertTrue(bad.message.startsWith("Server URL 2 "))
        val twice = ServerUrlList.check(listOf("http://a:1", "http://a:1/")) as ServerUrlList.Checked.Bad
        assertTrue(twice.message.startsWith("Server URL 2 "))
        assertTrue((ServerUrlList.check(listOf("nope")) as ServerUrlList.Checked.Bad).message.startsWith("Server URL "))
    }

    @Test fun theSaveBodyIsTheArrayAndAnEmptyListClears() {
        assertEquals("""{"serverUrls":["http://a:1","https://b"]}""", ServerUrlList.body(listOf("http://a:1", "https://b")).toString())
        assertEquals("""{"serverUrls":[]}""", ServerUrlList.body(emptyList()).toString())
    }

    @Test fun checkAnswersAreWordedAsTheSettingsSheetShowsThem() {
        fun text(json: String) = serverCheckText(AdminJson.decodeFromString(ServerCheckDto.serializer(), json))
        assertEquals("Reached in 42 ms. It is this Server.", text("""{"result":"ok","ms":42}"""))
        assertEquals("It answers, but it is not this Server.", text("""{"result":"other_server","ms":9}"""))
        assertEquals("It answered with an error (502). Is this the Server's address?", text("""{"result":"bad_answer","status":502}"""))
        assertEquals("Could not reach it: connection refused.", text("""{"result":"unreachable","reason":"connection refused"}"""))
        assertEquals("Could not reach it: timed out.", text("""{"result":"unreachable","reason":"timed out."}"""))
        assertEquals("Could not reach it.", text("""{"result":"unreachable"}"""))
        assertEquals("Could not check it.", text("""{"result":"something_new"}"""))
    }

    @Test fun theSettingsPageTakesThePrimaryFromTheList() {
        val d = SettingsData(listOf("http://a", "http://b"), "UTC", 1, true, true, QuickSignInDto(), WifiDto())
        assertEquals("http://a", d.serverUrl)
        assertNull(SettingsData(emptyList(), "UTC", 1, true, true, QuickSignInDto(), WifiDto()).serverUrl)
    }

    // ---- Heartbeat ----
    @Test fun heartbeatSplitsIntoTheLargestWholeUnit() {
        assertEquals(Heartbeat.Split(5, Heartbeat.IntervalUnit.Minutes), Heartbeat.split(300_000))
        assertEquals(Heartbeat.Split(90, Heartbeat.IntervalUnit.Seconds), Heartbeat.split(90_000))
        assertEquals(Heartbeat.Split(1, Heartbeat.IntervalUnit.Seconds), Heartbeat.split(1_000))
        assertEquals(Heartbeat.Split(60, Heartbeat.IntervalUnit.Minutes), Heartbeat.split(3_600_000))
    }

    @Test fun heartbeatRangeIsOneSecondToOneHour() {
        assertEquals(1_000L, Heartbeat.toMs("1", Heartbeat.IntervalUnit.Seconds))
        assertEquals(3_600_000L, Heartbeat.toMs("60", Heartbeat.IntervalUnit.Minutes))
        assertEquals(3_600_000L, Heartbeat.toMs("3600", Heartbeat.IntervalUnit.Seconds))
        assertEquals(30_000L, Heartbeat.toMs("0.5", Heartbeat.IntervalUnit.Minutes))
        assertNull(Heartbeat.toMs("0", Heartbeat.IntervalUnit.Seconds))
        assertNull(Heartbeat.toMs("0.4", Heartbeat.IntervalUnit.Seconds))
        assertNull(Heartbeat.toMs("61", Heartbeat.IntervalUnit.Minutes))
        assertNull(Heartbeat.toMs("3601", Heartbeat.IntervalUnit.Seconds))
        assertNull(Heartbeat.toMs("", Heartbeat.IntervalUnit.Seconds))
        assertNull(Heartbeat.toMs("abc", Heartbeat.IntervalUnit.Minutes))
        assertNull(Heartbeat.toMs("Infinity", Heartbeat.IntervalUnit.Minutes))
        assertNull(Heartbeat.toMs("-5", Heartbeat.IntervalUnit.Minutes))
    }

    @Test fun heartbeatIsDescribedInWords() {
        assertEquals("Every 5 minutes", Heartbeat.describe(300_000))
        assertEquals("Every 1 minute", Heartbeat.describe(60_000))
        assertEquals("Every 1 second", Heartbeat.describe(1_000))
        assertEquals("Every 45 seconds", Heartbeat.describe(45_000))
    }

    // ---- Quick sign in ----
    @Test fun quickSignInOnlyAcceptsWhatTheDockCanType() {
        assertTrue(QuickSignInRules.emailOk("family+tablets@example.com"))
        assertFalse(QuickSignInRules.emailOk("has space@example.com"))
        assertFalse(QuickSignInRules.emailOk("café@example.com"))
        assertFalse(QuickSignInRules.emailOk("a".repeat(255)))
        assertTrue(QuickSignInRules.passwordOk("with spaces and !#%"))
        assertFalse(QuickSignInRules.passwordOk("tab\there"))
        assertFalse(QuickSignInRules.passwordOk("p".repeat(129)))
        assertTrue(QuickSignInRules.passwordOk("p".repeat(128)))
        assertEquals(QuickSignInRules.EMAIL_MESSAGE, QuickSignInRules.problem("bad email", ""))
        assertEquals(QuickSignInRules.PASSWORD_MESSAGE, QuickSignInRules.problem("", "é"))
        assertNull(QuickSignInRules.problem("", ""))
    }

    @Test fun quickSignInSavesOnlyWhatChanged() {
        assertFalse(QuickSignInRules.changed("a@b.c", "a@b.c", ""))
        assertFalse(QuickSignInRules.changed("a@b.c", "", ""))
        assertTrue(QuickSignInRules.changed("a@b.c", "x@b.c", ""))
        assertTrue(QuickSignInRules.changed(null, "", "secret"))
        val onlyPassword = QuickSignInRules.body("a@b.c", "a@b.c", "secret")
        assertEquals(setOf("password"), onlyPassword.keys)
        val both = QuickSignInRules.body("a@b.c", " x@b.c ", "secret")
        assertEquals("x@b.c", both["email"]!!.jsonPrimitive.content)
        assertEquals(setOf("email", "password"), both.keys)
    }

    @Test fun quickSignInServerErrorsReadAsTheirMessages() {
        assertEquals(QuickSignInRules.EMAIL_MESSAGE, QuickSignInRules.message("untypeable_email"))
        assertEquals(QuickSignInRules.PASSWORD_MESSAGE, QuickSignInRules.message("untypeable_password"))
        assertEquals("Could not save.", QuickSignInRules.message(null))
    }

    // ---- Wi-Fi ----
    private val none = WifiDto()
    private val home = WifiDto(ssid = "Home", security = "WPA", hidden = false, passwordSet = true)

    @Test fun wifiNeedsAName() {
        assertEquals("Enter the network's name.", WifiRules.problem("  ", WifiRules.Security.Wpa, "password1", false))
    }

    @Test fun wifiNameIsAtMost32Bytes() {
        assertNull(WifiRules.problem("a".repeat(32), WifiRules.Security.None, "", false))
        assertEquals(WifiRules.PROBLEMS["ssid_too_long"], WifiRules.problem("a".repeat(33), WifiRules.Security.None, "", false))
        // 11 three-byte characters are 33 bytes though only 11 characters.
        assertEquals(WifiRules.PROBLEMS["ssid_too_long"], WifiRules.problem("€".repeat(11), WifiRules.Security.None, "", false))
    }

    @Test fun wpaPasswordIs8To64Characters() {
        assertEquals(WifiRules.PROBLEMS["password_too_short"], WifiRules.problem("Home", WifiRules.Security.Wpa, "short", false))
        assertNull(WifiRules.problem("Home", WifiRules.Security.Wpa, "12345678", false))
        assertNull(WifiRules.problem("Home", WifiRules.Security.Wpa, "1".repeat(64), false))
        assertEquals(WifiRules.PROBLEMS["password_too_long"], WifiRules.problem("Home", WifiRules.Security.Wpa, "1".repeat(65), false))
    }

    @Test fun wepPasswordIsAtLeast5Characters() {
        assertEquals(WifiRules.PROBLEMS["password_too_short"], WifiRules.problem("Home", WifiRules.Security.Wep, "1234", false))
        assertNull(WifiRules.problem("Home", WifiRules.Security.Wep, "12345", false))
    }

    @Test fun aSecuredNetworkNeedsAPasswordUnlessOneIsSaved() {
        assertEquals(WifiRules.PROBLEMS["password_required"], WifiRules.problem("Home", WifiRules.Security.Wpa, "", false))
        assertNull(WifiRules.problem("Home", WifiRules.Security.Wpa, "", true))
        assertNull(WifiRules.problem("Home", WifiRules.Security.None, "", false))
    }

    @Test fun wifiSavesOnlyWhatChangedExceptTheFirstTime() {
        val first = WifiRules.body(none, "Home", WifiRules.Security.Wpa, false, "password1")
        assertEquals(setOf("ssid", "security", "password"), first.keys)
        val toggled = WifiRules.body(home, "Home", WifiRules.Security.Wpa, true, "")
        assertEquals(setOf("hidden"), toggled.keys)
        assertTrue(toggled["hidden"]!!.jsonPrimitive.boolean)
        val renamed = WifiRules.body(home, " Office ", WifiRules.Security.Wpa, false, "")
        assertEquals(JsonPrimitive("Office"), renamed["ssid"])
        assertEquals(setOf("ssid"), renamed.keys)
        // An open network never sends a password, even one that was typed before switching.
        val open = WifiRules.body(home, "Home", WifiRules.Security.None, false, "typed")
        assertEquals(setOf("security"), open.keys)
    }

    @Test fun wifiChangeDetection() {
        assertFalse(WifiRules.changed(home, "Home", WifiRules.Security.Wpa, false, ""))
        assertTrue(WifiRules.changed(home, "Home", WifiRules.Security.Wep, false, ""))
        assertTrue(WifiRules.changed(home, "Home", WifiRules.Security.Wpa, false, "x"))
        assertTrue(WifiRules.changed(none, "Home", WifiRules.Security.Wpa, false, ""))
    }

    @Test fun wifiServerErrorsReadAsTheirMessages() {
        assertEquals(WifiRules.PROBLEMS["password_too_short"], WifiRules.message("password_too_short"))
        assertEquals("Could not save.", WifiRules.message("something_else"))
    }

    @Test fun unknownSecurityFallsBackToWpa() {
        assertEquals(WifiRules.Security.Wpa, WifiRules.Security.of(null))
        assertEquals(WifiRules.Security.None, WifiRules.Security.of("NONE"))
    }

    // ---- Docks ----
    @Test fun dockVersionReadsLikeTheGuardsAndThePanels() {
        assertEquals("Dock v${versionLabel(27)} · linux", DockRules.meta(DockDto(id = "d", version = 27, platform = "linux")))
        assertEquals("Dock v${versionLabel(27)}", DockRules.meta(DockDto(id = "d", version = 27)))
        assertEquals("linux", DockRules.meta(DockDto(id = "d", platform = "linux")))
        assertEquals("", DockRules.meta(DockDto(id = "d")))
    }

    @Test fun aDockIsOutOfDateOnlyWhenItReportedAnOlderVersion() {
        assertTrue(DockRules.outdated(DockDto(id = "d", version = 69), 70))
        assertFalse(DockRules.outdated(DockDto(id = "d", version = 70), 70))
        assertFalse(DockRules.outdated(DockDto(id = "d", version = null), 70))
    }

    @Test fun lastSeenReadsInTheLargestUnit() {
        val now = 1_000_000_000L
        assertEquals("never", DockRules.ago(null, now))
        assertEquals("just now", DockRules.ago(now - 30_000, now))
        assertEquals("just now", DockRules.ago(now + 5_000, now))
        assertEquals("5 min ago", DockRules.ago(now - 5 * 60_000, now))
        assertEquals("3 h ago", DockRules.ago(now - 3 * 3_600_000L, now))
        assertEquals("2 d ago", DockRules.ago(now - 2 * 86_400_000L, now))
    }

    // ---- What the Server sends ----
    @Test fun docksDecodeFromTheServersAnswerAndIgnoreWhatTheAppDoesNotUse() {
        val text = """{"docks":[{"id":"d1","name":"Pi","platform":"linux","hostname":"pi","version":70,"adbVersion":"1.0.41","adbSource":"bundled","pairedAt":1,"lastSeenAt":null,"online":true,"removalRequestedAt":null,"tablets":[{"serial":"x"}]}],"serverVersion":71}"""
        val docks = AdminJson.decodeFromString(DocksDto.serializer(), text)
        assertEquals(71, docks.serverVersion)
        val d = docks.docks.single()
        assertEquals("Pi", d.name)
        assertEquals(70, d.version)
        assertNull(d.lastSeenAt)
        assertTrue(d.online)
        assertTrue(DockRules.outdated(d, docks.serverVersion))
    }

    @Test fun settingsAnswersDecode() {
        assertEquals("http://x:3010", AdminJson.decodeFromString(ServerUrlDto.serializer(), """{"serverUrl":"http://x:3010"}""").serverUrl)
        assertNull(AdminJson.decodeFromString(ServerUrlDto.serializer(), """{"serverUrl":null}""").serverUrl)
        val list = AdminJson.decodeFromString(ServerUrlDto.serializer(), """{"serverUrl":"http://a:1","serverUrls":["http://a:1","https://b"],"serverKey":"KEY="}""")
        assertEquals(listOf("http://a:1", "https://b"), list.addresses)
        assertEquals("KEY=", list.serverKey)
        // A Server from before the list answers only the one address; nothing saved is an empty list.
        assertEquals(listOf("http://x:3010"), AdminJson.decodeFromString(ServerUrlDto.serializer(), """{"serverUrl":"http://x:3010"}""").addresses)
        assertEquals(emptyList<String>(), AdminJson.decodeFromString(ServerUrlDto.serializer(), """{"serverUrl":null,"serverUrls":[],"serverKey":null}""").addresses)
        assertEquals(300_000L, AdminJson.decodeFromString(HeartbeatDto.serializer(), """{"intervalMs":300000}""").intervalMs)
        val quick = AdminJson.decodeFromString(QuickSignInDto.serializer(), """{"enabled":true,"email":null,"passwordSet":false}""")
        assertTrue(quick.enabled)
        assertNull(quick.email)
        val wifi = AdminJson.decodeFromString(WifiDto.serializer(), """{"ssid":"Home","security":"WEP","hidden":true,"passwordSet":true}""")
        assertEquals(WifiRules.Security.Wep, WifiRules.Security.of(wifi.security))
        assertTrue(wifi.hidden && wifi.passwordSet)
    }

    @Test fun dockCodeAndCommandsDecode() {
        val code = AdminJson.decodeFromString(DockCodeDto.serializer(), """{"code":"abc","expiresAt":5,"serverUrl":"http://x","run":"curl run","install":"curl install"}""")
        assertEquals("curl install", code.install)
        val list = AdminJson.decodeFromString(CommandsDto.serializer(), """{"commands":[{"id":"c1","status":"pending","detail":null,"type":"update_dock"},{"id":"c2","status":"done","detail":"ok"}]}""")
        assertEquals("pending", list.commands[0].status)
        assertEquals("ok", list.commands[1].detail)
        val started = AdminJson.decodeFromString(DockCommandStartedDto.serializer(), """{"commandId":"c9","online":false}""")
        assertFalse(started.online)
        assertEquals("c9", started.commandId)
    }

    // ---- The page's own helpers ----
    @Test fun summariesSayWhatIsSaved() {
        assertEquals("Nothing is saved.", quickSummary(QuickSignInDto()))
        assertEquals("The email is saved. No password is saved.", quickSummary(QuickSignInDto(email = "a@b.c")))
        assertEquals("The password is saved and not shown again.", quickSummary(QuickSignInDto(passwordSet = true)))
        assertEquals("Nothing is saved", wifiSummary(WifiDto()))
        assertEquals("Home · WPA · password saved", wifiSummary(WifiDto("Home", "WPA", false, true)))
        assertEquals("Cafe · Open · hidden", wifiSummary(WifiDto("Cafe", "NONE", true, false)))
    }

    @Test fun groupsHaveBigOuterAndSmallInnerCorners() {
        val first = groupShape(0, 3) as androidx.compose.foundation.shape.RoundedCornerShape
        val middle = groupShape(1, 3) as androidx.compose.foundation.shape.RoundedCornerShape
        val only = groupShape(0, 1) as androidx.compose.foundation.shape.RoundedCornerShape
        assertEquals(first.topStart, only.topStart)
        assertEquals(first.bottomStart, middle.bottomStart)
        assertEquals(middle.topStart, middle.bottomEnd)
        assertFalse(first.topStart == first.bottomStart)
        assertFalse(only.bottomEnd == middle.bottomEnd)
        assertEquals(setOf("a"), AdminJson.parseToJsonElement("""{"a":1}""").jsonObject.keys)
    }
}
