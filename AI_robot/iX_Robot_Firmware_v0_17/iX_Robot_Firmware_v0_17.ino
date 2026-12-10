// ============================================================================
//  iX Robot Firmware – Robot X                                © iX AI Software
//  Płyta Geeetech GT2560 Rev A (ATmega2560). W Arduino IDE wybierz:
//  Narzędzia → Płytka → „Arduino Mega or Mega 2560”, procesor ATmega2560.
//  Biblioteka (Menedżer bibliotek): tylko Adafruit NeoPixel. EEPROM jest wbudowane, ekran LCD2004 obsługuje lcd.cpp.
// ============================================================================
#include "config.h"
#include "hw.h"
#include "motion.h"
#include "fx.h"
#include "ui.h"
#include "proto.h"

void setup() {
  settingsLoad();
  hwInit();
  motionInit();
  fxInit();
  protoInit();
  uiInit();
}

void loop() {
  motionTask();   // sterowanie silnikami (1 kHz)
  protoTask();    // komendy z aplikacji
  motionTask();
  fxTask();       // klapki, diody, emocje, dźwięk
  motionTask();
  uiTask();       // wyświetlacz i pokrętło
}
