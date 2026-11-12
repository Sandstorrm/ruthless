import { describe, expect, it } from "vitest";
import { guardApkUrl, isLoopback, pairingPayload, parseServerUrl } from "./server-url";

describe("parseServerUrl", () => {
  it("keeps the origin and drops a trailing slash", () => {
    expect(parseServerUrl("http://192.168.1.10:3010/")).toBe("http://192.168.1.10:3010");
    expect(parseServerUrl("  https://mdm.example.com  ")).toBe("https://mdm.example.com");
  });

  it("keeps a path prefix, without its trailing slash", () => {
    expect(parseServerUrl("https://example.com/ruthless/")).toBe("https://example.com/ruthless");
  });

  it("rejects other schemes, logins, queries and junk", () => {
    for (const bad of ["", "192.168.1.10:3010", "ftp://x.com", "javascript:alert(1)", "http://u:p@x.com", "http://x.com/?a=1", "http://x.com/#a"]) {
      expect(parseServerUrl(bad), bad).toBeNull();
    }
  });
});

describe("isLoopback", () => {
  it("flags addresses a tablet can't use", () => {
    expect(isLoopback("http://localhost:3000")).toBe(true);
    expect(isLoopback("http://127.0.0.1:3000")).toBe(true);
    expect(isLoopback("http://[::1]:3000")).toBe(true);
    expect(isLoopback("http://192.168.1.10:3000")).toBe(false);
  });
});

describe("QR payloads", () => {
  it("carries the Server URL and token for the Guard's scanner", () => {
    expect(JSON.parse(pairingPayload("http://192.168.1.10:3010", "tok"))).toEqual({ ruthless: "pair", server: "http://192.168.1.10:3010", token: "tok" });
  });

  it("links the APK under the Server URL", () => {
    expect(guardApkUrl("http://192.168.1.10:3010")).toBe("http://192.168.1.10:3010/v1/guard.apk");
  });
});
