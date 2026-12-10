#include "motion.h"

static float tgt[NAX];       // cel [kroki] jako float
static float vel[NAX];       // aktualna prędkość [kroki/s]
static float vmaxA[NAX], amaxA[NAX];
static bool homed = false;
static HomeState hs = HS_NONE;
static uint8_t hPhase = 0;
static uint32_t lastUs = 0;
static Pose target = {0, 0, 0, 0};
static char msg[22] = "";
static float spdMul = 1.0f;
// v0.8: synchronizacja i śledzenie trajektorii
static float syncK[NAX];          // skala czasu osi przy POSE (1 = najwolniejsza oś, reszta zwalnia, by skończyć razem)
static bool trk = false;          // tryb śledzenia (emocje)
static float ffv[NAX];            // prędkość z trajektorii [kroki/s]
static float trkT = 0, trkDt = 0.02f;   // czas od ostatniego punktu i planowany odstęp punktów [s]
static float trkA = 0;                   // v0.12: limit przyspieszenia przy płynnym ruchu [deg/s²] (0 = jak zwykle)
static uint32_t hT0 = 0;                 // v0.16: start odjazdu od krańcówek (łagodne ruszanie)
static int8_t hSeq = -1, hSeqAx = -1;    // v0.16: wszystkie 3 wciśnięte → korby po kolei (wyjście z martwego położenia)
static bool yawOk = true;                // v0.14: false = bazowanie nie znalazło krańcówki obrotu → obrót wyłączony do następnego bazowania
static bool yawWarn = false;
bool motionYawOn() { return S.yawOn && yawOk; }
bool motionYawWarnTake() { bool w = yawWarn; yawWarn = false; return w; }
#define TRK_KP     12.0f          // korekta błędu pozycji [1/s]
#define TRK_LATE   0.012f         // ile [s] wolno jechać dalej, gdy następny punkt się spóźnia
#define NAX_USED (USE_E1_AXIS ? 5 : 4)

static inline float spd(uint8_t ax) { return ax == AX_YAW ? YAW_SPD : NECK_SPD; }
static inline float zofs(uint8_t ax) { return S.zeroOfs[ax]; }
float motionJointDeg(uint8_t ax) { return axisPos(ax) / spd(ax) - zofs(ax); }
float motionJointTarget(uint8_t ax) { return tgt[ax] / spd(ax) - zofs(ax); }
static void setJointTarget(uint8_t ax, float deg) { tgt[ax] = (deg + zofs(ax)) * spd(ax); }

static void baseLimits() {
  float sp = S.speedPct / 100.0f * spdMul, ac = S.accelPct / 100.0f;
  for (uint8_t i = 0; i < NAX; i++) {
    bool y = i == AX_YAW;
    vmaxA[i] = (y ? YAW_VMAX : NECK_VMAX) * spd(i) * sp;
    amaxA[i] = (y ? YAW_AMAX : NECK_AMAX) * spd(i) * ac;
  }
}
void motionSpeed(float f) { (void)f; spdMul = 1.0f; baseLimits(); }   // v0.11: jedna szybkość = S.speedPct
float motionSpeedMul() { return S.speedPct / 100.0f; }                 // szybkość robota (ręcznie i w emocjach)

void motionInit() {
  kinInit();
  for (uint8_t i = 0; i < NAX; i++) { tgt[i] = 0; vel[i] = 0; syncK[i] = 1; ffv[i] = 0; }
  baseLimits();
  strcpy(msg, "Nie zbazowano");
  lastUs = micros();
}

bool motionHomed() { return homed; }
HomeState motionHomeState() { return hs; }
const char* motionMsg() { return msg; }
Pose motionTarget() { return target; }

bool motionTracking() { return trk; }
static void syncReset() { for (uint8_t i = 0; i < NAX; i++) syncK[i] = 1; }

bool motionBusy() {
  if (trk) return true;
  for (uint8_t i = 0; i < NAX_USED; i++) if (fabs(vel[i]) > 1 || fabs(tgt[i] - axisPos(i)) > 2) return true;
  return hs == HS_RUN;
}
void motionStop() {
  trk = false; syncReset();
  for (uint8_t i = 0; i < NAX_USED; i++) { tgt[i] = axisPos(i); vel[i] = 0; axisSetRate(i, 0); }
  if (hs == HS_RUN) { hs = HS_ERR; strcpy(msg, "Przerwano"); }
}

// pozycja w układzie PLATFORMY → kąty stawów. soft = przy przekroczeniu limitów zmniejsz wychylenie
// (ten sam kierunek) zamiast odrzucać pozycję – w emocjach głowa nie „czeka” i nie skacze potem.
static uint8_t tryIK(const Pose& p, float f, float ca, float sa, float sN, float sT, float th[3], float& kOut) {
  float n0 = p.nod * sN * f, t0 = p.tilt * sT * f;
  float jn = n0 * ca - t0 * sa, jt = n0 * sa + t0 * ca;   // układ szyi
  float k = 1.0f;
  float mag = S.shellOn ? hypot(jn, jt) : 0;   // v0.11: bez obudowy nie liczymy limitu (oszczędza czas procesora)
  if (mag > 0.01f) {
    float lim = kinShellLimit(p.dz, degrees(atan2(jt, jn)));   // przytnij do prześwitu ze skorupą
    if (mag > lim) { k = lim / mag; jn *= k; jt *= k; }
  }
  kOut = k;
  return kinIK(jn, jt, p.dz, th);
}
// v0.12: MIĘKKA granica wychylenia – do 60% limitu bez zmian, dalej łagodnie „dociska” do limitu (tanh).
// Ruch nigdy nie uderza w granicę, więc mechanika nie jest szarpana ani przeciążana.
static Pose softTilt(const Pose& p) {
  float L = S.tiltMax, m = hypot(p.nod, p.tilt), k0 = 0.6f * L;
  if (m <= k0 || m < 0.01f) return p;
  float r = 0.4f * L, mm = k0 + r * tanh((m - k0) / r);
  Pose q = p; q.nod *= mm / m; q.tilt *= mm / m; return q;
}
static uint8_t solveCore(const Pose& pIn, float j[4], Pose* used, bool soft) {
  Pose p = softTilt(pIn);
  float sN = S.invNod ? -1.0f : 1.0f, sT = S.invTilt ? -1.0f : 1.0f;
  static float cM = 1e9f, ca = 1, sa = 0;   // v0.11: sin/cos montażu tylko przy zmianie
  if (S.mountDeg != cM) { cM = S.mountDeg; float ma = radians(cM); ca = cos(ma); sa = sin(ma); }
  float th[3], k, f = 1.0f; Pose q = p;
  uint8_t r = tryIK(p, 1.0f, ca, sa, sN, sT, th, k);
  if (r && soft) {
    // v0.8: płynnie zmniejsz wychylenie (ten sam kierunek) do granicy zasięgu – bisekcja, bez skoków
    float tk, t3[3];
    if (tryIK(p, 0.0f, ca, sa, sN, sT, th, tk)) return r;   // nawet prosto nie da się (wysokość poza zasięgiem)
    float lo = 0, hi = 1, klo = tk;
    for (uint8_t it = 0; it < 7; it++) {
      float m = (lo + hi) * 0.5f;
      if (tryIK(p, m, ca, sa, sN, sT, t3, tk) == 0) { lo = m; klo = tk; for (uint8_t i = 0; i < 3; i++) th[i] = t3[i]; }
      else hi = m;
    }
    f = lo; k = klo; r = 0;
  }
  if (r) return r;
  q.nod = p.nod * f * k; q.tilt = p.tilt * f * k;
  bool yo = motionYawOn();
  float y = yo ? constrain(p.yaw + S.yawOfs, -YAW_LIM_DEG, YAW_LIM_DEG) : 0;   // obrót względem przodu; v0.14: limit ±yawLim (kable)
  j[0] = th[0]; j[1] = th[1]; j[2] = th[2]; j[3] = y;
  if (used) { *used = q; used->yaw = yo ? y - S.yawOfs : 0; }
  return 0;
}
uint8_t motionSolve(const Pose& p, float j[4], Pose* used) {
  if (!homed) return 9;
  return solveCore(p, j, used, true);
}
// v0.11: bez zmniejszania wychylenia (1 przeliczenie, ~5 ms) – do punktów trajektorii w czasie ruchu
uint8_t motionSolveFast(const Pose& p, float j[4], Pose* used) {
  if (!homed) return 9;
  return solveCore(p, j, used, false);
}

// czas profilu trapezowego na drodze d przy v, a
static float trapTime(float d, float v, float a) {
  if (d <= 0 || v <= 0 || a <= 0) return 0;
  if (d < v * v / a) return 2.0f * sqrt(d / a);
  return d / v + v / a;
}

// v0.8 SYNCHRONIZACJA: każda oś dostaje skalę czasu tak, by wszystkie skończyły ruch razem.
// Prędkość × k i przyspieszenie × k² rozciągają profil w czasie dokładnie 1/k – tor głowy jest prosty.
static void syncFromTargets() {
  float T[4], Tm = 0;
  for (uint8_t i = 0; i < 4; i++) {
    T[i] = trapTime(fabs(tgt[i] - axisPos(i)), vmaxA[i], amaxA[i]);
    if (T[i] > Tm) Tm = T[i];
  }
  for (uint8_t i = 0; i < 4; i++) syncK[i] = Tm > 0.001f ? max(T[i] / Tm, 0.05f) : 1.0f;
}

bool motionReachable(const Pose& p) {   // osiągalna BEZ przycinania (także bez przycięcia do obudowy)
  float j[4]; Pose u;
  if (!homed || solveCore(p, j, &u, false)) return false;
  return fabs(u.nod - p.nod) < 0.05f && fabs(u.tilt - p.tilt) < 0.05f;
}

uint8_t motionSetPose(const Pose& p) {
  if (!homed) return 9;
  float j[4]; Pose q;
  uint8_t r = solveCore(p, j, &q, false);
  if (r) return r;
  if (!motorsOn()) motorsEnable(true);
  trk = false;
  for (uint8_t i = 0; i < 4; i++) setJointTarget(i, j[i]);
  syncFromTargets();
  target = q;
  return 0;
}

void motionTrack(const float j[4], const Pose& p, float dt) {
  if (!homed) return;
  if (!motorsOn()) motorsEnable(true);
  if (dt < 0.005f) dt = 0.005f;
  if (!trk) for (uint8_t i = 0; i < 4; i++) tgt[i] = axisPos(i);   // start śledzenia od rzeczywistej pozycji
  for (uint8_t i = 0; i < 4; i++) ffv[i] = ((j[i] + zofs(i)) * spd(i) - tgt[i]) / dt;
  trkT = 0; trkDt = dt; trk = true; syncReset();
  target = p;
}
void motionTrackAccel(float a) { trkA = a; }
void motionTrackEnd() {
  if (!trk) return;
  trk = false; syncReset();
  for (uint8_t i = 0; i < NAX; i++) ffv[i] = 0;
}

uint8_t motionLevelFix(float dn, float dt) {
  if (!homed) return 9;
  if (hs == HS_RUN || (!trk && motionBusy())) return 7;   // v0.12: także w trakcie spokojnego ruchu „Życia”
  if (fabs(dn) > 12 || fabs(dt) > 12) return 8;          // za duży błąd – raczej zła kalibracja
  Pose q = target, m = target; m.nod += dn; m.tilt += dt;
  float jt[4], jm[4];
  uint8_t r = solveCore(q, jt, 0, false); if (r) return r;
  r = solveCore(m, jm, 0, true); if (r) return r;
  for (uint8_t i = 0; i < 3; i++) {
    int32_t d = (int32_t)lround((jm[i] - jt[i]) * spd(i));
    axisSetPos(i, axisPos(i) + d);                       // licznik = rzeczywista pozycja
  }
  return 0;                                              // follow() dojedzie do zadanej pozycji
}

void motionJog(uint8_t ax, float deg) {
  if (ax >= NAX_USED) return;
  if (ax == AX_YAW && !S.yawOn) return;   // v0.11: talerz obrotowy nie zamontowany
  trk = false; syncReset();
  if (!motorsOn()) motorsEnable(true);
  float nt = motionJointTarget(ax) + deg;
  if (homed) {
    if (ax < 3) nt = constrain(nt, K_MIN_DEG, K_MAX_DEG);
    else nt = constrain(nt, -YAW_LIM_DEG, YAW_LIM_DEG);
  }
  setJointTarget(ax, nt);
}

// ---------------------------------------------------------------- bazowanie
// fazy: 1 odjazd od wciśniętych krańcówek, 2 szybkie szukanie (szyja), 3 odjazd, 4 wolne dojście,
//       5 obrót: szybkie szukanie, 6 odjazd, 7 wolne dojście, 8 ruch do pozycji snu
static int32_t hStart[NAX];
static uint8_t hDone;
void motionHome() {
  motorsEnable(true);
  trk = false; syncReset();
  homed = false; hs = HS_RUN; hPhase = 1; hDone = 0; yawOk = true;
  hT0 = millis(); hSeq = (endstop(0) && endstop(1) && endstop(2)) ? 1 : 0; hSeqAx = -1;
  for (uint8_t i = 0; i < NAX_USED; i++) { hStart[i] = axisPos(i); tgt[i] = axisPos(i); }
  strcpy(msg, "Bazowanie...");
}
static void setVel(uint8_t i, float degps) { vel[i] = degps * spd(i); tgt[i] = axisPos(i); axisSetRate(i, vel[i]); }

// koniec bazowania: jedź do pozycji snu (zsynchronizowanie)
static void finishHome() {
  homed = true; hPhase = 8; strcpy(msg, "Do pozycji snu");
  float th[3]; kinIK(0, 0, kinSleepDz(), th);
  for (uint8_t i = 0; i < 3; i++) setJointTarget(i, th[i]);
  setJointTarget(AX_YAW, 0); target = {0, 0, kinSleepDz(), 0};
  for (uint8_t i = 0; i < NAX_USED; i++) setVel(i, 0);
  for (uint8_t i = 0; i < 3; i++) setJointTarget(i, th[i]);   // setVel nadpisuje cel – ustaw ponownie
  setJointTarget(AX_YAW, 0);
  syncFromTargets();
}

// v0.12: szybkość bazowania (S.homeSpdPct); dojście do krańcówki rośnie wolniej (dokładność zera)
#define HSPD  (S.homeSpdPct * 0.01f)
#define HSLOW (0.5f + 0.5f * S.homeSpdPct * 0.01f)
static void homeTask() {
  switch (hPhase) {
    case 1: {   // jeśli krańcówka już wciśnięta – odjedź w górę
      // v0.15: odjazd ma limit. Krańcówka „ciągle wciśnięta” (brak przewodu przy ustawieniu NC, styk NC zamiast NO)
      // wcześniej blokowała bazowanie na zawsze – obrót kręcił się bez końca, a szyja stała.
      // v0.16: łagodny start (głowa siedzi na krańcówkach – pełna prędkość od razu gubiła kroki i buczała),
      // a gdy wszystkie trzy wciśnięte – korby po kolei (mniej siły niż podnoszenie całej głowy naraz)
      bool any = false;
      int8_t only = -1;
      if (hSeq) {
        if (hSeqAx >= 0 && endstop(hSeqAx)) only = hSeqAx;
        else for (uint8_t i = 0; i < 3; i++) if (endstop(i)) { only = i; break; }
        if (only != hSeqAx) { hSeqAx = only; hT0 = millis(); }
      }
      float vr = min(HOME_FAST * HSPD, 5.0f + 25.0f * (millis() - hT0) * 0.001f);
      for (uint8_t i = 0; i < 3; i++) {
        if (!endstop(i) || (only >= 0 && i != only)) { setVel(i, 0); if (endstop(i)) any = true; continue; }
        if (labs(axisPos(i) - hStart[i]) > HOME_RELEASE_MAX * spd(i)) {
          for (uint8_t k = 0; k < NAX_USED; k++) setVel(k, 0);
          snprintf(msg, sizeof(msg), "K%d stale wcisnieta", i + 1); hs = HS_ERR; hPhase = 0; return;
        }
        setVel(i, vr); any = true;
      }
      if (S.yawOn && yawOk && endstop(3)) {
        if (labs(axisPos(AX_YAW) - hStart[AX_YAW]) > YAW_RELEASE_MAX * YAW_SPD) { setVel(AX_YAW, 0); yawOk = false; yawWarn = true; }   // obrót wyłączony, szyja bazuje dalej
        else { setVel(AX_YAW, HOME_FAST * HSPD); any = true; }
      } else setVel(AX_YAW, 0);
      if (!any) { for (uint8_t i = 0; i < NAX_USED; i++) hStart[i] = axisPos(i); hDone = 0; hPhase = 2; strcpy(msg, "Szukam krancowek"); }
      break; }
    case 2: case 4: {
      float v = hPhase == 2 ? -HOME_FAST * HSPD : -HOME_SLOW * HSLOW;
      for (uint8_t i = 0; i < 3; i++) {
        if (hDone & (1 << i)) continue;
        if (endstop(i)) { setVel(i, 0); hDone |= 1 << i; continue; }
        setVel(i, v);
        if (labs(axisPos(i) - hStart[i]) > HOME_SEARCH_DEG * spd(i)) {
          for (uint8_t k = 0; k < NAX_USED; k++) setVel(k, 0);
          snprintf(msg, sizeof(msg), "Brak krancowki K%d", i + 1); hs = HS_ERR; hPhase = 0; return;
        }
      }
      if ((hDone & 7) == 7) {
        if (hPhase == 2) { hPhase = 3; hDone = 0; for (uint8_t i = 0; i < 3; i++) hStart[i] = axisPos(i); }
        else {
          for (uint8_t i = 0; i < 3; i++) { axisSetPos(i, (int32_t)((HOME_DEG + zofs(i)) * spd(i))); tgt[i] = axisPos(i); }
          if (!S.yawOn || !yawOk) {   // v0.10: talerz nie zamontowany (v0.15: albo krańcówka obrotu ciągle wciśnięta) – obrót = 0
            axisSetPos(AX_YAW, (int32_t)(zofs(AX_YAW) * YAW_SPD)); tgt[AX_YAW] = axisPos(AX_YAW);
            finishHome();
          } else { hPhase = 5; hStart[AX_YAW] = axisPos(AX_YAW); strcpy(msg, "Szukam zera obrotu"); }
        }
      }
      break; }
    case 3: {   // odjazd o HOME_BACKOFF_DEG
      bool all = true;
      for (uint8_t i = 0; i < 3; i++) {
        if (labs(axisPos(i) - hStart[i]) < HOME_BACKOFF_DEG * spd(i)) { setVel(i, HOME_FAST * HSPD); all = false; } else setVel(i, 0);
      }
      if (all) { hPhase = 4; hDone = 0; for (uint8_t i = 0; i < 3; i++) hStart[i] = axisPos(i); strcpy(msg, "Dokladne zero"); }
      break; }
    case 5: case 7: {
      float v = hPhase == 5 ? -HOME_FAST * HSPD : -HOME_SLOW * HSLOW;
      if (endstop(3)) {
        setVel(AX_YAW, 0);
        if (hPhase == 5) { hPhase = 6; hStart[AX_YAW] = axisPos(AX_YAW); }
        else {
          axisSetPos(AX_YAW, (int32_t)((YAW_HOME_DEG + zofs(AX_YAW)) * YAW_SPD)); tgt[AX_YAW] = axisPos(AX_YAW);
          finishHome();
        }
        break;
      }
      setVel(AX_YAW, v);
      if (labs(axisPos(AX_YAW) - hStart[AX_YAW]) > YAW_SEARCH_DEG * YAW_SPD) {
        // v0.14: brak krańcówki obrotu nie blokuje robota – szyja działa, obrót wyłączony do następnego bazowania
        setVel(AX_YAW, 0); yawOk = false; yawWarn = true;
        axisSetPos(AX_YAW, (int32_t)(zofs(AX_YAW) * YAW_SPD)); tgt[AX_YAW] = axisPos(AX_YAW);
        finishHome(); strcpy(msg, "Brak krancowki obr.");
      }
      break; }
    case 6:
      if (labs(axisPos(AX_YAW) - hStart[AX_YAW]) < HOME_BACKOFF_DEG * YAW_SPD) setVel(AX_YAW, HOME_FAST * HSPD);
      else { setVel(AX_YAW, 0); hPhase = 7; }
      break;
    case 8: break;   // dalej działa zwykłe podążanie
  }
}

// ---------------------------------------------------------------- podążanie (profil trapezowy „na żywo”)
static void follow(float dt) {
  if (trk) trkT += dt;
  bool ffOn = trk && trkT <= trkDt + TRK_LATE;
  for (uint8_t i = 0; i < NAX_USED; i++) {
    float aF = amaxA[i];
    if (trk) {
      // v0.8 ŚLEDZENIE: cel przesuwa się płynnie (1 kHz) między punktami trajektorii, silnik dostaje
      // prędkość z trajektorii + małą korektę błędu. Wszystkie osie dochodzą do punktu w tym samym czasie.
      float ff = 0;
      if (ffOn && i < 4) { ff = ffv[i]; tgt[i] += ff * dt; }
      float vd = ff + TRK_KP * (tgt[i] - axisPos(i));
      float vl = vmaxA[i] * 1.2f;
      if (vd > vl) vd = vl; else if (vd < -vl) vd = -vl;
      float dv = (trkA > 0 ? min(aF, trkA * spd(i)) : aF) * dt;   // v0.12: miękkie rampy prędkości między punktami
      if (vd > vel[i] + dv) vel[i] += dv; else if (vd < vel[i] - dv) vel[i] -= dv; else vel[i] = vd;
      axisSetRate(i, vel[i]);
      continue;
    }
    if (i == AX_YAW && !motionYawOn()) { if (vel[i] != 0) { vel[i] = 0; axisSetRate(i, 0); } continue; }   // v0.11: bez talerza obrotu nie liczymy
    float err = tgt[i] - axisPos(i);
    if (vel[i] == 0 && fabs(err) <= 0.5f) continue;   // v0.11: oś stoi w celu – nic do liczenia
    float k = syncK[i];
    float a = aF * k * k, vm = vmaxA[i] * k;
    float vd = 0;
    if (fabs(err) > 0.5f) {
      vd = sqrt(2.0f * a * 0.92f * fabs(err));
      if (vd > vm) vd = vm;
      if (err < 0) vd = -vd;
    }
    // przyspieszanie ze skalą synchronizacji, hamowanie zawsze pełnym przyspieszeniem (bez przestrzału)
    bool slowing = fabs(vd) < fabs(vel[i]) || vd * vel[i] < 0;
    float dv = (slowing ? aF : a) * dt;
    if (vd > vel[i] + dv) vel[i] += dv; else if (vd < vel[i] - dv) vel[i] -= dv; else vel[i] = vd;
    if (fabs(err) <= 0.5f && fabs(vel[i]) < aF * 0.004f) vel[i] = 0;
    axisSetRate(i, vel[i]);
  }
}

// ---------------------------------------------------------------- v0.10 szybkie bazowanie
// 10: szybki, zsynchronizowany zjazd do HOME+QH_ABOVE; 11: wolne dojście do krańcówek i zero; 12: odjazd o QH_UP
#define QH_ABOVE 8.0f
#define QH_SPEED 15.0f
#define QH_UP    4.0f
static void qhScale() {   // v0.12: szybkość bazowania także dla szybkich dojazdów szybkiego bazowania
  float k = constrain(HSPD, 0.2f, 1.2f);
  for (uint8_t i = 0; i < 3; i++) syncK[i] *= k;
}
void motionQuickHome() {
  if (!homed) { motionHome(); return; }
  if (!motorsOn()) motorsEnable(true);
  trk = false;
  for (uint8_t i = 0; i < 3; i++) setJointTarget(i, HOME_DEG + QH_ABOVE);
  syncFromTargets(); qhScale();
  hs = HS_RUN; hPhase = 10; strcpy(msg, "Szybkie bazowanie");
}
static void quickTask(float dt) {
  if (hPhase == 10 || hPhase == 12) {
    follow(dt);
    bool idle = true;
    for (uint8_t i = 0; i < 3; i++) if (fabs(vel[i]) > 1 || fabs(tgt[i] - axisPos(i)) > 2) idle = false;
    if (!idle) return;
    if (hPhase == 12) { syncReset(); hs = HS_DONE; hPhase = 0; strcpy(msg, "Gotowy"); return; }
    // nad krańcówkami: jeśli któraś już wciśnięta, robot zgubił dużo kroków → pełne bazowanie
    for (uint8_t i = 0; i < 3; i++) if (endstop(i)) { motionHome(); return; }
    hPhase = 11; hDone = 0; syncReset();
    for (uint8_t i = 0; i < 3; i++) hStart[i] = axisPos(i);
    return;
  }
  // 11: wolno w dół, każda korba osobno do swojej krańcówki
  for (uint8_t i = 0; i < 3; i++) {
    if (hDone & (1 << i)) continue;
    if (endstop(i)) {
      setVel(i, 0); hDone |= 1 << i;
      axisSetPos(i, (int32_t)((HOME_DEG + zofs(i)) * spd(i))); tgt[i] = axisPos(i);
      continue;
    }
    setVel(i, -QH_SPEED * HSLOW);
    if (labs(axisPos(i) - hStart[i]) > (QH_ABOVE + 10.0f) * spd(i)) { motionHome(); return; }   // nie znalazł – pełne
  }
  if ((hDone & 7) == 7) {
    for (uint8_t i = 0; i < 3; i++) setJointTarget(i, HOME_DEG + QH_UP);   // zejdź z krańcówek
    syncFromTargets(); qhScale(); hPhase = 12;
  }
}

void motionTask() {
  uint32_t now = micros();
  uint32_t d = now - lastUs;
  if (d < 1000000UL / CTRL_HZ) return;
  lastUs = now;
  float dt = d * 1e-6f; if (dt > 0.05f) dt = 0.05f;   // v0.11: pętla jest szybka, ale nie gub czasu przy dłuższym liczeniu
  if (!motorsOn()) return;
  if (hs == HS_RUN && hPhase >= 10) { quickTask(dt); return; }
  if (hs == HS_RUN && hPhase && hPhase < 8) { homeTask(); return; }
  if (hs == HS_RUN && hPhase == 8 && !motionBusy()) { hs = HS_DONE; strcpy(msg, "Gotowy"); }
  follow(dt);
  if (hs == HS_RUN && hPhase == 8) {
    bool idle = true;
    for (uint8_t i = 0; i < NAX_USED; i++) if (fabs(vel[i]) > 1 || fabs(tgt[i] - axisPos(i)) > 2) idle = false;
    if (idle) { hs = HS_DONE; strcpy(msg, "Gotowy"); }
  }
}
