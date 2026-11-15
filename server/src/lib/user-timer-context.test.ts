import { beforeEach, describe, expect, it } from "vitest";
import { eq } from "drizzle-orm";
import { openDb, type Db } from "@/db";
import { devices } from "@/db/schema";
import { replaceDeviceApps } from "./apps";
import { setGrantsCount } from "./grant-settings";
import { createPairingToken, pairDevice } from "./pairing";
import { createUser, ensureSharedPolicy, getSharedPolicy, setSharedPolicy } from "./policies";
import { userTimerContext } from "./user-timer-context";

let db: Db;
let ada: string;
let tablet: string;

beforeEach(() => {
  db = openDb(":memory:");
  ensureSharedPolicy(db);
  ada = createUser(db, "Ada").id;
  tablet = pairDevice(db, createPairingToken(db, ada).pairingToken)!.deviceId;
});

describe("userTimerContext", () => {
  it("is null for an unknown User", () => {
    expect(userTimerContext(db, "nobody")).toBeNull();
  });

  it("lists only launchable apps, by name, and the limits in force", () => {
    replaceDeviceApps(db, tablet, [
      { id: "yt", label: "YouTube", launchable: true, system: false },
      { id: "svc", label: "Service", launchable: false, system: true },
      { id: "ch", label: "Chrome", launchable: true, system: false },
    ]);
    setSharedPolicy(db, { ...getSharedPolicy(db), rules: [{ id: "limit:yt", type: "daily_limit", params: { app: "yt", minutes: 45 } }] } as never);
    const ctx = userTimerContext(db, ada)!;
    expect(ctx.apps).toEqual([{ id: "ch", label: "Chrome" }, { id: "yt", label: "YouTube" }]);
    expect(ctx.limits).toEqual({ yt: 45 });
  });

  it("canGrant follows the devices' capabilities, grantsCount the setting", () => {
    expect(userTimerContext(db, ada)).toMatchObject({ canGrant: false, grantsCount: true });
    db.update(devices).set({ features: JSON.stringify(["timed_grants"]) }).where(eq(devices.id, tablet)).run();
    setGrantsCount(db, false);
    expect(userTimerContext(db, ada)).toMatchObject({ canGrant: true, grantsCount: false });
  });
});
