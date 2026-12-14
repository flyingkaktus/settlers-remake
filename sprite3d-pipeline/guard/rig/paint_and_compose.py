"""Helper using Pillow (outside Blender) to paint crisp shield/face textures and assemble contact sheets."""
import math
import sys
from pathlib import Path
from PIL import Image, ImageDraw, ImageFont

OUT_DIR = Path(__file__).resolve().parent
REFS_DIR = OUT_DIR.parent / "legion" / "refs"
FONT_PATH = "/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf"


def superellipse_pts(cx, cy, rx, ry, power=2.35, n=160):
    pts = []
    for i in range(n):
        a = 2.0 * math.pi * i / n
        ca, sa = math.cos(a), math.sin(a)
        x = cx + rx * (1 if ca >= 0 else -1) * (abs(ca) ** (2.0 / power))
        y = cy + ry * (1 if sa >= 0 else -1) * (abs(sa) ** (2.0 / power))
        pts.append((x, y))
    return pts


def paint_inputs():
    # 1. Authentic Settlers III Roman L1 Scutum face texture:
    #    Broad luminous cream-yellow field, crisp deep royal-navy inner border, narrow gleaming steel outer rim,
    #    and compact high-contrast central steel boss (umbo) with dark lower-right crescent.
    size = 512
    img = Image.new("RGBA", (size, size), (198, 220, 242, 255))
    draw = ImageDraw.Draw(img)
    cx, cy = size // 2, size // 2

    # Crisp narrow outer steel rim -> dark royal-navy inner border -> broad luminous cream-ivory field
    draw.polygon(superellipse_pts(cx, cy, 250, 250, power=2.35), fill=(198, 220, 242, 255))
    draw.polygon(superellipse_pts(cx, cy, 236, 238, power=2.35), fill=(10, 18, 106, 255))
    draw.polygon(superellipse_pts(cx, cy, 212, 215, power=2.35), fill=(252, 249, 166, 255))
    draw.polygon(superellipse_pts(cx - 6, cy - 8, 186, 190, power=2.35), fill=(255, 253, 178, 255))

    # Subtle dark navy Roman rivets along inner border (matches pixel accents in SW/W/NW)
    for deg in (35, 145, 215, 325, 0, 90, 180, 270):
        rad = math.radians(deg)
        ca, sa = math.cos(rad), math.sin(rad)
        px = cx + 212 * (1 if ca >= 0 else -1) * (abs(ca) ** (2.0 / 2.35))
        py = cy + 215 * (1 if sa >= 0 else -1) * (abs(sa) ** (2.0 / 2.35))
        draw.ellipse((px - 6, py - 6, px + 6, py + 6), fill=(12, 22, 112, 255))

    # Compact crisp central steel boss (umbo) + dark navy lower-right crescent shadow
    draw.ellipse((cx - 32, cy - 28, cx + 38, cy + 40), fill=(12, 20, 98, 255))
    draw.ellipse((cx - 30, cy - 30, cx + 28, cy + 28), fill=(124, 146, 174, 255))
    draw.ellipse((cx - 20, cy - 22, cx + 10, cy + 8), fill=(235, 246, 255, 255))
    img.save(OUT_DIR / "_shield_face.png")

    # 2. Clean, warm Settlers III face shading texture (y=0 is TOP of head / v_uv=1.0, y=size is CHIN / v_uv=0.0):
    #    3D eyes and brows are real 3D geometry, so the texture provides smooth warm skin tones,
    #    soft eye-socket warmth, rosy cheeks, bright nose-bridge highlight, and a subtle resolute mouth at y=0.68.
    size = 256
    img = Image.new("RGBA", (size, size), (222, 152, 86, 255))
    draw = ImageDraw.Draw(img)

    # Upper forehead shadow under helmet brim (y = 0..0.28)
    draw.rectangle((0, 0, size, int(size * 0.28)), fill=(170, 108, 54, 255))
    # Lower jaw / neck shadow (y = 0.76..1.0)
    draw.rectangle((0, int(size * 0.76), size, size), fill=(168, 104, 52, 255))

    # Bright warm golden-peach face front (cheeks & nose zone, y = 0.30..0.74)
    draw.ellipse((int(size * 0.31), int(size * 0.28), int(size * 0.69), int(size * 0.75)), fill=(238, 172, 104, 255))
    # Nose bridge & tip warm highlight (center u=0.5, y = 0.38..0.56)
    draw.ellipse((int(size * 0.44), int(size * 0.38), int(size * 0.56), int(size * 0.58)), fill=(250, 190, 122, 255))

    # Gentle warm eye-socket shading directly behind the 3D eyes (u = 0.5 ± 0.068, y = 0.41)
    for sx in (-1, 1):
        ex = int(size * (0.5 + sx * 0.068))
        ey = int(size * 0.41)
        draw.ellipse((ex - 11, ey - 8, ex + 11, ey + 9), fill=(176, 110, 56, 255))

    # Warm rosy cheek accents (u = 0.5 ± 0.11, y = 0.56)
    for sx in (-1, 1):
        cx_p = int(size * (0.5 + sx * 0.11))
        cy_p = int(size * 0.56)
        draw.ellipse((cx_p - 12, cy_p - 7, cx_p + 12, cy_p + 7), fill=(224, 144, 86, 255))

    # Subtle resolute mouth line clearly BELOW the nose (y = 0.68 -> world Z ~ 1.23)
    draw.line((int(size * 0.465), int(size * 0.685), int(size * 0.535), int(size * 0.685)),
              fill=(124, 66, 32, 255), width=4)
    img.save(OUT_DIR / "_face_albedo.png")


def compose_sheets():
    f_title = ImageFont.truetype(FONT_PATH, 26)
    f_sub = ImageFont.truetype(FONT_PATH, 16)

    # A. Turntable
    angles = [
        "Vorn 3/4 (SW-Ansicht)",
        "Rechts (Schwert & Profil)",
        "Hinten 3/4 (Rückenplatte & Schärpe)",
        "Links (Scutum & Profil)",
    ]
    board = Image.new("RGB", (480 * 4 + 50, 620), "#162022")
    dr = ImageDraw.Draw(board)
    dr.text((20, 16), "Römischer Schwertkämpfer L1  •  Low-Poly Rig (Blender 5.1)", font=f_title, fill="#f5ead0")
    for i, label in enumerate(angles):
        im = Image.open(OUT_DIR / f"_turn_{i}.png").convert("RGB")
        x = 10 + i * 490
        board.paste(im, (x, 58))
        dr.text((x + 12, 600), label, font=f_sub, fill="#c4d9cc", anchor="ls")
    board.save(OUT_DIR / "Turntable.png")

    # B. Animations
    poses = ["Idle", "Walk (Links)", "Walk (Mitte)", "Walk (Rechts)", "Attack (Ausholen)", "Attack (Stoß)"]
    anim_board = Image.new("RGB", (360 * len(poses) + 10 * (len(poses) + 1), 490), "#162022")
    dr = ImageDraw.Draw(anim_board)
    dr.text((16, 12), "Rig-Animationen  •  Idle / Walk / Attack", font=f_title, fill="#f5ead0")
    for i, label in enumerate(poses):
        im = Image.open(OUT_DIR / f"_anim_{i}.png").convert("RGB")
        x = 10 + i * 370
        anim_board.paste(im, (x, 52))
        dr.text((x + 10, 476), label, font=f_sub, fill="#c4d9cc", anchor="ls")
    anim_board.save(OUT_DIR / "Animationen.png")

    # C. 6 Game-Size Sprites
    dirs = [
        ("SW", "south_west"),
        ("W",  "west"),
        ("NW", "north_west"),
        ("NO", "north_east"),
        ("O",  "east"),
        ("SO", "south_east"),
    ]
    sheet = Image.new("RGB", (1120, 560), "#182527")
    dr = ImageDraw.Draw(sheet)
    dr.text((24, 24), "Römischer Schwertkämpfer L1  •  6 Spielrichtungen (1× und 4×)", font=f_title, fill="#f8eed5")
    dr.text((24, 195), "Original", font=f_sub, fill="#f8eed5")
    dr.text((24, 415), "Blender Rig", font=f_sub, fill="#a8e1bf")
    for i, (short, dname) in enumerate(dirs):
        x = 160 + i * 156
        dr.text((x + 64, 72), short, font=f_sub, fill="#f8eed5")
        dr.rectangle((x, 96, x + 150, 302), fill="#50623f" if i % 2 else "#596d46")
        ref_matches = list(REFS_DIR.glob(f"*_l1_{dname}.png"))
        if ref_matches:
            ref_im = Image.open(ref_matches[0]).convert("RGBA")
            for sc, oy in [(1, 26), (4, 126)]:
                r = ref_im.resize((ref_im.width * sc, ref_im.height * sc), Image.NEAREST)
                sheet.paste(r, (x + 75 - r.width // 2, 96 + oy - r.height // 2), r)
        dr.rectangle((x, 314, x + 150, 520), fill="#50623f" if i % 2 else "#596d46")
        sp = Image.open(OUT_DIR / f"sprite_{dname}.png").convert("RGBA")
        px = sp.load()
        for py_i in range(sp.height):
            for px_i in range(sp.width):
                r_c, g_c, b_c, a_c = px[px_i, py_i]
                px[px_i, py_i] = (r_c, g_c, b_c, 255) if a_c >= 115 else (0, 0, 0, 0)
        bbox = sp.getbbox()
        sp_c = sp.crop(bbox) if bbox else sp
        sp_c.save(OUT_DIR / f"sprite_{dname}.png")
        for sc, oy in [(1, 26), (4, 126)]:
            r = sp_c.resize((sp_c.width * sc, sp_c.height * sc), Image.NEAREST)
            sheet.paste(r, (x + 75 - r.width // 2, 314 + oy - r.height // 2), r)
    sheet.save(OUT_DIR / "Sprites_6Richtungen.png")

    for f in OUT_DIR.glob("_*.png"):
        try:
            f.unlink()
        except OSError:
            pass


if __name__ == "__main__":
    mode = sys.argv[1] if len(sys.argv) > 1 else "paint"
    if mode == "paint":
        paint_inputs()
    elif mode == "compose":
        compose_sheets()
