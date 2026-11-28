package expo.modules.shortsblocker

import android.content.ComponentName
import android.content.Context
import android.content.Intent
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

    Function("isServiceEnabled") {
      val enabled = Settings.Secure.getString(
        context.contentResolver,
        Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
      ) ?: return@Function false
      val ours = serviceComponent()
      enabled.split(':').any { ComponentName.unflattenFromString(it) == ours }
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
