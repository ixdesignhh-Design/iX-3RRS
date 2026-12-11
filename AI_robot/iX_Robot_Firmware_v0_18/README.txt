iX Robot Firmware v0.2 – Robot X – iX AI Software
Płyta: Geeetech GT2560 Rev A. Arduino IDE: płytka "Arduino Mega or Mega 2560".
Wyświetlacz: LCD2004 (HD44780, własny sterownik w lcd.cpp, bez bibliotek).
Biblioteki: tylko Adafruit NeoPixel (Menedżer bibliotek). U8g2 nie jest już potrzebne.
Instrukcja, połączenia i menu: RobotX_Firmware_instrukcja_v0.2.pdf

v0.7 – kalibracja układu platformy
  - limity wysokości DZLIM, środek DZBASE (emocje i powrót do bazy liczą od środka)
  - przód platformy YAWOFS, kąt montażu szyi MOUNT, odwrócenie osi INV
  - YAWZ: zęby wieńca obrotu (domyślnie 80; po zmianie zbazuj ponownie)
  - CFG: odczyt ustawień. Zapis trwały: SAVE

v0.8 – płynne i zsynchronizowane ruchy
  - emocje: gładka krzywa przez klatki (bez zatrzymywania w każdej klatce, bez przestrzału)
  - wszystkie osie jadą razem (śledzenie trajektorii 1 kHz z prędkością z krzywej) – brak przechyłu w złą stronę
  - strażnik prędkości: za szybka klatka zostaje automatycznie wydłużona (korba / góra-dół / obrót) – bez gubienia kroków
  - usunięty mnożnik prędkości 1,6x w emocjach
  - POSE: osie zsynchronizowane (kończą ruch razem)
  - pozycja spoza zasięgu w emocji jest zmniejszana zamiast pomijana (brak skoków)
  - kinematyka ok. 3x szybsza
  - nowe komendy: ETEMPO, EVMAX, EDZV, EYAWV, CFG2; MOTORS przyjmuje ON/OFF
  - ustawienia z v0.7 w EEPROM zostają (nowe pola mają wartości domyślne)

v0.9 – prędkość i poziom
  - EAMAX: regulowane przyspieszenie emocji (wcześniej stałe 900 deg/s² blokowało suwaki tempa i prędkości)
  - SPEED (Prędkość firmware) działa też na emocje
  - LVL dKiw dPrz: korekta poziomu głowy z IMU DK2 (przesunięcie liczników kroków = odzyskanie zgubionych kroków)

v0.10 – geometria i bazowanie
  - L = 102,5 mm (zmierzone), dolny limit korby -56 st.
  - YAWON 0|1: talerz obrotowy zamontowany (0 = bazowanie pomija obrót) – domyślnie 0
  - SHELL 0|1: obudowa założona (0 = bez limitów prześwitu obudowy) – domyślnie 0
  - QHOME: szybkie bazowanie (szybko nad krańcówki, wolno dotknąć, zero); bez wcześniejszego bazowania = pełne
  - EMOPREP 0|1|2: przed emocją nic / powrót do bazy / szybkie bazowanie (domyślnie 2)
  - emocja startuje z najlepszej wysokości (najbliżej środka, przy której cała emocja jest osiągalna)

v0.11 – wydajność procesora i jedno źródło ustawień (testowane na symulatorze ATmega2560 – simavr)
  - PRZYCZYNA złego ruchu we wszystkich wcześniejszych wersjach: przerwanie kroków 25 kHz (32 bity, pętla)
    zajmowało ponad połowę procesora → pętla główna ~75 obiegów/s, kinematyka 27 ms, sterowanie „w smole”.
    Teraz: 12,5 kHz, 16 bitów, bez pętli → ~1400 obiegów/s, kinematyka ~6 ms.
  - kinematyka bez iteracji (wzór zamknięty, wynik identyczny co do 0,0001° na 80 000 pozycjach)
  - emocja: punkt co 40 ms, jedno przeliczenie na punkt, bez blokad
  - JEDNA szybkość robota (SPEED = Menu → Ustawienia → Szybkosc) dla ruchów ręcznych i emocji; Wielkosc ruchu (ESCALE)
  - ustawienia zapisują się same w EEPROM 1,5 s po zmianie (z aplikacji i z LCD); GET → „SET k=v …”; zmiana na LCD → „EV CFG”
  - Przed emocją (EMOPREP / LCD „Przed emoc.”): nic / baza / szybkie bazowanie / auto (domyślnie).
    Auto: aplikacja z czujnikiem IMU („IMU 1” co 2 s) → powrót do bazy; bez niej → szybkie bazowanie.
  - bez talerza obrotowego oś obrotu stoi na 0 (emocja „Nie” = tylko głowa); JOG obrotu ignorowany
  - migracja ustawień: szybkość 100%, wielkość ruchu 100%, przed emocją: auto (reszta kalibracji zostaje)
  - ETEMPO/EVMAX/EDZV/EYAWV/EAMAX przyjmowane, ale nieużywane (zastąpione szybkością)

v0.12 – robot „żyje”: kompozytor ruchu
  - co 40 ms: emocja/baza + warstwy (oddech, kołysanie, spojrzenia „Życia”; mowa; słuchanie; patrzenie za twarzą),
    filtr płynności dla warstw i zmian bazy, emocja startuje i kończy się płynnie w bieżącym ruchu
  - miękka granica wychylenia (TMAX, domyślnie 15°): do 60% bez zmian, dalej łagodne dociśnięcie – rama nie jest szarpana
  - łagodniejsze przyspieszenia: emocje ~1100–2000 deg/s² (było do 3500), ruchy ręczne 2000 (było 3000)
  - nowe komendy: GAZE x y (−100..100, ~5/s), TALK 0..100 (~10/s), ATTN 0|1, EMO n [amplituda %],
    LIFE 0|1, LAMP 0..200 (żywość), TMAX 6..30, HSPEED 20..200 (szybkość bazowania); GET pokazuje hspd tmax life lamp
  - STOP i JOG wyłączają „Życie” do następnego polecenia ruchu (EMO, POSE, HOME, QHOME, LIFE 1)
  - po „Sen” robot śpi (bez ruchu) do pobudki/emocji; po bazowaniu sam wstaje do bazy
  - LCD → Ustawienia: Zycie, Maks.wychyl, Szybk.bazow
  - status „zajęty” = bazowanie, emocja albo ręczny ruch (spokojne „Życie” nie blokuje aplikacji)

v0.13
  - STILL <ms>: na chwilę głowa stoi dokładnie w bazie (bez „Życia”, mowy, patrzenia) – czysty pomiar poziomu z IMU
  - od tej wersji aktualizacje wgrywa telefon (aplikacja v0.23 → Ustawienia → Aktualizuj robota), przez bootloader Arduino Mega

v0.14 – „jak żywy” + nowa mechanika (testowane w simavr, ATmega2560)
  - USUNIĘTE szarpanie: taśma WS2812 (której nie ma) wyłączała przerwania na 1,8 ms co 33 ms → silniki
    i serwa drgały. Teraz bez taśmy (Liczba diod = 0) nic nie jest wysyłane. Pomiar: impuls kroku 1,87 ms → 0,10 ms.
  - EV BOOT po starcie (aplikacja wie, że trzeba zbazować).
  - Obrót: koło 112 z. zewnętrzne (kierunek odwrócony domyślnie, YAWINV), limit ±110° (YAWLIM), 80°/s, łagodne
    przyspieszenie. Bazowanie obrotu do krańcówki z tyłu (−118°), potem na przód. Brak krańcówki → szyja działa,
    obrót wyłączony do następnego bazowania (EV WARN).
  - Emocje z rozmowy (amplituda < 100) oraz Sen/Pobudka startują od razu – bez bazowania przed emocją.
  - „Nie” i „Złość” – drżenie głową, kopuła tylko lekko (jest ciężka).
  - Spojrzenia: oczy prowadzą (EV LOOK → aplikacja), głowa po EYELEAD ms (dom. 150), kopuła jeszcze później;
    krzywa z małym zamachem i dobiciem. Przy mowie, emocji, twarzy i słuchaniu – wraca na środek.
  - Płetwy: do 120°, cisza w spoczynku (bez impulsów po 1,5 s), ruch wtórny (za spojrzeniem, w rytm mowy, słuchanie,
    zaskoczenie), FTRIM / FINV.
  - Światło 2 strefy (HE0, HE1 – taśmy 12 V jednokolorowe): oddech, emocje, mowa, sen, jasność z czujnika światła.
  - Wentylator (FAN): przy zasilonych silnikach (dom. 60 %), rozruch 0,4 s pełną mocą, 30 s wybiegu.
  - Czujniki (domyślnie wyłączone, SENSON): A8 stuknięcie → zaskoczenie / pobudka; A9 fotorezystor → cień = zaciekawienie,
    ciemno 1 min = zasypia, jasno = pobudka; A10 magnes → radość („karmienie”).
  - Nowe komendy: YAWINV, YAWLIM, FAN, LIGHT, SENSON, SENS, AUTOSLEEP, EYELEAD, FLAPLIFE, SERVOIDLE, FTRIM, FINV,
    STARTLE, SLEEP, WAKE. Zdarzenia: EV BOOT/LOOK/SLEEP/WAKE/KNOCK/FEED/DARK/BRIGHT/SHADOW/WARN.
  - EEPROM cfgVer 14: po wgraniu ustawienia zostają, dochodzą nowe (obrót 112 z., odwrócony, YAWON 1, Liczba diod 0).

v0.15 – naprawa bazowania (2026-12-10)
  - Krańcówka „ciągle wciśnięta” na starcie bazowania blokowała je na zawsze (obrót odjeżdżał bez końca, szyja stała).
    Teraz odjazd ma limit: korba 25° (potem błąd „Kn stale wcisnieta”), obrót 30° (potem obrót wyłączony, szyja bazuje dalej).
  - Typowa przyczyna: krańcówka obrotu niepodłączona przy ustawieniu „Krancowki NC”, albo KW10 podłączona na styk NC.

v0.16 – „jak żywy” cz. 2 + NAPRAWA kierunku (2026-12-10, testowane w simavr)
  - NAPRAWA (błąd od dawna, także 0.13): po starcie pin DIR nie był ustawiany, a firmware zakładał kierunek „+”.
    Pierwszy ruch w górę po włączeniu płyty jechał w DÓŁ – np. głowa siedząca na krańcówkach: korby wciskały się
    w krańcówki, buczały i trzeszczały. Teraz pierwszy ruch zawsze ustawia pin.
  - Bazowanie z głową na krańcówkach: łagodny start (5°/s → pełna) i korby po kolei, gdy wszystkie 3 wciśnięte.
  - Śledzenie twarzy: góra/dół = kiw (do ±15°) + unoszenie (±8 mm), bliskość (GAZE x y c) → wychyla się / cofa. GZCFG.
  - Suwaki „Życia” (LIFECFG): oddech, kołysanie, częstość i zasięg spojrzeń, obrót, płetwy, tempo. Kołysanie z płynnego szumu.
  - Nastrój z aplikacji (MOOD energia nuda): tempo i siła „Życia”, znudzony rozgląda się częściej.
  - Gesty (GEST 1..14): mhm, myśli, wdech, ziewanie, przeciąganie, westchnienie, mucha, otrzepanie, równowaga,
    zawroty, nachylenie, w górę, płetwa, skinienie – dodawane do „Życia”, z płetwami.
  - Przyzwyczajanie: kolejne STARTLE coraz słabiej, po 6 szybkich EV ANNOYED + Złość.
  - EEPROM cfgVer 16 (ustawienia zostają, dochodzą nowe).

=== v0.17 (2026-12-10) – taśma RGB 12 V, powrót do „Życia” ===
Podłączenie taśmy RGB (wspólny +12 V): +12V → HEATER1 „+” (lewa śruba), R → HEATER1 „−” (pin 2),
G → HEATER2 „−” (pin 3), B → HOT_BED „−” (pin 4). Tryb RGB domyślnie włączony (RGBMODE 1).
Kolory emocji: spokój = kolor spokoju (domyślnie cyjan iX), radość żółto-pomarańczowa pulsuje, złość czerwona migocze,
smutek przygaszony niebieski, zdziwienie biały błysk, ciekawość turkus, taniec tęcza, mowa puls z głosem,
słuchanie zieleń, sen granatowy oddech, pobudka granat → świt. Płynne przejścia.
Nowe komendy: RGB r g b [efekt] [s] | RGB AUTO | RGBQ | FLASH r g b [ms] | CALM r g b | RGBSEC s | RGBMODE 0|1 |
HOLDT s (pozycja z aplikacji wraca do środka po s sekundach, domyślnie 25) | KEEP 0|1 („zostań tak”) | GEST 15/16/17 (płetwy).
Zdarzenia: EV BACK, EV RGB AUTO. Ustawienia: cfgVer 17 (stare ustawienia zostają, dochodzą nowe pola).
Test simavr: kolory, powrót koloru po czasie, mignięcie, HOLDT/KEEP, sen/pobudka, 2 strefy, gesty płetw, regresja t1–t10.

v0.18 – płetwy: pełny zakres i pełna regulacja
  - FEND <zamkL> <otwL> <zamkP> <otwP>: kąt serwa (0..180) dla „zamknięta” i „otwarta”, osobno dla każdej płetwy,
    dowolny kierunek (zastępuje trym ±30° i odwracanie; FTRIM/FINV działają dalej i przeliczają krańce)
  - po aktualizacji z 0.17 krańce liczone z dawnego trymu – płetwy stoją tam, gdzie stały
  - FLAP l r [ms] (12 = zamknięta … 120 = otwarta) trzyma pozycję (S.holdSec s, 0 = do odwołania);
    wcześniej „Życie” po chwili nadpisywało płetwy – nie dało się nimi sterować. FLAP FREE = oddaj „Życiu”
  - FLAP działa też bez bazowania szyi
  - impuls serwa 500..2500 us (było 544..2400) – serwo dochodzi do końców zakresu
  - LCD Ustawienia: „Pl.L zamk / Pl.L otw / Pl.P zamk / Pl.P otw” (płetwa jedzie do ustawianego krańca)
  - CFG: fcl fol fcr for
  - test simavr: FLAP trzyma się 5 s+, FEND 0/180 → 505/2505 us, FLAP FREE wraca, GEST 15 przejmuje, bez HOME działa
