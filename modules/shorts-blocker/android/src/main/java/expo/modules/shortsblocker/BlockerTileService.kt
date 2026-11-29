package expo.modules.shortsblocker

import android.app.PendingIntent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.text.format.DateFormat
import java.util.Date

/**
 * Quick Settings tile: tap to pause the blocker (and its accessibility service) for
 * [ServiceToggle.DEFAULT_PAUSE_MINUTES] minutes, tap again to resume. Needs the adb grant;
 * without it the tile opens the app. Long-press opens the app too (MainActivity handles
 * QS_TILE_PREFERENCES), which is how you get in while the home-screen icon is hidden.
 */
class BlockerTileService : TileService() {

  override fun onStartListening() {
    super.onStartListening()
    render()
  }

  override fun onClick() {
    super.onClick()
    if (!ServiceToggle.canManage(this)) {
      openApp()
      return
    }
    if (ServiceToggle.isEnabled(this)) {
      ServiceToggle.pause(this, ServiceToggle.DEFAULT_PAUSE_MINUTES)
    } else {
      ServiceToggle.resume(this)
    }
    render()
  }

  private fun render() {
    val tile = qsTile ?: return
    val on = ServiceToggle.isEnabled(this)
    val until = ServiceToggle.pausedUntil(this)
    tile.label = "Shorts Blocker"
    tile.state = if (on) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
    if (Build.VERSION.SDK_INT >= 29) {
      tile.subtitle = when {
        on -> "On"
        until > System.currentTimeMillis() -> "Paused till " + DateFormat.getTimeFormat(this).format(Date(until))
        else -> "Off"
      }
    }
    tile.updateTile()
  }

  private fun openApp() {
    // Not getLaunchIntentForPackage: there's none while the home-screen icon is hidden.
    val launch = LauncherIcon.openAppIntent(this) ?: return
    if (Build.VERSION.SDK_INT >= 34) {
      startActivityAndCollapse(
        PendingIntent.getActivity(this, 0, launch, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
      )
    } else {
      @Suppress("DEPRECATION", "StartActivityAndCollapseDeprecated")
      startActivityAndCollapse(launch.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
    }
  }
}
