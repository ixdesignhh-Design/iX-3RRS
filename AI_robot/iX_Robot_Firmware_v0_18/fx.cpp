#include "fx.h"
#include "config.h"
#include "hw.h"
#include "motion.h"
#include "presets.h"
#include "proto.h"
#include <Adafruit_NeoPixel.h>

const char* const LED_MODE_NAMES[LM_COUNT] = {"Wyłączone", "Kolor", "Oddech", "Tęcza", "Skaner", "Emocja"};
const char* const OUT_NAMES[4] = {"Grzałka 1", "Grzałka 2", "Stół", "Wentylator"};
static const uint8_t OUT_P[4] = {PIN_OUT_HE0, PIN_OUT_HE1, PIN_OUT_BED, PIN_OUT_FAN};

// ---- własny sterownik 2 serw na Timer5 (biblioteka Servo zajmuje Timer1 potrzebny silnikom)
static volatile uint16_t srvUs[2] = {1500, 1500};
static volatile uint8_t srvI = 0;
static volatile uint8_t *srvPort[2]; static uint8_t srvMask[2];
ISR(TIMER5_COMPA_vect) {
  // kolejno: impuls serwa 0, impuls serwa 1, przerwa do 20 ms
  // v0.14: srvUs = 0 → serwo w spoczynku bez impulsu (cisza, nie buczy, nie grzeje się)
  if (srvI < 2) *srvPort[srvI] &= ~srvMask[srvI];
  srvI = (srvI + 1) % 3;
  if (srvI < 2) { uint16_t u = srvUs[srvI]; if (u) *srvPort[srvI] |= srvMask[srvI]; OCR5A = (u ? u : 1500) * 2; }
  else { uint16_t a = srvUs[0], b = srvUs[1]; OCR5A = (20000 - (a ? a : 1500) - (b ? b : 1500)) * 2; }
  TCNT5 = 0;
}
static void srvInit() {
  const uint8_t P[2] = {PIN_SERVO_L, PIN_SERVO_R};
  for (uint8_t i = 0; i < 2; i++) { pinMode(P[i], OUTPUT); digitalWrite(P[i], LOW);
    srvPort[i] = portOutputRegister(digitalPinToPort(P[i])); srvMask[i] = digitalPinToBitMask(P[i]); }
  noInterrupts(); TCCR5A = 0; TCCR5B = _BV(CS51); TCNT5 = 0; OCR5A = 40000; srvI = 2; TIMSK5 |= _BV(OCIE5A); interrupts();
}
static uint16_t srvLast[2] = {0, 0}; static uint32_t srvT[2] = {0, 0};
static void srvWrite(uint8_t i, int deg) {
  uint16_t us = SERVO_US_MIN + (uint32_t)constrain(deg, 0, 180) * (SERVO_US_MAX - SERVO_US_MIN) / 180;
  uint32_t ms = millis();
  if (us != srvLast[i]) { srvLast[i] = us; srvT[i] = ms; }
  if (S.servoIdle && ms - srvT[i] > SERVO_IDLE_MS) us = 0;   // v0.14: stoi → bez impulsów
  noInterrupts(); srvUs[i] = us; interrupts();
}
static Adafruit_NeoPixel strip(WS_MAX_LEDS, PIN_WS2812, NEO_GRB + NEO_KHZ800);
static float fl = FLAP_CLOSED, fr = FLAP_CLOSED, flT = FLAP_CLOSED, frT = FLAP_CLOSED, flV = SERVO_SPEED, frV = SERVO_SPEED;
static uint8_t lm = LM_BREATHE, cr = 0, cg = 160, cb = 255, outV[4];
static uint8_t emR = 0, emG = 160, emB = 255;
static uint32_t tFx = 0, tLed = 0, tBeepEnd = 0;
static bool ledDirty = true;

// ---------------------------------------------------------------- klapki
// v0.18: pozycja w programie (FLAP_CLOSED = zamknięta … FLAP_OPEN_MAX = otwarta) → kąt serwa między krańcami
// ustawionymi dla każdej płetwy (FEND). Krańce w dowolnym miejscu 0..180° i w dowolnym kierunku.
static int flapDeg(float v, uint8_t cl, uint8_t op) {
  float d = cl + (v - FLAP_CLOSED) * ((float)op - cl) / (FLAP_OPEN_MAX - FLAP_CLOSED);
  return (int)lround(constrain(d, 0.0f, 180.0f));
}
static void servoWrite() {
  srvWrite(0, flapDeg(fl, S.fCloseL, S.fOpenL));
  srvWrite(1, flapDeg(fr, S.fCloseR, S.fOpenR));
}
static uint32_t flHoldT = 0; static bool flHold = false;   // v0.18: ręczna pozycja płetw
static void flapGo(float l, float r, uint16_t ms) {
  flT = constrain(l, (float)FLAP_CLOSED, (float)FLAP_OPEN_MAX); frT = constrain(r, (float)FLAP_CLOSED, (float)FLAP_OPEN_MAX);
  flV = ms ? max(20.0f, fabs(flT - fl) * 1000.0f / ms) : SERVO_SPEED;
  frV = ms ? max(20.0f, fabs(frT - fr) * 1000.0f / ms) : SERVO_SPEED;
}
void flapSet(float l, float r, uint16_t ms) { flapGo(l, r, ms); }
// v0.18: ręczne ustawienie trzyma się – wcześniej „Życie” (25 Hz) od razu wracało płetwami do zamknięcia,
// więc z aplikacji i z LCD nie dało się nimi sterować ani ich wyregulować. Trzyma S.holdSec s (0 = do odwołania).
void flapManual(float l, float r, uint16_t ms) { flapGo(l, r, ms); flHold = true; flHoldT = millis(); }
void flapFree() { flHold = false; }
static bool flapHeld(uint32_t ms) {
  if (flHold && S.holdSec && ms - flHoldT > (uint32_t)S.holdSec * 1000UL) flHold = false;
  return flHold;
}
float flapL() { return fl; }

// ---------------------------------------------------------------- ręce w rytm muzyki / mowy (v0.3)
// Host (PC / Raspberry) wysyła: AUD <0-100> ~30 razy/s (obwiednia głośności), BEAT <0-100> na każde uderzenie,
// RYTM 0|1|2 (wył. / muzyka / mowa). Działa, gdy nie gra emocja (emocje mają własne ruchy rąk z presetów).
static uint8_t rMode = 0; static float rEnv = 0; static uint32_t rLast = 0; static bool rSide = false;
static float rKickL = 0, rKickR = 0;
void flapRhythmMode(uint8_t m) { rMode = m > 2 ? 0 : m; if (!rMode && !flHold) flapSet(FLAP_CLOSED, FLAP_CLOSED, 300); }
uint8_t flapRhythmModeGet() { return rMode; }
void flapAudio(uint8_t lvl) { float v = constrain(lvl, 0, 100) / 100.0f; rEnv = v > rEnv ? rEnv + (v - rEnv) * 0.6f : rEnv; rLast = millis(); }
void flapBeat(uint8_t st) {
  float k = constrain(st ? st : 70, 10, 100) / 100.0f; rLast = millis();
  rSide = !rSide; if (rSide) rKickL = k; else rKickR = k;          // na zmianę lewa / prawa
}
static void rhythmTask(float dt) {
  if (!rMode || emoCurrent() >= 0) return;
  bool live = millis() - rLast < 400;
  rEnv *= live ? (1.0f - 3.0f * dt) : (1.0f - 6.0f * dt);          // opadanie obwiedni
  rKickL *= 1.0f - 5.0f * dt; rKickR *= 1.0f - 5.0f * dt;
  if (rEnv < 0) rEnv = 0;
  float l, r;
  if (rMode == 1) {          // muzyka: wymach na uderzenie + kołysanie z głośnością
    l = FLAP_CLOSED + rEnv * 25 + rKickL * 70; r = FLAP_CLOSED + rEnv * 25 + rKickR * 70;
  } else {                   // mowa: delikatne gesty w takt sylab, prawa ręka lekko opóźniona
    static float lag = 0; lag += (rEnv - lag) * min(1.0f, 8.0f * dt);
    l = FLAP_CLOSED + rEnv * 30; r = FLAP_CLOSED + lag * 22;
  }
  flapSet(l, r, 60);
}
float flapR() { return fr; }

// ---------------------------------------------------------------- diody i 12 V
void ledMode(uint8_t m) { lm = m % LM_COUNT; ledDirty = true; }
uint8_t ledModeGet() { return lm; }
void ledColor(uint8_t r, uint8_t g, uint8_t b) { cr = r; cg = g; cb = b; ledDirty = true; }
void ledGetColor(uint8_t& r, uint8_t& g, uint8_t& b) { r = cr; g = cg; b = cb; }
void ledBright(uint8_t b) { S.ledBright = b; ledDirty = true; }
void out12Set(uint8_t ch, uint8_t pct) { if (ch > 3) return; outV[ch] = min(pct, (uint8_t)100); analogWrite(OUT_P[ch], outV[ch] * 255 / 100); }
uint8_t out12Get(uint8_t ch) { return ch < 4 ? outV[ch] : 0; }

static uint32_t wheel(uint8_t p) {
  p = 255 - p;
  if (p < 85) return strip.Color(255 - p * 3, 0, p * 3);
  if (p < 170) { p -= 85; return strip.Color(0, p * 3, 255 - p * 3); }
  p -= 170; return strip.Color(p * 3, 255 - p * 3, 0);
}
static void ledRender(uint32_t ms) {
  // v0.14: bez taśmy (ledCount 0) nic nie wysyłamy. Wysyłanie do WS2812 wyłącza przerwania (30 µs na diodę) –
  // wcześniej 60 diod co 33 ms = 1,8 ms bez przerwań → szarpnięcia silników i drgania serw.
  uint8_t n = S.ledCount; if (!n) return;
  if (strip.numPixels() != n) strip.updateLength(n);
  uint8_t r = cr, g = cg, b = cb;
  if (lm == LM_EMOTION) { r = emR; g = emG; b = emB; }
  float k = 1.0f;
  if (lm == LM_BREATHE || lm == LM_EMOTION) k = 0.25f + 0.75f * (0.5f + 0.5f * sin(ms * 0.0025f));
  strip.setBrightness(S.ledBright);
  for (uint8_t i = 0; i < n; i++) {
    uint32_t c = 0;
    switch (lm) {
      case LM_OFF: c = 0; break;
      case LM_RAINBOW: c = wheel((uint8_t)(i * 256 / n + ms / 12)); break;
      case LM_SCANNER: {
        float pos = (0.5f + 0.5f * sin(ms * 0.003f)) * (n - 1);
        float d = fabs(i - pos); float q = d < 2.5f ? 1 - d / 2.5f : 0;
        c = strip.Color(r * q, g * q, b * q); break; }
      default: c = strip.Color(r * k, g * k, b * k);
    }
    strip.setPixelColor(i, c);
  }
  strip.show();   // v0.17: taśma RGB 12 V ma własną obsługę (lightTask), stary tryb HE0/HE1/FAN usunięty
}

// ---------------------------------------------------------------- dźwięk
void beep(uint16_t f, uint16_t ms) { if (!S.sound) return; tone(PIN_BEEPER, f, ms); tBeepEnd = millis() + ms; }
static const uint16_t MEL[4][8] PROGMEM = {
  {1319, 90, 1568, 90, 2093, 140, 2637, 220},   // start
  {1760, 60, 2349, 90, 0, 0, 0, 0},             // OK
  {440, 180, 330, 260, 0, 0, 0, 0},             // błąd
  {3000, 8, 0, 0, 0, 0, 0, 0}};                 // klik
static int8_t melId = -1; static uint8_t melStep = 0; static uint32_t melNext = 0;
void melody(uint8_t id) { if (!S.sound || id > 3) return; melId = id; melStep = 0; melNext = 0; }
static void melodyTask(uint32_t ms) {
  if (melId < 0 || ms < melNext) return;
  if (melStep >= 4) { melId = -1; return; }
  uint16_t f = pgm_read_word(&MEL[melId][melStep * 2]), d = pgm_read_word(&MEL[melId][melStep * 2 + 1]);
  if (!d) { melId = -1; return; }
  tone(PIN_BEEPER, f, d); melNext = ms + d + 25; melStep++;
}

// ---------------------------------------------------------------- emocje (v0.8: płynny silnik animacji)
// Klatki z presets.h są punktami kluczowymi. Między nimi liczona jest gładka krzywa (Hermite, bez przestrzału:
// w punktach zwrotu prędkość = 0, na odcinkach w jedną stronę ruch płynie bez zatrzymywania).
// Co 20 ms: punkt krzywej → kinematyka → wszystkie osie jadą do niego RAZEM (motionTrack).
// Strażnik prędkości: jeśli klatka wymaga za szybkiej korby / góra-dół / obrotu, zegar animacji
// zwalnia (ruch dłuższy, ale ten sam kształt) – silnik nie gubi kroków.
#define KMAX 20
static int8_t emo = -1; static uint8_t wowI = 0; static bool wow = false;
static float eAmp = 1.0f;          // v0.12: amplituda bieżącej emocji (EMO n amp)
static float kp[KMAX][4];          // nod, tilt, dz, yaw (układ platformy)
static float km[KMAX][4];          // nachylenia krzywej [jedn./ms]
static float kfl[KMAX], kfr[KMAX]; // klapki
static float kt[KMAX];             // czas od startu do punktu k [ms]
static uint8_t kn = 0;
static float tau = 0;              // zegar animacji [ms]
static float lastJ[4]; static Pose lastP;
static uint32_t tLastTick = 0;
static float aRate = 1;            // tempo zegara animacji 0..1 (spada od razu, rośnie łagodnie)
#define RATE_UP 2.5f               // ile tempa na sekundę może przybyć
// v0.11: limity emocji przy szybkości 100% (skalowane jedną szybkością robota)
#define EMO_VK   180.0f            // korba [deg/s]
#define EMO_DZV   90.0f            // góra/dół [mm/s]
#define EMO_YAWV  60.0f            // obrót [deg/s] (v0.14: ciężka kopuła na łożysku, było 100)
#define EMO_AK  1100.0f            // przyspieszenie korby [deg/s²] (v0.12: łagodniej – rama się nie wygina)
uint8_t emoCount() { return EMO_COUNT; }
int8_t emoCurrent() { return wow ? 100 : emo; }
const char* emoName(uint8_t idx, char* buf) {
  Emo e; memcpy_P(&e, &EMOS[idx], sizeof(e)); strcpy_P(buf, e.name); return buf;
}
// emoHome: czekamy na dojazd do pozycji 0 przed 1. klatką
static bool emoWaitHome = false;

// zbuduj punkty kluczowe emocji 'emo', zaczynając od pozycji start
static float eBase = 0;           // v0.10: wysokość bazowa bieżącej emocji (najlepsza dla niej)
static uint8_t eStage = 0;        // v0.10: 0 gra, 1 czeka na szybkie bazowanie, 2 czeka na dojazd do bazy

// raw = tylko klatki (bez przycinania i planowania) – do sprawdzania zasięgu
static void buildKeys(const Pose& start, float base, bool raw = false) {
  Emo e; memcpy_P(&e, &EMOS[emo], sizeof(e));
  float sc = S.emoScalePct / 100.0f * eAmp;   // skala amplitudy emocji (× amplituda tej emocji)
  kp[0][0] = start.nod; kp[0][1] = start.tilt; kp[0][2] = start.dz; kp[0][3] = start.yaw;
  kfl[0] = fl; kfr[0] = fr; kt[0] = 0;
  kn = 1;
  for (uint8_t f = 0; f < e.n && kn < KMAX; f++) {
    Frame c; memcpy_P(&c, &e.f[f], sizeof(Frame));
    float* P = kp[kn]; const float* Q = kp[kn - 1];
    P[0] = Q[0]; P[1] = Q[1]; P[2] = Q[2]; P[3] = Q[3];
    kfl[kn] = kfl[kn - 1]; kfr[kn] = kfr[kn - 1];
    if (c.mask & 1) P[0] = c.nod * sc;
    if (c.mask & 2) P[1] = c.tilt * sc;
    if (c.mask & 4) P[2] = constrain(base + c.dz * sc, (float)S.dzLo, (float)S.dzHi);   // baza + limity góra/dół
    if (c.mask & 64) P[2] = kinSleepDz() * c.sink / 100.0f;  // sink nie jest skalowany
    if (c.mask & 8) P[3] = c.yaw * sc;
    if (c.mask & 16) kfl[kn] = c.fl;
    if (c.mask & 32) kfr[kn] = c.fr;
    kt[kn] = kt[kn - 1] + max((float)c.t, 40.0f);
    kn++;
  }
  if (raw) return;
  // v0.8: klatki spoza zasięgu przytnij od razu (krzywa przechodzi przez osiągalne punkty,
  // głowa nie „wisi” na granicy i nie rusza nagle)
  for (uint8_t k = 1; k < kn; k++) {
    float jj[4]; Pose u;
    if (motionSolve(Pose{kp[k][0], kp[k][1], kp[k][2], kp[k][3]}, jj, &u) == 0) {
      kp[k][0] = u.nod; kp[k][1] = u.tilt; kp[k][2] = u.dz; kp[k][3] = u.yaw;
    }
  }
  // v0.8 PLANOWANIE: wydłuż za szybkie klatki JUŻ TERAZ (a nie w trakcie ruchu), żeby nie było gwałtownego
  // hamowania. Przelicznik: ile stopni korby daje 1 mm góra/dół i 1 stopień kiwania/przechyłu (z kinematyki).
  static float gDz = 0, gNT = 0;
  if (gDz <= 0) {
    float j0[4], j1[4], j2[4], j3[4];
    Pose b = {0, 0, base, 0};
    if (!motionSolve(b, j0, 0) && !motionSolve(Pose{0, 0, b.dz + 2, 0}, j1, 0) &&
        !motionSolve(Pose{2, 0, b.dz, 0}, j2, 0) && !motionSolve(Pose{0, 2, b.dz, 0}, j3, 0)) {
      for (uint8_t i = 0; i < 3; i++) {
        gDz = max(gDz, fabs(j1[i] - j0[i]) / 2); gNT = max(gNT, max(fabs(j2[i] - j0[i]), fabs(j3[i] - j0[i])) / 2);
      }
    }
    if (gDz <= 0) { gDz = 1.5f; gNT = 1.5f; }
    gDz *= 1.15f; gNT *= 1.15f;   // zapas na inne położenia
  }
  // v0.11: JEDNA szybkość robota (S.speedPct) steruje tempem i wszystkimi limitami naraz
  float sm = motionSpeedMul();
  float vK = EMO_VK * 0.85f * sm, vDz = EMO_DZV * 0.9f * sm, vY = EMO_YAWV * 0.9f * sm;   // [jedn./s], z zapasem
  float aK = EMO_AK * sm * sm;
  float tempo = sm;
  for (uint8_t k = 1; k < kn; k++) {
    float T = (kt[k] - kt[k - 1]) / tempo / 1000.0f;   // rzeczywisty czas klatki [s]
    // szczyt prędkości gładkiej krzywej ≈ 1.5 × średnia
    float dN = fabs(kp[k][0] - kp[k - 1][0]), dT = fabs(kp[k][1] - kp[k - 1][1]);
    float dZ = fabs(kp[k][2] - kp[k - 1][2]), dY = fabs(kp[k][3] - kp[k - 1][3]);
    float dK = (dN + dT) * gNT + dZ * gDz;   // droga korby [deg]
    float need = 1.5f * max(dK / vK, max(dZ / vDz, dY / vY));
    // przyspieszenie: szczyt gładkiej krzywej ≈ 6·droga/T² → T ≥ √(6·droga/a)
    need = max(need, sqrt(6.0f * dK / aK));
    need = max(need, sqrt(6.0f * dY / (aK * 0.5f)));
    if (need > T) {
      float add = (need - T) * tempo * 1000.0f;   // wydłużenie w ms czasu animacji
      for (uint8_t q = k; q < kn; q++) kt[q] += add;
    }
  }
  // nachylenia: 0 na początku, na końcu i w punktach zwrotu (brak przestrzału = brak ruchu „w złą stronę”)
  for (uint8_t ch = 0; ch < 4; ch++) {
    km[0][ch] = 0; km[kn - 1][ch] = 0;
    for (uint8_t k = 1; k + 1 < kn; k++) {
      float d0 = (kp[k][ch] - kp[k - 1][ch]) / (kt[k] - kt[k - 1]);
      float d1 = (kp[k + 1][ch] - kp[k][ch]) / (kt[k + 1] - kt[k]);
      km[k][ch] = (d0 * d1 <= 0) ? 0 : 2.0f * d0 * d1 / (d0 + d1);   // średnia harmoniczna (monotoniczna)
    }
  }
  emR = e.r; emG = e.g; emB = e.b;
}

// punkt krzywej w chwili t [ms]; zwraca też postęp klapek
static Pose evalKeys(float t, float& flv, float& frv) {
  if (t <= 0) t = 0;
  if (t >= kt[kn - 1]) { flv = kfl[kn - 1]; frv = kfr[kn - 1];
    return Pose{kp[kn - 1][0], kp[kn - 1][1], kp[kn - 1][2], kp[kn - 1][3]}; }
  uint8_t k = 1; while (k < kn - 1 && t > kt[k]) k++;
  float T = kt[k] - kt[k - 1], u = (t - kt[k - 1]) / T, u2 = u * u, u3 = u2 * u;
  float h00 = 2 * u3 - 3 * u2 + 1, h10 = u3 - 2 * u2 + u, h01 = -2 * u3 + 3 * u2, h11 = u3 - u2;
  float v[4];
  for (uint8_t ch = 0; ch < 4; ch++)
    v[ch] = h00 * kp[k - 1][ch] + h10 * T * km[k - 1][ch] + h01 * kp[k][ch] + h11 * T * km[k][ch];
  float s = u2 * (3 - 2 * u);   // klapki: łagodne wejście i wyjście
  flv = kfl[k - 1] + (kfl[k] - kfl[k - 1]) * s; frv = kfr[k - 1] + (kfr[k] - kfr[k - 1]) * s;
  return Pose{v[0], v[1], v[2], v[3]};
}

// v0.10: najlepsza wysokość dla emocji – najbliżej środka (dzBase), przy której WSZYSTKIE klatki są osiągalne bez przycinania
static float bestBase() {
  // v0.11: bez obudowy cały zakres jest dostępny – nie liczymy (każde sprawdzenie to ~18 przeliczeń po 5 ms)
  if (!S.shellOn) return S.dzBase;
  static const int8_t OFS[5] = {0, 4, -4, 8, -8};
  for (uint8_t k = 0; k < 5; k++) {
    float b = S.dzBase + OFS[k];
    if (b < S.dzLo || b > S.dzHi) continue;
    buildKeys(Pose{0, 0, b, 0}, b, true);
    bool ok = true;
    for (uint8_t i = 1; i < kn && ok; i++) ok = motionReachable(Pose{kp[i][0], kp[i][1], kp[i][2], kp[i][3]});
    if (ok) return b;
  }
  return S.dzBase;   // nic nie pasuje w całości – przycinanie zrobi resztę
}

// ================================================================ v0.12: KOMPOZYTOR RUCHU
// Co 40 ms: pozycja = GŁÓWNA (emocja albo baza) + WARSTWY (oddech i spojrzenia „Życia”, mowa, słuchanie,
// patrzenie za twarzą). Warstwy i zmiany bazy przechodzą przez filtr płynności (bez szarpnięć), całość przez
// miękką granicę wychylenia (motion.cpp) i limit prędkości silników. Robot nigdy nie stoi jak posąg.
static bool asleep = false;               // po „Sen” – bez życia do pobudki
static bool stopped = false;              // STOP / JOG – kompozytor wyłączony do następnego polecenia ruchu
static bool compOn = false, compWait = false, eNeedBegin = false;
static Pose cBase = {0, 0, 0, 0};         // baza (środek albo pozycja z POSE)
static float mf[4], mv[4];                // filtr bazy (pozycja, prędkość)
static float of[4], ov[4];                // filtr warstw
static float gx = 0, gy = 0, gsx = 0, gsy = 0; static uint32_t gT = 0;   // patrzenie za twarzą, −1..1
static float gc = 0, gsc = 0;                                           // v0.16: bliskość twarzy −1 (daleko) .. 1 (bardzo blisko)
static float lp = 0;                                                    // v0.16: czas oddechu/kołysania (tempo)
static float moodE = 1.0f, moodB = 0;                                   // v0.16: nastrój z aplikacji: energia, nuda (0..1)
// v0.16: płynny „szum” (gładki, nie zapętla się jak sinus)
static float hsh(int32_t n) { uint32_t x = (uint32_t)n * 374761393u + 668265263u; x = (x ^ (x >> 13)) * 1274126177u; return ((x ^ (x >> 16)) & 0xFFFF) / 32767.5f - 1.0f; }
static float vnoise(float x) { float fl = floor(x); int32_t i = (int32_t)fl; float f = x - fl; float u = f * f * (3 - 2 * f); return hsh(i) * (1 - u) + hsh(i + 1) * u; }

// v0.16 GESTY – krótkie ruchy dodawane do „Życia” (nie przerywają go): przytaknięcie, myślenie, wdech, ziewanie…
// klatka: czas [ms], kiw (+ w dół), przechył, wysokość [mm] (+ w górę), obrót, płetwa L, płetwa P (dodawane do spoczynku)
struct GFrame { uint16_t t; int8_t v[6]; };
const GFrame G1[] PROGMEM = {{180,{5,0,0,0,0,0}},{220,{-1,0,1,0,0,0}},{260,{0,0,0,0,0,0}}};                                          // mhm
const GFrame G2[] PROGMEM = {{500,{-6,7,3,6,6,0}},{1800,{-6,7,3,6,6,0}},{700,{0,0,0,0,0,0}}};                                       // myśli (wzrok w bok/górę)
const GFrame G3[] PROGMEM = {{350,{-3,0,5,0,4,4}},{450,{1,0,-1,0,0,0}},{300,{0,0,0,0,0,0}}};                                        // wdech przed mową
const GFrame G4[] PROGMEM = {{700,{-10,0,8,0,20,20}},{900,{-14,-4,12,0,35,35}},{500,{-8,0,6,0,20,20}},{900,{4,3,-4,0,0,0}},{700,{0,0,0,0,0,0}}};   // ziewanie
const GFrame G5[] PROGMEM = {{600,{-10,0,14,0,60,60}},{400,{-10,10,14,0,60,30}},{400,{-10,-10,14,0,30,60}},{700,{2,0,-3,0,0,0}},{600,{0,0,0,0,0,0}}};   // przeciąganie
const GFrame G6[] PROGMEM = {{800,{-4,0,6,0,10,10}},{1200,{8,0,-8,0,-8,-8}},{1500,{6,0,-6,0,-8,-8}},{900,{0,0,0,0,0,0}}};             // westchnienie
const GFrame G7[] PROGMEM = {{300,{-6,8,2,0,0,0}},{250,{-3,-5,3,0,0,0}},{300,{-8,10,1,0,0,0}},{250,{2,-9,0,0,0,0}},{300,{-4,4,4,0,15,0}},{500,{0,0,0,0,0,0}}};   // mucha
const GFrame G8[] PROGMEM = {{150,{0,6,0,0,15,15}},{150,{0,-6,0,0,15,15}},{150,{0,5,0,0,10,10}},{150,{0,-5,0,0,10,10}},{150,{0,3,0,0,0,0}},{300,{0,0,0,0,0,0}}};   // otrzepanie
const GFrame G9[] PROGMEM = {{200,{-6,0,6,0,70,70}},{1500,{-6,0,6,0,70,70}},{600,{0,0,0,0,0,0}}};                                   // równowaga (podniesiony)
const GFrame G10[] PROGMEM = {{300,{3,8,0,0,10,0}},{300,{-3,0,0,0,0,10}},{300,{3,-8,0,0,10,0}},{300,{-3,0,0,0,0,10}},{300,{2,6,0,0,0,0}},{500,{0,0,0,0,0,0}}};   // zawroty
const GFrame G11[] PROGMEM = {{400,{4,10,6,0,15,15}},{1500,{4,10,6,0,15,15}},{600,{0,0,0,0,0,0}}};                                  // zaciekawione nachylenie
const GFrame G12[] PROGMEM = {{300,{-12,4,6,0,10,10}},{1500,{-12,4,6,0,10,10}},{600,{0,0,0,0,0,0}}};                                // spojrzenie w górę
const GFrame G13[] PROGMEM = {{500,{8,-12,-2,0,40,0}},{400,{8,-12,-2,0,60,0}},{300,{8,-12,-2,0,30,0}},{400,{8,-12,-2,0,60,0}},{600,{0,0,0,0,0,0}}};   // ogląda płetwę
const GFrame G14[] PROGMEM = {{200,{6,0,0,0,0,0}},{300,{0,0,0,0,0,0}}};                                                             // skinienie na koniec zdania
// v0.17: płetwy na komendę głosową
const GFrame G15[] PROGMEM = {{250,{0,-3,0,0,95,0}},{200,{0,-3,0,0,45,0}},{200,{0,-3,0,0,95,0}},{200,{0,-3,0,0,45,0}},{200,{0,-3,0,0,95,0}},{450,{0,0,0,0,0,0}}};   // machanie lewą
const GFrame G16[] PROGMEM = {{250,{0,3,0,0,0,95}},{200,{0,3,0,0,0,45}},{200,{0,3,0,0,0,95}},{200,{0,3,0,0,0,45}},{200,{0,3,0,0,0,95}},{450,{0,0,0,0,0,0}}};   // machanie prawą
const GFrame G17[] PROGMEM = {{220,{-2,0,2,0,80,80}},{220,{0,0,0,0,20,20}},{220,{-2,0,2,0,80,80}},{220,{0,0,0,0,20,20}},{220,{-2,0,2,0,80,80}},{400,{0,0,0,0,0,0}}};   // trzepot obiema
struct GDef { const GFrame *f; uint8_t n; };
const GDef GEST[] PROGMEM = {{G1,3},{G2,3},{G3,3},{G4,5},{G5,5},{G6,4},{G7,6},{G8,6},{G9,3},{G10,6},{G11,3},{G12,3},{G13,5},{G14,2},{G15,6},{G16,6},{G17,6}};
#define GEST_COUNT 17
static const GFrame *gsP = 0; static uint8_t gsN = 0, gsI = 0; static float gsT = 0, gsAmp = 1;
static float gsFrom[6], gsTo[6], gsCur[6] = {0, 0, 0, 0, 0, 0};
static void gestLoad() {
  for (uint8_t k = 0; k < 6; k++) { gsFrom[k] = gsCur[k]; gsTo[k] = (int8_t)pgm_read_byte(&gsP[gsI].v[k]) * gsAmp; }
  gsT = 0;
}
static void gestTick(float dt) {
  if (!gsP) return;
  float dur = pgm_read_word(&gsP[gsI].t) * 0.001f;
  gsT += dt;
  float u = dur > 0 ? min(1.0f, gsT / dur) : 1.0f, e = u * u * (3 - 2 * u);
  for (uint8_t k = 0; k < 6; k++) gsCur[k] = gsFrom[k] + (gsTo[k] - gsFrom[k]) * e;
  if (u >= 1) { if (++gsI >= gsN) { gsP = 0; for (uint8_t k = 0; k < 6; k++) gsCur[k] = 0; } else gestLoad(); }
}
static float tLvl = 0, tEnv = 0, tPh = 0; static uint32_t tT = 0;       // mowa
static float aT = 0, aS = 0;                                            // słuchanie
static float lt = 0, glNext = 2;                                        // czas „Życia” [s], następne spojrzenie
// v0.14 SPOJRZENIA „jak u Disneya”: oczy (aplikacja, EV LOOK) skaczą od razu, głowa rusza po eyeLead,
// kopuła (obrót) jeszcze 0,12 s później i wolniej. Krzywa z małym zamachem i dobiciem (easeInOutBack).
static float gA[4] = {0, 0, 0, 0}, gB[4] = {0, 0, 0, 0};
static float gT0 = -100, gDH = 0.5f, gDB = 0.7f, gLead = 0;
static bool gZero = true;
static float easeBack(float u) {
  if (u <= 0) return 0; if (u >= 1) return 1;
  const float c1 = 0.7f, c2 = c1 * 1.525f;
  if (u < 0.5f) { float x = 2 * u; return x * x * ((c2 + 1) * x - c2) * 0.5f; }
  float x = 2 * u - 2; return (x * x * ((c2 + 1) * x + c2) + 2) * 0.5f;
}
static void glanceEval(float t, float out[4]) {
  float eH = easeBack((t - gT0 - gLead) / gDH), eB = easeBack((t - gT0 - gLead - 0.12f) / gDB);
  for (uint8_t c = 0; c < 3; c++) out[c] = gA[c] + (gB[c] - gA[c]) * eH;
  out[3] = gA[3] + (gB[3] - gA[3]) * eB;
}
static uint16_t rnd = 12345;
static uint32_t stMs = 0;                 // v0.14: zaskoczenie (stuknięcie) – chwila startu
static float stAmp = 1, stHab = 0; static uint32_t stLast = 0;   // v0.16: przyzwyczajanie (kolejne stuknięcia słabiej)
static bool yawOnNow() { return motionYawOn(); }
static void glanceStart(const float to[4]) {
  float cur[4]; glanceEval(lt, cur);
  float dm = 0;
  for (uint8_t c = 0; c < 4; c++) { gA[c] = cur[c]; gB[c] = to[c]; if (c < 3) dm = max(dm, fabs(to[c] - cur[c])); }
  gDH = 0.40f + 0.02f * dm; gDB = 0.60f + 0.012f * fabs(to[3] - cur[3]);
  gLead = S.eyeLead10 * 0.01f; gT0 = lt;
  gZero = to[0] == 0 && to[1] == 0 && to[2] == 0 && to[3] == 0;
  if (S.eyeLead10) {   // oczy w aplikacji idą pierwsze
    bool yo = yawOnNow();
    int x = (int)constrain(yo ? to[3] * 4.0f + to[1] * 3.0f : to[1] * 10.0f, -100.0f, 100.0f);
    int y = (int)constrain(to[0] * 12.0f, -100.0f, 100.0f);
    Serial.print(F("EV LOOK ")); Serial.print(x); Serial.print(' '); Serial.println(y);
  }
}
static float frand() { rnd = rnd * 25173u + 13849u; return (rnd >> 1) / 32767.0f; }   // 0..1

void fxGaze(float x, float y, float c) { gx = constrain(x, -1.0f, 1.0f); gy = constrain(y, -1.0f, 1.0f); gc = constrain(c, -1.0f, 1.0f); gT = millis(); }
void fxMood(float e, float b) { moodE = constrain(e, 0.0f, 1.0f); moodB = constrain(b, 0.0f, 1.0f); }
bool fxGesture(uint8_t n, uint8_t ampPct) {   // v0.16: n = 1..14
  if (n < 1 || n > GEST_COUNT || asleep || emo >= 0 || !motionHomed()) return false;
  gsP = (const GFrame *)pgm_read_ptr(&GEST[n - 1].f); gsN = pgm_read_byte(&GEST[n - 1].n); gsI = 0;
  gsAmp = constrain(ampPct, 10, 200) * 0.01f; gestLoad();
  return true;
}
void fxTalk(uint8_t lvl) { tLvl = constrain(lvl, 0, 100) / 100.0f; tT = millis(); }
void fxAttn(bool on) { aT = on ? 1.0f : 0.0f; }
static uint32_t stillUntil = 0;
static bool manAuto = false, manKeep = false; static uint32_t manT = 0;   // v0.17
void fxStill(uint16_t msHold) { stillUntil = millis() + msHold; }   // v0.13: warstwy wygaszone (pomiar poziomu z IMU)
void fxStop() { stopped = true; manAuto = false; }
void fxResume() { stopped = false; asleep = false; manAuto = false; manKeep = false; }
// v0.17: pozycja z aplikacji (POSE/LOOK) po S.holdSec sekundach płynnie wraca do środka („Życie”); KEEP 1 = trzymaj
void fxManual(bool fromApp) { stopped = false; asleep = false; compWait = true; manAuto = fromApp; manKeep = false; manT = millis(); }   // POSE / LCD: po dojeździe ta pozycja = nowa baza
void fxKeep(bool on) { manKeep = on; if (!on) manT = millis(); }
bool fxKeeping() { return manKeep; }
static void backTask(uint32_t ms) {
  if (!manAuto || manKeep || !S.holdSec || emo >= 0) return;
  if (ms - manT < (uint32_t)S.holdSec * 1000UL) return;
  if (!motionHomed() || motionHomeState() == HS_RUN) { manAuto = false; return; }
  if (!motionTracking() && motionBusy()) return;           // ręczny ruch jeszcze trwa – poczekaj
  manAuto = false;
  Pose c = {0, 0, (float)S.dzBase, 0};
  if (compOn && !compWait) cBase = c;                      // filtr bazy dowiezie głowę łagodnie (~1,3 s)
  else { compWait = true; motionSetPose(c); }
  protoEvent("BACK");
}

static void emoBegin(const Pose& start) {
  buildKeys(start, eBase);
  tau = 0; aRate = 1;
}

static void emoEnd() {
  emo = -1; wow = false; emoWaitHome = false; eStage = 0;
  if (!compOn) motionTrackEnd();
}

void emoPlay(int8_t idx, uint8_t amp) {
  if (idx < 0) { if (emo >= 0 || wow) emoEnd(); return; }
  if (!motionHomed()) { melody(2); return; }
  wow = idx == 100; wowI = 0;
  emo = wow ? pgm_read_byte(&WOW_SEQ[0]) : idx;
  if (emo >= EMO_COUNT) { emo = -1; wow = false; return; }
  eAmp = constrain(amp, 20, 150) / 100.0f;
  stopped = false; asleep = false; manAuto = false; manKeep = false;   // v0.17: emocja kończy „trzymanie” pozycji
  eBase = bestBase();
  emoWaitHome = false; eStage = 0;
  uint8_t prep = (emo == EMO_SEN || emo == EMO_POBUDKA || amp < 100) ? 0 : S.emoHome;   // v0.14: Sen/Pobudka i emocje z rozmowy (amp<100) od razu, bez bazowania
  if (emo == EMO_POBUDKA) protoEvent("WAKE");
  if (prep == 3) prep = imuActive ? 1 : 2;          // auto: z IMU powrót do bazy (aplikacja prostuje), bez IMU szybkie bazowanie
  if (prep == 2) { compOn = false; motionTrackEnd(); motionQuickHome(); eStage = 1; }
  else if (prep == 1) { compOn = false; motionTrackEnd(); motionSetPose(Pose{0, 0, eBase, 0}); eStage = 2; }
  else if (compOn) emoBegin(Pose{mf[0], mf[1], mf[2], mf[3]});   // płynnie z bieżącego ruchu
  else eNeedBegin = true;                                          // kompozytor wystartuje i zacznie emocję
}
void emoPlay(int8_t idx) { emoPlay(idx, 100); }

static void compTask(uint32_t ms) {
  backTask(ms);   // v0.17
  // --- przygotowanie emocji: szybkie bazowanie → dojazd do bazy → emocja
  if (emo >= 0 && eStage == 1) {
    if (motionHomeState() == HS_ERR) { emoEnd(); melody(2); return; }
    if (motionBusy()) return;
    motionSetPose(Pose{0, 0, eBase, 0}); eStage = 2; return;
  }
  if (emo >= 0 && eStage == 2) {
    if (motionBusy()) return;
    eStage = 0; compOn = false; eNeedBegin = true;   // emocja wystartuje z bieżącej pozycji (bazy) poniżej
  }
  bool layers = tEnv > 0.01f || ms - tT < 400 || aS > 0.01f || aT > 0 || ms - gT < 1500;
  bool want = motionHomed() && motionHomeState() != HS_RUN && motorsOn() && !stopped &&
              (emo >= 0 || (!asleep && (S.lifeOn || layers)));
  if (!want) { if (compOn) { compOn = false; motionTrackEnd(); } return; }
  if (!motionTracking() && motionBusy()) { compWait = true; return; }   // ręczny ruch (POSE, LCD, LVL) w toku
  float dt = (ms - tLastTick) * 0.001f; tLastTick = ms;
  if (!compOn || compWait) {
    // start od bieżącej pozycji – bez skoku
    Pose t = motionTarget();
    mf[0] = t.nod; mf[1] = t.tilt; mf[2] = t.dz; mf[3] = t.yaw;
    for (uint8_t c = 0; c < 4; c++) { mv[c] = 0; of[c] = 0; ov[c] = 0; }
    lastP = t; for (uint8_t i = 0; i < 4; i++) lastJ[i] = motionJointTarget(i);
    cBase = compWait ? t : Pose{0, 0, (float)S.dzBase, 0};   // po POSE: nowa baza; inaczej środek
    compOn = true; compWait = false; dt = 1.0f / EMO_HZ;
    if (emo >= 0 && eNeedBegin) emoBegin(t);
    eNeedBegin = false;
  }
  if (dt <= 0) return;
  if (dt > 0.08f) dt = 0.08f;
  lt += dt;
  const float sm = motionSpeedMul();

  // --- GŁÓWNA pozycja: emocja (krzywa) albo baza (filtrowana – płynny dojazd, np. z pozycji snu)
  float flv = fl, frv = fr, adv = 0, full = 0;
  bool emoOn = emo >= 0;
  float mn[4];
  if (emoOn) {
    float rUp = aRate + RATE_UP * dt; if (rUp > 1) rUp = 1;
    full = dt * 1000.0f * sm; adv = full * rUp;
    Pose e = evalKeys(tau + adv, flv, frv);
    mn[0] = e.nod; mn[1] = e.tilt; mn[2] = e.dz; mn[3] = e.yaw;
    for (uint8_t c = 0; c < 4; c++) { mf[c] = mn[c]; mv[c] = 0; }
  } else {
    const float tb[4] = {cBase.nod, cBase.tilt, cBase.dz, cBase.yaw};
    const float w = 3.5f;   // ~1,3 s łagodnego dojazdu
    for (uint8_t c = 0; c < 4; c++) {
      float a = w * w * (tb[c] - mf[c]) - 2 * w * mv[c]; mv[c] += a * dt; mf[c] += mv[c] * dt; mn[c] = mf[c];
    }
  }

  // --- WARSTWY
  float off[4] = {0, 0, 0, 0};   // nod, tilt, dz, yaw
  if (ms - tT > 400) tLvl = 0;
  tEnv += (tLvl - tEnv) * (tLvl > tEnv ? 0.5f : 0.15f);
  float lifeK = S.lifeOn ? S.lifeAmpPct * 0.01f : 0;
  if (emoOn) lifeK *= 0.25f;
  if (tEnv > 0.02f) lifeK *= 0.5f;
  bool faceOn = ms - gT < 1500;
  // v0.16: tempo i siła z suwaków i nastroju (energia: żywszy/spokojniejszy); kołysanie z płynnego szumu
  float tempo = S.lfTempo * 0.01f * (0.7f + 0.6f * moodE), ampE = 0.6f + 0.6f * moodE;
  lp += dt * tempo;
  if (lifeK > 0) {
    float br = S.lfBreath * 0.01f * ampE, sw = S.lfSway * 0.01f * ampE;
    off[2] += lifeK * br * 2.0f * sin(lp * 1.496f) * (0.85f + 0.3f * vnoise(lp * 0.21f + 3.0f));   // oddech: nierówny jak żywy
    off[1] += lifeK * sw * 1.8f * vnoise(lp * 0.33f + 10.0f);
    off[0] += lifeK * sw * 1.2f * vnoise(lp * 0.41f + 50.0f);
  }
  // v0.14: co kilka sekund spojrzenie (oczy → głowa → kopuła); w emocji, przy mowie i twarzy – wraca do środka
  bool glAllow = lifeK > 0 && !emoOn && tEnv < 0.02f && !faceOn && aS < 0.2f;
  if (glAllow && lt > glNext) {
    float gr = lifeK * S.lfGlR * 0.01f, gy2 = lifeK * S.lfYaw * 0.01f;
    float to[4] = {(-4 + 9 * frand()) * gr, (-6 + 12 * frand()) * gr, (-2 + 4 * frand()) * gr, 0};
    if (yawOnNow()) to[3] = (frand() < 0.2f ? (frand() < 0.5f ? -28.0f : 28.0f) : -12 + 24 * frand()) * gy2;
    if (frand() < 0.3f) { to[0] = to[1] = to[2] = to[3] = 0; }   // czasem wraca na środek
    glanceStart(to);
    float gf = max(0.1f, S.lfGlF * 0.01f * (0.8f + 0.6f * moodB));   // znudzony rozgląda się częściej
    glNext = lt + (3 + 5 * frand()) / gf;
  } else if (!glAllow && !gZero) { const float z[4] = {0, 0, 0, 0}; glanceStart(z); glNext = lt + 2 + 3 * frand(); }
  float gl[4]; glanceEval(lt, gl);
  if (tEnv > 0.01f) {   // mowa: kiwanie w rytm głosu, mocniej przy głośniejszym
    tPh += dt * TWO_PI * (1.6f + 1.4f * tEnv);
    off[0] += tEnv * (3.5f * sin(tPh) - 1.0f);
    off[2] += tEnv * 2.0f * sin(tPh * 0.5f);
    off[1] += tEnv * 1.8f * sin(tPh * 0.31f + 0.7f);
  }
  aS += (aT - aS) * min(1.0f, dt * 3.0f);   // słuchanie: przechył jak zaciekawiony pies
  off[1] += aS * 7.0f; off[0] += aS * 3.0f; off[2] += aS * 2.0f;
  if (ms - gT > 1500) { gx *= 0.9f; gy *= 0.9f; }   // twarz zniknęła – wróć powoli
  if (ms - gT > 1500) gc *= 0.9f;
  gsx += (gx - gsx) * min(1.0f, dt * 4.0f); gsy += (gy - gsy) * min(1.0f, dt * 4.0f); gsc += (gc - gsc) * min(1.0f, dt * 1.5f);
  if (yawOnNow()) { off[3] += gsx * 25.0f; off[1] += gsx * 4.0f; } else off[1] += gsx * S.gzRoll;
  // v0.16: góra/dół – kiw + uniesienie (twarz wysoko → głowa w górę), bliskość – wychyla się do człowieka, za blisko – cofa
  off[0] += gsy * S.gzNod;
  off[2] += -gsy * S.gzDz;
  if (S.gzLean) {
    if (gsc > 0.6f) { off[2] -= (gsc - 0.6f) * 20.0f; off[0] -= (gsc - 0.6f) * 8.0f; }
    else { off[2] += gsc * 6.0f; off[0] += max(0.0f, gsc) * 3.0f; }
  }
  if ((int32_t)(ms - stillUntil) < 0) { for (uint8_t c = 0; c < 4; c++) off[c] = 0; }   // STILL: tylko baza
  {
    const float w = 7.0f;   // filtr warstw – wszystkie zmiany miękkie
    for (uint8_t c = 0; c < 4; c++) { float a = w * w * (off[c] - of[c]) - 2 * w * ov[c]; ov[c] += a * dt; of[c] += ov[c] * dt; }
  }
  // v0.14: zaskoczenie – szybkie skulenie (0,1 s) i powolne wyjście; płetwy odskakują
  float stv = 0;
  if (stMs) { float u = (ms - stMs) * 0.001f; stv = u < 0.1f ? u / 0.1f : exp(-(u - 0.1f) * 4.0f); if (u > 2.0f) stMs = 0; }
  stv *= stAmp;
  gestTick(dt);   // v0.16: gest (dodawany, miękki)
  float pz = mn[2] + of[2] + gl[2] - 6.0f * stv + gsCur[2];
  Pose p = {mn[0] + of[0] + gl[0] + 5.0f * stv + gsCur[0], mn[1] + of[1] + gl[1] + gsCur[1], constrain(pz, (float)S.dzLo, (float)S.dzHi), mn[3] + of[3] + gl[3] + (yawOnNow() ? gsCur[3] : 0)};
  // v0.14: płetwy jako ruch wtórny (spojrzenie, mowa, słuchanie, zaskoczenie); w spoczynku stoją → cisza serw
  if (gsP || emoOn || rMode) flHold = false;   // v0.18: gest, emocja i rytm przejmują płetwy
  if ((S.flapLife || gsP) && !emoOn && !rMode && !flapHeld(ms)) {
    float g2[4]; glanceEval(lt - 0.15f, g2);   // płetwa „spóźnia się” za głową
    float hx = yawOnNow() ? g2[3] / 25.0f : g2[1] / 8.0f;
    float fk = S.flapLife ? S.lfFin * 0.01f : 0;
    float lv = FLAP_CLOSED + fk * (max(0.0f, hx) * 16 + tEnv * 14 * (0.6f + 0.4f * sin(tPh)) + aS * 10 + stv * 60) + gsCur[4];
    float rv = FLAP_CLOSED + fk * (max(0.0f, -hx) * 16 + tEnv * 14 * (0.6f + 0.4f * sin(tPh + 1.3f)) + aS * 10 + stv * 60) + gsCur[5];
    lv = constrain(lv, (float)FLAP_CLOSED, (float)FLAP_OPEN_MAX); rv = constrain(rv, (float)FLAP_CLOSED, (float)FLAP_OPEN_MAX);
    lv = (float)lround(lv); rv = (float)lround(rv);
    if (fabs(lv - flT) >= 1 || fabs(rv - frT) >= 1) flapSet(lv, rv, 120);
  }

  // --- kinematyka (~5 ms) + limit prędkości (wszystkie osie proporcjonalnie)
  const float vLim[4] = {EMO_VK * sm, EMO_VK * sm, EMO_VK * sm, EMO_YAWV * sm};
  const float dzLim = EMO_DZV * sm;
  float j[4]; Pose u; bool partial = false;
  if (motionSolveFast(p, j, &u) == 0) {
    float ratio = fabs(u.dz - lastP.dz) / (dzLim * dt);
    for (uint8_t i = 0; i < 4; i++) { float r = fabs(j[i] - lastJ[i]) / (vLim[i] * dt); if (r > ratio) ratio = r; }
    if (ratio > 1.0f) {
      float k = 1.0f / ratio;
      for (uint8_t i = 0; i < 4; i++) j[i] = lastJ[i] + (j[i] - lastJ[i]) * k;
      u.nod = lastP.nod + (u.nod - lastP.nod) * k; u.tilt = lastP.tilt + (u.tilt - lastP.tilt) * k;
      u.dz = lastP.dz + (u.dz - lastP.dz) * k; u.yaw = lastP.yaw + (u.yaw - lastP.yaw) * k;
      adv *= k; partial = true;
    }
    motionTrackAccel(EMO_AK * 1.6f * sm * sm + 200.0f);   // silniki dostają tylko miękkie zmiany prędkości
    motionTrack(j, u, dt);
    for (uint8_t i = 0; i < 4; i++) lastJ[i] = j[i];
    lastP = u;
    if (emoOn && !partial) { fl = flT = flv; fr = frT = frv; }
  } else motionTrack(lastJ, lastP, dt);   // poza zasięgiem – trzymaj
  if (!emoOn) return;
  tau += adv; aRate = full > 0 ? adv / full : 1;

  // --- koniec emocji: płynnie dalej (baza = ostatnia klatka), „Sen” → śpi
  if (tau >= kt[kn - 1] && !partial) {
    if (wow && ++wowI < WOW_LEN) {
      emo = pgm_read_byte(&WOW_SEQ[wowI]);
      eBase = bestBase(); buildKeys(Pose{mf[0], mf[1], mf[2], mf[3]}, eBase); tau = 0;
      return;
    }
    bool sen = emo == EMO_SEN;
    emo = -1; wow = false;
    cBase = Pose{kp[kn - 1][0], kp[kn - 1][1], kp[kn - 1][2], kp[kn - 1][3]};
    if (sen) { asleep = true; compOn = false; motionTrackEnd(); protoEvent("SLEEP"); }
  }
}

// ================================================================ v0.14: zaskoczenie, czujniki, światło, wentylator
void fxStartle() {
  if (asleep) { emoPlay(EMO_POBUDKA); return; }
  if (emo >= 0 || !motionHomed()) return;
  uint32_t now = millis();
  // v0.16: przyzwyczajanie – co kolejne stuknięcie w krótkim czasie reakcja słabsza; po 5 szybkich – zirytowany
  stHab = stHab * exp(-(float)(now - stLast) / 20000.0f) + 1.0f; stLast = now;
  if (stHab > 5.0f) { stHab = 0; protoEvent("ANNOYED"); emoPlay(4, 60); return; }
  stAmp = 1.0f / (1.0f + 0.45f * (stHab - 1.0f));
  stMs = now; if (!stMs) stMs = 1;
  glNext = lt + 0.7f;   // po chwili zaciekawione spojrzenie
}
void fxSleepNow() { if (!asleep && motionHomed()) emoPlay(EMO_SEN); }
void fxWakeNow() { if (asleep) emoPlay(EMO_POBUDKA); }
bool fxAsleep() { return asleep; }

static uint8_t reedIdle = 255; static uint32_t reedT = 0, lastKnock = 0, lastFeed = 0, lastShadow = 0, darkSince = 0, knockOdd = 0;
static bool reedArmed = true, dark = false, sleptDark = false;
static float ldrS = -1, ldrF = -1;
static uint16_t ldrRaw = 0;
void fxSensReport() {
  Serial.print(F("SENS ")); Serial.print(knockLevel()); Serial.print(' '); Serial.print(ldrRaw);
  Serial.print(' '); Serial.print(digitalRead(PIN_AN_TB)); Serial.print(' '); Serial.print(dark ? 1 : 0);
  Serial.print(' '); Serial.println(asleep ? 1 : 0);
}
static void sensTask(uint32_t ms) {   // 20 Hz
  static uint32_t tS = 0; if (ms - tS < 50) return; tS = ms;
  // --- stuknięcie (A8): poziom spoczynkowy uczony przy starcie i gdy długo stoi na innym
  if (ms < 1500) { knockIdle = knockLevel(); knockTake(); return; }
  uint8_t kl = knockLevel();
  if (kl != knockIdle) { if (!knockOdd) knockOdd = ms; else if (ms - knockOdd > 5000) { knockIdle = kl; knockTake(); } } else knockOdd = 0;
  if (knockTake() && (S.sensMask & 1) && ms - lastKnock > 1500) { lastKnock = ms; protoEvent("KNOCK"); fxStartle(); }
  // --- magnes (A10): zmiana względem stanu przy starcie trwająca > 150 ms
  uint8_t rl = digitalRead(PIN_AN_TB);
  if (reedIdle == 255) reedIdle = rl;
  if (rl != reedIdle) {
    if (!reedT) reedT = ms;
    else if (reedArmed && ms - reedT > 150) {
      reedArmed = false;
      if ((S.sensMask & 4) && ms - lastFeed > 5000) {
        lastFeed = ms; protoEvent("FEED");
        if (asleep) emoPlay(EMO_POBUDKA); else if (emo < 0 && motionHomed()) emoPlay(0, 90);   // Radość
      }
    }
  } else { reedT = 0; reedArmed = true; }
  // --- światło (A9): większy odczyt = ciemniej. Wolna średnia (~3 s) i szybka (~0,3 s)
  static uint8_t div = 0; if (++div < 2) return; div = 0;   // 10 Hz
#ifdef SIM_TEST
  extern uint16_t simLdr; ldrRaw = simLdr;   // tylko test w symulatorze
#else
  ldrRaw = analogRead(PIN_AN_T1);
#endif
  if (ldrS < 0) { ldrS = ldrF = ldrRaw; }
  ldrF += (ldrRaw - ldrF) * 0.3f; ldrS += (ldrRaw - ldrS) * 0.03f;
  if (!(S.sensMask & 2)) { dark = false; sleptDark = false; return; }
  if (!dark && ldrS > S.ldrDark4 * 4.0f) { dark = true; darkSince = ms; protoEvent("DARK"); }
  else if (dark && ldrS < S.ldrLight4 * 4.0f) {
    dark = false; protoEvent("BRIGHT");
    if (sleptDark && asleep) emoPlay(EMO_POBUDKA);
    sleptDark = false;
  }
  if (dark && S.autoSleep && !asleep && emo < 0 && motionHomed() && tEnv < 0.01f && aT == 0 && ms - darkSince > 60000UL) {
    sleptDark = true; emoPlay(EMO_SEN);
  }
  // nagły cień (ręka nad robotem) → zaciekawione spojrzenie w górę
  if (!dark && !asleep && emo < 0 && ldrF - ldrS > 120 && ms - lastShadow > 15000 && compOn) {
    lastShadow = ms; protoEvent("SHADOW");
    float to[4] = {-6, 7, 3, 0}; glanceStart(to); glNext = lt + 2.5f;
  }
}

static uint8_t litV[3] = {255, 255, 255}; static float lit[2] = {0, 0};
// ---- v0.17: taśma RGB 12 V – kolory emocji (R HE0, G HE1, B BED)
// kolor na emocję (indeksy jak w presets.h): 0 Radość … 11 Pobudka
static const uint8_t EMO_RGB[12][3] PROGMEM = {
  {255, 150, 0},    // 0 Radość – żółto-pomarańczowy, pulsuje
  {0, 255, 170},    // 1 Ciekawość – turkus, fala
  {255, 255, 255},  // 2 Zdziwienie – biały błysk
  {0, 40, 255},     // 3 Smutek – przygaszony niebieski
  {255, 0, 0},      // 4 Złość – czerwony, migocze
  {90, 0, 200},     // 5 Senność – fiolet
  {0, 255, 60},     // 6 Tak – zielony
  {255, 60, 0},     // 7 Nie – czerwono-pomarańczowy
  {0, 220, 255},    // 8 Cześć – jasny cyjan
  {255, 0, 200},    // 9 Taniec – tęcza (kolor startowy)
  {20, 0, 110},     // 10 Sen – granat
  {255, 140, 40}};  // 11 Pobudka – granat → świt
static float rc[3] = {0, 0.78f, 1}, ri = 0;              // bieżący kolor 0..1 i jasność
static uint8_t mR = 0, mG = 0, mB = 0, mFx = 0;           // kolor ręczny (RGB) i efekt
static bool mOn = false; static uint32_t mUntil = 0;      // mUntil 0 = do odwołania
static uint8_t flR, flG, flB; static uint32_t flT0 = 0; static uint16_t flMs = 0;   // mignięcie (potwierdzenie)
static uint8_t rgbSrc = 0;                                // 0 spokój, 1 emocja, 2 sen, 3 ręczny, 4 mowa, 5 słuchanie, 6 wyłączone
static void hue(float h, float out[3]) {                  // h 0..1 → kolor tęczy
  h -= floor(h); float x = h * 6; uint8_t k = (uint8_t)x; float f = x - k;
  float a[6][3] = {{1, f, 0}, {1 - f, 1, 0}, {0, 1, f}, {0, 1 - f, 1}, {f, 0, 1}, {1, 0, 1 - f}};
  out[0] = a[k % 6][0]; out[1] = a[k % 6][1]; out[2] = a[k % 6][2];
}
void lightRgb(uint8_t r, uint8_t g, uint8_t b, uint8_t fx, int16_t sec) {
  mR = r; mG = g; mB = b; mFx = fx > 4 ? 0 : fx; mOn = true;
  uint16_t s2 = sec < 0 ? S.rgbSec : (uint16_t)sec;
  mUntil = s2 ? millis() + (uint32_t)s2 * 1000UL : 0; if (s2 && !mUntil) mUntil = 1;
}
void lightAuto() { mOn = false; }
void lightFlash(uint8_t r, uint8_t g, uint8_t b, uint16_t ms) { flR = r; flG = g; flB = b; flMs = constrain(ms, 50, 2000); flT0 = millis(); if (!flT0) flT0 = 1; }
void lightReport() {
  // RGB <r> <g> <b> <źródło> <efekt> <pozostało s> <jasność %> <tryb rgb>
  Serial.print(F("RGB ")); Serial.print((int)(rc[0] * 255)); Serial.print(' '); Serial.print((int)(rc[1] * 255)); Serial.print(' '); Serial.print((int)(rc[2] * 255));
  static const char SRC[7][6] PROGMEM = {"CALM", "EMO", "SLEEP", "MAN", "TALK", "LISTN", "OFF"};
  char b[6]; strcpy_P(b, SRC[rgbSrc]); Serial.print(' '); Serial.print(b);
  Serial.print(' '); Serial.print(rgbSrc == 3 ? mFx : (rgbSrc == 1 ? emo : -1));
  long left = (mOn && mUntil) ? ((long)(mUntil - millis()) + 999) / 1000 : (mOn ? -1 : 0);
  Serial.print(' '); Serial.print(left < -1 ? 0 : left);
  Serial.print(' '); Serial.print(S.lightPct); Serial.print(' '); Serial.println(S.rgb12v);
}
static void rgbOut(uint8_t i, float v) {
  static const uint8_t P[3] = {PIN_RGB_R, PIN_RGB_G, PIN_RGB_B};
  v = constrain(v, 0.0f, 1.0f);
  uint8_t pw = (uint8_t)(v * v * 255 + 0.5f);   // korekcja jasności dla oka
  if (pw != litV[i]) { litV[i] = pw; analogWrite(P[i], pw); }
}
static void lightTask(uint32_t ms, float dt) {
  if (mOn && mUntil && (int32_t)(ms - mUntil) >= 0) { mOn = false; protoEvent("RGB AUTO"); }   // ręczny kolor wygasł → emocje
  bool flash = flT0 && ms - flT0 < flMs; if (!flash) flT0 = 0;
  if (!S.lightOn && !mOn && !flash) {
    rgbSrc = 6;
    if (litV[0] != 255) {
      litV[0] = litV[1] = litV[2] = 255; analogWrite(PIN_LIGHT1, 0); analogWrite(PIN_LIGHT2, 0);
      if (S.rgb12v) analogWrite(PIN_RGB_B, 0);
    }
    ri = 0; return;
  }
  float t = ms * 0.001f, tg[2];
  tg[0] = 0.78f + 0.22f * sin(t * 1.496f);            // oddech w rytmie „Życia”
  tg[1] = 0.78f + 0.22f * sin(t * 1.496f - 1.1f);     // strefa 2 z przesunięciem (fala)
  float rate = 6;
  if (asleep) { tg[0] = tg[1] = 0.05f + 0.04f * sin(t * 0.6f); rate = 2; }
  else if (emo >= 0) {
    switch (emo) {
      case 0: case 6: tg[0] = tg[1] = 0.75f + 0.25f * sin(t * 9); rate = 15; break;                   // Radość, Tak
      case 2: tg[0] = tg[1] = 1.0f; rate = 25; break;                                                  // Zdziwienie
      case 3: tg[0] = tg[1] = 0.28f; rate = 1.5f; break;                                               // Smutek
      case 4: tg[0] = tg[1] = sin(t * 31) > 0 ? 1.0f : 0.45f; rate = 40; break;                        // Złość
      case 5: case 10: tg[0] = tg[1] = 0.15f; rate = 1.2f; break;                                      // Senność, Sen
      case 7: case 9: tg[0] = sin(t * 9) > 0 ? 1.0f : 0.3f; tg[1] = 1.3f - tg[0]; rate = 25; break;     // Nie, Taniec – na zmianę
      case 8: tg[0] = 0.6f + 0.4f * sin(t * 6); tg[1] = 0.6f + 0.4f * sin(t * 6 - 1.5f); rate = 15; break;   // Cześć – fala
      case 11: tg[0] = tg[1] = 1.0f; rate = 1.5f; break;                                               // Pobudka – rozjaśnienie
      default: tg[0] = 0.7f + 0.3f * sin(t * 3); tg[1] = 0.7f + 0.3f * sin(t * 3 + 1.6f); rate = 8;    // Ciekawość
    }
  }
  float talk = tEnv * 0.35f * (0.5f + 0.5f * sin(tPh * 2));
  float stv = stMs ? max(0.0f, 1.0f - (ms - stMs) * 0.002f) : 0;
  float amb = 1.0f;
  if ((S.sensMask & 2) && ldrS >= 0) amb = constrain(1.0f - (ldrS - S.ldrLight4 * 4.0f) / 500.0f, 0.35f, 1.0f);   // ciemno → ciszej
  for (uint8_t i = 0; i < 2; i++) lit[i] += (tg[i] - lit[i]) * min(1.0f, dt * rate);
  if (!S.rgb12v) {   // --- 2 strefy jednokolorowe (jak v0.14–0.16)
    rgbSrc = asleep ? 2 : (emo >= 0 ? 1 : 0);
    if (litV[2] != 0) { litV[2] = 0; analogWrite(PIN_RGB_B, 0); }   // po przełączeniu z RGB zgaś kanał B (BED)
    for (uint8_t i = 0; i < 2; i++) rgbOut(i, (lit[i] + talk + stv * 0.6f) * S.lightPct * 0.01f * amb);
    return;
  }
  // --- RGB: kolor docelowy + jasność
  float ct[3], it, crate = 5;
  if (mOn) {
    rgbSrc = 3; ct[0] = mR / 255.0f; ct[1] = mG / 255.0f; ct[2] = mB / 255.0f; crate = 6;
    switch (mFx) {
      case 1: it = 0.55f + 0.45f * sin(t * 1.5f); break;              // oddech
      case 2: it = 0.6f + 0.4f * sin(t * 8); break;                   // puls
      case 3: it = sin(t * 18) > 0 ? 1.0f : 0.1f; crate = 30; break;  // miganie
      case 4: hue(t * 0.12f, ct); it = 1; crate = 30; break;          // tęcza
      default: it = 1;
    }
    it = constrain(it + talk * 0.5f, 0.0f, 1.0f);
  } else if (asleep || emo == 10) {
    rgbSrc = 2; ct[0] = 20 / 255.0f; ct[1] = 0; ct[2] = 110 / 255.0f; it = 0.55f + 0.35f * sin(t * 0.6f); crate = 1.5f;   // granatowy, powolny oddech (lampka nocna)
  } else if (emo >= 0) {
    rgbSrc = 1;
    for (uint8_t k = 0; k < 3; k++) ct[k] = pgm_read_byte(&EMO_RGB[emo][k]) / 255.0f;
    it = lit[0]; crate = 8;
    if (emo == 9) { hue(t * 0.5f, ct); crate = 30; }                                   // Taniec – tęcza
    if (emo == 7) { it = max(lit[0], lit[1]); }
    if (emo == 11 && kn > 1) {                                                         // Pobudka: granat → świt
      float u = constrain(tau / kt[kn - 1], 0.0f, 1.0f);
      ct[0] = (20 + (255 - 20) * u) / 255.0f; ct[1] = (140 * u) / 255.0f; ct[2] = (110 + (40 - 110) * u) / 255.0f;
      it = 0.25f + 0.75f * u; crate = 4;
    }
    if (emo == 2 || emo == 4) crate = 25;
  } else {
    rgbSrc = 0; ct[0] = S.calmR / 255.0f; ct[1] = S.calmG / 255.0f; ct[2] = S.calmB / 255.0f; it = lit[0];
    if (aS > 0.2f) {   // słuchanie: delikatnie przechodzi w zieleń
      float a = constrain((aS - 0.2f) * 1.25f, 0.0f, 0.8f); rgbSrc = 5;
      ct[0] += (0 - ct[0]) * a; ct[1] += (1.0f - ct[1]) * a; ct[2] += (0.35f - ct[2]) * a;
    }
    if (tEnv > 0.05f) rgbSrc = 4;
    it = it + talk;   // mowa: puls z głosem
  }
  float ck = min(1.0f, dt * crate);
  for (uint8_t k = 0; k < 3; k++) rc[k] += (ct[k] - rc[k]) * ck;
  ri += (constrain(it, 0.0f, 1.0f) - ri) * min(1.0f, dt * (mOn ? 20.0f : 30.0f));
  float o[3];
  for (uint8_t k = 0; k < 3; k++) o[k] = rc[k] * ri;
  if (stv > 0) for (uint8_t k = 0; k < 3; k++) o[k] += (1.0f - o[k]) * stv * 0.6f;     // zaskoczenie – biały błysk
  float g = S.lightPct * 0.01f * amb;
  if (flash) {   // potwierdzenie komendy: krótkie mignięcie (narasta i gaśnie)
    float u = (ms - flT0) / (float)flMs, e = u < 0.3f ? u / 0.3f : 1.0f - (u - 0.3f) / 0.7f;
    float fc[3] = {flR / 255.0f, flG / 255.0f, flB / 255.0f};
    for (uint8_t k = 0; k < 3; k++) o[k] += (fc[k] - o[k]) * e;
    g = max(g, 0.6f);
  }
  for (uint8_t k = 0; k < 3; k++) rgbOut(k, o[k] * g);
}

static void fanTask(uint32_t ms) {   // wentylator sterowników: przy zasilonych silnikach + 30 s po wyłączeniu
  static uint32_t tF = 0, lastOn = 0, kick = 0; static bool was = false; static uint8_t cur = 255;
  if (ms - tF < 100) return; tF = ms;
  if (!S.fanPct) { cur = 255; return; }   // 0 = sterowanie ręczne (OUT 3)
  if (motorsOn()) lastOn = ms ? ms : 1;
  bool want = lastOn && ms - lastOn < 30000UL;
  if (want && !was) kick = ms;            // rozruch: 0,4 s pełną mocą
  was = want;
  uint8_t v = !want ? 0 : (ms - kick < 400 ? 100 : S.fanPct);
  if (v != cur) { cur = v; out12Set(3, v); }
}

// ---------------------------------------------------------------- start i pętla
void fxInit() {
  for (uint8_t i = 0; i < 4; i++) { pinMode(OUT_P[i], OUTPUT); analogWrite(OUT_P[i], 0); }
  pinMode(PIN_BEEPER, OUTPUT);
  srvInit(); servoWrite();
  if (S.ledCount) { strip.begin(); strip.updateLength(S.ledCount); strip.clear(); strip.show(); }   // v0.14: bez taśmy nic nie wysyłamy
  tFx = millis();
}
void fxTask() {
  uint32_t ms = millis();
  melodyTask(ms);
  static uint32_t tEmo = 0;
  if (ms - tEmo >= 1000 / EMO_HZ) { tEmo = ms; compTask(ms); }   // v0.12: kompozytor ruchu 25 Hz (emocje, „Życie”, rozmowa, twarz)
  if (ms - tFx >= 1000 / ANIM_HZ) {
    float dt = (ms - tFx) * 0.001f; tFx = ms;
    rhythmTask(dt);
    lightTask(ms, dt);
    float sl = flV * dt, sr = frV * dt;
    if (fabs(flT - fl) <= sl) fl = flT; else fl += flT > fl ? sl : -sl;
    if (fabs(frT - fr) <= sr) fr = frT; else fr += frT > fr ? sr : -sr;
    servoWrite();
  }
  sensTask(ms);
  fanTask(ms);
  bool anim = lm == LM_BREATHE || lm == LM_RAINBOW || lm == LM_SCANNER || lm == LM_EMOTION;
  if ((anim && ms - tLed >= 33) || ledDirty) { tLed = ms; ledDirty = false; ledRender(ms); }
}
