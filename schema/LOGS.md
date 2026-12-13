# Log chain and events

Every Guard keeps one append-only log per device. Entries are numbered and hash-chained, queued locally, and uploaded oldest first to `POST /v1/logs` whenever the server is reachable. Kotlin (`core/.../log/LogChain.kt`) and TypeScript (`server/src/lib/log-chain.ts`) must produce identical hashes. `testvectors/log-chain.json` holds cases that both test suites check.

## Hash

```
hash = lowercase hex SHA-256 of the UTF-8 string
       "{seq}|{ts}|{bootElapsedMs or 0}|{type}|{canonical data}|{prevHash}"
```

`prevHash` is the previous entry's `hash`, or 64 zeros for `seq` 1. `canonical data` is the RFC 8785 (JCS) form of `data`: object keys sorted by UTF-16 code units, no whitespace, strings escaped as `JSON.stringify` does.

Numbers in `data` are integers with an absolute value below 2^53. The Guard refuses to log anything else. That keeps JCS number formatting trivial and identical in both languages.

## What the server checks

For each uploaded entry, oldest first:

| Case | Result |
|---|---|
| `seq` is at or below the stored head and the hash matches the stored entry | Ignored (a retry). |
| `seq` is at or below the stored head and the hash differs | `bad_hash` flag at that `seq`. History was rewritten, or the Guard lost its counter. The entry is not stored. |
| `seq` is more than head + 1 | `gap` flag at the first missing `seq`. The entry is stored. |
| `hash` is not what the fields hash to | `bad_hash` flag. The entry is stored. |
| `prevHash` is not the stored head's `hash` (next in line only) | `bad_prev_hash` flag. The entry is stored. |
| `ts` is more than 2 seconds below the previous entry's `ts` | `clock_moved_back` flag. The entry is stored. |

Flagged entries are stored anyway, because the log is proof and a broken chain is worth reading. After any entry the head moves to it, so one break produces one flag. `acceptedThroughSeq` is the head.

## One chain per server

A device can move between servers (the dock it is plugged into decides, see the spec). The Guard keeps one chain per server: entries are written to the chain of the server it is paired with, and a server only ever sees its own run. When the Guard switches to a server (`rotate`), it uploads an empty batch to read that server's head (`acceptedThroughSeq` and `headHash`) and, if it has not written to that chain yet, carries on from it; coming back to a server resumes the chain the Guard kept for it. Pairing starts a new chain, as before.

## Retention

Entries older than 90 days are deleted daily (`RUTHLESS_LOG_RETENTION_DAYS` overrides). Tamper entries and entries named by a flag are kept for 365 days. The chain head is stored apart from the entries, so deleting old ones never looks like a gap.

## Event types and their `data`

Written by the Guard. A newer Guard may send other types; the server stores them as is.

| Type | `data` |
|---|---|
| `heartbeat` | Written only by Guards before version 18 (`bundleVersion`, `batteryPercent`, `charging`, `online`). Newer Guards send a heartbeat as a request (`POST /v1/device/heartbeat`), not a log entry. |
| `boot` | `bootCount` |
| `policy_applied` | `bundleVersion` |
| `app_usage` | `package`, `startTs`, `endTs`, `durationMs`: one foreground session of a second or more. Written when the session ends, at the next poll (every 5 minutes). Needs the usage-access app-op (`android/README.md`). |
| `screen_on`, `screen_off` | none |
| `charging_start`, `charging_stop` | `batteryPercent`, `plugged` (`ac`, `usb`, `wireless`, `dock`, `other`, `none`) |
| `app_installed` | `package`, `replaced` (bool: an update) |
| `app_removed` | `package` |
| `network_changed` | `connected` (bool), `transport` (`wifi`, `cellular`, `ethernet`, `other`, `none`) |
| `pin_attempt` | `success` (bool), `lockedMs` (set on a wrong PIN that started a lockout). Not a tamper sign: Users will try often. |
| `setup` | `version`, `deviceId`, `userId`, `osVersion`, `batteryExempt` (whether Android lists the Guard as exempt from battery optimization; the Dock sets that over ADB just before pairing). Written when the Guard pairs, so a device that is set up again shows a fresh start in its history. Pairing also starts a new chain: the Guard hands what it still holds to its old device if it can, then numbers from 1 again, because the server knows a new device only from its first entry. |
| `timeout_started` | `minutes` (left out: until ended), `warnMinutes`. Written by the server when an admin starts a timeout, or makes it longer (`extended`: true). Outside the hash chain: its `seq` is negative. |
| `timeout_ended` | `by` (`admin`, written by the server; `pin` or `time`, written by the Guard). |
| `removal_started` | `version`. The hidden removal screen began removing the Guard. Uploaded, with the unregister call, before anything is undone. |
| `removal_requested` | `online` (bool). Written by the server, not the Guard, when the admin asks for the device to be removed. Outside the hash chain: its `seq` is negative. |
| `flags_dismissed` | `count`, `kinds`. Written by the server when an admin dismisses the open chain problems of a device. Outside the hash chain, like the server's other entries. |
| `device_forgotten` | `reason` (`no_reconnect`, or `admin` when the admin used Remove now). Written by the server when a device asked to remove itself did not reconnect within 24 hours, or the admin stopped waiting. Same negative `seq`. |
| `docked` | `docked` (bool). The Guard counted the device as docked (the Server says an online Dock sees it, and it is charging) or stopped doing so. |
| `docking_checked` | `ruleId`, `result` (`docked`, `missed`, `not_checked`), `deadlineAt`, `stayMinutes`?, `reason`? (for `not_checked`). Written by the server at a docking deadline. Outside the hash chain, negative `seq`. |
| `dock_problem` | `command` (`tune_guard`, `setup_tablet`, `pair_tablet`, `update_guard_adb`), `problems` (one sentence each). Written by the server when a Dock reports what it could not set on the device, or could not do at all for the two nobody waits on. The same problems are written once a day. Negative `seq`. |
| `penalty_given` | `penaltyId`, `type`, `minutes`?, `day`, `ruleId`. Written by the server when a missed deadline gives a penalty. Negative `seq`. |
| `penalty_cancelled` | `penaltyId`, `type`, `day`. Written by the server when an admin takes a penalty back. Negative `seq`. |
| `guard_update` | `from`, `to`. The Guard checked the APK of an `update_guard` command and started installing it. Written just before the install, which ends the process. |
| `guard_updated` | `version`. The new Guard started after an `update_guard` install. |
| `guard_update_failed` | `to`, `reason` (the installer's message). The install after a checked download did not go through; the command had already been acked `done`. |
| `live_connected` | `replacedPrevious` (bool). Written by the server when the device's live connection opens. Negative `seq`, outside the hash chain. |
| `live_disconnected` | `cause` (`replaced`, `no_pong`, `lost`, `closed`, `removed`), `code` (the WebSocket close code), `upMs`. Written by the server when the connection ends. `lost` is a close with no goodbye (the network, or the Guard's process). A server restart ends every connection without an entry; the next `live_connected` after it is the sign. Negative `seq`. |
| `live_refused` | `action` (`find_it`, `screenshot`...), `reason` (`offline`: no live connection; `timeout`: sent but not answered), `lastSeenMs` (how long before, the device was last heard from by any request). Written by the server when a live action from the panel is turned away. At most one per device, action and reason every 30 s, and never for the app-in-front poll. Negative `seq`. |
| `live_opened` | `afterFailures` (failed tries since it was last open), `downMs` (null if it was not down). The Guard's live channel opened. |
| `live_closed` | `upMs`, `code`?, `reason`?, `error`?. The Guard's live channel ended after being open. |
| `live_failed` | `error`, `httpCode`?. A try to open the live channel failed. Only the first of an outage is logged; the count comes with the next `live_opened`. |
| `service_started` | `version`, `reason` (`boot`, `locked_boot`, `package_replaced`, `watchdog`, `restarted_by_system`, `other`), then what Android says about the Guard: `screenOn`, `doze`, `powerSave`, `batteryExempt`, `backgroundRestricted`, `standbyBucket`. Written each time the Guard's process starts its service. |
| `doze_changed` | `idle` (bool). The device entered or left Doze. |
| `power_save_changed` | `on` (bool). Power saving turned on or off. |
| `guard_update_committed` | `to`, `sessionId`, and the same power facts as `service_started`. The Guard handed the install to Android. |
| `guard_update_session` | `sessionId`, `event` (`active`, `inactive`, `finished`), `success`? (for `finished`). What Android does with the install session while this process lives. |
| `guard_update_status` | `status` (the installer's status code, 0 is success, -1 waiting for the user), `message`?. Every answer of the installer, not only failures. |
| `token_rotated` | `serverChanged` (bool). The Guard took a new device token (and Server address) from the Dock's nightly rotation. |
| `server_pinned` | (no data). The Guard kept the Server's public key, after the first call whose answer was signed with it (a Guard paired before the identity check). See `IDENTITY.md`. |
| `server_check_failed` | `address`, `reason`. An address did not prove it is the Server (no signature, a bad one, or no `/v1/hello`), so the Guard sent it no token. Logged once per address until it works again. |
| `installs_override` | `durationMs`: the PIN screen lifted Block installs for that long |
| `grant` | `action` (`start`, `extend`, `revoke`), `package`, `minutes` (0 for a revoke), `endsAt` (trusted epoch ms; 0 for a revoke). A timed grant changed, from a command. |
| `rule_blocked` | `package`, `reason` (`daily_limit`, `schedule`, `restricted_day`). A rule just began blocking the app. |
| `volume_clamped` | `fromPercent`, `toPercent`, `capPercent` (of the stream's range), `headphones` (the sound was going to headphones), `more` (further clamps in the 30 s after the last entry, which are counted, not logged). The Guard lowered the media volume to the cap. |
| `tamper` | `kind` plus details, below |

`tamper` kinds:

| Kind | Meaning | Details |
|---|---|---|
| `time_changed` | The wall clock jumped by more than 2 minutes. | `deltaMs` |
| `usb_debugging_changed` | USB debugging changed while the policy forbids it. | `enabled` |
| `user_count_changed` | A user was added or removed. | `count`, `previous` |
| `boots_without_guard` | The device booted more than once since the last entry. Safe mode or a dead Guard. | `missed` |
| `blocked_app_foreground` | An app the policy or the rules block came to the front. It should have been hidden or suspended and unable to open. Checked on every app that opens, apart from ones that opened before the block took hold; the same app is logged at most once every 30 seconds. | `package`, `reason` (`policy`, `play_store`, `daily_limit`, `schedule`, `restricted_day`), `state` (`hidden` or `suspended`) |
| `guard_gap` | The Guard stopped logging for longer than three maintenance checks (15 minutes) within one boot. | `gapMs` |
| `admin_disabled` | The Guard's device admin was disabled. | none |
