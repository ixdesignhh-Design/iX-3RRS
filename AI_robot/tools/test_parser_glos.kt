import design.ix.imudisplaypro.VoiceCmd
fun main() {
    val pl = listOf("spójrz w lewo", "w prawo", "patrz trochę w górę", "w dół mocno", "rozejrzyj się", "patrz prosto", "zostań tak", "wróć",
        "zaświeć na czerwono", "kiwnij i zaświeć na zielono", "ręce w górę", "prawa ręka", "pomachaj", "zatańcz", "ciesz się", "zgaś światło",
        "tęcza", "jaśniej", "patrz na mnie", "nie patrz na mnie", "idź spać", "obudź się", "tryb AI", "tryb robota", "sprawdź się",
        "pokaż co umiesz", "stop", "nie", "tak", "fioletowy oddychaj", "spójrz w lewo do góry", "tak poproszę jutro pogodę w Hamburgu",
        "jaka jest pogoda", "nie wiem co powiedzieć", "ukłoń się", "zbazuj się", "szybciej", "spokojniej", "machaj skrzydłami", "opuść ręce", "kolory emocji automat",
        // v0.29: proste pytania (offline)
        "która godzina", "która jest godzina", "jaki dzisiaj dzień", "jaka jest data", "jak się masz", "kim jesteś", "jak masz na imię", "co umiesz",
        "opowiedz kawał", "powiedz dowcip", "jaka jest pogoda", "czy jest zimno", "ile masz baterii", "brawo", "jesteś super", "co robisz", "ile masz lat",
        "kim jestem", "dzień dobry", "przypomnij mi jutro o godzinie ósmej", "pomoc", "pokaż co umiesz",
        // v0.32: charakter
        "rozśmiesz mnie", "wygłupiaj się", "zrób coś śmiesznego", "opowiedz coś śmiesznego", "bądź poważny", "przestań się wygłupiać", "spoważniej",
        "wyluzuj", "bądź zabawny", "możesz się wygłupiać", "jesteś głupi", "głupek", "przestań", "stop",
        // v0.34: odjazdy
        "podaj mi najbliższe odjazdy z przystanku", "najbliższe odjazdy", "kiedy jedzie autobus", "kiedy odjeżdża pociąg", "jaki jest następny tramwaj", "odjazdy z przystanku",
        // v0.36: wzrok
        "co widzisz", "co to jest", "co trzymam w ręku", "co ci pokazuję", "pokaż co widzisz", "pokaż skaner", "czy mnie widzisz",
        "patrz na to", "śledź to", "obserwuj ten przedmiot", "przestań patrzeć", "puść cel", "zostaw to", "przestań śledzić")
    val de = listOf("schau nach links", "rechts", "ein bisschen nach oben", "leuchte rot", "nicke und leuchte grün", "arme hoch", "winke", "tanz",
        "freu dich", "licht aus", "regenbogen", "schau mich an", "schlaf", "wach auf", "modus ki", "modus roboter", "selbsttest", "stopp", "nein",
        "wie ist das wetter heute", "schüttel den kopf", "bleib so", "zurück", "dunkelblau",
        "wie spät ist es", "welcher tag ist heute", "wie geht es dir", "wer bist du", "wie heißt du", "was kannst du", "erzähl einen witz", "super", "wer bin ich",
        "sei ernst", "sei locker", "bring mich zum lachen", "mach was lustiges", "du bist doof",
        "wann fährt der nächste bus", "nächste abfahrten", "abfahrten von der haltestelle",
        "was siehst du", "siehst du mich", "was halte ich", "verfolge das", "schau dir das an", "hör auf zu schauen")
    VoiceCmd.testLang = "pl"
    for (t in pl) { val (a, p) = VoiceCmd.parse(t); println("PL %-42s pure=%-5s %s".format(t, p, a.joinToString { "${it.kind}(${it.a},${it.b},${it.c},${it.d})" })) }
    VoiceCmd.testLang = "de"
    for (t in de) { val (a, p) = VoiceCmd.parse(t); println("DE %-42s pure=%-5s %s".format(t, p, a.joinToString { "${it.kind}(${it.a},${it.b},${it.c},${it.d})" })) }
}
