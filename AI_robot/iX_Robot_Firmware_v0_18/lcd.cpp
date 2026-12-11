#include "lcd.h"
#include "config.h"
#include <avr/pgmspace.h>

// ---------------------------------------------------------------------------
//  Zasady, dzięki którym na LCD2004 nie ma artefaktów:
//  1. Bufor + lustro tego, co jest na wyświetlaczu: wysyłamy tylko zmienione komórki. Bez clear().
//  2. Odstęp >= 50 us między bajtami (HD44780 potrzebuje ok. 37 us). Nie czytamy flagi zajętości
//     (R/W jest na stałe do masy w RepRapDiscount Smart Controller).
//  3. Do ekranu trafiają tylko kody 0..7 (glify) i ASCII 0x20..0x7D. Backslash (w ROM A00 to znak yen),
//     tylda i 0x7F (strzałki w ROM A00) są podmieniane.
//  4. Zmiana zestawu glifów: najpierw gasimy komórki, które pokazują glify, potem wgrywamy nowe.
//  5. Glif wgrywany jest w całości (8 wierszy) w jednym kawałku, po zmianie CGRAM adres DDRAM
//     jest zawsze ustawiany od nowa.
//  6. Wysyłanie porcjami (lcdFlush) – pętla ruchu nie czeka dłużej niż ok. 1 ms.
// ---------------------------------------------------------------------------

#define LCD_GAP_US 50

uint8_t lcdFb[LCD_ROWS][LCD_COLS];
static uint8_t sh[LCD_ROWS][LCD_COLS];     // co faktycznie jest na ekranie
static uint8_t cgW[8][8], cgS[8][8];       // glify: oczekiwane / wgrane
static int8_t curR = -1, curC = -1;        // gdzie wskazuje adres DDRAM (-1 = nieznane)
static bool wipe = false;
static uint32_t tLast = 0;

static const uint8_t ROWBASE[LCD_ROWS] = {0x00, 0x40, 0x14, 0x54};

static void nibble(uint8_t n) {
  digitalWrite(LCD_D4, n & 1);
  digitalWrite(LCD_D5, (n >> 1) & 1);
  digitalWrite(LCD_D6, (n >> 2) & 1);
  digitalWrite(LCD_D7, (n >> 3) & 1);
  digitalWrite(LCD_EN, HIGH);
  delayMicroseconds(2);
  digitalWrite(LCD_EN, LOW);
}

static void sendByte(uint8_t v, bool data) {
  while ((uint32_t)(micros() - tLast) < LCD_GAP_US) { }
  digitalWrite(LCD_RS, data ? HIGH : LOW);
  nibble(v >> 4);
  nibble(v & 15);
  tLast = micros();
}

static void setAddr(uint8_t r, uint8_t c) {
  sendByte(0x80 | (uint8_t)(ROWBASE[r] + c), false);
  curR = r; curC = c;
}

void lcdInit() {
  const uint8_t P[6] = {LCD_RS, LCD_EN, LCD_D4, LCD_D5, LCD_D6, LCD_D7};
  for (uint8_t i = 0; i < 6; i++) { pinMode(P[i], OUTPUT); digitalWrite(P[i], LOW); }
  delay(60);                              // zasilanie ustabilizowane
  nibble(0x3); delay(5);                  // sekwencja startowa z karty katalogowej
  nibble(0x3); delayMicroseconds(200);
  nibble(0x3); delayMicroseconds(200);
  nibble(0x2); delayMicroseconds(200);    // przejście na 4 bity
  tLast = micros();
  sendByte(0x28, false);                  // 4 bity, 2 linie (LCD2004), znak 5x8
  sendByte(0x08, false);                  // wyświetlacz wyłączony
  sendByte(0x01, false); delay(3); tLast = micros();   // czyszczenie (jedyny raz) – trwa 1,5 ms
  sendByte(0x06, false);                  // adres rośnie, bez przesuwania ekranu
  sendByte(0x0C, false);                  // włączony, bez kursora i migania
  memset(lcdFb, ' ', sizeof(lcdFb));
  memset(sh, ' ', sizeof(sh));
  memset(cgW, 0, sizeof(cgW));
  memset(cgS, 0xFF, sizeof(cgS));         // zawartość CGRAM po włączeniu jest losowa: wymuś wgranie
  curR = curC = -1;
  wipe = false;
}

void lcdClearFb() { memset(lcdFb, ' ', sizeof(lcdFb)); }

// ---------------------------------------------------------------- tekst
static uint8_t foldChar(const uint8_t*& p) {
  uint8_t b = *p++;
  if (b < 0x80) {
    if (b < 32 || b == 0x7F) return ' ';
    if (b == '\\') return '/';
    if (b == '~') return '-';
    return b;
  }
  uint8_t b2 = *p;
  if ((b == 0xC4 || b == 0xC5 || b == 0xC3) && (b2 & 0xC0) == 0x80) {
    p++;
    uint16_t u = ((uint16_t)b << 8) | b2;
    switch (u) {
      case 0xC485: return 'a'; case 0xC484: return 'A';
      case 0xC487: return 'c'; case 0xC486: return 'C';
      case 0xC499: return 'e'; case 0xC498: return 'E';
      case 0xC582: return 'l'; case 0xC581: return 'L';
      case 0xC584: return 'n'; case 0xC583: return 'N';
      case 0xC3B3: return 'o'; case 0xC393: return 'O';
      case 0xC59B: return 's'; case 0xC59A: return 'S';
      case 0xC5BA: case 0xC5BC: return 'z';
      case 0xC5B9: case 0xC5BB: return 'Z';
    }
    return '?';
  }
  while ((*p & 0xC0) == 0x80) p++;       // pozostałe znaki wielobajtowe
  return '?';
}

void lcdPutClip(uint8_t r, int8_t c, const char* s, uint8_t cl, uint8_t cr) {
  if (r >= LCD_ROWS) return;
  const uint8_t* p = (const uint8_t*)s;
  while (*p) {
    uint8_t ch = foldChar(p);
    if (c >= (int8_t)cl && c <= (int8_t)cr && c >= 0 && c < LCD_COLS) lcdFb[r][c] = ch;
    c++;
    if (c > (int8_t)cr) break;
  }
}
void lcdPut(uint8_t r, uint8_t c, const char* s) { lcdPutClip(r, (int8_t)c, s, 0, LCD_COLS - 1); }
void lcdPutc(uint8_t r, uint8_t c, uint8_t code) {
  if (r >= LCD_ROWS || c >= LCD_COLS) return;
  if (code > 7 && (code < 32 || code > 125)) code = ' ';
  lcdFb[r][c] = code;
}

// ---------------------------------------------------------------- glify
void lcdGlyph(uint8_t slot, const uint8_t* rows8) {
  if (slot > 7) return;
  for (uint8_t i = 0; i < 8; i++) cgW[slot][i] = rows8[i] & 0x1F;
}
void lcdGlyphP(uint8_t slot, const uint8_t* rows8) {
  if (slot > 7) return;
  for (uint8_t i = 0; i < 8; i++) cgW[slot][i] = pgm_read_byte(&rows8[i]) & 0x1F;
}
void lcdBlankGlyphCells() { wipe = true; }

// ---------------------------------------------------------------- wysyłanie różnic
static bool wipeStep(uint8_t& budget) {
  for (uint8_t r = 0; r < LCD_ROWS; r++)
    for (uint8_t c = 0; c < LCD_COLS; c++) {
      if (sh[r][c] >= 8) continue;
      if (!budget) return false;
      if (curR != (int8_t)r || curC != (int8_t)c) { setAddr(r, c); if (budget) budget--; }
      sendByte(' ', true); sh[r][c] = ' ';
      if (budget) budget--;
      curC++; if (curC >= LCD_COLS) curR = curC = -1;
    }
  return true;
}

bool lcdFlush(uint8_t budget) {
  if (!budget) return true;
  const uint8_t start = budget;
  if (wipe) {
    if (!wipeStep(budget)) return true;
    wipe = false;
    if (!budget) return true;
  }
  // glify: jeden w całości = 9 bajtów
  for (uint8_t s = 0; s < 8; s++) {
    if (!memcmp(cgW[s], cgS[s], 8)) continue;
    if (budget < start && budget < 9) return true;     // glif nie zmieści się w tej porcji – następnym razem
    sendByte(0x40 | (s << 3), false);
    for (uint8_t i = 0; i < 8; i++) sendByte(cgW[s][i], true);
    memcpy(cgS[s], cgW[s], 8);
    curR = curC = -1;                      // adres wskazuje teraz CGRAM
    budget = budget > 9 ? budget - 9 : 0;
    if (!budget) return true;
  }
  // komórki
  for (uint8_t r = 0; r < LCD_ROWS; r++)
    for (uint8_t c = 0; c < LCD_COLS; c++) {
      if (lcdFb[r][c] == sh[r][c]) continue;
      if (!budget) return true;
      if (curR != (int8_t)r || curC != (int8_t)c) { setAddr(r, c); if (budget) budget--; }
      sendByte(lcdFb[r][c], true); sh[r][c] = lcdFb[r][c];
      if (budget) budget--;
      curC++; if (curC >= LCD_COLS) curR = curC = -1;   // adres przeskakuje do innego wiersza
    }
  return false;
}

uint8_t lcdLen(const char* s) {
  uint8_t n = 0;
  for (; *s; s++) if (((uint8_t)*s & 0xC0) != 0x80) n++;
  return n;
}

bool lcdPending() {
  if (wipe) {
    for (uint8_t r = 0; r < LCD_ROWS; r++) for (uint8_t c = 0; c < LCD_COLS; c++) if (sh[r][c] < 8) return true;
  }
  for (uint8_t s = 0; s < 8; s++) if (memcmp(cgW[s], cgS[s], 8)) return true;
  return memcmp(lcdFb, sh, sizeof(sh)) != 0;
}
