#include "proto.h"
#include "config.h"
#include "hw.h"
#include "motion.h"
#include "fx.h"
#include "ui.h"

/*
  KOMENDY (aplikacja → płyta)                          ODPOWIEDZI
  HELLO                                                IX ROBOTX <wersja>
  HOME                                                 OK  … potem EV HOMED / EV ERR <opis>
  POSE <kiw> <prz> <wys> <obr>                         OK | ERR <kod> <opis>
  LOOK <kiw> <prz>              (wysokość i obrót bez zmian)
  JOG <oś 0-3> <stopnie>        (pojedyncza oś, także bez bazowania)
  EMO <nr> | EMO WOW | EMO STOP
  FLAP <lewa> <prawa> [ms]      (12 = zamknięta … 120 = otwarta, trzyma; FLAP FREE = oddaj Życiu)
  FEND <zamkL> <otwL> <zamkP> <otwP>   krańce płetw: kąt serwa 0..180 (v0.18)
  RYTM 0|1|2                    ręce: wył. / muzyka / mowa (v0.3)
  AUD <0-100>                   głośność chwilowa ~30 Hz (bez odpowiedzi – strumień)
  BEAT [0-100]                  uderzenie rytmu (bez odpowiedzi)
  LED <tryb 0-5> <r> <g> <b> [jasność 0-255]
  OUT <kanał 0-3> <0-100>       (0 grzałka1, 1 grzałka2, 2 stół, 3 wentylator)
  MOTORS 0|1
  STOP                          (hamowanie, silniki zostają zasilone)
  PING                                                 PONG
  STATUS                                               ST <bazowany> <kiw> <prz> <wys> <obr> <k1> <k2> <k3> <obrót> <kL> <kP> <krańcówki> <ruch> <emocja>
  STREAM <Hz>                   (0 = wyłącz; status wysyłany automatycznie)
  BEEP <Hz> <ms>
  SAVE                          (zapis ustawień w EEPROM)
  SPEED <10..200>               skala prędkości/przyspieszenia [%] (tymczasowa, nie zapisuje)
  MOTORHOLD 0|1                 1 = trzymaj silniki zasilone po ruchu
  EMOHOME 0|1                   1 = jedź do pozycji 0 przed każdą emocją
  ESCALE <10..200>              skala amplitudy emocji [%]
  DZLIM <dół> <góra>            limity wysokości [mm] (v0.7)
  DZBASE <mm>                   środek: baza wysokości dla emocji (v0.7)
  MOUNT <deg>                   kąt montażu szyi – obrót kierunków kiwania/przechyłu (v0.7)
  INV <kiw 0|1> <prz 0|1>       odwrócenie kierunku kiwania / przechyłu (v0.7)
  YAWOFS <deg>                  kąt stawu obrotu = "przód" platformy (v0.7)
  YAWZ <zęby>                   zęby wieńca obrotu (domyślnie 80; po zmianie zbazuj ponownie)
  CFG                           CFG <dzLo> <dzHi> <dzBase> <mount> <invN> <invT> <yawOfs> <yawZ>
  --- v0.8: płynne, zsynchronizowane emocje
  ETEMPO <20..200>              tempo emocji [%] (domyślnie 80)
  EVMAX <20..250>               maks. prędkość korby w emocjach [deg/s] (domyślnie 120)
  EDZV <5..150>                 maks. prędkość góra/dół w emocjach [mm/s] (domyślnie 50)
  EYAWV <10..200>               maks. prędkość obrotu w emocjach [deg/s] (domyślnie 60)
  CFG2                          CFG2 <tempo> <vmax> <dzV> <yawV> <skala> <amax>
  --- v0.9
  EAMAX <200..4000>             maks. przyspieszenie korby w emocjach [deg/s²] (domyślnie 900)
  STILL <ms>                    v0.13: na ms (0..5000) głowa stoi w bazie (bez „Życia”) – pomiar IMU, bez odpowiedzi
  LVL <dKiw> <dPrz>             korekta poziomu z IMU: o ile głowa RZECZYWIŚCIE odchyla się od zadanej [deg]
                                odp.: OK LVL | ERR <kod> (7 = w ruchu, 8 = za duży błąd, 9 = brak bazowania)
  SPEED działa teraz także na emocje
  --- v0.10
  QHOME                         szybkie bazowanie (szybko nad krańcówki, wolno dotknąć); bez bazowania = pełne
  EMOPREP 0|1|2                 przed emocją: nic / powrót do bazy / szybkie bazowanie (EMOHOME 0|1 = to samo 0|1)
  YAWON 0|1                     talerz obrotowy zamontowany
  SHELL 0|1                     obudowa założona (limity prześwitu)
  CFG2 … <prep> <yawOn> <shellOn> dopisane na końcu
  --- v0.14
  EV BOOT                       (robot → aplikacja) program właśnie wystartował: trzeba zbazować
  EV LOOK <x> <y>               (robot → aplikacja) spojrzenie −100..100 – oczy idą pierwsze, głowa za nimi
  EV SLEEP | EV WAKE            (robot → aplikacja) zasnął (Sen) / budzi się (Pobudka)
  EV KNOCK | EV FEED | EV DARK | EV BRIGHT | EV SHADOW   zdarzenia czujników
  EV WARN <opis>                np. brak krańcówki obrotu (obrót wyłączony do następnego bazowania)
  YAWINV 0|1                    odwrócenie kierunku obrotu (koło zewnętrzne)
  YAWLIM <30..118>              limit obrotu od przodu [deg]
  FAN <0..100>                  wentylator przy pracy silników (0 = ręcznie)
  LIGHT <0|1> [jasność 0..100]  światło HE0/HE1 sterowane przez robota
  SENSON <maska> [ciemno jasno] czujniki: 1 stuk, 2 światło, 4 magnes; progi = odczyt A9 / 4
  SENS                                                 SENS <stuk> <światło> <magnes> <ciemno> <śpi>
  AUTOSLEEP 0|1                 po zmroku zasypia sam
  EYELEAD <0..400>              oczy prowadzą: opóźnienie głowy [ms] (0 = wył.)
  FLAPLIFE 0|1 | SERVOIDLE 0|1  płetwy żyją | cisza serw w spoczynku
  FTRIM <l> <p>                 (stare) przesuń krańce płetw [deg] −90..90
  FINV <l 0|1> <p 0|1>          odwrócenie płetw
  STARTLE                       zaskoczenie (np. szturchnięcie wykryte w telefonie); v0.16: kolejne słabiej, po 5 szybkich EV ANNOYED + Złość
  --- v0.16
  GAZE <x> <y> [bliskość]       bliskość −100 (daleko) .. 100 (bardzo blisko) – wychylanie do człowieka
  GEST <1..14> [siła %]         gesty: 1 mhm, 2 myśli, 3 wdech, 4 ziewanie, 5 przeciąganie, 6 westchnienie, 7 mucha,
                                8 otrzepanie, 9 równowaga, 10 zawroty, 11 nachylenie, 12 w górę, 13 płetwa, 14 skinienie
                                v0.17: 15 machanie lewą, 16 machanie prawą, 17 trzepot obiema
  MOOD <energia> <nuda>         0..100, nastrój zmienia tempo i siłę „Życia”
  LIFECFG <oddech> <kołysanie> <częstość spojrzeń> <zasięg> <obrót> <płetwy> <tempo>   [%] 0..200
  GZCFG <kiw> <przechył> <unoszenie mm> <wychylanie 0|1>   śledzenie twarzy
  SLEEP | WAKE                  zaśnij / obudź się
  --- v0.17: taśma RGB 12 V (R = HE0, G = HE1, B = BED) i powrót do „Życia”
  RGBMODE 0|1                   0 = 2 strefy jednokolorowe (HE0/HE1), 1 = taśma RGB (domyślnie)
  RGB <r> <g> <b> [efekt] [s]   kolor ręczny 0..255; efekt 0 stały, 1 oddech, 2 puls, 3 miganie, 4 tęcza;
                                s = po ilu sekundach wraca do kolorów emocji (brak = RGBSEC, 0 = do odwołania)
  RGB AUTO                      od razu wróć do kolorów emocji
  RGBQ                                                 RGB <r> <g> <b> <CALM|EMO|SLEEP|MAN|TALK|LISTN|OFF> <efekt|emocja> <pozostało s> <jasność %> <tryb>
  FLASH <r> <g> <b> [ms]        krótkie mignięcie (potwierdzenie komendy głosowej), bez odpowiedzi
  CALM <r> <g> <b>              kolor spokoju (oddech „Życia”)
  RGBSEC <0..255>               domyślny czas koloru ręcznego [s]
  HOLDT <0..255>                po ilu s pozycja z POSE/LOOK wraca do środka (0 = trzyma)
  KEEP 0|1                      1 = trzymaj bieżącą pozycję do następnej komendy („zostań tak”)
  EV BACK                       (robot → aplikacja) pozycja wróciła do środka
  EV RGB AUTO                   (robot → aplikacja) kolor ręczny wygasł, znów kolory emocji
*/

#ifdef SIM_TEST
uint16_t simLdr = 0;
#endif
static char line[64]; static uint8_t len = 0;
static uint32_t lastRx = 0, tStream = 0; static uint16_t streamHz = 0;
static HomeState lastHs = HS_NONE;

bool protoLinked() { return lastRx && millis() - lastRx < 5000; }
void protoEvent(const char* ev) { Serial.print(F("EV ")); Serial.println(ev); }
void protoInit() { Serial.begin(SERIAL_BAUD); Serial.print(F("IX ROBOTX ")); Serial.println(F(FW_VERSION)); protoEvent("BOOT"); }

static void status() {
  Pose p = motionTarget();
  Serial.print(F("ST ")); Serial.print(motionHomed() ? 1 : 0);
  float v[13] = {p.nod, p.tilt, p.dz, p.yaw, motionJointDeg(0), motionJointDeg(1), motionJointDeg(2), motionJointDeg(3), flapL(), flapR()};
  for (uint8_t i = 0; i < 10; i++) { Serial.print(' '); Serial.print(v[i], 1); }
  Serial.print(' '); Serial.print(endstopMask());
  // v0.12: „zajęty” = bazowanie, emocja albo ręczny ruch (spokojne „Życie” nie blokuje aplikacji)
  bool busy = motionHomeState() == HS_RUN || emoCurrent() >= 0 || (!motionTracking() && motionBusy());
  Serial.print(' '); Serial.print(busy ? 1 : 0);
  Serial.print(' '); Serial.println(emoCurrent());
}

// v0.11: „SET k=v k=v …” – wszystkie ustawienia, które pokazuje aplikacja
static void kv(const __FlashStringHelper* k, float v, uint8_t dec = 0) { Serial.print(' '); Serial.print(k); Serial.print('='); Serial.print(v, dec); }
static void sendCfgAll() {
  Serial.print(F("SET"));
  kv(F("spd"), S.speedPct); kv(F("amp"), S.emoScalePct); kv(F("prep"), S.emoHome);
  kv(F("hold"), S.motorHold); kv(F("yawon"), S.yawOn); kv(F("shell"), S.shellOn);
  kv(F("dzlo"), S.dzLo); kv(F("dzhi"), S.dzHi); kv(F("dzb"), S.dzBase);
  kv(F("mnt"), S.mountDeg, 1); kv(F("invn"), S.invNod); kv(F("invt"), S.invTilt);
  kv(F("yofs"), S.yawOfs, 1); kv(F("yawz"), S.yawRingZ); kv(F("car"), S.carrierV7);
  kv(F("imu"), imuActive ? 1 : 0);
  kv(F("hspd"), S.homeSpdPct); kv(F("tmax"), S.tiltMax); kv(F("life"), S.lifeOn); kv(F("lamp"), S.lifeAmpPct);
  // v0.14
  kv(F("yinv"), S.dirInv[3]); kv(F("ylim"), S.yawLim); kv(F("fan"), S.fanPct); kv(F("lit"), S.lightOn); kv(F("lpct"), S.lightPct);
  kv(F("sens"), S.sensMask); kv(F("ldk"), S.ldrDark4); kv(F("ldl"), S.ldrLight4); kv(F("asl"), S.autoSleep);
  kv(F("eyel"), S.eyeLead10 * 10); kv(F("fll"), S.flapLife); kv(F("sid"), S.servoIdle);
  kv(F("ftl"), S.servoTrimL); kv(F("ftr"), S.servoTrimR); kv(F("fil"), S.servoInvL); kv(F("fir"), S.servoInvR);
  kv(F("fcl"), S.fCloseL); kv(F("fol"), S.fOpenL); kv(F("fcr"), S.fCloseR); kv(F("for"), S.fOpenR);   // v0.18
  kv(F("yok"), motionYawOn() ? 1 : 0);
  kv(F("lfb"), S.lfBreath); kv(F("lfs"), S.lfSway); kv(F("lgf"), S.lfGlF); kv(F("lgr"), S.lfGlR); kv(F("lfy"), S.lfYaw); kv(F("lff"), S.lfFin); kv(F("lft"), S.lfTempo);
  kv(F("gzn"), S.gzNod); kv(F("gzr"), S.gzRoll); kv(F("gzd"), S.gzDz); kv(F("gzl"), S.gzLean);
  kv(F("rgbm"), S.rgb12v); kv(F("cr"), S.calmR); kv(F("cg"), S.calmG); kv(F("cb"), S.calmB); kv(F("rgbs"), S.rgbSec); kv(F("holdt"), S.holdSec);   // v0.17
  Serial.println();
}

static void exec(char* s) {
  char* tok[8]; uint8_t n = 0;
  for (char* t = strtok(s, " \t"); t && n < 8; t = strtok(NULL, " \t")) tok[n++] = t;
  if (!n) return;
  const char* c = tok[0];
  auto F_ = [&](uint8_t i) { return i < n ? atof(tok[i]) : 0.0f; };
  if (!strcmp(c, "HELLO")) { Serial.print(F("IX ROBOTX ")); Serial.println(F(FW_VERSION)); return; }
  if (!strcmp(c, "PING")) { Serial.println(F("PONG")); return; }
  if (!strcmp(c, "STATUS")) { status(); return; }
  if (!strcmp(c, "HOME")) { emoPlay(-1); fxResume(); motionHome(); Serial.println(F("OK")); return; }
  if (!strcmp(c, "POSE") || !strcmp(c, "LOOK")) {
    Pose p = motionTarget();
    p.nod = F_(1); p.tilt = F_(2);
    if (c[0] == 'P') { p.dz = constrain(F_(3), (float)S.dzLo, (float)S.dzHi); p.yaw = F_(4); }
    emoPlay(-1); fxManual(true);   // v0.17: z aplikacji – wraca do środka po HOLDT s
    uint8_t r = motionSetPose(p);
    if (r) { Serial.print(F("ERR ")); Serial.print(r); Serial.print(' '); Serial.println(r == 9 ? "BRAK BAZOWANIA" : kinErr(r)); }
    else Serial.println(F("OK"));
    return;
  }
  if (!strcmp(c, "JOG")) { fxStop(); emoPlay(-1); motionJog((uint8_t)F_(1), F_(2)); Serial.println(F("OK")); return; }
  if (!strcmp(c, "EMO")) {
    if (n > 1 && !strcmp(tok[1], "STOP")) { emoPlay(-1); Serial.println(F("OK")); return; }
    if (!motionHomed()) { Serial.println(F("ERR 9 BRAK BAZOWANIA")); return; }   // v0.1 odpowiadało OK mimo braku ruchu
    if (n > 1 && !strcmp(tok[1], "WOW")) emoPlay(100);
    else emoPlay((int8_t)F_(1), n > 2 ? (uint8_t)constrain((int)F_(2), 20, 150) : 100);   // v0.12: EMO n [amplituda %]
    Serial.println(F("OK")); return;
  }
  if (!strcmp(c, "STILL")) { fxStill((uint16_t)constrain((int)F_(1), 0, 5000)); return; }   // v0.13, bez odpowiedzi
  if (!strcmp(c, "AUD")) { flapAudio((uint8_t)F_(1)); return; }
  if (!strcmp(c, "BEAT")) { flapBeat(n > 1 ? (uint8_t)F_(1) : 70); return; }
  if (!strcmp(c, "RYTM")) { flapRhythmMode((uint8_t)F_(1)); Serial.println(F("OK")); return; }
  if (!strcmp(c, "FLAP")) {   // v0.18: FLAP FREE = oddaj „Życiu”; ręcznie pełny zakres 0..180 i trzyma
    if (n > 1 && !strcmp(tok[1], "FREE")) { flapFree(); Serial.println(F("OK")); return; }
    if (n < 3) { Serial.println(F("ERR args")); return; }
    flapManual(F_(1), F_(2), n > 3 ? (uint16_t)F_(3) : 0); Serial.println(F("OK")); return; }
  if (!strcmp(c, "LED")) { ledMode((uint8_t)F_(1)); ledColor(F_(2), F_(3), F_(4)); if (n > 5) ledBright(F_(5)); Serial.println(F("OK")); return; }
  if (!strcmp(c, "OUT")) { out12Set((uint8_t)F_(1), (uint8_t)F_(2)); Serial.println(F("OK")); return; }
  if (!strcmp(c, "MOTORS")) { bool on = n > 1 && (!strcmp(tok[1], "ON") || atof(tok[1]) > 0);   // v0.8: przyjmuje też ON/OFF
    if (!on) emoPlay(-1); motorsEnable(on); Serial.println(F("OK")); return; }
  if (!strcmp(c, "STOP")) { fxStop(); emoPlay(-1); motionStop(); Serial.println(F("OK")); return; }
  if (!strcmp(c, "STREAM")) { streamHz = constrain((int)F_(1), 0, 50); Serial.println(F("OK")); return; }
  if (!strcmp(c, "BEEP")) { beep(F_(1), F_(2)); Serial.println(F("OK")); return; }
  if (!strcmp(c, "SAVE")) { settingsSave(); Serial.println(F("OK")); return; }
  // v0.6
  if (!strcmp(c, "SPEED")) { S.speedPct = (uint8_t)constrain((int)F_(1), 10, 200); motionSpeed(1); settingsTouch(false); Serial.println(F("OK")); return; }
  if (!strcmp(c, "MOTORHOLD")) { S.motorHold = F_(1) > 0 ? 1 : 0; settingsTouch(false); Serial.println(F("OK")); return; }
  if (!strcmp(c, "EMOHOME")) { S.emoHome = F_(1) > 0 ? 1 : 0; settingsTouch(false); Serial.println(F("OK")); return; }
  // v0.10
  if (!strcmp(c, "EMOPREP")) { S.emoHome = (uint8_t)constrain((int)F_(1), 0, 3); settingsTouch(false); Serial.println(F("OK")); return; }
  if (!strcmp(c, "QHOME")) { emoPlay(-1); fxResume(); motionQuickHome(); Serial.println(F("OK")); return; }
  if (!strcmp(c, "YAWON")) { S.yawOn = F_(1) > 0 ? 1 : 0; settingsTouch(false); Serial.println(F("OK")); return; }
  if (!strcmp(c, "SHELL")) { S.shellOn = F_(1) > 0 ? 1 : 0; settingsTouch(false); Serial.println(F("OK")); return; }
  if (!strcmp(c, "ESCALE")) { S.emoScalePct = (uint8_t)constrain(F_(1), 10, 200); settingsTouch(false); Serial.println(F("OK")); return; }
  // v0.7 – kalibracja układu platformy
  if (!strcmp(c, "DZLIM")) { int lo = constrain((int)F_(1), -127, 126), hi = constrain((int)F_(2), -126, 127);
    if (lo >= hi) { Serial.println(F("ERR 1 LO>=HI")); return; }
    S.dzLo = lo; S.dzHi = hi; S.dzBase = constrain((int)S.dzBase, lo, hi); settingsTouch(false); Serial.println(F("OK")); return; }
  if (!strcmp(c, "DZBASE")) { S.dzBase = constrain((int)F_(1), (int)S.dzLo, (int)S.dzHi); settingsTouch(false); Serial.println(F("OK")); return; }
  if (!strcmp(c, "MOUNT")) { S.mountDeg = constrain(F_(1), -359.0f, 359.0f); settingsTouch(false); Serial.println(F("OK")); return; }
  if (!strcmp(c, "INV")) { S.invNod = F_(1) > 0 ? 1 : 0; S.invTilt = F_(2) > 0 ? 1 : 0; settingsTouch(false); Serial.println(F("OK")); return; }
  if (!strcmp(c, "YAWOFS")) { S.yawOfs = constrain(F_(1), -169.0f, 169.0f); settingsTouch(false); Serial.println(F("OK")); return; }
  if (!strcmp(c, "YAWZ")) { S.yawRingZ = (uint8_t)constrain((int)F_(1), 30, 200); settingsTouch(false); Serial.println(F("OK  (zbazuj ponownie)")); return; }
  if (!strcmp(c, "CFG")) { Serial.print(F("CFG ")); Serial.print((int)S.dzLo); Serial.print(' '); Serial.print((int)S.dzHi); Serial.print(' '); Serial.print((int)S.dzBase);
    Serial.print(' '); Serial.print(S.mountDeg, 1); Serial.print(' '); Serial.print(S.invNod); Serial.print(' '); Serial.print(S.invTilt);
    Serial.print(' '); Serial.print(S.yawOfs, 1); Serial.print(' '); Serial.println(S.yawRingZ); return; }
  // v0.8 – płynne emocje
  if (!strcmp(c, "ETEMPO")) { Serial.println(F("OK")); return; }   // v0.11: zastąpione jedną szybkością (SPEED)
  if (!strcmp(c, "EVMAX")) { Serial.println(F("OK")); return; }   // v0.11: zastąpione jedną szybkością (SPEED)
  if (!strcmp(c, "EDZV")) { Serial.println(F("OK")); return; }   // v0.11: zastąpione jedną szybkością (SPEED)
  if (!strcmp(c, "EYAWV")) { Serial.println(F("OK")); return; }   // v0.11: zastąpione jedną szybkością (SPEED)
  if (!strcmp(c, "EAMAX")) { Serial.println(F("OK")); return; }   // v0.11: zastąpione jedną szybkością (SPEED)
  if (!strcmp(c, "LVL")) { uint8_t r = motionLevelFix(F_(1), F_(2));
    if (r) { Serial.print(F("ERR ")); Serial.println(r); } else Serial.println(F("OK LVL")); return; }
  // v0.11: wszystkie ustawienia naraz (aplikacja czyta je z robota – robot jest jedynym źródłem)
  if (!strcmp(c, "GET")) { sendCfgAll(); return; }
  // v0.12 – „Życie”, rozmowa, patrzenie za twarzą, limity
  if (!strcmp(c, "GAZE")) { fxGaze(F_(1) / 100.0f, F_(2) / 100.0f, n > 3 ? F_(3) / 100.0f : 0); return; }          // bez odpowiedzi (wysyłane często)
  if (!strcmp(c, "TALK")) { fxTalk((uint8_t)constrain((int)F_(1), 0, 100)); return; }   // bez odpowiedzi
  if (!strcmp(c, "ATTN")) { fxAttn(F_(1) > 0); Serial.println(F("OK")); return; }
  if (!strcmp(c, "LIFE")) { S.lifeOn = F_(1) > 0 ? 1 : 0; if (S.lifeOn) fxResume(); settingsTouch(false); Serial.println(F("OK")); return; }
  if (!strcmp(c, "LAMP")) { S.lifeAmpPct = (uint8_t)constrain((int)F_(1), 0, 200); settingsTouch(false); Serial.println(F("OK")); return; }
  if (!strcmp(c, "TMAX")) { S.tiltMax = (uint8_t)constrain((int)F_(1), 6, 30); settingsTouch(false); Serial.println(F("OK")); return; }
  if (!strcmp(c, "HSPEED")) { S.homeSpdPct = (uint8_t)constrain((int)F_(1), 20, 200); settingsTouch(false); Serial.println(F("OK")); return; }
  // v0.14
  if (!strcmp(c, "YAWINV")) { S.dirInv[3] = F_(1) > 0 ? 1 : 0; settingsTouch(false); Serial.println(F("OK")); return; }
  if (!strcmp(c, "YAWLIM")) { S.yawLim = (uint8_t)constrain((int)F_(1), 30, 118); settingsTouch(false); Serial.println(F("OK")); return; }
  if (!strcmp(c, "FAN")) { S.fanPct = (uint8_t)constrain((int)F_(1), 0, 100); if (!S.fanPct) out12Set(3, 0); settingsTouch(false); Serial.println(F("OK")); return; }
  if (!strcmp(c, "LIGHT")) { S.lightOn = F_(1) > 0 ? 1 : 0; if (n > 2) S.lightPct = (uint8_t)constrain((int)F_(2), 0, 100); settingsTouch(false); Serial.println(F("OK")); return; }
  if (!strcmp(c, "SENSON")) { S.sensMask = (uint8_t)F_(1) & 7;
    if (n > 3) { int d = constrain((int)F_(2), 2, 255), l = constrain((int)F_(3), 1, 254); if (l < d) { S.ldrDark4 = d; S.ldrLight4 = l; } }
    settingsTouch(false); Serial.println(F("OK")); return; }
  if (!strcmp(c, "SENS")) { fxSensReport(); return; }
#ifdef SIM_TEST
  if (!strcmp(c, "SIMLDR")) { simLdr = (uint16_t)F_(1); return; }
#endif
  if (!strcmp(c, "AUTOSLEEP")) { S.autoSleep = F_(1) > 0 ? 1 : 0; settingsTouch(false); Serial.println(F("OK")); return; }
  if (!strcmp(c, "EYELEAD")) { S.eyeLead10 = (uint8_t)(constrain((int)F_(1), 0, 400) / 10); settingsTouch(false); Serial.println(F("OK")); return; }
  if (!strcmp(c, "FLAPLIFE")) { S.flapLife = F_(1) > 0 ? 1 : 0; settingsTouch(false); Serial.println(F("OK")); return; }
  if (!strcmp(c, "SERVOIDLE")) { S.servoIdle = F_(1) > 0 ? 1 : 0; settingsTouch(false); Serial.println(F("OK")); return; }
  if (!strcmp(c, "FEND") && n > 4) {   // v0.18: krańce płetw – kąt serwa zamknięta / otwarta, lewa i prawa, 0..180
    S.fCloseL = constrain((int)F_(1), 0, 180); S.fOpenL = constrain((int)F_(2), 0, 180);
    S.fCloseR = constrain((int)F_(3), 0, 180); S.fOpenR = constrain((int)F_(4), 0, 180);
    settingsTouch(false); Serial.println(F("OK")); return; }
  if (!strcmp(c, "FTRIM")) {   // stara komenda: przesuwa oba krańce (zakres zostaje)
    int8_t l = (int8_t)constrain((int)F_(1), -FTRIM_MAX, FTRIM_MAX), r = (int8_t)constrain((int)F_(2), -FTRIM_MAX, FTRIM_MAX);
    int dl = l - S.servoTrimL, dr = r - S.servoTrimR; S.servoTrimL = l; S.servoTrimR = r;
    if (S.servoInvL) dl = -dl; if (S.servoInvR) dr = -dr;
    S.fCloseL = constrain(S.fCloseL + dl, 0, 180); S.fOpenL = constrain(S.fOpenL + dl, 0, 180);
    S.fCloseR = constrain(S.fCloseR + dr, 0, 180); S.fOpenR = constrain(S.fOpenR + dr, 0, 180);
    settingsTouch(false); Serial.println(F("OK")); return; }
  if (!strcmp(c, "FINV")) {   // stara komenda: zamiana kierunku = lustrzane krańce
    uint8_t il = F_(1) > 0 ? 1 : 0, ir = F_(2) > 0 ? 1 : 0;
    if (il != S.servoInvL) { S.fCloseL = 180 - S.fCloseL; S.fOpenL = 180 - S.fOpenL; }
    if (ir != S.servoInvR) { S.fCloseR = 180 - S.fCloseR; S.fOpenR = 180 - S.fOpenR; }
    S.servoInvL = il; S.servoInvR = ir; settingsTouch(false); Serial.println(F("OK")); return; }
  // v0.16
  if (!strcmp(c, "GEST")) { if (fxGesture((uint8_t)F_(1), n > 2 ? (uint8_t)F_(2) : 100)) Serial.println(F("OK")); else Serial.println(F("ERR busy")); return; }
  if (!strcmp(c, "MOOD")) { fxMood(F_(1) / 100.0f, F_(2) / 100.0f); return; }   // bez odpowiedzi (co 10 s)
  if (!strcmp(c, "LIFECFG") && n > 7) {
    uint8_t *lf[7] = {&S.lfBreath, &S.lfSway, &S.lfGlF, &S.lfGlR, &S.lfYaw, &S.lfFin, &S.lfTempo};
    for (uint8_t i = 0; i < 7; i++) *lf[i] = (uint8_t)constrain((int)F_(i + 1), 0, 200);
    settingsTouch(false); Serial.println(F("OK")); return; }
  if (!strcmp(c, "GZCFG") && n > 4) {
    S.gzNod = (uint8_t)constrain((int)F_(1), 0, 30); S.gzRoll = (uint8_t)constrain((int)F_(2), 0, 25);
    S.gzDz = (uint8_t)constrain((int)F_(3), 0, 20); S.gzLean = F_(4) > 0 ? 1 : 0;
    settingsTouch(false); Serial.println(F("OK")); return; }
  if (!strcmp(c, "STARTLE")) { fxStartle(); Serial.println(F("OK")); return; }
  if (!strcmp(c, "SLEEP")) { fxSleepNow(); Serial.println(F("OK")); return; }
  if (!strcmp(c, "WAKE")) { fxWakeNow(); Serial.println(F("OK")); return; }
  // v0.17 – taśma RGB, powrót do „Życia”
  if (!strcmp(c, "RGB")) {
    if (n > 1 && !strcmp(tok[1], "AUTO")) { lightAuto(); Serial.println(F("OK")); return; }
    if (n < 4) { Serial.println(F("ERR 1 RGB r g b")); return; }
    lightRgb((uint8_t)constrain((int)F_(1), 0, 255), (uint8_t)constrain((int)F_(2), 0, 255), (uint8_t)constrain((int)F_(3), 0, 255),
             n > 4 ? (uint8_t)constrain((int)F_(4), 0, 4) : 0, n > 5 ? (int16_t)constrain((int)F_(5), 0, 3600) : -1);
    Serial.println(F("OK")); return; }
  if (!strcmp(c, "RGBQ")) { lightReport(); return; }
  if (!strcmp(c, "FLASH")) { lightFlash((uint8_t)constrain((int)F_(1), 0, 255), (uint8_t)constrain((int)F_(2), 0, 255), (uint8_t)constrain((int)F_(3), 0, 255), n > 4 ? (uint16_t)constrain((int)F_(4), 50, 2000) : 300); return; }
  if (!strcmp(c, "RGBMODE")) { S.rgb12v = F_(1) > 0 ? 1 : 0; settingsTouch(false); Serial.println(F("OK")); return; }
  if (!strcmp(c, "CALM") && n > 3) { S.calmR = (uint8_t)constrain((int)F_(1), 0, 255); S.calmG = (uint8_t)constrain((int)F_(2), 0, 255); S.calmB = (uint8_t)constrain((int)F_(3), 0, 255);
    settingsTouch(false); Serial.println(F("OK")); return; }
  if (!strcmp(c, "RGBSEC")) { S.rgbSec = (uint8_t)constrain((int)F_(1), 0, 255); settingsTouch(false); Serial.println(F("OK")); return; }
  if (!strcmp(c, "HOLDT")) { S.holdSec = (uint8_t)constrain((int)F_(1), 0, 255); settingsTouch(false); Serial.println(F("OK")); return; }
  if (!strcmp(c, "KEEP")) { fxKeep(F_(1) > 0); Serial.println(F("OK")); return; }
  if (!strcmp(c, "IMU")) { imuActive = F_(1) > 0; Serial.println(F("OK")); return; }
  if (!strcmp(c, "CFG2")) { Serial.print(F("CFG2 ")); Serial.print(S.emoTempoPct); Serial.print(' '); Serial.print(S.emoVmax);
    Serial.print(' '); Serial.print(S.emoDzVmax); Serial.print(' '); Serial.print(S.emoYawVmax); Serial.print(' '); Serial.print(S.emoScalePct);
    Serial.print(' '); Serial.print(S.emoAmax20 * 20);
    Serial.print(' '); Serial.print(S.emoHome); Serial.print(' '); Serial.print(S.yawOn); Serial.print(' '); Serial.println(S.shellOn); return; }
  Serial.println(F("ERR 0 NIEZNANA KOMENDA"));
}

void protoTask() {
  while (Serial.available()) {
    char ch = Serial.read();
    if (ch == '\r') continue;
    if (ch == '\n') { line[len] = 0; if (len) { lastRx = millis(); exec(line); } len = 0; }
    else if (len < sizeof(line) - 1) line[len++] = toupper(ch);
  }
  HomeState h = motionHomeState();
  if (h != lastHs) {
    if (h == HS_DONE) protoEvent("HOMED");
    if (h == HS_DONE && motionYawWarnTake()) protoEvent("WARN Krancowka obrotu: brak albo ciagle wcisnieta - obrot wylaczony");
    if (h == HS_ERR) { Serial.print(F("EV ERR ")); Serial.println(motionMsg()); }
    lastHs = h;
  }
  if (streamHz && millis() - tStream >= 1000 / streamHz) { tStream = millis(); status(); }
  if (settingsTask()) protoEvent("CFG");     // v0.11: zmiana na LCD → aplikacja odczyta ustawienia (GET)
  if (imuActive && millis() - lastRx > 10000) imuActive = false;   // aplikacja z IMU wysyła „IMU 1” co 2 s
}
