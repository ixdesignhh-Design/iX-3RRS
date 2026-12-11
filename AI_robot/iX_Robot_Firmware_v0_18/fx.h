// Klapki (serwa), diody WS2812, wyjścia 12 V, brzęczyk, emocje – iX AI Software
#pragma once
#include <Arduino.h>

enum LedMode : uint8_t { LM_OFF, LM_SOLID, LM_BREATHE, LM_RAINBOW, LM_SCANNER, LM_EMOTION, LM_COUNT };
extern const char* const LED_MODE_NAMES[LM_COUNT];

void fxInit();
void fxTask();

// klapki: kąt 0 (zamknięta) .. 110 (otwarta)
void flapSet(float l, float r, uint16_t ms = 0);
void flapManual(float l, float r, uint16_t ms = 0);   // v0.18: ręcznie (FLAP/LCD) – pełny zakres, „Życie” nie nadpisuje
void flapFree();                                        // v0.18: oddaj płetwy „Życiu”
float flapL(); float flapR();
// ręce w rytm (v0.3): tryb 0 wył., 1 muzyka, 2 mowa
void flapRhythmMode(uint8_t m);
uint8_t flapRhythmModeGet();
void flapAudio(uint8_t lvl);   // 0..100, wywoływane ~30 Hz przez host
void flapBeat(uint8_t st);     // uderzenie rytmu 0..100

// diody
void ledMode(uint8_t m);
uint8_t ledModeGet();
void ledColor(uint8_t r, uint8_t g, uint8_t b);
void ledGetColor(uint8_t& r, uint8_t& g, uint8_t& b);
void ledBright(uint8_t b);

// wyjścia 12 V: 0 HE0, 1 HE1, 2 BED, 3 FAN ; wartość 0..100 %
void out12Set(uint8_t ch, uint8_t pct);
uint8_t out12Get(uint8_t ch);
extern const char* const OUT_NAMES[4];

// dźwięk
void beep(uint16_t f, uint16_t ms);
void melody(uint8_t id);   // 0 start, 1 OK, 2 błąd, 3 klik

// emocje
void emoPlay(int8_t idx);  // -1 = stop, 100 = „Pokaz WOW”
void emoPlay(int8_t idx, uint8_t amp);   // v0.12: amplituda tej emocji 20..150 %
// v0.12 kompozytor ruchu: warstwy dodawane do bieżącego ruchu
void fxGaze(float x, float y, float c = 0);   // patrzenie za twarzą, −1..1 (wygasa po 1,5 s bez nowych danych)
void fxStill(uint16_t ms);     // v0.13: na ms tylko baza (bez Życia/mowy/patrzenia) – pomiar poziomu
void fxTalk(uint8_t lvl);        // mowa 0..100 (wysyłać ~10/s, wygasa po 0,4 s)
void fxAttn(bool on);            // słuchanie
void fxStop();                   // STOP/JOG – wyłącz kompozytor do następnego polecenia ruchu
void fxResume();
void fxManual(bool fromApp = false);   // ręczna pozycja (POSE/LCD): po dojeździe staje się bazą „Życia”; v0.17: z aplikacji wraca po S.holdSec
void fxKeep(bool on);            // v0.17: KEEP 1 – trzymaj pozycję z aplikacji (bez powrotu), KEEP 0 – licz od nowa
bool fxKeeping();
// v0.17: taśma RGB 12 V
void lightRgb(uint8_t r, uint8_t g, uint8_t b, uint8_t fx, int16_t sec);   // kolor ręczny; fx 0 stały, 1 oddech, 2 puls, 3 miganie, 4 tęcza; sec −1 = domyślny, 0 = do odwołania
void lightAuto();                // wróć do kolorów emocji
void lightFlash(uint8_t r, uint8_t g, uint8_t b, uint16_t ms);   // krótkie mignięcie (potwierdzenie)
void lightReport();              // RGB <r> <g> <b> <źródło> <efekt|emocja> <pozostało s> <jasność> <tryb>
int8_t emoCurrent();
// v0.14
void fxStartle();
// v0.16
void fxMood(float energy, float boredom);   // 0..1
bool fxGesture(uint8_t n, uint8_t ampPct);  // gest 1..17 (v0.17: 15 machanie lewą, 16 prawą, 17 trzepot obiema) (mhm, myśli, wdech, ziewanie, przeciąganie, westchnienie, mucha, otrzepanie, równowaga, zawroty, nachylenie, w górę, płetwa, skinienie)                // zaskoczenie (stuknięcie): skulenie, odskok płetw, potem zaciekawione spojrzenie
void fxSleepNow();               // zaśnij (Sen) – np. aplikacja zasypia
void fxWakeNow();                // obudź (Pobudka)
bool fxAsleep();
void fxSensReport();             // SENS <stuk> <światło 0-1023> <magnes> <ciemno> <śpi>
const char* emoName(uint8_t idx, char* buf);   // kopiuje nazwę (UTF-8) do buf
uint8_t emoCount();
