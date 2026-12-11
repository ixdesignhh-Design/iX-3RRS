// ============================================================================
//  iX Robot Firmware – Robot X (szyja 3-RRS + obrót + klapki) – iX AI Software
//  Płyta: Geeetech GT2560 Rev A (ATmega2560, zgodna z Arduino Mega 2560)
//  Plik konfiguracyjny – tu zmieniasz geometrię, piny i prędkości.
// ============================================================================
#pragma once

#define FW_VERSION      "0.18"
#define FW_NAME         "iX Robot Firmware"
#define SERIAL_BAUD     115200

// ---------------------------------------------------------------- geometria
// Wartości z modelu 3D (styl „Mój projekt”). Zmień, jeśli zmienisz mechanikę.
#define GEO_D      31.0f    // oś wału od środka robota [mm] (v4: silniki odsunięte o 2 mm)
#define GEO_CR     40.0f    // ramię korby [mm]
#define GEO_RP     30.0f    // promień kul na talerzu-gwieździe [mm]
#define GEO_L     102.5f    // pręt: środek oczka – środek kuli [mm] (v0.10: zmierzone, wcześniej 97,5)
#define GEO_MROT   97.0f    // obrót układu silników [deg] – nośnik zamontowany jak w v4
#define GEO_MROT_V7 0.0f    // nośnik obrócony jak w korpusie v6/v7 (silnik X z tyłu)
// wybór w menu: Ustawienia -> "Nosnik" (v4 / v7), zapisywany w EEPROM
#define BALL_MAX_DEG 41.0f  // zakres przegubu kulowego (gniazdo v2)
#define TILT_MAX_DEG 30.0f  // maks. łączne wychylenie głowy

// ---------------------------------------------------------------- korby szyi
#define K_MIN_DEG  -56.0f   // dolny limit programowy (v0.10: zmierzone, wcześniej -59)
#define K_MAX_DEG   70.0f   // górny limit programowy
#define HOME_DEG   -60.0f   // kąt korby, gdy ząb naciska krańcówkę
#define HOME_BACKOFF_DEG 6.0f
#define HOME_RELEASE_MAX 25.0f   // v0.15: maks. odjazd od wciśniętej krańcówki na starcie bazowania (korba) [deg]
#define YAW_RELEASE_MAX  30.0f   // v0.15: jw. dla obrotu [deg robota]
#define HOME_SEARCH_DEG 160.0f  // maks. droga szukania krańcówki

// ---------------------------------------------------------------- silniki
#define MOTOR_STEPS   200
#define MICROSTEPS    16    // zworki MS1-MS3 założone = 1/16
#define NECK_SPD      (MOTOR_STEPS*MICROSTEPS/360.0f)   // kroki / stopień korby
#define YAW_RATIO     (S.yawRingZ/15.0f)                // koło obrotu (v0.14: domyślnie 112 z., zewnętrzne) / zębnik 15 z.
#define YAW_SPD       (NECK_SPD*YAW_RATIO)              // kroki / stopień obrotu
// v0.14: kopuła obraca się na łożysku, krańcówka z tyłu podstawy, krzywka z przodu koła → zakres ok. ±118°
#define YAW_LIM_DEG   ((float)S.yawLim)   // programowy limit obrotu od przodu (domyślnie 110°, kable!)
#define YAW_HOME_DEG -118.0f   // kąt stawu obrotu, gdy krzywka naciska krańcówkę (bazowanie w stronę „−”)
#define YAW_SEARCH_DEG 260.0f

#define NECK_VMAX   300.0f  // deg/s korby
#define NECK_AMAX  2000.0f  // deg/s² korby (v0.12: było 3000 – łagodniejsze ruchy ręczne)
#define YAW_VMAX     80.0f  // deg/s obrotu (v0.14: przy 112 z. przerwanie daje maks. ~94°/s, kopuła jest ciężka)
#define YAW_AMAX    300.0f  // v0.14: łagodnie – cała kopuła z szyją ma dużą bezwładność
#define HOME_FAST    40.0f  // deg/s – szukanie krańcówki
#define HOME_SLOW     8.0f  // deg/s – dokładne dojście

// ---------------------------------------------------------------- piny GT2560 Rev A
// kolejność osi: 0 = korba 1 (X), 1 = korba 2 (Y), 2 = korba 3 (Z), 3 = obrót (E0), 4 = zapas (E1)
#define PIN_X_STEP 25
#define PIN_X_DIR  23
#define PIN_X_EN   27
#define PIN_Y_STEP 31
#define PIN_Y_DIR  33
#define PIN_Y_EN   29
#define PIN_Z_STEP 37
#define PIN_Z_DIR  39
#define PIN_Z_EN   35
#define PIN_E0_STEP 43
#define PIN_E0_DIR  45
#define PIN_E0_EN   41
#define PIN_E1_STEP 49
#define PIN_E1_DIR  47
#define PIN_E1_EN   48
#define USE_E1_AXIS 0       // 0 = gniazdo E1 wolne (pin 49 służy do diod WS2812)

// krańcówki
#define PIN_ES_C1   22      // X-MIN  – korba 1
#define PIN_ES_C2   26      // Y-MIN  – korba 2
#define PIN_ES_C3   30      // Z-MIN  – korba 3
#define PIN_ES_YAW  24      // X-MAX  – obrót
#define ES_PRESSED_LEVEL LOW   // KW10: C→GND, NO→sygnał (wciśnięta = LOW)

// serwa klapek (złącza krańcówek Z-MAX i Y-MAX: tylko sygnał + GND, zasilanie z przetwornicy 5–6 V)
#define PIN_SERVO_L 32      // Z-MAX
#define PIN_SERVO_R 28      // Y-MAX

// diody WS2812 (dane) – gniazdo sterownika E1, pin STEP
#define PIN_WS2812  49
#define WS_MAX_LEDS 60

// wyjścia 12 V (MOSFET, PWM)
#define PIN_OUT_HE0 2       // grzałka 1
#define PIN_OUT_HE1 3       // grzałka 2
#define PIN_OUT_BED 4       // stół (najmocniejsze)
#define PIN_OUT_FAN 7       // wentylator

// wejścia analogowe (złącza termistorów) – na później: czujniki
#define PIN_AN_T0  A8       // v0.14: czujnik stuknięcia (KY-031)
#define PIN_AN_T1  A9       // v0.14: fotorezystor (KY-018: S i −)
#define PIN_AN_TB  A10      // v0.14: kontaktron / magnes (KY-025 DO)
#define PIN_LIGHT1 PIN_OUT_HE0   // v0.14: światło strefa 1 (taśma 12 V jednokolorowa)
#define PIN_LIGHT2 PIN_OUT_HE1   // v0.14: światło strefa 2
// v0.17: taśma RGB 12 V (wspólny +12 V na lewej śrubie HEATER1, kanały przełączane minusem)
#define PIN_RGB_R  PIN_OUT_HE0   // HEATER1 „−”
#define PIN_RGB_G  PIN_OUT_HE1   // HEATER2 „−”
#define PIN_RGB_B  PIN_OUT_BED   // HOT_BED „−”

// wyświetlacz LCD2004 (RepRapDiscount / Geeetech) na złączach LCD (EXP1) i SD (EXP2)
#define LCD_RS 20
#define LCD_EN 17
#define LCD_D4 16
#define LCD_D5 21
#define LCD_D6 5
#define LCD_D7 6
#define PIN_ENC_A   40
#define PIN_ENC_B   42
#define PIN_ENC_BTN 19
#define PIN_BEEPER  18
#define PIN_SD_SS   53      // trzymamy w stanie wysokim (karta SD nieużywana)

// ---------------------------------------------------------------- inne
#define STEP_ISR_HZ   12500UL   // v0.11: było 25000 – przerwanie zabierało ponad połowę procesora
#define CTRL_HZ       1000
#define ANIM_HZ       50
#define EMO_HZ        25      // v0.11: punkt trajektorii emocji co 40 ms (kinematyka na ATmega2560 trwa ~5 ms)
#define SERVO_SPEED   360.0f   // deg/s – maks. prędkość klapek
#define FLAP_CLOSED   12
#define FLAP_OPEN_MAX 120     // v0.14: płetwy unoszą się do 120° (Życie, gesty)
#define FTRIM_MAX      90     // v0.18: stara komenda FTRIM ±90°
// v0.18: płetwa w programie: FLAP_CLOSED = zamknięta, FLAP_OPEN_MAX = otwarta; kąty serwa dla obu punktów
// ustawia się osobno dla każdej płetwy (FEND, LCD „Klapki”), 0..180° – pełny zakres, dowolny kierunek
#define SERVO_US_MIN  500     // v0.18: impuls dla 0° (było 544 – serwo nie dochodziło do końca)
#define SERVO_US_MAX 2500     // v0.18: impuls dla 180° (było 2400)
#define SERVO_IDLE_MS 1500    // v0.14: po tylu ms bez zmiany serwo dostaje ciszę (bez buczenia)
