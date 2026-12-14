package design.ix.imudisplaypro

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

/**
 * v0.28 — „Pamięć X”: codzienny asystent, który się uczy — iX AI Software.
 *
 * Osoby (imię, kim jest, urodziny, co lubi, notatki, odcisk głosu), fakty, notatki, zakupy, zadania, przypomnienia.
 * Wszystko lokalnie w telefonie (files/pamiec_x.json) + codzienna kopia automatyczna (7 dni).
 * Przypomnienia i urodziny: głosem i na brzuchu robota, aż ktoś potwierdzi („X, dobrze”) – maks. 3 razy co 10 min.
 * Eksport / import pliku JSON (Pobrane/IX_Robot) – kopia na komputer i przenoszenie między telefonami.
 */
object Pamiec {
    const val FACT = "fact"; const val NOTE = "note"; const val SHOP = "shopping"; const val TASK = "task"; const val REM = "reminder"
    val TYPES = listOf(FACT, NOTE, SHOP, TASK, REM)
    val TYPE_PL = mapOf(FACT to "fakt", NOTE to "notatka", SHOP to "zakupy", TASK to "zadanie", REM to "przypomnienie")

    class Person(
        var id: String, var name: String, var relation: String = "", var birthday: String = "",
        var likes: String = "", var notes: String = "", var voice: FloatArray? = null, var voiceN: Int = 0, var created: Long = System.currentTimeMillis()
    )
    class Item(
        var id: String, var type: String, var text: String, var owner: String = "", var about: String = "",
        var due: Long = 0L, var repeat: String = "", var done: Boolean = false, var at: Long = System.currentTimeMillis(),
        var tries: Int = 0, var lastSaid: Long = 0L
    )

    val people = ArrayList<Person>()
    val items = ArrayList<Item>()
    @Volatile var changedAt = 0L
    private var ctx: Context? = null
    private val main by lazy { Handler(Looper.getMainLooper()) }
    private var seq = 0
    private fun newId() = java.lang.Long.toString(System.currentTimeMillis(), 36) + (seq++ % 1000)

    // ---------------------------------------------------------------- zapis / odczyt
    private fun file(c: Context) = File(c.filesDir, "pamiec_x.json")

    @Synchronized fun init(c: Context) {
        if (ctx != null) return
        ctx = c.applicationContext
        try { val f = file(c); if (f.exists()) fromJson(JSONObject(f.readText()), merge = false) } catch (e: Exception) { HmdBus.log("Pamięć: błąd odczytu ${e.message}") }
        main.postDelayed(tick, 5000)
    }

    @Synchronized fun save() {
        val c = ctx ?: return
        changedAt = System.currentTimeMillis()
        try {
            val f = file(c); val tmp = File(c.filesDir, "pamiec_x.tmp")
            tmp.writeText(toJson().toString(1)); tmp.renameTo(f)
            autoBackup(c)
        } catch (e: Exception) { HmdBus.log("Pamięć: błąd zapisu ${e.message}") }
    }

    private fun autoBackup(c: Context) {
        val d = File(c.filesDir, "pamiec_kopie"); d.mkdirs()
        val name = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(System.currentTimeMillis()) + ".json"
        val f = File(d, name)
        if (!f.exists()) {
            try { file(c).copyTo(f, true) } catch (_: Exception) {}
            d.listFiles()?.sortedBy { it.name }?.dropLast(7)?.forEach { it.delete() }
        }
    }

    @Synchronized fun toJson(): JSONObject {
        val o = JSONObject().put("app", "iX Robot X – Pamięć X").put("ver", 1).put("saved", System.currentTimeMillis())
        val pa = JSONArray()
        for (p in people) {
            val j = JSONObject().put("id", p.id).put("name", p.name).put("relation", p.relation).put("birthday", p.birthday)
                .put("likes", p.likes).put("notes", p.notes).put("voiceN", p.voiceN).put("created", p.created)
            p.voice?.let { v -> val a = JSONArray(); v.forEach { a.put(it.toDouble()) }; j.put("voice", a) }
            pa.put(j)
        }
        val ia = JSONArray()
        for (i in items) ia.put(JSONObject().put("id", i.id).put("type", i.type).put("text", i.text).put("owner", i.owner).put("about", i.about)
            .put("due", i.due).put("repeat", i.repeat).put("done", i.done).put("at", i.at))
        return o.put("people", pa).put("items", ia)
    }

    @Synchronized fun fromJson(o: JSONObject, merge: Boolean): String {
        if (!merge) { people.clear(); items.clear() }
        var np = 0; var ni = 0
        o.optJSONArray("people")?.let { a ->
            for (k in 0 until a.length()) {
                val j = a.optJSONObject(k) ?: continue
                val name = j.optString("name").trim(); if (name.isEmpty()) continue
                val ex = if (merge) findPerson(name) else null
                val p = ex ?: Person(j.optString("id").ifEmpty { newId() }, name).also { people += it; np++ }
                if (ex == null || p.relation.isEmpty()) p.relation = j.optString("relation")
                if (ex == null || p.birthday.isEmpty()) p.birthday = j.optString("birthday")
                if (ex == null || p.likes.isEmpty()) p.likes = j.optString("likes")
                if (ex == null || p.notes.isEmpty()) p.notes = j.optString("notes")
                j.optJSONArray("voice")?.let { v -> if (ex == null || p.voice == null) { p.voice = FloatArray(v.length()) { v.optDouble(it).toFloat() }; p.voiceN = j.optInt("voiceN", 1) } }
                if (ex == null) p.created = j.optLong("created", System.currentTimeMillis())
            }
        }
        o.optJSONArray("items")?.let { a ->
            for (k in 0 until a.length()) {
                val j = a.optJSONObject(k) ?: continue
                val id = j.optString("id").ifEmpty { newId() }
                if (merge && items.any { it.id == id || (it.type == j.optString("type") && it.text == j.optString("text")) }) continue
                items += Item(id, j.optString("type", NOTE), j.optString("text"), j.optString("owner"), j.optString("about"),
                    j.optLong("due"), j.optString("repeat"), j.optBoolean("done"), j.optLong("at", System.currentTimeMillis())); ni++
            }
        }
        return "osoby +$np, wpisy +$ni"
    }

    // ---------------------------------------------------------------- eksport / import
    /** zapisz kopię w Pobrane/IX_Robot; zwraca (uri do udostępnienia, opis miejsca) */
    fun export(c: Context): Pair<Uri?, String> {
        val name = "IX_Robot_Pamiec_" + SimpleDateFormat("yyyy-MM-dd_HH-mm", Locale.US).format(System.currentTimeMillis()) + ".json"
        val data = toJson().toString(1).toByteArray()
        return try {
            if (Build.VERSION.SDK_INT >= 29) {
                val cv = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, name); put(MediaStore.MediaColumns.MIME_TYPE, "application/json")
                    put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/IX_Robot")
                }
                val uri = c.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv) ?: return Pair(null, "brak dostępu do Pobranych")
                c.contentResolver.openOutputStream(uri)?.use { it.write(data) }
                Pair(uri, "Pobrane/IX_Robot/$name")
            } else {
                val d = File(c.getExternalFilesDir(null), "IX_Robot"); d.mkdirs()
                val f = File(d, name); f.writeBytes(data)
                Pair(Uri.fromFile(f), f.absolutePath)
            }
        } catch (e: Exception) { Pair(null, "błąd: ${e.message}") }
    }

    fun importFrom(c: Context, uri: Uri, merge: Boolean): String {
        return try {
            val txt = c.contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) } ?: return "nie można otworzyć pliku"
            val o = JSONObject(txt)
            if (!o.has("people") && !o.has("items")) "to nie jest plik pamięci X"
            else { val r = fromJson(o, merge); save(); (if (merge) "Połączono: " else "Zastąpiono: ") + r }
        } catch (e: Exception) { "błąd importu: ${e.message}" }
    }

    // ---------------------------------------------------------------- osoby
    private fun key(s: String) = VoiceCmd.norm(s)
    /** dopasowanie imienia z odmianą: „Paweł” ~ „pawła”, „pawłowi”, „pawle” (wspólny rdzeń ≥ 4 litery) */
    @Synchronized fun findPerson(name: String): Person? {
        val k = key(name).split(' ').firstOrNull()?.takeIf { it.length >= 2 } ?: return null
        people.firstOrNull { key(it.name) == key(name) }?.let { return it }
        people.firstOrNull { key(it.name).split(' ').first() == k }?.let { return it }
        // odmiana: wspólny początek ≥ 3 litery i ≥ 60 % krótszego słowa; wygrywa najdłuższy
        var best: Person? = null; var bestN = 0
        for (p in people) {
            val pk = key(p.name).split(' ').first()
            var n = 0; while (n < minOf(pk.length, k.length) && pk[n] == k[n]) n++
            if (n >= 3 && n >= 0.6 * minOf(pk.length, k.length) && n > bestN) { best = p; bestN = n }
        }
        return best
    }

    @Synchronized fun upsertPerson(name: String, relation: String? = null, birthday: String? = null, likes: String? = null, note: String? = null): Person {
        val nm = name.trim().replaceFirstChar { it.uppercase() }
        val p = findPerson(nm) ?: Person(newId(), nm).also { people += it }
        relation?.takeIf { it.isNotBlank() }?.let { p.relation = it.trim() }
        birthday?.takeIf { it.isNotBlank() }?.let { b -> parseBirthday(b)?.let { p.birthday = it } }
        likes?.takeIf { it.isNotBlank() }?.let { l -> p.likes = if (p.likes.isBlank()) l.trim() else if (p.likes.contains(l.trim(), true)) p.likes else p.likes + ", " + l.trim() }
        note?.takeIf { it.isNotBlank() }?.let { n -> p.notes = if (p.notes.isBlank()) n.trim() else p.notes + " · " + n.trim() }
        save(); return p
    }

    @Synchronized fun removePerson(p: Person) { people.remove(p); save() }

    fun describePerson(p: Person): String {
        val sb = StringBuilder(p.name)
        if (p.relation.isNotBlank()) sb.append(" – ").append(p.relation)
        if (p.birthday.isNotBlank()) sb.append(", urodziny ").append(bdayText(p.birthday)).append(age(p.birthday)?.let { " (kończy $it lat)" } ?: "")
        if (p.likes.isNotBlank()) sb.append(", lubi: ").append(p.likes)
        if (p.notes.isNotBlank()) sb.append(", notatki: ").append(p.notes)
        val about = synchronized(this) { items.filter { !it.done && key(it.about) == key(p.name) }.take(6) }
        if (about.isNotEmpty()) sb.append(". Zapamiętane: ").append(about.joinToString("; ") { it.text })
        return sb.toString()
    }

    // ---------------------------------------------------------------- urodziny
    private val MON_PL = listOf("stycz", "lut", "mar", "kwie", "maj", "czerw", "lip", "sierp", "wrze", "pazdz", "listop", "grud")
    private val MON_DE = listOf("januar", "februar", "marz", "april", "mai", "juni", "juli", "august", "septem", "oktob", "novem", "dezem")
    private val MON_GEN = listOf("stycznia", "lutego", "marca", "kwietnia", "maja", "czerwca", "lipca", "sierpnia", "września", "października", "listopada", "grudnia")

    /** „1990-05-03”, „05-03”, „3.5”, „3.05.1990”, „3 maja”, „trzeciego maja 1990”, „3. Mai” → „YYYY-MM-DD” albo „--MM-DD” */
    fun parseBirthday(s: String): String? {
        val t = key(s)
        Regex("(\\d{4})-(\\d{1,2})-(\\d{1,2})").find(s)?.let { m -> return "%s-%02d-%02d".format(m.groupValues[1], m.groupValues[2].toInt(), m.groupValues[3].toInt()) }
        Regex("^-?-?(\\d{1,2})-(\\d{1,2})$").find(s.trim())?.let { m -> return "--%02d-%02d".format(m.groupValues[1].toInt(), m.groupValues[2].toInt()) }
        Regex("(\\d{1,2})[. /](\\d{1,2})(?:[. /](\\d{4}))?").find(s)?.let { m ->
            val d = m.groupValues[1].toInt(); val mo = m.groupValues[2].toInt()
            if (d in 1..31 && mo in 1..12) return if (m.groupValues[3].isNotEmpty()) "%s-%02d-%02d".format(m.groupValues[3], mo, d) else "--%02d-%02d".format(mo, d)
        }
        val toks = t.split(' ')
        var mon = -1; var mi = -1
        for ((i, tk) in toks.withIndex()) {
            val a = MON_PL.indexOfFirst { tk.startsWith(it) }; val b = MON_DE.indexOfFirst { tk.startsWith(it) }
            if (a >= 0 || b >= 0) { mon = if (a >= 0) a + 1 else b + 1; mi = i; break }
        }
        if (mon < 0) return null
        var day = -1
        for (i in (mi - 1) downTo maxOf(0, mi - 3)) { val v = NumWords.day(toks, i); if (v in 1..31) { day = v; break } }
        if (day < 0) toks.getOrNull(mi + 1)?.toIntOrNull()?.let { if (it in 1..31) day = it }
        if (day < 0) return null
        val year = toks.drop(mi + 1).firstOrNull { it.length == 4 && it.toIntOrNull() != null }
        return if (year != null) "%s-%02d-%02d".format(year, mon, day) else "--%02d-%02d".format(mon, day)
    }

    fun bdayText(b: String): String {
        val p = b.split('-').filter { it.isNotEmpty() }
        val (mo, d) = if (p.size >= 3) p[1].toInt() to p[2].toInt() else if (p.size == 2) p[0].toInt() to p[1].toInt() else return b
        return "$d ${MON_GEN.getOrElse(mo - 1) { "?" }}" + (if (p.size >= 3) " ${p[0]}" else "")
    }
    private fun bdayMD(b: String): Pair<Int, Int>? {
        val p = b.split('-').filter { it.isNotEmpty() }
        return when { p.size >= 3 -> p[1].toInt() to p[2].toInt(); p.size == 2 -> p[0].toInt() to p[1].toInt(); else -> null }
    }
    private fun age(b: String): Int? {
        val p = b.split('-').filter { it.isNotEmpty() }; if (p.size < 3) return null
        val y = p[0].toIntOrNull() ?: return null
        val (mo, d) = bdayMD(b) ?: return null
        val c = Calendar.getInstance(); val ny = c.get(Calendar.YEAR)
        val next = if (c.get(Calendar.MONTH) + 1 > mo || (c.get(Calendar.MONTH) + 1 == mo && c.get(Calendar.DAY_OF_MONTH) > d)) ny + 1 else ny
        return next - y
    }
    /** za ile dni urodziny (0 = dziś) */
    fun daysToBirthday(b: String): Int? {
        val (mo, d) = bdayMD(b) ?: return null
        val now = Calendar.getInstance().apply { set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }
        val t = now.clone() as Calendar; t.set(Calendar.MONTH, mo - 1); t.set(Calendar.DAY_OF_MONTH, d)
        if (t.before(now)) t.add(Calendar.YEAR, 1)
        return ((t.timeInMillis - now.timeInMillis + 3_600_000) / 86_400_000L).toInt()
    }

    // ---------------------------------------------------------------- wpisy
    @Synchronized fun add(type: String, text: String, owner: String = "", about: String = "", due: Long = 0L, repeat: String = ""): Item {
        val it = Item(newId(), if (type in TYPES) type else NOTE, text.trim().replaceFirstChar { c -> c.uppercase() }, owner, about, due, repeat)
        items += it; save(); return it
    }

    private fun score(q: List<String>, text: String): Int {
        val t = key(text).split(' ')
        return q.count { w -> w.length >= 2 && t.any { x -> x == w || (w.length >= 4 && x.length >= 4 && x.take(minOf(5, w.length - 1)) == w.take(minOf(5, w.length - 1))) } }
    }

    private val STOP = setOf("o", "i", "w", "na", "do", "z", "ze", "co", "jak", "mi", "mnie", "sie", "to", "ten", "ta", "jest", "ma", "czy", "der", "die", "das", "und", "ist", "von", "zu", "mir", "ich")
    @Synchronized fun search(query: String, type: String? = null, includeDone: Boolean = false): List<Item> {
        val q = key(query).split(' ').filter { it.isNotEmpty() && it !in STOP }
        val pool = items.filter { (type == null || it.type == type) && (includeDone || !it.done) }
        if (q.isEmpty()) return pool.sortedByDescending { it.at }
        return pool.map { it to score(q, it.text + " " + it.about + " " + it.owner) }.filter { it.second > 0 }.sortedWith(compareByDescending<Pair<Item, Int>> { it.second }.thenByDescending { it.first.at }).map { it.first }
    }

    @Synchronized fun open(type: String): List<Item> = items.filter { it.type == type && !it.done }.sortedWith(compareBy<Item> { if (it.due > 0) it.due else Long.MAX_VALUE }.thenBy { it.at })

    @Synchronized fun remove(it: Item) { items.remove(it); save() }
    @Synchronized fun setDone(it: Item, d: Boolean = true) { it.done = d; save() }

    /** zapomnij / odhacz najlepiej pasujący wpis */
    fun forget(query: String, type: String? = null): String {
        val hit = search(query, type).firstOrNull() ?: return "Nie znalazłem w pamięci: „$query”."
        synchronized(this) { items.remove(hit) }; save()
        return "Zapomniałem: ${hit.text}"
    }
    fun done(query: String, type: String? = null): String {
        if (key(query) in setOf("wszystko", "all", "alles", "cala lista", "wszystkie")) {
            val n = synchronized(this) { val l = items.filter { !it.done && (type == null || it.type == type) }; l.forEach { it.done = true }; l.size }
            save(); return "Odhaczone: $n"
        }
        val hit = search(query, type).firstOrNull() ?: return "Nie znalazłem: „$query”."
        hit.done = true; save(); return "Odhaczone: ${hit.text}"
    }

    // ---------------------------------------------------------------- opisy dla AI i głosu
    fun fmtDue(t: Long): String {
        if (t <= 0) return ""
        val c = Calendar.getInstance(); val n = Calendar.getInstance(); c.timeInMillis = t
        val hm = "%d:%02d".format(c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE))
        val dd = ((Calendar.getInstance().apply { timeInMillis = t; set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0) }.timeInMillis -
            n.apply { set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0) }.timeInMillis + 3_600_000) / 86_400_000L).toInt()
        return when (dd) { 0 -> "dziś $hm"; 1 -> "jutro $hm"; 2 -> "pojutrze $hm"; else -> SimpleDateFormat("d.MM", Locale.US).format(t) + " $hm" }
    }

    fun listText(type: String, max: Int = 15): String {
        val l = open(type)
        if (l.isEmpty()) return when (type) { SHOP -> "Lista zakupów jest pusta."; TASK -> "Nie masz zadań."; REM -> "Nie ma przypomnień."; NOTE -> "Brak notatek."; else -> "Pusto." }
        val head = when (type) { SHOP -> "Do kupienia"; TASK -> "Zadania"; REM -> "Przypomnienia"; NOTE -> "Notatki"; else -> "Zapamiętane" }
        return "$head: " + l.take(max).joinToString(", ") { it.text + (if (it.due > 0) " (${fmtDue(it.due)})" else "") } + "."
    }

    fun birthdaysText(days: Int = 31): String {
        val l = synchronized(this) { people.mapNotNull { p -> daysToBirthday(p.birthday)?.takeIf { it <= days }?.let { p to it } }.sortedBy { it.second } }
        if (l.isEmpty()) return if (days >= 365) "Nie znam jeszcze niczyich urodzin." else "Nikt nie ma urodzin w najbliższych $days dniach."
        return l.joinToString("; ") { (p, d) -> (when (d) { 0 -> "Dziś"; 1 -> "Jutro"; else -> "Za $d dni" }) + " urodziny: ${p.name}" + (age(p.birthday)?.let { " ($it lat)" } ?: "") } + "."
    }

    /** krótki kontekst do promptu AI (Groq) */
    fun promptContext(maxChars: Int = 1800): String {
        val sb = StringBuilder()
        VoiceCmd.speakerName()?.let { sb.append("Teraz mówi do ciebie: $it (rozpoznany po głosie). ") }
        synchronized(this) {
            if (people.isNotEmpty()) sb.append("Znane osoby: ").append(people.take(12).joinToString("; ") { p ->
                p.name + (if (p.relation.isNotBlank()) " (${p.relation})" else "") + (if (p.birthday.isNotBlank()) ", ur. ${bdayText(p.birthday)}" else "") + (if (p.likes.isNotBlank()) ", lubi ${p.likes}" else "")
            }).append(". ")
            val facts = items.filter { !it.done && it.type == FACT }.sortedByDescending { it.at }.take(15)
            if (facts.isNotEmpty()) sb.append("Zapamiętane fakty: ").append(facts.joinToString("; ") { it.text }).append(". ")
        }
        val shop = open(SHOP); if (shop.isNotEmpty()) sb.append("Zakupy: ").append(shop.take(10).joinToString(", ") { it.text }).append(". ")
        val tasks = open(TASK); if (tasks.isNotEmpty()) sb.append("Zadania: ").append(tasks.take(8).joinToString(", ") { it.text }).append(". ")
        val rem = open(REM); if (rem.isNotEmpty()) sb.append("Przypomnienia: ").append(rem.take(6).joinToString(", ") { it.text + " " + fmtDue(it.due) }).append(". ")
        val b = birthdaysText(7); if (!b.startsWith("Nikt") && !b.startsWith("Nie znam")) sb.append(b).append(' ')
        return sb.toString().take(maxChars)
    }

    fun stats(): String = synchronized(this) {
        "Osoby: ${people.size} · fakty: ${items.count { it.type == FACT && !it.done }} · notatki: ${items.count { it.type == NOTE && !it.done }} · " +
            "zakupy: ${items.count { it.type == SHOP && !it.done }} · zadania: ${items.count { it.type == TASK && !it.done }} · przypomnienia: ${items.count { it.type == REM && !it.done }}"
    }

    // ---------------------------------------------------------------- przypomnienia (głos + brzuch)
    @Volatile var pending: Item? = null; private set
    @Volatile private var pendingBday = ""
    private val tick = object : Runnable {
        override fun run() {
            main.postDelayed(this, 20_000)
            try { check() } catch (e: Exception) { HmdBus.log("Pamięć tick: ${e.message}") }
        }
    }

    private fun check() {
        val c = ctx ?: return
        val now = System.currentTimeMillis()
        // 1) przypomnienia z terminem
        val due = synchronized(this) { items.filter { it.type == REM && !it.done && it.due in 1..now } }
        for (r in due) {
            if (r.lastSaid == 0L || (r.tries < 3 && now - r.lastSaid >= 10 * 60_000L && pending === r)) {
                r.tries++; r.lastSaid = now; pending = r
                announce(c, (if (r.owner.isNotBlank()) "${r.owner}, " else "") + "przypominam: ${r.text}")
                return
            }
            if (r.tries >= 3 && now - r.lastSaid >= 10 * 60_000L) ack(auto = true)
        }
        // 2) urodziny: raz dziennie po 9:00 (dziś i jutro)
        val cal = Calendar.getInstance()
        val day = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(now)
        val p = Prefs(c)
        if (cal.get(Calendar.HOUR_OF_DAY) >= 9 && cal.get(Calendar.HOUR_OF_DAY) < 22 && p.lastBdayDay != day) {
            val l = synchronized(this) { people.mapNotNull { pp -> daysToBirthday(pp.birthday)?.takeIf { it <= 1 }?.let { pp to it } } }
            p.lastBdayDay = day
            if (l.isNotEmpty()) {
                val t = l.joinToString(". ") { (pp, d) -> (if (d == 0) "Dziś" else "Jutro") + " urodziny ma ${pp.name}" + (age(pp.birthday)?.let { ", kończy $it lat" } ?: "") }
                pendingBday = t
                announce(c, "$t. Nie zapomnij o życzeniach!")
            }
        }
    }

    /** potwierdzenie („X, dobrze”): przypomnienie zrobione / przesunięte (powtarzane) */
    fun ack(auto: Boolean = false): Boolean {
        val r = pending ?: return false
        pending = null
        if (r.repeat.isNotEmpty() && r.due > 0) {
            val cal = Calendar.getInstance().apply { timeInMillis = r.due }
            when (r.repeat) { "daily" -> cal.add(Calendar.DAY_OF_YEAR, 1); "weekly" -> cal.add(Calendar.WEEK_OF_YEAR, 1); "monthly" -> cal.add(Calendar.MONTH, 1); "yearly" -> cal.add(Calendar.YEAR, 1) }
            while (cal.timeInMillis < System.currentTimeMillis()) cal.add(Calendar.DAY_OF_YEAR, 1)
            r.due = cal.timeInMillis; r.tries = 0; r.lastSaid = 0
        } else r.done = true
        save()
        if (!auto) RobotBus.say("✔ ${r.text}", 2000)
        return true
    }

    private fun announce(c: Context, text: String) {
        main.post {
            RobotBus.sayQuiet("⏰ $text", 9000)
            Chirp.play(Chirp.HELLO)
            if (RobotCtl.connected()) { RobotLight.flash(255, 200, 0, 800); RobotActs.gesture(11, 80) }
            RobotBus.flashEmotion(4, 2500)
            main.postDelayed({ Tts.speak(c, text) {} }, 700)
        }
    }

    // ---------------------------------------------------------------- daty i godziny z mowy (PL / DE)
    /** „za 10 minut”, „jutro o 9”, „o osiemnastej trzydzieści”, „w piątek wieczorem”, „in 5 Minuten”, „morgen um 8”, ISO „2026-12-11T09:00” */
    fun parseWhen(text: String, now: Long = System.currentTimeMillis()): Pair<Long, String> {
        val iso = Regex("(\\d{4}-\\d{2}-\\d{2})(?:[T ](\\d{1,2}):(\\d{2}))?").find(text)
        if (iso != null) {
            val d = SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(iso.groupValues[1])
            if (d != null) {
                val c = Calendar.getInstance().apply { time = d; set(Calendar.HOUR_OF_DAY, iso.groupValues[2].toIntOrNull() ?: 9); set(Calendar.MINUTE, iso.groupValues[3].toIntOrNull() ?: 0) }
                return Pair(c.timeInMillis, text.replace(iso.value, "").trim())
            }
        }
        val toks = key(text).split(' ').filter { it.isNotEmpty() }.toMutableList()
        val used = BooleanArray(toks.size)
        val c = Calendar.getInstance().apply { timeInMillis = now; set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }
        var found = false; var dayShift = -1; var hour = -1; var minute = 0; var rel = 0L

        fun mark(a: Int, b: Int) { for (k in a until minOf(b, used.size)) used[k] = true }
        // „25 grudnia”, „dwudziestego piątego grudnia”, „24.12”, „am 3. Mai”
        var dateSet = false
        for ((mi, tk) in toks.withIndex()) {
            val a = MON_PL.indexOfFirst { tk.startsWith(it) }; val b = MON_DE.indexOfFirst { tk.startsWith(it) }
            val mon = if (a >= 0) a + 1 else if (b >= 0) b + 1 else continue
            if (tk.startsWith("maj") && toks.getOrNull(mi - 1)?.let { NumWords.day(toks, mi - 1) in 1..31 } != true) continue   // „maja” bez dnia
            var day = -1; var from = mi
            for (k in (mi - 1) downTo maxOf(0, mi - 2)) { val v = NumWords.day(toks, k); if (v in 1..31) { day = v; from = k; if (k > 0 && (toks[k - 1] == "dwudziestego" || toks[k - 1] == "trzydziestego")) from = k - 1; break } }
            if (day < 0) continue
            c.set(Calendar.MONTH, mon - 1); c.set(Calendar.DAY_OF_MONTH, day)
            val endOfDay = (c.clone() as Calendar).apply { set(Calendar.HOUR_OF_DAY, 23); set(Calendar.MINUTE, 59) }
            if (endOfDay.timeInMillis < now) c.add(Calendar.YEAR, 1)
            mark(from, mi + 1); dateSet = true; found = true; break
        }
        var i = 0
        while (i < toks.size) {
            val t = toks[i]
            when {
                // względne: za / in N minut / godzin / dni
                (t == "za" || t == "in") && i + 1 < toks.size && (toks[i + 1] == "pol" || toks[i + 1] == "kwadrans" || toks.subList(i + 1, minOf(toks.size, i + 4)).contains("halben")) -> {
                    val half = toks[i + 1] != "kwadrans"
                    rel = if (half) 1_800_000L else 900_000L; found = true
                    val end = toks.subList(i + 1, minOf(toks.size, i + 4)).indexOfFirst { it.startsWith("godzin") || it.startsWith("stund") || it == "kwadrans" }
                    val stop = if (end >= 0) i + 2 + end else i + 2
                    mark(i, stop); i = stop; continue
                }
                (t == "za" || t == "in") && i + 1 < toks.size -> {
                    val (v, n) = NumWords.num(toks, i + 1)
                    val unitIdx = i + 1 + n
                    val unit = toks.getOrNull(if (n == 0) i + 1 else unitIdx) ?: ""
                    val value = if (n == 0) 1.0 else v
                    val ms = when {
                        unit.startsWith("minut") || unit == "min" -> 60_000L
                        unit.startsWith("godzin") || unit.startsWith("stund") || unit == "h" -> 3_600_000L
                        unit.startsWith("dzien") || unit.startsWith("dni") || unit.startsWith("tag") -> 86_400_000L
                        unit.startsWith("sekund") -> 1000L
                        else -> 0L
                    }
                    if (ms > 0) { rel = (value * ms).toLong(); found = true; mark(i, (if (n == 0) i + 2 else unitIdx + 1)); i = if (n == 0) i + 2 else unitIdx + 1; continue }
                }
                t == "dzis" || t == "dzisiaj" || t == "heute" -> { dayShift = 0; used[i] = true; found = true }
                t == "jutro" || t == "morgen" && toks.getOrNull(i - 1) != "am" -> { dayShift = 1; used[i] = true; found = true }
                t == "pojutrze" || t == "ubermorgen" -> { dayShift = 2; used[i] = true; found = true }
                t == "rano" || t == "fruh" || t == "morgens" -> { if (hour < 0) hour = 8; used[i] = true; found = true }
                t == "poludnie" || t == "mittag" || t == "mittags" -> { if (hour < 0) hour = 12; used[i] = true; found = true; if (i > 0 && toks[i - 1] == "w") used[i - 1] = true }
                t == "popoludniu" || t == "nachmittags" || t == "nachmittag" -> { if (hour < 0) hour = 15; used[i] = true; found = true }
                t == "wieczorem" || t == "abends" || t == "abend" -> { if (hour < 0) hour = 19; used[i] = true; found = true }
                t == "noc" || t == "nocy" || t == "nachts" -> { if (hour < 0) hour = 22; used[i] = true; found = true }
                t == "o" || t == "um" -> {
                    // o 18 / o osiemnastej / o 18 30 / um 8 uhr 15 / um halb acht
                    var j = i + 1
                    var halb = false
                    if (toks.getOrNull(j) == "halb") { halb = true; j++ }
                    val (h, n) = NumWords.hour(toks, j)
                    if (n > 0 && h in 0..24) {
                        hour = if (halb) (h - 1 + 24) % 24 else h; minute = if (halb) 30 else 0
                        var k = j + n
                        if (toks.getOrNull(k) == "uhr" || toks.getOrNull(k) == "godzinie") k++
                        val (m, mn) = NumWords.num(toks, k)
                        if (!halb && mn > 0 && m in 0.0..59.0) { minute = m.toInt(); k += mn }
                        mark(i, k); found = true; i = k; continue
                    }
                }
                else -> {
                    val wd = WEEKDAYS.indexOfFirst { ws -> ws.any { w -> t.startsWith(w) } }
                    if (wd >= 0) {
                        val today = c.get(Calendar.DAY_OF_WEEK)   // 1 = niedziela
                        val target = (wd + 1)                      // WEEKDAYS: niedziela=0
                        var d = (target - today + 7) % 7; if (d == 0) d = 7
                        dayShift = d; used[i] = true; found = true
                        if (i > 0 && (toks[i - 1] == "w" || toks[i - 1] == "we" || toks[i - 1] == "am")) used[i - 1] = true
                    }
                }
            }
            i++
        }
        if (!found) return Pair(0L, text)
        val result = if (rel > 0) now + rel else {
            if (dayShift > 0 && !dateSet) c.add(Calendar.DAY_OF_YEAR, dayShift)
            if (hour >= 0) {
                // „o 7” wieczorem? jeśli dziś i godzina minęła a < 12 → dodaj 12 h; inaczej jutro
                c.set(Calendar.HOUR_OF_DAY, hour % 24); c.set(Calendar.MINUTE, minute)
                if (!dateSet && dayShift <= 0 && c.timeInMillis <= now) {
                    if (hour in 1..11 && c.timeInMillis + 12 * 3_600_000L > now) c.add(Calendar.HOUR_OF_DAY, 12) else c.add(Calendar.DAY_OF_YEAR, 1)
                }
            } else { c.set(Calendar.HOUR_OF_DAY, 9); c.set(Calendar.MINUTE, 0) }
            c.timeInMillis
        }
        val rest = toks.filterIndexed { k, _ -> !used[k] }.joinToString(" ")
        return Pair(result, rest)
    }
    // DAY_OF_WEEK: niedziela = 1 … sobota = 7 → indeks 0..6 (bez „czwartej”/„piątej” – to godziny)
    private val WEEKDAYS = listOf(listOf("niedziel", "sonntag"), listOf("poniedzial", "montag"), listOf("wtorek", "wtork", "dienstag"),
        listOf("srod", "mittwoch"), listOf("czwartek", "czwartk", "donnerstag"), listOf("piatek", "piatk", "freitag"), listOf("sobot", "samstag"))
}

/** liczby słownie (PL / DE) – do godzin, minut i dat z rozpoznanej mowy */
object NumWords {
    private val PL = mapOf("zero" to 0, "jeden" to 1, "jedna" to 1, "jedno" to 1, "jedną" to 1, "dwa" to 2, "dwie" to 2, "trzy" to 3, "cztery" to 4, "piec" to 5, "szesc" to 6,
        "siedem" to 7, "osiem" to 8, "dziewiec" to 9, "dziesiec" to 10, "jedenascie" to 11, "dwanascie" to 12, "trzynascie" to 13, "czternascie" to 14, "pietnascie" to 15,
        "szesnascie" to 16, "siedemnascie" to 17, "osiemnascie" to 18, "dziewietnascie" to 19, "dwadziescia" to 20, "trzydziesci" to 30, "czterdziesci" to 40, "piecdziesiat" to 50,
        "kwadrans" to 15, "pol" to 30)
    private val DE = mapOf("null" to 0, "eins" to 1, "ein" to 1, "eine" to 1, "einer" to 1, "zwei" to 2, "zwo" to 2, "drei" to 3, "vier" to 4, "funf" to 5, "sechs" to 6, "sieben" to 7,
        "acht" to 8, "neun" to 9, "zehn" to 10, "elf" to 11, "zwolf" to 12, "dreizehn" to 13, "vierzehn" to 14, "funfzehn" to 15, "sechzehn" to 16, "siebzehn" to 17,
        "achtzehn" to 18, "neunzehn" to 19, "zwanzig" to 20, "dreissig" to 30, "vierzig" to 40, "funfzig" to 50, "viertel" to 15)
    // porządkowe w dopełniaczu (o … godzinie / … maja)
    private val ORD = mapOf("pierwszej" to 1, "pierwszego" to 1, "drugiej" to 2, "drugiego" to 2, "trzeciej" to 3, "trzeciego" to 3, "czwartej" to 4, "czwartego" to 4,
        "piatej" to 5, "piatego" to 5, "szostej" to 6, "szostego" to 6, "siodmej" to 7, "siodmego" to 7, "osmej" to 8, "osmego" to 8, "dziewiatej" to 9, "dziewiatego" to 9,
        "dziesiatej" to 10, "dziesiatego" to 10, "jedenastej" to 11, "jedenastego" to 11, "dwunastej" to 12, "dwunastego" to 12, "trzynastej" to 13, "trzynastego" to 13,
        "czternastej" to 14, "czternastego" to 14, "pietnastej" to 15, "pietnastego" to 15, "szesnastej" to 16, "szesnastego" to 16, "siedemnastej" to 17, "siedemnastego" to 17,
        "osiemnastej" to 18, "osiemnastego" to 18, "dziewietnastej" to 19, "dziewietnastego" to 19, "dwudziestej" to 20, "dwudziestego" to 20, "trzydziestego" to 30)

    private fun word(t: String): Int? = t.toIntOrNull() ?: PL[t] ?: DE[t] ?: run {
        // „einundzwanzig”, „funfundzwanzig”
        val k = t.indexOf("und"); if (k > 0) { val a = DE[t.substring(0, k)]; val b = DE[t.substring(k + 3)]; if (a != null && b != null) a + b else null } else null
    }

    /** liczba od pozycji i: (wartość, ile słów) – „dwadzieścia pięć”, „25”, „pół” */
    fun num(t: List<String>, i: Int): Pair<Double, Int> {
        val a = t.getOrNull(i) ?: return Pair(0.0, 0)
        if (a.contains(':')) { val p = a.split(':'); return Pair((p[0].toIntOrNull() ?: return Pair(0.0, 0)).toDouble(), 1) }
        val v = word(a) ?: return Pair(0.0, 0)
        if (v in listOf(20, 30, 40, 50)) { val b = t.getOrNull(i + 1)?.let { word(it) }; if (b != null && b in 1..9) return Pair((v + b).toDouble(), 2) }
        return Pair(v.toDouble(), 1)
    }

    /** godzina: „18”, „18:30”, „osiemnastej”, „dwudziestej pierwszej”, „acht” */
    fun hour(t: List<String>, i: Int): Pair<Int, Int> {
        val a = t.getOrNull(i) ?: return Pair(-1, 0)
        Regex("^(\\d{1,2})[:.](\\d{2})$").find(a)?.let { return Pair(it.groupValues[1].toInt(), 1) }
        ORD[a]?.let { v -> if (v == 20) { ORD[t.getOrNull(i + 1) ?: ""]?.let { b -> if (b in 1..4) return Pair(20 + b, 2) } }; return Pair(v, 1) }
        val (v, n) = num(t, i)
        return if (n > 0 && v <= 24) Pair(v.toInt(), n) else Pair(-1, 0)
    }

    /** dzień miesiąca: „3”, „trzeciego”, „dwudziestego piątego” */
    fun day(t: List<String>, i: Int): Int {
        val a = t.getOrNull(i) ?: return -1
        a.trimEnd('.').toIntOrNull()?.let { return it }
        // „dwudziestego piątego” – druga część po pierwszej
        val prev = t.getOrNull(i - 1)
        if (prev != null && (prev == "dwudziestego" || prev == "trzydziestego")) ORD[a]?.let { if (it < 10) return ORD[prev]!! + it }
        ORD[a]?.let { v -> return v }
        return word(a) ?: -1
    }
}
