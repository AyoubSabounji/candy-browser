#!/usr/bin/env bash
# Run on a connected Pixel after installing each version, using identical conditions.
set -euo pipefail
PACKAGE=dev.sk2andy.materialbrowser.focus
ACTIVITY="$PACKAGE/dev.sk2andy.materialbrowser.MainActivity"
echo "Device: $(adb shell getprop ro.product.model)"
adb shell dumpsys package "$PACKAGE" | grep -E 'versionCode=|versionName='
for i in 1 2 3 4 5; do
    adb shell am force-stop "$PACKAGE"
    adb shell am start -W -n "$ACTIVITY"
    sleep 2
done
adb shell dumpsys meminfo "$PACKAGE"
adb shell dumpsys gfxinfo "$PACKAGE" reset
echo "Scroll and use the toolbar on the device for a repeatable scenario, then press Enter."
read -r
adb shell dumpsys gfxinfo "$PACKAGE"
