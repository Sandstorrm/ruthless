# Policy merge rules

The Guard receives `shared` and `user` unmerged (`PolicyBundle`) and computes the effective policy itself, so it can enforce offline. The server uses the same rules for the admin preview. Kotlin (core) and TypeScript (server) must implement them identically.

General rule: a setting that is present in the User policy wins over the shared policy. Absent means "not set here", so the shared value (or the default in `openapi.yaml`) applies.

## Per field

| Field | Rule |
|---|---|
| Scalars (`showSystemApps`, `dailyResetTime`, `playStoreEnabled`) | User value if present, else shared. Defaults when neither sets it: `showSystemApps` false, `dailyResetTime` 04:00, `playStoreEnabled` **true**. |
| `alwaysOnApps` | User list replaces the shared list if the User sets one (even an empty list). |
| `appSettings` | Merged per app id. A User entry replaces the shared entry for that app only. |
| `restrictions` | Merged key by key. `blockInstalls` defaults to on. |
| `rules` | Merged by rule `id`. A User rule replaces the shared rule with the same id. `enabled: false` switches a shared rule off for that User. The effective list keeps only enabled rules, in this order: shared rules (replaced in place), then User-only rules in their own order. |
| `mode`, `apps`, `blockedBehaviour` | Shared only. A User policy cannot change them. |
| `pin` | Never merged. The server picks the User's PIN if set, else the shared one, and sends only its hash as `pinHash`. A User with `pinOff` has none (`pinHash` null) whatever the shared policy says; `pinOff` itself is not sent to devices. |

## App access

A User's own lists always override the shared policy, whatever its mode. For each manageable app:

1. If the app is in the User `blacklist`: **blocked**. This wins even if it is also in the User `whitelist`.
2. Else if the app is in the User `whitelist`: **allowed**.
3. Else by the shared policy:
   - `mode: whitelist`: allowed if the app is in `apps`, otherwise blocked.
   - `mode: blacklist`: blocked if the app is in `apps`, otherwise allowed.

Which apps are manageable: any app with a launchable home screen icon. Other system apps are left alone unless the effective `showSystemApps` is true.

Always-on apps bypass timers and penalties only. They do not bypass blocking.

## Example

Shared: `mode: blacklist`, `apps: [chrome, youtube]`. User: `whitelist: [youtube]`, `blacklist: [tiktok]`.

- youtube: allowed (rule 2).
- tiktok: blocked (rule 1).
- chrome: blocked (rule 3).
- anything else: allowed (rule 3).
