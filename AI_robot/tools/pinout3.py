from PIL import Image, ImageDraw, ImageFont, ImageFilter
src = Image.open('/mnt/user-data/uploads/0c73f8d0-image.jpg').convert('RGB')
OX, OY, CW, CH = 280, 480, 1010, 1350
W, H = 2800, 1800
BG = (13, 16, 22); CARD = (22, 27, 36); TXT = (238, 241, 246); SUB = (150, 160, 176); HD = (120, 200, 235)
ACC = (0, 200, 255); AMB = (255, 196, 80)
F = '/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf'; FB = '/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf'
fH = ImageFont.truetype(FB, 52); fH2 = ImageFont.truetype(F, 28); fS = ImageFont.truetype(FB, 26)
fT = ImageFont.truetype(FB, 28); fD = ImageFont.truetype(F, 24); fN = ImageFont.truetype(FB, 23); fB = ImageFont.truetype(FB, 19); fF = ImageFont.truetype(F, 23)
out = Image.new('RGB', (W, H), BG); d = ImageDraw.Draw(out)
# płyta
bh = 1520; sc = bh / CH; bw = int(CW * sc); bx, by = 50, 150
sh = Image.new('RGBA', (bw + 80, bh + 80), (0, 0, 0, 0)); ImageDraw.Draw(sh).rounded_rectangle([40, 40, bw + 40, bh + 40], 26, fill=(0, 0, 0, 180))
shb = sh.filter(ImageFilter.GaussianBlur(20)); out.paste(shb, (bx - 40, by - 30), shb)
board = src.crop((OX, OY, OX + CW, OY + CH)).resize((bw, bh))
m = Image.new('L', (bw, bh), 0); ImageDraw.Draw(m).rounded_rectangle([0, 0, bw, bh], 24, fill=255)
out.paste(board, (bx, by), m)
def P(x, y): return (bx + (x - OX) * sc, by + (y - OY) * sc)
pos = {1: (445, 560), 2: (602, 610), 3: (812, 622), 4: (938, 602), 5: (1061, 602), 6: (1032, 1128), 7: (1189, 857), 8: (1189, 967),
       9: (1189, 1076), 24: (1188, 1205), 10: (1078, 1646), 11: (928, 1646), 12: (774, 1646), 13: (618, 1646), 14: (402, 1450),
       15: (446, 1744), 16: (626, 1744), 17: (733, 1744), 18: (846, 1744), 19: (917, 1744), 20: (986, 1744), 21: (1057, 1744),
       22: (1127, 1744), 23: (1198, 1744)}
free = {3, 7, 8, 9, 14}; check = {15, 16, 17}
for n, (x, y) in pos.items():
    cx, cy = P(x, y); r = 21
    if n in free: d.ellipse([cx - r, cy - r, cx + r, cy + r], fill=ACC, outline=(255, 255, 255), width=2); tc = (5, 20, 30)
    elif n in check: d.ellipse([cx - r, cy - r, cx + r, cy + r], fill=BG, outline=AMB, width=4); tc = AMB
    else: d.ellipse([cx - r, cy - r, cx + r, cy + r], fill=(245, 247, 250), outline=(20, 24, 30), width=2); tc = (15, 18, 24)
    lab = str(n); d.text((cx - fN.getlength(lab) / 2, cy - 14), lab, font=fN, fill=tc)
# tabela
groups_L = [("WYJŚCIA 12 V", [(5, "HEATER1 · pin 2", "światło – strefa 1 (taśma 12 V)"), (4, "HEATER2 · pin 3", "światło – strefa 2 (taśma 12 V)"),
                              (3, "HOT_BED · pin 4", "najmocniejsze: elektromagnes, mocna taśma"), (16, "PWM_FAN · pin 7", "wentylator 40 mm sterowników"),
                              (15, "FAN1 · FAN2 · FAN3", "zapewne stałe 12 V")]),
            ("WEJŚCIA (czujniki)", [(7, "T_HE1 · A8", "stuknięcie KY-031, przycisk, dotyk"), (8, "T_HE2 · A9 · analogowe", "fotorezystor KY-018, potencjometr"),
                                    (9, "T_BED · A10", "magnes KY-025, 2. krańcówka obrotu")]),
            ("INNE", [(1, "Zasilanie 12 V", "wejście z zasilacza"), (2, "USB", "telefon (przez hub)"), (6, "LCD + SD", "LCD2004 z enkoderem"),
                      (24, "RESET", "restart płyty"), (17, "Złącze 4-pin bez opisu", "nieznane – zrób zdjęcie z bliska")])]
groups_R = [("SILNIKI KROKOWE", [(10, "X", "korba 1"), (11, "Y", "korba 2"), (12, "Z", "korba 3"), (13, "EXT (E0)", "obrót kopuły"),
                                 (14, "A (E1) – puste gniazdo", "5. silnik albo piny 47 / 48 / 49")]),
            ("KRAŃCÓWKI I SERWA  (V+ · SIG · GND)", [(23, "X_MIN · pin 22", "krańcówka korby 1"), (21, "Y_MIN · pin 26", "krańcówka korby 2"),
                                     (19, "Z_MIN · pin 30", "krańcówka korby 3"), (22, "X_MAX · pin 24", "krańcówka obrotu"),
                                     (20, "Y_MAX · pin 28", "serwo prawej płetwy"), (18, "Z_MAX · pin 32", "serwo lewej płetwy")])]
RH, GH = 84, 64
def col(groups, x0, wcol):
    y = by
    for title, rows in groups:
        d.text((x0, y + 18), title, font=fS, fill=HD); y += GH
        d.rounded_rectangle([x0, y, x0 + wcol, y + len(rows) * RH], 16, fill=CARD)
        for k, (n, t, ds) in enumerate(rows):
            ry = y + k * RH
            if k: d.line([(x0 + 20, ry), (x0 + wcol - 20, ry)], fill=(38, 45, 58), width=1)
            cx, cy, r = x0 + 40, ry + RH / 2, 21
            if n in free: d.ellipse([cx - r, cy - r, cx + r, cy + r], fill=ACC); tc = (5, 20, 30)
            elif n in check: d.ellipse([cx - r, cy - r, cx + r, cy + r], outline=AMB, width=3); tc = AMB
            else: d.ellipse([cx - r, cy - r, cx + r, cy + r], fill=(235, 238, 243)); tc = (15, 18, 24)
            d.text((cx - fN.getlength(str(n)) / 2, cy - 14), str(n), font=fN, fill=tc)
            d.text((x0 + 80, ry + 12), t, font=fT, fill=TXT); d.text((x0 + 80, ry + 48), ds, font=fD, fill=SUB)
            tag = "WOLNE" if n in free else ("SPRAWDZIĆ" if n in check else None)
            if tag:
                tw = fB.getlength(tag) + 24; px = x0 + wcol - tw - 18
                if tag == "WOLNE": d.rounded_rectangle([px, ry + 14, px + tw, ry + 42], 14, fill=ACC); d.text((px + 12, ry + 17), tag, font=fB, fill=(5, 20, 30))
                else: d.rounded_rectangle([px, ry + 14, px + tw, ry + 42], 14, outline=AMB, width=2); d.text((px + 12, ry + 17), tag, font=fB, fill=AMB)
        y += len(rows) * RH + 8
tx0 = bx + bw + 70; wcol = (W - tx0 - 50 - 40) // 2
col(groups_L, tx0, wcol); col(groups_R, tx0 + wcol + 40, wcol)
# nagłówek
d.text((50, 40), "GT2560 Rev A", font=fH, fill=TXT)
d.text((50 + fH.getlength("GT2560 Rev A") + 24, 60), "złącza Robota X · firmware 0.16", font=fH2, fill=SUB)
# legenda pod tabelą (prawa kolumna)
lx, ly = tx0 + wcol + 40, by + 2 * GH + 11 * RH + 16 + 40
items = [(ACC, True, "wolne – można podłączyć coś nowego"), (AMB, False, "do sprawdzenia miernikiem"), ((235, 238, 243), True, "używane przez robota")]
for c, fill, t in items:
    if fill: d.ellipse([lx, ly, lx + 30, ly + 30], fill=c)
    else: d.ellipse([lx, ly, lx + 30, ly + 30], outline=c, width=3)
    d.text((lx + 44, ly + 2), t, font=fF, fill=SUB); ly += 44
ly += 14
for t in ("Wyjścia 12 V: plus odbiornika na „+”, minus na „−”", "(płyta przełącza minus).", "Wejścia T_*: tylko wolne sygnały", "(rezystor 4,7 kΩ w płycie).", "Serwa: tylko SIG + GND, zasilanie", "z osobnej przetwornicy 5–6 V."):
    d.text((lx, ly), t, font=fF, fill=SUB); ly += 32
out.save('/home/claude/board/GT2560_zlacza_Robot_X.png'); print(out.size)
