# Rule semantics

How the Guard evaluates the rules in a policy (`rules`, merged as in `MERGE.md`). The engine is `RuleEngine` in `android/core`; the server only stores rules and shows usage, it never decides.

## Time

- **Trusted clock.** The Guard does not read the wall clock directly. It keeps an anchor of (server time, `elapsedRealtime`, boot count) taken from the `Date` header of every server answer, and counts forward from it within a boot. After a reboot with no server contact it falls back to the wall clock, but never earlier than the latest time it has seen. So setting the clock back offline changes nothing.
- **Zone.** The device's own time zone, which is set from the network.
- **Day.** Counters run from `dailyResetTime` (default 04:00) to the next one. A day is named by the local date it started on, so with reset 04:00 the night of Monday 23:00 to Tuesday 03:00 is still Monday's day, `YYYY-MM-DD`.

## daily_limit

`{app, minutes}`. The app is suspended once it has been in the foreground `minutes` in the current day, counting this device plus what the User's other devices last reported for the same day (shared limits). If several rules name one app, the smallest wins. A penalty that subtracts time lowers the limit for the day (never below zero; see Penalties). Screen-off time does not count.

## schedule

`{app, days, from, to, mode}`, `mode` is `allow` (default) or `block`. A window opens at `from` on each of `days` (ISO weekday, 1 = Monday) and closes at `to`. If `to` is at or before `from` the window runs past midnight (so `from == to` is a whole day), and `days` names the day it opens on.

For one app, all its schedules combine: the app is blocked when any `block` window is open, or when it has `allow` windows and none is open. An app with no schedules is unaffected.

## volume_cap

`{maxPercent, headphoneMaxPercent?}`, percents of the media stream's range. The Guard keeps the media volume (`STREAM_MUSIC`) at or under the cap: it checks on every volume change, when an output is added or removed, when a policy is applied and in the timer loop as a backstop, and sets the volume back down when it is over. Other streams (ringer, alarm, notifications, calls) are not touched. The index allowed is the nearest step to the percent (a half rounds up, so 50% of 15 steps is step 8). While the media sound goes to headphones (wired, USB, Bluetooth, LE audio, hearing aid; Android cannot tell a Bluetooth speaker from headphones, so that counts too) the cap is `headphoneMaxPercent`, never above `maxPercent`, and `maxPercent` when there is none. With several rules, the smallest of each field wins. The panel writes one rule with the id `volume`, so a User's own rule replaces the shared one (and `enabled: false` switches it off for that User). A clamp is logged as `volume_clamped`, at most once every 30 s with the others counted in it.

## docking

`{deadline, durationMinutes?, penalty}`. Not evaluated by the Guard: the **Server** decides, because only a Dock can tell a device is on the dock rather than on any charger (the Guard cannot). The device has to be docked, meaning an online Dock sees it charging, at `deadline` (a time of day in the Server's time zone setting) and, when `durationMinutes` is set, to have stayed docked for that long after it. The Server tracks how long each device has been docked without a break (a gap of under 2 minutes, a USB hiccup, does not end the stay) and checks each rule once per device and deadline, as soon as the deadline plus the stay has passed. It is judged within 2 hours of being due; later (the Server was down) it is skipped.

- **Docked**: an online Dock sees the device charging now, and has seen it docked since the deadline or before. Nothing happens.
- **Missed**: a Dock is online but the device is not docked, or only got docked after the deadline. The rule's `penalty` (`subtract_time`, `restricted_day`, or `none`, which gives nothing and leaves the miss in the log) is given to that device for the **next counting day**: the day after the one the deadline fell in (with the reset at 04:00, a deadline at 21:00 on Monday or at 02:00 on Tuesday both fall in Monday's day, so the penalty is for Tuesday's day, which starts at 04:00 on Tuesday).
- **Not checked**: no Dock was online, or the device was not set up or paired through a Dock (so the Server has no serial to look for). Never a penalty. Both are written to the device's log as `docking_checked`.

A device paired after the deadline is not judged for it. Docking can be switched off per device (`devices.docking_enabled`, the Docking card on a User's page). Like any rule, a User's rule with the same id replaces the shared one and `enabled: false` switches it off. The penalty applies to that device only, even though daily limits are shared across a User's devices.

## Penalties

The Server hands the Guard the recent penalties of its device in the policy bundle (`penalties`: `id`, `day`, `type`, `minutes?`). The Guard applies the ones whose `day` is the counting day it is in, with no clock of its own to consult: `subtract_time` takes `minutes` off every daily limit that day (the engine's `penaltyMs`, never below zero; amounts add up), and `restricted_day` suspends every app that is not always-on until the daily reset (`restrictedDay`). Always-on apps bypass both, and a running grant beats both. An admin can take a penalty back from the panel; the cancellation is logged.

## Play Store

The Play Store (`com.android.vending`) is an ordinary app: the app lists decide whether it is allowed or blocked, and the rules (limits, schedules, restricted days) apply to it. The one exception is the `playStoreWhileDocked` setting, sent in the policy bundle (one switch in the panel's Settings for every User, **on** by default; absent means true): while the device is **docked and its screen is off**, a Play Store the lists block is let past them, so it can update apps in the background overnight (a restricted day, limit or schedule still suspends it). While docked with the screen on it is blocked again, so nobody can open it; it is unblocked again when the screen turns off. (An update in progress when the screen turns on may stop and retry.) A blocked Play Store that comes to the front is logged like any blocked app, with reason `policy`. Guards before version 75 logged `play_store` and `play_store_screen_on`, which the panel still words. Docked, for the Guard, is the Server saying so in the bundle (`docked`: an online Dock sees this device charging) and the device charging right now, so a stale answer cannot outlive the charger. Block installs is lifted (the restriction is cleared) in the same window, docked with the screen off, so installs and updates happen overnight; it returns when the screen turns on or the device leaves the dock. The Guard logs each change as `docked`. When a policy switch, the charger or the screen changes, the Guard re-enforces within a second or two.

## Token rotation

Once a night, for each device an online Dock (version 33 or newer) sees docked, the Server makes a new device token and queues `rotate_token` for that Dock: `{serial, serverUrl, deviceToken}`, where `serverUrl` is the Server URL setting, the address devices should use. The Dock gives it to the Guard with a broadcast over ADB. The Guard tries it against the Server and keeps token and address only if the Server accepts, so a wrong address locks nobody out. The old token is revoked when the new one is first used. A device that is not docked at 03:00 (the rotation is due from then, in the Server's time zone) rotates the next time it is docked, and then not again until the next night. Nothing rotates until a Server URL is set.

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

## A device paired without a Dock

A device paired with the Guard app or in Android's setup wizard is Device Owner and enforces blocking, but the Guard cannot give itself usage access (so no time limits or usage log), the screenshot service or the battery exemption. It says so: each heartbeat carries the hardware `serial` and a `missing` list. The Server stores the serial on the device (and takes it off any other device that had it, since that is the same hardware paired before). When a Dock reports that it sees a device (state `device`) whose Guard lists something as missing, the Server queues `tune_guard` for that Dock, at most once every 30 minutes per device. The Dock grants the three and sets the display. The serial also lets the device show as Docked.
