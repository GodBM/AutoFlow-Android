#!/bin/zsh
set -euo pipefail
root=${0:A:h}
sdk=${ANDROID_SDK_ROOT:-"$HOME/Library/Android/sdk"}
jdk=${JAVA_HOME:-"/Applications/Android Studio.app/Contents/jbr/Contents/Home"}
export JAVA_HOME="$jdk"
export ANDROID_HOME="$sdk"
(cd "$root" && ./gradlew --no-daemon domainTest assembleRelease --console plain)
# Releasing an update must never silently create a new identity on a fresh machine.
signing="${FOLD_FLOW_SIGNING_DIR:-"$HOME/Library/Application Support/Fold Flow Signing"}"
if [[ ! -s "$signing/release.p12" || ! -s "$signing/passphrase" ]]; then
    echo "Missing release signing files. Use ./gradlew assembleDebug for development." >&2
    exit 1
fi
version=$(sed -nE "s/^[[:space:]]*versionName '([^']+)'.*/\1/p" "$root/build.gradle")
artifact="AutoFlow-$version.apk"
out="$root/build"
apksigner="$sdk/build-tools/35.0.0/apksigner"
"$apksigner" sign --ks "$signing/release.p12" --ks-key-alias fold-flow \
    --ks-pass "file:$signing/passphrase" --v4-signing-enabled false --out "$out/$artifact" \
    "$out/outputs/apk/release/AutoFlow-release-unsigned.apk"
"$apksigner" verify --verbose --print-certs "$out/$artifact"
(cd "$out" && shasum -a 256 "$artifact" > "$artifact.sha256")
