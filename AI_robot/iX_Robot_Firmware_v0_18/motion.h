// Ruch: płynne podążanie osi, bazowanie, pozycja głowy – iX AI Software
#pragma once
#include "kin.h"
#include "hw.h"

enum HomeState : uint8_t { HS_NONE, HS_RUN, HS_DONE, HS_ERR };

void motionInit();
void motionTask();                 // wywoływać jak najczęściej (sterowanie 1 kHz)
bool motionHomed();
void motionHome();                 // rozpoczyna bazowanie (nieblokujące)
HomeState motionHomeState();
const char* motionMsg();           // opis bieżącego kroku / błędu
uint8_t motionSetPose(const Pose& p);   // 0 = OK, inaczej kod kinIK
Pose motionTarget();               // ostatnia przyjęta pozycja docelowa
float motionJointDeg(uint8_t ax);  // aktualny kąt osi
float motionJointTarget(uint8_t ax);
void motionJog(uint8_t ax, float deg);  // ruch pojedynczej osi (także bez bazowania)
bool motionBusy();
void motionStop();                 // natychmiastowe hamowanie
void motionSpeed(float f);         // mnożnik prędkości (0.2..2) – komenda SPEED
// v0.8: płynne, zsynchronizowane śledzenie trajektorii (emocje)
// motionSolve: pozycja w układzie PLATFORMY → kąty stawów [deg] (korby 0..2, obrót 3); 0 = OK
uint8_t motionSolve(const Pose& p, float j[4], Pose* used);
uint8_t motionSolveFast(const Pose& p, float j[4], Pose* used);   // v0.11: bez zmniejszania wychylenia
// motionTrack: wszystkie osie dojeżdżają RAZEM do kątów j w czasie dt [s] (prędkość z trajektorii)
void motionTrack(const float j[4], const Pose& p, float dt);
void motionTrackEnd();
void motionTrackAccel(float degPerS2);   // v0.12: łagodne przyspieszenie silników przy płynnym ruchu             // koniec śledzenia – osie domykają ostatni punkt
bool motionTracking();
float motionSpeedMul();            // v0.9: mnożnik z komendy SPEED (działa też na emocje)
// v0.9: korekta poziomu z IMU. dn, dt = o ile RZECZYWISTA głowa odchyla się od zadanej [deg, układ platformy].
// Przesuwa liczniki kroków korb (zgubione kroki), potem silniki same dojeżdżają do zadanej pozycji.
uint8_t motionLevelFix(float dn, float dt);
// v0.10
void motionQuickHome();            // szybkie bazowanie: szybko nad krańcówki, wolno dotknąć, zero (wymaga wcześniejszego bazowania)
bool motionReachable(const Pose& p);   // pozycja osiągalna bez przycinania
// v0.14
bool motionYawOn();                // obrót zamontowany i zbazowany poprawnie
bool motionYawWarnTake();          // true raz po bazowaniu bez krańcówki obrotu
