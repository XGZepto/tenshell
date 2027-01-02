#!/usr/bin/env python3
"""icons.py PHOSPHOR_ASSETS OUT: writes ui/Icons.kt from the Phosphor icons (MIT License)."""
import re, sys
src, out = sys.argv[1:]
want = """envelope envelope-open bell phone phone-incoming phone-outgoing phone-x chat-circle-text list
magnifying-glass note-pencil dots-three-vertical camera house trash x check caret-down caret-left caret-right
wifi-high wifi-slash bluetooth airplane-tilt flashlight speaker-high speaker-slash vibrate gear lock power battery-full
battery-charging-vertical cell-signal-full cell-signal-x arrow-counter-clockwise star user sun moon alarm
arrow-right check-square share-network lightbulb cell-signal-none battery-vertical-full map-pin prohibit caret-up lock-open bell-slash contactless-payment lightning envelope-simple chats tray device-rotate broadcast list-checks paperclip
arrow-left arrow-up arrow-down arrow-bend-up-left arrow-bend-double-up-left arrow-bend-up-right paper-plane-right copy link
folder folder-open flag file file-text image images download-simple warning-circle clock checks microphone microphone-slash
pause play skip-back skip-forward speaker-low speaker-none user-plus users address-book dots-nine phone-call phone-disconnect
phone-pause phone-plus arrows-merge arrows-left-right voicemail cake globe buildings note music-note eye eye-slash push-pin
archive plus minus backspace calendar-blank at keyboard timer navigation-arrow stop record pencil-simple funnel floppy-disk
arrow-square-out selection-plus headset hand sign-out calendar-check info arrow-line-up arrow-line-down swap clipboard-text briefcase identification-card cell-tower bluetooth-connected
paper-plane-tilt tag cards-three text-aa selection-all scissors broom magnifying-glass-plus device-mobile pencil-simple textbox users-three film-strip file-pdf exclamation-mark chart-line-up arrows-down-up cloud-moon arrow-elbow-down-left
video-camera camera-rotate qr-code lightning-slash lightning-a grid-nine snowflake person-simple-run mountains frame-corners repeat square hourglass-medium bell-z list-bullets slideshow arrow-clockwise image-square folder-plus arrow-u-up-left""".split()
bold = "info check x caret-down caret-up exclamation-mark".split()
rows = []
for name in want:
    for style in ("regular", "fill"):
        f = f"{src}/{style}/{name}{'' if style == 'regular' else '-fill'}.svg"
        try: svg = open(f).read()
        except OSError: print("Missing icon:", f); continue
        d = " ".join(re.findall(r'<path d="([^"]+)"', svg))
        rows.append(f'        "{name}{"-fill" if style == "fill" else ""}" to "{d}",')
for name in bold:
    d = " ".join(re.findall(r'<path d="([^"]+)"', open(f"{src}/bold/{name}-bold.svg").read()))
    rows.append(f'        "{name}-bold" to "{d}",')
# Our own dial pad icon with the outer keys of the last row hollow, and icons for outgoing and incoming calls.
def cell(r, c):
    x, y = 21 + 75 * c, 12 + 59 * r
    return f"M{x},{y}h64v48h-64Z" + (f"M{x + 11},{y + 11}v26h42v-26Z" if r == 3 and c != 1 else "")
rows.append(f'        "keypad" to "{"".join(cell(r, c) for r in range(4) for c in range(3))}",')
rows.append('        "calls" to "M50,16H155V121H122V71L54,139L32,117L100,49H50Z M201,229H96V124H129V174L197,106L219,128L151,196H201Z",')
open(out, "w").write("""package dev.tenshell.ui

import android.graphics.Path
import android.util.PathParser

/** Phosphor icons (MIT), 256 units a side. Written by tools/icons.py. */
object Icons {
    private val made = HashMap<String, Path>()
    fun path(name: String): Path? = made[name] ?: drawn[name]?.let { d -> PathParser.createPathFromPathData(d).also { made[name] = it } }

    private val drawn = mapOf(
""" + "\n".join(rows) + "\n    )\n}\n")
print(len(rows), "icons")
