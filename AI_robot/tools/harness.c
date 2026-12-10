// Test firmware Robot X w simavr: wirtualne silniki (liczenie kroków), krańcówki, UART ze skryptem,
// pomiary: najdłuższy impuls STEP (= blokada przerwań), impulsy serw, PWM świateł/wentylatora, PING→PONG.
// użycie: harness fw.elf skrypt.txt czas_ms [noyaw]
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <simavr/sim_avr.h>
#include <simavr/sim_elf.h>
#include <simavr/avr_uart.h>
#include <simavr/avr_ioport.h>
#include <simavr/sim_time.h>
#include <simavr/avr_adc.h>

static avr_t *avr;
static double tms() { return avr->cycle / 16000.0; }

// ---------------- UART
static char lineb[512]; static int ln = 0; static double pingT = -1, pingMax = 0; static int quiet = 0;
static void uart_out(struct avr_irq_t *irq, uint32_t v, void *p) {
  char c = (char)v;
  if (c == '\n') {
    lineb[ln] = 0;
    if (!strcmp(lineb, "PONG") && pingT >= 0) { double l = tms() - pingT; if (l > pingMax) pingMax = l; pingT = -1; }
    else if (!quiet || strncmp(lineb, "ST ", 3)) printf("[%8.1f] < %s\n", tms(), lineb);
    ln = 0;
  } else if (c != '\r' && ln < 510) lineb[ln++] = c;
}

// ---------------- silniki: 0..2 korby, 3 obrót
typedef struct { char port; int bit; } PinR;
static PinR STEP[4] = {{'A',3},{'C',6},{'C',0},{'L',6}};
static PinR DIR[4]  = {{'A',1},{'C',4},{'G',2},{'L',4}};
static PinR ES[4]   = {{'A',0},{'A',4},{'C',7},{'A',2}};
static int dirLv[4]; static long steps[4]; static double stepHighT[4]; static double maxHigh = 0; static int maxHighAx = -1;
static double physDeg[4] = {-20, -20, -20, 30};
static const double NECK_SPD = 3200.0 / 360.0; static double YAW_SPD;
static int noyaw = 0, yawstuck = 0; static int esState[4] = {-1, -1, -1, -1};
static avr_irq_t *esIrq[4]; static int esDirty = 0;
static void upd_es(int i) {
  int pressed = i < 3 ? physDeg[i] <= -60.0 : (yawstuck || (!noyaw && physDeg[3] <= -118.0));
  int lv = pressed ? 0 : 1;
  if (lv != esState[i]) {
    esState[i] = lv;
    // simavr emuluje podciąganie – pin sterowany z zewnątrz trzeba zgłosić (inaczej zapis PORTx go nadpisze)
    uint8_t mask = 0, val = 0;
    for (int k = 0; k < 4; k++) if (ES[k].port == ES[i].port) { mask |= 1 << ES[k].bit; if (esState[k] != 0) val |= 1 << ES[k].bit; }
    avr_ioport_external_t e = {.name = ES[i].port, .mask = mask, .value = val};
    avr_ioctl(avr, AVR_IOCTL_IOPORT_SET_EXTERNAL(ES[i].port), &e);
    avr_raise_irq(esIrq[i], lv);
  }
}
static void step_cb(struct avr_irq_t *irq, uint32_t v, void *p) {
  int i = (int)(long)p;
  if (v) { stepHighT[i] = tms();
    int d = dirLv[i] ? 1 : -1;
    if (i == 3) d = -d;   // koło obrotu zewnętrzne: firmware ma dirInv[3] = 1
    steps[i] += d;
    physDeg[i] += d / (i < 3 ? NECK_SPD : YAW_SPD);
    esDirty = 1;   // krańcówkę ustawiamy poza zapisem portu (inaczej simavr nadpisze pin)
  } else { double w = tms() - stepHighT[i]; if (w > maxHigh) { maxHigh = w; maxHighAx = i; } }
}
static void dir_cb(struct avr_irq_t *irq, uint32_t v, void *p) { dirLv[(int)(long)p] = v; }

// ---------------- serwa (PC5 lewa, PA6 prawa)
static double srvRise[2], srvW[2]; static long srvCnt[2];
static void srv_cb(struct avr_irq_t *irq, uint32_t v, void *p) {
  int i = (int)(long)p;
  if (v) srvRise[i] = tms(); else { srvW[i] = (tms() - srvRise[i]) * 1000.0; srvCnt[i]++; }
}

static uint8_t kVal = 0x05;   // PK0 stuk, PK2 magnes – wysoko
static void setK(int bit, int lv) {
  if (lv) kVal |= 1 << bit; else kVal &= ~(1 << bit);
  avr_ioport_external_t e = {.name = 'K', .mask = 0x05, .value = kVal};
  avr_ioctl(avr, AVR_IOCTL_IOPORT_SET_EXTERNAL('K'), &e);
  avr_raise_irq(avr_io_getirq(avr, AVR_IOCTL_IOPORT_GETIRQ('K'), bit), lv);
}
int main(int argc, char **argv) {
  if (argc < 4) { fprintf(stderr, "harness fw.elf script ms [noyaw] [yawz]\n"); return 1; }
  elf_firmware_t fw; memset(&fw, 0, sizeof(fw));
  if (elf_read_firmware(argv[1], &fw)) { fprintf(stderr, "elf?\n"); return 1; }
  noyaw = argc > 4 && !strcmp(argv[4], "noyaw"); yawstuck = argc > 4 && !strcmp(argv[4], "yawstuck");
  int yawz = argc > 5 ? atoi(argv[5]) : 112;
  YAW_SPD = NECK_SPD * yawz / 15.0;
  avr = avr_make_mcu_by_name("atmega2560"); avr_init(avr); avr->frequency = 16000000; avr->avcc = 5000; avr->aref = 5000; avr->vcc = 5000;
  avr_load_firmware(avr, &fw);
  uint32_t f = 0; avr_ioctl(avr, AVR_IOCTL_UART_GET_FLAGS('0'), &f); f &= ~AVR_UART_FLAG_STDIO; avr_ioctl(avr, AVR_IOCTL_UART_SET_FLAGS('0'), &f);
  avr_irq_register_notify(avr_io_getirq(avr, AVR_IOCTL_UART_GETIRQ('0'), UART_IRQ_OUTPUT), uart_out, 0);
  avr_irq_t *uin = avr_io_getirq(avr, AVR_IOCTL_UART_GETIRQ('0'), UART_IRQ_INPUT);
  for (int i = 0; i < 4; i++) {
    avr_irq_register_notify(avr_io_getirq(avr, AVR_IOCTL_IOPORT_GETIRQ(STEP[i].port), STEP[i].bit), step_cb, (void*)(long)i);
    avr_irq_register_notify(avr_io_getirq(avr, AVR_IOCTL_IOPORT_GETIRQ(DIR[i].port), DIR[i].bit), dir_cb, (void*)(long)i);
    esIrq[i] = avr_io_getirq(avr, AVR_IOCTL_IOPORT_GETIRQ(ES[i].port), ES[i].bit);
  }
  avr_irq_register_notify(avr_io_getirq(avr, AVR_IOCTL_IOPORT_GETIRQ('C'), 5), srv_cb, (void*)0);
  avr_irq_register_notify(avr_io_getirq(avr, AVR_IOCTL_IOPORT_GETIRQ('A'), 6), srv_cb, (void*)1);
  // przycisk enkodera i enkoder w spoczynku (wysoko), czujnik stuknięcia A8 wysoko, magnes A10 wysoko
  avr_raise_irq(avr_io_getirq(avr, AVR_IOCTL_IOPORT_GETIRQ('D'), 2), 1);
  avr_raise_irq(avr_io_getirq(avr, AVR_IOCTL_IOPORT_GETIRQ('G'), 1), 1);
  avr_raise_irq(avr_io_getirq(avr, AVR_IOCTL_IOPORT_GETIRQ('L'), 7), 1);
  avr_irq_t *knock = avr_io_getirq(avr, AVR_IOCTL_IOPORT_GETIRQ('K'), 0); avr_raise_irq(knock, 1);
  avr_irq_t *reed = avr_io_getirq(avr, AVR_IOCTL_IOPORT_GETIRQ('K'), 2); avr_raise_irq(reed, 1);
  for (int i = 0; i < 4; i++) upd_es(i);
  setK(0, 1); setK(2, 1);

  FILE *sf = fopen(argv[2], "r"); char sl[256]; double nextT = -1; char nextCmd[256] = "";
  #define READNEXT() do { nextT = -1; while (sf && fgets(sl, sizeof sl, sf)) { if (sl[0]=='#'||sl[0]=='\n') continue; char *e; nextT = strtod(sl, &e); while (*e==' ') e++; strcpy(nextCmd, e); nextCmd[strcspn(nextCmd, "\n")] = 0; break; } } while (0)
  READNEXT();
  double end = atof(argv[3]); const char *pend = 0; double nextByte = 0; double knockUp = -1, reedT = -1;
  while (tms() < end) {
    int st = avr_run(avr);
    if (st == cpu_Done || st == cpu_Crashed) { printf("CPU stop %d\n", st); break; }
    double t = tms();
    if (esDirty) { esDirty = 0; for (int i = 0; i < 4; i++) upd_es(i); }
    if (knockUp >= 0 && t > knockUp) { setK(0, 1); knockUp = -1; }
    if (pend && t >= nextByte) { avr_raise_irq(uin, (uint8_t)*pend); pend++; if (!*pend) pend = 0; nextByte = t + 0.1; }
    if (!pend && nextT >= 0 && t >= nextT) {
      static char buf[300];
      if (!strncmp(nextCmd, "@REPORT", 7)) {
        printf("[%8.1f] # korby %.1f %.1f %.1f obr %.1f | maxSTEPhigh %.3f ms (oś %d) | serwa %.0f/%.0f us n=%ld/%ld | OCR3B %d OCR3C %d OCR4B %d | ping max %.1f ms\n",
          t, physDeg[0], physDeg[1], physDeg[2], physDeg[3], maxHigh, maxHighAx, srvW[0], srvW[1], srvCnt[0], srvCnt[1],
          avr->data[0x9A], avr->data[0x9C], avr->data[0xAA], pingMax);
        maxHigh = 0; pingMax = 0; srvCnt[0] = srvCnt[1] = 0;
      } else if (!strncmp(nextCmd, "@RGB", 4)) {   // v0.17: taśma RGB: R = OC3B (pin 2), G = OC3C (pin 3), B = OC0B (pin 4)
        int tA = avr->data[0x90], t0 = avr->data[0x44];
        int r = (tA & 0x20) ? avr->data[0x9A] : ((avr->data[0x2E] >> 4) & 1) * 255;   // PORTE bit4 = pin 2
        int g = (tA & 0x08) ? avr->data[0x9C] : ((avr->data[0x2E] >> 5) & 1) * 255;   // PORTE bit5 = pin 3
        int b = (t0 & 0x20) ? avr->data[0x48] : ((avr->data[0x34] >> 5) & 1) * 255;   // PORTG bit5 = pin 4
        printf("[%8.1f] # RGB %3d %3d %3d  %s\n", t, r, g, b, nextCmd + 4);
      } else if (!strncmp(nextCmd, "@KNOCK", 6)) { setK(0, 0); knockUp = t + 3; printf("[%8.1f] # stuk\n", t); }
      else if (!strncmp(nextCmd, "@REED", 5)) { int lv = atoi(nextCmd + 6); setK(2, lv); printf("[%8.1f] # magnes %d\n", t, lv); }
      else if (!strncmp(nextCmd, "@LDR", 4)) { { int mv = atoi(nextCmd + 5); for (int ch = 0; ch < 16; ch++) avr_raise_irq(avr_io_getirq(avr, AVR_IOCTL_ADC_GETIRQ, ADC_IRQ_ADC0 + ch), mv); } printf("[%8.1f] # światło A9 = %s mV\n", t, nextCmd + 5); }
      else if (!strncmp(nextCmd, "@QUIET", 6)) quiet = atoi(nextCmd + 7);
      else if (!strncmp(nextCmd, "@PUSH", 5)) { int i = atoi(nextCmd + 6); double d = atof(strchr(nextCmd + 6, ' ') + 1); physDeg[i] += d; esDirty = 1; printf("[%8.1f] # przesunięto oś %d o %.1f\n", t, i, d); }
      else {
        if (!strcmp(nextCmd, "PING")) pingT = t; else printf("[%8.1f] > %s\n", t, nextCmd);
        snprintf(buf, sizeof buf, "%s\n", nextCmd); pend = buf; nextByte = t;
      }
      READNEXT();
    }
  }
  printf("[%8.1f] koniec. kroki %ld %ld %ld %ld\n", tms(), steps[0], steps[1], steps[2], steps[3]);
  return 0;
}
