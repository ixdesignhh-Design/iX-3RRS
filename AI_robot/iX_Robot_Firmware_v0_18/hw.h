// Sprzęt: generator kroków (Timer1), krańcówki, enkoder, ustawienia w EEPROM – iX AI Software
#pragma once
#include <Arduino.h>
#include "config.h"

#define NAX 5
enum { AX_C1 = 0, AX_C2, AX_C3, AX_YAW, AX_AUX };

struct Axis {
  volatile uint8_t *stepPort, *dirPort;
  uint8_t stepMask, dirMask, enPin;
  volatile int32_t pos;      // kroki
  volatile uint16_t inc;     // przyrost akumulatora fazy na takt ISR (v0.11: 16 bitów – szybsze przerwanie)
  volatile uint16_t acc;
  volatile int8_t dir;       // +1 / -1
  volatile uint8_t high;     // impuls STEP w toku
};
extern Axis AX[NAX];

struct Settings {
  uint16_t magic;
  uint8_t  dirInv[NAX];      // odwrócenie kierunku osi
  float    zeroOfs[NAX];     // korekta zera [deg]
  uint8_t  speedPct, accelPct;
  uint8_t  encRev, sound;
  uint8_t  ledCount, ledBright;
  int8_t   servoTrimL, servoTrimR;
  uint8_t  servoInvL, servoInvR;
  uint8_t  rgb12v;           // v0.17: 1 = taśma RGB 12 V: R = HE0, G = HE1, B = BED (0 = 2 strefy jednokolorowe HE0/HE1)
  uint8_t  sleepMotorsOff;   // po uśpieniu wyłącz silniki
  uint8_t  esInv;            // odwrócona logika krańcówek
  uint8_t  inv;              // 1 = odwrócony kontrast grafiki na LCD
  uint8_t  appLock;          // 1 = gdy steruje aplikacja, pokrętło nie rusza silnikami
  uint8_t  carrierV7;        // 0 = nośnik jak v4 (GEO_MROT), 1 = obrócony jak v7 (GEO_MROT_V7)
  int16_t  frontOfs;         // dodatkowy obrót kierunku „przodu” (twarzy) [deg], -180..180
  // v0.6
  uint8_t  motorHold;        // 1 = silniki zasilone po ruchu (głowa nie opada)
  uint8_t  emoHome;          // przed emocją: 0 nic, 1 powrót do bazy, 2 szybkie bazowanie, 3 auto (v0.11, domyślnie)
  uint8_t  emoScalePct;      // wielkość ruchów emocji 10..200% (v0.11: domyślnie 100)
  // v0.7 – kalibracja układu platformy
  int8_t   dzLo;             // dolny limit wysokości [mm] (domyślnie -100 = bez limitu)
  int8_t   dzHi;             // górny limit wysokości [mm] (domyślnie 100 = bez limitu)
  int8_t   dzBase;           // środek: baza wysokości dla emocji i powrotu do bazy [mm]
  uint8_t  invNod;           // 1 = odwróć kierunek kiwania
  uint8_t  invTilt;          // 1 = odwróć kierunek przechyłu
  uint8_t  yawRingZ;         // liczba zębów wieńca obrotu (zębnik 15 z.)
  float    mountDeg;         // kąt montażu mechanizmu szyi (obrót kierunków kiwania/przechyłu) [deg]
  float    yawOfs;           // kąt stawu obrotu, który jest "przodem" platformy [deg]
  // v0.8 – płynny silnik emocji (pola dopisane na końcu: stare ustawienia z EEPROM zostają)
  uint8_t  emoTempoPct;      // tempo emocji 20..200 % (domyślnie 80)
  uint8_t  emoVmax;          // maks. prędkość korby w emocjach [deg/s] 20..250 (domyślnie 120)
  uint8_t  emoDzVmax;        // maks. prędkość góra/dół w emocjach [mm/s] 5..150 (domyślnie 50)
  uint8_t  emoYawVmax;       // maks. prędkość obrotu w emocjach [deg/s] 10..200 (domyślnie 60)
  // v0.9
  uint8_t  emoAmax20;        // maks. przyspieszenie korby w emocjach [×20 deg/s²] 10..200 (domyślnie 45 = 900)
  // v0.10
  uint8_t  yawOn;            // 1 = talerz obrotowy zamontowany (bazowanie szuka krańcówki obrotu)
  uint8_t  shellOn;          // 1 = obudowa założona (limity prześwitu głowa–obudowa)
  // v0.11
  uint8_t  cfgVer;           // wersja układu ustawień (migracja przy aktualizacji)
  // v0.12
  uint8_t  homeSpdPct;       // szybkość bazowania 20..200 % (domyślnie 100)
  uint8_t  tiltMax;          // maks. wychylenie głowy [deg] 6..30 (domyślnie 15) – miękka granica
  uint8_t  lifeOn;           // 1 = tryb „Życie” (oddech, spojrzenia) gdy robot nic nie robi
  uint8_t  lifeAmpPct;       // żywość 0..200 % (domyślnie 100)
  // v0.14 (cfgVer 14) – obrót 112 z., światło, wentylator, czujniki, płetwy, oczy prowadzą
  uint8_t  yawLim;           // limit obrotu od przodu [deg] 30..118 (domyślnie 110)
  uint8_t  fanPct;           // wentylator przy pracy silników 0..100 % (0 = ręcznie, domyślnie 60)
  uint8_t  lightOn;          // 1 = światło HE0/HE1 sterowane przez robota (oddech, emocje, mowa)
  uint8_t  lightPct;         // jasność światła 0..100 % (domyślnie 70)
  uint8_t  sensMask;         // czujniki: 1 stuknięcie (A8), 2 światło (A9), 4 magnes (A10); domyślnie 0
  uint8_t  ldrDark4;         // próg „ciemno” (odczyt A9 / 4, większy = ciemniej), domyślnie 200
  uint8_t  ldrLight4;        // próg „jasno” (odczyt A9 / 4), domyślnie 160
  uint8_t  autoSleep;        // 1 = po zmroku zasypia sam, po zapaleniu światła budzi się
  uint8_t  eyeLead10;        // oczy prowadzą: opóźnienie głowy za oczami [×10 ms] 0..40 (0 = wył., domyślnie 15)
  uint8_t  flapLife;         // 1 = płetwy żyją (ruch wtórny: spojrzenia, mowa, zaskoczenie)
  uint8_t  servoIdle;        // 1 = serwo w spoczynku bez impulsów (cisza)
  // v0.16 (cfgVer 16) – śledzenie twarzy i suwaki „Życia”
  uint8_t  gzNod;            // twarz góra/dół → kiw [deg] (domyślnie 15)
  uint8_t  gzRoll;           // twarz w bok → przechył bez obrotu [deg] (10)
  uint8_t  gzDz;             // twarz góra/dół → unoszenie [mm] (8)
  uint8_t  gzLean;           // 1 = wychyla się do człowieka (wielkość twarzy = odległość)
  uint8_t  lfBreath, lfSway, lfGlF, lfGlR, lfYaw, lfFin, lfTempo;   // oddech, kołysanie, częstość i zasięg spojrzeń, obrót, płetwy, tempo [%] (100)
  // v0.17 (cfgVer 17) – taśma RGB 12 V, powrót do „Życia”
  uint8_t  calmR, calmG, calmB;   // kolor spokoju (oddech „Życia”), domyślnie cyjan iX 0,200,255
  uint8_t  holdSec;          // po tylu s pozycja z aplikacji (POSE/LOOK) wraca do środka; 0 = trzyma (domyślnie 25)
  uint8_t  rgbSec;           // domyślny czas koloru ustawionego ręcznie [s] (RGB bez czasu), 0 = do odwołania (60)
  // v0.18 (cfgVer 18) – krańce płetw: kąt serwa [0..180] dla „zamknięta” i „otwarta” (zastępują trym i odwrócenie)
  uint8_t  fCloseL, fOpenL, fCloseR, fOpenR;
};
extern Settings S;
void settingsLoad();
void settingsSave();
// v0.11: ustawienia mieszkają w robocie. Każda zmiana (aplikacja albo LCD) → zapis do EEPROM po chwili.
void settingsTouch(bool fromLcd);   // oznacz zmianę; fromLcd = powiadom aplikację (EV CFG)
bool settingsTask();                // wywołuj w pętli; true = trzeba wysłać EV CFG
extern bool imuActive;              // aplikacja z czujnikiem IMU w goglach prostuje głowę (tylko w pamięci RAM)
void settingsDefault();

void hwInit();
void axisSetRate(uint8_t i, float stepsPerSec);   // znak = kierunek
int32_t axisPos(uint8_t i);
void axisSetPos(uint8_t i, int32_t p);
void motorsEnable(bool on);
bool motorsOn();

// krańcówki: 0..3 = C1, C2, C3, YAW
bool endstop(uint8_t idx);
// v0.14: czujnik stuknięcia na A8 (zatrzaskiwany w przerwaniu 1 kHz – krótki impuls nie ucieka)
extern volatile uint8_t knockIdle;   // poziom spoczynkowy (0/1), uczony w fx.cpp
bool knockTake();                    // true = było stuknięcie od ostatniego odczytu
uint8_t knockLevel();
uint8_t endstopMask();

// enkoder i przycisk (odczytywane w przerwaniu co 1 ms)
int16_t encTake();          // zwraca i zeruje licznik ząbków
uint8_t btnEvent();         // 0 brak, 1 klik, 2 długie przytrzymanie
bool btnDown();
