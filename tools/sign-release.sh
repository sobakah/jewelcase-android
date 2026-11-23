#!/bin/bash
# Builds the release APK and signs it with the release key (CLAUDE.md, Releasing):
#
#     tools/sign-release.sh
#
# The key's password comes from the GNOME keyring into an environment variable for apksigner
# only; it's never on a command line, in Gradle's caches or in the output. The keystore's path
# can be changed with JEWELCASE_MOBILE_KEYSTORE. Writes
# app/build/outputs/apk/release/jewelcase-mobile-<version>.apk and prints its certificate.
set -euo pipefail

root="$(cd "$(dirname "$0")/.." && pwd)"
keystore="${JEWELCASE_MOBILE_KEYSTORE:-$HOME/.local/share/jewelcase-mobile/release.jks}"
[ -f "$keystore" ] || { echo "No release key at $keystore" >&2; exit 1; }

cd "$root"
. tools/env.sh
./gradlew assembleRelease -q

version="$(sed -n 's/^val appVersion = "\(.*\)"$/\1/p' app/build.gradle.kts)"
tools="$(ls -d "$ANDROID_HOME"/build-tools/* | sort -V | tail -1)"
out="app/build/outputs/apk/release"
unsigned="$out/app-release-unsigned.apk"
aligned="$out/app-release-aligned.apk"
signed="$out/jewelcase-mobile-$version.apk"

"$tools/zipalign" -f -p 4 "$unsigned" "$aligned"
JC_RELEASE_PW="$(secret-tool lookup app jewelcase-mobile key release)" ||
    { echo "The key's password isn't in the keyring (secret-tool lookup app jewelcase-mobile key release)" >&2; exit 1; }
export JC_RELEASE_PW
# apksigner's own messages are shown only when it fails (it never prints the password).
if ! messages="$("$tools/apksigner" sign --ks "$keystore" --ks-key-alias jewelcase-mobile \
    --ks-pass env:JC_RELEASE_PW --out "$signed" "$aligned" 2>&1)"; then
    unset JC_RELEASE_PW
    echo "Signing failed:" >&2
    echo "$messages" | grep -v -i -E 'restricted method|native access|loadLibrary' >&2
    exit 1
fi
unset JC_RELEASE_PW
rm -f "$aligned" "$signed.idsig"

"$tools/apksigner" verify --print-certs "$signed" 2>/dev/null | grep -E 'DN|SHA-256|SHA-1'
echo "$signed"
