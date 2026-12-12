#!/usr/bin/env bash
# Publishes the Guard APK of the current build as a GitHub Release and pins it for the Server (server/apk/guard.json).
#
#   scripts/publish-apk.sh                   build the release APK (android/, needs .signing/release.properties), then publish
#   scripts/publish-apk.sh --apk FILE        publish this APK instead of building one
#   scripts/publish-apk.sh --dry-run         do everything except the upload and the pin file
#
# The release is named after the build (schema/VERSION and schema/RELEASES): "1" for a release, "1-79" for a test build, which is
# marked as a pre-release. A Release is never changed after it is made: publishing the same name again stops. The tag points
# at HEAD, so push HEAD (to dev, say) first. Afterwards commit server/apk/guard.json with the build.
set -euo pipefail
cd "$(dirname "$0")/.."

apk="" dry=0
while [ $# -gt 0 ]; do
  case "$1" in
    --apk) apk="${2:?--apk needs a file}"; shift 2 ;;
    --dry-run) dry=1; shift ;;
    *) echo "Unknown option: $1" >&2; exit 2 ;;
  esac
done

code=$(tr -d '[:space:]' < schema/VERSION)
name=$(node --input-type=module -e '
  import { readFileSync } from "node:fs";
  import { parseReleaseLines, versionName } from "./.github/scripts/image-tags.mjs";
  console.log(versionName(Number(process.argv[1]), parseReleaseLines(readFileSync("schema/RELEASES", "utf8"))));
' "$code")
repo=$(gh repo view --json nameWithOwner --jq .nameWithOwner)

if [ -z "$apk" ]; then
  (cd android && ./gradlew :guard:assembleRelease)
  apk=android/guard/build/outputs/apk/release/guard-release.apk
fi
[ -f "$apk" ] || { echo "No APK at $apk" >&2; exit 1; }

# The APK must be the release build, signed with the release key (a debug-signed one would not update installed tablets).
sdk="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Library/Android/sdk}}"
apksigner=$(ls -d "$sdk"/build-tools/*/apksigner 2>/dev/null | tail -1 || true)
if [ -n "$apksigner" ]; then
  certs=$("$apksigner" verify --print-certs "$apk")
  echo "$certs" | grep -E 'certificate DN|SHA-256' | head -2
  if echo "$certs" | grep -q 'Android Debug'; then echo "Debug-signed APK: build with the release key (.signing/release.properties)." >&2; exit 1; fi
else
  echo "apksigner not found: the signing key was not checked." >&2
fi

sha=$(shasum -a 256 "$apk" | cut -d' ' -f1)
url="https://github.com/$repo/releases/download/$name/ruthless-guard.apk"
flags=(); [[ "$name" =~ ^[0-9]+$ ]] || flags+=(--prerelease)
echo "Build code $code, release $name, sha256 $sha"

if [ "$dry" = 1 ]; then echo "Dry run: would publish $url"; exit 0; fi

if git branch -r --contains HEAD | grep -q .; then :; else echo "HEAD is not pushed: push it first, the release tag points at it." >&2; exit 1; fi
# The asset is named after the file, not after a #label, and the pinned URL needs it to be ruthless-guard.apk.
asset_dir=$(mktemp -d)
cp "$apk" "$asset_dir/ruthless-guard.apk"
gh release create "$name" "$asset_dir/ruthless-guard.apk" --target "$(git rev-parse HEAD)" --title "Ruthless $name" \
  --notes "Guard APK for build code $code (SHA-256 \`$sha\`). The Server image downloads this file; its hash is pinned in server/apk/guard.json." "${flags[@]}"

printf '{\n  "code": %s,\n  "name": "%s",\n  "sha256": "%s",\n  "url": "%s"\n}\n' "$code" "$name" "$sha" "$url" > server/apk/guard.json
echo "Wrote server/apk/guard.json. Commit it with the build."
