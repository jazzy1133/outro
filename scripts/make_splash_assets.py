#!/usr/bin/env python3
"""Generate the in-app splash/welcome layer bitmaps for Outro 1.4.0.

Every layer is composited from the approved 1C art with the SAME math as
the approved demo (~/workspace/outro-splash-demo/render_v3.py): pixel-
registered layers at 960x960, disc centre (480,483), disc r=379, letter
ring-sector panels (annulus r 141..206, PIL angles 237/255/270/285/303),
3-tier ring bloom annuli, fixed sheen, gold-masked centre-note patch.
The Compose splash (ui/SplashScreen.kt) only moves/fades these layers —
it never redraws the art.
"""
from PIL import Image, ImageDraw, ImageFilter, ImageEnhance
import numpy as np, os

SRC = os.path.expanduser("~/workspace/outro/icon-options/outro-icon-1c.png")
OUT = os.path.expanduser("~/workspace/jazzy/app/src/main/res/drawable-nodpi")
S = 960
F = S / 1600.0
CX, CY = 800 * F, 805 * F
DISC_R = 631 * F

os.makedirs(OUT, exist_ok=True)
orig = Image.open(SRC).convert("RGB").resize((S, S), Image.LANCZOS)

def disc_mask(r=DISC_R, feather=2):
    m = Image.new("L", (S, S), 0)
    ImageDraw.Draw(m).ellipse([CX - r, CY - r, CX + r, CY + r], fill=255)
    return m.filter(ImageFilter.GaussianBlur(feather)) if feather else m

# background: art outside the disc, disc area flat brand purple
bg = orig.copy()
ImageDraw.Draw(bg).ellipse([CX - DISC_R, CY - DISC_R, CX + DISC_R, CY + DISC_R], fill=(16, 10, 49))
bg.save(f"{OUT}/splash_bg.png")

# disc layer
disc = orig.convert("RGBA")
disc.putalpha(disc_mask())
disc.save(f"{OUT}/splash_disc.png")

# fixed sheen (same lobes/blur as the demo; alpha at full strength —
# Compose scales it to the demo's 0.55 envelope)
sheen = Image.new("RGBA", (S, S), (0, 0, 0, 0))
sd = ImageDraw.Draw(sheen)
sd.ellipse([CX + 40, CY - 360, CX + 430, CY - 40], fill=(255, 244, 214, 110))
sd.ellipse([CX - 430, CY + 60, CX - 60, CY + 360], fill=(255, 244, 214, 45))
sheen = sheen.filter(ImageFilter.GaussianBlur(70))
_dm = np.array(disc_mask()) / 255.0
_sa = np.array(sheen.getchannel("A")) / 255.0
sheen.putalpha(Image.fromarray((np.minimum(_sa, _dm) * 255).astype(np.uint8)))
sheen.save(f"{OUT}/splash_sheen.png")

LETTERS = [("o1", 237), ("u", 255), ("t", 270), ("r", 285), ("o2", 303)]

def sector_alpha(ang_deg, half=9.5, feather=3.0):
    yy, xx = np.mgrid[0:S, 0:S]
    dx, dy = xx - CX, yy - CY
    dist = np.sqrt(dx * dx + dy * dy)
    ang = (np.degrees(np.arctan2(dy, dx))) % 360
    dang = np.abs((ang - ang_deg + 180) % 360 - 180)
    ta = np.clip((half + feather - dang) / (2 * feather), 0, 1)
    r_in, r_out, rf = 141, 206, 7
    tr = np.clip((dist - (r_in - rf)) / (2 * rf), 0, 1) * np.clip(((r_out + rf) - dist) / (2 * rf), 0, 1)
    a = ta * tr
    a = a * a * (3 - 2 * a)
    return Image.fromarray((a * 255).astype(np.uint8))

dim_full = ImageEnhance.Color(ImageEnhance.Brightness(orig).enhance(0.45)).enhance(0.85).convert("RGBA")
bright_full = ImageEnhance.Brightness(orig).enhance(1.65).convert("RGBA")
# Panels are cropped to the ring bounding box to keep the APK small.
# Kotlin side (ui/SplashScreen.kt) uses these exact fractions of the
# 960px canvas: left 252/960, top 255/960, size 456/960.
RING_BOX = (252, 255, 252 + 456, 255 + 456)
for name, ang in LETTERS:
    sa = sector_alpha(ang)
    d = dim_full.copy(); d.putalpha(sa); d.crop(RING_BOX).save(f"{OUT}/splash_dim_{name}.png")
    b = bright_full.copy(); b.putalpha(sa); b.crop(RING_BOX).save(f"{OUT}/splash_bright_{name}.png")

# ring bloom overlays (uniform annulus tints; Compose scales alpha)
def annulus(r_out, r_in, blur):
    m = Image.new("L", (S, S), 0)
    dr = ImageDraw.Draw(m)
    dr.ellipse([CX - r_out, CY - r_out, CX + r_out, CY + r_out], fill=255)
    dr.ellipse([CX - r_in, CY - r_in, CX + r_in, CY + r_in], fill=0)
    return m.filter(ImageFilter.GaussianBlur(blur))

wide = Image.new("RGBA", (S, S), (255, 176, 46, 255))
wide.putalpha(annulus(212, 133, 14).point(lambda v: int(v * 0.40)))
wide.save(f"{OUT}/splash_bloom_wide.png")
core = Image.new("RGBA", (S, S), (255, 222, 130, 255))
core.putalpha(annulus(198, 147, 6).point(lambda v: int(v * 0.30)))
core.save(f"{OUT}/splash_bloom_core.png")

# centre-note bright patch: gold-masked, at pulse strength 0.85 (Compose
# scales alpha with the bump envelope)
def make_patch(cx_s, cy_s, r_s=52):
    cx, cy, r = cx_s * F, cy_s * F, r_s * F
    box = [int(cx - r), int(cy - r), int(cx + r), int(cy + r)]
    crop = orig.crop(box).convert("RGBA")
    yy, xx = np.mgrid[0:crop.size[1], 0:crop.size[0]]
    dist = np.sqrt((xx - crop.size[0] / 2) ** 2 + (yy - crop.size[1] / 2) ** 2) / r
    tt = np.clip((1.0 - dist) / 0.55, 0, 1)
    alpha = (tt * tt * (3 - 2 * tt) * 255).astype(np.uint8)
    crop.putalpha(Image.fromarray(alpha))
    return crop, box

note_patch, note_box = make_patch(800, 808, 52)
_na = np.array(note_patch.convert("RGB")).astype(int)
_gold = np.clip((_na[:, :, 0] - _na[:, :, 2] - 40) * 4, 0, 255).astype(np.uint8)
_alpha = np.minimum(np.array(note_patch.getchannel("A")), _gold)
bright = ImageEnhance.Brightness(note_patch.convert("RGB")).enhance(1.85)
note = bright.convert("RGBA")
note.putalpha(Image.fromarray(_alpha))
full = Image.new("RGBA", (S, S), (0, 0, 0, 0))
full.alpha_composite(note, (note_box[0], note_box[1]))
full.save(f"{OUT}/splash_note.png")

print("splash assets written to", OUT)
for f in sorted(os.listdir(OUT)):
    if f.startswith("splash_"):
        print(" ", f, os.path.getsize(os.path.join(OUT, f)) // 1024, "KB")
