package me.sandstorm.ruthless.admin.alerts

import me.sandstorm.ruthless.admin.Route
import me.sandstorm.ruthless.admin.net.AdminJson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Real output of the Server's `alertStream` (`server/src/lib/alerts-stream.ts`): two alerts, then hello. */
private val REAL_STREAM = """
retry: 3000
: ok

id: 1
event: alert
data: {"id":1,"kind":"tamper","category":"tamper","title":"Tamper sign","text":"Galaxy Tab (Anna): com.game came to the front although it is blocked (daily limit).","userId":"u1","deviceId":"d1","dockId":null,"createdAt":1794517500000,"data":{"tamperKind":"blocked_app_foreground","seq":7,"package":"com.game"}}

id: 2
event: alert
data: {"id":2,"kind":"docking_missed","category":"docking","title":"Not docked","text":"A device was not docked at 21:00. Penalty: 30 min off limited apps on 2026-11-13.","userId":null,"deviceId":"d1","dockId":null,"createdAt":1794517600000,"data":{"ruleId":"docking","deadlineAt":1794517200000,"penalty":{"type":"subtract_time","minutes":30,"day":"2026-11-13"}}}

event: hello
data: {"latestId":2}

""".trimIndent()

private fun alert(kind: String, id: Long = 5, category: String? = null, userId: String? = "u1") =
    AlertDto(id = id, kind = kind, category = category, title = "T", text = "x", userId = userId, createdAt = 1000)

class SseParserTest {
    private fun parse(text: String): List<SseEvent> {
        val p = SseParser()
        return text.split("\n").mapNotNull { p.line(it) }
    }

    @Test fun readsTheServersRealStream() {
        val events = parse(REAL_STREAM + "\n")
        assertEquals(listOf("alert", "alert", "hello"), events.map { it.event })
        assertEquals(listOf("1", "2", "2"), events.map { it.id }) // The last id stays set, as in EventSource.
        val first = AdminJson.decodeFromString(AlertDto.serializer(), events[0].data)
        assertEquals(1L, first.id)
        assertEquals("tamper", first.kind)
        assertEquals("u1", first.userId)
        assertNull(first.dockId)
        assertEquals("com.game", (first.data!!["package"] as kotlinx.serialization.json.JsonPrimitive).content)
        val second = AdminJson.decodeFromString(AlertDto.serializer(), events[1].data)
        assertNull(second.userId)
        assertEquals("docking", AlertCategory.of(second).id)
        assertTrue(events[2].data.contains("\"latestId\":2"))
    }

    @Test fun ignoresCommentsAndRetryAndEmptyEvents() {
        assertEquals(emptyList<SseEvent>(), parse("retry: 3000\n: ok\n\n: keepalive\n\n"))
    }

    @Test fun joinsDataLinesAndDefaultsTheEventName() {
        val e = parse("data: a\ndata: b\n\n").single()
        assertEquals("message", e.event)
        assertEquals("a\nb", e.data)
    }

    @Test fun anEventDoesNotLeakIntoTheNext() {
        val events = parse("event: alert\nid: 4\ndata: x\n\ndata: y\n\n")
        assertEquals("alert", events[0].event)
        assertEquals("message", events[1].event)
    }

    @Test fun keepsTheLastIdForLaterEventsLikeEventSource() {
        val events = parse("id: 9\ndata: x\n\ndata: y\n\n")
        assertEquals("9", events[0].id)
        assertEquals("9", events[1].id)
    }

    @Test fun aValueWithoutASpaceAfterTheColonIsKept() {
        assertEquals("x", parse("data:x\n\n").single().data)
    }
}

class AlertResumeTest {
    @Test fun sendsNoLastEventIdBeforeTheFirstAlert() {
        assertNull(AlertResume.lastEventId(0))
        assertEquals("42", AlertResume.lastEventId(42))
    }

    @Test fun repeatsAreNotNew() {
        assertTrue(AlertResume.isNew(5, 6))
        assertFalse(AlertResume.isNew(5, 5))
        assertFalse(AlertResume.isNew(5, 3))
    }

    @Test fun firstRunStartsFromTheServersNowSoHistoryIsNotAnnounced() {
        assertEquals(17L, AlertResume.afterHello(0, 17))
    }

    @Test fun aKnownPositionIsKept() {
        assertEquals(10L, AlertResume.afterHello(10, 17))
        assertEquals(17L, AlertResume.afterHello(17, 17))
    }

    @Test fun followsAServerWhoseDatabaseWasReset() {
        // Stored 10, but the Server's newest is 2: new alerts (3, 4 ...) would all look old, so it follows down.
        assertEquals(2L, AlertResume.afterHello(10, 2))
        assertTrue(AlertResume.isNew(2, 3))
    }

    @Test fun backoffDoublesToAMinuteAndResets() {
        val b = Backoff()
        assertEquals(listOf(2_000L, 4_000L, 8_000L, 16_000L, 32_000L, 60_000L, 60_000L), List(7) { b.next() })
        b.reset()
        assertEquals(2_000L, b.next())
    }

    @Test fun backoffNeverOverflows() {
        val b = Backoff()
        repeat(200) { assertTrue(b.next() in 2_000..60_000) }
    }

    @Test fun jitterStaysInTheUpperHalf() {
        assertEquals(5_000L, Backoff.jittered(10_000, 0.0))
        assertEquals(10_000L, Backoff.jittered(10_000, 1.0))
        assertEquals(7_500L, Backoff.jittered(10_000, 0.5))
    }
}

class AlertNotificationsTest {
    private val all = { _: AlertCategory -> true }

    @Test fun eachKindHasItsCategoryAndChannel() {
        val expected = mapOf(
            "tamper" to AlertCategory.Tamper,
            "docking_missed" to AlertCategory.Docking,
            "log_chain" to AlertCategory.Logs,
            "tablet_new" to AlertCategory.Setup,
            "tablet_accounts" to AlertCategory.Setup,
            "device_offline" to AlertCategory.Connection,
        )
        for ((kind, category) in expected) {
            assertEquals(kind, category, AlertCategory.of(alert(kind)))
            assertEquals(kind, "alerts_${category.id}", AlertNotifications.specFor(alert(kind), all)!!.channelId)
        }
    }

    @Test fun theServersCategoryWinsAndAnUnknownKindFallsBackToSetup() {
        assertEquals(AlertCategory.Logs, AlertCategory.of(alert("whatever", category = "logs")))
        assertEquals(AlertCategory.Setup, AlertCategory.of(alert("brand_new_kind")))
        assertEquals(AlertCategory.Tamper, AlertCategory.of(alert("tamper", category = "not_a_category")))
    }

    @Test fun tamperIsHighImportanceAndLostDevicesAreQuiet() {
        assertEquals(AlertImportance.High, AlertCategory.Tamper.importance)
        assertEquals(AlertImportance.Low, AlertCategory.Connection.importance)
        assertEquals(1, AlertCategory.entries.count { it.importance == AlertImportance.High })
    }

    @Test fun carriesTheTitleTextAndTime() {
        val spec = AlertNotifications.specFor(alert("tamper").copy(title = "Tamper sign", text = "It happened"), all)!!
        assertEquals("Tamper sign", spec.title)
        assertEquals("It happened", spec.text)
        assertEquals(1000L, spec.whenMs)
    }

    @Test fun aSwitchedOffCategoryRaisesNothing() {
        assertNull(AlertNotifications.specFor(alert("tamper"), { it != AlertCategory.Tamper }))
        assertNotNull(AlertNotifications.specFor(alert("docking_missed"), { it != AlertCategory.Tamper }))
    }

    @Test fun oneNotificationPerAlert() {
        val a = AlertNotifications.specFor(alert("tamper", id = 5), all)!!
        val b = AlertNotifications.specFor(alert("tamper", id = 6), all)!!
        assertEquals(5, a.notificationId)
        assertTrue(a.notificationId != b.notificationId)
        assertTrue(AlertNotifications.notificationId(Long.MAX_VALUE) >= 0)
    }

    @Test fun tappingOpensTheRightPage() {
        assertEquals(AlertTarget("logs", "u1"), AlertNotifications.targetOf(alert("tamper")))
        assertEquals(AlertTarget("logs", "u1"), AlertNotifications.targetOf(alert("log_chain")))
        assertEquals(AlertTarget("user", "u1"), AlertNotifications.targetOf(alert("docking_missed")))
        assertEquals(AlertTarget("user", "u1"), AlertNotifications.targetOf(alert("device_offline")))
        assertEquals(AlertTarget("home"), AlertNotifications.targetOf(alert("tablet_new")))
        assertEquals(AlertTarget("home"), AlertNotifications.targetOf(alert("tablet_accounts", userId = "u1")))
        // No User to open: Home.
        assertEquals(AlertTarget("home"), AlertNotifications.targetOf(alert("docking_missed", userId = null)))
        assertEquals(AlertTarget("logs", null), AlertNotifications.targetOf(alert("tamper", userId = null)))
    }

    @Test fun theIntentExtrasMakeARoute() {
        assertEquals(Route.Home, AlertIntents.routeOf("home", null))
        assertEquals(Route.User("u1"), AlertIntents.routeOf("user", "u1"))
        assertEquals(Route.Home, AlertIntents.routeOf("user", null))
        assertEquals(Route.Logs("u1"), AlertIntents.routeOf("logs", "u1"))
        assertEquals(Route.Logs(null), AlertIntents.routeOf("logs", ""))
        assertNull(AlertIntents.routeOf(null, "u1"))
        assertNull(AlertIntents.routeOf("elsewhere", null))
    }
}

class AlertControllerTest {
    @Test fun runsOnlyWhenOnSignedInAndAllowed() {
        assertTrue(AlertController.shouldRun(enabled = true, signedIn = true, canNotify = true))
        assertFalse(AlertController.shouldRun(enabled = false, signedIn = true, canNotify = true))
        assertFalse(AlertController.shouldRun(enabled = true, signedIn = false, canNotify = true))
        assertFalse(AlertController.shouldRun(enabled = true, signedIn = true, canNotify = false))
    }

    @Test fun theCardOffersTheRightPermissionStep() {
        assertEquals(PermissionStep.Granted, permissionStep(granted = true, askedBefore = false))
        assertEquals(PermissionStep.Granted, permissionStep(granted = true, askedBefore = true))
        assertEquals(PermissionStep.Ask, permissionStep(granted = false, askedBefore = false))
        assertEquals(PermissionStep.OpenSettings, permissionStep(granted = false, askedBefore = true))
    }

    @Test fun describesTheConnection() {
        assertEquals("Connected, listening for alerts", AlertConnection.describe(AlertConnectionState(AlertLink.Connected)))
        assertTrue(AlertConnection.describe(AlertConnectionState(AlertLink.Waiting, "timeout")).endsWith("(timeout)"))
        assertEquals("Not running", AlertConnection.describe(AlertConnectionState(AlertLink.Off)))
    }
}
