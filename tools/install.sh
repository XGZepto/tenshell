#!/bin/sh
# Puts the shell on the phone as a system app and makes it home.
#   install.sh          everything, then restart (needed the first time, and for permissions)
#   install.sh quick    only the app: replaces it and restarts it, no reboot
#   install.sh undo     Android's own home back
set -eu
A=${ADB:-$HOME/lineageos-q25/platform-tools/adb}; here=$(cd "$(dirname "$0")/.." && pwd)
apk=$here/shell/build/outputs/apk/release/shell-release.apk
rro=$here/recents/build/outputs/apk/release/recents-release.apk
$A wait-for-device; $A root >/dev/null; sleep 2; $A wait-for-device
# What the Hub reads: texts, calls, names, and the apps' notifications.
allow() { $A shell 'for p in READ_SMS READ_CALL_LOG READ_CONTACTS; do pm grant dev.tenshell android.permission.$p; done; for o in RECEIVE_SENSITIVE_NOTIFICATIONS READ_RESTRICTED_MESSAGES; do appops set dev.tenshell $o allow; done; cmd notification allow_listener dev.tenshell/dev.tenshell.hub.Notices'; }
up() { until [ "$($A shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ]; do sleep 2; done; }
case ${1:-all} in
quick) $A install -r -d "$apk"; allow; exit;;
undo)
	$A remount >/dev/null; $A shell 'rm -rf /system_ext/priv-app/TenShell /system_ext/overlay/TenShellRecents.apk /system_ext/etc/permissions/privapp-permissions-tenshell.xml'
	$A reboot; exit;;
esac
if ! $A remount 2>&1 | tee /dev/stderr | grep -qi "remount succeeded"; then
	$A reboot; sleep 5; $A wait-for-device; up; $A root >/dev/null; sleep 2; $A wait-for-device; $A remount
fi
$A shell 'mkdir -p /system_ext/priv-app/TenShell /system_ext/overlay'
$A push "$apk" /system_ext/priv-app/TenShell/TenShell.apk
$A push "$rro" /system_ext/overlay/TenShellRecents.apk
$A push "$here/device/privapp-permissions-tenshell.xml" /system_ext/etc/permissions/
$A shell 'chmod 755 /system_ext/priv-app/TenShell; chmod 644 /system_ext/priv-app/TenShell/TenShell.apk /system_ext/overlay/TenShellRecents.apk /system_ext/etc/permissions/privapp-permissions-tenshell.xml; restorecon -R /system_ext/priv-app/TenShell /system_ext/overlay /system_ext/etc/permissions'
$A reboot; sleep 5; $A wait-for-device; up; $A root >/dev/null; sleep 2; $A wait-for-device
$A shell 'cmd role add-role-holder android.app.role.HOME dev.tenshell; cmd package compile -m speed -f dev.tenshell; input keyevent HOME'
allow
echo installed
