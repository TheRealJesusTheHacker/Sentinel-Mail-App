package net.sentinelsafeguard.mailapp.notify

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Boot (1.3.0): re-arm the IDLE push service after a restart,
 * under the same gates as every other start — signed in, push
 * on, notifications on. Wrapped so a refused background start
 * (the system restricts some foreground-service starts from
 * boot on newer Android) degrades to the periodic check, never
 * to a crash in a receiver.
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action == Intent.ACTION_BOOT_COMPLETED) {
            runCatching { IdleService.sync(context) }
        }
    }
}
