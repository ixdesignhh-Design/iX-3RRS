// Kinematyka odwrotna szyi 3-RRS (port z modelu 3D) – iX AI Software
#pragma once
#include <Arduino.h>

struct Pose { float nod, tilt, dz, yaw; };   // [deg], [deg], [mm], [deg]

void kinInit();
float kinMrot();             // aktualny obrót układu silników [deg] (ustawienie „Nosnik” + korekta „Przod”)
// zwraca: 0 OK, 1 poza zasięgiem, 2 limit korby, 3 limit przegubu kulowego, 4 za duże wychylenie, 5 nauczona mapa
uint8_t kinIK(float nod, float tilt, float dz, float th[3]);
float kinShellLimit(float dz, float angDeg);   // maks. wychylenie [deg] bez otarcia o skorupę
float kinSleepDz();          // najniższa wysokość (sen)
const char* kinErr(uint8_t e);
