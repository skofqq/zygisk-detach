#!/system/bin/sh
# The list itself (detach.bin) stays, so that installing the module again picks it up.
rm -rf /data/adb/zygisk-detach/status
rm -f /data/adb/zygisk-detach/lock /data/data/com.termux/files/usr/bin/detach
