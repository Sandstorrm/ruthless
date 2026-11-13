import { describe, expect, it } from "vitest";
import { notifyPanel, onPanelChange } from "./panel-events";

describe("panel events", () => {
  it("tells every listener, and stops after it is removed", () => {
    let a = 0, b = 0;
    const offA = onPanelChange(() => a++);
    const offB = onPanelChange(() => b++);
    notifyPanel();
    offA();
    notifyPanel();
    offB();
    notifyPanel();
    expect([a, b]).toEqual([1, 2]);
  });

  it("drops a listener that throws, and still tells the others", () => {
    let ok = 0;
    onPanelChange(() => { throw new Error("closed"); });
    const off = onPanelChange(() => ok++);
    notifyPanel();
    notifyPanel();
    off();
    expect(ok).toBe(2);
  });
});
