#!/bin/sh
# BlackBerry 10's own icons, typeface and wallpaper on the phone, out of your own copy of BlackBerry 10, and back.
#
#   originals.sh IMAGE.exe       take them from a BlackBerry 10 autoloader and put them on
#   originals.sh                 put them on again, from what was taken before
#   originals.sh wallpaper Vivid change the wallpaper: Dark, Vivid or Work
#   originals.sh undo            take them off again
#
# Run it again after a LineageOS update: an update takes them off.
set -eu
here=$(cd "$(dirname "$0")" && pwd)
A=${ADB:-$HOME/lineageos-q25/platform-tools/adb}; [ -x "$A" ] || A=$(command -v adb) || { echo "adb is missing." >&2; exit 1; }
pack=${PACK:-${XDG_CACHE_HOME:-$HOME/.cache}/tenshell-originals}
to=/system_ext/media/tenshell

phone() {
	[ "$($A get-state 2>/dev/null)" = device ] || { echo "The phone does not answer. Plug it in, with USB debugging on." >&2; exit 1; }
	$A root >/dev/null; sleep 2; $A wait-for-device
	$A remount >/dev/null 2>&1 || { echo "The system could not be opened for writing. Restart the phone and try again." >&2; exit 1; }
}
again() { $A shell 'killall dev.tenshell; sleep 1; input keyevent WAKEUP; input keyevent HOME' >/dev/null 2>&1 || true; }
paper() { f=$pack/wallpapers/$1.png; [ -f "$f" ] || { echo "No wallpaper $1: Dark, Vivid or Work." >&2; exit 2; }; }
take() {
	new=$pack.new; rm -rf "$new"
	${PYTHON:-python3} "$here/build.py" "$1" "$new"
	# The Hub has one mark for texts, whatever ours is called.
	[ ! -f "$new/icons/chat-text.png" ] || cp "$new/icons/chat-text.png" "$new/icons/chat-circle-text.png"
	rm -rf "$pack"; mv "$new" "$pack"
}

case ${1:-on} in
undo) phone; $A shell "rm -rf $to"; again; echo "Back to our own." ;;
wallpaper)
	paper "${2:-Dark}"; phone
	$A shell "mkdir -p $to"; $A push "$f" $to/wallpaper.png >/dev/null
	$A shell "chmod 644 $to/wallpaper.png; restorecon -R /system_ext/media"; again ;;
on | *.exe | */*)
	[ "${1:-on}" = on ] || take "$1"
	[ -d "$pack/icons" ] || { echo "Which image? originals.sh IMAGE.exe" >&2; exit 2; }
	paper Dark; phone
	$A shell "rm -rf $to; mkdir -p $to"
	for d in icons marks apps fonts; do $A push "$pack/$d" "$to/" >/dev/null; done
	$A push "$f" "$to/wallpaper.png" >/dev/null
	$A shell "chmod -R u=rwX,go=rX $to; restorecon -R /system_ext/media"
	again
	echo "On: $(ls "$pack/icons" "$pack/marks" | grep -c png) icons, $(ls "$pack/apps" | wc -l) app icons, $(ls "$pack/fonts" | wc -l) typefaces, a wallpaper. To go back: $0 undo" ;;
*) echo "originals.sh [IMAGE.exe | wallpaper Dark|Vivid|Work | undo]" >&2; exit 2 ;;
esac
