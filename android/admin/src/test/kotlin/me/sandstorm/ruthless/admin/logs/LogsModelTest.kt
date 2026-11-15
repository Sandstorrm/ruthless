package me.sandstorm.ruthless.admin.logs

import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale
import kotlinx.serialization.json.JsonObject
import me.sandstorm.ruthless.admin.net.AdminJson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LogsModelTest {
    private fun row(ts: Long, seq: Long, device: String = "d1") = LogRow(device, "Tab", "u1", seq, ts, "boot")

    @Test
    fun theFilterBecomesTheQuery() {
        val f = LogFilter(userId = "u1", deviceId = "d1", type = "tamper", text = "  duolingo ", range = TimeRange.Day)
        assertEquals(
            mapOf("userId" to "u1", "deviceId" to "d1", "type" to "tamper", "q" to "duolingo", "since" to (1_000_000_000L - 86_400_000L).toString(), "cursor" to null, "limit" to "101"),
            f.query(now = 1_000_000_000L, limit = 101),
        )
    }

    @Test
    fun anEmptyFilterAsksForNothingButTheLimit() {
        val q = LogFilter().query(now = 5, limit = 101, cursor = "9.-1.d1")
        assertEquals(mapOf("limit" to "101", "cursor" to "9.-1.d1"), q.filterValues { it != null })
    }

    @Test
    fun blankSearchTextIsLeftOutAndEachRangeHasItsWindow() {
        assertNull(LogFilter(text = "   ").query(0, 1)["q"])
        assertEquals(listOf(null, 3_600_000L, 86_400_000L, 604_800_000L, 2_592_000_000L), TimeRange.entries.map { it.since(10_000_000_000L)?.let { s -> 10_000_000_000L - s } })
    }

    @Test
    fun changingTheUserDropsTheDeviceButKeepsTheRest() {
        val f = LogFilter(userId = "u1", deviceId = "d1", type = "boot", text = "x").withUser("u2")
        assertEquals(LogFilter(userId = "u2", deviceId = null, type = "boot", text = "x"), f)
        assertEquals("d1", LogFilter(userId = "u1", deviceId = "d1").withUser("u1").deviceId)
    }

    @Test
    fun activeMeansAnythingNarrowsTheList() {
        assertFalse(LogFilter().active)
        assertTrue(LogFilter(range = TimeRange.Hour).active)
        assertTrue(LogFilter(text = "a").active)
        assertFalse(LogFilter(text = " ").active)
    }

    @Test
    fun dismissScopeFollowsTheUserAndDevice() {
        assertEquals(mapOf("userId" to "u1", "deviceId" to null), LogFilter(userId = "u1").scope)
        assertEquals("Dismiss all 3", dismissLabel(LogFilter(), 3))
        assertEquals("Dismiss these 3", dismissLabel(LogFilter(userId = "u1"), 3))
        assertEquals("Dismiss these 1", dismissLabel(LogFilter(deviceId = "d1"), 1))
        assertEquals("Dismissed 1 problem.", dismissedMessage(1))
        assertEquals("Dismissed 4 problems.", dismissedMessage(4))
        assertEquals("Dismissed 0 problems.", dismissedMessage(0))
    }

    @Test
    fun theCursorIsTsSeqDevice() {
        assertEquals("1700000000000.-2.abc-1", row(1_700_000_000_000, -2, "abc-1").cursor)
    }

    @Test
    fun listingOrderIsNewestFirstThenSeqThenDevice() {
        val sorted = listOf(row(1, 1, "a"), row(2, 1, "a"), row(2, 2, "a"), row(2, 2, "b")).sortedWith(::compareListing)
        assertEquals(listOf("2/2/b", "2/2/a", "2/1/a", "1/1/a"), sorted.map { "${it.ts}/${it.seq}/${it.deviceId}" })
    }

    @Test
    fun aReloadedFirstPageKeepsWhatWasPagedInBelowIt() {
        val old = (10 downTo 1).map { row(it * 1000L, it.toLong()) }
        val fresh = listOf(row(12_000, 12), row(11_000, 11), row(10_000, 10), row(9_000, 9))
        val merged = mergeFirstPage(old, oldMore = true, fresh, freshMore = true)
        assertEquals((12 downTo 1).map { it.toLong() }, merged.entries.map { it.seq })
        assertTrue(merged.more)
        // When the page reaches the end, it is the whole list.
        val all = mergeFirstPage(old, oldMore = true, fresh.take(2), freshMore = false)
        assertEquals(2, all.entries.size)
        assertFalse(all.more)
        // Nothing paged in below: the Server still has older ones.
        assertTrue(mergeFirstPage(fresh, oldMore = false, fresh, freshMore = true).more)
        // The time range moves on: what fell out of it goes.
        assertEquals(listOf(12L, 11L, 10L, 9L, 8L), mergeFirstPage(old, true, fresh, true, since = 7_000).entries.map { it.seq })
    }

    @Test
    fun entriesAreGroupedByLocalDay() {
        val zone = ZoneId.of("Europe/Berlin")
        val day = { y: Int, m: Int, d: Int, h: Int -> LocalDate.of(y, m, d).atTime(h, 0).atZone(zone).toInstant().toEpochMilli() }
        val groups = groupByDay(listOf(row(day(2026, 11, 14, 23), 3), row(day(2026, 11, 14, 1), 2), row(day(2026, 11, 13, 22), 1)), zone)
        assertEquals(listOf(LocalDate.of(2026, 11, 14), LocalDate.of(2026, 11, 13)), groups.map { it.date })
        assertEquals(listOf(2, 1), groups.map { it.entries.size })
        // The same instants a day later fall on another date in another zone.
        assertEquals(1, groupByDay(listOf(row(day(2026, 11, 14, 23), 3)), ZoneId.of("UTC")).size)
    }

    @Test
    fun dayHeadersSayTodayYesterdayOrTheDate() {
        val today = LocalDate.of(2026, 11, 14)
        assertEquals("Today", dayLabel(today, today))
        assertEquals("Yesterday", dayLabel(today.minusDays(1), today))
        assertEquals("Wednesday, Nov 11", dayLabel(LocalDate.of(2026, 11, 11), today, Locale.US))
        assertEquals("Wednesday, Dec 31, 2025", dayLabel(LocalDate.of(2025, 12, 31), today, Locale.US))
    }

    @Test
    fun timesAreWrittenInTheGivenZone() {
        val ts = 1_700_000_000_000L // 2023-11-14 22:13:20 UTC
        assertTrue(clockTime(ts, ZoneId.of("UTC"), Locale.US).startsWith("10:13"))
        assertTrue(fullTime(ts, ZoneId.of("UTC"), Locale.US).startsWith("Nov 14, 2023"))
    }

    @Test
    fun theAlertReadsLikeThePanelsOne() {
        val gap = FlagGroup("d1", "Tab", "u1", "gap", 1, 5, 5, 1)
        assertEquals(FlagLine("Ada, Tab:", "Entries are missing at entry 5, found", 1), flagLine(gap, "Ada"))
        val many = FlagGroup("d1", "Tab", "u1", "bad_prev_hash", 3, 7, 12, 2)
        assertEquals(FlagLine("?, Tab:", "Chain is broken 3 times (entries 7 to 12), latest found", 2), flagLine(many, null))
        assertEquals("Hash does not match", flagLine(gap.copy(kind = "bad_hash"), "A").text.substringBefore(" at"))
        assertEquals("Clock moved back", flagLine(gap.copy(kind = "clock_moved_back"), "A").text.substringBefore(" at"))
        assertEquals(4, flagTotal(listOf(gap, many)))
    }

    @Test
    fun theSummaryCountsTheEventsShown() {
        assertEquals("1 event shown", shownSummary(1, false))
        assertEquals("100 events shown, older ones below", shownSummary(100, true))
    }

    @Test
    fun decodesTheServersJson() {
        val page = AdminJson.decodeFromString(
            LogsPage.serializer(),
            """{"entries":[{"deviceId":"d1","deviceName":"Tab","userId":"u1","seq":-3,"ts":1700000000000,"type":"live_connected","data":{"replacedPrevious":false}},
               {"deviceId":"d1","deviceName":"Tab","userId":"u1","seq":4,"ts":1700000001000,"type":"screen_on","data":{}}],"flags":[{"id":1,"kind":"gap"}]}""",
        )
        assertEquals(listOf(-3L, 4L), page.entries.map { it.seq })
        assertEquals(JsonObject(emptyMap()), page.entries[1].data)
        assertEquals("The tablet connected to the Server", describeEvent(page.entries[0].type, page.entries[0].data) { it }.summary)

        val filters = AdminJson.decodeFromString(
            LogFilters.serializer(),
            """{"users":[{"id":"u1","name":"Ada"}],"devices":[{"id":"d1","userId":"u1","name":"Tab"}],"flagGroups":[{"deviceId":"d1","deviceName":"Tab","userId":"u1","kind":"gap","count":2,"firstSeq":5,"lastSeq":9,"latestAt":1700000000000}]}""",
        )
        assertNull(filters.deviceId)
        assertEquals(2, filters.flagGroups.single().count)
        assertEquals(3, AdminJson.decodeFromString(Dismissed.serializer(), """{"dismissed":3}""").dismissed)
        assertEquals("Duolingo", AdminJson.decodeFromString(AppNames.serializer(), """{"apps":[{"id":"com.duolingo","label":"Duolingo","launchable":true,"system":false}]}""").apps.single().label)
    }

    @Test
    fun theRawDataIsShownIndented() {
        val data = AdminJson.parseToJsonElement("""{"a":1,"b":{"c":true}}""") as JsonObject
        assertEquals("{\n    \"a\": 1,\n    \"b\": {\n        \"c\": true\n    }\n}", prettyData(data))
    }
}
