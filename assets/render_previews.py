#!/usr/bin/env python3
"""Aperçus rendus de SmartPrinter pour le README.

Pas d'émulateur Android sur la machine de développement (pas de /dev/kvm),
donc ces images sont dessinées par code avec la palette, les textes français
et les composants exacts de l'interface 2.0 (voir MainActivity.java,
Ui.java et I18n.java). Données d'exemple, adresse générique, aucune marque.

Usage : python3 assets/render_previews.py   (requiert Pillow et Noto Sans)
"""
import math
import os
from PIL import Image, ImageDraw, ImageFilter, ImageFont

HERE = os.path.dirname(os.path.abspath(__file__))
S = 3  # échelle : 1 dp = 3 px

import glob
_FONT_DIRS = ["/usr/share/fonts/truetype/noto/", "/usr/share/fonts/truetype/",
              "/usr/share/fonts/"]
def _find_font(name):
    for d in _FONT_DIRS:
        hits = glob.glob(d + "**/" + name, recursive=True)
        if hits:
            return hits[0]
    raise FileNotFoundError(name + " introuvable (installer fonts-noto-core)")
_cache = {}

def font(size, weight=0):
    names = ["NotoSans-Regular.ttf", "NotoSans-Medium.ttf",
             "NotoSans-Bold.ttf", "NotoSans-ExtraBold.ttf"]
    key = (size, weight)
    if key not in _cache:
        _cache[key] = ImageFont.truetype(_find_font(names[weight]), int(size * S))
    return _cache[key]

def C(h):
    h = h.lstrip("#")
    return tuple(int(h[i:i + 2], 16) for i in (0, 2, 4))

# Palettes copiées de MainActivity.applyPalette()
LIGHT = dict(bg=C("EDF2F6"), surface=C("FFFFFF"), surface2=C("E3ECF3"),
             track=C("DCE7EF"), border=C("D8E3EC"), text=C("0B2237"),
             muted=C("4E6779"), navy=C("0C2B4A"), navy2=C("0E5A6E"),
             accent=C("0A6E60"), bright=C("18B7A5"), soft=C("D6F0E9"),
             pfrom=C("0C3A5E"), pto=C("0B7F6F"), onp=C("FFFFFF"),
             danger=C("B3261E"), dangersoft=C("FBE7E4"), warn=C("8A5500"),
             warnsoft=C("FFF1D6"), ok=C("0A6E60"), oksoft=C("D6F0E9"), dark=False)
DARK = dict(bg=C("071726"), surface=C("0F263C"), surface2=C("17344E"),
            track=C("1D3D58"), border=C("1E3E5A"), text=C("F0F6FA"),
            muted=C("A9BFD0"), navy=C("0E3354"), navy2=C("0B4A56"),
            accent=C("55E0C2"), bright=C("55E0C2"), soft=C("11413F"),
            pfrom=C("18B7A5"), pto=C("20B7E6"), onp=C("04222E"),
            danger=C("FF9D92"), dangersoft=C("3E1E24"), warn=C("FFC53D"),
            warnsoft=C("3A2E14"), ok=C("55E0C2"), oksoft=C("11413F"), dark=True)

MINT, CYAN, MAGENTA, YELLOW = C("55E0C2"), C("1493C4"), C("D6408C"), C("E8A90C")
GREEN, ORANGE, RED, SKY = C("18B7A5"), C("F0A020"), C("E5483C"), C("20B7E6")
ICE = C("B9D2E4")

# ------------------------------------------------------------------ primitifs

def rr(d, x, y, w, h, r, fill=None, outline=None, width=1):
    d.rounded_rectangle([x * S, y * S, (x + w) * S - 1, (y + h) * S - 1],
                        r * S, fill=fill, outline=outline,
                        width=max(1, int(width * S)))

def gradient(img, x, y, w, h, r, c1, c2):
    wpx, hpx = int(w * S), int(h * S)
    small = Image.new("RGB", (128, 128))
    px = small.load()
    for j in range(128):
        for i in range(128):
            t = (i / 127 + j / 127) / 2
            px[i, j] = tuple(int(c1[k] + (c2[k] - c1[k]) * t) for k in range(3))
    grad = small.resize((wpx, hpx), Image.BILINEAR)
    mask = Image.new("L", (wpx, hpx), 0)
    ImageDraw.Draw(mask).rounded_rectangle([0, 0, wpx - 1, hpx - 1], r * S, fill=255)
    img.paste(grad, (int(x * S), int(y * S)), mask)

def shadow(img, x, y, w, h, r, blur=7, alpha=46, dy=3):
    lay = Image.new("RGBA", img.size, (0, 0, 0, 0))
    ImageDraw.Draw(lay).rounded_rectangle(
        [x * S, (y + dy) * S, (x + w) * S, (y + h + dy) * S], r * S,
        fill=(8, 30, 50, alpha))
    img.paste(Image.alpha_composite(img.convert("RGBA"),
              lay.filter(ImageFilter.GaussianBlur(blur * S // 2))).convert("RGB"), (0, 0))

def text(d, x, y, s, size=15, color=(0, 0, 0), weight=0, anchor="la", spacing=None):
    d.text((x * S, y * S), s, font=font(size, weight), fill=color, anchor=anchor)

def tw(d, s, size=15, weight=0):
    return d.textlength(s, font=font(size, weight)) / S

def wrap(d, s, size, weight, maxw):
    words, lines, cur = s.split(), [], ""
    for w in words:
        t = (cur + " " + w).strip()
        if tw(d, t, size, weight) <= maxw or not cur:
            cur = t
        else:
            lines.append(cur); cur = w
    if cur: lines.append(cur)
    return lines

def para(d, x, y, s, size=15, color=(0, 0, 0), weight=0, maxw=300, lh=1.32):
    for i, line in enumerate(wrap(d, s, size, weight, maxw)):
        text(d, x, y + i * size * lh, line, size, color, weight)
    return y + len(wrap(d, s, size, weight, maxw)) * size * lh

def dot(d, cx, cy, r, color):
    d.ellipse([(cx - r) * S, (cy - r) * S, (cx + r) * S, (cy + r) * S], fill=color)

# --------------------------------------------------------------------- icônes
# Mêmes tracés filaires que Ui.Icon (grille 24, trait 1.8, bouts ronds).

def icon(d, kind, cx, cy, size, color, w=1.8):
    s = size / 24.0
    ox, oy = cx - size / 2, cy - size / 2
    lw = max(2, int(w * s * S))
    X = lambda v: (ox + v * s) * S
    Y = lambda v: (oy + v * s) * S
    def line(a, b, c, e):
        d.line([X(a), Y(b), X(c), Y(e)], fill=color, width=lw)
        for px, py in ((a, b), (c, e)):
            r = lw / 2
            d.ellipse([X(px) - r, Y(py) - r, X(px) + r, Y(py) + r], fill=color)
    def poly(p, close=False):
        pts = [(X(p[i]), Y(p[i + 1])) for i in range(0, len(p), 2)]
        if close: pts.append(pts[0])
        d.line(pts, fill=color, width=lw, joint="curve")
        if not close:
            for px, py in (pts[0], pts[-1]):
                r = lw / 2
                d.ellipse([px - r, py - r, px + r, py + r], fill=color)
    def circ(a, b, r, fill=False):
        box = [X(a - r), Y(b - r), X(a + r), Y(b + r)]
        d.ellipse(box, fill=color if fill else None,
                  outline=None if fill else color, width=lw)
    def rrect(a, b, c, e, r):
        d.rounded_rectangle([X(a), Y(b), X(c), Y(e)], r * s * S, outline=color, width=lw)
    def arc(a, b, r, start, sweep):
        d.arc([X(a - r), Y(b - r), X(a + r), Y(b + r)], start, start + sweep,
              fill=color, width=lw)

    if kind == "home":
        poly([4, 11, 12, 4.2, 20, 11]); poly([6, 9.4, 6, 19.4, 18, 19.4, 18, 9.4])
        poly([9.8, 19.4, 9.8, 14.6, 14.2, 14.6, 14.2, 19.4])
    elif kind == "scan":
        poly([8, 4, 5.4, 4, 4, 5.4, 4, 8]); poly([16, 4, 18.6, 4, 20, 5.4, 20, 8])
        poly([20, 16, 20, 18.6, 18.6, 20, 16, 20]); poly([8, 20, 5.4, 20, 4, 18.6, 4, 16])
        line(7, 12, 17, 12)
    elif kind in ("print", "printer"):
        poly([7, 8, 7, 4.2, 17, 4.2, 17, 8]); rrect(4, 8, 20, 16, 2.4)
        poly([7, 13.4, 7, 19.8, 17, 19.8, 17, 13.4]); circ(17.4, 11, 1, True)
        line(9.6, 16.8, 14.4, 16.8)
    elif kind == "more":
        rrect(4.2, 4.2, 10.4, 10.4, 2); rrect(13.6, 4.2, 19.8, 10.4, 2)
        rrect(4.2, 13.6, 10.4, 19.8, 2); circ(16.7, 16.7, 1.6, True)
    elif kind == "check":
        poly([4.8, 12.6, 9.8, 17.4, 19.2, 6.8])
    elif kind == "plus":
        line(12, 5, 12, 19); line(5, 12, 19, 12)
    elif kind == "file":
        poly([6.4, 20.2, 6.4, 3.8, 13.6, 3.8, 17.6, 7.8, 17.6, 20.2, 6.4, 20.2])
        poly([13.6, 3.8, 13.6, 7.8, 17.6, 7.8]); line(9.4, 12.4, 14.6, 12.4)
        line(9.4, 15.8, 14.6, 15.8)
    elif kind == "shield":
        pts = [(12, 3.8), (18.6, 6), (18.6, 11.6)]
        for t in [i / 12 for i in range(13)]:
            pts.append((18.6 - 6.6 * t, 11.6 + 8.6 * math.sin(t * math.pi / 2) ** 1.4))
        for t in [i / 12 for i in range(12, -1, -1)]:
            pts.append((5.4 + 6.6 * (1 - t) if False else 12 - 6.6 * t,
                        11.6 + 8.6 * math.sin((1 - t) * math.pi / 2) ** 1.4 if t else 20.2))
        pts = [(12, 3.8), (18.6, 6), (18.6, 11.4), (17.6, 15.4), (15.2, 18.4),
               (12, 20.2), (8.8, 18.4), (6.4, 15.4), (5.4, 11.4), (5.4, 6)]
        poly([v for p in pts for v in p], close=True)
        poly([9, 11.8, 11.2, 14, 15.2, 9.2])
    elif kind == "drop":
        pts = []
        for i in range(41):
            a = math.pi * i / 40
            pts.append((12 + 6.4 * math.cos(a), 14.6 + 6.4 * math.sin(a)))
        path = [(12, 3.6), (15.6, 8.2), (18.0, 12.2)] + pts + [(6.0, 12.2), (8.4, 8.2)]
        poly([v for p in path for v in p], close=True)
    elif kind == "stack":
        rrect(7.4, 7.4, 19.8, 19.8, 2.4)
        poly([16.6, 7.4, 16.6, 4.2, 4.2, 4.2, 4.2, 16.6, 7.4, 16.6])
    elif kind == "download":
        line(12, 4.2, 12, 14.8); poly([7.4, 10.6, 12, 15.2, 16.6, 10.6])
        line(5, 19.8, 19, 19.8)
    elif kind == "trash":
        line(4.6, 6.6, 19.4, 6.6); poly([6.6, 6.6, 7.4, 19.4, 16.6, 19.4, 17.4, 6.6])
        poly([9.4, 6.6, 9.4, 4.2, 14.6, 4.2, 14.6, 6.6])
    elif kind == "refresh":
        arc(12, 12, 7.6, -40, 300); poly([19.8, 4.6, 19.6, 9.2, 15, 9])
    elif kind == "share":
        line(12, 14.6, 12, 4.4); poly([7.6, 8.2, 12, 4, 16.4, 8.2])
        poly([5.4, 11.4, 5.4, 19.4, 18.6, 19.4, 18.6, 11.4])
    elif kind == "image":
        rrect(4, 5, 20, 19, 2.6); circ(8.6, 9.6, 1.4, True)
        poly([4.8, 17, 10, 12.4, 13.4, 15.2, 15.6, 13.4, 19.2, 16.4])

# ------------------------------------------------------------------ composants

W, H = 400, 850

def screen(p):
    img = Image.new("RGB", (W * S, H * S), p["bg"])
    return img, ImageDraw.Draw(img)

def card(img, d, p, x, y, w, h, fill=None, r=24):
    if not p["dark"] and fill is None:
        shadow(img, x, y, w, h, r, alpha=34)
        d = ImageDraw.Draw(img)
    rr(d, x, y, w, h, r, fill=fill or p["surface"],
       outline=p["border"] if (p["dark"] and fill is None) else None)
    return d

def section(d, p, x, y, ic, title):
    rr(d, x, y, 36, 36, 12, fill=p["soft"])
    icon(d, ic, x + 18, y + 18, 20, p["accent"])
    text(d, x + 48, y + 18, title, 18, p["text"], 2, anchor="lm")

def title_block(d, p, title, subtitle, y=26):
    text(d, 20, y, title, 30, p["text"], 2)
    return para(d, 20, y + 42, subtitle, 14.5, p["muted"], 0, 340) + 8

def button(img, d, p, x, y, w, label, ic=None, style="primary", h=56):
    if style == "primary":
        if not p["dark"]:
            shadow(img, x, y, w, h, 28, alpha=50); d = ImageDraw.Draw(img)
        gradient(img, x, y, w, h, 28, p["pfrom"], p["pto"]); d = ImageDraw.Draw(img)
        fg = p["onp"]
    elif style == "secondary":
        rr(d, x, y, w, h, 28, fill=p["surface2"]); fg = p["text"]
    else:
        fg = p["accent"]
    lw = tw(d, label, 16, 2)
    total = lw + (31 if ic else 0)
    sx = x + (w - total) / 2
    if ic:
        icon(d, ic, sx + 10.5, y + h / 2, 21, fg)
        sx += 31
    text(d, sx, y + h / 2, label, 16, fg, 2, anchor="lm")
    return d

def nav(img, d, p, active):
    y, h = H - 16 - 72, 72
    shadow(img, 16, y, W - 32, h, 30, blur=10, alpha=70 if not p["dark"] else 110, dy=4)
    d = ImageDraw.Draw(img)
    rr(d, 16, y, W - 32, h, 30, fill=p["surface"],
       outline=p["border"] if p["dark"] else None)
    items = [("home", "Accueil"), ("scan", "Scan"), ("print", "Imprimer"), ("more", "Plus")]
    iw = (W - 32 - 16) / 4
    for i, (ic, lab) in enumerate(items):
        x = 24 + i * iw
        if i == active:
            rr(d, x + 2, y + 8, iw - 4, h - 16, 22, fill=p["soft"])
        col = p["accent"] if i == active else p["muted"]
        icon(d, ic, x + iw / 2, y + 27, 25, col)
        text(d, x + iw / 2, y + 53, lab, 12, col, 2 if i == active else 1, anchor="mm")
    return d

def ring(d, cx, cy, size, percent, colors, track, txt):
    thick = size * 0.115
    r = size / 2 - thick / 2 - 1
    box = [(cx - r) * S, (cy - r) * S, (cx + r) * S, (cy + r) * S]
    d.arc(box, 0, 360, fill=track, width=int(thick * S))
    sweep = 360 * percent / 100
    n = len(colors); gap = 5 if n > 1 else 0
    for i, col in enumerate(colors):
        seg = sweep / n
        start = -90 + i * seg + (gap / 2 if i else 0)
        length = seg - (gap if n > 1 else 0)
        d.arc(box, start, start + length, fill=col, width=int(thick * S))
        for a in (start, start + length):  # bouts ronds
            rad = math.radians(a)
            dot(d, cx + (r - thick / 2) * math.cos(rad), cy + (r - thick / 2) * math.sin(rad), thick / 2, col)
    text(d, cx, cy, f"{percent} %", 27, txt, 2, anchor="mm")

def hero(img, d, p, y):
    h = 166
    if not p["dark"]:
        shadow(img, 20, y, 360, h, 28, alpha=64, dy=5); d = ImageDraw.Draw(img)
    gradient(img, 20, y, 360, h, 28, p["navy"], p["navy2"])
    d = ImageDraw.Draw(img)
    # halo décoratif discret, comme le dégradé bleu nuit -> turquoise
    lay = Image.new("RGBA", img.size, (0, 0, 0, 0))
    ld = ImageDraw.Draw(lay)
    ld.ellipse([272 * S, (y - 66) * S, 452 * S, (y + 114) * S], fill=(85, 224, 194, 34))
    ld.ellipse([310 * S, (y + 92) * S, 420 * S, (y + 202) * S], fill=(32, 183, 230, 26))
    lay = lay.filter(ImageFilter.GaussianBlur(18 * S))
    mask = Image.new("L", img.size, 0)
    ImageDraw.Draw(mask).rounded_rectangle([20 * S, y * S, 380 * S, (y + h) * S], 28 * S, fill=255)
    base = img.convert("RGBA"); base.paste(lay, (0, 0), Image.composite(
        lay.split()[3], Image.new("L", img.size, 0), mask))
    img.paste(base.convert("RGB"), (0, 0)); d = ImageDraw.Draw(img)

    x = 42
    # fond blanc translucide 0x26FFFFFF sur le dégradé
    lay = Image.new("RGBA", img.size, (0, 0, 0, 0))
    ImageDraw.Draw(lay).rounded_rectangle(
        [x * S, (y + 20) * S, (x + 48) * S, (y + 68) * S], 16 * S, fill=(255, 255, 255, 38))
    img.paste(Image.alpha_composite(img.convert("RGBA"), lay).convert("RGB"), (0, 0))
    d = ImageDraw.Draw(img)
    icon(d, "printer", x + 24, y + 44, 27, MINT)
    text(d, x + 62, y + 24, "SmartPrinter", 17, (255, 255, 255), 2)
    text(d, x + 62, y + 48, "192.168.1.50", 13, ICE, 0)
    # pilule Connectée
    py = y + 82
    pw = 34 + tw(d, "Connectée", 13, 2) + 16
    lay = Image.new("RGBA", img.size, (0, 0, 0, 0))
    ImageDraw.Draw(lay).rounded_rectangle(
        [x * S, py * S, (x + pw) * S, (py + 34) * S], 20 * S, fill=(255, 255, 255, 38))
    img.paste(Image.alpha_composite(img.convert("RGBA"), lay).convert("RGB"), (0, 0))
    d = ImageDraw.Draw(img)
    dot(d, x + 19.5, py + 17, 5.5, MINT)
    text(d, x + 34, py + 17, "Connectée", 13, (255, 255, 255), 2, anchor="lm")
    text(d, x, y + 126, "Prête à imprimer", 29, (255, 255, 255), 2)
    return d, y + h + 14

# ---------------------------------------------------------------------- écrans

def home(p):
    img, d = screen(p)
    y = title_block(d, p, "Mon imprimante",
                    "Tout reste sur ton réseau local, aucun cloud.")
    d, y = hero(img, d, p, y + 6)
    # aucune alerte
    d = card(img, d, p, 20, y, 360, 58, fill=p["oksoft"])
    rr(d, 40, y + 11, 36, 36, 12, fill=p["surface"])
    icon(d, "check", 58, y + 29, 20, p["ok"])
    text(d, 88, y + 29, "Aucune alerte.", 16, p["text"], 1, anchor="lm")
    y += 70
    # encre
    d = card(img, d, p, 20, y, 360, 246)
    section(d, p, 40, y + 18, "drop", "Encre")
    black = C("D7E3ED") if p["dark"] else C("22303E")
    for cx, pct, cols, name, pages in (
            (112, 72, [black], "Noir", "240"),
            (288, 46, [CYAN, MAGENTA, YELLOW], "Couleur", "130")):
        ring(d, cx, y + 122, 112, pct, cols, p["track"], p["text"])
        text(d, cx, y + 194, name, 16, p["text"], 2, anchor="mm")
        text(d, cx, y + 214, "Pages restantes estimées", 12.5, p["muted"], 0, anchor="mm")
        text(d, cx, y + 231, pages, 12.5, p["muted"], 1, anchor="mm")
    y += 258
    # forfait
    d = card(img, d, p, 20, y, 360, 150)
    section(d, p, 40, y + 18, "stack", "Forfait pages")
    text(d, 40, y + 66, "63 pages restantes", 27, p["text"], 2)
    text(d, 40, y + 102, "37 pages utilisées sur 100 ce cycle", 15, p["muted"], 0)
    rr(d, 40, y + 128, 320, 12, 6, fill=p["track"])
    gradient(img, 40, y + 128, 320 * 0.37, 12, 6, GREEN, SKY)
    d = ImageDraw.Draw(img)
    d = nav(img, d, p, 0)
    return img

def doc_page(img, d, x, y, w, h, variant, border):
    shadow(img, x, y, w, h, 8, alpha=40, dy=2); d = ImageDraw.Draw(img)
    rr(d, x, y, w, h, 8, fill=(255, 255, 255), outline=border)
    m = w * 0.13
    ink, grey, faint = C("22303E"), C("8CA2B5"), C("D3E2EE")
    if variant == 0:      # lettre
        rr(d, x + m, y + 16, w * 0.34, 7, 3.5, fill=C("0C2B4A"))
        rr(d, x + m, y + 30, w * 0.52, 4, 2, fill=faint)
        rr(d, x + m, y + 48, w * 0.62, 6, 3, fill=ink)
        yy = y + 68
        for i, f in enumerate([.74, .74, .68, .74, .45]):
            if f: rr(d, x + m, yy, w * f, 4.2, 2.1, fill=C("B9CBD9"))
            yy += 11
        rr(d, x + m, yy + 4, w * 0.30, 4.2, 2.1, fill=grey)
    elif variant == 1:    # tableau
        rr(d, x + m, y + 16, w * 0.56, 6.5, 3, fill=ink)
        ty = y + 38
        rr(d, x + m, ty, w - 2 * m, 15, 4, fill=C("0C2B4A"))
        for i in range(5):
            yy = ty + 19 + i * 17
            if i % 2 == 0: rr(d, x + m, yy - 3, w - 2 * m, 15, 4, fill=C("EEF4F8"))
            rr(d, x + m + 6, yy + 2, w * 0.34, 4, 2, fill=C("9FB4C6"))
            rr(d, x + w * 0.66, yy + 2, w * 0.16, 4, 2, fill=C("9FB4C6"))
    else:                 # photo / paysage
        gradient(img, x + m, y + 16, w - 2 * m, h * 0.52, 6, C("CDEFFF"), C("8FD3E8"))
        d = ImageDraw.Draw(img)
        dot(d, x + w * 0.72, y + 16 + h * 0.14, w * 0.075, C("FFC53D"))
        base = y + 16 + h * 0.52
        d.polygon([((x + m) * S, base * S), ((x + w * .38) * S, (y + h * .30) * S),
                   ((x + w * .56) * S, (y + h * .42) * S), ((x + w * .70) * S, (y + h * .34) * S),
                   ((x + w - m) * S, base * S)], fill=GREEN)
        yy = base + 16
        for f in (.66, .74, .42):
            rr(d, x + m, yy, w * f, 4.2, 2.1, fill=C("B9CBD9")); yy += 11
    return d

def chips(d, p, x, y, w, labels, sel):
    rr(d, x, y, w, 48, 24, fill=p["surface2"])
    iw = (w - 8) / len(labels)
    for i, lab in enumerate(labels):
        if i == sel:
            rr(d, x + 4 + i * iw, y + 4, iw, 40, 20, fill=p["surface"],
               outline=p["border"] if p["dark"] else None)
        text(d, x + 4 + iw * (i + .5), y + 24, lab, 14.5,
             p["text"] if i == sel else p["muted"], 2 if i == sel else 1, anchor="mm")

def scan(p):
    img, d = screen(p)
    y = title_block(d, p, "Numériser",
                    "Pose le document, numérise page par page, puis enregistre "
                    "un seul PDF ou des images.")
    d = card(img, d, p, 20, y + 4, 360, 176)
    cy = y + 22
    text(d, 40, cy, "Source", 13, p["muted"], 2)
    chips(d, p, 40, cy + 22, 320, ["Vitre", "Chargeur automatique"], 0)
    text(d, 40, cy + 86, "Résolution", 13, p["muted"], 2)
    chips(d, p, 40, cy + 108, 320, ["200 dpi", "300 dpi", "600 dpi"], 1)
    y = y + 4 + 190
    text(d, 20, y, "Pages : 3", 18, p["text"], 2)
    text(d, 380, y + 2, "Tout effacer", 13.5, p["accent"], 2, anchor="ra")
    y += 34
    pw, ph, gap = 112, 158, 12
    for i in range(3):
        x = 20 + i * (pw + gap)
        d = card(img, d, p, x, y, pw, ph + 34, r=22)
        d = doc_page(img, d, x + 10, y + 10, pw - 20, ph - 14, i, p["border"])
        dot(d, x + 20, y + 20, 13, C("0C2B4A"))
        text(d, x + 20, y + 20, str(i + 1), 13, (255, 255, 255), 2, anchor="mm")
        text(d, x + pw / 2, y + ph + 16, f"Page {i + 1}", 13, p["muted"], 1, anchor="mm")
    y += ph + 48
    text(d, 200, y, "Touche une page pour l'agrandir.", 13, p["muted"], 0, anchor="mm")
    y += 20
    d = button(img, d, p, 20, y, 360, "Ajouter une page", "plus", "secondary")
    y += 66
    d = button(img, d, p, 20, y, 360, "Enregistrer en PDF", "download", "primary")
    d = nav(img, d, p, 1)
    return img

def print_screen(p):
    img, d = screen(p)
    y = title_block(d, p, "Imprimer",
                    "Choisis un fichier, puis envoie-le directement à "
                    "l'imprimante, sans passer par un cloud.")
    # fichier choisi
    d = card(img, d, p, 20, y + 4, 360, 88)
    rr(d, 40, y + 24, 48, 48, 16, fill=p["soft"])
    icon(d, "file", 64, y + 48, 26, p["accent"])
    text(d, 102, y + 28, "document.pdf", 16.5, p["text"], 2)
    text(d, 102, y + 53, "PDF · 3 pages · 482 Ko", 13.5, p["muted"], 0)
    y = y + 4 + 102
    # contrôle
    ch = 386
    d = card(img, d, p, 20, y, 360, ch)
    section(d, p, 40, y + 18, "shield", "Contrôle avant impression")
    # feu tricolore : boîtier bleu nuit, vert allumé
    fy = y + 72
    rr(d, 40, fy, 58, 150, 26, fill=C("0C2B4A"))
    for i, (col, on) in enumerate(((RED, False), (ORANGE, False), (GREEN, True))):
        cy = fy + 31 + i * 45
        if on:
            lay = Image.new("RGBA", img.size, (0, 0, 0, 0))
            ImageDraw.Draw(lay).ellipse([51 * S, (cy - 18) * S, 87 * S, (cy + 18) * S],
                                        fill=GREEN + (64,))
            img.paste(Image.alpha_composite(img.convert("RGBA"),
                      lay.filter(ImageFilter.GaussianBlur(4 * S))).convert("RGB"), (0, 0))
            d = ImageDraw.Draw(img)
        dot(d, 69, cy, 12, col if on else C("24425E"))
        if on: dot(d, 65, cy - 4, 3.6, MINT)
    text(d, 116, fy + 2, "Feu vert", 26, p["ok"], 2)
    yy = para(d, 116, fy + 40,
              "L'imprimante répond bien, là, maintenant : connexion stable, "
              "prête et rien qui bloque.", 15, p["muted"], 0, 244)
    text(d, 116, yy + 8, "Temps de réponse : 84 ms", 14, p["text"], 1)
    # lignes de contrôle
    rows = [("L'imprimante répond", "3 réponses propres de suite"),
            ("Connexion stable", None),
            ("Papier : rien à signaler", None),
            ("Encre : rien à signaler", None)]
    yy = y + 238
    for lab, val in rows:
        dot(d, 45.5, yy + 10, 5.5, GREEN)
        text(d, 63, yy, lab, 15, p["text"], 1)
        if val:
            text(d, 63, yy + 21, val, 14, p["muted"], 0); yy += 21
        yy += 31
    y += ch + 14
    d = button(img, d, p, 20, y, 360, "Imprimer en direct", "print", "primary", h=62)
    y += 74
    para(d, 20, y, "L'app n'envoie chaque travail qu'une seule fois et ne réessaie "
                   "jamais toute seule : pas de page en double.",
         13.5, p["muted"], 0, 360)
    d = nav(img, d, p, 2)
    return img

# --------------------------------------------------------------------- bannière

def logo(img, x, y, size, r=None):
    """Redessine logo.svg (grille 108) à la taille voulue."""
    k = size / 108.0
    lay = Image.new("RGBA", (int(size * S), int(size * S)), (0, 0, 0, 0))
    d = ImageDraw.Draw(lay)
    def X(v): return v * k * S
    def box(a, b, c, e): return [X(a), X(b), X(c), X(e)]
    def rrect(a, b, c, e, rad, fill):
        d.rounded_rectangle(box(a, b, c, e), X(rad), fill=fill)
    def circ(a, b, r, fill):
        d.ellipse(box(a - r, b - r, a + r, b + r), fill=fill)
    d.rectangle(box(0, 0, 108, 108), fill=C("0C2B4A"))
    circ(92, 10, 34, C("155E7A")); circ(6, 104, 30, C("123E66")); circ(92, 10, 18, C("17829A"))
    for a, b, r in ((83, 32, 7), (83, 32.5, 3.5)):
        d.arc(box(a - r, b - r, a + r, b + r), 205, 335, fill=MINT, width=max(2, int(X(2.6))))
    circ(83, 33, 2, MINT)
    rrect(38, 17, 70, 44, 3, (255, 255, 255))
    rrect(43, 23, 65, 26, 1.5, ICE); rrect(43, 29, 59, 32, 1.5, C("D3E2EE"))
    rrect(23, 40, 85, 70, 8, C("081D33"))
    rrect(22, 37, 84, 67, 8, C("F2F6FA"))
    rrect(22, 37, 84, 49, 6, C("DCE8F2"))
    rrect(34, 41, 72, 46, 2.5, C("183650"))
    rrect(28, 53, 41, 60, 2, C("123E66")); rrect(30.5, 55.5, 38.5, 57.5, 1, MINT)
    circ(77, 56.5, 3.2, GREEN)
    for a, col in ((49, C("20B7E6")), (56, C("E94F9A")), (63, C("FFC53D"))):
        circ(a, 56.5, 2.6, col)
    rrect(32, 63, 76, 69, 3, C("183650"))
    rrect(36, 67, 72, 91, 3, (255, 255, 255))
    rrect(41, 71, 67, 83, 2, C("CDEFFF"))
    circ(61, 75, 3, C("FFC53D"))
    d.polygon([(X(a), X(b)) for a, b in ((41, 83), (50, 75), (56, 80), (61, 76), (67, 83))],
              fill=GREEN)
    rrect(43, 86, 65, 88.4, 1.2, ICE)
    if r:
        mask = Image.new("L", lay.size, 0)
        ImageDraw.Draw(mask).rounded_rectangle([0, 0, lay.size[0] - 1, lay.size[1] - 1],
                                               r * S, fill=255)
        lay.putalpha(mask)
    img.paste(lay, (int(x * S), int(y * S)), lay)
    return ImageDraw.Draw(img)

def phone(img, shot, x, y, w, tilt=0):
    """Capture dans un cadre de téléphone simple, éventuellement inclinée."""
    h = w * H / W
    pad = 26
    lay = Image.new("RGBA", (int((w + 2 * pad) * S), int((h + 2 * pad) * S)), (0, 0, 0, 0))
    sh = Image.new("RGBA", lay.size, (0, 0, 0, 0))
    ImageDraw.Draw(sh).rounded_rectangle(
        [pad * S, (pad + 8) * S, (pad + w) * S, (pad + h + 8) * S], 40 * S,
        fill=(2, 12, 24, 165))
    lay = Image.alpha_composite(lay, sh.filter(ImageFilter.GaussianBlur(9 * S)))
    d = ImageDraw.Draw(lay)
    d.rounded_rectangle([pad * S, pad * S, (pad + w) * S, (pad + h) * S], 40 * S,
                        fill=(10, 24, 38, 255))
    bez = 7
    inner = shot.resize((int((w - 2 * bez) * S), int((h - 2 * bez) * S)), Image.LANCZOS)
    mask = Image.new("L", inner.size, 0)
    ImageDraw.Draw(mask).rounded_rectangle([0, 0, inner.size[0] - 1, inner.size[1] - 1],
                                           34 * S, fill=255)
    lay.paste(inner, (int((pad + bez) * S), int((pad + bez) * S)), mask)
    d = ImageDraw.Draw(lay)
    d.ellipse([((pad + w / 2) - 5) * S, (pad + 13) * S,
               ((pad + w / 2) + 5) * S, (pad + 23) * S], fill=(10, 24, 38, 255))
    if tilt:
        lay = lay.rotate(tilt, resample=Image.BICUBIC, expand=True)
    img.paste(lay, (int((x - pad) * S), int((y - pad) * S)), lay)

def banner(shots):
    bw, bh = 1280, 500
    img = Image.new("RGB", (bw * S, bh * S), C("0C2B4A"))
    gradient(img, 0, 0, bw, bh, 0, C("081D33"), C("0E5A6E"))
    # halos turquoise / cyan, comme le logo
    lay = Image.new("RGBA", img.size, (0, 0, 0, 0))
    ld = ImageDraw.Draw(lay)
    ld.ellipse([760 * S, -300 * S, 1360 * S, 300 * S], fill=(23, 130, 154, 120))
    ld.ellipse([-220 * S, 280 * S, 300 * S, 800 * S], fill=(18, 62, 102, 150))
    ld.ellipse([980 * S, 300 * S, 1380 * S, 700 * S], fill=(85, 224, 194, 40))
    img.paste(Image.alpha_composite(img.convert("RGBA"),
              lay.filter(ImageFilter.GaussianBlur(60 * S))).convert("RGB"), (0, 0))
    d = ImageDraw.Draw(img)
    # points d'encre en filigrane
    for cx, cy, r, col in ((640, 66, 5, SKY), (672, 66, 5, C("E94F9A")),
                           (704, 66, 5, C("FFC53D")), (96, 452, 4, MINT)):
        dot(d, cx, cy, r, col)

    d = logo(img, 72, 70, 92, r=26)
    text(d, 188, 82, "SmartPrinter", 52, (255, 255, 255), 3)
    text(d, 190, 144, "ANDROID · RÉSEAU LOCAL · ZÉRO CLOUD", 14, MINT, 2)
    y = para(d, 74, 206,
             "Ton imprimante, sans l'application du fabricant : encre, scan "
             "multi-pages et impression directe, uniquement sur ton Wi-Fi.",
             21, C("D7E6F2"), 0, 560, lh=1.38)
    feats = [("drop", "Encre et forfait pages"),
             ("scan", "Scan multi-pages, un seul PDF"),
             ("shield", "Feu vert avant d'imprimer")]
    y += 22
    for ic, lab in feats:
        lay = Image.new("RGBA", img.size, (0, 0, 0, 0))
        ImageDraw.Draw(lay).rounded_rectangle(
            [74 * S, y * S, (74 + 40) * S, (y + 40) * S], 13 * S, fill=(255, 255, 255, 30))
        img.paste(Image.alpha_composite(img.convert("RGBA"), lay).convert("RGB"), (0, 0))
        d = ImageDraw.Draw(img)
        icon(d, ic, 94, y + 20, 22, MINT)
        text(d, 130, y + 20, lab, 18, (255, 255, 255), 1, anchor="lm")
        y += 54
    # téléphones : accueil clair devant, scan et feu vert derrière
    phone(img, shots["print"], 1036, 96, 196, tilt=-5)
    phone(img, shots["scan"], 700, 108, 196, tilt=5)
    phone(img, shots["home"], 864, 54, 216, tilt=0)
    return img

def write_svg(img, name, width):
    """SVG avec l'image embarquée : GitHub l'affiche dans le README, et le
    fichier reste du texte, ce que le connecteur utilisé pour pousser le
    code sait transporter (pas les PNG binaires)."""
    import base64, io
    h = round(img.size[1] * width / img.size[0])
    small = img.resize((width, h), Image.LANCZOS)
    buf = io.BytesIO()
    small.save(buf, "JPEG", quality=90, optimize=True)
    data = base64.b64encode(buf.getvalue()).decode()
    svg = ('<svg xmlns="http://www.w3.org/2000/svg" '
           f'viewBox="0 0 {width} {h}" width="{width}" height="{h}">'
           f'<image width="{width}" height="{h}" '
           f'href="data:image/jpeg;base64,{data}"/></svg>\n')
    open(os.path.join(HERE, name + ".svg"), "w").write(svg)


def main():
    shots = {}
    for name, im in (("accueil-clair", home(LIGHT)), ("accueil-sombre", home(DARK)),
                     ("scan", scan(LIGHT)), ("impression", print_screen(LIGHT))):
        im.save(os.path.join(HERE, name + ".png"), optimize=True)
        write_svg(im, name, 720)
        shots[name] = im
        print(name, im.size)
    b = banner({"home": shots["accueil-clair"], "scan": shots["scan"],
                "print": shots["impression"]})
    b.save(os.path.join(HERE, "banniere.png"), optimize=True)
    write_svg(b, "banniere", 1920)
    print("banniere", b.size)

if __name__ == "__main__":
    main()
