package design.ix.imudisplaypro

import android.app.Activity
import android.content.pm.PackageManager
import android.graphics.Canvas
import android.os.Build
import android.os.Bundle
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager

/** Odtwarzacz iX (deck kasetowy) na pełnym ekranie — otwierany z kafelka „Muzyka i radio”. */
class PlayerActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (Build.VERSION.SDK_INT >= 28) window.attributes = window.attributes.apply {
            layoutInDisplayCutoutMode = if (Build.VERSION.SDK_INT >= 30) WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS else WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        if (Build.VERSION.SDK_INT >= 30) window.setDecorFitsSystemWindows(false)
        RobotBus.init(this); Skins.init(this); Haptic.init(this)
        if (Music.tracks.isEmpty() && (Build.VERSION.SDK_INT < 33 && checkSelfPermission(android.Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED ||
                Build.VERSION.SDK_INT >= 33 && checkSelfPermission(android.Manifest.permission.READ_MEDIA_AUDIO) == PackageManager.PERMISSION_GRANTED))
            Thread { Music.scan(this) }.start()
        Tape.closedOnBelly = false
        setContentView(DeckView(this))
        immersive()
    }

    override fun onResume() { super.onResume(); Tape.onClose = { finish() } }
    override fun onPause() { Tape.onClose = null; super.onPause() }
    override fun onWindowFocusChanged(hasFocus: Boolean) { super.onWindowFocusChanged(hasFocus); if (hasFocus) immersive() }

    private fun immersive() {
        if (Build.VERSION.SDK_INT >= 30) window.insetsController?.let {
            it.hide(WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars())
            it.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        } else @Suppress("DEPRECATION") {
            window.decorView.systemUiVisibility = (View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION)
        }
    }

    private class DeckView(val act: Activity) : View(act) {
        private val t0 = System.nanoTime()
        override fun onDraw(c: Canvas) {
            val t = (System.nanoTime() - t0) / 1e9f
            Tape.drawBelly(c, width.toFloat(), height.toFloat(), t)
            if (MusicList.visible) MusicList.draw(c, width.toFloat(), height.toFloat(), t, RobotBus.color())
            if (Notif.onBelly) Notif.draw(c, width.toFloat(), height.toFloat(), Notif.posBelly, width * 0.075f, RobotBus.color())
            postInvalidateOnAnimation()
        }
        override fun onTouchEvent(e: MotionEvent): Boolean {
            if (MusicList.visible) return MusicList.touch(e, act)
            return Tape.touch(e, act)
        }
    }
}
