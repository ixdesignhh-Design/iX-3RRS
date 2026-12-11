// Wyświetlacz LCD12864 (ST7920, z Aneta) + pokrętło: ekran startowy, menu, podgląd głowy – iX AI Software
#pragma once
#include <Arduino.h>
void uiInit();
void uiTask();
void uiNotify(const char* txt);   // krótki komunikat na dole ekranu
