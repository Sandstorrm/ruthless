import { beforeEach, describe, expect, it } from "vitest";
import { openDb, type Db } from "@/db";
import { getServerUrls, serverTarget, setServerUrls } from "./server-addresses";
import { serverPublicKey } from "./server-key";
import { MAX_SERVER_URLS, parseServerUrls, pairingPayload, SERVER_URL_KEY } from "./server-url";
import { getSetting, setSetting } from "./settings";

let db: Db;
beforeEach(() => { db = openDb(":memory:"); });

describe("parseServerUrls", () => {
  it("cleans each address, drops repeats and keeps the order", () => {
    expect(parseServerUrls([" http://192.168.1.10:5377/ ", "https://ruthless.example.com", "http://192.168.1.10:5377"])).toEqual(["http://192.168.1.10:5377", "https://ruthless.example.com"]);
  });
  it("refuses a list with one bad address, a non-list or too many", () => {
    expect(parseServerUrls(["http://a.example", "nope"])).toBeNull();
    expect(parseServerUrls(["http://a.example", 3])).toBeNull();
    expect(parseServerUrls("http://a.example")).toBeNull();
    expect(parseServerUrls(Array.from({ length: MAX_SERVER_URLS + 1 }, (_, i) => `http://h${i}.example`))).toBeNull();
  });
  it("takes an empty list", () => expect(parseServerUrls([])).toEqual([]));
});

describe("the saved list", () => {
  it("is empty until one is saved", () => expect(getServerUrls(db)).toEqual([]));

  it("keeps the order and mirrors the first address as the Server URL", () => {
    setServerUrls(db, ["http://192.168.1.10:5377", "https://ruthless.example.com"]);
    expect(getServerUrls(db)).toEqual(["http://192.168.1.10:5377", "https://ruthless.example.com"]);
    expect(getSetting(db, SERVER_URL_KEY)).toBe("http://192.168.1.10:5377");
  });

  it("reads a Server that only ever had one address", () => {
    setSetting(db, SERVER_URL_KEY, "http://192.168.1.10:5377");
    expect(getServerUrls(db)).toEqual(["http://192.168.1.10:5377"]);
  });

  it("is cleared together with the Server URL", () => {
    setServerUrls(db, ["http://a.example", "http://b.example"]);
    setServerUrls(db, []);
    expect(getServerUrls(db)).toEqual([]);
    expect(getSetting(db, SERVER_URL_KEY)).toBeUndefined();
  });

  it("is read from the list, not from a stale single address", () => {
    setServerUrls(db, ["http://a.example", "http://b.example"]);
    setSetting(db, SERVER_URL_KEY, "http://stale.example");
    expect(getServerUrls(db)).toEqual(["http://a.example", "http://b.example"]);
  });
});

describe("serverTarget", () => {
  it("hands a Guard the first address, all of them and the key", () => {
    setServerUrls(db, ["http://a.example", "https://b.example"]);
    expect(serverTarget(db, "http://a.example")).toEqual({ serverUrl: "http://a.example", serverUrls: ["http://a.example", "https://b.example"], serverKey: serverPublicKey(db) });
  });
  it("falls back to the one address it is given", () => {
    expect(serverTarget(db, "http://a.example").serverUrls).toEqual(["http://a.example"]);
  });
});

describe("pairing QR payload", () => {
  it("adds the addresses and the key only when there is something to add", () => {
    expect(JSON.parse(pairingPayload("http://a.example", "t"))).toEqual({ ruthless: "pair", server: "http://a.example", token: "t" });
    expect(JSON.parse(pairingPayload("http://a.example", "t", { servers: ["http://a.example"], key: "K" }))).toEqual({ ruthless: "pair", server: "http://a.example", key: "K", token: "t" });
    expect(JSON.parse(pairingPayload("http://a.example", "t", { servers: ["http://a.example", "https://b.example"], key: "K" }))).toEqual({
      ruthless: "pair", server: "http://a.example", servers: ["http://a.example", "https://b.example"], key: "K", token: "t",
    });
  });
});
