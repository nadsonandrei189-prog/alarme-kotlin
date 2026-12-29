#!/usr/bin/env python3
"""Ícone do Alarme v1.1: sino verde-sálvia sobre grafite, um símbolo,
sem texto e sem brilho — paleta sóbria. PNG nas 5 densidades."""
import math
import os
from PIL import Image, ImageDraw, ImageFilter

ROOT = os.path.expanduser("~/workspace/android/alarme/app/src/main/res")
SIZES = {
    "mipmap-mdpi": 48,
    "mipmap-hdpi": 72,
    "mipmap-xhdpi": 96,
    "mipmap-xxhdpi": 144,
    "mipmap-xxxhdpi": 192,
}
S = 1024  # desenho em alta, reduz depois


def lerp(c1, c2, t):
    return tuple(int(a + (b - a) * t) for a, b in zip(c1, c2))


def draw_icon():
    img = Image.new("RGB", (S, S))
    px = img.load()
    top = (20, 23, 28)      # grafite
    mid = (20, 23, 28)
    glow_c = (25, 30, 36)
    for y in range(S):
        t = y / S
        if t < 0.6:
            color = lerp(top, mid, t / 0.6)
        else:
            color = lerp(mid, glow_c, (t - 0.6) / 0.4)
        for x in range(S):
            px[x, y] = color

    # brilho radial atrás do sino
    glow = Image.new("RGB", (S, S), (0, 0, 0))
    gd = ImageDraw.Draw(glow)
    cx, cy = S * 0.5, S * 0.46
    for r in range(int(S * 0.48), 0, -4):
        t = 1 - r / (S * 0.48)
        c = lerp((0, 0, 0), (16, 22, 18), t * t)
        gd.ellipse([cx - r, cy - r, cx + r, cy + r], fill=c)
    glow = glow.filter(ImageFilter.GaussianBlur(30))
    img = Image.blend(img, Image.blend(img, glow, 0.85), 0.9)
    # soma o brilho de forma aditiva suave
    from PIL import ImageChops
    img = ImageChops.add(img, glow.point(lambda v: int(v * 0.55)))

    d = ImageDraw.Draw(img, "RGBA")
    cx, cy = S * 0.5, S * 0.47

    # arcos de som
    for side in (-1, 1):
        for i, (radius, alpha, width) in enumerate(
            [(S * 0.30, 150, 26), (S * 0.385, 90, 22)]
        ):
            bbox = [cx - radius, cy - radius, cx + radius, cy + radius]
            if side < 0:
                d.arc(bbox, start=140, end=220, fill=(157, 184, 154, alpha), width=width)
            else:
                d.arc(bbox, start=-40, end=40, fill=(157, 184, 154, alpha), width=width)

    # corpo do sino (silhueta com degradê vertical via faixas)
    bell_w = S * 0.40
    bell_top = cy - S * 0.24
    bell_bottom = cy + S * 0.20
    # máscara do sino
    mask = Image.new("L", (S, S), 0)
    md = ImageDraw.Draw(mask)
    # cúpula
    md.pieslice(
        [cx - bell_w / 2, bell_top, cx + bell_w / 2, bell_top + bell_w],
        start=180, end=360, fill=255,
    )
    # corpo afunilando para a boca
    md.polygon(
        [
            (cx - bell_w / 2, bell_top + bell_w / 2),
            (cx + bell_w / 2, bell_top + bell_w / 2),
            (cx + bell_w * 0.62, bell_bottom),
            (cx - bell_w * 0.62, bell_bottom),
        ],
        fill=255,
    )
    # boca do sino (faixa)
    md.rounded_rectangle(
        [cx - bell_w * 0.66, bell_bottom - S * 0.015,
         cx + bell_w * 0.66, bell_bottom + S * 0.045],
        radius=S * 0.03, fill=255,
    )
    # botão no topo
    md.ellipse(
        [cx - S * 0.035, bell_top - S * 0.055, cx + S * 0.035, bell_top + S * 0.015],
        fill=255,
    )
    # degradê âmbar aplicado pela máscara
    grad = Image.new("RGB", (S, S))
    gp = grad.load()
    amber_top = (157, 184, 154)
    amber_bottom = (126, 156, 123)
    for y in range(S):
        t = max(0.0, min(1.0, (y - bell_top) / (bell_bottom - bell_top + S * 0.06)))
        color = lerp(amber_top, amber_bottom, t)
        for x in range(S):
            gp[x, y] = color
    img.paste(grad, (0, 0), mask)

    # brilho especular suave no lado esquerdo da cúpula (com blur)
    highlight = Image.new("RGBA", (S, S), (0, 0, 0, 0))
    hd = ImageDraw.Draw(highlight)
    hd.ellipse(
        [cx - bell_w * 0.34, bell_top + S * 0.05, cx - bell_w * 0.10, bell_top + S * 0.20],
        fill=(232, 234, 237, 36),
    )
    highlight = highlight.filter(ImageFilter.GaussianBlur(18))
    # recorta o brilho pela máscara do sino e compõe
    clipped = Image.composite(highlight, Image.new("RGBA", (S, S), (0, 0, 0, 0)), mask)
    img = Image.alpha_composite(img.convert("RGBA"), clipped).convert("RGB")
    d = ImageDraw.Draw(img, "RGBA")
    # badalo
    clapper_r = S * 0.052
    clapper_y = bell_bottom + S * 0.105
    d.ellipse(
        [cx - clapper_r, clapper_y - clapper_r, cx + clapper_r, clapper_y + clapper_r],
        fill=(126, 156, 123, 255),
    )

    return img


def main():
    icon = draw_icon()
    for folder, size in SIZES.items():
        out_dir = os.path.join(ROOT, folder)
        os.makedirs(out_dir, exist_ok=True)
        resized = icon.resize((size, size), Image.LANCZOS)
        path = os.path.join(out_dir, "ic_launcher.png")
        resized.save(path)
        print(path, size)
    # prévia grande para inspeção
    preview = os.path.expanduser("~/workspace/android/alarme/previews/icon.png")
    os.makedirs(os.path.dirname(preview), exist_ok=True)
    icon.resize((512, 512), Image.LANCZOS).save(preview)
    print(preview)


if __name__ == "__main__":
    main()
