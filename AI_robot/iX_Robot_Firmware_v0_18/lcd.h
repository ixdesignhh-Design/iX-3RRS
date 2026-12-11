// Sterownik wyświetlacza znakowego HD44780 (LCD2004, 4-bit) – iX AI Software
// Bez bibliotek. Aktualizacja różnicowa (nigdy clear()), bufor tekstu + 8 glifów użytkownika,
// wysyłanie małymi porcjami, żeby nie blokować silników.
#pragma once
#include <Arduino.h>

#define LCD_COLS 20
#define LCD_ROWS 4

void lcdInit();                                   // ok. 70 ms, tylko przy starcie
extern uint8_t lcdFb[LCD_ROWS][LCD_COLS];         // bufor ekranu; kody 0..7 = glify użytkownika, 32..125 = ASCII

void lcdClearFb();                                // wypełnia bufor spacjami (nic nie wysyła)
void lcdPut(uint8_t r, uint8_t c, const char* s); // tekst UTF-8 -> ASCII (polskie znaki bez ogonków), przycina do krawędzi
void lcdPutClip(uint8_t r, int8_t c, const char* s, uint8_t cl, uint8_t cr);  // tekst przycięty do kolumn cl..cr (wsuwanie)
void lcdPutc(uint8_t r, uint8_t c, uint8_t code); // pojedynczy kod (także glif 0..7)

void lcdGlyph(uint8_t slot, const uint8_t* rows8);   // oczekiwana zawartość glifu (8 wierszy po 5 bitów), z RAM
void lcdGlyphP(uint8_t slot, const uint8_t* rows8);  // jw., ze źródłem w PROGMEM
void lcdBlankGlyphCells();                           // przed zmianą zestawu glifów: najpierw zgaś komórki z glifami

bool lcdFlush(uint8_t budget);                    // wysyła do 'budget' bajtów różnic (ok. 0,1 ms każdy); true = zostało jeszcze coś
uint8_t lcdLen(const char* s);                    // ile znaków zajmie tekst na ekranie (UTF-8 liczone jako 1)
bool lcdPending();                                // czy coś jeszcze czeka na wysłanie
