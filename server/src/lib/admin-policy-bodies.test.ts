import { readFileSync } from "node:fs";
import { fileURLToPath } from "node:url";
import { describe, expect, it } from "vitest";
import { sharedPolicyInput, userPolicyInput } from "./validate";
import { mergePolicy, type SharedPolicy, type UserPolicy } from "./merge";
import { dockingFromRules } from "./docking-rules";
import { volumeFromRules } from "./volume-rules";
import { timersFromRules } from "./timer-rules";

// The bodies the Admin app's policy editor sends on Save, written by its unit test (`PolicyDraftTest`, "the bodies a save
// sends"). Here they go through the Server's own validation, so a body the Server would refuse fails this test.
const bodies = JSON.parse(readFileSync(fileURLToPath(new URL("../../../android/admin/src/test/resources/policy-bodies.json", import.meta.url)), "utf8")) as Record<string, { scope: "shared" | "user"; body: unknown }>;

describe("the Admin app's policy bodies", () => {
  it("has the cases the Kotlin test writes", () => {
    expect(Object.keys(bodies).length).toBeGreaterThanOrEqual(6);
  });

  for (const [name, { scope, body }] of Object.entries(bodies)) {
    it(`${name}: the Server's validation accepts it`, () => {
      const result = (scope === "shared" ? sharedPolicyInput : userPolicyInput).safeParse(body);
      expect(result.success, JSON.stringify(result.success ? null : result.error.issues)).toBe(true);
    });
  }

  it("reads back through the Server's rule readers as the Kotlin side meant it", () => {
    const edited = bodies["shared-edited"].body as SharedPolicy;
    expect(volumeFromRules(edited.rules ?? [])).toEqual({ maxPercent: 70, headphoneMaxPercent: 40 });
    expect(dockingFromRules(edited.rules ?? [])).toEqual({ deadline: "21:00", durationMinutes: 30, penalty: { type: "subtract_time", minutes: 25 } });
    expect(timersFromRules(edited.rules ?? [])["com.yt"]).toMatchObject({ limit: 45, windows: [{ mode: "allow", days: [1, 2, 3, 4, 5], from: "15:00", to: "18:00" }] });
  });

  it("merges a User body over the shared one as the editor expects", () => {
    const user = bodies["user-edited"].body as UserPolicy;
    const merged = mergePolicy(bodies["shared-untouched"].body as SharedPolicy, user);
    expect(merged.restrictions.blockInstalls).toBe(false);
    expect(merged.dailyResetTime).toBe("03:30");
    expect(merged.newApps.access).toBe("allowed");
  });
});
