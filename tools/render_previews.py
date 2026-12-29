#!/usr/bin/env python3
"""Prévias do Alarme renderizadas das constantes reais do Theme.kt e das
telas (360x800dp em 2x). Serve para conferir layout/cor/tipografia antes
de entregar — o app em si desenha com as mesmas medidas."""
import os
from PIL import Image, ImageDraw, ImageFont, ImageFilter

OUT = os.path.expanduser("~/workspace/android/alarme/previews")
os.makedirs(OUT, exist_ok=True)
S = 2  # escala dp -> px
W, H = 360 * S, 800 * S

FONTS = "/usr/share/fonts/truetype/noto"
def font(weight, sp):
    name = {
        "light": "NotoSans-Light.ttf",
        "regular": "NotoSans-Regular.ttf",
        "medium": "NotoSans-Medium.ttf",
        "bold": "NotoSans-Bold.ttf",
    }[weight]
    return ImageFont.truetype(os.path.join(FONTS, name), int(sp * S))

def C(hexstr):
    h = hexstr.lstrip("#")
    return tuple(int(h[i:i+2], 16) for i in (0, 2, 4))

DARK = dict(
    skyTop=C("#14171C"), skyMid=C("#14171C"), skyGlow=C("#191E24"),
    bg=C("#14171C"), card=C("#1E232B"), cardAlt=C("#262D37"),
    border=C("#2E3642"), text=C("#E8EAED"), muted=C("#A7B0BC"),
    faint=C("#7C8794"), accent=C("#9DB89A"), accentDeep=C("#7E9C7B"),
    onAccent=C("#14201A"), green=C("#9DB89A"), danger=C("#C47A72"),
    tabBar=C("#191E24"), chip=C("#242C26"), dark=True,
)
LIGHT = dict(
    skyTop=C("#F4F5F3"), skyMid=C("#F4F5F3"), skyGlow=C("#ECEEEA"),
    bg=C("#F4F5F3"), card=C("#FFFFFF"), cardAlt=C("#ECEEEA"),
    border=C("#DDE1DC"), text=C("#20262B"), muted=C("#5C666E"),
    faint=C("#8A949B"), accent=C("#7E9C7B"), accentDeep=C("#3E5C44"),
    onAccent=C("#FFFFFF"), green=C("#4F7355"), danger=C("#B3554D"),
    tabBar=C("#FFFFFF"), chip=C("#E3EAE2"), dark=False,
)

def dp(v):
    return v * S

def lerp(c1, c2, t):
    return tuple(int(a + (b - a) * t) for a, b in zip(c1, c2))

def sky(img, pal, height_dp, hour=8):
    d = ImageDraw.Draw(img, "RGBA")
    h = dp(height_dp)
    for y in range(int(h)):
        t = y / h
        if t < 0.55:
            color = lerp(pal["skyTop"], pal["skyMid"], t / 0.55)
        else:
            color = lerp(pal["skyMid"], pal["skyGlow"], (t - 0.55) / 0.45)
        d.line([(0, y), (W, y)], fill=color)
    # sol
    cx = W * 0.86
    cy = min(h * 0.30, W * 0.40)
    r = W * 0.125
    glow = Image.new("RGBA", (W, int(h)), (0, 0, 0, 0))
    gd = ImageDraw.Draw(glow)
    gd.ellipse([cx - r * 2.6, cy - r * 2.6, cx + r * 2.6, cy + r * 2.6],
               fill=(255, 201, 138, 90))
    glow = glow.filter(ImageFilter.GaussianBlur(40))
    img.paste(Image.alpha_composite(img.convert("RGBA").crop((0, 0, W, int(h))), glow).convert("RGB"), (0, 0))
    d = ImageDraw.Draw(img, "RGBA")
    d.ellipse([cx - r, cy - r, cx + r, cy + r], fill=C("#FFD9A3"))
    d.ellipse([cx - r * 0.82, cy - r * 0.82, cx + r * 0.82, cy + r * 0.82],
              fill=C("#FFC98A"))
    cloud_y = cy + r * 1.30
    cloud = (255, 246, 236, 41) if pal["dark"] else (255, 255, 255, 89)
    d.ellipse([cx - r * 1.7, cloud_y, cx + r * 1.7, cloud_y + r * 0.62], fill=cloud)
    d.ellipse([cx - r * 1.0, cloud_y - r * 0.38, cx + r * 0.8, cloud_y + r * 0.45], fill=cloud)
    return ImageDraw.Draw(img, "RGBA")

def card(d, pal, x, y, w, h, radius=24):
    d.rounded_rectangle([x, y, x + w, y + h], radius=dp(radius),
                        fill=pal["card"], outline=pal["border"], width=S)

def text(d, xy, s, weight, sp, color, anchor="la"):
    d.text(xy, s, font=font(weight, sp), fill=color, anchor=anchor)

def wrapped_text(d, xy, s, weight, sp, color, max_width_dp, line_h_dp=20):
    """Quebra por palavras como um TextView MATCH_PARENT do app:
    nenhuma linha passa de max_width_dp. Devolve o nº de linhas."""
    f = font(weight, sp)
    max_w = dp(max_width_dp)
    lines, cur = [], ""
    for word in s.split():
        trial = (cur + " " + word).strip()
        if cur and f.getlength(trial) > max_w:
            lines.append(cur)
            cur = word
        else:
            cur = trial
    if cur:
        lines.append(cur)
    for i, line in enumerate(lines):
        assert f.getlength(line) <= max_w, line
        d.text((xy[0], xy[1] + dp(line_h_dp) * i), line, font=f, fill=color)
    return len(lines)

def switch(d, pal, x, y, on=True):
    w, h = dp(52), dp(32)
    track = pal["green"] if on else (C("#463A75") if pal["dark"] else C("#E8DCC8"))
    d.rounded_rectangle([x, y, x + w, y + h], radius=h / 2, fill=track)
    knob_r = h / 2 - dp(3)
    cx = x + w - h / 2 if on else x + h / 2
    d.ellipse([cx - knob_r, y + h / 2 - knob_r, cx + knob_r, y + h / 2 + knob_r],
              fill=(255, 255, 255))

def bell_icon(d, cx, cy, size, color, width=None):
    # sino simples em traço (espaço 24)
    s = size / 24
    width = width or max(2, int(2.4 * s))
    # cúpula
    d.arc([cx - 6 * s, cy - 6.5 * s, cx + 6 * s, cy + 5.5 * s],
          start=180, end=360, fill=color, width=width)
    d.line([(cx - 6 * s, cy - 0.5 * s), (cx - 7.5 * s, cy + 6.5 * s)], fill=color, width=width)
    d.line([(cx + 6 * s, cy - 0.5 * s), (cx + 7.5 * s, cy + 6.5 * s)], fill=color, width=width)
    d.line([(cx - 7.5 * s, cy + 6.5 * s), (cx + 7.5 * s, cy + 6.5 * s)], fill=color, width=width)
    d.line([(cx, cy - 9 * s), (cx, cy - 6.5 * s)], fill=color, width=width)
    d.arc([cx - 2.2 * s, cy + 7.8 * s, cx + 2.2 * s, cy + 11 * s],
          start=0, end=180, fill=color, width=width)

def moon_icon(d, cx, cy, size, color):
    s = size / 24
    width = max(2, int(2.4 * s))
    d.arc([cx - 8 * s, cy - 8 * s, cx + 8 * s, cy + 8 * s],
          start=55, end=305, fill=color, width=width)
    d.arc([cx - 1 * s, cy - 7.5 * s, cx + 12 * s, cy + 5.5 * s],
          start=105, end=255, fill=color, width=width)

def tab_bar(d, pal, selected):
    bar_h = dp(68)
    y = H - bar_h
    d.rectangle([0, y, W, H], fill=pal["tabBar"])
    d.line([(0, y), (W, y)], fill=pal["border"], width=S)
    labels = ["Hoje", "Calendário", "Estatísticas", "Configurações"]
    for i, label_text in enumerate(labels):
        cx = W * (i + 0.5) / 4
        color = pal["accent"] if i == selected else pal["faint"]
        iy = y + dp(20)
        if i == 0:
            bell_icon(d, cx, iy, dp(25), color)
        elif i == 1:
            d.rounded_rectangle([cx - dp(10), iy - dp(9), cx + dp(10), iy + dp(11)],
                                radius=dp(3), outline=color, width=2 * S)
            d.line([(cx - dp(10), iy - dp(3)), (cx + dp(10), iy - dp(3))],
                   fill=color, width=2 * S)
        elif i == 2:
            for j, bh in enumerate([8, 14, 10]):
                bx = cx + (j - 1) * dp(8)
                d.rounded_rectangle([bx - dp(2.5), iy + dp(10) - dp(bh),
                                     bx + dp(2.5), iy + dp(10)],
                                    radius=dp(1.5), fill=color)
        else:
            d.ellipse([cx - dp(4), iy - dp(4), cx + dp(4), iy + dp(4)],
                      outline=color, width=2 * S)
            import math
            for k in range(8):
                a = math.radians(k * 45)
                d.line([(cx + dp(7) * math.cos(a), iy + dp(7) * math.sin(a)),
                        (cx + dp(10) * math.cos(a), iy + dp(10) * math.sin(a))],
                       fill=color, width=2 * S)
        text(d, (cx, y + dp(38)), label_text, "medium" if i == selected else "regular",
             11.5, color, anchor="ma")

def fab(d, pal):
    cx, cy, r = W - dp(50), H - dp(68) - dp(52), dp(30)
    d.ellipse([cx - r + 2, cy - r + 4, cx + r + 2, cy + r + 4], fill=(0, 0, 0, 70))
    d.ellipse([cx - r, cy - r, cx + r, cy + r], fill=pal["accent"])
    d.line([(cx - dp(11), cy), (cx + dp(11), cy)], fill=pal["onAccent"], width=int(dp(3)))
    d.line([(cx, cy - dp(11)), (cx, cy + dp(11))], fill=pal["onAccent"], width=int(dp(3)))

def home(pal, name):
    img = Image.new("RGB", (W, H), pal["bg"])
    d = sky(img, pal, 216)
    text(d, (dp(22), dp(104)), "quinta-feira, 17 de dezembro", "medium", 15, pal["muted"])
    text(d, (dp(20), dp(124)), "08:45", "light", 68, pal["text"])
    text(d, (dp(22), dp(200)), "Bom dia, dorminhoco", "regular", 16, pal["muted"])

    y = dp(232)
    # próximo alarme
    card(d, pal, dp(16), y, W - dp(32), dp(138))
    bell_icon(d, dp(44), y + dp(30), dp(20), pal["green"])
    text(d, (dp(62), y + dp(20)), "PRÓXIMO ALARME", "bold", 13, pal["green"])
    switch(d, pal, W - dp(16) - dp(18) - dp(52), y + dp(16), on=True)
    text(d, (dp(34), y + dp(48)), "05:00", "light", 52, pal["text"])
    text(d, (dp(34), y + dp(112)), "Plantão · sáb, 19 de dez · em 1 d 20 h",
         "regular", 15, pal["muted"])

    y += dp(152)
    # timer para dormir
    card(d, pal, dp(16), y, W - dp(32), dp(72))
    moon_icon(d, dp(46), y + dp(36), dp(24), pal["accent"])
    text(d, (dp(70), y + dp(16)), "Timer para dormir", "medium", 16, pal["text"])
    text(d, (dp(70), y + dp(40)), "Dormir com som relaxante", "regular", 13, pal["muted"])
    text(d, (W - dp(40), y + dp(26)), "›", "regular", 22, pal["faint"], anchor="ma")

    y += dp(92)
    text(d, (dp(22), y), "HOJE", "bold", 15, pal["muted"])
    y += dp(30)
    card(d, pal, dp(16), y, W - dp(32), dp(54))
    text(d, (W / 2, y + dp(15)), "Sem alarmes hoje", "regular", 15, pal["muted"], anchor="ma")

    y += dp(74)
    text(d, (dp(22), y), "PRÓXIMOS", "bold", 15, pal["muted"])
    y += dp(30)
    rows = [("05:00", "Plantão · ter, 22 de dez · em 4 d 20 h"),
            ("05:00", "Plantão · qua, 23 de dez · em 5 d 20 h")]
    card(d, pal, dp(16), y, W - dp(32), dp(76) * len(rows))
    for i, (time_text, desc) in enumerate(rows):
        ry = y + i * dp(76)
        text(d, (dp(34), ry + dp(12)), time_text, "light", 30, pal["text"])
        text(d, (dp(34), ry + dp(50)), desc, "regular", 13.5, pal["muted"])
        switch(d, pal, W - dp(16) - dp(18) - dp(52), ry + dp(22), on=True)
        if i == 0:
            d.line([(dp(40), ry + dp(76)), (W - dp(40), ry + dp(76))],
                   fill=pal["border"], width=S)

    tab_bar(d, pal, 0)
    fab(d, pal)
    img.save(os.path.join(OUT, name))
    print(name)

def calendar_screen(pal, name):
    img = Image.new("RGB", (W, H), pal["bg"])
    d = ImageDraw.Draw(img, "RGBA")
    text(d, (dp(16), dp(18)), "Dezembro de 2026", "bold", 22, pal["text"])
    # chip Hoje + setas
    d.rounded_rectangle([W - dp(138), dp(20), W - dp(88), dp(48)],
                        radius=dp(16), fill=pal["chip"])
    text(d, (W - dp(113), dp(25)), "Hoje", "bold", 14, pal["accent"], anchor="ma")
    text(d, (W - dp(67), dp(20)), "‹", "regular", 26, pal["muted"], anchor="ma")
    text(d, (W - dp(33), dp(20)), "›", "regular", 26, pal["muted"], anchor="ma")

    y = dp(68)
    card(d, pal, dp(16), y, W - dp(32), dp(76))
    # relógio
    cx, cy = dp(47), y + dp(38)
    d.ellipse([cx - dp(13), cy - dp(13), cx + dp(13), cy + dp(13)],
              outline=pal["accent"], width=int(dp(2.2)))
    d.line([(cx, cy - dp(7)), (cx, cy)], fill=pal["accent"], width=int(dp(2.2)))
    d.line([(cx, cy), (cx + dp(5), cy + dp(3))], fill=pal["accent"], width=int(dp(2.2)))
    text(d, (dp(72), y + dp(14)), "Horário do plantão", "medium", 13, pal["muted"])
    text(d, (dp(72), y + dp(32)), "05:00", "bold", 26, pal["text"])
    d.rounded_rectangle([W - dp(116), y + dp(22), W - dp(34), y + dp(54)],
                        radius=dp(16), fill=pal["chip"])
    text(d, (W - dp(75), y + dp(29)), "Plantão", "medium", 14, pal["accent"], anchor="ma")

    y += dp(92)
    # app: TextView MATCH_PARENT, root padding 16dp + label padding 6dp
    # por lado -> 316dp úteis em 360dp, quebra automática (Screens.kt)
    n_lines = wrapped_text(
        d, (dp(22), y),
        "Toque num dia para marcar ou desmarcar o alarme das 05:00. "
        "Segure um dia para ver os alarmes dele.",
        "regular", 13.5, pal["muted"], max_width_dp=316)

    y += dp(20 * n_lines + 16)
    grid_h = dp(34) + 6 * dp(62)
    card(d, pal, dp(16), y, W - dp(32), grid_h)
    inner_x, inner_w = dp(26), W - dp(52)
    cell_w = inner_w / 7
    for i, letter in enumerate("DSTQQSS"):
        text(d, (inner_x + cell_w * (i + 0.5), y + dp(12)), letter,
             "bold", 13, pal["faint"], anchor="ma")
    # dezembro 2026: dia 1 terça; grade começa dom 29/11; hoje 17; alarmes 19/22/23
    days = []
    for dnum in range(29, 31):
        days.append((11, dnum))
    for dnum in range(1, 32):
        days.append((12, dnum))
    for dnum in range(1, 10):
        days.append((1, dnum))
    alarm_days = {19, 22, 23}
    for idx, (month, dnum) in enumerate(days[:42]):
        row, col = divmod(idx, 7)
        cx = inner_x + cell_w * (col + 0.5)
        cy = y + dp(34) + row * dp(62)
        in_month = month == 12
        is_today = in_month and dnum == 17
        is_past = (month == 11) or (in_month and dnum < 17)
        if is_today:
            d.rounded_rectangle(
                [cx - cell_w / 2 + dp(2), cy + dp(2), cx + cell_w / 2 - dp(2), cy + dp(58)],
                radius=dp(16), fill=pal["chip"])
        color = pal["accent"] if is_today else (
            pal["faint"] if (not in_month or is_past) else pal["text"])
        text(d, (cx, cy + dp(8)), str(dnum),
             "bold" if is_today else "regular", 17, color, anchor="ma")
        if in_month and dnum in alarm_days:
            dot_x = cx - dp(16)
            d.ellipse([dot_x - dp(3.5), cy + dp(38), dot_x + dp(3.5), cy + dp(45)],
                      fill=pal["accent"])
            text(d, (cx + dp(4), cy + dp(34)), "05:00", "medium", 10.5,
                 pal["accent"], anchor="ma")

    y += grid_h + dp(14)
    d.ellipse([dp(22), y + dp(3), dp(30), y + dp(11)], fill=pal["accent"])
    text(d, (dp(36), y), "com alarme", "regular", 13, pal["muted"])
    d.ellipse([dp(124), y + dp(3), dp(132), y + dp(11)], outline=pal["faint"], width=S)
    text(d, (dp(138), y), "desligado ou passado", "regular", 13, pal["muted"])

    tab_bar(d, pal, 1)
    fab(d, pal)
    img.save(os.path.join(OUT, name))
    print(name)

def ringing(pal, name):
    img = Image.new("RGB", (W, H), pal["bg"])
    d = sky(img, pal, 800)
    bell_icon(d, W / 2, dp(150), dp(72), pal["accent"], width=int(dp(3)))
    text(d, (W / 2, dp(215)), "Plantão", "medium", 20, pal["muted"], anchor="ma")
    text(d, (W / 2, dp(245)), "05:00", "light", 84, pal["text"], anchor="ma")
    text(d, (W / 2, dp(345)), "sábado, 19 de dezembro", "regular", 16,
         pal["muted"], anchor="ma")
    # botões
    by = H - dp(150)
    d.rounded_rectangle([dp(36), by, dp(176), by + dp(62)], radius=dp(28),
                        fill=pal["card"], outline=pal["border"], width=S)
    text(d, (dp(106), by + dp(19)), "Soneca 9 min", "medium", 17, pal["text"], anchor="ma")
    d.rounded_rectangle([dp(190), by, W - dp(36), by + dp(62)], radius=dp(28),
                        fill=pal["accent"])
    text(d, ((dp(190) + W - dp(36)) / 2, by + dp(18)), "Desligar", "bold", 19,
         pal["onAccent"], anchor="ma")
    img.save(os.path.join(OUT, name))
    print(name)

def settings(pal, name):
    img = Image.new("RGB", (W, H), pal["bg"])
    d = ImageDraw.Draw(img, "RGBA")
    text(d, (dp(16), dp(18)), "Configurações", "bold", 24, pal["text"])
    text(d, (dp(16), dp(52)), "cuide do seu espaço", "regular", 14, pal["muted"])

    y = dp(92)
    text(d, (dp(22), y), "APARÊNCIA", "bold", 15, pal["muted"])
    y += dp(30)
    card(d, pal, dp(16), y, W - dp(32), dp(126))
    # segmentado
    seg_x, seg_y, seg_w = dp(30), y + dp(14), W - dp(60)
    d.rounded_rectangle([seg_x, seg_y, seg_x + seg_w, seg_y + dp(44)],
                        radius=dp(18), fill=pal["cardAlt"], outline=pal["border"], width=S)
    options = ["Automático", "Claro", "Escuro"]
    for i, opt in enumerate(options):
        ox = seg_x + dp(4) + (seg_w - dp(8)) * i / 3
        ow = (seg_w - dp(8)) / 3
        if i == 0:
            d.rounded_rectangle([ox, seg_y + dp(4), ox + ow, seg_y + dp(40)],
                                radius=dp(14), fill=pal["accent"])
        text(d, (ox + ow / 2, seg_y + dp(12)), opt, "medium", 15,
             pal["onAccent"] if i == 0 else pal["muted"], anchor="ma")
    text(d, (dp(66), y + dp(82)), "Formato 24 horas", "medium", 16, pal["text"])
    switch(d, pal, W - dp(16) - dp(18) - dp(52), y + dp(74), on=True)

    y += dp(150)
    text(d, (dp(22), y), "PADRÕES DOS NOVOS ALARMES", "bold", 15, pal["muted"])
    y += dp(30)
    rows = [("Horário padrão", "05:00"), ("Som padrão", "Padrão"),
            ("Volume gradual", None), ("Vibrar", None)]
    card(d, pal, dp(16), y, W - dp(32), dp(64) * len(rows))
    for i, (title, value) in enumerate(rows):
        ry = y + i * dp(64)
        text(d, (dp(66), ry + dp(20)), title, "medium", 16, pal["text"])
        if value:
            text(d, (W - dp(64), ry + dp(21)), value, "regular", 15, pal["muted"],
                 anchor="ra")
            text(d, (W - dp(44), ry + dp(18)), "›", "regular", 22, pal["faint"], anchor="ma")
        else:
            switch(d, pal, W - dp(16) - dp(18) - dp(52), ry + dp(16), on=True)
        if i < len(rows) - 1:
            d.line([(dp(40), ry + dp(64)), (W - dp(40), ry + dp(64))],
                   fill=pal["border"], width=S)

    y += dp(64) * len(rows) + dp(24)
    text(d, (dp(22), y), "CONFIANÇA", "bold", 15, pal["muted"])
    y += dp(30)
    card(d, pal, dp(16), y, W - dp(32), dp(118))
    wrapped_text(d, (dp(34), y + dp(16)),
                 "Teste com a tela travada para conferir que ele acorda você.",
                 "regular", 14.5, pal["muted"], max_width_dp=292)
    d.rounded_rectangle([dp(34), y + dp(62), W - dp(34), y + dp(104)],
                        radius=dp(24), fill=pal["accent"])
    text(d, (W / 2, y + dp(72)), "Testar alarme em 10 segundos", "bold", 16,
         pal["onAccent"], anchor="ma")

    tab_bar(d, pal, 3)
    img.save(os.path.join(OUT, name))
    print(name)

if __name__ == "__main__":
    home(DARK, "preview-home-dark.png")
    home(LIGHT, "preview-home-light.png")
    calendar_screen(DARK, "preview-calendar-dark.png")
    calendar_screen(LIGHT, "preview-calendar-light.png")
    ringing(DARK, "preview-ringing-dark.png")
    settings(DARK, "preview-settings-dark.png")
