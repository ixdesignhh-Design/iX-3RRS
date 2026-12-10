# iX-3RRS – Robot X

**Robot biurkowy z ekspresyjną głową na równoległym mechanizmie 3-RRS, z telefonem jako „brzuchem” i mózgiem.**
Patrzy, kiwa, przechyla głowę, chowa się do kopuły, macha płetwami, świeci kolorami emocji, słucha komend „X, …”
i odpowiada głosem, także bez internetu. Projekt i oprogramowanie: iX Design Hamburg („iX AI Software”).

<p align="center">
  <img src="docs/img/proto3_kopula_malowana.jpg" width="420" alt="Robot X – aktualny prototyp z pomalowaną kopułą">
</p>

---

## Założenia

- **Charakter zamiast ekranu na kiju.** Głowa porusza się płynnie w 3 osiach (kiwanie, przechył, wysokość) oraz obraca razem z kopułą,
  więc emocje widać w ruchu całego ciała, a nie tylko na ekranie.
- **Telefon jako mózg.** Samsung Galaxy S23 Ultra w uchwycie z ładowaniem bezprzewodowym: aplikacja robota, mikrofon, kamera, czujniki,
  internet i AI. Płyta w podstawie zajmuje się tylko ruchem, światłem i czujnikami.
- **Działa bez internetu.** Rozpoznawanie mowy, komendy, pamięć, przypomnienia i odpowiedzi głosem działają offline.
  AI (rozmowa) to dodatek, gdy jest sieć.
- **Ustawienia mieszkają w robocie.** Robot zachowuje się tak samo z telefonem i bez niego (LCD + pokrętło na podstawie).
- **Bezpieczny i cichy ruch.** Bazowanie na krańcówkach, limity zasięgu z kinematyki, płynne trajektorie bez szarpania.
- **Rozbudowa krok po kroku.** Najpierw funkcje, wygląd na końcu. Kolejne moduły (ESP32 z czujnikami, kamera w głowie, jazda) dochodzą przez hub USB.

## Dane techniczne (prototyp, stan 12.2026)

| Obszar | Rozwiązanie |
|---|---|
| **Głowa / oczy** | Panel z gogli Oculus Rift DK2 (5,7″ AMOLED, wbudowany czujnik ruchu IMU), sterowany przez HDMI z telefonu; płytka HDMI → MIPI |
| **Szyja** | Równoległy mechanizm **3-RRS**: 3 × NEMA 17 (200 kroków, 1/16 mikrokroku) z korbami; korba 40 mm, pręt 102,5 mm, przeguby kulowe (do 41°); zakres korby −56…+70°; maks. wychylenie głowy 30° |
| **Obrót kopuły** | Cała kopuła z szyją na łożysku 4″, wieniec 112 zębów / zębnik 15 zębów (≈ 7,5 : 1), silnik NEMA 17, jedna krańcówka (talerz w przygotowaniu) |
| **Płetwy** | 2 serwa (MG90S i podobne), osobna przetwornica 5–6 V |
| **Sterownik** | Geeetech GT2560 Rev A (ATmega2560), sterowniki krokowe na płycie, LCD2004 z pokrętłem, zasilanie 12 V, wentylator 40 mm |
| **Światło** | Taśma LED RGB 12 V w kopule, kolory emocji z płynnymi przejściami (wyjścia HEATER1 / HEATER2 / HOT_BED) |
| **Czujniki w podstawie** | Stuknięcie (KY-031), światło (KY-018), kontaktron (KY-025) – opcjonalne |
| **Telefon („brzuch”)** | Samsung Galaxy S23 Ultra, ładowanie bezprzewodowe, połączenie z płytą i goglami przez hub USB |
| **Firmware** | C++ (Arduino, AVR) v0.17: kinematyka odwrotna 3-RRS, trajektorie 1 kHz, emocje, gesty, światło, bazowanie, wgrywanie z telefonu |
| **Aplikacja** | Android, Kotlin v0.29: oczy i mimika, brzuch z reaktorem i widżetami, sterowanie ruchem, pamięć X (osoby, zakupy, zadania, przypomnienia) |
| **Głos** | Offline: Vosk (PL / DE), słowo budzące „X”, rozpoznawanie mówiącego po głosie, ok. 60 komend + proste pytania; synteza mowy Androida z efektem robota (wysokość, tempo, brzęczenie, metal, 8-bit) |
| **AI (opcja)** | Xiaozhi albo Groq – rozmowa z narzędziami do ruchu, światła, pamięci i telefonu |
| **Planowane** | ESP32-S3 (odległość HC-SR04, kierunek dźwięku z 2 mikrofonów, RFID, IR), kamera w głowie (ESP32-S3-CAM), talerz obrotu, ew. jazda |

Schemat złączy płyty: [`AI_robot/docs/GT2560_zlacza_Robot_X.png`](AI_robot/docs/GT2560_zlacza_Robot_X.png)

## Wizualizacje docelowe

Koncepcje wyglądu i wymiarów, do których zmierza projekt obudowy. Część elementów (np. przekładnie planetarne, ESP32 w korpusie,
pręty z włókna węglowego, zmotoryzowany uchwyt telefonu) to kierunki rozwoju, a nie stan obecnego prototypu.

<p align="center">
  <img src="docs/img/koncept_przekroj.jpg" width="49%" alt="Koncepcja – przekrój mechaniki">
  <img src="docs/img/koncept_companion.jpg" width="49%" alt="Koncepcja – wersja companion, czuwanie i sen">
</p>
<p align="center">
  <img src="docs/img/koncept_wymiary.jpg" width="98%" alt="Koncepcja – wymiary: głowa 17 × 10 × 2 cm, korpus Ø 18 cm, wysokość 15 cm">
</p>

**Wymiary docelowe (koncepcja):** głowa 17 × 10 × 2 cm · korpus Ø 18 cm · wysokość korpusu 15 cm.

## Rozwój prototypu

| | |
|---|---|
| <img src="docs/img/proto1_biurko.jpg" width="100%" alt="Prototyp 1"> | **1. Pierwszy prototyp.** Głowa z panelem DK2 na cienkich prętach, skrzynka ze sklejki, telefon jako brzuch z interfejsem robota (zegar, energia, stan, emocje, pogoda). Test mimiki i aplikacji. |
| <img src="docs/img/proto1_przod.jpg" width="100%" alt="Prototyp 1 – przód"> | **1b. Ten sam prototyp od przodu.** Uchwyt z ładowaniem bezprzewodowym, podwozie z kołami na próbę, okablowanie USB/HDMI do głowy. |
| <img src="docs/img/proto2_glowica_3rrs.jpg" width="100%" alt="Mechanizm 3-RRS"> | **2. Mechanizm 3-RRS.** Drukowane korby, pręty i talerz z przegubami kulowymi, 3 × NEMA 17. Pierwsze przymiarki panelu głowy. |
| <img src="docs/img/proto2_stanowisko.jpg" width="100%" alt="Stanowisko testowe"> | **3. Stanowisko testowe.** Szyja na podstawie, płyta GT2560 i LCD2004 („STEROWANIE GŁOWY”: kiwanie, przechył, wysokość, obrót). Strojenie kinematyki i bazowania. |
| <img src="docs/img/proto3_kopula_przezroczysta.jpg" width="100%" alt="Kopuła przezroczysta"> | **4. Montaż w kopule.** Elektronika w podstawie, szyja i silniki w przezroczystej kopule, głowa w drukowanej obudowie. |
| <img src="docs/img/proto3_kopula_malowana.jpg" width="100%" alt="Kopuła malowana"> | **5. Obecny stan.** Kopuła pomalowana (ciemna, biały pasek, logo), telefon w uchwycie z ładowaniem bezprzewodowym na brzuchu, taśma RGB, koła na próbę. |

## Zawartość repozytorium

| Folder / plik | Zawartość |
|---|---|
| `index.html` | Interaktywny podgląd modelu 3D robota (three.js) |
| `AI_robot/` | Oprogramowanie: aplikacja Android (`IXIMUDisplayProRobot_v0_29`), firmware GT2560 (`iX_Robot_Firmware_v0_17`), narzędzia testowe, dokumentacja – zacznij od [`AI_robot/START_SOFT.md`](AI_robot/START_SOFT.md) |
| `docs/img/` | Zdjęcia prototypu i wizualizacje |

## Właściciel i licencja

**© 2026 iX Design Hamburg. Wszelkie prawa zastrzeżone.**
W aplikacji oprogramowanie występuje pod oznaczeniem „iX AI Software”.

Repozytorium jest publiczne wyłącznie w celu prezentacji – nie udziela się żadnej licencji na kopiowanie, zmiany
ani użycie bez pisemnej zgody właściciela. Szczegóły: [`LICENSE`](LICENSE).
Komponenty firm trzecich: [`THIRD_PARTY_NOTICES.md`](THIRD_PARTY_NOTICES.md).
Nazwy produktów (Oculus, Samsung, Geeetech i inne) należą do ich właścicieli.
