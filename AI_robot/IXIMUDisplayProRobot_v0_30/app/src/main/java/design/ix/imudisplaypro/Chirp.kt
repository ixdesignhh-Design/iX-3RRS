package design.ix.imudisplaypro

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlin.math.PI
import kotlin.math.sin

/**
 * Dźwięki bez słów (v0.26, v0.27: ACK / NO / LISTEN dla komend głosowych) — iX AI Software. Piknięcia i pomruki jak u małego robota z kreskówki,
 * syntezowane na żywo (bez plików): ciekawość, radość, smutek, złość, ziewnięcie, zdziwienie, „mhm”, powitanie.
 */
object Chirp {
    const val CURIOUS = 0; const val HAPPY = 1; const val SAD = 2; const val ANGRY = 3
    const val YAWN = 4; const val SURPRISE = 5; const val MHM = 6; const val HELLO = 7; const val OOPS = 8
    // v0.27: odpowiedzi „po robociemu” na komendy głosowe
    const val ACK = 9; const val NO = 10; const val LISTEN = 11
    @Volatile var enabled = true
    private const val SR = 22050
    @Volatile private var busyUntil = 0L

    // segment: f0 → f1 [Hz], czas [ms], vibrato [Hz], głośność 0..1
    private class Seg(val f0: Float, val f1: Float, val ms: Int, val vib: Float = 0f, val vol: Float = 1f)

    private fun pattern(k: Int): List<Seg> = when (k) {
        CURIOUS -> listOf(Seg(520f, 900f, 140), Seg(0f, 0f, 40), Seg(700f, 1150f, 120))
        HAPPY -> listOf(Seg(900f, 1300f, 80), Seg(1100f, 1600f, 80), Seg(1300f, 1900f, 110, 18f))
        SAD -> listOf(Seg(700f, 520f, 260, 5f), Seg(560f, 380f, 380, 4f, 0.8f))
        ANGRY -> listOf(Seg(180f, 150f, 160, 30f), Seg(0f, 0f, 50), Seg(200f, 140f, 220, 35f))
        YAWN -> listOf(Seg(420f, 620f, 300, 0f, 0.7f), Seg(620f, 260f, 700, 6f, 0.8f))
        SURPRISE -> listOf(Seg(500f, 1500f, 110), Seg(1500f, 1400f, 90, 0f, 0.6f))
        MHM -> listOf(Seg(300f, 320f, 110, 0f, 0.6f), Seg(0f, 0f, 60), Seg(340f, 300f, 140, 0f, 0.6f))
        HELLO -> listOf(Seg(800f, 1200f, 90), Seg(0f, 0f, 30), Seg(1000f, 1500f, 90), Seg(0f, 0f, 30), Seg(1300f, 1000f, 150, 12f))
        ACK -> listOf(Seg(1200f, 1250f, 55), Seg(0f, 0f, 35), Seg(1600f, 1700f, 70))                       // „zrobione”: pik-pik w górę
        NO -> listOf(Seg(800f, 700f, 110), Seg(0f, 0f, 40), Seg(650f, 480f, 160))                         // „nie”: dwa w dół
        LISTEN -> listOf(Seg(600f, 1100f, 120, 0f, 0.8f), Seg(1100f, 1250f, 60, 0f, 0.6f))                // „słucham?”: rosnące pytanie
        else -> listOf(Seg(900f, 500f, 120), Seg(500f, 650f, 90))   // OOPS
    }

    fun play(kind: Int) {
        val s = RobotBus.s
        if (!enabled || !s.sound) return
        val now = System.currentTimeMillis(); if (now < busyUntil) return
        val segs = pattern(kind)
        val total = segs.sumOf { it.ms }
        busyUntil = now + total + 50
        val vol = (s.volume / 100f).coerceIn(0f, 1f) * 0.55f
        Thread {
            try {
                val n = SR * total / 1000
                val buf = ShortArray(n)
                var i = 0; var ph = 0.0
                for (sg in segs) {
                    val m = SR * sg.ms / 1000
                    for (j in 0 until m) {
                        if (i >= n) break
                        val u = j / m.toFloat()
                        val env = (minOf(1f, u * 12f) * minOf(1f, (1f - u) * 8f)) * sg.vol
                        if (sg.f0 <= 0f) { buf[i++] = 0; continue }
                        val f = sg.f0 + (sg.f1 - sg.f0) * u + (if (sg.vib > 0) sin(2 * PI * sg.vib * j / SR).toFloat() * 25f else 0f)
                        ph += 2 * PI * f / SR
                        val v = (sin(ph) * 0.75 + sin(ph * 2) * 0.18 + sin(ph * 3) * 0.07) * env * vol
                        buf[i++] = (v * 32000).toInt().coerceIn(-32767, 32767).toShort()
                    }
                }
                val tr = AudioTrack.Builder()
                    .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                    .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(SR).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                    .setBufferSizeInBytes(n * 2).setTransferMode(AudioTrack.MODE_STATIC).build()
                tr.write(buf, 0, n); tr.play()
                Thread.sleep(total + 120L); tr.release()
            } catch (_: Exception) {}
        }.also { it.isDaemon = true; it.start() }
    }
}
