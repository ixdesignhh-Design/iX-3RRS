#include "hw.h"
#include <EEPROM.h>
#include <util/atomic.h>

Axis AX[NAX];
Settings S;
static bool mOn = false;
static const uint8_t STEP_P[NAX] = {PIN_X_STEP, PIN_Y_STEP, PIN_Z_STEP, PIN_E0_STEP, PIN_E1_STEP};
static const uint8_t DIR_P[NAX]  = {PIN_X_DIR,  PIN_Y_DIR,  PIN_Z_DIR,  PIN_E0_DIR,  PIN_E1_DIR};
static const uint8_t EN_P[NAX]   = {PIN_X_EN,   PIN_Y_EN,   PIN_Z_EN,   PIN_E0_EN,   PIN_E1_EN};
static const uint8_t ES_P[4]     = {PIN_ES_C1, PIN_ES_C2, PIN_ES_C3, PIN_ES_YAW};
#define NAX_USED (USE_E1_AXIS ? 5 : 4)

// ---------------------------------------------------------------- ustawienia
// v0.14: nowa mechanika obrotu (koło 112 z. zewnętrzne → kierunek odwrotny), światło/wentylator zamiast taśmy WS2812
static void settingsDefault14() {
  S.yawRingZ = 112; S.dirInv[3] = 1; S.yawLim = 110; S.yawOn = 1;
  S.ledCount = 0; S.rgb12v = 0;              // taśmy WS2812 nie ma – nic nie blokuje przerwań
  S.fanPct = 60; S.lightOn = 1; S.lightPct = 70;
  S.sensMask = 0; S.ldrDark4 = 200; S.ldrLight4 = 160; S.autoSleep = 1;
  S.eyeLead10 = 15; S.flapLife = 1; S.servoIdle = 1;
}
static void settingsDefault16() {
  S.gzNod = 15; S.gzRoll = 10; S.gzDz = 8; S.gzLean = 1;
  S.lfBreath = S.lfSway = S.lfGlF = S.lfGlR = S.lfYaw = S.lfFin = S.lfTempo = 100;
}
// v0.18: krańce płetw z dawnego trymu/odwrócenia (ta sama pozycja co w 0.17 – nic nie skacze po aktualizacji)
static uint8_t srvDeg(int logical, int8_t trim, uint8_t inv) { int v = logical + trim; if (inv) v = 180 - v; return (uint8_t)constrain(v, 0, 180); }
static void settingsDefault18() {
  S.fCloseL = srvDeg(FLAP_CLOSED, S.servoTrimL, S.servoInvL); S.fOpenL = srvDeg(FLAP_OPEN_MAX, S.servoTrimL, S.servoInvL);
  S.fCloseR = srvDeg(FLAP_CLOSED, S.servoTrimR, S.servoInvR); S.fOpenR = srvDeg(FLAP_OPEN_MAX, S.servoTrimR, S.servoInvR);
}
static void settingsDefault17() {
  S.rgb12v = 1;                                 // taśma RGB podłączona: R HE0, G HE1, B BED
  S.calmR = 0; S.calmG = 200; S.calmB = 255;    // cyjan iX
  S.holdSec = 25; S.rgbSec = 60;
}
#define SET_MAGIC 0x1A1D   // v0.7 – kalibracja układu (dzLo/dzHi/dzBase, mount, yawOfs, inv, yawRingZ)
void settingsDefault() {
  memset(&S, 0, sizeof(S));
  S.magic = SET_MAGIC; S.speedPct = 100; S.accelPct = 100; S.sound = 1; S.appLock = 1;
  S.ledCount = 16; S.ledBright = 120; S.sleepMotorsOff = 1;
  S.servoInvR = 1;   // klapki lustrzane
  S.motorHold = 1;   // domyślnie: trzymaj silniki (głowa nie opada)
  S.emoHome = 3;     // v0.11: auto (bez IMU szybkie bazowanie, z IMU powrót do bazy)
  S.emoScalePct = 100; // v0.11: pełna wielkość ruchów
  S.cfgVer = 12;
  S.homeSpdPct = 100; S.tiltMax = 15; S.lifeOn = 1; S.lifeAmpPct = 100;   // v0.12
  S.dzLo = -100; S.dzHi = 100; S.dzBase = 0;   // v0.7: bez limitu, baza w dz=0
  S.invNod = 0; S.invTilt = 0; S.yawRingZ = 80; S.mountDeg = 0; S.yawOfs = 0;
  S.emoTempoPct = 80; S.emoVmax = 120; S.emoDzVmax = 50; S.emoYawVmax = 60;   // v0.8
  S.emoAmax20 = 45;   // v0.9: 900 deg/s²
  S.yawOn = 1; S.shellOn = 0;   // v0.14: obrót kopuły zamontowany (bez krańcówki robot sam go wyłączy przy bazowaniu)
  S.cfgVer = 18; settingsDefault14(); settingsDefault16(); settingsDefault17(); settingsDefault18();
}
void settingsLoad() {
  EEPROM.get(0, S);
  if (S.magic != SET_MAGIC) settingsDefault();
  if (S.ledCount > WS_MAX_LEDS) S.ledCount = WS_MAX_LEDS;
  if (S.carrierV7 > 1) S.carrierV7 = 0;
  if (S.frontOfs < -180 || S.frontOfs > 180) S.frontOfs = 0;
  if (S.emoScalePct < 10 || S.emoScalePct > 200) S.emoScalePct = 70;
  if (S.dzLo >= S.dzHi) { S.dzLo = -100; S.dzHi = 100; }
  if (S.dzBase < S.dzLo || S.dzBase > S.dzHi) S.dzBase = 0;
  if (S.yawRingZ < 30 || S.yawRingZ > 200) S.yawRingZ = 80;
  if (!(S.mountDeg > -360 && S.mountDeg < 360)) S.mountDeg = 0;
  if (!(S.yawOfs > -170 && S.yawOfs < 170)) S.yawOfs = 0;
  // v0.8: nowe pola (po aktualizacji z v0.7 w EEPROM jest tam 0xFF → wartości domyślne)
  if (S.emoTempoPct < 20 || S.emoTempoPct > 200) S.emoTempoPct = 80;
  if (S.emoVmax < 20 || S.emoVmax > 250) S.emoVmax = 120;
  if (S.emoDzVmax < 5 || S.emoDzVmax > 150) S.emoDzVmax = 50;
  if (S.emoYawVmax < 10 || S.emoYawVmax > 200) S.emoYawVmax = 60;
  if (S.emoAmax20 < 10 || S.emoAmax20 > 200) S.emoAmax20 = 45;   // v0.9
  if (S.emoHome > 3) S.emoHome = 3;
  if (S.speedPct < 10 || S.speedPct > 200) S.speedPct = 100;
  // v0.11 migracja: stare wersje miały ostrożne ustawienia i brak przygotowania przed emocją
  if (S.cfgVer < 11 || S.cfgVer > 18) { S.emoHome = 3; S.speedPct = 100; S.emoScalePct = 100; S.cfgVer = 11; }
  if (S.cfgVer == 11) { S.homeSpdPct = 100; S.tiltMax = 15; S.lifeOn = 1; S.lifeAmpPct = 100; S.cfgVer = 12; }   // v0.12
  if (S.cfgVer == 12 || S.cfgVer == 13) { settingsDefault14(); S.cfgVer = 14; }                                  // v0.14
  if (S.cfgVer == 14 || S.cfgVer == 15) { settingsDefault16(); S.cfgVer = 16; settingsSave(); }                 // v0.16
  if (S.cfgVer == 16) { settingsDefault17(); S.cfgVer = 17; settingsSave(); }                                     // v0.17
  if (S.cfgVer == 17) {                                                                                             // v0.18
    if (S.servoTrimL < -30 || S.servoTrimL > 30) S.servoTrimL = 0;
    if (S.servoTrimR < -30 || S.servoTrimR > 30) S.servoTrimR = 0;
    S.servoInvL &= 1; S.servoInvR &= 1;
    settingsDefault18(); S.cfgVer = 18; settingsSave(); }
  if (S.homeSpdPct < 20 || S.homeSpdPct > 200) S.homeSpdPct = 100;
  if (S.tiltMax < 6 || S.tiltMax > 30) S.tiltMax = 15;
  if (S.lifeOn > 1) S.lifeOn = 1;
  if (S.lifeAmpPct > 200) S.lifeAmpPct = 100;
  if (S.yawOn > 1) S.yawOn = 0;
  if (S.shellOn > 1) S.shellOn = 0;
  // v0.14
  if (S.yawLim < 30 || S.yawLim > 118) S.yawLim = 110;
  if (S.fanPct > 100) S.fanPct = 60;
  if (S.lightOn > 1) S.lightOn = 1;
  if (S.lightPct > 100) S.lightPct = 70;
  S.sensMask &= 7;
  if (S.ldrLight4 >= S.ldrDark4) { S.ldrDark4 = 200; S.ldrLight4 = 160; }
  if (S.autoSleep > 1) S.autoSleep = 1;
  if (S.eyeLead10 > 40) S.eyeLead10 = 15;
  if (S.flapLife > 1) S.flapLife = 1;
  if (S.servoIdle > 1) S.servoIdle = 1;
  if (S.servoTrimL < -FTRIM_MAX || S.servoTrimL > FTRIM_MAX) S.servoTrimL = 0;
  if (S.servoTrimR < -FTRIM_MAX || S.servoTrimR > FTRIM_MAX) S.servoTrimR = 0;
  S.servoInvL &= 1; S.servoInvR &= 1;
  if (S.fCloseL > 180) S.fCloseL = 12; if (S.fOpenL > 180) S.fOpenL = 120;     // v0.18
  if (S.fCloseR > 180) S.fCloseR = 168; if (S.fOpenR > 180) S.fOpenR = 60;
  // v0.16
  if (S.gzNod > 30) S.gzNod = 15; if (S.gzRoll > 25) S.gzRoll = 10; if (S.gzDz > 20) S.gzDz = 8; S.gzLean &= 1;
  uint8_t *lf[7] = {&S.lfBreath, &S.lfSway, &S.lfGlF, &S.lfGlR, &S.lfYaw, &S.lfFin, &S.lfTempo};
  for (uint8_t i = 0; i < 7; i++) if (*lf[i] > 200) *lf[i] = 100;
  S.rgb12v &= 1;   // v0.17
}
void settingsSave() { EEPROM.put(0, S); }

bool imuActive = false;
static bool sDirty = false, sLcd = false; static uint32_t sTime = 0;
void settingsTouch(bool fromLcd) { sDirty = true; sTime = millis(); if (fromLcd) sLcd = true; }
bool settingsTask() {
  bool ev = false;
  if (sLcd && millis() - sTime > 300) { sLcd = false; ev = true; }
  if (sDirty && millis() - sTime > 1500) { sDirty = false; settingsSave(); }   // EEPROM.put zapisuje tylko zmienione bajty
  return ev;
}

// ---------------------------------------------------------------- enkoder
static volatile int16_t encCnt = 0;
static volatile uint8_t encState = 0, btnEv = 0, btnStable = 0;
static volatile uint16_t btnTime = 0;
static volatile uint8_t btnLongSent = 0;
static const int8_t QDEC[16] = {0,-1,1,0, 1,0,0,-1, -1,0,0,1, 0,1,-1,0};
static volatile uint8_t *encPa, *encPb, *encPbtn; static uint8_t encMa, encMb, encMbtn;

volatile uint8_t knockIdle = 1;
static volatile uint8_t knockHit = 0;
bool knockTake() { uint8_t k; ATOMIC_BLOCK(ATOMIC_RESTORESTATE) { k = knockHit; knockHit = 0; } return k; }
uint8_t knockLevel() { return (PINK & _BV(0)) ? 1 : 0; }   // A8 = PK0
static inline void pollInputs() {
  if (((PINK & _BV(0)) ? 1 : 0) != knockIdle) knockHit = 1;   // v0.14: stuknięcie (impuls ms) zatrzaśnięte
  uint8_t a = (*encPa & encMa) ? 1 : 0, b = (*encPb & encMb) ? 1 : 0;
  encState = ((encState << 2) | (a << 1) | b) & 0x0F;
  encCnt += QDEC[encState];
  uint8_t down = (*encPbtn & encMbtn) ? 0 : 1;
  if (down) {
    if (btnTime < 60000) btnTime++;
    if (btnTime == 25) btnStable = 1;
    if (btnTime == 800 && !btnLongSent) { btnEv = 2; btnLongSent = 1; }
  } else {
    if (btnStable && !btnLongSent) btnEv = 1;
    btnTime = 0; btnStable = 0; btnLongSent = 0;
  }
}
int16_t encTake() {
  int16_t v; ATOMIC_BLOCK(ATOMIC_RESTORESTATE) { v = encCnt / 4; encCnt -= v * 4; }   // 4 zbocza = 1 ząbek
  return S.encRev ? -v : v;
}
uint8_t btnEvent() { uint8_t e; ATOMIC_BLOCK(ATOMIC_RESTORESTATE) { e = btnEv; btnEv = 0; } return e; }
bool btnDown() { return btnStable; }

// ---------------------------------------------------------------- generator kroków
static volatile uint8_t isrDiv = 0;
// v0.11: przerwanie bez pętli i na 16 bitach. Wcześniej (25 kHz, 32 bity, pętla po osiach) zajmowało
// ponad połowę procesora, przez co kinematyka trwała 27 ms zamiast ~5 ms, a sterowanie spowalniało.
static volatile uint8_t isrHigh = 0;
#define DDA(i) { Axis &x = AX[i]; uint16_t inc = x.inc; if (inc) { uint16_t a = x.acc + inc; \
  if (a < inc) { *x.stepPort |= x.stepMask; nh |= (1 << i); x.pos += x.dir; } x.acc = a; } }
ISR(TIMER1_COMPA_vect) {
  uint8_t h = isrHigh;
  if (h) {   // koniec impulsu STEP z poprzedniego taktu (impuls trwa 80 µs)
    if (h & 1) *AX[0].stepPort &= ~AX[0].stepMask;
    if (h & 2) *AX[1].stepPort &= ~AX[1].stepMask;
    if (h & 4) *AX[2].stepPort &= ~AX[2].stepMask;
    if (h & 8) *AX[3].stepPort &= ~AX[3].stepMask;
  }
  uint8_t nh = 0;
  DDA(0) DDA(1) DDA(2) DDA(3)
  isrHigh = nh;
  if (++isrDiv >= (STEP_ISR_HZ / 1000)) { isrDiv = 0; pollInputs(); }
}

void axisSetRate(uint8_t i, float sps) {
  if (i >= NAX_USED) return;
  if (S.dirInv[i]) sps = -sps;
  int8_t d = sps < 0 ? -1 : 1;
  float a = fabs(sps);
  if (a > STEP_ISR_HZ / 2) a = STEP_ISR_HZ / 2;   // impuls i przerwa po co najmniej 1 takcie
  uint16_t inc = (uint16_t)(a * (65536.0f / STEP_ISR_HZ));
  Axis &x = AX[i];
  ATOMIC_BLOCK(ATOMIC_RESTORESTATE) {
    int8_t phys = S.dirInv[i] ? -d : d;   // pos liczymy w układzie logicznym
    if (x.dir != phys || inc == 0) {
      if (d > 0) *x.dirPort |= x.dirMask; else *x.dirPort &= ~x.dirMask;
    }
    x.dir = phys; x.inc = inc;
  }
}
int32_t axisPos(uint8_t i) { int32_t p; ATOMIC_BLOCK(ATOMIC_RESTORESTATE) { p = AX[i].pos; } return p; }
void axisSetPos(uint8_t i, int32_t p) { ATOMIC_BLOCK(ATOMIC_RESTORESTATE) { AX[i].pos = p; } }

void motorsEnable(bool on) {
  mOn = on;
  for (uint8_t i = 0; i < NAX_USED; i++) digitalWrite(EN_P[i], on ? LOW : HIGH);   // A4988: EN aktywne niskim
  if (!on) for (uint8_t i = 0; i < NAX_USED; i++) axisSetRate(i, 0);
}
bool motorsOn() { return mOn; }

bool endstop(uint8_t idx) {
  bool lv = digitalRead(ES_P[idx]) == ES_PRESSED_LEVEL;
  return S.esInv ? !lv : lv;
}
uint8_t endstopMask() { uint8_t m = 0; for (uint8_t i = 0; i < 4; i++) if (endstop(i)) m |= 1 << i; return m; }

void hwInit() {
  for (uint8_t i = 0; i < NAX; i++) {
    if (i >= NAX_USED) break;
    pinMode(STEP_P[i], OUTPUT); pinMode(DIR_P[i], OUTPUT); pinMode(EN_P[i], OUTPUT);
    digitalWrite(EN_P[i], HIGH); digitalWrite(STEP_P[i], LOW);
    Axis &x = AX[i];
    x.stepPort = portOutputRegister(digitalPinToPort(STEP_P[i])); x.stepMask = digitalPinToBitMask(STEP_P[i]);
    x.dirPort  = portOutputRegister(digitalPinToPort(DIR_P[i]));  x.dirMask  = digitalPinToBitMask(DIR_P[i]);
    // v0.16 NAPRAWA: dir = 0 (nieznany) → pierwsze axisSetRate zawsze ustawia pin DIR. Wcześniej dir = +1 przy pinie
    // DIR w stanie niskim: pierwszy ruch „w górę” po starcie jechał w DÓŁ (np. odjazd od wciśniętych krańcówek → buczenie).
    x.enPin = EN_P[i]; x.pos = 0; x.inc = 0; x.acc = 0; x.dir = 0; x.high = 0;
  }
  for (uint8_t i = 0; i < 4; i++) pinMode(ES_P[i], INPUT_PULLUP);
  pinMode(PIN_AN_T0, INPUT_PULLUP); pinMode(PIN_AN_T1, INPUT); pinMode(PIN_AN_TB, INPUT_PULLUP);   // v0.14: czujniki (rezystory w płycie też podciągają)
  pinMode(PIN_ENC_A, INPUT_PULLUP); pinMode(PIN_ENC_B, INPUT_PULLUP); pinMode(PIN_ENC_BTN, INPUT_PULLUP);
  encPa = portInputRegister(digitalPinToPort(PIN_ENC_A)); encMa = digitalPinToBitMask(PIN_ENC_A);
  encPb = portInputRegister(digitalPinToPort(PIN_ENC_B)); encMb = digitalPinToBitMask(PIN_ENC_B);
  encPbtn = portInputRegister(digitalPinToPort(PIN_ENC_BTN)); encMbtn = digitalPinToBitMask(PIN_ENC_BTN);
  pinMode(PIN_SD_SS, OUTPUT); digitalWrite(PIN_SD_SS, HIGH);
  // Timer1: CTC, preskaler 8 → 2 MHz
  noInterrupts();
  TCCR1A = 0; TCCR1B = 0; TCNT1 = 0;
  OCR1A = (F_CPU / 8 / STEP_ISR_HZ) - 1;
  TCCR1B = _BV(WGM12) | _BV(CS11);
  TIMSK1 |= _BV(OCIE1A);
  interrupts();
}
