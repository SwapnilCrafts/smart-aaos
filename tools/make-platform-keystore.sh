#!/usr/bin/env bash
#
# Converts the AOSP platform key (platform.pk8 + platform.x509.pem) into a
# PKCS#12 keystore Gradle can sign with, so :vehicle-hmi builds come out
# platform-signed from the normal Run button.
#
# AOSP ships keys as a raw DER PKCS#8 private key plus a PEM certificate -
# the format signapk / apksigner take. Gradle's signingConfig wants a
# keystore, hence this one-time conversion.
#
# This is the PUBLIC AOSP test key. It only matches emulator images whose
# `getprop ro.build.tags` says test-keys. A production car uses the OEM's own
# platform key, which never leaves their signing infrastructure.
#
# Output: ~/.android/smartaaos-platform.jks (store + key password "android",
# alias "platform") - outside the repo on purpose.
#
set -euo pipefail

KEYDIR=${KEYDIR:-$HOME/Documents/AndroidProjects/aosp-reference/aosp-build-keys/target/product/security}
OUT=${OUT:-$HOME/.android/smartaaos-platform.jks}
PASS=android

[ -f "$KEYDIR/platform.pk8" ] || {
    echo "platform.pk8 not found in $KEYDIR"
    echo "Run tools/install-systemui-overlay.sh once (it fetches the keys), or set KEYDIR."
    exit 1
}

tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT

# DER PKCS#8 -> PEM private key
openssl pkcs8 -inform DER -nocrypt -in "$KEYDIR/platform.pk8" -out "$tmp/platform.key.pem"

# key + certificate -> PKCS#12 keystore
openssl pkcs12 -export \
    -in "$KEYDIR/platform.x509.pem" \
    -inkey "$tmp/platform.key.pem" \
    -name platform \
    -out "$tmp/platform.p12" \
    -passout pass:$PASS

mkdir -p "$(dirname "$OUT")"
mv "$tmp/platform.p12" "$OUT"

echo "Wrote $OUT"
keytool -list -keystore "$OUT" -storetype PKCS12 -storepass $PASS | grep -E 'platform|fingerprint'
