package expo.modules.shortsblocker

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Ends a timed pause (alarm), and restores a pending pause after a reboot. */
class ResumeReceiver : BroadcastReceiver() {
  override fun onReceive(context: Context, intent: Intent) {
    when (intent.action) {
      ServiceToggle.ACTION_RESUME -> if (ServiceToggle.pausedUntil(context) > 0L) ServiceToggle.resume(context)
      Intent.ACTION_BOOT_COMPLETED -> ServiceToggle.restoreAfterBoot(context)
    }
  }
}
