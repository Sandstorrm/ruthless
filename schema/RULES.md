# Rule semantics

How the Guard evaluates the rules in a policy (`rules`, merged as in `MERGE.md`). The engine is `RuleEngine` in `android/core`; the server only stores rules and shows usage, it never decides.

## Time

- **Trusted clock.** The Guard does not read the wall clock directly. It keeps an anchor of (server time, `elapsedRealtime`, boot count) taken from the `Date` header of every server answer, and counts forward from it within a boot. After a reboot with no server contact it falls back to the wall clock, but never earlier than the latest time it has seen. So setting the clock back offline changes nothing.
- **Zone.** The device's own time zone, which is set from the network.
- **Day.** Counters run from `dailyResetTime` (default 04:00) to the next one. A day is named by the local date it started on, so with reset 04:00 the night of Monday 23:00 to Tuesday 03:00 is still Monday's day, `YYYY-MM-DD`.

## daily_limit

`{app, minutes}`. The app is suspended once it has been in the foreground `minutes` in the current day, counting this device plus what the User's other devices last reported for the same day (shared limits). If several rules name one app, the smallest wins. A penalty that subtracts time lowers the limit for the day (never below zero). Screen-off time does not count.

## schedule

`{app, days, from, to, mode}`, `mode` is `allow` (default) or `block`. A window opens at `from` on each of `days` (ISO weekday, 1 = Monday) and closes at `to`. If `to` is at or before `from` the window runs past midnight (so `from == to` is a whole day), and `days` names the day it opens on.

For one app, all its schedules combine: the app is blocked when any `block` window is open, or when it has `allow` windows and none is open. An app with no schedules is unaffected.

## volume_cap

`{maxPercent, headphoneMaxPercent?}`, percents of the media stream's range. The Guard keeps the media volume (`STREAM_MUSIC`) at or under the cap: it checks on every volume change, when an output is added or removed, when a policy is applied and in the timer loop as a backstop, and sets the volume back down when it is over. Other streams (ringer, alarm, notifications, calls) are not touched. The index allowed is the nearest step to the percent (a half rounds up, so 50% of 15 steps is step 8). While the media sound goes to headphones (wired, USB, Bluetooth, LE audio, hearing aid; Android cannot tell a Bluetooth speaker from headphones, so that counts too) the cap is `headphoneMaxPercent`, never above `maxPercent`, and `maxPercent` when there is none. With several rules, the smallest of each field wins. The panel writes one rule with the id `volume`, so a User's own rule replaces the shared one (and `enabled: false` switches it off for that User). A clamp is logged as `volume_clamped`, at most once every 30 s with the others counted in it.

## Timed grants

A grant makes an app accessible for a set time, whatever else blocks it: policy block, hidden, daily limit, schedule, restricted day. It ends at its time with no grace, and the app closes. Grants are kept on the device, survive reboots (by the trusted clock) and are not affected by policy changes. Whether time used during a grant counts towards a daily limit is a setting in the panel (`grantsCountTowardsLimits`, default yes). When it is off, that time is still recorded and shown, but the limit ignores it. A grant lasts from the moment it is given, not from when the app is opened, so a grant of 1 minute can be used for 14 seconds and still ends after the minute.

## Always-on apps

Bypass daily limits, schedules and penalties. They do not bypass a policy block (see `MERGE.md`).

## Precedence for one app

1. Protected packages (the Guard, home, keyboards, system) are never touched.
2. A running grant: accessible.
3. Policy block (`appAccess`): blocked, hidden or greyed as `blockedBehaviour` says.
4. Always-on: accessible.
5. Restricted day, daily limit exhausted, or schedule says no: suspended (greyed, whatever `blockedBehaviour` is).
6. Otherwise accessible.
