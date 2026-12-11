// Wygenerowane z modelu 3D (presety emocji) – iX AI Software
#pragma once
#include <avr/pgmspace.h>
// t[ms], nod, tilt [deg], dz [mm] (lub -128 = brak zmiany), sink [% głębokości snu, -1 = brak], yaw [deg], klapka L, P [deg] (255 = brak zmiany)
struct Frame { uint16_t t; int8_t nod, tilt, dz, sink, yaw; uint8_t fl, fr; uint8_t mask; };
// mask: 1 nod, 2 tilt, 4 dz, 8 yaw, 16 fl, 32 fr, 64 sink
const Frame F_Radosc[] PROGMEM = {{250,6,0,-8,0,0,0,0,5},{350,-14,0,26,0,0,95,95,53},{300,0,14,0,0,0,60,100,50},{300,0,-14,0,0,0,100,60,50},{300,0,12,0,0,0,60,100,50},{300,0,-10,0,0,0,100,60,50},{600,-8,0,15,0,0,70,70,55},{900,0,0,0,0,0,12,12,63}};
const Frame F_Ciekawosc[] PROGMEM = {{700,-6,20,8,0,-25,0,0,15},{1000,-10,24,14,0,0,0,45,39},{250,0,-4,0,0,0,0,0,2},{900,-8,-22,0,0,25,45,12,59},{1000,0,0,0,0,0,0,0,0},{900,0,0,0,0,0,12,12,63}};
const Frame F_Zdziwienie[] PROGMEM = {{220,8,0,0,25,0,4,4,113},{250,-14,0,28,0,0,108,108,53},{1400,0,0,0,0,0,0,0,0},{900,0,0,0,0,0,12,12,63}};
const Frame F_Smutek[] PROGMEM = {{1800,18,-6,0,45,0,0,0,115},{2000,0,-13,0,0,-10,0,0,10},{1300,0,0,0,0,0,12,12,63}};
const Frame F_Zlosc[] PROGMEM = {{300,12,0,0,20,0,35,35,113},{120,0,4,0,0,4,0,0,10},{120,0,-4,0,0,-4,0,0,10},{120,0,4,0,0,3,0,0,10},{120,0,-4,0,0,-3,0,0,10},{180,0,0,4,0,0,0,0,14},{1000,0,0,0,0,0,0,0,0},{800,0,0,0,0,0,12,12,63}};   // v0.14: drżenie głową, nie kopułą
const Frame F_Sennosc[] PROGMEM = {{1600,14,8,0,50,0,4,4,115},{1300,16,10,0,75,0,0,0,67},{160,-6,0,8,0,0,45,45,55},{900,0,0,0,0,0,0,0,0},{1000,0,0,0,0,0,12,12,63}};
const Frame F_Tak[] PROGMEM = {{200,16,0,0,0,0,0,0,1},{200,-6,0,0,0,0,0,0,1},{200,16,0,0,0,0,0,0,1},{200,-6,0,0,0,0,0,0,1},{200,14,0,0,0,0,0,0,1},{500,0,0,0,0,0,12,12,63}};
const Frame F_Nie[] PROGMEM = {{300,0,-9,0,0,-12,0,0,10},{300,0,9,0,0,12,0,0,10},{280,0,-7,0,0,-10,0,0,10},{280,0,6,0,0,8,0,0,10},{260,0,-3,0,0,-3,0,0,10},{500,0,0,0,0,0,12,12,63}};   // v0.14: głowa przechyla, kopuła tylko lekko
const Frame F_Czesc[] PROGMEM = {{400,-6,12,10,0,0,0,105,39},{220,0,0,0,0,0,0,60,32},{220,0,0,0,0,0,0,108,32},{220,0,0,0,0,0,0,60,32},{220,0,0,0,0,0,0,108,32},{220,0,0,0,0,0,0,60,32},{500,0,8,0,0,0,0,100,34},{800,0,0,0,0,0,12,12,63}};
const Frame F_Taniec[] PROGMEM = {{250,-4,-16,14,0,-25,30,100,63},{250,6,0,-6,0,0,0,0,5},{250,-4,16,14,0,25,100,30,63},{250,6,0,-6,0,0,0,0,5},{250,-4,-16,14,0,-25,30,100,63},{250,6,0,-6,0,0,0,0,5},{250,-4,16,14,0,25,100,30,63},{250,6,0,-6,0,0,0,0,5},{250,-4,-16,14,0,-25,30,100,63},{250,6,0,-6,0,0,0,0,5},{250,-4,16,14,0,25,100,30,63},{250,6,0,-6,0,0,0,0,5},{250,-4,-16,14,0,-25,30,100,63},{250,6,0,-6,0,0,0,0,5},{250,-4,16,14,0,25,100,30,63},{250,6,0,-6,0,0,0,0,5},{800,0,0,0,0,0,12,12,63}};
const Frame F_Sen[] PROGMEM = {{800,3,0,0,30,0,0,0,123},{1800,0,0,0,100,0,0,0,65},{100,0,0,0,0,0,0,0,0}};
const Frame F_Pobudka[] PROGMEM = {{600,2,0,0,90,0,0,0,65},{500,-10,0,0,20,0,40,40,113},{400,-6,10,8,0,0,0,0,7},{400,0,-10,0,0,0,0,0,2},{800,0,0,0,0,0,12,12,63}};
struct Emo { const char* name; const Frame* f; uint8_t n; uint8_t r,g,b; };
const char EN_Radosc[] PROGMEM = "Radość";
const char EN_Ciekawosc[] PROGMEM = "Ciekawość";
const char EN_Zdziwienie[] PROGMEM = "Zdziwienie";
const char EN_Smutek[] PROGMEM = "Smutek";
const char EN_Zlosc[] PROGMEM = "Złość";
const char EN_Sennosc[] PROGMEM = "Senność";
const char EN_Tak[] PROGMEM = "Tak";
const char EN_Nie[] PROGMEM = "Nie";
const char EN_Czesc[] PROGMEM = "Cześć";
const char EN_Taniec[] PROGMEM = "Taniec";
const char EN_Sen[] PROGMEM = "Sen";
const char EN_Pobudka[] PROGMEM = "Pobudka";
const Emo EMOS[] PROGMEM = {
  {EN_Radosc, F_Radosc, 8, 255,200,0},
  {EN_Ciekawosc, F_Ciekawosc, 6, 0,200,255},
  {EN_Zdziwienie, F_Zdziwienie, 4, 255,255,255},
  {EN_Smutek, F_Smutek, 3, 0,60,255},
  {EN_Zlosc, F_Zlosc, 8, 255,0,0},
  {EN_Sennosc, F_Sennosc, 5, 120,0,255},
  {EN_Tak, F_Tak, 6, 0,255,80},
  {EN_Nie, F_Nie, 6, 255,80,0},
  {EN_Czesc, F_Czesc, 8, 0,255,200},
  {EN_Taniec, F_Taniec, 17, 255,0,200},
  {EN_Sen, F_Sen, 3, 30,0,120},
  {EN_Pobudka, F_Pobudka, 5, 255,160,40}
};
#define EMO_COUNT 12
// „Pokaz WOW”: kolejne emocje
const uint8_t WOW_SEQ[] PROGMEM = {8,1,2,0,9,3,5};
#define WOW_LEN 7
#define EMO_SEN 10
#define EMO_POBUDKA 11
