# IX IMU Display Pro (Android) — v0.32

## v0.32 (Robot X, firmware v0.17 – bez zmian)
- **Charakter: żartowniś.** Ustawienia → Asystent X → GŁOS ROBOTA → „Charakter”: suwaki **Żartobliwość** i **Gadatliwość**,
  przyciski „Rozśmiesz mnie” i „Powiedz coś”.
- Śmieszne odpowiedzi na komendy, czasem przekomarzanie („Nie chcę… żartuję, już się robi”).
- Wygłupy całym ciałem: czkawka, kichnięcie, chrapanie, obraza, przegrzanie, taniec, błąd 404, mucha.
- Sam się odzywa, gdy ktoś jest obok (8–22), wg suwaka Gadatliwość.
- Głosem: „Robot, rozśmiesz mnie”, „…wygłupiaj się”, „…bądź poważny” (30 min), „…wyluzuj”.
- AI (Groq/Xiaozhi) dostaje nowy, żartobliwy charakter (najpierw pomaga, potem żart).


**iX AI Software**

## v0.31 (Robot X, firmware v0.17 – bez zmian)
- **Słowo budzące „Robot”** (DE „Roboter”, wołacz „Robocie”) – domyślne; dłuższe słowo, Vosk rozpoznaje je pewniej niż „X”.
  W karcie GŁOS wybór: „X” / „Hej X” / „Robot”. Przy „Robot” nadal działa też „X”. Wszystkie podpowiedzi, okno komend
  i odpowiedzi głosem używają wybranego słowa („Robot, co umiesz?”).
- versionCode 37.

## v0.30 (Robot X, firmware v0.17 – bez zmian)
- **Poprawka „głuchego” robota**: stan „mówi” zapisywał się na stałe (np. po przeczytaniu listy albo przypomnieniu) i ucho ignorowało
  wszystko – także po aktualizacji. Teraz stany chwilowe (mówi / słucha / myśli) nie są wczytywane po starcie, a po każdej mowie stan wraca sam.
  Ucho pomija dźwięk tylko wtedy, gdy robot naprawdę mówi.
- **Widać, co robot słyszy**: karta GŁOS pokazuje „Słyszę: …” i dlaczego nic się nie stało (brak „X”, „X” za cicho – z pewnością i progiem,
  nie rozpoznano komendy, robot mówi). Na brzuchu dymek „👂 …” (przełącznik „Pokazuj na brzuchu, co słyszę”, domyślnie wł.).
- Podpowiedź w karcie GŁOS: zdanie zaczynamy od „X” („iks”).
- versionCode 36.

## v0.29 (Robot X, firmware v0.17 – bez zmian)
- **Robot mówi bez internetu** (tryb 🤖 Robot): krótkie odpowiedzi głosem na każdą komendę („Patrzę w lewo”, „Kolor: zielony”, „Dobranoc”).
  Wybór odpowiedzi w karcie GŁOS: Piknięcia / Piknięcie + mowa (domyślnie) / Tylko mowa. Gdy nie zrozumie – mówi, co powiedzieć.
- **Proste pytania offline** (PL/DE): która godzina, jaki dziś dzień, jak się masz, kim jesteś, jak masz na imię, co umiesz / pomoc, opowiedz kawał,
  jaka pogoda (ostatnie dane), ile baterii, co robisz, ile masz lat, pochwały („brawo”, „jesteś super”). W trybie AI te pytania obsługuje AI.
- **Nowa karta GŁOS ROBOTA** (Asystent X): gotowe głosy (Klasyczny, Mały robot, Duży robot, Retro 8-bit, Metalowa puszka, Ludzki),
  wysokość 40–200 %, tempo, efekt robotyczny: brzęczenie (Hz + siła), metal (puszka), cyfrowość (8-bit), wybór głosu Androida
  (★ jakość, offline / 🌐), „Posłuchaj”, skrót do danych głosu. Jeden głos dla trybu Robot, Groq, przypomnień i powiadomień.
- Głos automatycznie wybiera najlepszy głos **offline**. Zdania nie nachodzą na siebie i nie gubią się (poprawka Tts).
- Po mowie robot wraca do poprzedniego stanu (np. snu).
- versionCode 35.


## v0.28 (Robot X, firmware v0.17)
- **Słuchanie bez „X”** – 3 przełączniki (łączone): rozmowa po „X” do ciszy (10–120 s, „dziękuję/koniec”), gdy patrzysz na robota (kamera), zawsze słucha
  (opcja: „stop/tak/nie” tylko z „X”). Stan słuchania w karcie GŁOS, dymek na brzuchu.
- **Pamięć X** (Pamiec.kt): osoby (kim jest, urodziny, co lubi, notatki, głos), fakty, notatki, zakupy, zadania, przypomnienia (terminy słownie PL/DE:
  „za 10 minut”, „jutro o dziewiątej”, „24 grudnia o 18”, „morgen um acht”, powtarzanie). Przypomnienia i urodziny głosem + na brzuchu, aż „X, dobrze”.
  Komendy offline (tryb Robot): zapamiętaj / zanotuj / dodaj do zakupów / przypomnij → dyktowanie; co mam kupić, zadania, przypomnienia, kto ma urodziny, kim jestem.
- **Asystent uczy się**: narzędzia self.memory.remember / person / recall / forget / who_is_speaking; Groq dostaje kontekst pamięci; nowy charakter.
- **Kto mówi**: model głosu Vosk (assets/vosk/spk), nauka głosu każdej osoby (20 s), próg pewności, powitanie po imieniu; wpisy podpisane mówiącym.
- **Kopia**: eksport do Pobrane/IX_Robot, „Wyślij na komputer” (Quick Share/BT/mail), import (połącz/zastąp), kopia automatyczna 7 dni.
- **Porządek w menu**: „Asystent X” = GŁOS, AI, PAMIĘĆ X, OSOBY I GŁOSY; „Robot X” = STEROWNIK RUCHU + osobna karta ŚWIATŁO; lista komend w okienku.

## v0.27 (Robot X, firmware v0.17)
- **Dwa tryby głosu**: 🤖 Robot (bez AI, offline, odpowiedzi piknięciami/światłem/oczami) i 💬 AI (rozmowa jak dotąd + szybkie komendy równolegle).
- **Ucho offline (Vosk)**, słowo budzące „X” albo „Hej X”, czułość, okno kolejnych komend bez „X”, język PL / DE (komendy, rozpoznawanie Groq, głos Androida).
  Modele mowy w APK (`assets/vosk/pl`, `assets/vosk/de` – patrz `VOSK_MODELE.txt`), rozpakowanie raz, aktualizacje go nie kasują.
- **Ok. 60 komend** (głowa, gesty, emocje, płetwy, światło, stan, ustawienia, serwis, tryby), kilka w jednym zdaniu („X, kiwnij i zaświeć na zielono”).
  W rozmowie z AI czysta komenda wykonuje się od razu (Xiaozhi „stt”, Groq – bez pytania modelu); narzędzia AI nie dublują ruchu.
- **„Patrz w lewo/prawo” bez talerza**: oczy mocno w bok + przechył głowy; z talerzem dodatkowo obrót kopuły.
- **Taśma RGB 12 V**: karta światła (tryb RGB / 2 strefy, kolor spokoju, jasność, test R/G/B, odczyt koloru, czas koloru ręcznego).
- **Asystent**: nowe narzędzia `set_light`, `get_light` (wie, jakim kolorem świeci i dlaczego), `flaps`, `behavior`, `voice_mode`, `diagnose`, `home`;
  `look` (look_around, hold), `gesture` (ukłon, ziewanie…), `set_emotion` całym ciałem; status z pozycją głowy, światłem i trybem; nowy charakter X.
- **Powrót do „Życia”**: mina, stan i pozycja z aplikacji/głosu wracają same (suwak, domyślnie 25 s); „X, zostań tak” trzyma, „X, wróć” przywraca wszystko.
  Przyciski emocji nie zostawiają już miny na stałe.
- Biblioteki: `vosk-android 0.3.47`, `jna 5.13.0` (Maven Central, pobierane przy pierwszym buildzie). versionCode 33.

## v0.21 (Robot X, firmware v0.11)
- Ustawienia mieszkają w robocie: przy połączeniu aplikacja je czyta (GET), każda zmiana zapisuje się w robocie. Robot działa tak samo z telefonem i bez.
- Emocje: dwa suwaki – Szybkość robota i Wielkość ruchów; „Przed każdą emocją”: Auto / Nic / Do środka / Szybkie bazowanie.
- Emocja zmienia też twarz na ekranie; karta twarzy nie dubluje emocji, gdy robot jest połączony.
- Co 2 s aplikacja mówi robotowi, czy prostuje głowę czujnikiem IMU (i że jest połączona – „APP:OK” na LCD).

## v0.20 (Robot X, firmware v0.10)
- Nowa strona robota: na górze STOP / Szybkie bazowanie / Bazuj i stan zwykłymi słowami (z krańcówkami i odmowami robota).
- Zakładki: Sterowanie (jog z przytrzymaniem, krok 1/5/10), Emocje, Kalibracja (kroki 1–6), Ustawienia.
- Przed emocją: Auto / Nic / Do bazy / Szybkie bazowanie (EMOPREP). Auto: bez czujnika szybkie bazowanie, z czujnikiem baza + prostowanie.
- Brzuch: przycisk ROBOT w rogu → panel STOP, szybkie bazowanie, wyprostuj, schowaj/wyjdź, emocje z ruchem; klawisze emocji i SEN ruszają też głową.
- Kalibracja czujnika v2: test wyżej, ±12° w obie strony, wynik w stopniach.
- Poprawki: kropka dziesiętna w komendach, ramki FT232R, wysyłanie w tle, wykrycie odłączenia kabla, automatyczne łączenie, zgoda USB, poziomowanie i ustawienia działają też przy brzuchu, nazwy emocji zgodne z firmware, kąty rąk, usunięte stare skale.

## v0.19 (Robot X, firmware v0.9)
- Poziom głowy z IMU DK2: „Kalibruj IMU” (2 ruchy testowe, oś/kierunek/montaż wykrywane same), „Poziom = tu”, „Wyrównaj”.
- Korekta po emocji (domyślnie wł.) i pilnowanie poziomu w spoczynku co 15 s (opcja). Komenda LVL.
- Suwak przyspieszenia emocji (EAMAX) + przyspieszenie w Spokojnie/Normalnie/Żywo. „Prędkość ogólna” działa też na emocje.

## v0.18 (Robot X, firmware v0.8)
- Nowa sekcja „Płynność emocji”: tempo emocji, maks. prędkość korby, góra/dół i obrotu.
- Gotowe ustawienia: Spokojnie / Normalnie / Żywo.
- Ustawienia zapamiętywane i wysyłane do robota przy każdym połączeniu (ETEMPO, EVMAX, EDZV, EYAWV).

Budzi ekran gogli **Oculus Rift DK2** (płytka HDMI → MIPI) przez USB i wyświetla obrazy testowe przez HDMI.

## v0.6
- Brzuch: usta LED na górze, rząd widżetów (pogoda z animacją, Księżyc, planety), mocniejsze 3D (miękkie cienie, ramki, połysk), klawisze z dopasowanymi napisami; klawisze ODJAZDY i POGODA.
- Pogoda z internetu (Open-Meteo, bez klucza) wg lokalizacji telefonu albo Hamburg; animowane warunki: słońce, chmury, deszcz, śnieg, burza, mgła, noc z gwiazdami.
- Faza Księżyca i pozycje planet liczone w telefonie.
- Tablica odjazdów na DK2 (Deutsche Bahn, jak w CyberDecku): style DB / HVV LED / PKP, wyszukiwanie przystanku, przystanki w pobliżu (2,5 km), ulubione, odświeżanie co 30 s.
- Pogoda na DK2. Robot pokazuje informacje czasowo i wraca do oczu.
- Usta LED: Equalizer, Usta LED, Fala, Kratka — na brzuchu i/lub na DK2; ruszają się przy komunikatach (samogłoski szerzej).
- Dźwięki sci-fi (wygenerowane): start, kliknięcia, bipy, serwo, boing, ała, chichot, mruczenie, sen/budzenie, skan, alarm, „mowa” robota.
- Poprawka: koniec „kwadratów” przy odbijaniu oczu.

## v0.5.1
- Brzuch jako korpus robota od frontu: płyty pancerza, kratki, kable, śruby, moduły LCD (zegar, energia, temperatura, ruch, połączenie DK2), paski LED, wyświetlacz komunikatów (maszyna do pisania), metalowe klawisze 3D.
- 4 reaktory: Cyber iX, Przemysłowy (miedziane klamry, cewki), Plazma (kula z błyskawicami), Turbina (łopatki, gorący rdzeń).
- Śledzenie ruchu: całe oczy trzymają pozycję w przestrzeni (przechył, skręt, pochylenie) bez opóźnień + regulacja siły + „Wyśrodkuj”.
- Uderzenie: krótki błysk bólu, potem te same oczy zmniejszają się i odbijają od krawędzi, wracają, zawroty.

## v0.5 — brzuch robota i reakcje
- **Brzuch robota** (pełny ekran telefonu w stacji): rdzeń energii w kolorze emocji, zegar, data, bateria, temperatura, stan DK2, dymek z mową, przyciski emocji i akcji. Ustawienia: przytrzymaj logo IX 2 s.
- Dotyk brzucha: oczy patrzą na palec; szturchnięcie = zdziwienie; 3 szybkie stuknięcia lub kilka palców = łaskotanie (śmiech); przesuwanie = głaskanie.
- Siła uderzenia w płytkę: lekki dotyk „Miło”, stuknięcie „Hej!”, mocne uderzenie „Ała! To boli!” + oczy odbijają się od krawędzi jak piłeczki, potem zawroty.
- Kalibracja oczu: rozmiar, położenie X/Y, odstęp; efekty rysowane w środku gałek.
- Dopracowane style LED / ludzkie / kreskówkowe (głębia 3D, brwi, cień powiek, łza przy smutku, drżenie przy złości, podskakiwanie przy radości). Nowe stany: śmiech, ból.
- Niezależne oczy (mruganie, oczko, mikroruchy) w układzie „2 oczy” — dla pełnego trybu (iPad/Mac/Pi/firmware).

## v0.4 — robot na biurku
- Nowa zakładka **Robot** (panel sterowania) i źródło **Oczy robota**.
- 4 style oczu: Cyber iX, Robot LED, ludzkie, kreskówkowe; 7 kolorów; 1 oko na połówkę panelu albo 2 oczy.
- Emocje: neutralny, radość, smutek, złość, zdziwienie. Stany: sen, ładowanie, skanowanie, błąd, słucha, mówi, zawroty, gorąco, myśli, zmęczony.
- Automatyczne mruganie i rozglądanie, patrzenie wg IMU albo twarzy (przedni aparat, offline).
- Reakcje: stuknięcie w płytkę (zdziwienie, budzenie), potrząśnięcie (zawroty), ładowarka (animacja), słaba bateria (zmęczenie), temperatura (gorąco).
- Sen w nocy (godziny do ustawienia) z przyciemnieniem ekranu DK2.
- Tryb robota: po zadokowaniu telefonu od razu oczy na DK2.
- Karta **Ekran DK2 (sprzęt)**: jasność panelu, czas świecenia (persystencja), port USB-A/J9, temperatura płytki.

## v0.3.1
- Osie IMU: ręczne mapowanie (prawo / przód / góra) i kalibracja automatyczna w 2 krokach.
- Kąty lotnicze: odchylenie, pochylenie, przechył w układzie ekranu trzymanego przed sobą.
- Lustro dopasowuje się do obrotu telefonu (poziomo / pionowo), nie robi się małe.
- Wybór „Lustro” najpierw prosi o zgodę na obraz w tle.

## v0.3 (combo: v0.2 obraz + v0.3 IMU + UDP)

**Zakładka Ekran**
- Treść na DK2: obraz testowy, lustro ekranu telefonu, zdjęcie, wideo (z dźwiękiem lub bez), tekst, kamera (tył/przód), myśliwiec 3D, panorama 360°.
- Obraz w tle: okno nakładki w usłudze, więc działa też po wyjściu z aplikacji (wymaga zgody „Wyświetlanie nad innymi aplikacjami”).
- Obrót 0/90/180/270°, auto-obrót z IMU (skokowo / płynnie), odbicia, dopasuj/wypełnij/rozciągnij, skala, przesunięcie, margines.
- Kolor: jasność, kontrast, gamma (Android 13+), nasycenie, temperatura barw.
- Nakładki: celownik, siatka, zegar, bateria. Menu sterowane przechyleniem (przechył = wybór, kiwnięcie = OK).
- Tryb HDMI (lista trybów zgłaszanych przez gogle), profile (DK2, Monitor, Projektor + własne).
- Podgląd na żywo w telefonie.

**Zakładka IMU**
- Dekodowanie pakietów DK2 (~1000/s), fuzja Madgwick, „Wyśrodkuj”.
- Myśliwiec 3D, wykresy żyroskopu i akcelerometru, poziomica, kompas, temperatura.
- Zapis CSV → Pobrane/iX AI Software.
- UDP: `IX,odchylenie,pochylenie,przechył,gx,gy,gz,ax,ay,az,blokada` — strefa martwa, blokada, 5–200 Hz (pod gimbal przez ESP32).

## v0.1
- Animowany ekran startowy: metalowe logo IX obraca się w 3D, potem błysk (dotknięcie = pomiń).
- Budzenie DK2: co 3 s komenda keep-alive (HID Feature 0x11, jak OpenHMD; zapasowo format DK1 0x08).
- Usługa w tle z powiadomieniem i przyciskiem **Stop**: działa przy wygaszonym telefonie.
- Autostart po podłączeniu gogli (2833:0021). Zaznacz „Zawsze”.
- Dwa tryby: **Telefon → DK2** (obraz z telefonu przez HDMI huba) i **Tylko budzenie** (obraz z innego urządzenia HDMI).
- Obrazy testowe: Siatka, Paski, Biały, Czarny, RGB, Gradient, Ostrość, Logo (rozdzielczość, Hz, strzałka „GÓRA”).
- Licznik pakietów IMU (pakiety/s) potwierdza, że gogle przyjęły komendę.
- Diagnostyka: log, odczyt raportów HID z płytki, **Udostępnij log**.
- Szybki kafelek „Obudź DK2”.

## Podłączenie
**Telefon → DK2:** hub USB-C: HDMI → HDMI płytki, USB-A → mini-USB płytki, PD → ładowarka, 5 V → płytka.
Jeśli Samsung włączy DeX, wybierz **„Dublowanie ekranu”**.

**Tylko budzenie:** HDMI ze źródła → płytka; telefon (OTG) → mini-USB płytki.

## Budowanie
Code on the Go: otwórz folder `IXIMUDisplayPro` i zbuduj. Bez zewnętrznych bibliotek.

## Dalej
v0.7: głos i AI (wymienny moduł: Xiaozhi + zapasowe AI). v0.8: OpenTrack, magnetometr i zakresy IMU. v0.8: pad/mysz Bluetooth, gra z myśliwcem. Na końcu firmware.

---
© iX AI Software

## v0.24 (versionCode 30) – firmware robota 0.14
- Łączenie z robotem bez resetu płyty (koniec zawieszania, robot zostaje zbazowany).
- Oczy prowadzą: robot zapowiada spojrzenie, oczy idą pierwsze, mrugnięcie przy dużym obrocie.
- Sen aplikacji = sen robota (i odwrotnie), reakcje twarzy na stuknięcie / „karmienie”.
- Ustawienia robota: obrót (odwrócenie, limit, test −10°/+10°), światło, wentylator, płetwy, oczy prowadzą, czujniki, pilot BT.
- Aktualizacja robota: log do pliku, ponawianie stron, wznawianie od nieudanej strony.

## v0.25 (versionCode 31) – firmware robota 0.15
- W środku firmware 0.15: naprawione bazowanie przy krańcówce obrotu „ciągle wciśniętej”.

## v0.26 (versionCode 32) – firmware robota 0.16
- Oczy: IMU „Żywe/Kulki”, ustawienia na rodzaj oczu, emocje, mruganie, mikroruchy. Czujniki telefonu, NFC, nastrój, gesty, dźwięki.
