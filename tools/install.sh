#!/bin/sh
# Installs TenShell on the phone as a system app.
#   install.sh          installs everything and restarts the phone
#   install.sh quick    updates the main app without a restart
#   install.sh undo     removes TenShell and restores the Android apps
# Set ADB to use a specific adb program.
set -eu
A=${ADB:-adb}; here=$(cd "$(dirname "$0")/.." && pwd)
apk=$here/shell/build/outputs/apk/release/shell-release.apk
rro=$here/recents/build/outputs/apk/release/recents-release.apk
bar=$here/bar/build/outputs/apk/release/bar-release.apk
pad=$here/pad/build/outputs/apk/release/pad-release.apk
sizes=$here/sizes/build/outputs/apk/release/sizes-release.apk
look=$here/look/build/outputs/apk/release/look-release.apk
$A wait-for-device; $A root >/dev/null; sleep 2; $A wait-for-device
apps="com.google.android.youtube com.netflix.mediaclient org.videolan.vlc tv.danmaku.bili com.amazon.avod.thirdpartyclient com.disney.disneyplus tv.twitch.android.app com.google.android.videos"
# Keeps the screen upright when an app asks to turn it. Video apps need the second setting to fill the screen.
upright() { $A shell "wm set-ignore-orientation-request true; for p in $apps; do am compat enable FORCE_NON_RESIZE_APP \$p >/dev/null; done"; }
# Grants permissions, app roles and settings. Our camera replaces Android's.
allow() { $A shell 'for p in CAMERA RECORD_AUDIO READ_SMS SEND_SMS RECEIVE_SMS RECEIVE_MMS RECEIVE_WAP_PUSH POST_NOTIFICATIONS CALL_PHONE WRITE_CALL_LOG WRITE_CONTACTS READ_CALL_LOG READ_CONTACTS READ_CALENDAR WRITE_CALENDAR READ_MEDIA_IMAGES READ_MEDIA_VIDEO ACCESS_MEDIA_LOCATION READ_PHONE_STATE BLUETOOTH_CONNECT ACCESS_FINE_LOCATION ACCESS_COARSE_LOCATION ACCESS_BACKGROUND_LOCATION; do pm grant dev.tenshell android.permission.$p; done; for o in RECEIVE_SENSITIVE_NOTIFICATIONS READ_RESTRICTED_MESSAGES WRITE_SETTINGS TURN_SCREEN_ON MANAGE_EXTERNAL_STORAGE; do appops set dev.tenshell $o allow; done; cmd notification allow_dnd dev.tenshell; cmd notification allow_listener dev.tenshell/dev.tenshell.hub.Notices; settings put secure enabled_accessibility_services dev.tenshell/dev.tenshell.system.Keys; settings put secure accessibility_enabled 1; settings put system end_button_behavior 1; settings put global power_button_long_press_duration_ms 1000; settings put system volbtn_music_controls 1; settings put global heads_up_notifications_enabled 0; ime enable dev.tenshell/.typing.Typing >/dev/null; ime set dev.tenshell/.typing.Typing >/dev/null; settings put secure show_ime_with_hard_keyboard 0; dumpsys deviceidle whitelist +dev.tenshell >/dev/null; cmd role add-role-holder android.app.role.SMS dev.tenshell; cmd role add-role-holder android.app.role.DIALER dev.tenshell; pm disable com.android.dialer/.main.impl.MainActivity >/dev/null; pm grant dev.tenshell android.permission.GET_ACCOUNTS; pm disable-user --user 0 com.android.contacts; pm disable-user --user 0 org.lineageos.aperture; pm disable-user --user 0 com.android.calculator2; pm disable-user --user 0 org.lineageos.etar; pm disable-user --user 0 com.android.deskclock >/dev/null; pm disable-user --user 0 org.lineageos.glimpse >/dev/null; pm disable-user --user 0 com.android.messaging >/dev/null'; }
up() { until [ "$($A shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ]; do sleep 2; done; }
case ${1:-all} in
quick) $A install -r -d "$apk"; allow; upright; exit;;
undo)
	$A shell "wm set-ignore-orientation-request reset; for p in $apps; do am compat reset FORCE_NON_RESIZE_APP \$p >/dev/null; done"
	$A remount >/dev/null; $A shell 'pm uninstall dev.tenshell; settings delete secure enabled_accessibility_services; settings put global heads_up_notifications_enabled 1; ime reset; pm enable com.android.dialer/.main.impl.MainActivity; pm enable com.android.contacts; pm enable org.lineageos.aperture; pm enable com.android.calculator2; pm enable org.lineageos.etar; pm enable com.android.deskclock; pm enable org.lineageos.glimpse; pm enable com.android.messaging; for f in /system/etc/fonts.xml /system/etc/font_fallback.xml /product/etc/fonts_customization.xml; do [ ! -f $f.before ] || mv $f.before $f; done; rm -f /system/fonts/TenShellSans-*.ttf /product/fonts/TenShellSans-*.ttf; rm -rf /system_ext/priv-app/TenShell /system_ext/overlay/TenShell*.apk /product/overlay/TenShell*.apk /system_ext/etc/permissions/privapp-permissions-tenshell.xml; sed -i "s/^ro.sf.lcd_density=.*/ro.sf.lcd_density=193/" /vendor/build.prop; sed -i "/region_sampling/d" /vendor/build.prop; settings put system font_scale 1.0; for n in 1 2 3 4 5 6 7 8 9; do sed -i -E "s/^key $((n+1)) .*/key $((n+1))     $n/" /vendor/usr/keylayout/Q25_keyboard.kl; done'
	$A reboot; exit;;
esac
if ! $A remount 2>&1 | tee /dev/stderr | grep -qi "remount succeeded"; then
	$A reboot; sleep 5; $A wait-for-device; up; $A root >/dev/null; sleep 2; $A wait-for-device; $A remount
fi
$A shell 'mkdir -p /system_ext/priv-app/TenShell /system_ext/overlay'
$A push "$apk" /system_ext/priv-app/TenShell/TenShell.apk
$A push "$rro" /system_ext/overlay/TenShellRecents.apk
$A push "$sizes" /system_ext/overlay/TenShellSizes.apk
# These apps accept changes only from the product partition.
for a in files music permissions recorder; do $A push "$here/apps/$a/build/outputs/apk/release/$a-release.apk" "/product/overlay/TenShellApp-$a.apk"; done
$A push "$look" /system_ext/overlay/TenShellLook.apk
$A push "$bar" /system_ext/overlay/TenShellBar.apk
$A push "$pad" /system_ext/overlay/TenShellPad.apk
$A push "$here/device/privapp-permissions-tenshell.xml" /system_ext/etc/permissions/
# Set the system font to Source Sans, or to the BlackBerry font if it is installed.
lists="/system/etc/fonts.xml /system/etc/font_fallback.xml /product/etc/fonts_customization.xml"
t=$(mktemp -d); trap 'rm -r "$t"' EXIT
$A shell "for f in $lists; do [ -f \$f.before ] || cp -p \$f \$f.before; done"
for f in $lists; do $A pull "$f.before" "$t/${f##*/}" >/dev/null; done
python3 "$here/tools/type.py" "$t"
mkdir "$t/f"; while read -r ours theirs; do cp "$here/shell/src/main/res/font/$ours.ttf" "$t/f/TenShellSans-$theirs.ttf"; done <<-MAP
	source_light Light
	source_regular Regular
	source_semibold SemiBold
	source_bold Bold
	source_light_italic LightItalic
	source_italic Italic
MAP
$A push "$t/f/." /system/fonts/ >/dev/null
$A shell 'o=/system_ext/media/tenshell/fonts; p() { [ ! -f $o/$1.ttf ] || cp $o/$1.ttf /system/fonts/TenShellSans-$2.ttf; }; p light Light; p regular Regular; p semibold SemiBold; p bold Bold; p light_italic LightItalic; p italic Italic
cp /system/fonts/TenShellSans-*.ttf /product/fonts/; chmod 644 /system/fonts/TenShellSans-*.ttf /product/fonts/TenShellSans-*.ttf; restorecon /system/fonts/TenShellSans-*.ttf /product/fonts/TenShellSans-*.ttf'
for f in $lists; do $A push "$t/${f##*/}" "$f" >/dev/null; $A shell "chmod 644 $f; restorecon $f"; done
# 240 dpi and a font scale of 1.3 match the sizes of BlackBerry 10.
$A shell 'sed -i "s/^ro.sf.lcd_density=.*/ro.sf.lcd_density=240/" /vendor/build.prop; wm density reset; settings put system font_scale 1.3'
# Sample the screen colour behind the status bar more often, so that its text colour follows the page.
$A shell 'sed -i "/region_sampling/d" /vendor/build.prop; printf "debug.sf.region_sampling_period_ns=16000000\ndebug.sf.region_sampling_timer_timeout_ns=32000000\n" >> /vendor/build.prop'
# Map the End key to ENDCALL and the BlackBerry key to MENU.
# Alt with the right Shift key turns on a number lock inside the keyboard driver. Nine letters then send the codes 2 to 10.
# Map these codes to the same letters, so that the lock has no effect.
$A shell 'k=/vendor/usr/keylayout/Q25_keyboard.kl; sed -i -E "s/^key 172 .*/key 172   ENDCALL/; s/^key 580 .*/key 580   MENU/" $k
n=2; for l in W E R S D F Z X C; do sed -i -E "s/^key $n .*/key $n     $l/" $k; n=$((n+1)); done'
$A shell 'chmod 755 /system_ext/priv-app/TenShell; chmod 644 /system_ext/priv-app/TenShell/TenShell.apk /system_ext/overlay/TenShell*.apk /product/overlay/TenShell*.apk /system_ext/etc/permissions/privapp-permissions-tenshell.xml; restorecon -R /system_ext/priv-app/TenShell /system_ext/overlay /product/overlay /system_ext/etc/permissions'
$A reboot; sleep 5; $A wait-for-device; up; $A root >/dev/null; sleep 2; $A wait-for-device
# Replace the copy from an earlier quick install.
$A install -r -d "$apk"
$A shell 'cmd role add-role-holder android.app.role.HOME dev.tenshell; cmd package compile -m speed -f dev.tenshell; input keyevent HOME'
# Turn off the wallpaper colour overlays, because they cover the TenShell colours.
$A shell 'for o in neutral accent dynamic; do cmd overlay disable com.android.systemui:$o 2>/dev/null; done; true'
allow; upright
echo "TenShell is installed."
