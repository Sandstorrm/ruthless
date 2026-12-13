package me.sandstorm.ruthless.admin.device

import me.sandstorm.ruthless.admin.net.AdminJson
import me.sandstorm.ruthless.admin.versionLabel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DeviceModelsTest {
    // A device as `GET /api/admin/overview` sends it (taken from the dev server).
    private val deviceJson = """{"id":"d4ec7729","userId":"0a03971c","name":"Cara's Tablet","pairedAt":1794631853401,"icon":"tablet","version":53,"osVersion":"Android 16 (samsung SM-X610)","features":["find_it","current_app","screenshot"],"lastSeenAt":1794631683508,"removalRequestedAt":null,"online":false,"batteryPercent":88,"charging":true,"dockingEnabled":true,"docked":false,"outdated":true,"latestVersion":70}"""
    private val device = AdminJson.decodeFromString(DeviceCard.serializer(), deviceJson)
    private val now = 1794631683508L + 5 * 60_000

    @Test
    fun `ago says what the panel says`() {
        assertEquals("never", agoText(null, now))
        assertEquals("just now", agoText(now - 30_000, now))
        assertEquals("5 min ago", agoText(now - 5 * 60_000, now))
        assertEquals("3 h ago", agoText(now - 3 * 3_600_000, now))
        assertEquals("2 d ago", agoText(now - 2 * 86_400_000, now))
        assertEquals("just now", agoText(now + 10_000, now))
    }

    @Test
    fun `an offline device's facts`() {
        assertEquals(listOf("Seen 5 min ago", "88% charging", "Guard v${versionLabel(53)}"), deviceMeta(device, now = now))
        assertEquals(listOf("Seen 5 min ago", "88% charging", "Android 16 (samsung SM-X610)", "Guard v${versionLabel(53)}"), deviceMeta(device, showOs = true, now = now))
    }

    @Test
    fun `an online device does not say when it was seen and a new one says so`() {
        assertEquals(listOf("88% charging", "Guard v${versionLabel(53)}"), deviceMeta(device.copy(online = true), now = now))
        assertEquals(listOf("Not seen yet"), deviceMeta(device.copy(lastSeenAt = null, batteryPercent = null, version = null), now = now))
    }

    @Test
    fun `the dialog header's facts`() {
        assertEquals("Android 16 (samsung SM-X610) · Paired 2 min ago · Seen 5 min ago", deviceDialogFacts(device, now))
        assertEquals("Android 16 (samsung SM-X610) · Paired 2 min ago", deviceDialogFacts(device.copy(online = true), now))
    }

    @Test
    fun `the guard line`() {
        assertEquals("v${versionLabel(53)}, v${versionLabel(70)} is available", guardText(device))
        assertEquals("v${versionLabel(53)}, up to date", guardText(device.copy(outdated = false)))
        assertEquals("Version not known", guardText(device.copy(version = null)))
    }

    @Test
    fun `what is in front`() {
        assertNull(frontText(null))
        assertEquals("Screen off", frontText(CurrentApp(app = "a.b", screenOn = false)))
        assertEquals("Home screen", frontText(CurrentApp(app = null, screenOn = true)))
        assertEquals("Home screen", frontText(CurrentApp()))
        assertEquals("YouTube", frontText(CurrentApp(app = "com.google.android.youtube", label = "YouTube", screenOn = true)))
        assertEquals("com.example", frontText(CurrentApp(app = "com.example")))
    }

    @Test
    fun `a live action's failure is explained the way the panel does`() {
        assertEquals("The device is offline.", liveWhy("offline", null, null, "x"))
        assertEquals("Out of memory", liveWhy("failed", null, "Out of memory", "x"))
        assertEquals("The device could not do it.", liveWhy("failed", null, null, "x"))
        assertEquals("This Guard cannot take screenshots yet.", liveWhy("refused", "This Guard cannot take screenshots yet.", null, "x"))
        assertEquals("fallback", liveWhy(null, null, null, "fallback"))
        assertEquals("fallback", liveWhy("weird", null, null, "fallback"))
    }

    @Test
    fun `an error answer's body gives the sentence`() {
        val e = me.sandstorm.ruthless.admin.net.AdminApiException(409, "offline", """{"error":"offline","message":"The device is offline.","detail":"x"}""")
        assertEquals("The device is offline.", e.liveWhy("fallback"))
        val timeout = me.sandstorm.ruthless.admin.net.AdminApiException(504, "timeout", """{"error":"timeout","detail":null}""")
        assertEquals("The device did not answer in time.", timeout.liveWhy("fallback"))
        assertEquals("fallback", me.sandstorm.ruthless.admin.net.AdminApiException(500, null, "<html>").liveWhy("fallback"))
    }

    @Test
    fun `answers decode`() {
        assertEquals(StartedCommand("c1", "dock1"), AdminJson.decodeFromString(StartedCommand.serializer(), """{"commandId":"c1","dockId":"dock1"}"""))
        assertEquals(SignInState(enabled = false, email = "a@b", passwordSet = true), AdminJson.decodeFromString(SignInState.serializer(), """{"enabled":false,"email":"a@b","passwordSet":true}"""))
        assertEquals(SignInState(enabled = true, email = null, passwordSet = false), AdminJson.decodeFromString(SignInState.serializer(), """{"enabled":true,"email":null,"passwordSet":false}"""))
        assertEquals(CurrentApp(null, null, true), AdminJson.decodeFromString(CurrentApp.serializer(), """{"app":null,"screenOn":true}"""))
        val list = AdminJson.decodeFromString(CommandList.serializer(), """{"commands":[{"id":"c1","type":"update_guard","status":"done","detail":null,"createdAt":1}]}""")
        assertEquals(CommandStatus("c1", "done", null), list.commands.single())
    }

    @Test
    fun `icons map to a kind and unknown ones are a tablet`() {
        assertEquals(listOf("Phone", "Tablet", "Laptop", "Desktop"), DEVICE_KINDS.map { deviceKindLabel(it) })
        assertEquals("Tablet", deviceKindLabel("fridge"))
        assertEquals(deviceIcon("tablet"), deviceIcon("fridge"))
    }

    @Test
    fun `names what a device still needs a Dock for`() {
        assertEquals("screenshots", needsText(listOf("screenshots")))
        assertEquals("daily time limits and usage history, screenshots and staying awake in the background", needsText(listOf("usage_access", "screenshots", "battery")))
    }
}
