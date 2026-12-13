import { beforeEach, describe, expect, it } from "vitest";
import { FakeAdb, type FakeBackground } from "../../src/adb/fake";
import type { DriverContext } from "../types";
import driver, { findSwitch } from "./index";
import manifest from "./driver.json";

const GUARD = "me.sandstorm.ruthless.guard";
const GAMES: [string, string][] = [["Happy Color", "a.color"], ["Magic Tiles 3", "a.tiles"], ["Tiny Canvas", "a.canvas"], ["Color by Number", "a.number"]];

let adb: FakeAdb;
let ctx: DriverContext;
beforeEach(() => {
  adb = new FakeAdb();
  ctx = { shell: (command) => adb.shell("kb", command), app: { package: GUARD, label: "Guard" } };
});
/** A KB1008 as found: the Guard at the end of the maker's list, a screen further down, and not allowed. */
const kb = (over: Partial<FakeBackground> = {}) => {
  const background: FakeBackground = { apps: [...GAMES, ["Guard", GUARD]], allowed: [], ...over };
  adb.tablets.push({ adbSerial: "kb", state: "device", background });
  return background;
};
const sent = () => adb.calls.map((c) => c.replace(/^shell kb /, ""));

it("is recognised by what a device with the maker's list answers", async () => {
  kb();
  expect((await ctx.shell(manifest.detect.command)).out).toContain(manifest.detect.includes);
  adb.tablets[0].background = undefined;
  expect((await ctx.shell(manifest.detect.command)).out).not.toContain(manifest.detect.includes);
});

describe("findSwitch", () => {
  it("finds the switch of the named row and where to tap it", () => {
    // As the KB1008's screen dumps it.
    const xml = `<node text="Happy Color" resource-id="android:id/title" bounds="[100,225][198,250]" /><node text="" resource-id="com.softwinner.awmanager:id/switchWidget" checked="true" bounds="[1190,225][1236,252]" /><node text="Guard" resource-id="android:id/title" bounds="[100,705][148,730]" /><node text="Disallowed" resource-id="com.softwinner.awmanager:id/widget_text1" bounds="[100,730][1236,752]" /><node text="" resource-id="com.softwinner.awmanager:id/switchWidget" checked="false" bounds="[1190,705][1236,732]" />`;
    expect(findSwitch(xml, "Guard")).toEqual({ on: false, x: 1213, y: 719 });
    expect(findSwitch(xml, "Happy Color")?.on).toBe(true);
    expect(findSwitch(xml, "Clock")).toBeNull();
  });
});

describe("the Allwinner driver", () => {
  it("scrolls to the Guard, allows it, leaves the rest as they were and goes Home", async () => {
    const b = kb({ allowed: ["a.color"] });
    expect(await driver.allowed(ctx)).toBe(false);
    await driver.allow(ctx);
    expect(b.allowed.sort()).toEqual(["a.color", GUARD]);
    expect(await driver.allowed(ctx)).toBe(true);
    expect(sent().filter((c) => c.startsWith("input")).pop()).toBe("input keyevent KEYCODE_HOME");
  });

  it("lets the screen settle before it taps, and waits for the save, which comes a second after", async () => {
    const b = kb();
    await driver.allow(ctx);
    // Saved by the time it returns: nothing else has to pass for `allowed` to be right.
    expect(b.allowed).toEqual([GUARD]);
    const c = sent();
    expect(c.indexOf("sleep 6")).toBeGreaterThan(-1);
    expect(c.indexOf("sleep 6")).toBeLessThan(c.findIndex((x) => x.startsWith("input tap")));
    expect(c.filter((x) => x === "sleep 0.5")).toHaveLength(2);
  });

  it("tries again when something else takes the tap", async () => {
    const b = kb({ banner: 1 });
    await driver.allow(ctx);
    expect(b.allowed).toEqual([GUARD]);
    expect(b.at).toBeNull();
  });

  it("leaves the screen open at the Guard for a person when the taps keep being taken", async () => {
    const b = kb({ banner: 2 });
    await driver.allow(ctx);
    expect(b.allowed).toEqual([]);
    expect(b.at).not.toBeNull();
    expect((await ctx.shell("uiautomator dump")).out).toContain('text="Guard"');
    expect(sent()).not.toContain("input keyevent KEYCODE_HOME");
  });

  it("waits for the screen to be drawn", async () => {
    const b = kb({ blank: 3 });
    await driver.allow(ctx);
    expect(b.allowed).toEqual([GUARD]);
  });

  it("changes nothing when the switch does not stay on, and leaves the screen open", async () => {
    const b = kb({ stuck: true });
    await driver.allow(ctx);
    expect(b.allowed).toEqual([]);
    expect(b.at).not.toBeNull();
  });

  it("takes the allowance back from another app that calls itself Guard", async () => {
    const b = kb({ apps: [["Guard", "a.impostor"], ...GAMES] });
    await driver.allow(ctx);
    expect(b.allowed).toEqual([]);
  });

  it("gives up at the end of a list without the Guard", async () => {
    const b = kb({ apps: GAMES });
    await driver.allow(ctx);
    expect(b.allowed).toEqual([]);
    expect(sent().some((c) => c.startsWith("input tap"))).toBe(false);
  });
});
