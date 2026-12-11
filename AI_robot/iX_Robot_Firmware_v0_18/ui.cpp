// Interfejs na wyświetlaczu LCD2004 (20x4, HD44780) + pokrętło: logo, menu, podgląd głowy – iX AI Software
//
// Układ pamięci glifów (8 znaków użytkownika na raz, wgrywane per ekran):
//   GS_LOGO : 0-2 kreskowanie liter IX (3 fazy wierszy), 3 pełny blok, 4-7 paski 1..4 px
//   GS_HEAD : 0-7 płótno 4x2 komórek (20x16 px): głowa z podstawą i słupek wysokości
//   GS_BARS : 0 kropka pełna, 1 kropka pusta, 2 znacznik obrotu, 3 pełny blok, 4-7 paski 1..4 px
//   GS_MENU : 0-3 znak w kolumnie 0 każdego wiersza (ikona / znacznik), 4-7 pasek przewijania
//   GS_DOTS : 0 kropka pełna, 1 kropka pusta
// Tryb odwróconego kontrastu (Ustawienia -> Kontrast) robi negatyw wszystkich glifów. Tekst z ROM
// wyświetlacza nie ma negatywu sprzętowo, więc zostaje bez zmian.
#include "ui.h"
#include "config.h"
#include "hw.h"
#include "motion.h"
#include "fx.h"
#include "icons.h"
#include "proto.h"
#include "presets.h"
#include "lcd.h"

#define NITEMS(a) ((uint8_t)(sizeof(a) / sizeof((a)[0])))

// ---------------------------------------------------------------- teksty w pamięci flash (ASCII, bez ogonków)
#define PS(name, txt) static const char name[] PROGMEM = txt;
PS(t_ctrl, "Sterow. glowa") PS(t_home, "Bazowanie") PS(t_emo, "Emocje") PS(t_flap, "Klapki")
PS(t_led, "Swiatla i 12V") PS(t_mot, "Silniki") PS(t_sleep, "Sen / Pobudka") PS(t_set, "Ustawienia")
PS(t_test, "Test wejsc") PS(t_info, "Informacje") PS(t_back, "Wstecz")
PS(t_fl, "Lewa") PS(t_fr, "Prawa") PS(t_fb, "Obie") PS(t_wave, "Machanie") PS(t_fclose, "Zamknij")
PS(t_lmode, "Tryb") PS(t_lhue, "Kolor") PS(t_lbr, "Jasnosc") PS(t_lcnt, "Liczba diod") PS(t_rgb, "12V jako RGB")
PS(t_o0, "Grzalka 1") PS(t_o1, "Grzalka 2") PS(t_o2, "Stol") PS(t_o3, "Wentyl.")
PS(t_j0, "Korba 1") PS(t_j1, "Korba 2") PS(t_j2, "Korba 3") PS(t_j3, "Obrot") PS(t_mon, "Zasilanie")
PS(t_inv, "Kontrast") PS(t_spd, "Szybkosc") PS(t_acc, "Przysp.") PS(t_snd, "Dzwiek") PS(t_enc, "Pokr. odwr.")
PS(t_lock, "Blokada app") PS(t_car, "Nosnik") PS(t_fro, "Przod (kat)")
PS(t_d0, "Kier. K1") PS(t_d1, "Kier. K2") PS(t_d2, "Kier. K3") PS(t_d3, "Kier. Ob")
PS(t_z0, "Zero K1") PS(t_z1, "Zero K2") PS(t_z2, "Zero K3") PS(t_z3, "Zero Ob")
PS(t_tl, "Pl.L zamk") PS(t_tr, "Pl.P zamk") PS(t_ol, "Pl.L otw") PS(t_or, "Pl.P otw") PS(t_es, "Krancowki NC") PS(t_smo, "Sen:sil.off")
PS(t_amp, "Wielk.ruchu") PS(t_hspd, "Szybk.bazow") PS(t_tmax, "Maks.wychyl") PS(t_life, "Zycie") PS(t_prep, "Przed emoc.") PS(t_yawon, "Talerz obr.") PS(t_shell, "Obudowa")
PS(t_save, "Zapisz ustaw.") PS(t_fact, "Fabryczne") PS(t_wow, "Pokaz WOW") PS(t_estop, "Stop")

enum Act : uint8_t {
  A_NONE, A_BACK, A_CTRL, A_HOME, A_EMO, A_FLAP, A_LED, A_MOT, A_SLEEP, A_SET, A_TEST, A_INFO,
  A_FL, A_FR, A_FB, A_WAVE, A_FCLOSE,
  A_LMODE, A_LHUE, A_LBR, A_LCNT, A_RGB, A_O0, A_O1, A_O2, A_O3,
  A_J0, A_J1, A_J2, A_J3, A_MON,
  A_INV, A_SPD, A_ACC, A_SND, A_ENC, A_LOCK, A_CAR, A_FRO, A_D0, A_D1, A_D2, A_D3, A_Z0, A_Z1, A_Z2, A_Z3, A_TL, A_OL, A_TR, A_OR, A_ES, A_SMO, A_SAVE, A_FACT,
  A_AMP, A_PREP, A_YAWON, A_SHELL,   // v0.11 – te same ustawienia co w aplikacji
  A_HSPD, A_TMAX, A_LIFE             // v0.12
};
struct Item { PGM_P label; const uint8_t* icon; uint8_t act; };
static const Item M_MAIN[] PROGMEM = {
  {t_ctrl, IC_HEAD, A_CTRL}, {t_home, IC_HOME, A_HOME}, {t_emo, IC_SMILE, A_EMO}, {t_flap, IC_FLAP, A_FLAP},
  {t_led, IC_LED, A_LED}, {t_mot, IC_MOTOR, A_MOT}, {t_sleep, IC_MOON, A_SLEEP}, {t_set, IC_GEAR, A_SET},
  {t_test, IC_PROBE, A_TEST}, {t_info, IC_INFO, A_INFO}};
static const Item M_FLAP[] PROGMEM = {{t_back, IC_BACK, A_BACK}, {t_fl, 0, A_FL}, {t_fr, 0, A_FR}, {t_fb, 0, A_FB}, {t_wave, 0, A_WAVE}, {t_fclose, 0, A_FCLOSE}};
static const Item M_LED[] PROGMEM = {{t_back, IC_BACK, A_BACK}, {t_lmode, 0, A_LMODE}, {t_lhue, 0, A_LHUE}, {t_lbr, 0, A_LBR}, {t_lcnt, 0, A_LCNT},
  {t_rgb, 0, A_RGB}, {t_o0, 0, A_O0}, {t_o1, 0, A_O1}, {t_o2, 0, A_O2}, {t_o3, 0, A_O3}};
static const Item M_MOT[] PROGMEM = {{t_back, IC_BACK, A_BACK}, {t_mon, 0, A_MON}, {t_j0, 0, A_J0}, {t_j1, 0, A_J1}, {t_j2, 0, A_J2}, {t_j3, 0, A_J3}};
static const Item M_SET[] PROGMEM = {{t_back, IC_BACK, A_BACK}, {t_inv, 0, A_INV}, {t_spd, 0, A_SPD}, {t_amp, 0, A_AMP}, {t_life, 0, A_LIFE}, {t_tmax, 0, A_TMAX}, {t_hspd, 0, A_HSPD}, {t_prep, 0, A_PREP}, {t_yawon, 0, A_YAWON}, {t_shell, 0, A_SHELL}, {t_acc, 0, A_ACC}, {t_snd, 0, A_SND}, {t_enc, 0, A_ENC},
  {t_lock, 0, A_LOCK}, {t_car, 0, A_CAR}, {t_fro, 0, A_FRO}, {t_d0, 0, A_D0}, {t_d1, 0, A_D1}, {t_d2, 0, A_D2}, {t_d3, 0, A_D3}, {t_z0, 0, A_Z0}, {t_z1, 0, A_Z1}, {t_z2, 0, A_Z2}, {t_z3, 0, A_Z3},
  {t_tl, 0, A_TL}, {t_ol, 0, A_OL}, {t_tr, 0, A_TR}, {t_or, 0, A_OR}, {t_es, 0, A_ES}, {t_smo, 0, A_SMO}, {t_save, 0, A_SAVE}, {t_fact, 0, A_FACT}};

enum Scr : uint8_t { SC_SPLASH, SC_HOME, SC_MENU, SC_CTRL, SC_HOMING, SC_TEST, SC_INFO };
enum GSet : uint8_t { GS_NONE, GS_LOGO, GS_HEAD, GS_BARS, GS_MENU, GS_DOTS };
static Scr scr = SC_SPLASH;
static const Item* menu = M_MAIN;
static uint8_t menuN = NITEMS(M_MAIN), sel = 0, top = 0;
static bool emoMenu = false, editing = false, awake = false, busy = true;
static uint8_t ctrlParam = 0, page = 0, hue = 140, gset = 255;
static uint32_t tSplash = 0, tDraw = 0, tNote = 0, sleepAt = 0;
static char note[22] = "";

void uiNotify(const char* txt) { strncpy(note, txt, 21); note[21] = 0; tNote = millis(); }
static bool locked() { return S.appLock && protoLinked(); }
static bool lockedNote() { if (!locked()) return false; uiNotify("Ster.: aplikacja"); beep(400, 40); return true; }

static void hsv(uint8_t h, uint8_t& r, uint8_t& gg, uint8_t& b) {
  uint8_t reg = h / 43, rem = (h - reg * 43) * 6;
  uint8_t q = 255 - rem, t = rem;
  switch (reg) { case 0: r=255; gg=t; b=0; break; case 1: r=q; gg=255; b=0; break; case 2: r=0; gg=255; b=t; break;
                 case 3: r=0; gg=q; b=255; break; case 4: r=t; gg=0; b=255; break; default: r=255; gg=0; b=q; }
}

// ---------------------------------------------------------------- glify (z uwzględnieniem kontrastu)
static void useSet(uint8_t id) { if (id != gset) { gset = id; lcdBlankGlyphCells(); } }
static void Gx(uint8_t slot, const uint8_t* r) { lcdGlyph(slot, r); }                       // bez negatywu
static void G(uint8_t slot, const uint8_t* r) {                                            // z negatywem w trybie odwróconym
  uint8_t b[8]; for (uint8_t i = 0; i < 8; i++) b[i] = S.inv ? (r[i] ^ 0x1F) : r[i]; lcdGlyph(slot, b);
}
static void GP(uint8_t slot, const uint8_t* rp) {
  uint8_t b[8]; for (uint8_t i = 0; i < 8; i++) b[i] = pgm_read_byte(&rp[i]); G(slot, b);
}
static void barGlyphs() {            // slot 3 = pełny blok, 4..7 = pasek 1..4 px od lewej
  uint8_t full[8]; memset(full, 0x1F, 8); Gx(3, full);
  for (uint8_t k = 1; k <= 4; k++) { uint8_t b[8]; memset(b, (0x1F << (5 - k)) & 0x1F, 8); G(3 + k, b); }
}
static uint8_t barCell(uint8_t k) {  // kod komórki paska wypełnionej w k pikselach (0..5)
  if (!S.inv) return k == 0 ? '-' : (k == 5 ? 3 : 3 + k);
  return k == 0 ? 3 : (k == 5 ? ' ' : 3 + k);
}
static void drawBar(uint8_t r, uint8_t c0, uint8_t n, int px) {
  for (uint8_t c = 0; c < n; c++) { int k = px - c * 5; k = k < 0 ? 0 : (k > 5 ? 5 : k); lcdPutc(r, c0 + c, barCell(k)); }
}

// ---------------------------------------------------------------- logo IX
// 3 wiersze x 9 kolumn komórek: I (kol. 0-1) i X (kol. 3-8) z bloków. Wypełnienie to ukośne kreskowanie
// o okresie 5 px (= szerokość komórki), więc kreski idą ciągle przez sąsiednie komórki.
static bool letterCell(uint8_t r, uint8_t c) {
  if (c <= 1) return true;
  if (c == 2 || c > 8) return false;
  uint8_t x = c - 3;
  if (r == 1) return x == 2 || x == 3;
  return x <= 1 || x >= 4;
}
static void hatchGlyph(uint8_t slot, uint8_t rowIdx, uint8_t ph, bool solid) {
  uint8_t b[8];
  for (uint8_t y = 0; y < 8; y++) {
    uint8_t v = 0;
    for (uint8_t x = 0; x < 5; x++) if (solid || ((x + y + 8 * rowIdx + ph) % 5) >= 2) v |= 0x10 >> x;
    b[y] = v;
  }
  G(slot, b);
}
static void drawLogo(uint32_t t, uint8_t ph, bool flash, bool reveal) {
  for (uint8_t r = 0; r < 3; r++) hatchGlyph(r, r, ph, flash);
  barGlyphs();
  for (uint8_t r = 0; r < 3; r++)
    for (uint8_t c = 0; c < 9; c++) {
      bool vis = !reveal || t >= 200UL + c * 55UL + r * 30UL;
      if (letterCell(r, c) && vis) lcdPutc(r, c, r);
      else if (S.inv) lcdPutc(r, c, 3);                // tło logo w negatywie
    }
}

// ---------------------------------------------------------------- podgląd głowy (płótno pikselowe 20x16 = 4x2 komórki)
// x 0..14: głowa na szyi i podstawie, x 16..19: słupek wysokości. Wszystko w jednym płótnie, więc zawsze
// dokładnie 8 glifów (tyle, ile pozwala HD44780) i pozycje z dokładnością do piksela.
static uint8_t cv[2][4][8];
static void px(int x, int y) { if (x >= 0 && x < 20 && y >= 0 && y < 16) cv[y >> 3][x / 5][y & 7] |= 0x10 >> (x % 5); }

static void headCanvas(const Pose& p) {
  memset(cv, 0, sizeof(cv));
  float sd = kinSleepDz();
  float hn = (p.dz - sd) / (35.0f - sd); if (hn < 0) hn = 0; if (hn > 1) hn = 1;
  int cy = 11 - (int)(hn * 7 + 0.5f);                     // środek głowy: 11 (sen) .. 4 (góra)
  for (int x = 0; x < 15; x++) px(x, 15);                 // podstawa
  float yn = p.yaw / 170.0f; if (yn < -1) yn = -1; if (yn > 1) yn = 1;
  int bump = 7 + (int)(yn * 5.5f + (yn >= 0 ? 0.5f : -0.5f));   // obrót: wypukłość na podstawie
  for (int d = -1; d <= 1; d++) px(bump + d, 14);
  for (int y = cy + 4; y < 14; y++) px(7, y);             // szyja
  // przechył: głowa „pochyla się” przesunięciem kolumn w pionie (ciągłe krawędzie, w odróżnieniu od obrotu o kąt na 11x7 px)
  float tn = tan(radians(p.tilt)); if (tn > 1.5f) tn = 1.5f; if (tn < -1.5f) tn = -1.5f;
  int t256 = (int)(tn * 256);
  int eo = (int)(p.nod / 12.0f + (p.nod >= 0 ? 0.5f : -0.5f)); if (eo < -1) eo = -1; if (eo > 1) eo = 1;   // kiwanie: oczy w górę/dół
  for (int x = 0; x < 15; x++) {
    int dx = x - 7;
    int shift = (dx * t256 + (dx >= 0 ? 128 : -128)) / 256;      // o ile kolumna jest przesunięta w dół
    int au = dx < 0 ? -dx : dx;
    if (au > 5) continue;                                        // głowa ma 11 px szerokości
    for (int dy = -3; dy <= 3; dy++) {
      int ady = dy < 0 ? -dy : dy;
      if (au == 5 && ady == 3) continue;                         // ścięte rogi
      bool rim = au == 5 || ady == 3;                            // obrys 1 px
      bool eye = (au == 2 || au == 3) && dy >= eo - 1 && dy <= eo;   // oczy: pełne kwadraty 2x2
      if (rim || eye) px(x, cy + dy + shift);
    }
  }
  // słupek wysokości: ramka x 16..19, wypełnienie x 17..18 od dołu
  int n = (int)(hn * 14 + 0.5f);
  for (int y = 0; y < 16; y++) {
    px(16, y); px(19, y);
    if (y == 0 || y == 15) { px(17, y); px(18, y); }
    else if (y > 14 - n) { px(17, y); px(18, y); }
  }
}
static void drawHeadBlock() {
  useSet(GS_HEAD);
  headCanvas(motionTarget());
  for (uint8_t cr = 0; cr < 2; cr++)
    for (uint8_t cc = 0; cc < 4; cc++) { G(cr * 4 + cc, cv[cr][cc]); lcdPutc(1 + cr, cc, cr * 4 + cc); }
}
static void drawValues(int8_t selParam) {
  Pose p = motionTarget(); char b[24];
  snprintf(b, 24, "%s%+4d", selParam == 0 ? "KIW" : "Kiw", (int)p.nod);  lcdPut(1, 5, b);
  snprintf(b, 24, "%s%+4d", selParam == 1 ? "PRZ" : "Prz", (int)p.tilt); lcdPut(1, 13, b);
  snprintf(b, 24, "%s%+4d", selParam == 2 ? "WYS" : "Wys", (int)p.dz);   lcdPut(2, 5, b);
  snprintf(b, 24, "%s%+4d", selParam == 3 ? "OBR" : "Obr", (int)p.yaw);  lcdPut(2, 13, b);
}
static void statusRow(uint8_t r) {
  char b[32], nm[24];
  if (motionHomeState() == HS_ERR) { lcdPut(r, 0, motionMsg()); return; }
  int8_t e = emoCurrent();
  if (e >= 0) { if (e == 100) strcpy_P(nm, t_wow); else emoName(e, nm); snprintf(b, 32, "> %s", nm); }
  else snprintf(b, 24, "%s", motionMsg());
  lcdPutClip(r, 0, b, 0, 13);
  lcdPut(r, 14, motorsOn() ? "SIL:ON" : "SIL:--");
}

// ---------------------------------------------------------------- ekrany
static void drawSplash(uint32_t t) {
  uint8_t ph = (t / 120) % 5;
  bool flash = t > 1050 && t < 1150;
  useSet(GS_LOGO);
  drawLogo(t, ph, flash, true);
  if (t >= 700) lcdPut(0, 10, "iX AI");
  if (t >= 900) lcdPut(1, 10, "Software");
  if (t >= 1300) {                                         // „Robot X” wysuwa się spod logo
    float u = (t - 1300) / 600.0f; if (u > 1) u = 1;
    int x = 3 + (int)(7 * (1 - (1 - u) * (1 - u)) + 0.5f);
    lcdPutClip(2, x, "Robot X", 10, 19);
  }
  long p = ((long)t - 300) * 75 / 2500; if (p < 0) p = 0; if (p > 75) p = 75;   // pasek ładowania 15 komórek
  drawBar(3, 0, 15, (int)p);
  if (t >= 1500) { char b[8]; snprintf(b, 8, "v%s", FW_VERSION); lcdPut(3, 16, b); }
}

static void drawHome() {
  char b[32];
  if (page == 0) {
    snprintf(b, 24, "ROBOT X  %-6s  %d/3", protoLinked() ? "APP" : "RECZNY", page + 1); lcdPut(0, 0, b);
    drawHeadBlock(); drawValues(-1); statusRow(3);
  } else if (page == 1) {
    useSet(GS_BARS); barGlyphs();
    GP(0, GL_DOTON); GP(1, GL_DOTOFF);
    uint8_t m = endstopMask();
    for (uint8_t i = 0; i < 3; i++) {
      snprintf(b, 24, "K%d", i + 1); lcdPut(i, 0, b);
      float d = motionJointDeg(i);
      int p = (int)((d - K_MIN_DEG) / (K_MAX_DEG - K_MIN_DEG) * 50.0f + 0.5f); p = p < 0 ? 0 : (p > 50 ? 50 : p);
      drawBar(i, 3, 10, p);
      snprintf(b, 24, "%+3d", (int)d); lcdPut(i, 14, b);
      lcdPutc(i, 18, (m & (1 << i)) ? 0 : 1);
    }
    lcdPut(3, 0, "OB");
    float yw = motionJointDeg(AX_YAW);
    int p = (int)((yw + 170.0f) / 340.0f * 49.0f + 0.5f); p = p < 0 ? 0 : (p > 49 ? 49 : p);
    for (uint8_t c = 0; c < 10; c++) lcdPutc(3, 3 + c, S.inv ? 3 : '-');
    uint8_t off = p % 5, bit = 4 - off, mk = (1 << bit);
    if (bit < 4) mk |= 1 << (bit + 1);
    if (bit > 0) mk |= 1 << (bit - 1);
    uint8_t rows[8]; memset(rows, mk & 0x1F, 8); G(2, rows);
    lcdPutc(3, 3 + p / 5, 2);
    snprintf(b, 24, "%+4d", (int)yw); lcdPut(3, 14, b);
    lcdPutc(3, 18, (m & 8) ? 0 : 1);
  } else {
    char nm[24];
    lcdPut(0, 0, protoLinked() ? "Sterowanie:APLIKACJA" : "Sterowanie: pokretlo");
    int8_t e = emoCurrent();
    if (e >= 0) { if (e == 100) strcpy_P(nm, t_wow); else emoName(e, nm); } else strcpy(nm, "brak");
    snprintf(b, 32, "Emocja: %s", nm); lcdPut(1, 0, b);
    snprintf(b, 24, "Silniki:%s  Baz:%s", motorsOn() ? "ON" : "--", motionHomed() ? "TAK" : "NIE"); lcdPut(2, 0, b);
    snprintf(b, 24, "LED:%s", LED_MODE_NAMES[ledModeGet()]); lcdPutClip(3, 0, b, 0, 12);
    lcdPut(3, 14, protoLinked() ? "APP:OK" : "APP:--");
  }
}

static void valueText(uint8_t a, char* b) {
  b[0] = 0;
  switch (a) {
    case A_FL: sprintf(b, "%d", (int)flapL()); break;
    case A_FR: sprintf(b, "%d", (int)flapR()); break;
    case A_FB: sprintf(b, "%d", (int)((flapL() + flapR()) / 2)); break;
    case A_LMODE: strcpy(b, LED_MODE_NAMES[ledModeGet()]); break;
    case A_LHUE: sprintf(b, "%d", hue); break;
    case A_LBR: sprintf(b, "%d%%", S.ledBright * 100 / 255); break;
    case A_LCNT: sprintf(b, "%d", S.ledCount); break;
    case A_RGB: strcpy(b, S.rgb12v ? "tak" : "nie"); break;
    case A_O0: case A_O1: case A_O2: case A_O3: sprintf(b, "%d%%", out12Get(a - A_O0)); break;
    case A_J0: case A_J1: case A_J2: case A_J3: sprintf(b, "%+d", (int)motionJointTarget(a - A_J0)); break;
    case A_MON: strcpy(b, motorsOn() ? "tak" : "nie"); break;
    case A_INV: strcpy(b, S.inv ? "odwr." : "norm."); break;
    case A_SPD: sprintf(b, "%d%%", S.speedPct); break;
    case A_AMP: sprintf(b, "%d%%", S.emoScalePct); break;
    case A_HSPD: sprintf(b, "%d%%", S.homeSpdPct); break;
    case A_TMAX: sprintf(b, "%d", S.tiltMax); break;
    case A_LIFE: strcpy(b, S.lifeOn ? "tak" : "nie"); break;
    case A_PREP: { static const char* const PN[4] = {"nic", "baza", "szybk", "auto"}; strcpy(b, PN[S.emoHome & 3]); } break;
    case A_YAWON: strcpy(b, S.yawOn ? "tak" : "nie"); break;
    case A_SHELL: strcpy(b, S.shellOn ? "tak" : "nie"); break;
    case A_ACC: sprintf(b, "%d%%", S.accelPct); break;
    case A_SND: strcpy(b, S.sound ? "tak" : "nie"); break;
    case A_ENC: strcpy(b, S.encRev ? "tak" : "nie"); break;
    case A_LOCK: strcpy(b, S.appLock ? "tak" : "nie"); break;
    case A_CAR: strcpy(b, S.carrierV7 ? "v7" : "v4"); break;
    case A_FRO: sprintf(b, "%+d", S.frontOfs); break;
    case A_D0: case A_D1: case A_D2: case A_D3: strcpy(b, S.dirInv[a - A_D0] ? "odwr." : "norm."); break;
    case A_Z0: case A_Z1: case A_Z2: case A_Z3: dtostrf(S.zeroOfs[a - A_Z0], 3, 1, b); break;
    case A_TL: sprintf(b, "%d", S.fCloseL); break;   // v0.18: krańce płetw (kąt serwa)
    case A_OL: sprintf(b, "%d", S.fOpenL); break;
    case A_TR: sprintf(b, "%d", S.fCloseR); break;
    case A_OR: sprintf(b, "%d", S.fOpenR); break;
    case A_ES: strcpy(b, S.esInv ? "tak" : "nie"); break;
    case A_SMO: strcpy(b, S.sleepMotorsOff ? "tak" : "nie"); break;
  }
}
static bool editable(uint8_t a) { return (a >= A_FL && a <= A_FB) || (a >= A_LMODE && a <= A_O3 && a != A_RGB) || (a >= A_J0 && a <= A_J3) || a == A_SPD || a == A_AMP || a == A_HSPD || a == A_TMAX || a == A_ACC || a == A_FRO || (a >= A_Z0 && a <= A_OR); }
static bool isMotion(uint8_t a) { return a == A_FRO || (a >= A_FL && a <= A_FCLOSE) || (a >= A_J0 && a <= A_MON); }

static void adjust(uint8_t a, int d) {
  uint8_t r, gg, b;
  switch (a) {
    case A_FL: flapManual(flapL() + d * 5, flapR()); break;   // v0.18: trzyma, pełny zakres
    case A_FR: flapManual(flapL(), flapR() + d * 5); break;
    case A_FB: { float v = (flapL() + flapR()) / 2 + d * 5; flapManual(v, v); } break;
    case A_LMODE: ledMode((ledModeGet() + LM_COUNT + d) % LM_COUNT); break;
    case A_LHUE: hue += d * 4; hsv(hue, r, gg, b); ledColor(r, gg, b); break;
    case A_LBR: ledBright(constrain(S.ledBright + d * 8, 0, 255)); break;
    case A_LCNT: S.ledCount = constrain(S.ledCount + d, 0, WS_MAX_LEDS); ledMode(ledModeGet()); break;
    case A_O0: case A_O1: case A_O2: case A_O3: out12Set(a - A_O0, constrain(out12Get(a - A_O0) + d * 5, 0, 100)); break;
    case A_J0: case A_J1: case A_J2: case A_J3: fxStop(); emoPlay(-1); motionJog(a - A_J0, d * (a == A_J3 ? 5.0f : 2.0f)); break;
    case A_SPD: S.speedPct = constrain(S.speedPct + d * 5, 10, 200); motionSpeed(1); break;
    case A_ACC: S.accelPct = constrain(S.accelPct + d * 5, 10, 200); motionSpeed(1); break;
    case A_Z0: case A_Z1: case A_Z2: case A_Z3: S.zeroOfs[a - A_Z0] = constrain(S.zeroOfs[a - A_Z0] + d * 0.5f, -20.0f, 20.0f); break;
    case A_FRO: S.frontOfs = constrain(S.frontOfs + d, -180, 180); motionStop(); kinInit(); break;   // 1 st. na ząbek pokrętła
    // v0.18: krańce płetw – płetwa od razu jedzie do ustawianego krańca (widać, gdzie stanie)
    case A_TL: S.fCloseL = constrain((int)S.fCloseL + d, 0, 180); flapManual(FLAP_CLOSED, flapR()); break;
    case A_OL: S.fOpenL = constrain((int)S.fOpenL + d, 0, 180); flapManual(FLAP_OPEN_MAX, flapR()); break;
    case A_TR: S.fCloseR = constrain((int)S.fCloseR + d, 0, 180); flapManual(flapL(), FLAP_CLOSED); break;
    case A_OR: S.fOpenR = constrain((int)S.fOpenR + d, 0, 180); flapManual(flapL(), FLAP_OPEN_MAX); break;
    case A_AMP: S.emoScalePct = constrain(S.emoScalePct + d * 5, 10, 200); break;
    case A_HSPD: S.homeSpdPct = constrain(S.homeSpdPct + d * 10, 20, 200); break;
    case A_TMAX: S.tiltMax = constrain(S.tiltMax + d, 6, 30); break;
  }
  settingsTouch(true);   // v0.11: zapis do pamięci robota + powiadomienie aplikacji
}

// pasek przewijania w kolumnie 19: tor + suwak (glify 4..7)
static void scrollbar(uint8_t n, uint8_t topIdx) {
  if (n <= 4) return;
  int th = 32 * 4 / n; if (th < 6) th = 6;
  int t0 = (32 - th) * topIdx / (n - 4), t1 = t0 + th;
  GP(4, GL_TRACK); GP(5, GL_THUMB);
  uint8_t nextPartial = 6;
  for (uint8_t cell = 0; cell < 4; cell++) {
    int a = t0 - cell * 8; if (a < 0) a = 0;
    int bb = t1 - cell * 8; if (bb > 8) bb = 8;
    if (bb <= a) { lcdPutc(cell, 19, 4); continue; }
    if (a == 0 && bb == 8) { lcdPutc(cell, 19, 5); continue; }
    uint8_t rows[8];
    for (uint8_t y = 0; y < 8; y++) rows[y] = (y >= a && y < bb) ? 0x0E : 0x04;
    uint8_t s = nextPartial < 8 ? nextPartial++ : 5;
    G(s, rows); lcdPutc(cell, 19, s);
  }
}

static void drawMenu() {
  useSet(GS_MENU);
  uint8_t n = emoMenu ? emoCount() + 3 : menuN;
  if (sel < top) top = sel;
  if (sel >= top + 4) top = sel - 3;
  for (uint8_t r = 0; r < 4 && top + r < n; r++) {
    uint8_t i = top + r;
    char lab[20] = "", val[14] = ""; const uint8_t* icon = 0;
    if (emoMenu) {
      if (i == 0) { strcpy_P(lab, t_back); icon = IC_BACK; }
      else if (i == 1) strcpy_P(lab, t_estop);
      else if (i == 2) { strcpy_P(lab, t_wow); icon = IC_SMILE; if (emoCurrent() == 100) strcpy(val, "*"); }
      else { emoName(i - 3, lab); icon = IC_SMILE; if (emoCurrent() == (int8_t)(i - 3)) strcpy(val, "*"); }
    } else {
      Item it; memcpy_P(&it, &menu[i], sizeof(it));
      strcpy_P(lab, it.label); icon = it.icon; valueText(it.act, val);
    }
    bool s = i == sel;
    if (s) { GP(r, editing ? GL_EDIT : GL_MARK); lcdPutc(r, 0, r); }
    else if (icon) { GP(r, icon); lcdPutc(r, 0, r); }
    lcdPutClip(r, 2, lab, 2, 17);
    if (val[0]) {
      if (s && editing) { char e[18]; snprintf(e, 18, "<%s>", val); lcdPutClip(r, 18 - lcdLen(e), e, 2, 17); }
      else lcdPutClip(r, 18 - lcdLen(val), val, 2, 17);
    }
  }
  scrollbar(n, top);
}

static const char* const CP_NAMES[4] = {"Kiwanie", "Przechyl", "Wysokosc", "Obrot"};
static void drawCtrl() {
  char b[24];
  lcdPut(0, 0, "STEROWANIE GLOWY");
  drawHeadBlock(); drawValues(ctrlParam < 4 ? (int8_t)ctrlParam : (int8_t)-1);
  if (ctrlParam < 4) snprintf(b, 24, "<%s>  klik>", CP_NAMES[ctrlParam]);
  else if (ctrlParam == 4) snprintf(b, 24, "<Klapki>  L%d P%d", (int)flapL(), (int)flapR());
  else snprintf(b, 24, "<Wroc>   klik=wyjdz");
  lcdPut(3, 0, b);
}

static void dotsRow(uint8_t r) {
  const char* nm[4] = {"K1", "K2", "K3", "OB"};
  uint8_t m = endstopMask();
  for (uint8_t i = 0; i < 4; i++) { lcdPut(r, i * 5, nm[i]); lcdPutc(r, i * 5 + 3, (m & (1 << i)) ? 0 : 1); }
}
static void drawHoming() {
  useSet(GS_DOTS); GP(0, GL_DOTON); GP(1, GL_DOTOFF);
  lcdPut(0, 0, "BAZOWANIE");
  lcdPut(1, 0, motionMsg());
  dotsRow(2);
  lcdPut(3, 0, motionHomeState() == HS_ERR ? "klik: wroc" : "STOP: przytrzymaj");
}
static void drawTest() {
  useSet(GS_DOTS); GP(0, GL_DOTON); GP(1, GL_DOTOFF);
  char b[24];
  lcdPut(0, 0, "TEST WEJSC");
  dotsRow(1);
  snprintf(b, 24, "T0 %4d  T1 %4d", analogRead(PIN_AN_T0), analogRead(PIN_AN_T1)); lcdPut(2, 0, b);
  snprintf(b, 24, "TB %4d  klik:wroc", analogRead(PIN_AN_TB)); lcdPut(3, 0, b);
}
static void drawInfo(uint32_t ms) {
  useSet(GS_LOGO);
  drawLogo(ms, (ms / 250) % 5, false, false);
  lcdPut(0, 10, "iX AI"); lcdPut(1, 10, "Software"); lcdPut(2, 10, "Robot X");
  char b[24]; snprintf(b, 24, "v%s APP:%s %lu:%02lu", FW_VERSION, protoLinked() ? "OK" : "--", ms / 60000UL, (ms / 1000UL) % 60UL);
  lcdPut(3, 0, b);
}

static void toast() {
  if (!note[0] || millis() - tNote >= 2000) return;
  for (uint8_t c = 0; c < LCD_COLS; c++) lcdFb[3][c] = ' ';
  lcdPut(3, 0, "!"); lcdPut(3, 2, note);
}

// ---------------------------------------------------------------- akcje
static void openMenu(const Item* m, uint8_t n) { menu = m; menuN = n; sel = 0; top = 0; emoMenu = false; editing = false; scr = SC_MENU; }
static void doAct(uint8_t a) {
  if ((a >= A_INV && a <= A_SMO) || a == A_RGB) settingsTouch(true);   // v0.11: każda zmiana ustawienia na LCD zapisuje się sama
  switch (a) {
    case A_BACK: if (menu != M_MAIN || emoMenu) openMenu(M_MAIN, NITEMS(M_MAIN)); else scr = SC_HOME; break;
    case A_CTRL: if (lockedNote()) break; if (!motionHomed()) { uiNotify("Najpierw bazowanie"); melody(2); } else { scr = SC_CTRL; ctrlParam = 0; } break;
    case A_HOME: if (lockedNote()) break; emoPlay(-1); fxResume(); motionHome(); scr = SC_HOMING; melody(1); break;
    case A_EMO: menu = M_MAIN; emoMenu = true; sel = 0; top = 0; scr = SC_MENU; break;
    case A_FLAP: openMenu(M_FLAP, NITEMS(M_FLAP)); break;
    case A_LED: openMenu(M_LED, NITEMS(M_LED)); break;
    case A_MOT: openMenu(M_MOT, NITEMS(M_MOT)); break;
    case A_SET: openMenu(M_SET, NITEMS(M_SET)); break;
    case A_TEST: scr = SC_TEST; break;
    case A_INFO: scr = SC_INFO; break;
    case A_SLEEP:
      if (lockedNote()) break;
      if (!motionHomed()) { uiNotify("Najpierw bazowanie"); melody(2); break; }
      awake = !awake; emoPlay(awake ? EMO_POBUDKA : EMO_SEN); uiNotify(awake ? "Pobudka" : "Dobranoc"); scr = SC_HOME; break;
    case A_WAVE: if (lockedNote()) break; flapManual(100, 100, 300); uiNotify("Machanie"); break;
    case A_FCLOSE: if (lockedNote()) break; flapManual(FLAP_CLOSED, FLAP_CLOSED, 400); break;
    case A_RGB: S.rgb12v ^= 1; break;
    case A_PREP: S.emoHome = (S.emoHome + 1) & 3; settingsTouch(true); break;
    case A_YAWON: S.yawOn ^= 1; settingsTouch(true); uiNotify("Bazuj ponownie"); break;
    case A_SHELL: S.shellOn ^= 1; settingsTouch(true); break;
    case A_LIFE: S.lifeOn ^= 1; if (S.lifeOn) fxResume(); settingsTouch(true); break;
    case A_MON: if (lockedNote()) break; motorsEnable(!motorsOn()); break;
    case A_INV: S.inv ^= 1; break;
    case A_SND: S.sound ^= 1; break;
    case A_ENC: S.encRev ^= 1; break;
    case A_LOCK: S.appLock ^= 1; break;
    case A_CAR:
      if (lockedNote()) break;
      S.carrierV7 ^= 1; motionStop(); kinInit();
      uiNotify(S.carrierV7 ? "Nosnik v7: bazuj!" : "Nosnik v4: bazuj!"); melody(1); break;
    case A_D0: case A_D1: case A_D2: case A_D3: S.dirInv[a - A_D0] ^= 1; break;
    case A_ES: S.esInv ^= 1; break;
    case A_SMO: S.sleepMotorsOff ^= 1; break;
    case A_SAVE: settingsSave(); uiNotify("Zapisano"); melody(1); break;
    case A_FACT: settingsDefault(); uiNotify("Ustaw. fabryczne"); break;
  }
}

static void input() {
  int16_t d = encTake(); uint8_t ev = btnEvent();
  if (ev == 2) {   // długie przytrzymanie = STOP awaryjny (działa zawsze, także gdy steruje aplikacja)
    fxStop(); emoPlay(-1); motionStop(); if (!S.motorHold) motorsEnable(false); uiNotify(S.motorHold ? "STOP - silniki trzymane" : "STOP - silniki off"); melody(2); scr = SC_HOME; editing = false; return;
  }
  switch (scr) {
    case SC_SPLASH: if ((ev || d) && millis() - tSplash > 300) scr = SC_HOME; break;
    case SC_HOME:
      if (d) page = (page + (d > 0 ? 1 : 2)) % 3;
      if (ev == 1) { openMenu(M_MAIN, NITEMS(M_MAIN)); melody(3); }
      break;
    case SC_MENU: {
      uint8_t n = emoMenu ? emoCount() + 3 : menuN;
      if (editing) {
        Item it; memcpy_P(&it, &menu[sel], sizeof(it));
        if (d && !(isMotion(it.act) && lockedNote())) adjust(it.act, d);
        if (ev == 1) editing = false;
        break;
      }
      if (d) { int s = sel + d; sel = constrain(s, 0, n - 1); }
      if (ev == 1) {
        melody(3);
        if (emoMenu) {
          if (sel == 0) { openMenu(M_MAIN, NITEMS(M_MAIN)); sel = 2; }
          else if (sel == 1) emoPlay(-1);
          else if (lockedNote()) { }
          else if (!motionHomed()) { uiNotify("Najpierw bazowanie"); melody(2); }
          else if (sel == 2) emoPlay(100);
          else emoPlay(sel - 3);
        } else {
          Item it; memcpy_P(&it, &menu[sel], sizeof(it));
          if (editable(it.act)) { if (!(isMotion(it.act) && lockedNote())) editing = true; }
          else doAct(it.act);
        }
      }
      break; }
    case SC_CTRL:
      if (locked()) { uiNotify("Ster.: aplikacja"); scr = SC_HOME; break; }
      if (ev == 1) { melody(3); if (ctrlParam == 5) { scr = SC_HOME; break; } ctrlParam++; }
      if (d && ctrlParam < 5) {
        Pose p = motionTarget();
        if (ctrlParam == 0) p.nod += d; else if (ctrlParam == 1) p.tilt += d;
        else if (ctrlParam == 2) p.dz += d; else if (ctrlParam == 3) p.yaw += d * 3;
        else { float v = flapL() + d * 5; flapManual(v, v); break; }
        fxManual(); uint8_t r = motionSetPose(p);
        if (r) { uiNotify(kinErr(r)); beep(400, 40); }
      }
      break;
    case SC_HOMING:
      if (motionHomeState() == HS_DONE) { awake = false; scr = SC_HOME; melody(1); }
      else if (ev == 1 && motionHomeState() != HS_RUN) scr = SC_HOME;
      break;
    case SC_TEST: case SC_INFO: if (ev == 1) { scr = SC_MENU; } break;
  }
}

void uiInit() {
  lcdInit();
  kinSleepDz();                          // jednorazowe liczenie pozycji snu (ok. 0,3 s) – zanim ruszy animacja
  tSplash = millis(); melody(0);
  uint8_t r, gg, b; hsv(hue, r, gg, b); ledColor(r, gg, b);
}

void uiTask() {
  input();
  // automatyczne wyłączenie silników po uśpieniu
  if (!awake && motionHomed() && S.sleepMotorsOff && emoCurrent() < 0 && !motionBusy() && motorsOn() && scr == SC_HOME) {
    if (!sleepAt) sleepAt = millis(); else if (millis() - sleepAt > 3000) {
      // motorHold lub steruje aplikacja → zostaw zasilone
      if (!protoLinked() && !S.motorHold) { motorsEnable(false); sleepAt = 0; }
      else sleepAt = 0;
    }
  } else sleepAt = 0;
  // wysyłanie różnic do ekranu małymi porcjami (ok. 1 ms) – ruch nie jest blokowany
  if (busy) busy = lcdFlush(10);
  if (busy) return;
  uint32_t ms = millis();
  if (ms - tDraw < 50) return;           // 20 klatek/s: tyle wytrzymuje ciekły kryształ bez smużenia
  tDraw = ms;
  lcdClearFb();
  switch (scr) {
    case SC_SPLASH: { uint32_t t = ms - tSplash; drawSplash(t); if (t > 3200) scr = SC_HOME; break; }
    case SC_HOME: drawHome(); break;
    case SC_MENU: drawMenu(); break;
    case SC_CTRL: drawCtrl(); break;
    case SC_HOMING: drawHoming(); break;
    case SC_TEST: drawTest(); break;
    case SC_INFO: drawInfo(ms); break;
  }
  toast();
  busy = true;
}
