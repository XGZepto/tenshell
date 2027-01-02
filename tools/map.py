#!/usr/bin/env python3
"""map.py NAMES RES [OUT]: writes OUT/xml/overlays.xml, the list of what an overlay replaces. OUT is RES by default.

NAMES is the output of `aapt2 dump resources` for the app's APK from the phone.
RES is the overlay's res folder. Resources the app does not have stay private to the overlay.
"""
import glob, os, re, sys

def main(names, res, out=None):
    out = out or res
    theirs = set(re.findall(r'resource 0x\w+ (\w+/\S+)', open(names).read()))
    ours = {f'{re.sub("-.*", "", os.path.basename(os.path.dirname(p)))}/{os.path.basename(p)[:-4]}' for p in glob.glob(f'{res}/*/*.xml') if '/values' not in p and '/xml/' not in p}
    for p in glob.glob(f'{res}/values*/*.xml'):
        for kind, rest in re.findall(r'<(color|dimen|string|style|attr|item|string-array|bool|integer)\b([^>]*)>', re.sub(r'<!--.*?-->', '', open(p).read(), flags=re.S)):
            name = re.search(r'\bname="([^"]+)"', rest); own = re.search(r'\btype="(\w+)"', rest)
            if kind == 'item' and not own or not name: continue
            ours.add(f'{own[1] if kind == "item" else "array" if kind == "string-array" else kind}/{name[1]}')
    os.makedirs(f'{out}/xml', exist_ok=True)
    with open(f'{out}/xml/overlays.xml', 'w') as f:
        f.write('<?xml version="1.0" encoding="utf-8"?>\n<!-- Made by tools/map.py. -->\n<overlay>\n')
        f.writelines(f'    <item target="{n}" value="@{n}" />\n' for n in sorted(ours & theirs))
        f.write('</overlay>\n')

main(*sys.argv[1:])
