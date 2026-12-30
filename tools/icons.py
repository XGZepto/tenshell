#!/usr/bin/env python3
"""Writes ui/Icons.kt from the Phosphor icons (MIT): icons.py PHOSPHOR_ASSETS OUT"""
import re, sys
src, out = sys.argv[1:]
want = """envelope envelope-open bell phone phone-incoming phone-outgoing phone-x chat-circle-text list
magnifying-glass note-pencil dots-three-vertical camera house trash x check caret-down caret-left caret-right
wifi-high wifi-slash bluetooth airplane-tilt flashlight speaker-high speaker-slash vibrate gear lock power battery-full
battery-charging-vertical cell-signal-full cell-signal-x arrow-counter-clockwise star user sun moon alarm
arrow-right check-square share-network lightbulb cell-signal-none battery-vertical-full map-pin prohibit caret-up lock-open bell-slash contactless-payment lightning envelope-simple chats tray device-rotate broadcast list-checks paperclip""".split()
rows = []
for name in want:
    for style in ("regular", "fill"):
        f = f"{src}/{style}/{name}{'' if style == 'regular' else '-fill'}.svg"
        try: svg = open(f).read()
        except OSError: print("no", f); continue
        d = " ".join(re.findall(r'<path d="([^"]+)"', svg))
        rows.append(f'        "{name}{"-fill" if style == "fill" else ""}" to "{d}",')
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
