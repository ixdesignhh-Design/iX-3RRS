#include "kin.h"
#include "config.h"
#include "hw.h"
#include "limits_shell.h"      // prześwit głowa↔skorupa v5 (zawsze aktywny)
#if __has_include("robot_x_config.h")
#include "robot_x_config.h"   // eksport „ESP32” z modelu 3D – nauczona mapa zasięgu (RX_LIMIT)
#endif

static float Nx[3], Ny[3], Jx[3], Jy[3], H;
static float AXN[3][3];        // oś neutralna gniazda kuli w układzie talerza
static float lastV[3] = {0, 0, 0};
static float cosBall;
static float gCC = 1, gSC = 0;   // cos/sin skrętu c z ostatniego solve

static void rotM(float nod, float tilt, float c, float R[9]) {
  float a = radians(nod), b = radians(tilt);
  float ca = cos(a), sa = sin(a), cb = cos(b), sb = sin(b), cc = cos(c), sc = sin(c);
  float M0 = cb, M1 = 0, M2 = sb, M3 = sa * sb, M4 = ca, M5 = -sa * cb, M6 = -ca * sb, M7 = sa, M8 = ca * cb;
  R[0] = cc * M0 - sc * M3; R[1] = cc * M1 - sc * M4; R[2] = cc * M2 - sc * M5;
  R[3] = sc * M0 + cc * M3; R[4] = sc * M1 + cc * M4; R[5] = sc * M2 + cc * M5;
  R[6] = M6; R[7] = M7; R[8] = M8;
}
// v0.8: macierz nod/tilt liczona raz na rozwiązanie (wcześniej 6 funkcji trygonometrycznych na każde
// wywołanie resid) – IK jest ok. 3x szybsze, co daje płynniejsze emocje na ATmega2560.
static float gM[6];   // używane: M0 M1 M3 M4 macierzy z rotM()
static float gF[9];   // v0.11: pełna macierz nod/tilt (M0..M8) – bez ponownego liczenia sin/cos
static void prepM(float nod, float tilt) {
  float a = radians(nod), b = radians(tilt);
  float ca = cos(a), sa = sin(a), cb = cos(b), sb = sin(b);
  gM[0] = cb; gM[1] = 0; gM[2] = sa * sb; gM[3] = ca; gM[4] = -ca * sb; gM[5] = sa;
  gF[0] = cb; gF[1] = 0; gF[2] = sb; gF[3] = sa * sb; gF[4] = ca; gF[5] = -sa * cb; gF[6] = -ca * sb; gF[7] = sa; gF[8] = ca * cb;
}
static void resid(const float v[3], float F[3]) {
  float cc = cos(v[2]), sc = sin(v[2]);
  float R0 = cc * gM[0] - sc * gM[2], R1 = cc * gM[1] - sc * gM[3];
  float R3 = sc * gM[0] + cc * gM[2], R4 = sc * gM[1] + cc * gM[3];
  for (uint8_t i = 0; i < 3; i++) {
    float px = R0 * Jx[i] + R1 * Jy[i] + v[0], py = R3 * Jx[i] + R4 * Jy[i] + v[1];
    F[i] = -px * Ny[i] + py * Nx[i];     // składowa styczna = 0 (płaszczyzna korby)
  }
}
// v0.11: rozwiązanie DOKŁADNE bez iteracji. Nogi co 120° → suma równań eliminuje x, y:
//   cos(c)·ΣA + sin(c)·ΣB = 0  →  c,  potem x, y wprost (ΣN·Nᵀ = 1,5·I).
// Na ATmega2560 Newton trwał 8–13 ms (co 20 ms w emocji!), to rozwiązanie ok. 1–2 ms.
// UWAGA: przed solve() trzeba wywołać prepM(nod, tilt)
static bool solve(float nod, float tilt, float dz, float v[3]) {
  (void)dz; (void)nod; (void)tilt;
  float A[3], B[3], SA = 0, SB = 0;
  for (uint8_t i = 0; i < 3; i++) {
    float u = gM[0] * Jx[i] + gM[1] * Jy[i], w = gM[2] * Jx[i] + gM[3] * Jy[i];
    A[i] = -u * Ny[i] + w * Nx[i]; B[i] = u * Nx[i] + w * Ny[i];
    SA += A[i]; SB += B[i];
  }
  float n = sqrt(SA * SA + SB * SB);
  if (n < 1e-6f) return false;
  float cc = SB / n, sc = -SA / n;           // rozwiązanie z |c| < 90°
  if (cc < 0) { cc = -cc; sc = -sc; }
  float x = 0, y = 0;
  for (uint8_t i = 0; i < 3; i++) { float r = -(cc * A[i] + sc * B[i]); x += -Ny[i] * r; y += Nx[i] * r; }
  v[0] = x / 1.5f; v[1] = y / 1.5f; v[2] = atan2(sc, cc);
  gCC = cc; gSC = sc;
  return true;
}

// liczy kąty korb; ball[i] = kierunek pręta w układzie talerza (do kontroli przegubu kulowego)
static uint8_t ikCore(float nod, float tilt, float dz, float th[3], float ball[3][3]) {
  float v[3];
  if (!solve(nod, tilt, dz, v)) return 1;
  // R = Rz(c)·M  (cos/sin c z solve, M z prepM – bez trygonometrii)
  float R[9], cc = gCC, sc = gSC;
  R[0] = cc * gF[0] - sc * gF[3]; R[1] = cc * gF[1] - sc * gF[4]; R[2] = cc * gF[2] - sc * gF[5];
  R[3] = sc * gF[0] + cc * gF[3]; R[4] = sc * gF[1] + cc * gF[4]; R[5] = sc * gF[2] + cc * gF[5];
  R[6] = gF[6]; R[7] = gF[7]; R[8] = gF[8];
  for (uint8_t i = 0; i < 3; i++) {
    float px = R[0]*Jx[i] + R[1]*Jy[i] + v[0], py = R[3]*Jx[i] + R[4]*Jy[i] + v[1], pz = R[6]*Jx[i] + R[7]*Jy[i] + H + dz;
    float hx = GEO_D * Nx[i], hy = GEO_D * Ny[i];
    float e = (px - hx) * Nx[i] + (py - hy) * Ny[i], f = pz;
    float g = (e*e + f*f + GEO_CR*GEO_CR - GEO_L*GEO_L) / (2 * GEO_CR), n = sqrt(e*e + f*f);
    if (fabs(g) > n) return 1;
    // v0.11: kąt korby t = φ ± γ bez sin/cos: cos φ = e/n, sin φ = f/n, cos γ = g/n, sin γ = √(1−(g/n)²).
    // Gałąź o mniejszym |t| = ta z większym cos t. Jedno atan2 na nogę.
    float cp = e / n, sp = f / n, cg = g / n, sg = sqrt(max(0.0f, 1.0f - cg * cg));
    float c1 = cp * cg - sp * sg, s1 = sp * cg + cp * sg;   // t = φ + γ
    float c2 = cp * cg + sp * sg, s2 = sp * cg - cp * sg;   // t = φ − γ
    float ct, st;
    if (c1 >= c2) { ct = c1; st = s1; } else { ct = c2; st = s2; }
    float t = atan2(st, ct);
    th[i] = degrees(t);
    if (ball) {
      float qx = hx + GEO_CR * ct * Nx[i], qy = hy + GEO_CR * ct * Ny[i], qz = GEO_CR * st;
      float dx = qx - px, dy = qy - py, dzz = qz - pz, l = sqrt(dx*dx + dy*dy + dzz*dzz);
      dx /= l; dy /= l; dzz /= l;
      // do układu talerza: R^T * d
      ball[i][0] = R[0]*dx + R[3]*dy + R[6]*dzz;
      ball[i][1] = R[1]*dx + R[4]*dy + R[7]*dzz;
      ball[i][2] = R[2]*dx + R[5]*dy + R[8]*dzz;
    }
  }
  return 0;
}

// obrót układu silników względem przodu robota: ustawienie nośnika (v4/v7) + korekta „Przod” z menu
float kinMrot() { return (S.carrierV7 ? GEO_MROT_V7 : GEO_MROT) + S.frontOfs; }

void kinInit() {
  for (uint8_t k = 0; k < 3; k++) lastV[k] = 0;
  for (uint8_t i = 0; i < 3; i++) {
    float a = radians(90.0f + 120.0f * i + kinMrot());
    Nx[i] = cos(a); Ny[i] = sin(a);
    Jx[i] = GEO_RP * Nx[i]; Jy[i] = GEO_RP * Ny[i];
  }
  float dx = GEO_D + GEO_CR - GEO_RP; H = sqrt(GEO_L * GEO_L - dx * dx);
  float th[3]; prepM(0, 0); ikCore(0, 0, 0, th, AXN);
  cosBall = cos(radians(BALL_MAX_DEG));
}

#ifdef RX_LIM_NH
static float mapLimit(float dz, float ang) {
  float fh = (dz - RX_LIM_DZ0) / RX_LIM_DDZ; if (fh < 0) fh = 0; if (fh > RX_LIM_NH - 1) fh = RX_LIM_NH - 1;
  float fd = ang / (360.0f / RX_LIM_ND); while (fd < 0) fd += RX_LIM_ND; while (fd >= RX_LIM_ND) fd -= RX_LIM_ND;
  int h0 = (int)fh, d0 = (int)fd; int h1 = min(h0 + 1, RX_LIM_NH - 1), d1 = (d0 + 1) % RX_LIM_ND;
  float th = fh - h0, td = fd - d0;
  float a = RX_LIMIT[h0][d0] * (1 - td) + RX_LIMIT[h0][d1] * td, b = RX_LIMIT[h1][d0] * (1 - td) + RX_LIMIT[h1][d1] * td;
  return a * (1 - th) + b * th;
}
#endif

float kinShellLimit(float dz, float ang) {
  if (!S.shellOn) return 90.0f;   // v0.10: bez obudowy – brak limitu prześwitu (zostają limity kuli i korby)
  float fh = (dz - RXS_LIM_DZ0) / RXS_LIM_DDZ; if (fh < 0) fh = 0; if (fh > RXS_LIM_NH - 1) fh = RXS_LIM_NH - 1;
  float fd = ang / (360.0f / RXS_LIM_ND); while (fd < 0) fd += RXS_LIM_ND; while (fd >= RXS_LIM_ND) fd -= RXS_LIM_ND;
  int h0 = (int)fh, d0 = (int)fd; int h1 = min(h0 + 1, RXS_LIM_NH - 1), d1 = (d0 + 1) % RXS_LIM_ND;
  float th = fh - h0, td = fd - d0;
#define Q(h, d) (pgm_read_byte(&RXS_LIMIT_Q[h][d]) * 0.25f)
  float a = Q(h0, d0) * (1 - td) + Q(h0, d1) * td, b = Q(h1, d0) * (1 - td) + Q(h1, d1) * td;
#undef Q
  return a * (1 - th) + b * th;
}

uint8_t kinIK(float nod, float tilt, float dz, float th[3]) {
  prepM(nod, tilt);
  static const float cosTiltMax = cos(radians(TILT_MAX_DEG));
  if (gF[4] * gF[0] < cosTiltMax) return 4;   // cos(kiw)·cos(przechył) = cos(całkowitego wychylenia)
  if (S.shellOn && hypot(nod, tilt) > kinShellLimit(dz, degrees(atan2(tilt, nod))) + 0.01f) return 6;   // głowa uderzyłaby w skorupę
#ifdef RX_LIM_NH
  if (hypot(nod, tilt) > mapLimit(dz, degrees(atan2(tilt, nod))) + 0.01f) return 5;
#endif
  float ball[3][3];
  uint8_t r = ikCore(nod, tilt, dz, th, ball);
  if (r) return r;
  for (uint8_t i = 0; i < 3; i++) {
    if (th[i] < K_MIN_DEG || th[i] > K_MAX_DEG) return 2;
    float c = ball[i][0]*AXN[i][0] + ball[i][1]*AXN[i][1] + ball[i][2]*AXN[i][2];
    if (c < cosBall) return 3;
  }
  return 0;
}

float kinSleepDz() {
  static float cached = 1e9f;
  if (cached < 1e8f) return cached;
  float lo = -80, hi = 0, th[3];
  for (uint8_t k = 0; k < 14; k++) { float m = (lo + hi) / 2; if (kinIK(0, 0, m, th) == 0) hi = m; else lo = m; }
  cached = hi + 1.0f;
  return cached;
}

const char* kinErr(uint8_t e) {
  switch (e) {
    case 0: return "OK"; case 1: return "POZA ZASIEGIEM"; case 2: return "LIMIT KORBY"; case 6: return "GLOWA-SKORUPA";
    case 3: return "LIMIT KULI"; case 4: return "ZA DUZE WYCHYLENIE"; default: return "MAPA ZASIEGU";
  }
}
