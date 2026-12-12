# android

One Gradle project, three modules:

- **core**: generated protocol models (`schema/`), the Kotlin policy merge (`policy/`, mirrors `server/src/lib/merge.ts`) and the Guard API client (`api/`).
- **guard**: the Guard app, running as Device Owner.
- **admin**: the Admin app (Compose, Material 3 Expressive), a client of the panel's `/api/admin` API. Packages `home`, `user`, `device`, `pairing`, `policy`, `logs`, `settings` and `alerts` are one screen area each; `net` holds the client, session and the change stream; `ui` the shared pieces. `./gradlew :admin:assembleDebug`. In a debug build, `adb shell am start -n me.sandstorm.ruthless.admin/.MainActivity --es server HOST:PORT --es token TOKEN` signs in with a token from the panel's `/api/dev-login`.

Needs a JDK (17 or newer) and the Android SDK with platform 37. Gradle 9.8 comes from the wrapper; AGP 9.5 and Kotlin 2.4.

```bash
cd android
echo "sdk.dir=$HOME/Android/Sdk" > local.properties   # gitignored
./gradlew :core:testDebugUnitTest :guard:testDebugUnitTest
./gradlew :guard:assembleDebug                         # guard/build/outputs/apk/debug/
```

`minSdk` is 36 (the tablets run Android 16). `targetSdk` is 37 for the Android 17 local network rules. The Guard's `versionCode` and `versionName` are the repo number in `schema/VERSION`, read at build time.

## How the Guard works

- `GuardService` is a foreground service. On start it enforces the cached policy, then syncs every 5 minutes and when the network returns. `WatchdogJobService` restarts it if it dies, and `BootReceiver` starts it at boot (before first unlock too).
- `GuardSync` reports capabilities, pulls the policy with `ifVersion`, and stores whatever the server sends (the server wins). The stored bundle is enforced while offline.
- `Enforcer` hides (`blockedBehaviour: hidden`) or suspends (`greyed`) apps the merged policy blocks, and restores them when it no longer does. `desiredStates` in `Enforcement.kt` holds the decision and is unit tested.
- Never touched, whatever the policy says: the Guard, the home launcher(s), enabled keyboards, `android` and `com.android.systemui`.
- A heartbeat goes out at once when the charger goes in or out (`heartbeatNow`), so the Server can ask the Docks to look and the panel shows docking without waiting for the next interval; for 5 s after the power broadcast it outranks the battery reading, which can lag.
- Live tools (`LiveToolHandlers.kt`, `ScreenshotService.kt`): `current_app` reads the front app from usage events (the launcher counts as none), `find_it` plays the default alarm sound on the alarm stream at full volume (volume caps only touch the music stream) and puts the volume back, `screenshot` goes through an accessibility service that declares no events and reads no screen content. Device Owner cannot turn it on: Android refuses to let the Guard grant itself `WRITE_SECURE_SETTINGS` (tried on the SM-X610, `setPermissionGrantState` returns false), so the Dock does it over ADB (`pm grant`, then adds the service to `enabled_accessibility_services`). With the permission the Guard keeps the service on itself (`ScreenshotService.enable`, at each sync and before each screenshot). The `screenshot` capability is reported only while the service is on, and again when it comes up. A screenshot is refused with the screen off.
- On Android 17 and later the Guard grants itself `ACCESS_LOCAL_NETWORK`. On Android 16 the permission does not exist and this is skipped.

## Logging

`EventLog` (`EventLog.kt`) is the Guard's one log: a SQLite queue in device-protected storage, written through `LogWriter` in core (hash chain, schema/LOGS.md). `EventCollectors` writes boot, heartbeats, screen, charging, installs, network, app usage and the tamper signs the Guard can detect on its own (clock jumps, extra users, boots without the Guard, a gap in heartbeats, USB debugging switched on against policy, the device admin being disabled, a blocked app reaching the foreground). Each sync uploads the queue and drops what the server confirms. The queue holds about two months of heartbeats offline.

- **App usage needs one adb command.** A Device Owner can't grant `PACKAGE_USAGE_STATS` (`setPermissionGrantState` returns false), and only the shell can set the app-op. Without it the Guard logs everything else and skips `app_usage`. The dock will do this during setup (plan step 15); until then:

  ```bash
  adb shell appops set me.sandstorm.ruthless.guard GET_USAGE_STATS allow
  ```

- Timestamps are the wall clock until the boot-relative clock arrives with the rule engine (plan step 13).
- `app_blocked_attempt` is not logged: Android gives a Device Owner no signal when a hidden or suspended app is tapped.

## Provisioning by hand (plan step 8)

The tablet needs a factory reset with no accounts. Then:

```bash
adb install -r guard/build/outputs/apk/debug/guard-debug.apk
adb shell dpm set-device-owner me.sandstorm.ruthless.guard/.GuardAdminReceiver
adb shell am broadcast -n me.sandstorm.ruthless.guard/.ProvisionReceiver \
  -a me.sandstorm.ruthless.guard.PROVISION --es server http://HOST:PORT --es token PAIRING_TOKEN
```

Get the pairing token from `POST /api/admin/users/{id}/pairing-tokens`. The broadcast prints `OK: paired as device ...` or the reason it failed. Add `--ez force true` to pair again.

Add `--es servers "URL1 URL2"` (the Server's whole address list, space separated, in the order to try) and `--es key BASE64` (the Server's public key) when the Server has them; the same two extras go with `ROTATE`. The Guard then pins the key and checks every address against it before a token is sent (`schema/IDENTITY.md`; `core/.../api/ServerIdentity.kt`, `ServerSet.kt`, `GuardApi.kt`). A Guard with no key pins the first one its Server proves itself with. The PIN screen's "Server addresses" card edits the list.

### Pairing by QR code (plan step 11b)

The Admin panel's pairing dialog shows a QR code with the Server URL (Settings > Server) and the token. An unpaired Guard shows a **Scan pairing code** button; `ScanActivity` reads the code (CameraX with the bundled ML Kit model, so no Google Play services) and pairs through the same `ProvisionReceiver.provision` the adb broadcast uses. The Guard asks for the camera when it first scans, and tries to grant it to itself as Device Owner.

### Updating the APK the Server hosts

The Server serves the Guard APK from `server/apk/ruthless-guard.apk`, which is not in git. The Docker build downloads the one that `server/apk/guard.json` pins (build code, SHA-256 and the URL of a GitHub Release asset). An update only installs over an existing Guard if the signing key is the same, so the hosted APK is always the release build, signed with your release key. The key and its passwords stay out of git: a properties file with `storeFile`, `storePassword`, `keyAlias` and `keyPassword`, at `.signing/release.properties` (ignored by git and Docker) or wherever `RUTHLESS_SIGNING_PROPERTIES` points. Without it the release build is not made.

After bumping `schema/VERSION` and pushing the commit (to `dev`, say), from the repo root:

```bash
scripts/publish-apk.sh               # builds :guard:assembleRelease, makes the GitHub Release, writes server/apk/guard.json
scripts/publish-apk.sh --apk FILE    # publish a build you already have
scripts/publish-apk.sh --dry-run     # check everything, upload nothing
```

Then commit `server/apk/guard.json` with the build. Each build is its own Release, named like the build (`1`, `1-79`; test builds are pre-releases) and never changed after it is made. To run a Server from source, put the file in place with `node server/scripts/fetch-guard-apk.mjs`.

## Things learned on a real tablet (SM-X610, Android 16)

- Samsung preloads such as Chrome and YouTube are "disabled until used": `ApplicationInfo.enabled` is false but they have a launcher icon. The Enforcer counts them.
- Settings has a fallback HOME activity, so only the default home app is protected, not every app that answers the HOME intent.
- Before the first unlock a package query returns only direct-boot-aware apps unless the direct boot flags are passed. The Enforcer passes them, and never restores an app the tablet does not list, so a short list can't undo a block.
- Android refuses `am force-stop` on the Device Owner app ("protected package").
- Hidden apps stay hidden across reboots (it is stored by the system), so a reboot with the server down keeps everything blocked.
- Allow Settings in the policy while testing, or Wireless debugging can't be re-enabled on the tablet.
