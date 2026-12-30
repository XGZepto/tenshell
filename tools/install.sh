#!/bin/sh
# Puts the shell on the phone as a system app and makes it home.
#   install.sh          everything, then restart (needed the first time, and for permissions)
#   install.sh quick    only the app: replaces it and restarts it, no reboot
#   install.sh undo     Android's own home back
set -eu
A=${ADB:-$HOME/lineageos-q25/platform-tools/adb}; here=$(cd "$(dirname "$0")/.." && pwd)
apk=$here/shell/build/outputs/apk/release/shell-release.apk
rro=$here/recents/build/outputs/apk/release/recents-release.apk
bar=$here/bar/build/outputs/apk/release/bar-release.apk
sizes=$here/sizes/build/outputs/apk/release/sizes-release.apk
look=$here/look/build/outputs/apk/release/look-release.apk
$A wait-for-device; $A root >/dev/null; sleep 2; $A wait-for-device
# What the Hub reads: texts, calls, names, and the apps' notifications. It shows new ones itself, and keeps the texts.
allow() { $A shell 'for p in READ_SMS SEND_SMS RECEIVE_SMS RECEIVE_MMS RECEIVE_WAP_PUSH POST_NOTIFICATIONS CALL_PHONE WRITE_CALL_LOG WRITE_CONTACTS READ_CALL_LOG READ_CONTACTS READ_CALENDAR READ_MEDIA_IMAGES READ_MEDIA_VIDEO READ_PHONE_STATE BLUETOOTH_CONNECT ACCESS_FINE_LOCATION ACCESS_COARSE_LOCATION ACCESS_BACKGROUND_LOCATION; do pm grant dev.tenshell android.permission.$p; done; for o in RECEIVE_SENSITIVE_NOTIFICATIONS READ_RESTRICTED_MESSAGES WRITE_SETTINGS TURN_SCREEN_ON; do appops set dev.tenshell $o allow; done; cmd notification allow_dnd dev.tenshell; cmd notification allow_listener dev.tenshell/dev.tenshell.hub.Notices; settings put secure enabled_accessibility_services dev.tenshell/dev.tenshell.system.Keys; settings put secure accessibility_enabled 1; settings put system end_button_behavior 1; settings put global power_button_long_press_duration_ms 1000; settings put system volbtn_music_controls 1; settings put global heads_up_notifications_enabled 0; ime enable dev.tenshell/.typing.Typing >/dev/null; ime set dev.tenshell/.typing.Typing >/dev/null; settings put secure show_ime_with_hard_keyboard 0; dumpsys deviceidle whitelist +dev.tenshell >/dev/null; cmd role add-role-holder android.app.role.SMS dev.tenshell; cmd role add-role-holder android.app.role.DIALER dev.tenshell; pm disable com.android.dialer/.main.impl.MainActivity >/dev/null; pm grant dev.tenshell android.permission.GET_ACCOUNTS; pm disable-user --user 0 com.android.contacts >/dev/null'; }
up() { until [ "$($A shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ]; do sleep 2; done; }
case ${1:-all} in
quick) $A install -r -d "$apk"; allow; exit;;
undo)
	$A remount >/dev/null; $A shell 'ime reset; pm enable com.android.dialer/.main.impl.MainActivity; pm enable com.android.contacts; rm -rf /system_ext/priv-app/TenShell /system_ext/overlay/TenShell*.apk /system_ext/etc/permissions/privapp-permissions-tenshell.xml; sed -i "s/^ro.sf.lcd_density=.*/ro.sf.lcd_density=193/" /vendor/build.prop; settings put system font_scale 1.0'
	$A reboot; exit;;
esac
if ! $A remount 2>&1 | tee /dev/stderr | grep -qi "remount succeeded"; then
	$A reboot; sleep 5; $A wait-for-device; up; $A root >/dev/null; sleep 2; $A wait-for-device; $A remount
fi
$A shell 'mkdir -p /system_ext/priv-app/TenShell /system_ext/overlay'
$A push "$apk" /system_ext/priv-app/TenShell/TenShell.apk
$A push "$rro" /system_ext/overlay/TenShellRecents.apk
$A push "$sizes" /system_ext/overlay/TenShellSizes.apk
$A push "$look" /system_ext/overlay/TenShellLook.apk
$A push "$bar" /system_ext/overlay/TenShellBar.apk
$A push "$here/device/privapp-permissions-tenshell.xml" /system_ext/etc/permissions/
# Android spaces its rows and buttons wider than BlackBerry 10: 240 dpi brings those down, and the
# normal text step, 1.3, keeps the type at BlackBerry 10's size.
$A shell 'sed -i "s/^ro.sf.lcd_density=.*/ro.sf.lcd_density=240/" /vendor/build.prop; wm density reset; settings put system font_scale 1.3'
# The End key hangs up or goes home, the BlackBerry key is a menu key.
$A shell 'sed -i -E "s/^key 172 .*/key 172   ENDCALL/; s/^key 580 .*/key 580   MENU/" /vendor/usr/keylayout/Q25_keyboard.kl'
$A shell 'chmod 755 /system_ext/priv-app/TenShell; chmod 644 /system_ext/priv-app/TenShell/TenShell.apk /system_ext/overlay/TenShell*.apk /system_ext/etc/permissions/privapp-permissions-tenshell.xml; restorecon -R /system_ext/priv-app/TenShell /system_ext/overlay /system_ext/etc/permissions'
$A reboot; sleep 5; $A wait-for-device; up; $A root >/dev/null; sleep 2; $A wait-for-device
# A quick install's copy would go on running in place of this one.
$A install -r -d "$apk"
$A shell 'cmd role add-role-holder android.app.role.HOME dev.tenshell; cmd package compile -m speed -f dev.tenshell; input keyevent HOME'
allow
echo installed
