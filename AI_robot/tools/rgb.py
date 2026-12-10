from PIL import Image, ImageDraw, ImageFont, ImageFilter
src = Image.open('/mnt/user-data/uploads/0c73f8d0-image.jpg').convert('RGB')
X0, Y0, X1, Y1 = 700, 505, 1180, 735; S = 3.2
W, H = 2600, 1500
BG = (13, 16, 22); CARD = (22, 27, 36); TXT = (238, 241, 246); SUB = (150, 160, 176); HD = (120, 200, 235); ACC = (0, 200, 255)
F = '/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf'; FB = '/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf'
fH = ImageFont.truetype(FB, 50); fH2 = ImageFont.truetype(F, 28); fT = ImageFont.truetype(FB, 30); fD = ImageFont.truetype(F, 26)
fL = ImageFont.truetype(FB, 34); fP = ImageFont.truetype(FB, 40); fS = ImageFont.truetype(FB, 26)
out = Image.new('RGB', (W, H), BG); d = ImageDraw.Draw(out)
cw, ch = int((X1 - X0) * S), int((Y1 - Y0) * S)
px, py = 60, 170
crop = src.crop((X0, Y0, X1, Y1)).resize((cw, ch))
m = Image.new('L', (cw, ch), 0); ImageDraw.Draw(m).rounded_rectangle([0, 0, cw, ch], 26, fill=255)
out.paste(crop, (px, py), m)
def P(x, y): return (px + (x - X0) * S, py + (y - Y0) * S)
# śruby (oryginał): HOT_BED, HEATER2, HEATER1 – lewa „+”, prawa „−”
screws = {'BED+': 785, 'BED-': 843, 'H2+': 908, 'H2-': 968, 'H1+': 1029, 'H1-': 1090}
ys = 606
# podpisy złączy nad zdjęciem
for name, a, b in (("HOT_BED", 785, 843), ("HEATER2", 908, 968), ("HEATER1", 1029, 1090)):
    xa = (P(a, 0)[0] + P(b, 0)[0]) / 2
    d.text((xa - fL.getlength(name) / 2, py - 52), name, font=fL, fill=TXT)
for k, x in screws.items():
    cx, cy = P(x, ys)
    plus = k.endswith('+')
    r = 34
    d.ellipse([cx - r, cy - r - 120, cx + r, cy + r - 120], fill=(235, 238, 243) if plus else (40, 46, 58), outline=(20, 24, 30), width=2)
    t = "+" if plus else "−"
    d.text((cx - fP.getlength(t) / 2, cy - 120 - 26), t, font=fP, fill=(15, 18, 24) if plus else TXT)
# taśma (na dole)
sx0, sy = 260, 1240
d.rounded_rectangle([sx0 - 40, sy - 10, sx0 + 1100, sy + 120], 18, fill=(28, 34, 44), outline=(60, 70, 86), width=2)
d.text((sx0 - 30, sy + 130), "taśma RGB 12 V – koniec z przewodami", font=fD, fill=SUB)
pads = [("B", (40, 140, 255), 'BED-'), ("G", (40, 200, 90), 'H2-'), ("+12V", (245, 245, 245), 'H1+'), ("R", (235, 50, 50), 'H1-')]
for i, (lab, col, tgt) in enumerate(pads):
    x = sx0 + 60 + i * 260
    tx, ty = P(screws[tgt], ys)
    # przewód: w górę, łuk do śruby
    pts = []
    import math
    for s in range(0, 41):
        u = s / 40
        bx = (1 - u) ** 3 * x + 3 * (1 - u) ** 2 * u * x + 3 * (1 - u) * u ** 2 * tx + u ** 3 * tx
        by = (1 - u) ** 3 * sy + 3 * (1 - u) ** 2 * u * (sy - 300) + 3 * (1 - u) * u ** 2 * (ty + 300) + u ** 3 * ty
        pts.append((bx, by))
    d.line(pts, fill=(0, 0, 0), width=18, joint='curve'); d.line(pts, fill=col, width=11, joint='curve')
    d.ellipse([tx - 16, ty - 16, tx + 16, ty + 16], fill=col, outline=(0, 0, 0), width=3)
    d.rounded_rectangle([x - 70, sy + 20, x + 70, sy + 90], 14, fill=col)
    d.text((x - fT.getlength(lab) / 2, sy + 36), lab, font=fT, fill=(10, 12, 16) if lab in ("+12V", "G") else (255, 255, 255))
# nagłówek
d.text((60, 40), "Taśma RGB 12 V → GT2560", font=fH, fill=TXT)
d.text((60 + fH.getlength("Taśma RGB 12 V → GT2560") + 24, 60), "widok z góry na złącza zasilania", font=fH2, fill=SUB)
# panel
rx = 1640; ry = 170; rw = W - rx - 60
def card(y, title, rows, h):
    d.text((rx, y), title, font=fS, fill=HD); y += 44
    d.rounded_rectangle([rx, y, rx + rw, y + h], 18, fill=CARD); return y
y = card(ry, "POŁĄCZENIA", None, 4 * 74 + 20)
for i, (lab, col, where) in enumerate([("+12V", (245, 245, 245), "HEATER1  „+”"), ("R", (235, 50, 50), "HEATER1  „−”"), ("G", (40, 200, 90), "HEATER2  „−”"), ("B", (40, 140, 255), "HOT_BED  „−”")]):
    yy = y + 14 + i * 74
    d.rounded_rectangle([rx + 20, yy + 8, rx + 140, yy + 58], 12, fill=col)
    d.text((rx + 80 - fT.getlength(lab) / 2, yy + 14), lab, font=fT, fill=(10, 12, 16) if lab in ("+12V", "G") else (255, 255, 255))
    d.text((rx + 165, yy + 14), "→  " + where, font=fT, fill=TXT)
y += 4 * 74 + 50
y = card(y, "NAJPIERW SPRAWDŹ „+” (zasilanie WYŁĄCZONE)", None, 330)
steps = ["1. Miernik na ciągłość (piszczy).", "2. Lewa śruba HEATER1 ↔ lewa śruba HEATER2:", "    piszczy = to są „+” (wspólne 12 V).", "3. Prawe śruby między sobą NIE piszczą –", "    to wyjścia „−” dla kolorów.", "4. Jeśli wyjdzie odwrotnie – zamień strony."]
for i, t in enumerate(steps): d.text((rx + 24, y + 18 + i * 50), t, font=fD, fill=TXT if t[0].isdigit() else SUB)
y += 330 + 40
d.text((rx, y), "Zielone kostki można wyjąć z płyty – łatwiej przykręcić.", font=fD, fill=SUB); y += 40
d.text((rx, y), "Plus taśmy tylko w jednym miejscu.", font=fD, fill=SUB); y += 40
d.text((rx, y), "Pełne kolory emocji: firmware 0.17.", font=fD, fill=ACC)
out.save('/home/claude/board/Tasma_RGB_podlaczenie.png'); print(out.size)
