#!/usr/bin/env bash
#
# Installs :vehicle-hmi as a platform-signed PRIVILEGED system app on an AAOS
# emulator: APK in /system/priv-app + privapp-permissions allowlist.
#
# Same mechanics as install-as-privileged-app.sh (read that file for the
# details on -writable-system, remount and persistence). The difference is the
# APK is also platform-signed, which is what an OEM system app normally is.
#
# Requirements
#   - tools/make-platform-keystore.sh has been run once
#   - AVD booted with:  emulator -avd <name> -writable-system -no-snapshot-load
#   - userdebug image with test-keys (getprop ro.build.tags)
#
set -euo pipefail

PKG=com.swapnil.smart.aaos.hvac
APK=vehicle-hmi/build/outputs/apk/debug/vehicle-hmi-debug.apk
ALLOWLIST=tools/privapp-permissions-${PKG}.xml
PRIV_DIR=/system/priv-app/SmartHvac
CAR_USER=${CAR_USER:-10}

step() { printf '\n== %s\n' "$1"; }

step "Building"
./gradlew :vehicle-hmi:assembleDebug -q

sdk=${ANDROID_HOME:-$HOME/Library/Android/sdk}
APKSIGNER=$(ls "$sdk"/build-tools/*/apksigner | sort | tail -1)
"$APKSIGNER" verify --print-certs "$APK" | grep -q 'CN=Android, OU=Android' || {
    echo "APK is not platform-signed. Run tools/make-platform-keystore.sh and rebuild." >&2
    exit 1
}
echo "  platform-signed: yes"

step "Waiting for device"
adb wait-for-device
until [ "$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = "1" ]; do sleep 2; done

step "Making /system writable"
adb root
adb wait-for-device
adb remount 2>&1 | sed 's/^/  /' || true
adb shell 'touch /system/.rw_probe && rm /system/.rw_probe' || {
    echo "FAILED: /system is read-only. Boot the AVD with -writable-system." >&2
    exit 1
}

step "Removing any /data install (it would shadow the system copy)"
adb uninstall "$PKG" 2>/dev/null || echo "  (none)"

step "Pushing APK and allowlist"
adb shell mkdir -p "$PRIV_DIR"
adb push "$APK" "$PRIV_DIR/SmartHvac.apk"
adb shell chmod 755 "$PRIV_DIR"
adb shell chmod 644 "$PRIV_DIR/SmartHvac.apk"
adb push "$ALLOWLIST" "/system/etc/permissions/$(basename "$ALLOWLIST")"
adb shell chmod 644 "/system/etc/permissions/$(basename "$ALLOWLIST")"

step "Rebooting so PackageManager rescans priv-app"
adb reboot
adb wait-for-device
until [ "$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = "1" ]; do sleep 2; done

step "Verifying"
adb shell pm path --user "$CAR_USER" "$PKG"
adb shell dumpsys package "$PKG" | grep -E 'CONTROL_CAR_CLIMATE|privateFlags=.*PRIVILEGED' || true

cat <<DONE

Done. Launch it for the driver (user $CAR_USER):
  adb shell am start --user $CAR_USER -n $PKG/.HvacActivity

Watch the VHAL traffic:
  adb logcat -s SmartAAOS_HVAC

Cross-check a write from the shell (driver temperature, area from the log):
  adb shell cmd car_service get-property-value HVAC_TEMPERATURE_SET
DONE
