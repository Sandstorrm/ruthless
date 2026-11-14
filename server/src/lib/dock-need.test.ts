import { describe, expect, it } from "vitest";
import { needText, NEED_TEXT } from "./dock-need";

describe("needText", () => {
  it("is the plain sentence for every need but accounts, and for accounts the Dock did not describe", () => {
    expect(needText("new")).toBe(NEED_TEXT.new);
    expect(needText("accounts")).toBe(NEED_TEXT.accounts);
    expect(needText("accounts", [])).toBe(NEED_TEXT.accounts);
    expect(needText("busy", ["com.google"])).toBe(NEED_TEXT.busy);
  });

  it("names the accounts, and says where to look for one that Settings does not list", () => {
    expect(needText("accounts", ["com.google"])).toBe("Google account is signed in. Remove it in Settings > Accounts, or factory reset, so the Guard can become Device Owner.");
    const hidden = needText("accounts", ["com.facebook.auth.login"]);
    expect(hidden).toContain("Facebook account is signed in");
    expect(hidden).toContain("hides an account whose app is switched off");
    expect(needText("accounts", ["com.google", "com.google", "com.example.odd"])).toContain("Google, com.example.odd accounts are signed in");
  });
});
