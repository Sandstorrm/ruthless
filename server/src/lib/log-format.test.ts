import { describe, expect, it } from "vitest";
import { describeEvent, duration } from "./log-format";

const app = (pkg: string) => (pkg === "com.duolingo" ? "Duolingo" : pkg);

describe("describeEvent", () => {
  it("says how long an app was used", () => {
    const d = describeEvent("app_usage", { package: "com.duolingo", startTs: 0, endTs: 1, durationMs: 15 * 60_000 }, app);
    expect(d).toEqual({ label: "App used", summary: "Duolingo for 15 min", tone: "info" });
  });

  it("says whether the Guard was exempt from battery optimization at setup", () => {
    expect(describeEvent("setup", { version: 34, batteryExempt: true }, app).summary).toBe("Guard version 34 set up on this device, exempt from battery optimization");
    expect(describeEvent("setup", { version: 34, batteryExempt: false }, app).summary).toMatch(/not exempt from battery optimization/);
    expect(describeEvent("setup", { version: 33 }, app).summary).toBe("Guard version 33 set up on this device");
  });

  it("describes a Guard update from start to finish, and a failed one", () => {
    expect(describeEvent("guard_update", { from: 34, to: 35 }, app).summary).toBe("Installing Guard version 35 over version 34");
    expect(describeEvent("guard_updated", { version: 35 }, app).summary).toBe("Guard updated to version 35");
    expect(describeEvent("guard_update_failed", { to: 35, reason: "INSTALL_FAILED_ABORTED" }, app)).toEqual({
      label: "Guard update failed", summary: "The update to Guard version 35 did not install: INSTALL_FAILED_ABORTED", tone: "bad",
    });
  });

  it("describes PIN attempts and the install override", () => {
    expect(describeEvent("pin_attempt", { success: true }, app).summary).toBe("Correct PIN");
    expect(describeEvent("pin_attempt", { success: false, lockedMs: 60_000 }, app).summary).toBe("Wrong PIN, locked for 1 min");
    expect(describeEvent("installs_override", { durationMs: 300_000 }, app).summary).toBe("Block installs lifted from the PIN screen for 5 min");
  });

  it("describes timed grants and rule blocks", () => {
    expect(describeEvent("grant", { action: "start", package: "com.duolingo", minutes: 15, endsAt: 1 }, app).summary).toBe("Duolingo allowed for 15 min");
    expect(describeEvent("grant", { action: "extend", package: "com.duolingo", minutes: 5, endsAt: 1 }, app).summary).toBe("Duolingo extended by 5 min");
    expect(describeEvent("grant", { action: "revoke", package: "com.duolingo", minutes: 0, endsAt: 0 }, app).summary).toBe("Duolingo grant ended early");
    expect(describeEvent("rule_blocked", { package: "com.duolingo", reason: "daily_limit" }, app).summary).toBe("Duolingo blocked by its daily limit");
    expect(describeEvent("rule_blocked", { package: "com.duolingo", reason: "schedule" }, app).summary).toBe("Duolingo blocked by its schedule");
  });

  it("describes a volume clamp, with the extra ones within the window", () => {
    expect(describeEvent("volume_clamped", { fromPercent: 87, toPercent: 53, capPercent: 50, headphones: false, more: 0 }, app).summary).toBe("Media volume lowered from 87% to 53% (cap 50%)");
    expect(describeEvent("volume_clamped", { fromPercent: 100, toPercent: 33, capPercent: 30, headphones: true, more: 4 }, app).summary).toBe("Media volume lowered from 100% to 33% on headphones (cap 30%), and 4 more times within 30 s");
  });

  it("describes command results and marks failures bad", () => {
    expect(describeEvent("command_ack", { type: "sync_policy", status: "done", detail: "Policy already up to date" }, app)).toMatchObject({ tone: "info", summary: "Ran sync policy: Policy already up to date" });
    expect(describeEvent("command_ack", { type: "find_it", status: "rejected", detail: "This Guard does not support find_it." }, app)).toMatchObject({ tone: "bad", summary: "find it rejected: This Guard does not support find_it." });
  });

  it("explains tamper kinds in words and marks them bad", () => {
    expect(describeEvent("tamper", { kind: "time_changed", deltaMs: -3_600_000 }, app)).toMatchObject({ tone: "bad", summary: "The clock was moved back by 1 h." });
    expect(describeEvent("tamper", { kind: "usb_debugging_changed", enabled: true }, app).summary).toBe("USB debugging was turned on.");
    expect(describeEvent("tamper", { kind: "blocked_app_foreground", package: "com.example.game", reason: "daily_limit", state: "suspended" }, app))
      .toMatchObject({ tone: "bad", summary: expect.stringMatching(/came to the front although its daily limit blocks it\.$/) });
  });

  it("describes battery, charging and network events", () => {
    expect(describeEvent("heartbeat", { batteryPercent: 60, charging: true, online: true }, app).summary).toBe("Battery 60%, charging");
    expect(describeEvent("charging_start", { batteryPercent: 40, plugged: "usb" }, app).summary).toBe("Plugged in (usb) at 40%");
    expect(describeEvent("network_changed", { connected: true, transport: "wifi" }, app).summary).toBe("Connected over Wi-Fi");
  });

  it("describes the connection and what the install and power management did", () => {
    expect(describeEvent("live_disconnected", { cause: "lost", code: 1006, upMs: 960_000 }, app).summary).toBe("The connection was lost with no goodbye (the network, or the Guard's process), after 16 min connected");
    expect(describeEvent("live_refused", { action: "find_it", reason: "offline", lastSeenMs: 180_000 }, app)).toMatchObject({ summary: "Find it was refused: the device had no live connection (last heard from 3 min before)", tone: "bad" });
    expect(describeEvent("live_opened", { afterFailures: 3, downMs: 90_000 }, app).summary).toBe("The live channel opened after 3 failed tries, 2 min after it went down");
    expect(describeEvent("live_opened", { afterFailures: 0, downMs: null }, app).summary).toBe("The live channel opened");
    expect(describeEvent("service_started", { version: 50, reason: "package_replaced", screenOn: false, doze: true, batteryExempt: false, standbyBucket: "rare" }, app).summary)
      .toBe("The Guard service started (package replaced), version 50; screen off, in Doze, NOT exempt from battery optimization, standby bucket rare");
    expect(describeEvent("guard_update_committed", { to: 50, sessionId: 12 }, app).summary).toBe("Version 50 was handed to Android to install (session 12)");
    expect(describeEvent("guard_update_session", { sessionId: 12, event: "finished", success: true }, app).summary).toBe("Install session 12: finished (success)");
  });

  it("falls back to key: value pairs for types it does not know", () => {
    expect(describeEvent("new_thing", { a: 1, b: "x" }, app)).toEqual({ label: "New thing", summary: "a: 1 · b: x", tone: "quiet" });
  });

  it("formats durations", () => {
    expect([duration(5_000), duration(90_000), duration(3_900_000), duration(7_200_000)]).toEqual(["5 s", "2 min", "1 h 5 min", "2 h"]);
  });
});
