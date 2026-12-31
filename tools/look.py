#!/usr/bin/env python3
"""look.py NAMES OUT: writes the TenShell colours for the Android colour palette.

NAMES is the output of `aapt2 dump resources` for framework-res.apk from the phone.
OUT is the values file of the overlay.
"""
import re, sys

BLUE, DEEP = '0092CC', '087099'
RED = {'light': 'D50000', 'dark': 'F75A4F'}
STEPS = (0, 10, 50, 100, 200, 300, 400, 500, 600, 700, 800, 900, 1000)
RAMPS = {
    'accent1': 'FFFFFF F7FCFE E5F4FA CCE9F5 0092CC 0092CC 0092CC 0092CC 0092CC 087099 075878 053A4E 000000',
    'accent2': 'FFFFFF F7FCFE EDF6FA DCEEF6 99D3EB 66BEE0 33A8D6 0092CC 087099 0F4A63 0B2A38 071C26 000000',
    'neutral1': 'FFFFFF FFFFFF F0F0F0 E6E6E6 CCCCCC B4B4B4 969696 7D7D7D 646464 4B4B4B 323232 262626 000000',
    'error': 'FFFFFF FFF7F6 FDE9E7 FBD3D0 F7A7A1 F75A4F EE3C30 E51E12 D50000 A80000 7D0000 520000 000000',
}
RAMPS['accent3'] = RAMPS['accent1']; RAMPS['neutral2'] = RAMPS['neutral1']

# Each name gives the light and dark colors. The longest matching name prefix wins.
ROLES = {
    'primary': (BLUE, BLUE), 'primary_dim': (DEEP, DEEP), 'primary_container': ('CCE9F5', DEEP), 'inverse_primary': (BLUE, BLUE),
    'primary_fixed': ('CCE9F5',) * 2, 'primary_fixed_dim': ('99D3EB',) * 2, 'on_primary_fixed': ('053A4E',) * 2, 'on_primary_fixed_variant': (DEEP,) * 2,
    'on_primary': ('FFFFFF', 'FFFFFF'), 'on_primary_container': ('053A4E', 'FFFFFF'),
    'secondary': (DEEP, '66BEE0'), 'secondary_dim': (DEEP, '33A8D6'), 'secondary_container': ('DCEEF6', '0F4A63'),
    'on_secondary': ('FFFFFF', '000000'), 'on_secondary_container': ('053A4E', 'FFFFFF'),
    'error': (RED['light'], RED['dark']), 'error_dim': ('A80000', 'EE3C30'), 'error_container': ('FBD3D0', '7D0000'),
    'on_error': ('FFFFFF', '000000'), 'on_error_container': ('520000', 'FFFFFF'),
    'background': ('FFFFFF', '000000'), 'on_background': ('262626', 'FAFAFA'), 'overview_background': ('CCCCCC', '000000'),
    'surface': ('FFFFFF', '000000'), 'surface_dim': ('E6E6E6', '000000'), 'surface_bright': ('FFFFFF', '000000'),
    'surface_variant': ('E6E6E6', '323232'), 'surface_tint': ('646464', '969696'), 'on_surface': ('262626', 'FAFAFA'), 'on_surface_variant': ('646464', '969696'),
    'surface_container_lowest': ('FFFFFF', '000000'), 'surface_container_low': ('FAFAFA', '141414'), 'surface_container': ('F0F0F0', '262626'),
    'surface_container_high': ('FAFAFA', '282828'), 'surface_container_highest': ('E6E6E6', '323232'),
    'inverse_surface': ('282828', 'F0F0F0'), 'inverse_on_surface': ('FAFAFA', '262626'),
    'outline': ('969696', '646464'), 'outline_variant': ('CCCCCC', '3C3C3C'), 'scrim': ('000000', '000000'), 'shadow': ('000000', '000000'),
    'control_activated': (BLUE, BLUE), 'control_normal': ('646464', '969696'),
    'palette_key_color': (BLUE, BLUE), 'palette_key_color_neutral': ('7D7D7D', '7D7D7D'), 'palette_key_color_error': ('D50000', 'D50000'),
    'text_primary_inverse': ('FAFAFA', '262626'), 'text_primary_inverse_disable_only': ('969696', '969696'), 'text_hint_inverse': ('969696', '646464'),
    'text_secondary_and_tertiary_inverse': ('B4B4B4', '646464'), 'text_secondary_and_tertiary_inverse_disabled': ('646464', '969696'),
    'brand': (BLUE, BLUE), 'clock': ('262626', 'FAFAFA'), 'weather_temp': ('262626', 'FAFAFA'), 'widget_background': ('F0F0F0', '282828'), 'under_surface': ('000000', '000000'),
    'theme_app': ('FFFFFF', '282828'), 'on_theme_app': (BLUE, BLUE), 'theme_app_ring': (BLUE, BLUE), 'theme_notif': (BLUE, BLUE),
    'shade_active': (BLUE, BLUE), 'on_shade_active': ('FFFFFF', 'FFFFFF'), 'shade_inactive': ('323232', '323232'), 'on_shade_inactive': ('FAFAFA', 'FAFAFA'), 'on_shade_inactive_variant': ('B4B4B4', 'B4B4B4'), 'shade_disabled': ('141414', '141414'),
    'surface_effect_0': ('F0F0F0', '282828'), 'surface_effect_1': ('FFFFFF', '000000'), 'surface_effect_2': ('FFFFFF', '323232'), 'surface_effect_3': (BLUE, BLUE),
}
for a in ('', '_dim', '_container', '_fixed', '_fixed_dim'): ROLES['tertiary' + a] = ROLES['primary' + a]
for a in ('', '_container', '_fixed', '_fixed_variant'): ROLES['on_tertiary' + a] = ROLES['on_primary' + a]
for a in ('secondary_fixed', 'secondary_fixed_dim', 'on_secondary_fixed', 'on_secondary_fixed_variant'): ROLES[a] = ROLES[a.replace('secondary', 'primary')]

def colour(name):
    m = re.fullmatch(r'(accent[123]|neutral[12]|error)_(\d+)(?:_(?:light|dark))?', name)
    if m: return RAMPS[m[1]].split()[STEPS.index(int(m[2]))]
    n = re.sub(r'_(light|dark)$', '', name); dark = name.endswith('_dark')
    role = max((r for r in ROLES if n == r or n.startswith(r + '_')), key=len, default=None)
    return role and ROLES[role][dark]

# Color names that older apps still use.
OLD = {'material_deep_teal_200': BLUE, 'material_deep_teal_500': BLUE, 'accent_material_light': BLUE, 'accent_material_dark': BLUE}

def main(names, out):
    all_ = sorted({m[1] for m in re.finditer(r'resource \S+ color/(\w+)', open(names).read())})
    lines, left = [], []
    for n in all_:
        c = OLD.get(n) or (colour(n[7:]) if n.startswith('system_') else None)
        # Names without a light or dark variant point to those that have one.
        if n.startswith('system_') and re.search(r'_(fixed\w*|disabled)$', n) and not re.search(r'_\d+$', n) and n + '_light' in all_: continue
        if c: lines.append(f'    <color name="{n}">#{c}</color>')
        elif n.startswith('system_'): left.append(n)
    open(out, 'w').write('<!-- Made by tools/look.py. -->\n<resources>\n' + '\n'.join(lines) + '\n</resources>\n')
    print(len(lines), 'colours written. Unchanged:', ' '.join(left))

if __name__ == '__main__': main(*sys.argv[1:])
