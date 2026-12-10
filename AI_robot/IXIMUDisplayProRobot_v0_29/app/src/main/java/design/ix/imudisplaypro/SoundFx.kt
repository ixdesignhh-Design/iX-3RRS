package design.ix.imudisplaypro

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import kotlin.random.Random

/** Dźwięki robota (sci-fi bipy i serwa, wygenerowane — bez praw autorskich). iX AI Software */
object SoundFx {
    const val CLICK = 0; const val BEEP = 1; const val STARTUP = 2; const val SERVO = 3; const val BOING = 4
    const val OUCH = 5; const val GIGGLE = 6; const val PURR = 7; const val POKE = 8; const val SLEEP = 9
    const val WAKE = 10; const val SCAN = 11; const val ALERT = 12; const val DIZZY = 13; const val INFO = 14
    const val LENS_START = 15; const val LENS_EMO = 16; const val PIXAR_START = 17; const val PIXAR_EMO = 18
    const val HOLO_START = 19; const val HOLO_EMO = 20; const val HUMAN_START = 21; const val HUMAN_EMO = 22

    private val res = intArrayOf(R.raw.fx_click, R.raw.fx_beep, R.raw.fx_startup, R.raw.fx_servo, R.raw.fx_boing,
        R.raw.fx_ouch, R.raw.fx_giggle, R.raw.fx_purr, R.raw.fx_poke, R.raw.fx_sleep,
        R.raw.fx_wake, R.raw.fx_scan, R.raw.fx_alert, R.raw.fx_dizzy, R.raw.fx_info,
        R.raw.fx_lens_start, R.raw.fx_lens_emo, R.raw.fx_pixar_start, R.raw.fx_pixar_emo,
        R.raw.fx_holo_start, R.raw.fx_holo_emo, R.raw.fx_human_start, R.raw.fx_human_emo)
    private val talk = intArrayOf(R.raw.fx_talk0, R.raw.fx_talk1, R.raw.fx_talk2, R.raw.fx_talk3, R.raw.fx_talk4, R.raw.fx_talk5)

    private var pool: SoundPool? = null
    private val ids = IntArray(res.size)
    private val talkIds = IntArray(talk.size)
    @Volatile var enabled = true
    @Volatile var volume = 0.8f

    fun init(c: Context) {
        if (pool != null) return
        val p = SoundPool.Builder().setMaxStreams(8).setAudioAttributes(
            AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()).build()
        val ctx = c.applicationContext
        for (i in res.indices) ids[i] = p.load(ctx, res[i], 1)
        for (i in talk.indices) talkIds[i] = p.load(ctx, talk[i], 1)
        pool = p
    }

    fun play(id: Int, vol: Float = 1f, rate: Float = 1f) {
        if (id == CLICK) Haptic.click()
        playRaw(id, vol, rate)
    }

    fun playRaw(id: Int, vol: Float = 1f, rate: Float = 1f) {
        val p = pool ?: return
        if (!enabled || id !in ids.indices) return
        val v = (volume * vol).coerceIn(0f, 1f)
        p.play(ids[id], v, v, 1, 0, rate.coerceIn(0.5f, 2f))
    }

    /** „Mowa” robota: sylaba sci-fi o losowej wysokości (dla komunikatów, zanim będzie prawdziwy głos). */
    fun talk() {
        val p = pool ?: return
        if (!enabled) return
        val v = volume * 0.55f
        p.play(talkIds[Random.nextInt(talkIds.size)], v, v, 0, 0, 0.85f + Random.nextFloat() * 0.4f)
    }
}
