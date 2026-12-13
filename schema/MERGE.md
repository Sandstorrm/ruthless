# Policy merge rules

The Guard receives `shared` and `user` unmerged (`PolicyBundle`) and computes the effective policy itself, so it can enforce offline. The server uses the same rules for the admin preview. Kotlin (core) and TypeScript (server) must implement them identically.

General rule: a setting that is present in the User policy wins over the shared policy. Absent means "not set here", so the shared value (or the default in `openapi.yaml`) applies.

## Per field

| Field | Rule |
|---|---|
| Scalars (`showSystemApps`, `dailyResetTime`) | User value if present, else shared. Defaults when neither sets it: `showSystemApps` false, `dailyResetTime` 04:00. |
| `alwaysOnApps` | User list replaces the shared list if the User sets one (even an empty list). |
| `appSettings` | Merged per app id. A User entry replaces the shared entry for that app only. |
| `restrictions` | Merged key by key. `blockInstalls` and `blockUserSwitching` default to on. |
| `rules` | Merged by rule `id`. A User rule replaces the shared rule with the same id. `enabled: false` switches a shared rule off for that User. The effective list keeps only enabled rules, in this order: shared rules (replaced in place), then User-only rules in their own order. |
| `timeout` | `allow`, `message` and `warnMinutes` are merged separately: the User's value if present, else the shared one. Defaults: `allow` none, `message` empty, `warnMinutes` 0. |
| `newApps` | `access` and `timer` are merged separately: the User's value if present, else the shared one. A User's `timer` replaces the shared template as a whole (an empty `{}` means no limits). |
| `mode`, `apps`, `blockedBehaviour`, `knownApps` | Shared only. A User policy cannot change them. |
| `pin` | Never merged. The server picks the User's PIN if set, else the shared one, and sends only its hash as `pinHash`. The shared PIN always exists (the Server makes a random 6-digit one when none is set), so `pinHash` is never null. `pinOff` is no longer used: the Server ignores it and does not send it to devices. |

## App access

A User's own lists always override the shared policy, whatever its mode. For each manageable app:

1. If the app is in the User `blacklist`: **blocked**. This wins even if it is also in the User `whitelist`.
2. Else if the app is in the User `whitelist`: **allowed**.
3. Else by the shared policy:
   - `mode: whitelist`: allowed if the app is in `apps`, otherwise blocked.
   - `mode: blacklist`: blocked if the app is in `apps`, otherwise allowed.

Which apps are manageable: any app with a launchable home screen icon. Other system apps are left alone unless the effective `showSystemApps` is true.

Always-on apps bypass timers and penalties only. They do not bypass blocking.

## New apps

`knownApps` (shared) is the list of apps the policy has already decided on, and the effective `newApps` (merged as above) says what an app gets when it first turns up. A User's own lists still override a new app like any other.

An app is **new** when `knownApps` is present and the app is in neither `knownApps` nor the shared `apps`. With `knownApps` absent no app is new.

A new app's level is:

- **always** if it is a system app with no launcher icon (the ones the System apps filter reveals), whatever `newApps` says;
- else `newApps.access`: `blocked` (the default), `allowed` or `always`.

A new app is then treated as if it were in the lists like this, so the rules above apply to it unchanged:

| Level | `apps` (whitelist mode) | `apps` (blacklist mode) | `alwaysOnApps` |
|---|---|---|---|
| blocked | not listed | listed | no |
| allowed | listed | not listed | no |
| always | listed | not listed | listed |

Separately, `newApps.timer` (a limit and time windows, independent of the access) gives every new app its own rules, as timers on any app are independent of its access: a `daily_limit` `limit:<app>` for `limitMinutes`, and a `schedule` `window:<app>:new<i>` for each window. The exception is the system apps with no icon, which get none (they are always-on, and would only fill the policy with rules).

Two parties apply this and must agree:

- **The Guard** applies it at once to every installed app that is new, in memory, even offline.
- **The Server** applies it when a device first reports an app (and once, to the first inventory it ever receives: every app in it is known, except system apps with no icon, which start as always). It writes the result into the shared policy using the shared `newApps` and adds the app to `knownApps`, so from then on it is an ordinary app with its own row. Apps that are in `apps` but not in `knownApps` are only added to `knownApps`. For a User whose own `newApps` gives a different level or timer, it also writes the difference into that User's own lists and rules (`whitelist`, `blacklist`, `alwaysOnApps`, and rules that replace or switch off the shared ones), so the User ends up with what the Guard would have given them. A User with their own `alwaysOnApps` list also gets the new system apps added to it.

Changing `newApps` later does not touch apps that are already known.

## Example

Shared: `mode: blacklist`, `apps: [chrome, youtube]`. User: `whitelist: [youtube]`, `blacklist: [tiktok]`.

- youtube: allowed (rule 2).
- tiktok: blocked (rule 1).
- chrome: blocked (rule 3).
- anything else: allowed (rule 3).
