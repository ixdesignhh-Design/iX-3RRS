// Test Transit.kt z atrapą Net (bez sieci). Na JVM podmień HmdBus atrapą: object HmdBus { fun log(s: String) = println(s) }
import design.ix.imudisplaypro.Transit
import java.io.ByteArrayInputStream
import java.net.*

var dbDown = true
class FakeConn(u: URL) : HttpURLConnection(u) {
    val body: String; val code: Int
    init {
        val s = u.toString()
        if (s.contains("db.transport.rest")) { code = if (dbDown) 503 else 200; body = if (dbDown) "" else
            """[{"type":"stop","id":"8002549","name":"Hamburg Hbf","products":{"bus":true,"suburban":true}}]""" }
        else if (s.contains("/api/v1/geocode")) { code = 200; body = """[{"type":"STOP","name":"Hamburg Hbf","id":"de-DELFI_de:02000:10950","lat":53.55,"lon":10.0,"areas":[{"name":"Hamburg","default":true}],"tokens":[],"score":1},{"type":"ADDRESS","name":"Hauptbahnhof 1","id":"x","lat":1,"lon":1,"areas":[],"tokens":[],"score":1}]""" }
        else if (s.contains("/api/v1/stoptimes")) { code = 200
            val now = System.currentTimeMillis()
            fun iso(ms: Long) = java.time.Instant.ofEpochMilli(ms).toString()
            body = """{"stopTimes":[{"place":{"name":"Hamburg Hbf","lat":1,"lon":1,"departure":"${iso(now + 5*60000)}","scheduledDeparture":"${iso(now + 3*60000)}","track":"3"},"mode":"SUBURBAN","realTime":true,"headsign":"Wedel","routeShortName":"S1","displayName":"S1","cancelled":false,"tripCancelled":false},
              {"place":{"name":"Hamburg Hbf","lat":1,"lon":1,"departure":"${iso(now + 9*60000)}","scheduledDeparture":"${iso(now + 9*60000)}"},"mode":"BUS","realTime":false,"headsign":"Rathausmarkt","routeShortName":"6","displayName":"6"}],"place":{"name":"Hamburg Hbf"},"previousPageCursor":"","nextPageCursor":""}""" }
        else if (s.contains("/api/v1/map/stops")) { code = 200; body = """[{"name":"Jungfernstieg","stopId":"a:1","parentId":"a:P","lat":53.5530,"lon":9.9930},{"name":"Jungfernstieg","stopId":"a:2","parentId":"a:P","lat":53.5531,"lon":9.9931},{"name":"Rathaus","stopId":"b:1","lat":53.5505,"lon":9.9920}]""" }
        else { code = 404; body = "" }
        println("  HTTP $code ${s.take(110)}")
    }
    override fun getResponseCode() = code
    override fun getInputStream() = ByteArrayInputStream(body.toByteArray())
    override fun connect() {}; override fun disconnect() {}; override fun usingProxy() = false
}

fun main() {
    URL.setURLStreamHandlerFactory { p -> if (p == "https") object : URLStreamHandler() { override fun openConnection(u: URL) = FakeConn(u) } else null }
    println("== szukaj (DB nie działa)"); println(Transit.searchSync("Hauptbahnhof")); println("lastError='${Transit.lastError}'")
    println("== odjazdy przystanku DB (fallback przez nazwę)"); println(Transit.spokenDepartures("", false))
    println("source=${Transit.source}")
    println("== DE"); println(Transit.spokenDepartures("", true))
    dbDown = false
    println("== szukaj (DB działa)"); println(Transit.searchSync("Hamburg Hbf"))
    println("== nearby (Transitous)")
    val m = Transit::class.java.getDeclaredMethod("txNearby", Double::class.java, Double::class.java); m.isAccessible = true
    println(m.invoke(Transit, 53.5511, 9.9937))
}
