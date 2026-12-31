#!/bin/sh
# Copies the original BlackBerry 10 icons, font and wallpaper from your own autoloader to the phone.
#
#   originals.sh AUTOLOADER.exe     extracts the files and copies them to the phone
#   originals.sh                    copies the extracted files again
#   originals.sh wallpaper Vivid    changes the wallpaper to Dark, Vivid or Work
#   originals.sh undo               removes the files from the phone
#
# Set ADB or PYTHON to use a specific program.
set -eu
here=$(cd "$(dirname "$0")" && pwd)
A=${ADB:-adb}; command -v "$A" >/dev/null || { echo "adb is not installed." >&2; exit 1; }
pack=${PACK:-${XDG_CACHE_HOME:-$HOME/.cache}/tenshell-originals}
to=/system_ext/media/tenshell

phone() {
	[ "$($A get-state 2>/dev/null)" = device ] || { echo "No phone found. Connect the phone and turn on USB debugging." >&2; exit 1; }
	$A root >/dev/null; sleep 2; $A wait-for-device
	$A remount >/dev/null 2>&1 || { echo "The system partition is read-only. Restart the phone and try again." >&2; exit 1; }
}
again() { $A shell 'killall dev.tenshell; sleep 1; input keyevent WAKEUP; input keyevent HOME' >/dev/null 2>&1 || true; }
paper() { f=$pack/wallpapers/$1.png; [ -f "$f" ] || { echo "Unknown wallpaper: $1. Use Dark, Vivid or Work." >&2; exit 2; }; }
take() {
	new=$pack.new; rm -rf "$new"
	${PYTHON:-python3} "$here/build.py" "$1" "$new"
	# The Hub uses the same icon under a second name.
	[ ! -f "$new/icons/chat-text.png" ] || cp "$new/icons/chat-text.png" "$new/icons/chat-circle-text.png"
	rm -rf "$pack"; mv "$new" "$pack"
}

case ${1:-on} in
undo) phone; $A shell "rm -rf $to"; again; echo "The original assets are removed." ;;
wallpaper)
	paper "${2:-Dark}"; phone
	$A shell "mkdir -p $to"; $A push "$f" $to/wallpaper.png >/dev/null
	$A shell "chmod 644 $to/wallpaper.png; restorecon -R /system_ext/media"; again ;;
on | *.exe | */*)
	[ "${1:-on}" = on ] || take "$1"
	[ -d "$pack/icons" ] || { echo "No extracted files found. Run: originals.sh AUTOLOADER.exe" >&2; exit 2; }
	paper Dark; phone
	$A shell "rm -rf $to; mkdir -p $to"
	for d in icons marks apps fonts; do $A push "$pack/$d" "$to/" >/dev/null; done
	$A push "$f" "$to/wallpaper.png" >/dev/null
	$A shell "chmod -R u=rwX,go=rX $to; restorecon -R /system_ext/media"
	again
	echo "Copied $(ls "$pack/icons" "$pack/marks" | grep -c png) icons, $(ls "$pack/apps" | wc -l) app icons, $(ls "$pack/fonts" | wc -l) fonts and a wallpaper to the phone." ;;
*) echo "Usage: originals.sh [AUTOLOADER.exe | wallpaper Dark|Vivid|Work | undo]" >&2; exit 2 ;;
esac
