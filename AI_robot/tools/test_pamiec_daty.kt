import design.ix.imudisplaypro.*
import java.text.SimpleDateFormat
fun main() {
    val f = SimpleDateFormat("EEE yyyy-MM-dd HH:mm")
    val now = SimpleDateFormat("yyyy-MM-dd HH:mm").parse("2026-12-10 23:30")!!.time
    println("TERAZ: " + f.format(now))
    for (t in listOf("za 10 minut wyłączyć piekarnik", "za pół godziny herbata", "za godzinę zadzwonić do mamy", "jutro o dziewiątej kupić prezent",
            "o osiemnastej trzydzieści trening", "w piątek wieczorem kino", "jutro rano lekarz", "o 7 wynieść śmieci", "pojutrze o 14:15 spotkanie",
            "za kwadrans pranie", "in 5 minuten tee", "morgen um acht arzt", "um halb acht essen", "am freitag abends kino", "2026-12-24T18:00 wigilia",
            "kupić mleko", "dwudziestego piątego grudnia o dwudziestej pierwszej")) {
        val (d, rest) = Pamiec.parseWhen(t, now)
        println("%-50s → %s | „%s”".format(t, if (d > 0) f.format(d) else "—", rest))
    }
    for (b in listOf("3 maja", "trzeciego maja", "dwudziestego piątego grudnia 1990", "03.05", "3.5.1990", "1990-05-03", "3. Mai", "paweł ma urodziny trzeciego maja"))
        println("urodziny %-40s → %s".format(b, Pamiec.parseBirthday(b)))
    Pamiec.people += Pamiec.Person("a", "Paweł"); Pamiec.people += Pamiec.Person("b", "Marek"); Pamiec.people += Pamiec.Person("c", "Maria")
    for (n in listOf("pawła", "Pawłowi", "marka", "marii", "maria", "piotr")) println("osoba $n → ${Pamiec.findPerson(n)?.name}")
    VoiceCmd.testLang = "pl"
    for (t in listOf("zapamiętaj", "dodaj do zakupów", "co mam kupić", "lista zakupów", "przypomnij mi", "jakie mam przypomnienia", "jakie mam zadania",
            "dodaj zadanie", "kto ma urodziny", "kim jestem", "kto mówi", "dobrze", "dziękuję", "koniec", "wyczyść zakupy", "zanotuj", "jakie mam notatki", "w lewo"))
        { val (a, p) = VoiceCmd.parse(t); println("PL %-28s pure=%-5s %s".format(t, p, a.joinToString { "${it.kind}(${it.a})" })) }
    VoiceCmd.testLang = "de"
    for (t in listOf("merk dir", "setz auf die einkaufsliste", "was muss ich kaufen", "erinnere mich", "welche erinnerungen", "wer hat geburtstag", "wer bin ich", "danke", "okay"))
        { val (a, p) = VoiceCmd.parse(t); println("DE %-28s pure=%-5s %s".format(t, p, a.joinToString { "${it.kind}(${it.a})" })) }
}
