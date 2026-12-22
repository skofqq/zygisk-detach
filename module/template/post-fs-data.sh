#!/system/bin/sh
# Must end with success: some Zygisk versions (ReZygisk 1.0.0) don't start when a module's script fails.
# What Play Store processes reported before the reboot means nothing now.
rm -rf /data/adb/zygisk-detach/status
# Modules aren't loaded into apps on the denylist.
if command -v magisk >/dev/null 2>&1; then
	magisk --denylist rm com.android.vending >/dev/null 2>&1 || true
fi
true
