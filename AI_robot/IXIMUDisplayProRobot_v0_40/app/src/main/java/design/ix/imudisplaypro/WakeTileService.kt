package design.ix.imudisplaypro

import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService

/** Kafelek „Obudź DK2” w szybkich ustawieniach Androida — iX AI Software */
class WakeTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        qsTile?.apply {
            state = if (Dk2Service.isRunning) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
            if (Build.VERSION.SDK_INT >= 29) subtitle = if (Dk2Service.isRunning) "Budzi" else "Wył."
            updateTile()
        }
    }

    override fun onClick() {
        super.onClick()
        if (Dk2Service.isRunning) {
            Dk2Service.stop(this)
            qsTile?.apply { state = Tile.STATE_INACTIVE; updateTile() }
            return
        }
        // Start usługi przez aplikację (Android nie pozwala uruchomić jej prosto z kafelka w tle)
        val i = Intent(this, MainActivity::class.java)
            .setAction(MainActivity.ACTION_WAKE)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (Build.VERSION.SDK_INT >= 34) {
            val pi = PendingIntent.getActivity(this, 3, i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            startActivityAndCollapse(pi)
        } else {
            @Suppress("DEPRECATION") startActivityAndCollapse(i)
        }
    }
}
