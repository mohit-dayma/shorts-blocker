package expo.modules.shortsblocker

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Ends a timed pause (alarm), restores a pending pause after a reboot, and runs the
 * "keep it on" watchdog (its alarm, after boot, and after the app is updated).
 */
class ResumeReceiver : BroadcastReceiver() {
  override fun onReceive(context: Context, intent: Intent) {
    when (intent.action) {
      ServiceToggle.ACTION_RESUME -> if (ServiceToggle.pausedUntil(context) > 0L) ServiceToggle.resume(context)
      Watchdog.ACTION_CHECK -> Watchdog.check(context)
      Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED -> {
        ServiceToggle.restoreAfterBoot(context)
        Watchdog.schedule(context)
        Watchdog.check(context)
      }
    }
  }
}
