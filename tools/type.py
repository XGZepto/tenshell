#!/usr/bin/env python3
"""type.py DIR: makes the shell's typeface the phone's own.

DIR holds the phone's fonts.xml, font_fallback.xml and fonts_customization.xml; they are changed in place.
Roboto and Google Sans give way, everything else (other scripts, serif, monospace) stays.
"""
import re, sys, pathlib
import xml.etree.ElementTree as ET

def file(weight, italic):
    w = 'Light' if weight < 350 else 'Regular' if weight < 550 else 'SemiBold' if weight < 650 else 'Bold'
    # There is one upright-and-slanted pair: heavier slanted text is the regular one, made bold by Android.
    return f'TenShellSans-{("LightItalic" if w == "Light" else "Italic") if italic else w}.ttf'

def fonts():
    out = [(w, False) for w in (300, 400, 500, 600, 700)] + [(300, True), (400, True)]
    return ''.join(f'\n    <font weight="{w}" style="{"italic" if i else "normal"}">{file(w, i)}</font>' for w, i in out)

def plain(s):
    """fonts.xml and font_fallback.xml: the family everything falls back on."""
    s, n = re.subn(r'(<family name="sans-serif">).*?(</family>)', lambda m: m[1] + fonts() + '\n  ' + m[2], s, count=1, flags=re.S)
    assert n == 1; return s

def google(s):
    """fonts_customization.xml: Google Sans under all its names."""
    def one(m):
        head, body = m[1], m[2]; axis = re.search(r'tag="wght"\s+stylevalue="([\d.]+)"', body)
        w = float(axis[1]) if axis else float(re.search(r'weight="(\d+)"', head)[1]) if 'weight' in head else 400
        return f'<font{head}>{file(w, "italic" in head)}</font>'
    s, n = re.subn(r'<font((?:\s+[\w]+="[^"]*")*)>\s*GoogleSans\w*-Regular\.ttf(.*?)</font>', one, s, flags=re.S)
    assert n > 20, n; return s

def main(d):
    d = pathlib.Path(d)
    for name, change in (('fonts.xml', plain), ('font_fallback.xml', plain), ('fonts_customization.xml', google)):
        before = (d / name).read_text(); old = ET.fromstring(before.encode()); after = change(before); new = ET.fromstring(after.encode())
        # Android does not start with a broken list: the same families under the same names, none of them empty.
        names = lambda t: [f.get('name') for f in t.iter('family')]
        assert names(old) == names(new) and all(len(f) for f in new.iter('family') if f.get('name')), name
        (d / name).write_text(after); print(name, len(names(new)), 'families')

if __name__ == '__main__': main(sys.argv[1])
