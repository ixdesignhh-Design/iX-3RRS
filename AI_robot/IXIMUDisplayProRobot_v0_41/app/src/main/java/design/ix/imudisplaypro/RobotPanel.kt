package design.ix.imudisplaypro

import android.content.Context
import android.graphics.Color
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Robot X – szybki panel na brzuchu (v0.20) — iX AI Software
 * Mały przycisk „ROBOT” w rogu; po dotknięciu wysuwa się szklany panel:
 * STOP, szybkie bazowanie, wyprostuj, schowaj/wyjdź, Tak/Nie i inne emocje z ruchem.
 */
class RobotPanel(ctx: Context) : FrameLayout(ctx) {
    private val d = ctx.resources.displayMetrics.density
    private fun dp(v: Int) = (v * d).toInt()
    private val prefs = Prefs(ctx)
    private val accent = Color.rgb(64, 156, 255)
    private val panel = LinearLayout(ctx)
    private val status = TextView(ctx)
    private val tick = object : Runnable {
        override fun run() { if (panel.visibility == View.VISIBLE) { status.text = RobotCtl.statusText(); postDelayed(this, 300) } }
    }

    init {
        // uchwyt
        val handle = Glass.textButton(ctx, "ROBOT", accent) { toggle() }.apply { textSize = 12f; setPadding(dp(12), dp(7), dp(12), dp(7)) }
        addView(handle, LayoutParams(-2, -2, Gravity.TOP or Gravity.END).apply { setMargins(0, dp(34), dp(12), 0) })

        panel.orientation = LinearLayout.VERTICAL
        panel.background = Glass.card(ctx, 18f, 215)
        panel.setPadding(dp(12), dp(12), dp(12), dp(12))
        panel.visibility = View.GONE
        status.setTextColor(Color.rgb(150, 205, 255)); status.textSize = 12.5f
        panel.addView(status)
        row("⏹ STOP" to { RobotCtl.stop() }, "⚡ Szybkie bazowanie" to { RobotCtl.quickHome() }, tint = Color.rgb(255, 59, 48))
        row("Wyprostuj" to { RobotCtl.straighten(prefs) }, "⌂ Pełne bazowanie" to { RobotCtl.home() })
        row("Schowaj się" to { RobotCtl.playEmo(RobotCtl.EMO_SEN) }, "Wyjdź" to { RobotCtl.playEmo(RobotCtl.EMO_POBUDKA) })
        row("Tak" to { RobotCtl.playEmo(6) }, "Nie" to { RobotCtl.playEmo(7) }, "Cześć" to { RobotCtl.playEmo(8) })
        row("Radość" to { RobotCtl.playEmo(0) }, "Ciekawość" to { RobotCtl.playEmo(1) }, "Taniec" to { RobotCtl.playEmo(9) })
        row("Wyrównaj (IMU)" to { RobotLevel.correct(true) }, "Połącz" to { RobotX.autoConnect(context) }, "Zamknij" to { toggle() })
        addView(panel, LayoutParams(-1, -2, Gravity.TOP).apply { setMargins(dp(10), dp(76), dp(10), 0) })
    }

    private fun row(vararg items: Pair<String, () -> Unit>, tint: Int? = null) {
        val r = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        items.forEachIndexed { i, (t, f) ->
            r.addView(Glass.textButton(context, t, if (i == 0) tint else null) { f(); SoundFx.play(SoundFx.CLICK) }.apply {
                textSize = 13f; setPadding(dp(4), dp(11), dp(4), dp(11))
            }, LinearLayout.LayoutParams(0, -2, 1f).apply { setMargins(dp(3), dp(3), dp(3), dp(3)) })
        }
        panel.addView(r)
    }

    private fun toggle() {
        val show = panel.visibility != View.VISIBLE
        panel.visibility = if (show) View.VISIBLE else View.GONE
        if (show) { RobotX.autoConnect(context); removeCallbacks(tick); post(tick) }
    }
}
