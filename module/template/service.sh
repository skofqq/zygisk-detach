#!/system/bin/sh
# Wakes the Zygisk Detach app's own check for new apps right after something is installed. Without this
# the app only looks every 15 minutes or more. It sleeps until the kernel reports a change in /data/app.
MODDIR=${0%/*}
APP=com.jhc.detach
JOB=4201 # AutoDetach.JOB_ID in the app; it only exists while automatic detaching is on

find_inotifyd() {
	for bb in /data/adb/magisk/busybox /data/adb/ksu/bin/busybox /data/adb/ap/bin/busybox; do
		if [ -x "$bb" ] && "$bb" --list 2>/dev/null | grep -qx inotifyd; then
			echo "$bb inotifyd"
			return 0
		fi
	done
	if toybox 2>/dev/null | grep -qw inotifyd; then
		echo "toybox inotifyd"
		return 0
	fi
	return 1
}

check_new_apps() {
	[ -f "$MODDIR/disable" ] || [ -f "$MODDIR/remove" ] && return
	cmd jobscheduler run -f "$APP" "$JOB" >/dev/null 2>&1 </dev/null
}

(
	until [ "$(getprop sys.boot_completed)" = 1 ]; do sleep 5; done
	INOTIFYD=$(find_inotifyd) || exit 0
	while [ -d "$MODDIR" ]; do
		# n: something was created in the folder, y: something was moved into it
		# shellcheck disable=SC2086
		$INOTIFYD - /data/app:ny 2>/dev/null | while read -r _; do
			# the folder appears a little before the app does, on slow phones much earlier
			set -- 3 12 45
			while [ $# -gt 0 ]; do
				if read -r -t "$1" _; then
					set -- 3 12 45
				else
					check_new_apps
					shift
				fi
			done
		done
		# inotifyd isn't supposed to end
		sleep 60
	done
) >/dev/null 2>&1 &
