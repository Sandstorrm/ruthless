package me.sandstorm.ruthless.admin.logs

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Mirrors server/src/lib/log-format.test.ts. Keep the two in step. */
class LogFormatTest {
    private val app = { pkg: String -> if (pkg == "com.duolingo") "Duolingo" else pkg }

    private fun data(json: String): JsonObject = Json.parseToJsonElement(json).jsonObject
    private fun d(type: String, json: String = "{}") = describeEvent(type, data(json), app)
    private fun summary(type: String, json: String = "{}") = d(type, json).summary

    @Test
    fun saysHowLongAnAppWasUsed() {
        assertEquals(
            Described("App used", "Duolingo for 15 min", EventTone.Info),
            d("app_usage", """{"package":"com.duolingo","startTs":0,"endTs":1,"durationMs":900000}"""),
        )
    }

    @Test
    fun saysWhetherTheGuardWasExemptFromBatteryOptimizationAtSetup() {
        assertEquals("Guard version 34 set up on this device, exempt from battery optimization", summary("setup", """{"version":34,"batteryExempt":true}"""))
        assertTrue(summary("setup", """{"version":34,"batteryExempt":false}""").contains("not exempt from battery optimization"))
        assertEquals("Guard version 33 set up on this device", summary("setup", """{"version":33}"""))
    }

    @Test
    fun describesAGuardUpdateFromStartToFinishAndAFailedOne() {
        assertEquals("Installing Guard version 35 over version 34", summary("guard_update", """{"from":34,"to":35}"""))
        assertEquals("Guard updated to version 35", summary("guard_updated", """{"version":35}"""))
        assertEquals(
            Described("Guard update failed", "The update to Guard version 35 did not install: INSTALL_FAILED_ABORTED", EventTone.Bad),
            d("guard_update_failed", """{"to":35,"reason":"INSTALL_FAILED_ABORTED"}"""),
        )
    }

    @Test
    fun describesPinAttemptsAndTheInstallOverride() {
        assertEquals("Correct PIN", summary("pin_attempt", """{"success":true}"""))
        assertEquals("Wrong PIN, locked for 1 min", summary("pin_attempt", """{"success":false,"lockedMs":60000}"""))
        assertEquals("Block installs lifted from the PIN screen for 5 min", summary("installs_override", """{"durationMs":300000}"""))
    }

    @Test
    fun describesTimedGrantsAndRuleBlocks() {
        assertEquals("Duolingo allowed for 15 min", summary("grant", """{"action":"start","package":"com.duolingo","minutes":15,"endsAt":1}"""))
        assertEquals("Duolingo extended by 5 min", summary("grant", """{"action":"extend","package":"com.duolingo","minutes":5,"endsAt":1}"""))
        assertEquals("Duolingo grant ended early", summary("grant", """{"action":"revoke","package":"com.duolingo","minutes":0,"endsAt":0}"""))
        assertEquals("Duolingo blocked by its daily limit", summary("rule_blocked", """{"package":"com.duolingo","reason":"daily_limit"}"""))
        assertEquals("Duolingo blocked by its schedule", summary("rule_blocked", """{"package":"com.duolingo","reason":"schedule"}"""))
    }

    @Test
    fun describesAVolumeClampWithTheExtraOnesWithinTheWindow() {
        assertEquals("Media volume lowered from 87% to 53% (cap 50%)", summary("volume_clamped", """{"fromPercent":87,"toPercent":53,"capPercent":50,"headphones":false,"more":0}"""))
        assertEquals(
            "Media volume lowered from 100% to 33% on headphones (cap 30%), and 4 more times within 30 s",
            summary("volume_clamped", """{"fromPercent":100,"toPercent":33,"capPercent":30,"headphones":true,"more":4}"""),
        )
    }

    @Test
    fun describesCommandResultsAndMarksFailuresBad() {
        val done = d("command_ack", """{"type":"sync_policy","status":"done","detail":"Policy already up to date"}""")
        assertEquals(EventTone.Info, done.tone)
        assertEquals("Ran sync policy: Policy already up to date", done.summary)
        val rejected = d("command_ack", """{"type":"find_it","status":"rejected","detail":"This Guard does not support find_it."}""")
        assertEquals(EventTone.Bad, rejected.tone)
        assertEquals("find it rejected: This Guard does not support find_it.", rejected.summary)
    }

    @Test
    fun explainsTamperKindsInWordsAndMarksThemBad() {
        assertEquals(Described("Tamper", "The clock was moved back by 1 h.", EventTone.Bad), d("tamper", """{"kind":"time_changed","deltaMs":-3600000}"""))
        assertEquals("USB debugging was turned on.", summary("tamper", """{"kind":"usb_debugging_changed","enabled":true}"""))
        val blocked = d("tamper", """{"kind":"blocked_app_foreground","package":"com.example.game","reason":"daily_limit","state":"suspended"}""")
        assertEquals(EventTone.Bad, blocked.tone)
        assertTrue(blocked.summary.endsWith("came to the front although its daily limit blocks it."))
        assertEquals("The device restarted 1 time without the Guard noticing (safe mode, or the Guard was stopped).", summary("tamper", """{"kind":"boots_without_guard","missed":1}"""))
        assertEquals("Android users changed from 1 to 2.", summary("tamper", """{"kind":"user_count_changed","count":2,"previous":1}"""))
        assertEquals("kind: something_new · n: 3", summary("tamper", """{"kind":"something_new","n":3}"""))
    }

    @Test
    fun describesBatteryChargingAndNetworkEvents() {
        assertEquals("Battery 60%, charging", summary("heartbeat", """{"batteryPercent":60,"charging":true,"online":true}"""))
        assertEquals("Battery 60%, offline", summary("heartbeat", """{"batteryPercent":60,"online":false}"""))
        assertEquals("Plugged in (usb) at 40%", summary("charging_start", """{"batteryPercent":40,"plugged":"usb"}"""))
        assertEquals("Plugged in", summary("charging_start", """{"plugged":"none"}"""))
        assertEquals("At 80%", summary("charging_stop", """{"batteryPercent":80}"""))
        assertEquals("Connected over Wi-Fi", summary("network_changed", """{"connected":true,"transport":"wifi"}"""))
        assertEquals("Disconnected", summary("network_changed", """{"connected":false,"transport":"none"}"""))
    }

    @Test
    fun describesTheConnectionAndWhatTheInstallAndPowerManagementDid() {
        assertEquals(
            "The connection was lost with no goodbye (the network, or the Guard's process), after 16 min connected",
            summary("live_disconnected", """{"cause":"lost","code":1006,"upMs":960000}"""),
        )
        val refused = d("live_refused", """{"action":"find_it","reason":"offline","lastSeenMs":180000}""")
        assertEquals("Find it was refused: the device had no live connection (last heard from 3 min before)", refused.summary)
        assertEquals(EventTone.Bad, refused.tone)
        assertEquals("The live channel opened after 3 failed tries, 2 min after it went down", summary("live_opened", """{"afterFailures":3,"downMs":90000}"""))
        assertEquals("The live channel opened", summary("live_opened", """{"afterFailures":0,"downMs":null}"""))
        assertEquals(
            "The Guard service started (package replaced), version 50; screen off, in Doze, NOT exempt from battery optimization, standby bucket rare",
            summary("service_started", """{"version":50,"reason":"package_replaced","screenOn":false,"doze":true,"batteryExempt":false,"standbyBucket":"rare"}"""),
        )
        assertEquals("Version 50 was handed to Android to install (session 12)", summary("guard_update_committed", """{"to":50,"sessionId":12}"""))
        assertEquals("Install session 12: finished (success)", summary("guard_update_session", """{"sessionId":12,"event":"finished","success":true}"""))
    }

    @Test
    fun describesTheOtherEventsTheSameWayThePanelDoes() {
        assertEquals("Boot number 7", summary("boot", """{"bootCount":7}"""))
        assertEquals("Policy version 12", summary("policy_applied", """{"bundleVersion":12}"""))
        assertEquals("", summary("screen_on"))
        assertEquals("Duolingo was updated", summary("app_installed", """{"package":"com.duolingo","replaced":true}"""))
        assertEquals("com.example was removed", summary("app_removed", """{"package":"com.example"}"""))
        assertEquals("Renamed from Old to New", summary("device_renamed", """{"from":"Old","to":"New"}"""))
        assertEquals(EventTone.Bad, d("removal_started", """{"version":50}""").tone)
        assertEquals("Not docked in time (docked at the deadline)", summary("docking_checked", """{"result":"missed"}"""))
        assertEquals("Docked in time (docked at the deadline and for 30 min after it)", summary("docking_checked", """{"result":"docked","stayMinutes":30}"""))
        assertEquals("The device would not set: dark mode.", summary("dock_problem", """{"command":"tune_guard","problems":["The device would not set: dark mode."]}"""))
        assertEquals("Restricted day for 2026-11-15: only always-on apps work", summary("penalty_given", """{"type":"restricted_day","day":"2026-11-15"}"""))
        assertEquals("20 min taken off every daily limit on 2026-11-15", summary("penalty_given", """{"type":"time","minutes":20,"day":"2026-11-15"}"""))
        assertEquals(
            "An admin dismissed 2 log chain problems (gap, bad hash). The entries and the flags are kept.",
            summary("flags_dismissed", """{"count":2,"kinds":["gap","bad_hash"]}"""),
        )
        assertEquals("An admin dismissed 1 log chain problem (gap). The entries and the flags are kept.", summary("flags_dismissed", """{"count":1,"kinds":["gap"]}"""))
    }

    @Test
    fun fallsBackToKeyValuePairsForTypesItDoesNotKnow() {
        assertEquals(Described("New thing", "a: 1 · b: x", EventTone.Quiet), d("new_thing", """{"a":1,"b":"x"}"""))
        assertEquals("a: 1 · b: {\"c\":2} · d: null", summary("new_thing", """{"a":1.0,"b":{"c":2},"d":null}"""))
        // A known type without the field it needs reads as pairs too.
        assertEquals("durationMs: 5", summary("app_usage", """{"durationMs":5}"""))
    }

    @Test
    fun formatsDurations() {
        assertEquals(listOf("5 s", "2 min", "1 h 5 min", "2 h"), listOf(5_000L, 90_000L, 3_900_000L, 7_200_000L).map { duration(it) })
    }

    @Test
    fun labelsTheEventTypesTheFilterOffers() {
        assertEquals("Server: connected", eventLabel("live_connected"))
        assertEquals("New thing", eventLabel("new_thing"))
        assertEquals("heartbeat", EVENT_TYPES.first())
        assertEquals("tamper", EVENT_TYPES.last())
        assertEquals(EVENT_TYPES.size, EVENT_TYPES.toSet().size)
    }
}
