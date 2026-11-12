import { describe, expect, it } from "vitest";
import { DEFAULT_PREFS, parsePrefs } from "./prefs";

describe("parsePrefs", () => {
  it("shows Dock names unless they were turned off, and package names only when turned on", () => {
    expect(parsePrefs(undefined)).toEqual(DEFAULT_PREFS);
    expect(parsePrefs("{nope")).toEqual(DEFAULT_PREFS);
    expect(DEFAULT_PREFS).toEqual({ showPackages: false, showDockNames: true });
    expect(parsePrefs(JSON.stringify({ showPackages: true }))).toEqual({ showPackages: true, showDockNames: true }); // A cookie from before the setting existed.
    expect(parsePrefs(JSON.stringify({ showDockNames: false }))).toEqual({ showPackages: false, showDockNames: false });
  });
});
