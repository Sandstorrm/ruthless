import { describe, expect, it } from "vitest";
import { controlService, serviceState } from "./systemd";

describe("serviceState", () => {
  it("is unavailable off Linux and not installed without a unit file", () => {
    expect(serviceState({ platform: "darwin" })).toBe("unavailable");
    expect(serviceState({ platform: "linux", fileExists: () => false })).toBe("not installed");
  });

  it("asks systemd whether an installed service is active", () => {
    const asked: string[] = [];
    expect(serviceState({ platform: "linux", fileExists: () => true, run: (c, a) => (asked.push([c, ...a].join(" ")), 0) })).toBe("running");
    expect(serviceState({ platform: "linux", fileExists: () => true, run: () => 3 })).toBe("stopped");
    expect(asked).toEqual(["systemctl is-active --quiet ruthless-dock"]);
  });
});

describe("controlService", () => {
  it("uses sudo unless root", () => {
    const calls: string[] = [];
    controlService("restart", { isRoot: false, exec: (c, a) => calls.push([c, ...a].join(" ")) });
    controlService("stop", { isRoot: true, exec: (c, a) => calls.push([c, ...a].join(" ")) });
    expect(calls).toEqual(["sudo systemctl restart ruthless-dock", "systemctl stop ruthless-dock"]);
  });
});
