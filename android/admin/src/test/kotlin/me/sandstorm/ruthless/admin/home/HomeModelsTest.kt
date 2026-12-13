package me.sandstorm.ruthless.admin.home

import kotlinx.serialization.builtins.ListSerializer
import me.sandstorm.ruthless.admin.device.Overview
import me.sandstorm.ruthless.admin.net.AdminJson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeModelsTest {
    /** The shape of `GET /api/admin/overview` from the dev Server, with tablets in each state a Dock reports. */
    private val overview = """
        {"users":[{"id":"u1","name":"Anna","tamperFlags":2,"devices":[{"id":"d1","userId":"u1","name":"Anna's Tablet","pairedAt":1,"icon":"tablet","online":true,"unknownField":1}]}],
         "docks":[{"id":"k1","name":"storm","platform":"linux","hostname":"storm","version":65,"adbVersion":"1.0.41","adbSource":"system","pairedAt":1794593190872,"lastSeenAt":1794706361763,"removalRequestedAt":null,"online":true,
           "tablets":[
             {"dockId":"k1","serial":"A1","adbSerial":"A1","state":"device","name":"Anna","model":"SM-X610","androidVersion":"16","batteryPercent":80,"charging":true,"accounts":0,"accountTypes":null,"guardVersion":70,"busy":null,"need":"set_up","known":{"id":"d1","name":"Anna's Tablet","userId":"u1"},"firstSeenAt":5},
             {"dockId":"k1","serial":"B2","adbSerial":"B2","state":"device","name":null,"model":"Pixel","androidVersion":"15","batteryPercent":null,"charging":null,"accounts":1,"accountTypes":["com.google"],"guardVersion":null,"busy":null,"need":"accounts","known":null,"firstSeenAt":6},
             {"dockId":"k1","serial":"C3","adbSerial":"C3","state":"device","name":null,"model":null,"androidVersion":null,"batteryPercent":50,"charging":false,"accounts":0,"accountTypes":null,"guardVersion":null,"busy":"Installing the Guard","need":"busy","known":null,"firstSeenAt":7},
             {"dockId":"k1","serial":"D4","adbSerial":"D4","state":"device","need":"set_up","known":null,"firstSeenAt":8}
           ]}],
         "serverVersion":70}
    """.trimIndent()

    private fun docks(): List<DockCard> {
        val o = AdminJson.decodeFromString(Overview.serializer(), overview)
        return AdminJson.decodeFromJsonElement(ListSerializer(DockCard.serializer()), o.docks)
    }

    @Test fun decodesDocksAndTablets() {
        val d = docks().single()
        assertEquals("storm", d.name)
        assertEquals(65, d.version)
        assertTrue(d.online)
        assertEquals(4, d.tablets.size)
        assertEquals("Anna", d.tablets[0].displayName)
        assertEquals("Pixel", d.tablets[1].displayName)
        assertEquals("C3", d.tablets[2].displayName)
        assertEquals("Anna's Tablet", d.tablets[0].known?.name)
        assertEquals(listOf("com.google"), d.tablets[1].accountTypes)
        assertNull(d.tablets[3].name)
    }

    @Test fun homeKeepsTabletsUntilTheyArePaired() {
        val shown = tabletsOnHome(docks()).map { it.tablet.serial }
        // A is set up and paired: it is on its User's card. D has a Guard but no pairing: it stays.
        assertEquals(listOf("B2", "C3", "D4"), shown)
        assertTrue(docks().single().tablets[3].unpaired)
        assertTrue(docks().single().tablets[3].startable)
        assertFalse(docks().single().tablets[2].startable)
    }

    @Test fun dockedNeedsPairedAnsweringAndCharging() {
        assertEquals(1, dockedCount(docks()))
        assertEquals(DockStat(1, "device docked", false), dockStat(docks()))
    }

    @Test fun dockStatWords() {
        assertEquals(DockStat(0, "No Dock yet", false), dockStat(emptyList()))
        val offline = docks().map { it.copy(online = false) }
        assertEquals(DockStat(0, "Dock offline", true), dockStat(offline))
        assertEquals(DockStat(0, "Docks offline", true), dockStat(offline + offline[0].copy(id = "k2")))
        val none = docks().map { d -> d.copy(tablets = emptyList()) }
        assertEquals(DockStat(0, "devices docked", false), dockStat(none))
    }

    @Test fun unknownNeedFallsBackToNotAnswering() {
        assertEquals(TabletNeed.Offline, TabletNeed.of("something_new"))
        assertEquals(TabletNeed.ForeignOwner, TabletNeed.of("foreign_owner"))
        assertTrue(TabletNeed.New.canSetUp)
        assertTrue(TabletNeed.Reprovision.canSetUp)
        assertFalse(TabletNeed.Accounts.canSetUp)
    }

    @Test fun accountsTextNamesTheAccounts() {
        assertEquals(
            "Google account is signed in. Remove it in Settings > Accounts, or factory reset, so the Guard can become Device Owner.",
            needText(TabletNeed.Accounts, listOf("com.google")),
        )
        val text = needText(TabletNeed.Accounts, listOf("com.google", "com.facebook.auth.login"))
        assertTrue(text.startsWith("Google, Facebook accounts are signed in. Remove them"))
        assertTrue(text.contains("Settings hides an account"))
        assertEquals("Accounts are signed in. Remove them (or factory reset) so the Guard can become Device Owner.", needText(TabletNeed.Accounts, null))
    }

    @Test fun metaJoinsFactsLikeThePanel() {
        val t = docks().single().tablets[0]
        assertEquals("Android 16 · 80% charging · Known as Anna's Tablet · Seen by storm", tabletMeta(t, "storm"))
        assertEquals("", tabletMeta(docks().single().tablets[3], null))
    }

    @Test fun pathsEscapeTheSerial() {
        assertEquals("/api/admin/docks/k1/tablets/RZ2Y700TEST/setup", tabletPath(TabletCard(dockId = "k1", serial = "RZ2Y700TEST"), "setup"))
        assertEquals("192.168.1.5%3A5555", encodeSegment("192.168.1.5:5555"))
        assertEquals("a%20b", encodeSegment("a b"))
    }

    @Test fun replaceTargetsTheKnownDeviceElseAll() {
        val user = UserChoice("u1", "Anna", listOf("d1" to "One", "d2" to "Two"))
        assertEquals(listOf("d2"), replaceIds(user, KnownDevice("d2", "Two", "u1")))
        assertEquals(listOf("d1", "d2"), replaceIds(user, KnownDevice("zz", "Other", "u1")))
        assertEquals(listOf("d1", "d2"), replaceIds(user, null))
        assertEquals(emptyList<String>(), replaceIds(null, null))
    }

    @Test fun dockLineAndDismissText() {
        assertEquals("storm: online, version 65", dockLine(docks().single()))
        assertEquals("storm: offline", dockLine(docks().single().copy(online = false, version = null)))
        assertEquals("Dismissed 1 problem.", dismissedText(1))
        assertEquals("Dismissed 0 problems.", dismissedText(0))
    }

    @Test fun decodesCommandsAndCode() {
        val c = AdminJson.decodeFromString(DockCommands.serializer(), """{"commands":[{"id":"c1","status":"pending","detail":null,"params":{"x":1}},{"id":"c2","status":"done","detail":"ok"}]}""")
        assertEquals(listOf("pending", "done"), c.commands.map { it.status })
        assertEquals("ok", c.commands[1].detail)
        val code = AdminJson.decodeFromString(DockCode.serializer(), """{"code":"abc","expiresAt":5,"serverUrl":"x","run":"curl run","install":"curl install"}""")
        assertEquals("curl install", code.install)
        assertEquals(1, AdminJson.decodeFromString(DismissResult.serializer(), """{"dismissed":1}""").dismissed)
        assertTrue(AdminJson.decodeFromString(RefreshResult.serializer(), """{"refreshed":true}""").refreshed)
    }

    @Test
    fun `a device the Dock needs a hand with stays on Home, paired or not`() {
        val paired = TabletCard(dockId = "k1", serial = "S1", need = "set_up", known = KnownDevice(id = "d1", name = "Kid's device", userId = "u1"))
        assertFalse(paired.showOnHome)
        val stuck = paired.copy(notice = "Unlock the device.")
        assertTrue(stuck.showOnHome)
        assertTrue(stuck.stuck)
    }
}
