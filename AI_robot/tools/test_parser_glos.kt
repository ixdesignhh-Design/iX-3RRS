import design.ix.imudisplaypro.VoiceCmd
fun main() {
    val pl = listOf("spójrz w lewo", "w prawo", "patrz trochę w górę", "w dół mocno", "rozejrzyj się", "patrz prosto", "zostań tak", "wróć",
        "zaświeć na czerwono", "kiwnij i zaświeć na zielono", "ręce w górę", "prawa ręka", "pomachaj", "zatańcz", "ciesz się", "zgaś światło",
        "tęcza", "jaśniej", "patrz na mnie", "nie patrz na mnie", "idź spać", "obudź się", "tryb AI", "tryb robota", "sprawdź się",
        "pokaż co umiesz", "stop", "nie", "tak", "fioletowy oddychaj", "spójrz w lewo do góry", "tak poproszę jutro pogodę w Hamburgu",
        "jaka jest pogoda", "nie wiem co powiedzieć", "ukłoń się", "zbazuj się", "szybciej", "spokojniej", "machaj skrzydłami", "opuść ręce", "kolory emocji automat")
    val de = listOf("schau nach links", "rechts", "ein bisschen nach oben", "leuchte rot", "nicke und leuchte grün", "arme hoch", "winke", "tanz",
        "freu dich", "licht aus", "regenbogen", "schau mich an", "schlaf", "wach auf", "modus ki", "modus roboter", "selbsttest", "stopp", "nein",
        "wie ist das wetter heute", "schüttel den kopf", "bleib so", "zurück", "dunkelblau")
    VoiceCmd.testLang = "pl"
    for (t in pl) { val (a, p) = VoiceCmd.parse(t); println("PL %-42s pure=%-5s %s".format(t, p, a.joinToString { "${it.kind}(${it.a},${it.b},${it.c},${it.d})" })) }
    VoiceCmd.testLang = "de"
    for (t in de) { val (a, p) = VoiceCmd.parse(t); println("DE %-42s pure=%-5s %s".format(t, p, a.joinToString { "${it.kind}(${it.a},${it.b},${it.c},${it.d})" })) }
}
