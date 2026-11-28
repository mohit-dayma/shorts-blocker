package expo.modules.shortsblocker

import android.app.AppOpsManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Process
import android.util.Log

/**
 * Runs while an auto-pause is active. The accessibility service is off then, so it can't see you
 * leave the payment app; this watches the foreground app through Usage access instead and resumes
 * blocking once you're out of payment apps. The pause's timer stays as a fallback.
 *
 * A foreground service, so vivo & co. don't kill the process mid-payment.
 */
class PaymentWatchService : Service() {

  companion object {
    private const val TAG = "ShortsBlocker"
    private const val CHANNEL_ID = "payment_pause"
    private const val NOTIFICATION_ID = 4711
    private const val EXTRA_PACKAGE = "package"
    private const val POLL_MS = 1000L
    /** Must be out of payment apps this long, so a quick hop between screens doesn't count. */
    private const val LEAVE_GRACE_MS = 3000L

    /**
     * System screens payment apps open as part of their own flow: the screen-lock check
     * (com.android.settings ConfirmDeviceCredentialActivity), biometric/system UI, runtime
     * permission dialogs, Play services sheets (account picker, SMS OTP consent). Seeing one of
     * these doesn't mean you left the payment app.
     */
    private val NEUTRAL_PACKAGES = setOf(
      "com.android.systemui",
      "com.google.android.gms",
      "com.google.android.permissioncontroller",
      "com.android.permissioncontroller",
    )

    private fun isNeutral(pkg: String, cls: String?): Boolean =
      pkg in NEUTRAL_PACKAGES || cls?.endsWith("ConfirmDeviceCredentialActivity") == true

    fun hasUsageAccess(ctx: Context): Boolean {
      val ops = ctx.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
      val mode = if (Build.VERSION.SDK_INT >= 29) {
        ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), ctx.packageName)
      } else {
        @Suppress("DEPRECATION")
        ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), ctx.packageName)
      }
      return mode == AppOpsManager.MODE_ALLOWED
    }

    /** Returns false if it can't run (no Usage access, or Android refused the start). */
    fun start(ctx: Context, paymentPkg: String): Boolean {
      if (!hasUsageAccess(ctx)) return false
      val intent = Intent(ctx, PaymentWatchService::class.java).putExtra(EXTRA_PACKAGE, paymentPkg)
      return try {
        if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(intent) else ctx.startService(intent)
        true
      } catch (e: Exception) {
        Log.w(TAG, "Couldn't start payment watcher", e)
        false
      }
    }

    fun stop(ctx: Context) {
      ctx.stopService(Intent(ctx, PaymentWatchService::class.java))
    }
  }

  private val handler = Handler(Looper.getMainLooper())
  private var foreground: String? = null
  private var lastEventAt = 0L
  private var outSince = 0L

  override fun onBind(intent: Intent?): IBinder? = null

  override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
    val pkg = intent?.getStringExtra(EXTRA_PACKAGE)
    startInForeground(pkg)
    foreground = pkg
    lastEventAt = System.currentTimeMillis() - 5_000
    outSince = 0L
    handler.removeCallbacksAndMessages(null)
    handler.postDelayed(::poll, POLL_MS)
    Log.i(TAG, "Watching for leaving $pkg")
    // If we get killed, don't come back: the pause timer still resumes blocking.
    return START_NOT_STICKY
  }

  override fun onDestroy() {
    handler.removeCallbacksAndMessages(null)
    super.onDestroy()
  }

  private fun poll() {
    // Resumed some other way (tile, app, timer) or the pause was cancelled.
    if (ServiceToggle.isEnabled(this) || ServiceToggle.pausedUntil(this) <= 0L) {
      stopSelf()
      return
    }
    updateForeground()
    val fg = foreground
    val now = System.currentTimeMillis()
    if (fg != null && fg !in BlockerPrefs.PAYMENT_PACKAGES) {
      if (outSince == 0L) outSince = now
      if (now - outSince >= LEAVE_GRACE_MS) {
        Log.i(TAG, "Left payment apps (now in $fg); resuming")
        ServiceToggle.resume(this)
        stopSelf()
        return
      }
    } else {
      outSince = 0L
    }
    handler.postDelayed(::poll, POLL_MS)
  }

  private fun updateForeground() {
    val usm = getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
    val now = System.currentTimeMillis()
    val events = try {
      usm.queryEvents(lastEventAt, now)
    } catch (e: Exception) {
      return
    }
    val e = UsageEvents.Event()
    while (events.hasNextEvent()) {
      events.getNextEvent(e)
      @Suppress("DEPRECATION")
      val resumed = if (Build.VERSION.SDK_INT >= 29) {
        e.eventType == UsageEvents.Event.ACTIVITY_RESUMED
      } else {
        e.eventType == UsageEvents.Event.MOVE_TO_FOREGROUND
      }
      if (resumed && e.timeStamp >= lastEventAt && !isNeutral(e.packageName, e.className)) {
        foreground = e.packageName
        lastEventAt = e.timeStamp
      }
    }
  }

  private fun startInForeground(pkg: String?) {
    val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    if (Build.VERSION.SDK_INT >= 26) {
      nm.createNotificationChannel(
        NotificationChannel(CHANNEL_ID, "Paused for payments", NotificationManager.IMPORTANCE_LOW)
      )
    }
    val appName = pkg?.let {
      try {
        packageManager.getApplicationLabel(packageManager.getApplicationInfo(it, 0)).toString()
      } catch (e: Exception) {
        null
      }
    } ?: "the payment app"
    val resumeNow = PendingIntent.getBroadcast(
      this,
      1,
      Intent(this, ResumeReceiver::class.java).setAction(ServiceToggle.ACTION_RESUME),
      PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )
    val builder = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, CHANNEL_ID)
    else @Suppress("DEPRECATION") Notification.Builder(this)
    val notification = builder
      .setSmallIcon(R.drawable.ic_shorts_blocker_tile)
      .setContentTitle("Shorts Blocker paused")
      .setContentText("Resumes when you leave $appName")
      .setOngoing(true)
      .addAction(Notification.Action.Builder(null, "Resume now", resumeNow).build())
      .build()
    if (Build.VERSION.SDK_INT >= 34) {
      startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
    } else {
      startForeground(NOTIFICATION_ID, notification)
    }
  }
}
