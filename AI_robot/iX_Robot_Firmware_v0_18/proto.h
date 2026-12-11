// Protokół USB dla aplikacji IX IMU Display Pro (tekstowy, 115200 bodów, linie zakończone \n) – iX AI Software
#pragma once
#include <Arduino.h>
void protoInit();
void protoTask();
bool protoLinked();   // aplikacja odezwała się w ciągu ostatnich 5 s
void protoEvent(const char* ev);
