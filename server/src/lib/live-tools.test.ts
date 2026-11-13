import { beforeEach, describe, expect, it, vi } from "vitest";
import { openDb, type Db } from "@/db";
import { listCommands, recordAck } from "./commands";
import * as live from "./live";
import { holdScreenshot, parseCurrentApp, runLive, takeScreenshot } from "./live-tools";
import { createPairingToken, pairDevice } from "./pairing";
import { createUser, ensureSharedPolicy } from "./policies";

let db: Db;
let a: string;
let b: string;
const realDispatch = live.dispatchCommand; // Before any spy, so a second `answer` does not wrap the first.
const jpeg = Buffer.from([0xff, 0xd8, 0xff, 0xe0, 1, 2, 3]);

beforeEach(() => {
  vi.restoreAllMocks();
  db = openDb(":memory:");
  ensureSharedPolicy(db);
  const ada = createUser(db, "Ada").id;
  a = pairDevice(db, createPairingToken(db, ada).pairingToken)!.deviceId;
  b = pairDevice(db, createPairingToken(db, ada).pairingToken)!.deviceId;
});

/** Pretends the device is online, and answers its next command the way the Guard would. */
function answer(deviceId: string, status: "done" | "failed" | "rejected", detail?: string, before?: (commandId: string) => void) {
  vi.spyOn(live, "isLive").mockReturnValue(true);
  vi.spyOn(live, "dispatchCommand").mockImplementation((d, id, input) => {
    const c = realDispatch(d, id, input)!;
    setTimeout(() => {
      before?.(c.id);
      recordAck(d, deviceId, { commandId: c.id, status, ackedAt: Date.now(), detail });
    }, 10);
    return c;
  });
}

describe("screenshots in memory", () => {
  it("holds an upload for a pending screenshot command of that device, and hands it over once", () => {
    vi.spyOn(live, "isLive").mockReturnValue(true);
    const c = live.dispatchCommand(db, a, { type: "screenshot" })!;
    expect(holdScreenshot(db, b, c.id, jpeg)).toBe(false); // another device's
    expect(holdScreenshot(db, a, "nope", jpeg)).toBe(false);
    expect(holdScreenshot(db, a, c.id, jpeg)).toBe(true);
    expect(takeScreenshot(c.id)).toEqual(jpeg);
    expect(takeScreenshot(c.id)).toBeNull();
  });

  it("refuses an upload for a command that is not a screenshot or is already answered", () => {
    const other = live.dispatchCommand(db, a, { type: "find_it" })!;
    expect(holdScreenshot(db, a, other.id, jpeg)).toBe(false);
    const c = live.dispatchCommand(db, a, { type: "screenshot" })!;
    recordAck(db, a, { commandId: c.id, status: "done", ackedAt: 1 });
    expect(holdScreenshot(db, a, c.id, jpeg)).toBe(false);
  });

  it("drops a screenshot nobody collected after a minute", () => {
    const c = live.dispatchCommand(db, a, { type: "screenshot" })!;
    expect(holdScreenshot(db, a, c.id, jpeg, 1000)).toBe(true);
    const d = live.dispatchCommand(db, a, { type: "screenshot" })!;
    expect(holdScreenshot(db, a, d.id, jpeg, 1000 + 61_000)).toBe(true); // sweeps the first
    expect(takeScreenshot(c.id)).toBeNull();
    expect(takeScreenshot(d.id)).toEqual(jpeg);
  });
});

describe("runLive", () => {
  it("refuses an offline device without queueing anything", async () => {
    expect(await runLive(db, a, { type: "screenshot" })).toEqual({ ok: false, reason: "offline", detail: null });
    expect(listCommands(db, a)).toEqual([]);
  });

  it("returns the detail of a done ack", async () => {
    answer(a, "done", '{"app":"com.android.chrome"}');
    const r = await runLive(db, a, { type: "current_app" });
    expect(r).toMatchObject({ ok: true, detail: '{"app":"com.android.chrome"}' });
  });

  it("tells a refusal from a failure", async () => {
    answer(a, "rejected", "This Guard does not support screenshot.");
    expect(await runLive(db, a, { type: "screenshot" })).toEqual({ ok: false, reason: "refused", detail: "This Guard does not support screenshot." });
    answer(a, "failed", "Accessibility service is off");
    expect(await runLive(db, a, { type: "screenshot" })).toMatchObject({ ok: false, reason: "failed", detail: "Accessibility service is off" });
  });

  it("gives up when the Guard says nothing, and the command expires with the wait", async () => {
    vi.spyOn(live, "isLive").mockReturnValue(true);
    const r = await runLive(db, a, { type: "find_it" }, 300);
    expect(r).toEqual({ ok: false, reason: "timeout", detail: null });
    const [c] = listCommands(db, a);
    expect(c.expiresAt).toBeLessThanOrEqual(Date.now() + 300);
  });

  it("collects a screenshot uploaded before the ack", async () => {
    let id = "";
    answer(a, "done", undefined, (commandId) => { id = commandId; holdScreenshot(db, a, commandId, jpeg); });
    const r = await runLive(db, a, { type: "screenshot" });
    expect(r.ok && takeScreenshot(r.commandId)).toEqual(jpeg);
    expect(id).not.toBe("");
  });
});

describe("parseCurrentApp", () => {
  it("reads the Guard's detail", () => {
    expect(parseCurrentApp('{"app":"com.x","label":"X","screenOn":true}')).toEqual({ app: "com.x", label: "X", screenOn: true });
    expect(parseCurrentApp('{"app":null,"screenOn":false}')).toEqual({ app: null, screenOn: false });
  });
  it("copes with anything else", () => {
    expect(parseCurrentApp(null)).toEqual({ app: null });
    expect(parseCurrentApp("com.x")).toEqual({ app: null });
  });
});
