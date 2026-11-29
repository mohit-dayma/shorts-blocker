package expo.modules.shortsblocker

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings
import android.service.quicksettings.TileService
import android.util.Log

/**
 * Hides/shows the home-screen icon by disabling the ".LauncherAlias" activity-alias (added by
 * plugins/withHideableLauncherIcon.js). Only that alias changes: the app, its accessibility
 * service and the tile keep running. Hiding the app with the launcher's own "Hide apps" feature
 * instead can freeze the whole app on some phones, which turns the accessibility service off.
 *
 * With the icon hidden, the app opens from a long-press on the Quick Settings tile, or from
 * Accessibility settings → Shorts Blocker → Settings.
 */
object LauncherIcon {
  private const val TAG = "ShortsBlocker"
  private const val ALIAS = "LauncherAlias"

  /**
   * Since Android 10 the launcher shows a stand-in icon (opening App info) for apps that request
   * permissions but have no launcher activity enabled. Setting this Settings.Global key to 0 turns
   * that off for every app; it needs WRITE_SECURE_SETTINGS (the adb grant).
   */
  private const val SHOW_HIDDEN_ICON_APPS = "show_hidden_icon_apps_enabled"

  private fun alias(ctx: Context) = ComponentName(ctx.packageName, "${ctx.packageName}.$ALIAS")

  fun isHidden(ctx: Context): Boolean =
    ctx.packageManager.getComponentEnabledSetting(alias(ctx)) == PackageManager.COMPONENT_ENABLED_STATE_DISABLED

  fun setHidden(ctx: Context, hidden: Boolean) {
    val app = ctx.applicationContext
    app.packageManager.setComponentEnabledSetting(
      alias(app),
      if (hidden) PackageManager.COMPONENT_ENABLED_STATE_DISABLED else PackageManager.COMPONENT_ENABLED_STATE_DEFAULT,
      PackageManager.DONT_KILL_APP
    )
    setStandInIconShown(app, !hidden)
    Log.i(TAG, if (hidden) "Launcher icon hidden" else "Launcher icon shown")
  }

  /** True when the launcher would show the App-info stand-in icon while ours is hidden. */
  fun standInIconShown(ctx: Context): Boolean =
    Settings.Global.getInt(ctx.contentResolver, SHOW_HIDDEN_ICON_APPS, 1) != 0

  private fun setStandInIconShown(ctx: Context, shown: Boolean) {
    if (!ServiceToggle.canManage(ctx)) return
    try {
      Settings.Global.putInt(ctx.contentResolver, SHOW_HIDDEN_ICON_APPS, if (shown) 1 else 0)
    } catch (e: Exception) {
      Log.w(TAG, "Couldn't change $SHOW_HIDDEN_ICON_APPS", e)
    }
  }

  /** Intent for MainActivity that works while the launcher alias is disabled. */
  fun openAppIntent(ctx: Context): Intent? {
    val intent = Intent(TileService.ACTION_QS_TILE_PREFERENCES).setPackage(ctx.packageName)
    val info = ctx.packageManager.resolveActivity(intent, 0)?.activityInfo
      ?: return ctx.packageManager.getLaunchIntentForPackage(ctx.packageName)
    return Intent(Intent.ACTION_MAIN).setClassName(info.packageName, info.name)
  }
}
