package expo.modules.shortsblocker

import android.Manifest
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.service.quicksettings.TileService
import android.util.Log

/**
 * Turns the accessibility service itself on/off, so banking/UPI apps that refuse to run while a
 * third-party accessibility service is enabled can be used.
 *
 * Turning it back on needs WRITE_SECURE_SETTINGS, which only adb can grant:
 *   adb shell pm grant <package> android.permission.WRITE_SECURE_SETTINGS
 * Without it we can still turn the service off (disableSelf), but not back on.
 */
object ServiceToggle {
  private const val TAG = "ShortsBlocker"
  const val ACTION_RESUME = "expo.modules.shortsblocker.RESUME"
  const val DEFAULT_PAUSE_MINUTES = 15

  private val handler = Handler(Looper.getMainLooper())
  private val resumeToken = Any()

  fun serviceComponent(ctx: Context) = ComponentName(ctx, ShortsBlockerService::class.java)

  fun canManage(ctx: Context): Boolean =
    ctx.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED

  fun isEnabled(ctx: Context): Boolean {
    val enabled = Settings.Secure.getString(ctx.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
      ?: return false
    val ours = serviceComponent(ctx)
    return enabled.split(':').any { ComponentName.unflattenFromString(it) == ours }
  }

  /** Epoch millis the current pause ends at, or 0 if not paused. */
  fun pausedUntil(ctx: Context): Long = BlockerPrefs.prefs(ctx).getLong(BlockerPrefs.KEY_PAUSED_UNTIL, 0L)

  /** Writes the secure setting. Returns false if we lack the permission. */
  private fun writeEnabled(ctx: Context, on: Boolean): Boolean {
    if (!canManage(ctx)) return false
    val cr = ctx.contentResolver
    val ours = serviceComponent(ctx)
    val current = Settings.Secure.getString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES).orEmpty()
    val others = current.split(':').filter { it.isNotBlank() && ComponentName.unflattenFromString(it) != ours }
    val next = if (on) others + ours.flattenToString() else others
    return try {
      Settings.Secure.putString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, next.joinToString(":"))
      if (on) Settings.Secure.putInt(cr, Settings.Secure.ACCESSIBILITY_ENABLED, 1)
      true
    } catch (e: SecurityException) {
      Log.w(TAG, "Couldn't write accessibility settings", e)
      false
    }
  }

  /** Package of the payment app an auto-pause is waiting on, or null. */
  fun pausedFor(ctx: Context): String? = BlockerPrefs.prefs(ctx).getString(BlockerPrefs.KEY_PAUSED_FOR, null)

  /**
   * Turns the service off. With [minutes] > 0 and the adb permission, it comes back on by itself.
   * With [paymentPkg] it also comes back on as soon as you leave that app (needs Usage access).
   * Returns false if nothing could be done (no permission and the service isn't running).
   */
  fun pause(ctx: Context, minutes: Int, paymentPkg: String? = null): Boolean {
    val app = ctx.applicationContext
    // Start the watcher while the accessibility service is still bound: that's what lets us
    // start a foreground service from the background on Android 12+.
    val watching = paymentPkg != null && canManage(app) && PaymentWatchService.start(app, paymentPkg)
    val ok = writeEnabled(app, false) || ShortsBlockerService.disableRunning()
    if (!ok) {
      if (watching) PaymentWatchService.stop(app)
      return false
    }
    if (minutes > 0 && canManage(app)) {
      val until = System.currentTimeMillis() + minutes * 60_000L
      BlockerPrefs.prefs(app).edit()
        .putLong(BlockerPrefs.KEY_PAUSED_UNTIL, until)
        .apply {
          if (watching) putString(BlockerPrefs.KEY_PAUSED_FOR, paymentPkg) else remove(BlockerPrefs.KEY_PAUSED_FOR)
        }
        .apply()
      scheduleResume(app, until)
    } else {
      clearPause(app)
    }
    Log.i(TAG, "Paused for $minutes min" + if (watching) " or until $paymentPkg is left" else "")
    refreshTile(app)
    return true
  }

  /** Turns the service back on. Returns false without the adb permission. */
  fun resume(ctx: Context): Boolean {
    val app = ctx.applicationContext
    clearPause(app)
    val ok = writeEnabled(app, true)
    if (ok) Log.i(TAG, "Resumed")
    refreshTile(app)
    return ok
  }

  /** After a reboot alarms are gone: resume now if the pause is over, else reschedule. */
  fun restoreAfterBoot(ctx: Context) {
    val until = pausedUntil(ctx)
    if (until <= 0L) return
    if (until <= System.currentTimeMillis()) resume(ctx) else scheduleResume(ctx.applicationContext, until)
  }

  private fun clearPause(app: Context) {
    BlockerPrefs.prefs(app).edit()
      .remove(BlockerPrefs.KEY_PAUSED_UNTIL)
      .remove(BlockerPrefs.KEY_PAUSED_FOR)
      .apply()
    PaymentWatchService.stop(app)
    handler.removeCallbacksAndMessages(resumeToken)
    alarmManager(app).cancel(resumeIntent(app))
  }

  private fun scheduleResume(app: Context, at: Long) {
    // In-process timer: exact while the process is alive (usually the case for a short pause).
    handler.removeCallbacksAndMessages(resumeToken)
    handler.postAtTime(
      { if (pausedUntil(app) in 1..System.currentTimeMillis()) resume(app) },
      resumeToken,
      SystemClock.uptimeMillis() + (at - System.currentTimeMillis()) + 500
    )
    // Alarm: survives the process being killed. Exact alarms need a special permission on 12+,
    // so fall back to an inexact one (may fire a few minutes late).
    val am = alarmManager(app)
    val pi = resumeIntent(app)
    if (Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()) {
      am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
    } else {
      am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
    }
  }

  private fun alarmManager(ctx: Context) = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager

  private fun resumeIntent(ctx: Context): PendingIntent = PendingIntent.getBroadcast(
    ctx,
    0,
    Intent(ctx, ResumeReceiver::class.java).setAction(ACTION_RESUME),
    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
  )

  fun refreshTile(ctx: Context) {
    try {
      TileService.requestListeningState(ctx, ComponentName(ctx, BlockerTileService::class.java))
    } catch (e: Exception) {
      // Tile not added, or not allowed right now; it refreshes when the shade opens anyway.
    }
  }
}
