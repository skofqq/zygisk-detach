#!/system/bin/sh
# Based on j-hc/zygisk-detach (Apache-2.0), changed by skofqq in 2026.

DATA=/data/adb/zygisk-detach
LIST=$DATA/detach.bin

[ -f "$MODPATH/bin/$ARCH/detach" ] || abort "! Unsupported processor: $ARCH"
mv -f "$MODPATH/bin/$ARCH/detach" "$MODPATH/detach"
rm -rf "${MODPATH:?}/bin"
chmod 755 "$MODPATH/detach"
mkdir -p "$DATA"

# a list packed into the zip, as with j-hc's module
if [ -f "$MODPATH/detach.txt" ]; then
	ui_print "- Applying detach.txt from the zip"
	ui_print "$("$MODPATH/detach" serialize "$MODPATH/detach.txt" "$LIST" 2>&1)"
elif [ -f "$MODPATH/detach.bin" ]; then
	ui_print "- Applying detach.bin from the zip"
	mv -f "$MODPATH/detach.bin" "$LIST"
fi

if COUNT=$("$MODPATH/detach" list 2>/dev/null); then
	COUNT=$(echo "$COUNT" | grep -c .)
	ui_print "- Detached apps in your list: $COUNT"
else
	ui_print "! Your list can't be read. Open the Zygisk Detach app to restore it"
fi

TERMUX=/data/data/com.termux/files/usr/bin
if [ -d "$TERMUX" ]; then
	echo 'su -c /data/adb/modules/zygisk-detach/detach "$@"' >"$TERMUX/detach"
	chmod 755 "$TERMUX/detach"
	ui_print "- After the reboot you can run 'detach' in Termux"
fi

if [ -n "$KSU" ] || [ -n "$APATCH" ]; then
	ui_print "- You need a module that provides Zygisk:"
	ui_print "  ReZygisk, Zygisk Next or NeoZygisk"
	ui_print "- If Play Store runs without the hook, turn off"
	ui_print "  'Umount modules' for it in your root manager"
fi
ui_print "- Pick apps in the Zygisk Detach app:"
ui_print "  github.com/skofqq/zygisk-detach"
