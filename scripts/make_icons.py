#!/usr/bin/env python3
"""Generate Outro's production launcher icon set from the approved 1C art.

Source: ~/workspace/outro/icon-options/outro-icon-1c.png (1600x1600, verbatim —
only resampling + placement on the art's own background colour; no redraw,
no recolor). Art facts (measured): bg = (16,10,49) #100A31, disc centre
(800,805), disc diameter ~79% of frame.

Outputs (into app/src/main/res):
- mipmap-<dpi>/ic_launcher.png        legacy square icon (art as-is, downscaled)
- mipmap-<dpi>/ic_launcher_round.png  art clipped to the inscribed circle
- mipmap-<dpi>/ic_launcher_foreground.png  adaptive foreground: art scaled to
  83% on a #100A31 canvas so the whole disc fits the adaptive safe zone
  (visible circle = 66.7% of canvas; disc is 79% of art -> 0.667/0.79 = 0.845,
  0.83 leaves a hair of margin).
Adaptive XML + monochrome vector + background colour are maintained by hand
in res/ (mipmap-anydpi-v26/ic_launcher.xml, drawable/ic_launcher_monochrome.xml,
values/colors.xml ic_launcher_background = #100A31).
"""
from PIL import Image, ImageDraw
import os

SRC = os.path.expanduser("~/workspace/outro/icon-options/outro-icon-1c.png")
RES = os.path.expanduser("~/workspace/jazzy/app/src/main/res")
BG = (16, 10, 49, 255)

DENS = {  # bucket: (legacy px @48dp, adaptive fg px @108dp)
    "mdpi": (48, 108), "hdpi": (72, 162), "xhdpi": (96, 216),
    "xxhdpi": (144, 324), "xxxhdpi": (432 // 2, 432),
}
DENS["xxxhdpi"] = (192, 432)

art = Image.open(SRC).convert("RGBA")
W, H = art.size
CX, CY = 800 / W, 805 / H  # disc centre as fraction

def save(img, bucket, name):
    d = os.path.join(RES, f"mipmap-{bucket}")
    os.makedirs(d, exist_ok=True)
    img.save(os.path.join(d, name))
    print(bucket, name, img.size)

for bucket, (legacy, fg) in DENS.items():
    # legacy: the art itself, downscaled
    save(art.resize((legacy, legacy), Image.LANCZOS), bucket, "ic_launcher.png")
    # round: art clipped to inscribed circle (transparent corners)
    sq = art.resize((legacy, legacy), Image.LANCZOS)
    mask = Image.new("L", (legacy * 4, legacy * 4), 0)
    ImageDraw.Draw(mask).ellipse([0, 0, legacy * 4, legacy * 4], fill=255)
    mask = mask.resize((legacy, legacy), Image.LANCZOS)
    out = Image.new("RGBA", (legacy, legacy), (0, 0, 0, 0))
    out.paste(sq, (0, 0), mask)
    save(out, bucket, "ic_launcher_round.png")
    # adaptive foreground: bg canvas + art at 83%, disc centre on canvas centre
    canvas = Image.new("RGBA", (fg, fg), BG)
    s = round(fg * 0.83)
    scaled = art.resize((s, s), Image.LANCZOS)
    # place so the disc centre (CX,CY of the art) lands on the canvas centre
    x = round(fg / 2 - CX * s)
    y = round(fg / 2 - CY * s)
    canvas.alpha_composite(scaled, (x, y))
    save(canvas, bucket, "ic_launcher_foreground.png")
print("done")
