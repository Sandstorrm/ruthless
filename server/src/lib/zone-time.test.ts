import { describe, expect, it } from "vitest";
import { dayKeyAt, isValidZone, latestAt, zonedMoment } from "./zone-time";

const utc = (s: string) => Date.parse(`${s}Z`);

describe("zonedMoment", () => {
  it("is plain UTC in UTC", () => {
    expect(zonedMoment("UTC", { y: 2026, m: 11, d: 12 }, "21:00")).toBe(utc("2026-11-12T21:00:00"));
  });
  it("follows the offset of the zone, winter and summer", () => {
    expect(zonedMoment("Europe/London", { y: 2026, m: 1, d: 15 }, "21:00")).toBe(utc("2026-01-15T21:00:00"));
    expect(zonedMoment("Europe/London", { y: 2026, m: 7, d: 15 }, "21:00")).toBe(utc("2026-07-15T20:00:00"));
    expect(zonedMoment("America/New_York", { y: 2026, m: 11, d: 12 }, "21:00")).toBe(utc("2026-11-13T02:00:00"));
  });
  it("lands on the right side of a clock change", () => {
    // London clocks go forward on 2026-03-29 at 01:00: 02:30 exists once, as 01:30 UTC.
    expect(zonedMoment("Europe/London", { y: 2026, m: 3, d: 29 }, "02:30")).toBe(utc("2026-03-29T01:30:00"));
    // And back on 2026-10-25: 21:00 that evening is plain winter time.
    expect(zonedMoment("Europe/London", { y: 2026, m: 10, d: 25 }, "21:00")).toBe(utc("2026-10-25T21:00:00"));
  });
});

describe("latestAt", () => {
  it("is today's time once it has passed and yesterday's before", () => {
    expect(latestAt(utc("2026-11-12T22:00:00"), "UTC", "21:00")).toBe(utc("2026-11-12T21:00:00"));
    expect(latestAt(utc("2026-11-12T08:00:00"), "UTC", "21:00")).toBe(utc("2026-11-11T21:00:00"));
  });
});

describe("dayKeyAt", () => {
  it("names the day by the date it started on, with the reset at 04:00", () => {
    expect(dayKeyAt(utc("2026-11-12T23:00:00"), "UTC", "04:00")).toBe("2026-11-12");
    expect(dayKeyAt(utc("2026-11-13T03:59:00"), "UTC", "04:00")).toBe("2026-11-12");
    expect(dayKeyAt(utc("2026-11-13T04:00:00"), "UTC", "04:00")).toBe("2026-11-13");
  });
  it("uses the wall clock of the zone", () => {
    expect(dayKeyAt(utc("2026-11-13T02:00:00"), "America/New_York", "04:00")).toBe("2026-11-12"); // 21:00 on the 12th.
  });
});

describe("isValidZone", () => {
  it("accepts IANA names and refuses nonsense", () => {
    expect(isValidZone("Europe/London")).toBe(true);
    expect(isValidZone("Mars/Olympus")).toBe(false);
  });
});
