# Robot X – historia oprogramowania (stan na 2026-12-11, firmware 0.17 / aplikacja 0.32)

## v0.32 (aplikacja), firmware bez zmian 0.17 — 2026-12-11
Użytkownik: „a co z jego charakterem? żeby był żartobliwy, wygłupiał się”. Ustalone: suchary i gry słów, robotyczna ironia, wygłupy ciałem,
przekomarzanie; dla dorosłych; sam się odzywa z suwakiem, tylko gdy ktoś obok, w nocy cicho; „bądź poważny” wyłącza.
- Humor.kt (nowy): level() (Prefs.humor, 0 gdy seriousUntil), funnyReply() (śmieszne odpowiedzi na komendy PL), tease() (~8 %, „Nie chcę… żartuję”),
  antic() – 8 wygłupów: czkawka, kichnięcie, chrapanie, obraza, przegrzanie, taniec, błąd 404, mucha (GEST/emo/światło/Chirp/mowa z opóźnieniami),
  quip() (suchary, ironia, pora/bateria/pogoda, imię mówiącego), tick() z RobotLife: Prefs.chatty, 8–22, twarz < 2 min lub kontakt < 5 min,
  stan NONE, bez mowy/AI/dyktowania; odstęp 3…25 min ± 30 %.
- VoiceCmd: Act("humor", 0 poważny 30 min / 1 wyluzuj / 2 rozśmiesz / 3 obraza) PL+DE, przed regułą kawału; słowa w gramatyce; FUN_KINDS.
- Phrases Q_JOKE miesza nowe suchary. AiCore: nowy DEFAULT_PERSONA (żartowniś, najpierw pomaga, bez żartów w poważnych sprawach),
  stary zapisany jako PERSONA_031 i automatycznie zamieniany.
- MainActivity: w karcie GŁOS ROBOTA sekcja „Charakter”: Żartobliwość (70), Gadatliwość (40), przyciski Rozśmiesz mnie / Powiedz coś; komendy w ściągawce.
- Testy: kotlinc bez błędów; parser JVM – 14 zdań PL + 5 DE poprawnie (np. „opowiedz coś śmiesznego” → kawał, „przestań” → stop). Niesprawdzone na telefonie.

## v0.31 (aplikacja), firmware bez zmian 0.17 — 2026-12-11
Użytkownik: „lepsza byłaby komenda Robot”. Prefs.voiceWake 2 = „Robot” (domyślnie), VoiceCmd.wakeName()/isWakeWord(), słowa robot=/robocie=
(DE roboter=) dokładne – „tryb robota” i „robotem” nie budzą; „X” działa dalej. VoskEar liczy pewność także dla tych słów. Teksty UI/odpowiedzi
z wakeName(). Testy: kotlinc bez błędów, JVM: isWakeWord + parser.


## v0.30 (aplikacja), firmware bez zmian 0.17 — 2026-12-11
Użytkownik po wgraniu 0.29: „asystent nic nie mówi, mikrofon się rusza, ale nie odpowiada; na głównym ekranie nic”.
- Przyczyna (z kodu): VoiceCmd.onVosk odrzucał wszystko przy RobotBus.s.state == ST_SPEAK, a stan jest zapisywany w ustawieniach (Robot.kt
  toJson/fromJson). Tts.speak(c, t) {} (VoiceCmd.speak w 0.28, Pamiec – przypomnienia/urodziny) nigdy nie wracał ze stanu „mówi” → robot głuchy
  na stałe, także po aktualizacji. Druga możliwa przyczyna: mówienie bez „X” – ucho słyszy, ale nic nie pokazuje.
- Naprawa: fromJson nie wczytuje ST_SPEAK/LISTEN/THINK; Tts liczy zdania w drodze (isBusy) i po każdej mowie przywraca poprzedni stan;
  onVosk pomija dźwięk tylko przy Tts.isBusy() albo mowie AI.
- Diagnostyka: VoiceCmd.lastRaw/lastWhy/lastWake/lastThr → karta GŁOS „Słyszę: … → powód”; dymek „👂 …” na brzuchu (Prefs.showHeard, co 6 s).
- Testy: kotlinc (całość) bez błędów. Niesprawdzone na telefonie.


## v0.29 (aplikacja), firmware bez zmian 0.17 — 2026-12-10 (noc)
Użytkownik: rozpoznawanie działa „nie do końca”, w trybie Robot robot tylko gwiżdże – ma mówić normalnie BEZ internetu, głos lepszy i robotyczny,
z regulacją wysokości itd.; piknięcia mogą zostać dodatkowo.
- RobotVoice.kt (nowy): VoiceFx (ustawienia ix_voice: ring Hz, mix, metal, crush, voiceName; 6 gotowych głosów), FxProc (modulacja kołowa →
  echo 7 ms ze sprzężeniem → bitcrush + wyrównanie głośności, miękkie obcięcie), Phrases (odpowiedzi PL/DE na komendy, pytania offline, kawały).
- VoicePlayer używa FxProc (dotyczy też Xiaozhi). Tts: wybór głosu (najlepszy offline albo wybrany), osobny plik na zdanie, jeden słuchacz
  z mapą id → (plik, gotowe) – wcześniej drugie zdanie gubiło pierwsze; odtwarzanie po kolei.
- VoiceCmd: Prefs.voiceReply (0 piknięcia / 1 piknięcie + mowa / 2 tylko mowa), robotTalk() (po mowie wraca poprzedni stan), Act("chat", Q_*),
  reguły pytań PL/DE (po komendach pamięci, przed „kim jestem”), nowe słowa w gramatyce Vosk. W rozmowie AI „chat” obsługuje AI.
- MainActivity: karta GŁOS ROBOTA (kategoria Asystent X), wybór odpowiedzi w karcie GŁOS; suwaki wysokości/tempa przeniesione z sekcji Groq.
- Testy: kotlinc (całość, ze stubami R/Vosk + Concentus javac) bez błędów; parser JVM – 22 nowe zdania PL + 9 DE, stare bez zmian;
  FxProc na JVM dla 6 głosów (bez przesterowania, głośność 0,87–1,0×).
- Niesprawdzone (brak telefonu): brzmienie efektów, czy telefon ma zainstalowany głos PL offline (Google TTS → dane głosowe).


## v0.28 (aplikacja), firmware bez zmian 0.17 — 2026-12-10 (wieczór)
Ustalenia z użytkownikiem: charakter X prawie stały, ma się UCZYĆ (pamięć) i być codziennym asystentem; rozpoznaje, kto mówi;
przypomnienia tylko głosem i na brzuchu; dane podaje każdemu (Face ID słabe → głos główny); kopia: plik w telefonie + komputer + przenoszenie;
model głosu w APK; porządek w menu (karty we właściwych kategoriach, nic nie wymieszane).
- Słuchanie bez „X”: 3 przełączniki – rozmowa po „X” (cisza 30 s, „dziękuję/koniec”), gdy patrzysz (kamera, FaceTracker też dla tego trybu),
  zawsze słucha (opcja: stop/tak/nie tylko z „X”). VoiceCmd.listenState().
- Pamiec.kt: osoby, fakty, notatki, zakupy, zadania, przypomnienia (parseWhen PL/DE, parseBirthday, NumWords), przypomnienia co 20 s, maks. 3× co 10 min do „X, dobrze”,
  urodziny dziś/jutro raz dziennie po 9:00; kopia automatyczna files/pamiec_kopie (7 dni); eksport MediaStore Pobrane/IX_Robot; import SAF (połącz/zastąp).
- Głos offline: zapamiętaj/zanotuj/dodaj do zakupów/dodaj zadanie/przypomnij → dyktowanie (wolny rozpoznawacz Vosk); listy czytane TTS.
  W rozmowie AI te komendy obsługuje AI (onAiText pomija je).
- Kto mówi: model vosk-model-spk-0.4 w assets/vosk/spk, Recognizer.setSpeakerModel, wektor x-vector → cosinus z odciskami osób (nauka 20 s, uśrednianie), próg 50 %.
- AI: self.memory.remember / person / recall / forget / who_is_speaking; get_status z pamięcią i mówiącym; Groq: Pamiec.promptContext() w promptcie; persona +pamięć.
- Menu: „Asystent X” = GŁOS, AI, PAMIĘĆ X, OSOBY I GŁOSY; „Robot X” = STEROWNIK RUCHU + karta ŚWIATŁO (wyjęta z ustawień sterownika). Lista komend w okienku.
  Poprawka: odczyt koloru w karcie bez blokowania wątku UI.
- Testy: kotlinc (bez błędów poza R), JVM: parser komend 0.27 (61/65) + 27 nowych komend PL/DE, 17 terminów, 8 formatów urodzin, odmiana imion.
- Niesprawdzone (brak urządzenia): Vosk na telefonie, próg głosu, dyktowanie – do testu przez użytkownika.

## v0.27 (aplikacja) + firmware v0.17 — 2026-12-10
Ustalone z użytkownikiem (najpierw ustalenia, potem kod): talerz obrotu na razie NIE (drukarka Neptune 4 Max – błąd Klippera, później);
koła na podstawie – na razie nie zajmujemy się.
- **Firmware 0.17**: taśma RGB 12 V (R HE0 pin 2, G HE1 pin 3, B BED pin 4; wspólny +12 V na lewej śrubie HEATER1), kolory emocji z płynnymi
  przejściami, kolor spokoju (CALM), kolor ręczny RGB r g b [efekt 0–4] [s] wraca sam do kolorów emocji (EV RGB AUTO), FLASH (potwierdzenie
  komendy), RGBQ (robot mówi, jakim kolorem świeci i dlaczego), RGBMODE 0|1 (2 strefy / RGB). Powrót do „Życia”: POSE/LOOK z aplikacji wraca
  do środka po HOLDT s (domyślnie 25, EV BACK), KEEP 1 = „zostań tak”. GEST 15/16/17 = machanie lewą / prawą / trzepot. cfgVer 17.
  Testy simavr: kolory (PWM OC3B/OC3C/OC0B), powrót koloru po 3 s, mignięcie, HOLDT 3 s, KEEP, sen (granat), pobudka, 2 strefy, gesty, regresja t1–t10
  (impuls STEP w pracy 0,1 ms; 2,7 ms przy bazowaniu obrotu – tak samo w 0.16).
- **Aplikacja 0.27**: dwa tryby głosu – Robot (bez AI, offline, piknięcia/światło/oczy) i AI (rozmowa + szybkie komendy równolegle).
  Ucho offline Vosk (biblioteka z Maven Central, modele small-pl-0.22 / small-de-0.15 w `assets/vosk/pl|de` – w tej paczce BRAK modeli, instrukcja
  `VOSK_MODELE.txt`; serwery alphacephei.com i Maven Central były zablokowane w środowisku Claude). Słowo budzące „X” / „Hej X”, czułość,
  okno kolejnych komend bez „X”, przełącznik języka PL/DE (komendy, Groq STT/TTS, prompt). Ok. 60 komend PL+DE, kilka w zdaniu.
  W rozmowie AI: tekst ze „stt” Xiaozhi / wyniku Groq → VoiceCmd.onAiText (czysta komenda od razu; Groq wtedy nie pyta modelu); Vosk dostaje
  próbki z mikrofonu Xiaozhi (feed). Narzędzia AI: set_light, get_light, flaps, behavior, voice_mode, diagnose, home; look (look_around, hold);
  gesture (bow, think, yawn, stretch, sigh, shake, tilt); set_emotion całym ciałem; get_status = RobotActs.describe(). Nowy charakter (stary
  domyślny automatycznie podmieniany). Powrót do „Życia”: mina/stan w RobotBus wracają po rxBackSec (suwak = HOLDT w robocie),
  RobotCtl.playEmo nie zostawia miny na stałe. „Patrz w lewo/prawo” bez talerza = oczy mocno w bok + przechył głowy (RobotActs.look).
  Nowe pliki: VoiceCmd.kt (parser + wykonanie), VoskEar.kt (ucho), RobotActs.kt (RobotLight + RobotActs). versionCode 33.
  Test parsera na JVM: `tools/test_parser_glos.kt` (65 zdań PL/DE, zwykłe zdania nie są brane za komendy).
- Do sprawdzenia przez użytkownika: modele w assets + build z bibliotekami, słowo „X” (czułość), komendy w obu trybach, kolory taśmy
  (zielony kanał wciąż niepodłączony – brak wtyczki do HEATER2), powrót do Życia, odczyt koloru przez asystenta („jakim kolorem świecisz?”).

## v0.26 (aplikacja) + firmware v0.16 — 2026-12-10
- Użytkownik: głowa siedząca na krańcówkach → bazowanie buczy i „jedzie w złą stronę”. Simavr: tak samo w 0.13/0.15.
  PRZYCZYNA: Axis.dir = +1 przy pinie DIR niskim → pierwszy ruch „+” po starcie jechał w dół. Naprawa: dir = 0 na starcie.
  Dodatkowo łagodny start i korby po kolei, gdy wszystkie 3 wciśnięte. Test: start z −65° → bazuje (2,5 s).
- Oczy: „myśliwiec” (obracanie całego obrazu z IMU) zastąpiony fizyką: tryb Żywe (przeciwnie, bezwładność, dobicie, powrót)
  albo Kulki (grawitacja, odbicie); ustawienia osobno dla każdego rodzaju oczu (eyeProf_<styl>); mikroruchy, powieka za
  spojrzeniem, źrenice (światło, zainteresowanie), mrugnięcie przy zmianie emocji, mruganie z przytrzymaniem (widoczne w skórkach),
  wyraźniejsze emocje (+ wyrazistość %), złość „spode łba”, smutek w dół; bez kolorowych pierścieni przy słuchaniu.
- Czujniki telefonu (PhoneSense): przechył/ruch ciała, KNOCK/PICKUP/PUTDOWN/SHAKE/TILT, zbliżeniowy, światło, NFC (karty z imieniem),
  ruch w kadrze (FaceTracker), poziomowanie wstrzymane przy przechylonym ciele, DK2 nie myli własnego ruchu robota ze stuknięciem.
- Zachowanie (RobotLife): przytakiwanie, myślenie, wdech, skinienie; nastrój (MOOD); ziewanie/westchnienie/mucha/płetwa/przeciąganie;
  powitania po 10 min / 2 h; dźwięki bez słów (Chirp, synteza); szturchanie → STARTLE z przyzwyczajaniem.
- Firmware: GEST 1..14, MOOD, LIFECFG, GZCFG, GAZE z bliskością, szum zamiast sinusów, przyzwyczajanie (EV ANNOYED).
- Testy: simavr (bazowanie z krańcówek, gesty, GAZE, MOOD, 6× STARTLE → ANNOYED, regresja), kotlinc (tylko błędy R).

## v0.25 (aplikacja) + firmware v0.15 — 2026-12-10
- Użytkownik: „nie bazuje się z firmware 0.14”. Przyczyna (odtworzona w simavr): krańcówka obrotu odczytywana jako ciągle wciśnięta → faza 1 bazowania odjeżdżała obrotem bez końca, szyja stała. W 0.13 niewidoczne (YAWON 0).
- Naprawa: limit odjazdu (korba 25° → błąd, obrót 30° → obrót wyłączony, szyja bazuje). Test: wciśnięta / działa / brak krańcówki – wszystkie bazują.
- Do ustalenia z użytkownikiem: jak podłączona jest krańcówka obrotu (NO/NC, ustawienie „Krancowki NC”).

**Start nowej rozmowy:** wrzuć ZIP `Robot_X_przekazanie_soft_v0_24_fw_0_14` i napisz „Przeczytaj START_SOFT.md i zaczynamy”.

## v0.24 (aplikacja) + firmware v0.14 — 2026-12-10
Przegląd kodu znalazł m.in.:
- **WS2812**: firmware co 33 ms wysyłał 60 diod (taśmy nie ma) → 1,8 ms bez przerwań → gubione takty kroków, drgania serw. Naprawione (pomiar simavr: impuls STEP 1,87 → 0,10 ms).
- **Zawieszanie płyty przy podłączaniu telefonu**: aplikacja ustawiała DTR (reset GT2560) i od razu wysyłała komendy – bootloader Mega je „łapał” i zostawał. Teraz łączenie bez resetu (robot zostaje zbazowany), reset tylko gdy nie odpowiada, wtedy 3 s ciszy.
- **Oczy i głowa patrzyły osobno** (oczy losowały w aplikacji, głowa w robocie). Teraz robot zapowiada spojrzenie (EV LOOK), oczy idą pierwsze, głowa po 150 ms, kopuła później; mrugnięcie przy dużym obrocie.
- **Przygotowanie przed każdą emocją** (szybkie bazowanie ~1 s) także w rozmowie – teraz emocje z rozmowy, Sen i Pobudka od razu.
- Obrót 112 z.: limit prędkości przerwania ~94°/s (było planowane 120°/s), limit ±170° → ±110°, jedna krańcówka (−118°), brak krańcówki nie blokuje robota.
- Nowe: płetwy (cisza w spoczynku, ruch wtórny, kalibracja, 120°), światło 2 strefy (HE0/HE1), wentylator, czujniki A8/A9/A10, sen aplikacji ↔ robota, pilot Bluetooth, aktualizacja z logiem i wznawianiem od nieudanej strony (4 podejścia).
- Testy: simavr (bazowanie z/bez krańcówki obrotu, życie, mowa, emocje, stuknięcie, magnes, sen/pobudka, światło SIM_TEST, PING ≤ 3,5 ms), kotlinc (tylko błędy R), wgrywanie na udawanym bootloaderze z zerwaniem na stronie 151/343 → wznowienie OK.
- Kolejność: **firmware 0.14 wgrać z komputera**, potem aplikacja 0.24.

---
# Robot X – plik przeniesienia rozmowy (stan na 2026-12-09)

**Jak zacząć nową rozmowę:** wrzuć ten plik (albo cały ZIP `Robot_X_przekazanie_v0_23_obudowa_v0_4`) i napisz „Przeczytaj START_TUTAJ.md i zaczynamy”.

## Zasady współpracy (ważne)
- Odpowiedzi **po polsku, krótko** (czytam na telefonie).
- ZIP-y z wersją w nazwie i w folderze (podkreślenia, np. `IXIMUDisplayProRobot_v0_23`); starej wersji nie nadpisywać.
- **Najpierw ustalamy, potem kodujemy.** Nie kazać ponownie mierzyć tego, co już zmierzone.
- Musi działać bez błędów – każdą zmianę firmware testować na symulatorze AVR (simavr) przed wysłaniem.
- Aplikacja budowana w „Code on the Go” na telefonie (Galaxy S23 Ultra). Drukarki: Elegoo Neptune 4 Pro (225×225) i Neptune 4 Max (420×420).

## Sprzęt
- **Szyja 3-RRS**, 3× NEMA17 42SHDC3025-24B (napęd bezpośredni), płyta **Geeetech GT2560 Rev A** (ATmega2560, FT232R USB, A4988), LCD2004 + enkoder, krańcówki.
- Wymiary kinematyki (zmierzone, są w firmware): D=31 (oś wału od środka), CR=40 (korba), RP=30 (platforma), **L=102,5** (pręt), zakres korby −56…+70°, HOME −60°, przegub kulowy 41°, nośnik v7 MROT 0.
- **Głowa = ekran Oculus DK2** (z wbudowanym IMU), **brzuch = Galaxy S23 Ultra** (aplikacja), kabel USB-C do płyty.
- Obudowa: przezroczysta kopuła z subwoofera **Harman Kardon SoundSticks II** odwrócona (krawędź Ø ≈ 228 mm, najszerzej 232 mm, wys. krawędzi nad stołem ≈ 20 cm, ścianka ≈ 3 mm – nie potwierdzone suwmiarką).
- Głośniki Philips **JS44-1403** (kosz ≈ Ø50, uszy ≈ 62, głęb. ≈ 27 mm), serwa **TowerPro MG90S** ×2 (ręce).
- Talerz obrotowy (yaw) – jeszcze nie zamontowany; wieniec 80 czy 100 zębów – niepotwierdzone.

## Aktualne wersje (najnowsze)
| Element | Wersja | Plik |
|---|---|---|
| Firmware robota | **0.13** | `iX_Robot_Firmware_v0_13.zip` (jest też `.hex`) |
| Aplikacja | **0.23** (versionCode 29) | `IXIMUDisplayProRobot_v0_23.zip` |
| Obudowa (STL) | **0.4** | `Robot_X_obudowa_v0_4.zip` |

Firmware 0.13 jest wgrany na robocie (użytkownik wgrał przez USB z komputera).

### Firmware 0.13 – co ma
- Ruch: analityczne IK (~5 ms na AVR), DDA w ISR 12,5 kHz, śledzenie trajektorii, synchroniczne POSE, krzywe emocji Hermite, limity przyspieszeń (emocje ~1100–2000 °/s², ręczne 2000).
- **Kompozytor 25 Hz** („robot żyje”): emocja/baza + warstwy Życie (oddech, kołysanie, spojrzenia), TALK (mowa), ATTN (słuchanie), GAZE (patrzenie za twarzą); miękka granica wychylenia TMAX (dom. 15°).
- Komendy: HOME, QHOME, STOP, POSE, LOOK, JOG, EMO n [amp], EMO WOW, GAZE x y, TALK n, ATTN 0|1, LIFE 0|1, LAMP, TMAX, HSPEED, SPEED, ESCALE, IMU 1|0, LVL dKiw dPrz, **STILL ms** (na chwilę sama baza – pomiar IMU), GET (zwraca ustawienia), HELLO.
- Ustawienia w EEPROM (cfgVer 12, autosave 1,5 s), menu LCD: Szybkość, Wielk. ruchu, Przed emoc., Talerz, Obudowa, Życie, Maks. wychyl, Szybk. bazow.
- Emocje (indeksy): 0 Radość, 1 Ciekawość, 2 Zdziwienie, 3 Smutek, 4 Złość, 5 Senność, 6 Tak, 7 Nie, 8 Cześć, 9 Taniec, 10 Sen (chowanie), 11 Pobudka (wyjście), 100 WOW.

### Aplikacja 0.23 – co ma
- RobotX.kt (USB FT232R, komendy, keep-alive IMU), RobotCtl.kt, RobotLife.kt (TALK/ATTN/GAZE/emocje asystenta → robot), RobotLevel.kt (poziom z IMU DK2), RobotFlash.kt + Stk500v2.kt (aktualizacja firmware z telefonu), Imu.kt (faceEuler – twarz sama wraca na środek, τ 4 s), AiCore.kt (asystent Xiaozhi, narzędzia MCP: self.robot.look / gesture / straighten / set_emotion / get_status…).
- Ustawienia: szybkość robota, wielkość ruchów, przed emocją, IMU, maks. wychylenie, Życie + żywość, ruch przy rozmowie, patrzy za twarzą (+ odwróć), twarz wraca na środek, szybkość bazowania, sam prostuj głowę, **Aktualizuj robota**.

## Wyniki testów użytkownika
- ✅ Spokojne czuwanie („Życie”) – świetne. Emocje dużo płynniejsze, Tak/Nie płynne, rzadko gubi kroki.
- ✅ Szybkie bazowanie, chowanie, wychodzenie.
- ❌ **Aktualizacja z telefonu przerwała się** → czarny LCD (program częściowo nadpisany). Naprawione wgraniem z komputera. Przyczyna nieznana (użytkownik nie podał komunikatu ani %). **Do zrobienia:** log przebiegu wgrywania do pliku/ekranu, ponawianie stron, ewentualnie wolniejsze pakiety.
- ⏳ Nie potwierdzone jeszcze w v0.23: samoprostowanie głowy (kalibracja automatyczna po bazowaniu), twarz wracająca na środek, ruchy na prośbę asystenta („podnieś głowę”).
- Uwaga mechaniczna: gruby kabel DK2 może ciągnąć głowę w bok – poprowadzić z tyłu z zapasem. DK2 ma być przykręcony sztywno.

## Obudowa v0.4 (STL, Python + manifold3d, sprawdzone w PrusaSlicer)
- **Kołnierz** (Ø248): zaokrąglony jak pokrywa nawilżacza, zawija się do środka, **otwór prostokątny zaokrąglony 184×156 mm** (superelipsa n=4, zapas na korby), kanał na krawędź kopuły 3,8 mm, nachodzi 18 mm od zewnątrz. Druk do góry nogami (brim), Neptune 4 Max.
- **Barki ×2** (przykręcane 2× M3×20 do wkładek w kołnierzu): płynnie wyrastają z kołnierza; w środku **zamknięta komora głośnika z dachem 45°** i bas-refleksem w dół (to prawdziwa obudowa głośnika); zawias ramienia z serwem MG90S (wałek do przodu, klapka od góry); 2 pionowe rurki ozdobne + skośne żaluzje wlotów; tunel na kable nad kopułą. Druk stojąco.
- **Płetwy ×2** – ręce jak u pingwina (oś przód–tył, unoszą się na boki do 120°, sprawdzone bez kolizji), szczeliny nad głośnikiem, rowek na światło. Druk płaską stroną na stole.
- **Pierścienie głośników** z przetłoczeniami, **klapki serw**.
- Slicer: ok. 520 g PLA, ok. 35 g podpór (tylko zewnętrzne).
- Źródła parametryczne w `Robot_X_obudowa_v0_4/zrodla/` (body.py – kształt i otwór, build.py – detale i podział, arm.py, ring.py).
- Malowanie (ustalone): wzór **C – „ścieżki”** (linie jak na płytce od rąk do telefonu, zakończone kropkami), od środka kopuły, przezroczyste szwy podświetlone LED cyjan; kolory biel/srebro + cyjan (wariant: czerwony metalik). Farby do poliwęglanu (np. Tamiya PS), test na kawałku.

## Plan / do zrobienia
1. Użytkownik testuje v0.23 i drukuje obudowę v0.4 – czekamy na uwagi (zwłaszcza prześwit korb w otworze, grubość ścianki kopuły).
2. Naprawić aktualizację firmware z telefonu (log + odporność).
3. **Uchwyt na telefon** z przodu – automatyczny (sam się otwiera/zamyka), podświetlenie cyjan.
4. **Obrotnik (talerz) na dole** – projekt mechaniczny.
5. Firmware: obsługa 2 serw rąk (machanie jak pingwin, w emocjach); ewentualnie osobny ESP do klapek/rąk.
6. Kamera w głowie przez port USB w DK2 (zwykła kamerka UVC, nie kamera DK2) + śledzenie „wyśrodkuj twarz”.
7. Porównanie 2 IMU (telefon ↔ DK2): wykrywanie szarpania, zgubionych kroków, zablokowania, dotyku.
8. Tryb koncertowy – melodia z silników krokowych (później).
9. Drugi robot (osobny projekt) na Raspberry Pi 3 + ESP32-S3 (xiaozhi).

## Narzędzia użyte do testów (dla Claude)
- Firmware: avr-gcc + ArduinoCore-avr, simavr (`-m atmega2560 -f 16000000`) z hakami testowymi; bootloader stk500v2 w simavr do testu wgrywania.
- Aplikacja: kotlinc + android.jar (android-34) – sprawdzanie typów (oczekiwane błędy tylko R i setContentTitle).
- Obudowa: Python manifold3d/trimesh, PrusaSlicer 2.7 CLI (profil w zrodla/profil_test_prusaslicer.ini).

---
## Historia (poprzednie notatki)
# Robot X – przekazanie do nowej rozmowy (stan: firmware v0.11, aplikacja v0.21)

Wklej ten plik na początku nowego czatu i dołącz ZIP-y z tego folderu. Użytkownik pisze po polsku, krótko (czyta na telefonie).

## Zasady stałe (obowiązują zawsze)
- Odpowiedzi po polsku, krótko.
- Projekty Androida dostarczać jako ZIP (budowane w "Code on the Go" na telefonie). Nazwy ZIP i folderu z numerem wersji, np. `IXIMUDisplayProRobot_v0_17`. Podkreślniki zamiast kropek. W firmware nazwa pliku `.ino` = nazwa folderu (wymóg Arduino IDE).
- Branding iX AI Software, wygląd iOS 2026 (płynny, przezroczysty), 3D-przyciski, splash, menu ustawień, suwaki.
- **Zero zewnętrznych bibliotek** w Androidzie (pusty blok `dependencies { }` w build.gradle.kts). Widoki klasyczne (View), nie Compose.
- applicationId aplikacji się NIE zmienia (aktualizacja nad starą zachowuje ustawienia). versionCode rośnie z każdą paczką (teraz 27, versionName 0.21).
- Nic nie kodować, dopóki użytkownik nie da sygnału ("start" lub jasne polecenie pracy). Wygląd i ikony robimy NA KOŃCU, funkcje najpierw.
- Weryfikacja w środowisku Claude: firmware kompiluje się avr-gcc + ArduinoCore-avr + Adafruit_NeoPixel (z GitHuba); Kotlin sprawdzany kotlinc + android.jar (Sable/android-platforms, sparse clone) – jedyne błędy to brak R (generowane przy buildzie). Ruch testowany w symulacji (prawdziwe motion.cpp/fx.cpp/kin.cpp z wirtualnymi silnikami).

## Projekt
Robot X v7: robot biurkowy. Głowa = Oculus DK2 (ekran jako oczy, wbudowane IMU), korpus z telefonem Galaxy S23 Ultra (tez ma IMU). Szyja 3-RRS (3 silniki NEMA 17 na korbach, kinematyka: kiwanie nod, przechył tilt, wysokość dz). Talerz obrotowy (yaw) z silnikiem NEMA 17, zębnik 15 z. i wieniec wewnętrzny (model 3D mówi 100 z., wcześniej ustalone 80 z. dla v7 – DO POTWIERDZENIA, jest suwak w aplikacji).
- Płyta: GT2560 Rev A (ATmega2560), sterowniki A4988 (EN aktywne LOW, po wyłączeniu głowa opada).
- Łącze: telefon ↔ FT232R (VID 0x0403 / PID 0x6001) przez USB OTG, 115200 8N1, protokół ASCII.
- Aplikacja: "IX IMU Display Pro" (Android). Karta "Sterownik ruchu" w stronie Robot X (nie osobna aplikacja).
- Plan na przyszłość: ESP32-S3 DevKitC N16R8 przez UART z konwerterem poziomów BSS138.

## Co jest zrobione
### Poprzednie wersje
- DK2 pokazuje oczy (nie obraz testowy), karta STEROWNIK RUCHU widoczna, USB/FT232R łączy się (własny sterownik w RobotX.kt, czysty USB Host), suwaki kalibracji (Dz offset, skala, Nod/Tilt).
### Firmware v0.6
- motorHold (silniki zasilone po ruchu; przyczyna opadania głowy: timer uśpienia w ui.cpp wyłączał silniki po 3 s przy `!protoLinked()`), emoHome (powrót do bazy przed emocją), emoScalePct (domyślnie 70%), komenda SPEED.
### Firmware v0.7 (obecny)
- Limity wysokości dzLo/dzHi, środek dzBase (emocje i emoHome liczą od środka; sink/sen nie jest ograniczany).
- yawOfs = "przód platformy" (kąt stawu obrotu), mountDeg = kąt montażu szyi (obrót kierunków nod/tilt), invNod/invTilt, yawRingZ (zęby wieńca, domyślnie 80; YAW_RATIO = yawRingZ/15).
- `motionSetPose` przyjmuje pozycję w układzie PLATFORMY, przelicza na układ szyi (inwersja, obrót o mountDeg, przycięcie do skorupy), yaw = p.yaw + yawOfs.
- EEPROM magic 0x1A1D (ustawienia zresetują się do domyślnych po wgraniu).
### Firmware v0.8 (obecny) – koniec „dzikich” ruchów
- Emocje: gładka krzywa Hermite przez klatki (monotoniczna, nachylenie 0 w punktach zwrotu – brak przestrzału).
- Śledzenie trajektorii: co 20 ms punkt krzywej → IK → motionTrack(); w motion.cpp cel przesuwa się 1 kHz z prędkością z trajektorii + korekta KP=12 → wszystkie osie razem.
- Planowanie w buildKeys: klatki przycinane do zasięgu, za szybkie klatki wydłużane (limity: EVMAX korba, EDZV góra/dół, EYAWV obrót, EMO_AMAX 900°/s²). W trakcie: strażnik prędkości zwalnia zegar animacji (rośnie łagodnie, RATE_UP).
- POSE: synchronizacja osi (v·k, a·k², k = T_osi/T_max), hamowanie pełnym przyspieszeniem.
- Usunięty mnożnik 1,6x w emocjach. Pozycje spoza zasięgu zmniejszane bisekcją zamiast pomijane. IK ok. 3x szybsze.
- Nowe pola EEPROM dopisane na końcu (magic bez zmian 0x1A1D – ustawienia v0.7 zostają). MOTORS przyjmuje ON/OFF (aplikacja wysyłała „MOTORS on”, co v0.7 czytało jako 0).
- Symulacja (v0.7 → v0.8): maks. rozjazd korb 26° → 0,2°, prędkość korby 405 → ~100°/s, przyspieszenie ~3700 → ~1300°/s², POSE: rozjazd postępu osi 27–52% → 1–3%.
### NAJWAŻNIEJSZE (08.12.2026): przyczyna złego ruchu znaleziona w v0.11
- Test pełnego firmware na symulatorze ATmega2560 (simavr, /usr/bin/simavr – `apt install simavr`; wyjście UART: `stdbuf -o0 simavr -m atmega2560 -f 16000000 fw.elf`).
- Przerwanie kroków 25 kHz zajmowało >50% CPU → pętla ~75/s, kinematyka 27 ms (Newton), sterowanie z obciętym dt. Na komputerze (symulacja hosta) tego nie widać!
- Na AVR: mnożenie float ~10 µs, sin ~110 µs, atan2 ~180 µs. Kinematyka zamknięta (bez Newtona) ~5–6 ms.
- Testy: skrypt test.ino + haki (wirtualne krańcówki, protoTest) – /home/claude/simt/mk.sh w sesji; mierzy czasy pętli/zadań i EEPROM.
- Zasada: ustawienia są w robocie (EEPROM, autozapis), aplikacja tylko czyta (GET) i wysyła zmiany.
### Stan fizyczny robota (08.12.2026, ze zdjęć/filmu)
- Brak obudowy. Talerz obrotowy NIE zamontowany (silnik obrotu leży luzem). Głowa = panel DK2 z płytką i IMU (IMU jest w głowie), na wsporniku nad talerzem-gwiazdą. Podstawa na drewnianej skrzynce iX DESIGN.
- Geometria zmierzona: D 31, CR 40, RP 30, L 102,5 (było 97,5!), korba −56…+70, HOME −60, kula 41°. Wieniec 80/100 z. – do potwierdzenia.
- Diagnoza: problem z bazowaniem = szukanie nieistniejącej krańcówki obrotu (korby stały na krańcówkach). Mały ruch przy kalibracji IMU = limity obudowy v5 zawsze włączone + stare L.
### Firmware v0.10
- L 102,5, K_MIN −56. YAWON (domyślnie 0 – bazowanie pomija obrót), SHELL (domyślnie 0 – bez limitów obudowy).
- QHOME szybkie bazowanie (fazy 10–12 w motion.cpp): zsynchronizowany zjazd do HOME+8°, dotyk 15°/s, zero, odjazd do HOME+4°; ~0,9 s; brak krańcówki lub wciśnięta na starcie → pełne bazowanie. Symulacja: zgubione 3° → 0,02°.
- EMOPREP 0/1/2 (pole emoHome): nic / do bazy / szybkie bazowanie; „Sen” bez przygotowania. bestBase(): wysokość najbliżej dzBase (±4…16 mm), przy której wszystkie klatki osiągalne bez przycinania.
- CFG2 rozszerzone o prep, yawOn, shellOn.
### Aplikacja v0.20
- RobotCtl.kt (RobotConfig.sendAll po połączeniu – w RobotX; RobotCtl akcje i statusText), RobotPanel.kt (panel ROBOT na brzuchu), nowa strona robota w MainActivity (zakładki rxTab, jog holdButton, kalibracja krokami).
- RobotX: Locale.US, ramki FT232R co maxPacketSize, kolejka wysyłania, odbiornik odłączenia, autoConnect, zgoda USB FLAG_MUTABLE + setPackage, ERR → lastErr (pokazywane), RobotLevel.onStatus w parseStatus.
- RobotLevel: kalibracja 5 pozycji (0, ±12° kiw, ±12° przechył) na wysokości bazy+10, akceptacja: wzmocnienie >0,15 i kąt między osiami 30–150°.
### Firmware v0.9
- Naprawa: suwaki prędkości prawie nie działały (stałe EMO_AMAX 900 w planowaniu). Teraz EAMAX (S.emoAmax20 ×20 deg/s², domyślnie 900) i SPEED (motionSpeedMul) skaluje wszystkie limity emocji.
- LVL dn dt: motionLevelFix – tylko w spoczynku, |błąd| ≤ 12°; liczy IK dla zadanej i zmierzonej pozycji i przesuwa liczniki kroków korb o różnicę, follow() dojeżdża prosto.
### Aplikacja v0.19
- RobotLevel.kt: grawitacja z Imu.rawAccel() (średnia 400–600 ms), błąd = rotacja względem g0 w bazie ⟂ g0; kalibracja macierzy 2×2 z ruchów +8° kiw / +8° przechył; korekta = M⁻¹(e − M·zadane) → LVL, do 3 prób, tolerancja 0,6°.
- Prefs: rxEmoAmax, rxLvlCal, rxLvlRef, rxLvlM, rxLvlAfterEmo, rxLvlIdle.
### (rozwiązane w v0.10) bazowanie
- Użytkownik (po v0.8): przy bazowaniu korba dociska krańcówkę zamiast się cofnąć; po nieudanym bazowaniu kolejne jedzie najpierw w górę. Kod bazowania v0.7 = v0.8 = v0.9 (sprawdzone diffem). Jazda w górę = faza 1 (krańcówka widziana jako wciśnięta). Podejrzenie: sygnał krańcówki (kabel/zamiana gniazd/wygięta/ustawienie „Krancowki NC”). Test: LCD strona 2/3 – kropki K1–K3/OB. Zaproponowane (niezrobione): zabezpieczenie bazowania z natychmiastowym stopem.
### Aplikacja v0.18
- Sekcja „Płynność emocji”: przyciski Spokojnie / Normalnie / Żywo i suwaki tempa, korby, góra/dół, obrotu (wysyłane przy połączeniu).
### Aplikacja v0.17
- Opcje firmware: motorHold, emoHome, skala emocji, prędkość.
- Nowe sekcje: zakres góra/dół (suwaki + przyciski "= tu", środek auto), przód platformy (kółko RotaryDial.kt, Zatwierdź/180°/Reset, zęby wieńca), kierunek kiwania/przechyłu (kółko montażu, testy, odwrócenia).
- Wszystkie nowe ustawienia w SharedPreferences i wysyłane do robota przy każdym połączeniu.
- Naprawione: strona robota przebudowywała się 10x/s z każdym statusem (psuło suwaki, skakało przewijanie). Teraz przebudowa tylko przy zmianie bazowania + zachowanie scrolla, status odświeżany w miejscu.

## Protokół UART (aplikacja → płyta)
HELLO, HOME, POSE nod tilt dz yaw, LOOK nod tilt, JOG oś(0-3) stopnie, EMO n | EMO STOP | EMO WOW, FLAP, LED, OUT, MOTORS 0|1|ON|OFF, STOP, PING, STATUS, STREAM Hz, BEEP, SAVE, SPEED 10..200, MOTORHOLD, EMOHOME, ESCALE 10..200, DZLIM lo hi, DZBASE mm, MOUNT deg, INV nod tilt, YAWOFS deg, YAWZ zęby, CFG; v0.8: ETEMPO, EVMAX, EDZV, EYAWV, CFG2.
Status: `ST bazowany nod tilt dz yaw k1 k2 k3 yawJoint fL fR endstops busy emocja` (nod/tilt/dz/yaw to pozycja zadana w układzie platformy, yawJoint = kąt stawu).

## Ustalenia i pomysły (NIE zrobione, czekają na sygnał)
- Do rozważenia przez użytkownika: enkodery AS5600 (analogowo na A8/A9/A10 GT2560) – absolutna pozycja korb; przekładnia planetarna na korbach. Na razie bez.
- Balansowanie głowy z IMU (stabilizacja ciągła 10–20 Hz) – po udanej kalibracji czujnika.
- Ewentualnie obrócić ekran na talerzu tak, by „przód” wypadał na nogę (montaż 160° = prawie między nogami → przy kiwaniu jedna korba stoi).
0. **Ruchy jak u Disneya + tryb „Życie”** (użytkownik chce): automatyczny, spokojny robot – oddech (dz ±2 mm), rozglądanie co 5–15 s, spokojne Tak (malejące kiwnięcia), lekkie Nie, chowanie do puszki (zapowiedź → wolne wsunięcie → osiadanie), wychodzenie (wyjrzenie, pauza, rozejrzenie, pełne wyjście), zaciekawienie (przechył jak pies). Zasady: slow in/out, anticipation, małe dobicie, łuki, offset czasowy (oczy → talerz → głowa). Silnik v0.8 jest pod to gotowy (nowe presety + tryb w firmware). Strażnik IMU z DK2 w aplikacji: STOP przy złym kierunku / rozjeździe kąta (IMU nadzoruje, nie steruje w pętli – opóźnienie przez telefon).
Kolejność ustalona przez użytkownika: najpierw funkcje, wygląd na końcu.
1. **Pomiar IMU z DK2** (poziom 1): podczas emocji nagrywać IMU głowy, liczyć szarpnięcia, przestrzelenie kąta, błąd końcowy, wykrywać opadnięcie głowy; zapis CSV na telefonie. Telefon (IMU w korpusie) = drugi kanał (czy cała maszyna się przesunęła). Z IMU wiarygodne nod/tilt, yaw tylko względnie, dz wcale. Firmware nie ma enkoderów (silniki krokowe, otwarta pętla), więc tylko IMU pokazuje prawdę.
2. Poziom 2: aplikacja proponuje korekty per emocja (użytkownik zatwierdza). Poziom 3: automat z twardymi limitami i resetem. Wymaga w firmware tablicy skal per emocja (v0.8).
3. **Podgląd na żywo na komputerze/telefonie** na modelu 3D `Robot_X_model_3D.html` (Three.js wbudowany, sterowany czterema wartościami nod/tilt/dz/yaw w stopniach/mm; ma mapę zasięgu, IK, limity). Pomysł: dwa modele naraz – cyjanowy (pozycja zadana) i pomarańczowy (zmierzona z IMU), serwowane z telefonu przez Wi-Fi albo w WebView. Użytkownik: "dziś tylko telefon, bez podglądu na komputerze".
4. Auto-wybór środka na podstawie mapy zasięgu z modelu 3D (dziś "środek auto" = średnia z limitów).
5. **Przebudowa wyglądu strony Robot X** (na końcu): zakładki z dolnym paskiem (Sterowanie / Kalibracja / Opcje / Diagnostyka), brak przewijania, stały nagłówek z STOP, ikony wektorowe bez bibliotek, styl iOS 2026.
6. Jog w nowym kreatorze pozycji startowej, ewentualnie fizyczny enkoder obrotowy z ESP32.
7. Ewentualnie: ESP32-S3 UART przez BSS138.

## Ryzyka / do sprawdzenia przy pierwszym uruchomieniu
- v0.8: emocje są wolniejsze i spokojniejsze (domyślnie tempo 80%, korba 120°/s, góra/dół 50 mm/s). Za wolno → przycisk „Normalnie”/„Żywo” lub suwaki.
- Kod niekompilowany. Możliwa literówka w Kotlinie/Arduino – poprosić o log.
- Czy kółko przodu kręci talerzem w dobrą stronę (jeśli odwrotnie, dodać przełącznik).
- Liczba zębów wieńca: 80 czy 100 (suwak w aplikacji, po zmianie zbazować ponownie).
- Po wgraniu v0.7 ustawienia EEPROM wracają do domyślnych (to zamierzone).
- Emocje z PROGMEM mogą szarpać asymetrycznie (jeden silnik na dole, dwa ciągną); łagodzone przez skalę 70%, limity i bazę, docelowo pomiar IMU.

## Pliki w tym folderze
- `iX_Robot_Firmware_v0_11/` – szkic Arduino (otwórz `.ino`, płyta: Arduino Mega 2560).
- `IXIMUDisplayProRobot_v0_21/` – projekt Android (otwórz w Code on the Go).
- Uwaga: SAVE zapisuje też EAMAX i ustawienia emocji w EEPROM.
- `Robot_X_model_3D.html` – model 3D szyi 3-RRS (do podglądu na żywo).
Kluczowe pliki firmware: motion.cpp (kinematyka/ruch), fx.cpp (emocje), proto.cpp (protokół), hw.cpp/hw.h (ustawienia EEPROM), ui.cpp, kin.cpp, config.h.
Kluczowe pliki aplikacji: MainActivity.kt (buildMotionCard), RobotX.kt (USB + komendy), Prefs.kt, RotaryDial.kt.


## v0.22 (aplikacja) + firmware v0.12 — 2026-12-08
- Robot „żyje”: oddech, kołysanie, spojrzenia (LIFE/LAMP), wszystko przez kompozytor 25 Hz w robocie.
- Rozmowa: TALK (głos asystenta), ATTN (słuchanie), emocje asystenta → EMO n 70.
- Kamera: GAZE x y – robot patrzy i wychyla się za twarzą.
- Miękka granica wychylenia TMAX (domyślnie 15°), łagodniejsze przyspieszenia (rama nie szarpie).
- Suwak szybkości bazowania HSPEED (Ustawienia), twarz DK2 sama wraca na środek gdy robot stoi prosto.
- Test: simavr – pętla max ~15 ms przy pracy kompozytora, emocja/TALK/GAZE/STOP/GET OK.
- Kolejność wgrywania: najpierw firmware v0.12, potem aplikacja v0.22.


## v0.23 (aplikacja) + firmware v0.13 — 2026-12-08
- Aktualizacja robota z telefonu: firmware w aplikacji (assets/robot_fw_0_13.hex), STK500v2 przez FT232R, reset DTR.
  Sprawdzone na prawdziwym bootloaderze Mega2560 (stk500boot) w simavr: zapis + weryfikacja + start programu.
- Twarz DK2: Imu.faceEuler – odniesienie samo wraca do bieżącej pozycji (τ 4 s), brak dryfu i krzywego środka.
- Poziom: STILL przed pomiarem, sama kalibracja po bazowaniu (raz), „prosto” = prawdziwy pion (oś „prawo” ekranu zerowana),
  korekta po każdym ruchu i co 30 s (rxLvlAuto).
- Asystent (Xiaozhi MCP): self.robot.look, self.robot.gesture, self.robot.straighten; get_status mówi o szyi.
- Na później: tryb koncertowy (melodia z silników), porównanie 2 IMU (telefon ↔ DK2), gumki kasujące luz kulek.
