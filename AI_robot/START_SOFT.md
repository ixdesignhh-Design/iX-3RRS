# Robot X – przekazanie: OPROGRAMOWANIE (stan 2026-12-11, firmware 0.18 / aplikacja 0.36)

**Jak zacząć:** wrzuć ZIP `Robot_X_przekazanie_soft_v0_36_fw_0_18` i napisz „Przeczytaj START_SOFT.md i zaczynamy”.
W tym czacie: **tylko soft** (firmware GT2560 + aplikacja Android). Obudowa/3D idzie w osobnym czacie.

## Zasady współpracy
- Po polsku, **krótko** (czytam na telefonie).
- **Tylko darmowe modele AI / usługi** (bez płatnych planów). Repo: GitHub `ixdesignhh-Design/iX-3RRS`, soft w `AI_robot/`, gałąź `main`.
- Licencja zastrzeżona: © iX Design Hamburg (`LICENSE`, `THIRD_PARTY_NOTICES.md` w repo).
- **Najpierw ustalamy, potem kodujemy.** Nie kazać mierzyć ponownie tego, co już zmierzone.
- ZIP-y i foldery z wersją w nazwie, podkreślenia (np. `IXIMUDisplayProRobot_v0_27`, `iX_Robot_Firmware_v0_17`); starej wersji nie nadpisywać. W firmware nazwa `.ino` = nazwa folderu.
- Aplikacja budowana w „Code on the Go” na telefonie (Galaxy S23 Ultra). Biblioteki **dozwolone, jeśli coś poprawiają** (od 0.27: Vosk + JNA z Maven Central), klasyczne View, nie Compose. applicationId bez zmian, versionCode +1 przy każdej paczce (teraz **42 / 0.36**).
- Styl aplikacji: iX AI Software, iOS 2026 (płynny, przezroczysty), 3D-przyciski, splash, menu ustawień, suwaki. Wygląd na końcu, funkcje najpierw.
- **Każdą zmianę firmware testować na simavr** (ATmega2560) przed wysłaniem; Kotlin sprawdzać kotlinc + android.jar (oczekiwane błędy tylko R).

## Aktualne wersje (w tym ZIP-ie)
| Element | Wersja | Folder |
|---|---|---|
| Firmware GT2560 | **0.18** (wgranie z telefonu: Ustawienia → Aktualizuj robota, albo z komputera) | `iX_Robot_Firmware_v0_18/` (+ `.hex`) |
| Aplikacja | **0.41** (versionCode 47) – modele Vosk (pl, de, spk) dodać wg `VOSK_MODELE.txt` | `IXIMUDisplayProRobot_v0_41/` |
| Model 3D (podgląd, three.js) | obudowa 0.7.2 | `Robot_X_model_3D_v0_7_2.html` |
Pełna historia: `HISTORIA_START_TUTAJ_v0_32.md`.

## Sprzęt (ustalone)
- Elektronika w **podstawie** (GT2560, hub USB, LCD2004, wentylator 40 mm, DC 12 V). Do obracanej kopuły: 3 przewody NEMA szyi, USB, HDMI.
- **Obrót**: cała kopuła z szyją na łożysku 4", koło **112 z.** (zewnętrzne, kierunek odwrócony), zębnik 15 z. → YAWZ 112. **Jedna krańcówka** (z tyłu, ok. −118°) – wystarcza; druga niepodłączona (ewentualnie później na ESP32).
- **Płetwy**: 2 serwa (MG90S + podobne plastikowe), lewa Z-MAX (pin 32), prawa Y-MAX (pin 28), zasilanie z osobnej przetwornicy 5–6 V, masa wspólna.
- **Wyjścia 12 V**: HE0 = światło strefa 1, HE1 = światło strefa 2 (taśmy jednokolorowe cyjan), FAN = wentylator, BED = zapas.
- **Czujniki (podstawa)**: A8/T0 = stuknięcie KY-031, A9/T1 = fotorezystor KY-018 (S i −), A10/TB = kontaktron KY-025 (DO). Domyślnie wyłączone w aplikacji.
- Taśmy WS2812 **brak** (Liczba diod = 0). Listwa LED z lampki (16 diod, sterowanie liniami, nie adresowalna) – nie używamy.
- ESP32 (później) – przez hub USB prosto do telefonu: HC-SR04, 2 mikrofony cyfrowe (kierunek dźwięku), RC522, IR 1838, ewentualnie WS2812.
- Pilot Bluetooth (do zdjęć) – paruje się z telefonem, aplikacja mapuje przyciski na emocje.



## STAN PO 0.41 / 0.18 (2026-12-14) – najnowsze
Użytkownik: „strona się zacina, przy obracaniu ~2 kl/s, sterowanie nie do użycia”. Odtworzone w Chromium: 4,6 kl/s (1×), 2,6 (Retina).
- Strona: rozmycie tła (backdrop-filter) tylko na panelu bocznym – nie nad animowanym 3D; tło bez animacji; materiały Standard
  zamiast Physical; cienie PCF 1024 liczone tylko po ruchu; rysowanie tylko gdy coś się zmienia (oczy ~24 kl/s); automatyczne
  obniżanie jakości (gęstość pikseli, potem cienie), gdy klatka > 30 ms; DOM zmieniany tylko przy zmianie; komunikat kamery nie
  przebudowuje się co 100 ms. Sterowanie: w drodze zawsze tylko najnowsza pozycja (bez kolejki), pad do ~14/s.
- Telefon: ruch (pose, look, flap, stop, raw) od razu do kolejki USB, bez czekania na wątek ekranu; `RobotX.send` zostawia w kolejce
  tylko najnowsze POSE/LOOK/GAZE/FLAP; skaner rysowany poza wątkiem ekranu (`ScanArt.draw` @Synchronized), 480×360, jedna klatka
  na 100 ms dla wszystkich oglądających.
- kotlinc 0 błędów; strona bez błędów w Chromium. NIE sprawdzone na Macu/telefonie.

## STAN PO 0.40 / 0.18 (2026-12-13)
**Strona WWW robota** (ustalone: serwer w telefonie, Wi-Fi domowe, na razie bez hasła; internet i kamera domowa – następny krok).
- `WebServer.kt`: własny serwer HTTP (bez bibliotek) na porcie 8080, start w `RobotBus.init` (prefs `webOn`, domyślnie wł.),
  stop w `AppQuit`. Adres i przełącznik: Najważniejsze → „Strona WWW robota”. API: `/api/stream` (SSE 10×/s: pozycja, płetwy,
  emocja, mowa, wzrok, log), `/api/meta`, `/api/settings`, `/api/set`, `/api/act` (pose, look, flap, emo, gest, face, home, stop,
  sleep, wake, say, cmd = komenda jak głos, raw = konsola, see, vision), `/cam.mjpg?m=scan|cam` (skaner rysowany ScanArt / obraz
  z aparatu `Vision.lastColor`, tylko gdy ktoś ogląda).
- `WebUi.kt`: **wszystkie ustawienia** = rejestr kontrolek menu (switchRow, sliderRow, segRow, chipGrid, buttonRow, label
  w MainActivity zgłaszają się do `WebUi.reg`). Strona zmienia je tym samym kodem co dotyk. Wymaga otwartej aplikacji (MainActivity).
- `assets/web`: `index.html` (płynne szkło, animacje, cienie), model 3D v0.7.2 (`meshes.json` z pliku HTML modelu) z kinematyką
  3-RRS – rusza się jak robot, oczy rysowane na żywo (kierunek, mrugnięcia, emocje, mowa), three.js 0.160 offline (`lib/`).
- Sprawdzone: kotlinc 0 błędów; strona w Chromium z atrapą API (desktop i telefon): model, stan na żywo, ustawienia, pad głowy
  wysyła `pose`. NIE sprawdzone na telefonie.
- Następny krok (ustalone, ważne): dostęp przez internet + kamera domowa. Najprościej: Tailscale (darmowy) na telefonie i Macu –
  ten sam adres działa spoza domu; potem hasło.

## STAN PO 0.39 / 0.18 (2026-12-12)
Użytkownik: „na początku fajnie śledził, po chwili przestał i łeb znowu spada w dół; wyłączone usta i tak są”.
- **Głowa opada po chwili** – auto-poziomowanie (`RobotLevel`, domyślnie włączone: po każdym ruchu/geście i co 30 s) wysyła `LVL`,
  a firmware (`motionLevelFix`) przestawia licznik kroków NA STAŁE. Każdy niedokładny pomiar (Życie, spojrzenia, wychylenie do
  człowieka) dokładał się → po kilku minutach głowa w dół. 0.39: migracja `lvl39` wyłącza rxLvlAuto/rxLvlIdle/rxLvlAfterEmo;
  korekta max ±2° na raz i ±4° łącznie od bazowania. W Najważniejsze: przełącznik auto-poziomowania i „Wyprostuj głowę (bazowanie)”
  (HOME – kasuje zebrany błąd).
- **Usta** – rysowały się przy każdej mowie mimo wyłączenia (2D: ST_SPEAK, 3D: `mouthOn = mouthDk2 || speaking`, skórka HUD zawsze),
  a `mouthDk2` było osobne dla każdego stylu. Teraz wspólne i wyłączone = nigdy. Wyjątek: skórka „zdjęcie twarzy” – usta są częścią obrazu.
- kotlinc 0 błędów. NIE sprawdzone na robocie.

## STAN PO 0.38 / 0.18 (2026-12-12)
Użytkownik: „wcześniej głowa cały czas patrzyła na mnie, teraz patrzy w jedno miejsce, ruszam się – on dalej tam”.
- Przyczyny w 0.37: (1) „odpoczynek” – gdy cel przesunął się < 3°, po 8 s robot na 5 s przestawał śledzić (i od pierwszej klatki,
  bo licznik startował od 0); (2) wychylenie głowy i oczu ok. 2× słabsze niż do 0.36; (3) martwa strefa 2° + wolne wygładzanie;
  (4) zgubienie twarzy na 0,6 s puszczało głowę.
- 0.38: bez odpoczynku; nowy suwak **Siła obrotu głowy za człowiekiem** (`rxHeadGain`, domyślnie 250%) w Najważniejsze i Robot X;
  oczy: 250% = jak dawniej (g = faceGain/125); pion głowy ×0,6 i w dół max 0,5 (żeby nie opadała); martwa strefa 1°, szybsze
  wygładzanie; twarz zgubiona do 1,2 s – trzyma kierunek. GAZE co 120 ms przy zmianie, inaczej co 0,5 s.
- Firmware: obrót w bok (25°) tylko gdy talerz obrotowy włączony (`YAWON 1` i zbazowany), inaczej tylko przechył 10° (`gzRoll`).
- kotlinc 0 błędów. NIE sprawdzone na robocie.

## STAN PO 0.37 / 0.18 (2026-12-12)
Użytkownik: „z telefonem działa gorzej niż bez; łeb cały czas spada w dół; śledzenie nie działa we wszystkich oczach; menu – trzeba
skakać po kategoriach; po zamknięciu aplikacji coś świszczy w tle; AI gada w kółko to samo”. Firmware bez zmian (0.18).
- **Głowa w dół** – 0.36 mnożyło Y twarzy przez „Siłę śledzenia” 250% + paralaksa ze złym polem widzenia → GAZE y = 100 (15° kiwu
  w dół + dz −8) prawie zawsze. Teraz `Vision.aim()`: prawdziwe kąty (pole widzenia dłuższego/krótszego boku, odległość z twarzy,
  „Oczy wyżej niż aparat” domyślnie 10 cm – nowy klucz `headCm2`), osobno oczy (`faceX/Y`, siła 250% = naturalnie) i głowa
  (`RobotBus.headX/headY`, bez mnożnika, martwa strefa 2°, y w dół max 0.5). Stary FaceDetector też idzie przez `aimLegacy`.
  Auto-poziomowanie (`RobotLevel`) nie działa, gdy głowa śledzi (`RobotLife.gazeBusy()`) – wcześniej brało wychylenie za krzywiznę.
- **Z telefonem „martwy”** – GAZE szło non-stop i wyłączało rozglądanie się firmware. Teraz GAZE tylko przy zmianie / co 0,6 s, a gdy cel
  stoi > 8 s – 5 s przerwy, robot sam się rozgląda (gdy włączone „Własne zachowania” i nie ma „patrz na to”).
- **Śledzenie we wszystkich oczach** – `gaze`, `faceMirror`, `faceGain`, `imu*`, `jet*` są teraz wspólne (nie per styl); per styl tylko
  wygląd (`EYE_KEYS`). Migracja `gaze37`: gaze = Kamera, imuMode Wył./Żywe → Myśliwiec, faceGain > 300 → 250.
- **AI powtarza się** – mikrofon włączał się, zanim telefon dograł odpowiedź → robot słyszał sam siebie. Xiaozhi: po `tts stop` czeka na
  wybrzmienie (`VoicePlayer.drain`) + 0,6 s (unieważniane nową wypowiedzią). Groq: dogranie + 0,7 s, odrzuca zdanie podobne w 70% do
  ostatniej odpowiedzi.
- **Świszczy w tle** – usługa DK2 żyła dalej (piknięcia, AI, mikrofon). `AppQuit.quit()`: zamknięcie z listy ostatnich (przełącznik
  `quitOnSwipe`, domyślnie wł.), przycisk w powiadomieniu „Zamknij wszystko” i w menu.
- **Menu:** nowa kategoria **Najważniejsze** (15, pierwsza): tryb IMU, presety Myśliwca, śledzenie oczami/głową, odwrócenia, siła,
  Wzrok, cofanie, emocje, zachowania, piknięcia, „Wyłącz wszystko”.
- Sprawdzone: kotlinc z MediaPipe 0 błędów (VoiceCmd bez zmian – parser jak w 0.36). NIE sprawdzone na telefonie.

## STAN PO 0.36 / 0.18 (2026-12-12)
Ustalone z użytkownikiem: najpierw robot „jak żywy” i wszystkie funkcje, wygląd (płynne szkło) później. Kategorii menu NIE zmniejszać.
- **Emocje:** błąd znaku powiek (2D `EyesView.drawLids` i `face3d.agsl lidTop`) – złość wyglądała jak smutek i odwrotnie. Poprawione;
  w stylu Cyber brwi przy złości/smutku. Brwi, skórki, usta, mapowanie emocji ciała – sprawdzone, były dobre.
- **Myśliwiec** (imuMode 3, domyślny – jednorazowa migracja `jet36`): cały obraz oczu stoi w świecie (HUD): przesuw za obrotem/kiwaniem,
  trzymanie horyzontu, przechył w zakręcie, zbliżenie, przeciążenie, smuga, przewidywanie ruchu (ms), martwa strefa, powrót do środka,
  presety Ostro/Płynnie/Szalenie; opcjonalnie żywe źrenice. Ustawienia `jet*` osobno dla każdego rodzaju oczu.
- **Menu:** wstążka wszystkich kategorii nad kartami (przewijana, bieżąca podświetlona). Nowa kategoria **Wzrok robota** (14).
- **Brzuch:** klawisz BLOKADA → **WZROK** (skaner na brzuchu i na DK2, robot mówi co widzi). Blokada zostaje w menu; awaryjnie
  odblokowanie: przytrzymaj brzuch 3 s albo „Odblokuj” w menu (wcześniej po zablokowaniu nie dało się odblokować).
- **Wzrok (MediaPipe 0.10.26, offline, modele w `assets/vision` ~19 MB):** twarze, ciało 33 pkt, dłonie + gesty (kciuk, V, dłoń, ❤…),
  przedmioty 80 rodzajów (nazwy PL). Cel spojrzenia → `RobotBus.faceX/Y` (oczy + szyja GAZE). Przeliczenie aparat (brzuch) → oczy
  (suwak „Oczy wyżej niż aparat”, odległość z wielkości twarzy/barków). „Patrz na to / śledź to” (przedmiot w dłoni albo najbliżej
  środka), „przestań patrzeć”. Ręka szybko się zbliża / twarz za blisko → mina zdziwienia + `STARTLE` (cofnięcie). Podgląd jak ze
  skanera (krawędzie w kolorze robota, linia skanu, szkielety, ramki z nazwami, celownik) – menu, brzuch, DK2 (źródło 11 „Wzrok”).
  Głos PL/DE: „co widzisz / co to jest / co trzymam”, „patrz na to”, „przestań patrzeć”; AI: `self.camera.look`, `self.camera.track`.
  Stary FaceDetector zostaje dla Face ID (nauka/skan) i jako zapas.
- Sprawdzone: kotlinc z MediaPipe 0 błędów; test parsera – stare zdania bez zmian, nowe poprawnie. NIE sprawdzone: działanie na
  telefonie (brak Android SDK w czacie) – szybkość wzroku, kierunki Myśliwca (w razie czego „Odwróć kierunek”).

## STAN PO 0.35 / 0.18 (2026-12-11)
Pogoda i odjazdy – użytkownik: „pogoda tylko ogólnie Hamburg, czasem działa; przystanku nie da się zmienić, Hauptbahnhof nie znajduje,
w pobliżu nic; AI ma rozpoznawać »podaj najbliższe odjazdy z przystanku«”.
- Przyczyny: (1) v6.db.transport.rest po wyłączeniu HAFAS przez DB często nie działa (503/timeout), a błędy były ukrywane;
  (2) pogoda brała tylko ostatnią zapamiętaną lokalizację albo Hamburg; (3) napis stanu nie odświeżał się.
- Aplikacja 0.35 (firmware bez zmian 0.18): `Transit.kt` – zapas **Transitous (MOTIS, api.transitous.org)** do szukania, odjazdów
  i „w pobliżu” (id `tx:`), po awarii DB 10 min od razu Transitous, czytelne błędy i źródło danych na tablicy.
  `Sky.kt` – świeża lokalizacja telefonu (do 8 s), przycisk „Miejsce…” (stałe miasto, geokodowanie Open-Meteo), obiekt `Net`
  (błędy: brak internetu / serwis nie odpowiada / HTTP n). Głos: „odjazdy / autobus / przystanek / tramwaj / pociąg / metro”
  (PL) i „Abfahrt / Haltestelle / Bus / Zug / Bahn” (DE) → `depart` (mówi najbliższe odjazdy); AI (Groq/Xiaozhi) `show_departures`
  także z nazwą przystanku. kotlinc: 0 błędów; test z atrapą API (`tools/TransitTest.kt`) OK; prawdziwe API nie sprawdzone
  (sieć w czacie zablokowana).
- Do testu u użytkownika: „W pobliżu”, wyszukanie „Hauptbahnhof”, „Miejsce…” dla pogody, głosem „Robot, odjazdy”.

## STAN PO 0.34 / 0.18 (2026-12-11)
Płetwy – użytkownik: „nie idzie ich wyregulować ani sterować, środek tylko kawałek; musi być pełny zakres i pełna regulacja”.
- Przyczyny: (1) „Życie” 25×/s nadpisywało ręczne FLAP – płetwy od razu wracały; (2) środek tylko ±30°;
  (3) płetwy z aplikacji/głosu wymagały bazowania szyi; (4) impuls serwa 544–2400 us – bez końców zakresu.
- Firmware 0.18: krańce `FEND` (zamknięta/otwarta, każda płetwa, 0–180°), FLAP trzyma się, FLAP FREE, działa bez bazowania,
  impuls 500–2500 us, LCD: 4 pozycje krańców. Migracja z 0.17 bez skoku. simavr OK, stare testy bez zmian.
- Aplikacja 0.34: w karcie płetw 4 suwaki krańców (płetwa jedzie do ustawianego miejsca), 2 suwaki sterowania (% otwarcia),
  Zamknij/Otwórz/Machnij/„Oddaj Życiu”; firmware 0.18 w assets. kotlinc z zasobami: 0 błędów.
- Do testu u użytkownika: wgrać robota (Ustawienia → Aktualizuj robota), ustawić krańce, sprawdzić machanie głosem.

## STAN PO 0.33 / 0.17 (2026-12-11)
Poprawki błędów (bez nowych funkcji), versionCode 39:
- **Zakładki nie podświetlały się** (wszystkie GlassSegmented: Sterowanie/Emocje/Kalibracja/Ustawienia, Robot/AI, mózg, pamięć, obrót…):
  `select()` wołane przed pomiarem animowało wskaźnik do 0 i po 360 ms nadpisywało pozycję → zawsze 1. zakładka. Naprawione w `Glass.kt`.
  `chipGrid` w siatkach wyboru od razu podświetla kliknięty element (np. kolor tęczówki nie przebudowywał strony).
- **Dwa głosy naraz:** w trakcie rozmowy AI ucho Vosk też wykonywało i *mówiło* odpowiedź offline (Xiaozhi/Groq odpowiadały równolegle).
  Teraz: podczas rozmowy AI Vosk milczy (komendy robi AI przez onAiText), w Xiaozhi szybkie komendy bez własnej mowy, Tts czeka aż Xiaozhi skończy,
  odpowiedź Groq z przerwanej rozmowy / po zmianie mózgu nie jest wypowiadana, stare połączenie Xiaozhi nie zamyka nowego,
  Tts obsługuje `onStop` (wcześniej po „stop” ucho zostawało głuche: „pominięte – robot mówi”), Vosk oddaje mikrofon na całą rozmowę Groq.
- Nagłówek aplikacji pokazywał „v0.12” – poprawione na v0.33.
- Sprawdzone kotlinc 1.9.24 + android-all 14 + zasoby (R): **0 błędów**.

## STAN PO 0.32 / 0.17 (2026-12-11)
- Charakter: żartowniś (Humor.kt) – suwaki Żartobliwość/Gadatliwość, wygłupy ciałem, „Robot, rozśmiesz mnie / bądź poważny”. Na zrzucie karta działa.
- **Test użytkownika:** tryb Robot „głupi” – trzeba mówić konkretnymi słowami (Vosk z gramatyką ~300 słów + reguły). Wyjaśnione: to lista komend, nie AI.
- **Groq: błąd HTTP 429** (limit tokenów, model `openai/gpt-oss-120b`, darmowy klucz) **zanim użytkownik zadał pytanie**. Przyczyna (z kodu
  GroqAi.ask): każde wysłanie = persona + ~50 narzędzi (AiTools.openAiList) + pamięć + historia ≈ 6–7 tys. tokenów, a darmowy limit gpt-oss-120b
  ≈ 8 tys./min; przy wywołaniu narzędzia drugie wysłanie → 429. Mikrofon Google mógł też złapać szum/TV. Na zrzucie „Mózg robota” = Xiaozhi.
- Użytkownik: **„Nie chcę żadnych płatnych modeli.”** (darmowy klucz Groq jest OK).

### DO ZROBIENIA – później: płynne szkło (AGSL, przelewanie przy przechyle), YouTube na DK2 (klucz YouTube Data API), Groq oszczędnie (dawniej „0.33/0.35”; nie zaczęta, czeka na „tak”)
1. Groq oszczędnie: narzędzia wysyłane wg tematu zdania (ruch / światło / pamięć / muzyka / telefon / ekran) zamiast wszystkich ~50, krótsza
   persona i historia (pilnować, by nie ciąć pary tool_calls ↔ tool), mniejsze max_tokens.
2. Przy 429/413: automatycznie zapasowy darmowy model (np. `meta-llama/llama-4-scout-17b-16e-instruct`, `llama-3.1-8b-instant` – sprawdzić aktualne
   darmowe limity na console.groq.com), czytelny komunikat głosem, w tym czasie działają zwykłe komendy.
3. Dalej: lepsze słyszenie (Google SpeechRecognizer – już w trybie Groq; Vosk tylko do „Robot”), rozmowa bez ponownego „Robot”.
4. Opcja offline (do ustalenia): mały darmowy model na telefonie (Gemma / Qwen ~1–2 GB, MediaPipe LLM / llama.cpp) gdy brak internetu.
- Porównanie omówione: Groq (to NIE Grok xAI) lepszy od Xiaozhi do sterowania i po polsku; Xiaozhi wysyła głos na serwery w Chinach.

### Pomysł: radar obecności (czeka na decyzję)
- Użytkownik chce radar, który **wykryje 3 osoby i ich położenie** → **HLK-LD2450** (24 GHz, do 3 celów, X/Y w cm, ~6 m, ±60°, UART 256000).
  Słabość: nieruchomą osobę może zgubić (ewentualnie + LD2410 do samej obecności).
- Propozycja: montaż **na podstawie** (nieruchomo, przodem do pokoju), podłączenie **do wolnego UART GT2560** (wariant A, firmware + simavr) zamiast
  ESP32-C6 przez BLE (wariant B). Użycie: głowa za najbliższą osobą, liczenie osób, powitania, Humor.tick tylko gdy ktoś jest, mapa na brzuchu.
  Użytkownik jeszcze nie potwierdził montażu i wariantu.
- Wi-Fi CSI (ESP32-C6, esp-csi) omówione – możliwe jako eksperyment, słabe dla nieruchomych osób.

## STAN PO 0.31 / 0.17 (2026-12-11)
- Słowo budzące „Robot” (domyślne, „X” dalej działa). Czekamy na test 0.30/0.31: co pokazuje „Słyszę”, czy odpowiada na „Robot, która godzina?”.

## STAN PO 0.30 / 0.17 (2026-12-11)
- Użytkownik wgrał 0.29: robot nie odpowiadał (mikrofon działał). Naprawiony zapisany na stałe stan „mówi” + podgląd „Słyszę: …” w karcie GŁOS
  i na brzuchu. Czekamy na test: co pokazuje „Słyszę”, czy odpowiada na „X, która godzina?”.

## STAN PO 0.29 / 0.17 (2026-12-10, noc)
- Zrobione: robot MÓWI w trybie Robot bez internetu (piknięcie + mowa), proste pytania offline, karta GŁOS ROBOTA (gotowe głosy, wysokość,
  tempo, brzęczenie, metal, 8-bit, wybór głosu offline). Czekamy na testy: brzmienie, głos PL offline w telefonie, rozpoznawanie pytań.

## STAN PO 0.28 / 0.17 (2026-12-10, noc)
- Zrobione: słuchanie bez „X” (3 tryby), Pamięć X (osoby, urodziny, zakupy, zadania, przypomnienia, kopia), rozpoznawanie mówiącego po głosie,
  porządek menu. Czekamy na testy użytkownika (modele pl/de/spk w assets, nauka głosu, przypomnienia).
- Zasada: karty zawsze w odpowiedniej kategorii menu (CAT_MAP w MainActivity) – użytkownik nie chce szukać.

## STAN PO 0.27 / 0.17 (2026-12-10, 19:30)
- Zrobione: taśma RGB z kolorami emocji, asystent zna i ustawia kolor, tryby głosu Robot/AI, ucho offline „X” (Vosk, PL/DE), ok. 60 komend,
  powrót do „Życia” (mina/stan/pozycja), „zostań tak”/„wróć”. Szczegóły: HISTORIA_START_TUTAJ_v0_27.md.
- Talerz obrotu: później (drukarka Neptune 4 Max – błąd Klippera zawsze w tym samym miejscu). Koła: na razie nie.
- Czekamy na wyniki testów użytkownika (modele w assets, build, słowo „X”, kolory, komendy).

## AKTUALIZACJA 2026-12-10 18:20
- Taśma RGB podłączona: **„+” na lewej śrubie POTWIERDZONE** (świeci czerwony z HEATER1 przy fw 0.16). Niebieski na HOT_BED podłączony (fw 0.16 go nie steruje).
  **Zielony NIE podłączony** – brak rozłącznej wtyczki 2-pin do HEATER2 (użytkownik kupi, raster 5,08 albo 3,81 mm do zmierzenia).
- Robot wstępnie złożony, kopuła pomalowana (ciemna, biały pasek, logo), ekran na górze, telefon w uchwycie z ładowaniem bezprzewodowym na brzuchu.
  Na próbę założone 2 duże koła na podstawie – pytanie otwarte: jakie silniki, czy robot ma jeździć (wtedy obowiązkowo czujniki krawędzi IR w dół + HC-SR04).
- ESP użytkownika: ESP32-S3-N16R8 DevKitC (2× USB-C) → czujniki w podstawie przez hub USB (HC-SR04, 2 mikrofony PDM – kierunek dźwięku, IR, WS2812);
  GOOUUU ESP32-S3-CAM V1.5 → kamera w głowie (wykrywanie twarzy na płytce); ACEBOTT ESP32-Max V1.0 (format Uno) + HW-130 (2× L293D, ok. 0,6 A/kanał) → jazda (tylko małe silniki DC).

## STAN NA KONIEC CZATU (2026-12-10, 17:15)
- Wgrane: firmware 0.16 + aplikacja 0.26. Użytkownik: „robot dużo lepiej reaguje na ruch”. Talerz obrotu jeszcze NIE wydrukowany → „Obrót kopuły zamontowany” WYŁ.
- (ZROBIONE w 0.17/0.27) taśma RGB 12 V (4 przewody, wspólny +12V) z kolorami emocji.
  - Podłączenie (rysunek `docs/Tasma_RGB_podlaczenie.png`): +12V → HEATER1 „+” (lewa śruba), R → HEATER1 „−” (pin 2), G → HEATER2 „−” (pin 3), B → HOT_BED „−” (pin 4).
  - „+” = lewa śruba – POTWIERDZONE (taśma świeci na czerwono).
  - Plan kolorów: spokój cyjan iX (oddech), radość żółty/pomarańczowy pulsujący, złość czerwony migot, smutek przygaszony niebieski, zdziwienie biały błysk, ciekawość turkus fala, mowa – puls z głosem, słuchanie delikatny zielony, sen granat wolny oddech, pobudka granat→świt. Płynne przejścia.
  - Aplikacja: kolor spokoju (wybór), jasność, test kanałów R/G/B, przełącznik trybu „RGB na HE0/HE1/BED” (zamiast 2 stref jednokolorowych).
  - Firmware dziś: lightTask steruje HE0 i HE1 tym samym oddechem (2 strefy), BED wolny; stary tryb rgb12v używał HE0/HE1/FAN – przerobić na HE0/HE1/BED.
- Do zmierzenia przez użytkownika: złącza FAN1/FAN2/FAN3 i PWM_FAN („+ − S”) – czy sterowane (pin 7 przełącza minus = wariant A) czy „S” to tylko sygnał 5 V (wariant B → przenieść wentylator, zmienić pin). Złącze 4-pin bez opisu obok PWM_FAN – nieznane (prosić o zdjęcie z bliska).
- Mapa złączy płyty: `docs/GT2560_zlacza_Robot_X.png` (numerki na zdjęciu + tabela). Styl rysunków: poziomo, ciemne tło, tylko 2 akcenty (cyjan = wolne, pomarańczowa obwódka = sprawdzić) – użytkownik NIE lubi wielu kolorów i długich pionowych obrazków.
- Sprzęt omówiony: sprężyny pod platformą (3 naciskowe co 120° między przegubami, ok. 2 N każda) + odbojnik korby 2° pod krańcówką – temat do czatu 3D.
- Czujniki z zestawu użytkownika (do ESP32 później): HC-SR04, RC522 + brelok, IR 1838, 2 mikrofony cyfrowe (DATA/CLK), KY-037/038, joystick, OLED 0,96/0,91, TFT 1,8", ESP32-C6, pilot BT (już obsłużony w aplikacji).
- Narzędzia z tego czatu: `tools/harness.c` (simavr: silniki, krańcówki z AVR_IOCTL_IOPORT_SET_EXTERNAL, serwa, PWM, PING), `tools/build.sh` (avr-gcc + ArduinoCore-avr + Adafruit_NeoPixel), skrypty testów `tools/t*.txt`, `tools/FakeBoot.kt` (test wgrywania), `tools/*.py` (rysunki płyty, PIL).

## Do sprawdzenia po wgraniu 0.16 / 0.26 (czekamy na wyniki użytkownika)
0. Bazowanie z głową siedzącą na krańcówkach (naprawiony kierunek pierwszego ruchu), talerz obrotu jeszcze niewydrukowany → „Obrót kopuły zamontowany” WYŁ.
0b. Oczy: tryb IMU „Żywe/Kulki” (koniec „myśliwca”), osobne ustawienia na rodzaj oczu, emocje (złość!), mruganie w skórkach pełnoekranowych.
0c. Czujniki telefonu, NFC, nastrój, gesty, przytakiwanie, dźwięki – odczucia użytkownika.
1. Czy zniknęło szarpanie/drgania (przyczyna: WS2812 wyłączało przerwania).
2. Łączenie telefonu bez zawieszania płyty i bez utraty bazowania.
3. Kierunek obrotu (przycisk „Obrót −10°” → krzywka do krańcówki) i bazowanie obrotu.
4. Płetwy: środki (FTRIM), cisza w spoczynku, ruch wtórny.
5. Spojrzenia: oczy → głowa → kopuła, mrugnięcie przy dużym obrocie.
6. Sen aplikacji ↔ sen robota; czujniki po podłączeniu.
7. Aktualizacja z telefonu przy następnej wersji (log w `Android/data/design.ix.imudisplaypro/files/robot_flash_log.txt`).

## Następne pomysły (nie zrobione)
- Klaśnięcie z mikrofonu (mikrofon zajęty przez asystenta – trzeba wspólnego odczytu poziomu).
- Sprężyny pod platformą głowy (3 naciskowe co 120° między przegubami) + odbojnik korby 2° pod krańcówką – czat 3D.
- Szturchnięcie głowy z IMU DK2 → STARTLE (komenda już jest w firmware).
- Limity ruchu zgodne z nowym kołnierzem (SHELL – tablica w `limits_shell.h` jest jeszcze dla starej skorupy v5!).
- ESP32: odległość (nachyla się / cofa), kierunek dźwięku, RFID (powitanie po imieniu), pilot IR.
- Kamera UVC w DK2, porównanie IMU telefon↔DK2, podgląd 3D na żywo, tryb koncertowy.

## Narzędzia (dla Claude)
- Firmware: avr-gcc + ArduinoCore-avr + Adafruit_NeoPixel; simavr (libsimavr) z własnym harness.c: wirtualne silniki (liczenie kroków), krańcówki (AVR_IOCTL_IOPORT_SET_EXTERNAL – inaczej simavr nadpisuje podciągane piny), serwa, PWM, PING/PONG. ADC w simavr nie działa → `-DSIM_TEST` + komenda SIMLDR.
- Aplikacja: kotlinc 1.9 (-J-Xmx6g) + android.jar (android-34, Sable/android-platforms).
- Wgrywanie: test Stk500v2 na udawanym bootloaderze (FakeBoot) z zerwanym łączem → wznowienie od strony.
- Model 3D: `Robot_X_model_3D_v0_7_2.html` – IK = port `kin.cpp` (D 31, CR 40, RP 30, L 102,5, korba −56…+70, kula 41°).
