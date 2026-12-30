#!/usr/bin/env python3
"""toggle.py ROOT: BlackBerry 10's switch and slider as drawables, for Android's own (look) and for those of Settings (sizes).

The switch is a pill of 96 x 56 px, its knob 44 px with a ring on it while off and a bar while on; the slider a line of
4 px with a knob of 40 px. All sizes and colours were read off the Classic's screen.
"""
import sys, pathlib
NS = 'xmlns:android="http://schemas.android.com/apk/res/android"'
root = pathlib.Path(sys.argv[1])

def put(where, text): f = root / where; f.parent.mkdir(parents=True, exist_ok=True); f.write_text(text.strip() + '\n')
def pic(w, h, *paths): return f'<vector {NS} android:width="{w}px" android:height="{h}px" android:viewportWidth="{w}" android:viewportHeight="{h}">' + ''.join(f'\n    <path {p} />' for p in paths) + '\n</vector>'
def fill(d, c): return f'android:fillColor="{c}" android:pathData="{d}"'
def disc(x, y, r): return f'M{x-r},{y}A{r},{r} 0 1 1 {x+r},{y}A{r},{r} 0 1 1 {x-r},{y}Z'
def pick(what, on, off, more=''): return f'<selector {NS}{more}>\n    <item android:state_checked="true" android:{what}="{on}" />\n    <item android:{what}="{off}" />\n</selector>'
def shade(k0, k1): return f'<vector {NS} xmlns:aapt="http://schemas.android.com/aapt" android:width="96px" android:height="56px" android:viewportWidth="96" android:viewportHeight="56">\n    <path android:pathData="{PILL}"><aapt:attr name="android:fillColor"><gradient android:startX="0" android:startY="0" android:endX="0" android:endY="56" android:startColor="#{k0}000000" android:endColor="#{k1}000000" /></aapt:attr></path>\n</vector>'
def bar(x, y): return f'M{x-1},{y-8}H{x+1}V{y+8}H{x-1}Z'
def ring(x, y): return f'android:strokeColor="%s" android:strokeWidth="2" android:pathData="{disc(x, y, 7)}"'
PILL = 'M28,0H68A28,28 0 0 1 68,56H28A28,28 0 0 1 28,0Z'

for m in ('look', 'sizes'):
    for q, off, line in (('', 'CCCCCC', 'E5E5E5'), ('-night', '4A4A4A', '4B4B4B')):
        put(f'{m}/src/main/res/values{q}/toggle.xml', f'<resources>\n    <color name="toggle_off">#{off}</color>\n    <color name="slider_rest">#{line}</color>\n</resources>')

r = 'look/src/main/res'
put(f'{r}/drawable/toggle_on.xml', shade('FF', 'FF').replace('#FF000000', '#007FB2', 1).replace('#FF000000', '#0092CC', 1)); put(f'{r}/drawable/toggle_off.xml', pic(96, 56, fill(PILL, '@color/toggle_off')))
# The box pads the knob by 8 and the knob counts as 40 wide, so that it stands 6 px from either end and travels 40.
put(f'{r}/drawable/switch_track_material.xml', f'<layer-list {NS} android:paddingMode="stack" android:paddingLeft="8px" android:paddingRight="8px">\n    <item><selector android:exitFadeDuration="250">\n        <item android:state_checked="true" android:drawable="@drawable/toggle_on" />\n        <item android:drawable="@drawable/toggle_off" />\n    </selector></item>\n</layer-list>')
put(f'{r}/drawable/knob_on.xml', pic(44, 56, fill(disc(22, 28, 22), '#FFFFFF'), fill(bar(22, 28), '#087099'))); put(f'{r}/drawable/knob_off.xml', pic(44, 56, fill(disc(22, 28, 22), '#FFFFFF'), ring(22, 28) % '#989898'))
put(f'{r}/drawable/switch_thumb_material_anim.xml', f'<layer-list {NS}>\n    <item android:left="-2px" android:right="-2px"><selector>\n        <item android:state_checked="true" android:drawable="@drawable/knob_on" />\n        <item android:drawable="@drawable/knob_off" />\n    </selector></item>\n</layer-list>')
put(f'{r}/drawable/seekbar_thumb_material_anim.xml', f'<shape {NS} android:shape="oval"><size android:width="40px" android:height="40px" /><gradient android:angle="270" android:startColor="#BDBDBD" android:endColor="#B2B2B2" /></shape>')
line = lambda c: f'<shape><size android:height="4px" /><solid android:color="{c}" /></shape>'
put(f'{r}/drawable/seekbar_track_material.xml', f'<layer-list {NS}>\n    <item android:id="@android:id/background" android:gravity="center_vertical|fill_horizontal">{line("@color/slider_rest")}</item>\n    <item android:id="@android:id/secondaryProgress" android:gravity="center_vertical|fill_horizontal"><scale android:scaleWidth="100%">{line("#660092CC")}</scale></item>\n    <item android:id="@android:id/progress" android:gravity="center_vertical|fill_horizontal"><scale android:scaleWidth="100%">{line("#0092CC")}</scale></item>\n</layer-list>')

r = 'sizes/src/main/res'
put(f'{r}/drawable/mtrl_switch_track.xml', pic(96, 56, fill(PILL, '#FFFFFF'))); put(f'{r}/drawable/mtrl_switch_thumb.xml', pic(56, 56, fill(disc(28, 28, 22), '#FFFFFF')))
put(f'{r}/drawable/shade_on.xml', shade('20', '00')); put(f'{r}/drawable/shade_off.xml', shade('08', '00')); put(f'{r}/drawable/mtrl_switch_track_decoration.xml', pick('drawable', '@drawable/shade_on', '@drawable/shade_off'))
put(f'{r}/drawable/mark_on.xml', pic(24, 24, fill(bar(12, 12), '#FFFFFF'))); put(f'{r}/drawable/mark_off.xml', pic(24, 24, ring(12, 12) % '#FFFFFF'))
put(f'{r}/drawable/settingslib_expressive_switch_thumb_icon.xml', pick('drawable', '@drawable/mark_on', '@drawable/mark_off'))
put(f'{r}/drawable/settingslib_switch_track.xml', pick('drawable', '@drawable/toggle_on', '@drawable/toggle_off')); put(f'{r}/drawable/toggle_on.xml', pic(96, 56, fill(PILL, '#0092CC'))); put(f'{r}/drawable/toggle_off.xml', pic(96, 56, fill(PILL, '@color/toggle_off')))
put(f'{r}/drawable/settingslib_switch_thumb.xml', pic(56, 56, fill(disc(28, 28, 22), '#FFFFFF')))
for a in ('mtrl_switch_track_tint', 'm3_switch_track_tint', 'settingslib_expressive_color_switch_track'): put(f'{r}/color/{a}.xml', pick('color', '#0092CC', '@color/toggle_off'))
for a in ('mtrl_switch_thumb_tint', 'm3_switch_thumb_tint', 'settingslib_expressive_color_switch_thumb'): put(f'{r}/color/{a}.xml', pick('color', '#FFFFFF', '#FFFFFF'))
for a in ('mtrl_switch_thumb_icon_tint', 'settingslib_expressive_color_switch_thumb_icon'): put(f'{r}/color/{a}.xml', pick('color', '#087099', '#989898'))
put(f'{r}/color/mtrl_switch_track_decoration_tint.xml', pick('color', '#000000', '#000000'))
one = lambda c: f'<selector {NS}><item android:color="{c}" /></selector>'
for a, c in (('thumb', '#B8B8B8'), ('track_active', '#0092CC'), ('track_inactive', '@color/slider_rest'), ('halo', '#80087099')): put(f'{r}/color/settingslib_expressive_color_slider_{a}.xml', one(c))
