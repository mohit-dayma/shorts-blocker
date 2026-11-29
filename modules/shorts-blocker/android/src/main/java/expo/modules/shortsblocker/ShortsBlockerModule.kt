package expo.modules.shortsblocker

import android.app.StatusBarManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import expo.modules.kotlin.exception.Exceptions
import expo.modules.kotlin.modules.Module
import expo.modules.kotlin.modules.ModuleDefinition

class ShortsBlockerModule : Module() {
  private val context: Context
    get() = appContext.reactContext?.applicationContext ?: throw Exceptions.ReactContextLost()

  private fun startActivity(intent: Intent) {
    val activity = appContext.currentActivity
    if (activity != null) {
      activity.startActivity(intent)
    } else {
      context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
  }

  private fun serviceComponent() = ComponentName(context, ShortsBlockerService::class.java)

  override fun definition() = ModuleDefinition {
    Name("ShortsBlocker")

    OnCreate {
      try {
        Watchdog.schedule(context)
      } catch (e: Exception) {
        // No context yet; the service and boot receiver arm it too.
      }
    }

    Function("isServiceEnabled") {
      ServiceToggle.isEnabled(context)
    }

    Function("getPackageName") {
      context.packageName
    }

    // ---- pausing (for banking/UPI apps that block while an accessibility service is on) ----

    Function("canManageService") {
      ServiceToggle.canManage(context)
    }

    Function("getPausedUntil") {
      // Double: JS numbers; epoch millis, 0 when not paused.
      ServiceToggle.pausedUntil(context).toDouble()
    }

    Function("getPausedFor") {
      ServiceToggle.pausedFor(context)
    }

    Function("hasUsageAccess") {
      PaymentWatchService.hasUsageAccess(context)
    }

    Function("openUsageAccessSettings") {
      // Some ROMs reject the package-specific page; fall back to the list.
      try {
        startActivity(
          Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS, Uri.parse("package:${context.packageName}"))
        )
      } catch (e: Exception) {
        startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
      }
    }

    Function("requestNotificationPermission") {
      if (Build.VERSION.SDK_INT >= 33) {
        appContext.currentActivity?.requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 0)
      }
    }

    Function("pause") { minutes: Int ->
      ServiceToggle.pause(context, minutes)
    }

    Function("resume") {
      ServiceToggle.resume(context)
    }

    Function("getAutoPause") {
      BlockerPrefs.prefs(context).getBoolean(BlockerPrefs.KEY_AUTO_PAUSE, false)
    }

    Function("setAutoPause") { enabled: Boolean ->
      BlockerPrefs.prefs(context).edit().putBoolean(BlockerPrefs.KEY_AUTO_PAUSE, enabled).apply()
    }

    // ---- staying on ----

    Function("getKeepOn") {
      Watchdog.keepOn(context)
    }

    Function("setKeepOn") { on: Boolean ->
      Watchdog.setKeepOn(context, on)
    }

    // ---- home-screen icon ----

    Function("isIconHidden") {
      LauncherIcon.isHidden(context)
    }

    Function("setIconHidden") { hidden: Boolean ->
      LauncherIcon.setHidden(context, hidden)
    }

    /** False when hidden apps get no App-info stand-in icon (stock Android 10+ shows one). */
    Function("isStandInIconShown") {
      LauncherIcon.standInIconShown(context)
    }

    Function("canRequestAddTile") {
      Build.VERSION.SDK_INT >= 33
    }

    Function("requestAddTile") {
      if (Build.VERSION.SDK_INT >= 33) {
        context.getSystemService(StatusBarManager::class.java)?.requestAddTileService(
          ComponentName(context, BlockerTileService::class.java),
          "Shorts Blocker",
          Icon.createWithResource(context, R.drawable.ic_shorts_blocker_tile),
          context.mainExecutor
        ) { }
      }
    }

    Function("openAccessibilitySettings") {
      // Try the service's own detail page (Android 13+), fall back to the list.
      val openedDetails = Build.VERSION.SDK_INT >= 33 && try {
        startActivity(
          Intent("android.settings.ACCESSIBILITY_DETAILS_SETTINGS")
            .putExtra(Intent.EXTRA_COMPONENT_NAME, serviceComponent().flattenToString())
        )
        true
      } catch (e: Exception) {
        false
      }
      if (!openedDetails) startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
    }

    Function("openAppDetails") {
      startActivity(
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))
      )
    }

    Function("isIgnoringBatteryOptimizations") {
      val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
      pm.isIgnoringBatteryOptimizations(context.packageName)
    }

    Function("requestIgnoreBatteryOptimizations") {
      try {
        startActivity(
          Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${context.packageName}"))
        )
      } catch (e: Exception) {
        startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
      }
    }

    Function("getRules") {
      BlockerPrefs.prefs(context).getString(BlockerPrefs.KEY_RULES, null)
    }

    Function("setRules") { json: String ->
      BlockerPrefs.prefs(context).edit().putString(BlockerPrefs.KEY_RULES, json).apply()
    }

    Function("getMasterEnabled") {
      BlockerPrefs.prefs(context).getBoolean(BlockerPrefs.KEY_MASTER, true)
    }

    Function("setMasterEnabled") { enabled: Boolean ->
      BlockerPrefs.prefs(context).edit().putBoolean(BlockerPrefs.KEY_MASTER, enabled).apply()
    }

    Function("getStats") {
      BlockerPrefs.getStats(context)
    }

    Function("resetStats") {
      BlockerPrefs.prefs(context).edit().remove(BlockerPrefs.KEY_STATS).apply()
    }

    Function("getCaptureMode") {
      BlockerPrefs.prefs(context).getBoolean(BlockerPrefs.KEY_CAPTURE, false)
    }

    Function("setCaptureMode") { enabled: Boolean ->
      BlockerPrefs.prefs(context).edit().putBoolean(BlockerPrefs.KEY_CAPTURE, enabled).apply()
    }

    Function("getCapturedIds") {
      BlockerPrefs.getCaptured(context)
    }

    Function("clearCapturedIds") {
      BlockerPrefs.prefs(context).edit()
        .remove(BlockerPrefs.KEY_CAPTURED)
        .putLong(BlockerPrefs.KEY_CAPTURE_CLEARED_AT, System.currentTimeMillis())
        .apply()
    }
  }
}
