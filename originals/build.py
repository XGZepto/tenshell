"""build.py IMAGE OUT: BlackBerry 10's icons, typeface and wallpapers, out of your own image, as the shell wants them."""
import io
import sys
from pathlib import Path

import numpy as np
from fontTools.ttLib import TTFont
from PIL import Image as Picture

sys.path.insert(0, str(Path(__file__).resolve().parent))
from image import Image  # noqa: E402

HERE = Path(__file__).resolve().parent
OURS = HERE.parent / "shell/src/main/res/font"
MONO = "usr/fonts/font_repository/monotype/SlatePro%s.ttf"
FACES = {"light": "-Light", "regular": "", "semibold": "-Medium", "bold": "-Bold", "italic": "-Italic",
         "light_italic": "-LightItalic"}


def icon(data, white, side, cx, cy, size=96):
    """BlackBerry's drawing, as large as ours stands in its square and on the same middle, so nothing moves."""
    a = np.asarray(Picture.open(io.BytesIO(data)).convert("RGBA")).copy()
    if white:
        a[..., :3] = 255
    ys, xs = np.where(a[..., 3] > 12)
    im = Picture.fromarray(a[ys.min():ys.max() + 1, xs.min():xs.max() + 1])
    k = side * size / max(im.size)
    w, h = max(1, round(im.width * k)), max(1, round(im.height * k))
    # Premultiplied, so edges take no colour from clear pixels.
    small = im.convert("RGBa").resize((w, h), Picture.LANCZOS).convert("RGBA")
    out = Picture.new("RGBA", (size, size))
    out.paste(small, (min(max(round(cx * size - w / 2), 0), size - w), min(max(round(cy * size - h / 2), 0), size - h)))
    return out


def face(data, ours):
    """Slate with the names and line heights of the face it stands in for; its em makes up for the other's size."""
    like, font = TTFont(OURS / f"source_{ours}.ttf"), TTFont(io.BytesIO(data))
    em = font["head"].unitsPerEm = round(font["head"].unitsPerEm * 0.9695)
    k = em / like["head"].unitsPerEm
    font["name"] = like["name"]
    font["head"].macStyle = like["head"].macStyle
    font["OS/2"].usWeightClass = like["OS/2"].usWeightClass
    font["OS/2"].fsSelection = like["OS/2"].fsSelection
    for table, fields in (("hhea", ("ascent", "descent", "lineGap")),
                          ("OS/2", ("sTypoAscender", "sTypoDescender", "sTypoLineGap", "usWinAscent", "usWinDescent"))):
        for f in fields:
            setattr(font[table], f, round(getattr(like[table], f) * k))
    if "DSIG" in font:
        del font["DSIG"]
    return font


def main():
    try:
        source = Image(sys.argv[1])
    except (OSError, ValueError) as e:
        sys.exit(f"{sys.argv[1]}: {e}")
    out = Path(sys.argv[2])
    for d in ("icons", "marks", "apps", "fonts", "wallpapers"):
        (out / d).mkdir(parents=True, exist_ok=True)
    missing = []

    def take(path):
        data = source.read(path)
        if data is None:
            missing.append(path)
        return data

    for line in (HERE / "list.txt").read_text().splitlines():
        if not line or line[0] == "#":
            continue
        kind, name, path, *how = line.split("\t")
        data = take(path)
        if data is None:
            continue
        if kind == "mark":
            (out / f"marks/{name}.png").write_bytes(data)
        elif kind == "app":
            Picture.open(io.BytesIO(data)).convert("RGBA").resize((156, 156), Picture.LANCZOS).save(out / f"apps/{name}.png")
        else:
            icon(data, how[0] == "white", *map(float, how[1:])).save(out / f"icons/{name}.png")
    for ours, slate in FACES.items():
        data = take(MONO % slate)
        if data:
            face(data, ours).save(out / f"fonts/{ours}.ttf")
    data = take("usr/hmi/sys.navigator/assets/as_default/fonts/SlateClock.ttf")
    if data:
        (out / "fonts/clock.ttf").write_bytes(data)
    for paper in ("Dark", "Vivid", "Work"):
        data = take(f"usr/share/wallpaper/720x720/BB_Pattern_{paper}.png")
        if data:
            (out / f"wallpapers/{paper}.png").write_bytes(data)
    for path in missing:
        print("not in this image:", path, file=sys.stderr)
    if not any((out / "icons").iterdir()):
        sys.exit("Nothing found: is this a BlackBerry 10 autoloader?")


main()
