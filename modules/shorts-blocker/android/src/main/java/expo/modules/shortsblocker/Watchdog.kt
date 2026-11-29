package expo.modules.shortsblocker

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.util.Log

/**
 * "Keep it on": about every 15 minutes (and after boot or an app update), turns the accessibility
 * service back on if something switched it off (a vendor battery cleaner, force stop, the
 * launcher's "Hide apps", the user in Settings) and blocking isn't paused. Needs the adb grant.
 *
 * Uses a non-wakeup inexact alarm: while the screen is off nothing needs blocking, and the alarm
 * is delivered once the phone wakes up.
 */
object Watchdog {
  private const val TAG = "ShortsBlocker"
  const val ACTION_CHECK = "expo.modules.shortsblocker.WATCHDOG"

  fun keepOn(ctx: Context): Boolean = BlockerPrefs.prefs(ctx).getBoolean(BlockerPrefs.KEY_KEEP_ON, true)

  fun setKeepOn(ctx: Context, on: Boolean) {
    BlockerPrefs.prefs(ctx).edit().putBoolean(BlockerPrefs.KEY_KEEP_ON, on).apply()
    if (on) {
      schedule(ctx)
      check(ctx)
    } else {
      cancel(ctx)
    }
  }

  /** Arms the repeating alarm if it isn't already. Safe to call often. */
  fun schedule(ctx: Context) {
    val app = ctx.applicationContext
    if (!keepOn(app)) return
    if (pendingIntent(app, PendingIntent.FLAG_NO_CREATE) != null) return
    val pi = pendingIntent(app, 0) ?: return
    alarmManager(app).setInexactRepeating(
      AlarmManager.ELAPSED_REALTIME,
      SystemClock.elapsedRealtime() + AlarmManager.INTERVAL_FIFTEEN_MINUTES,
      AlarmManager.INTERVAL_FIFTEEN_MINUTES,
      pi
    )
  }

  private fun cancel(ctx: Context) {
    val app = ctx.applicationContext
    val pi = pendingIntent(app, PendingIntent.FLAG_NO_CREATE) ?: return
    alarmManager(app).cancel(pi)
    pi.cancel()
  }

  /** Turns the service back on if it should be on. */
  fun check(ctx: Context) {
    val app = ctx.applicationContext
    if (!keepOn(app) || !ServiceToggle.canManage(app) || ServiceToggle.isEnabled(app)) return
    // A pause that's still running is deliberate; an expired one is resumed like any other.
    if (ServiceToggle.pausedUntil(app) > System.currentTimeMillis()) return
    Log.i(TAG, "Watchdog: service was off, turning it back on")
    ServiceToggle.resume(app)
  }

  private fun alarmManager(ctx: Context) = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager

  private fun pendingIntent(ctx: Context, flags: Int): PendingIntent? = PendingIntent.getBroadcast(
    ctx,
    1,
    Intent(ctx, ResumeReceiver::class.java).setAction(ACTION_CHECK),
    flags or PendingIntent.FLAG_IMMUTABLE
  )
}
