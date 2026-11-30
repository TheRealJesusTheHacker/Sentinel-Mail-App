package net.sentinelsafeguard.mailapp.notify

import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.IBinder
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import net.sentinelsafeguard.mailapp.data.AccountRepository
import net.sentinelsafeguard.mailapp.data.SecureStore
import net.sentinelsafeguard.mailapp.data.SettingsStore
import net.sentinelsafeguard.mailapp.data.mail.IdleLogic
import net.sentinelsafeguard.mailapp.data.mail.IdleWatcher

/**
 * IMAP IDLE push (1.3.0): a foreground service holding the
 * [IdleWatcher]'s dedicated connection so new mail is announced
 * as it arrives — real push, named as what it is.
 *
 * The service runs ONLY while [IdleLogic.shouldRun] holds
 * (signed in + push on + notifications on): with notifications
 * off there is nothing for push to do, and holding a connection
 * open for nothing would be battery spent on a lie. The
 * periodic WorkManager check remains scheduled regardless — it
 * is the fallback whenever this service is not running (push
 * off, service stopped by the system, repeated failures), and
 * the baseline keys are shared, so the two never double-announce
 * the same mail.
 *
 * Android requires a foreground service to show itself: the
 * ongoing notification is quiet (its own low-importance
 * channel), names what the service is doing, and opens the app.
 * After five consecutive connection failures the service stops
 * and the periodic check carries on alone — a sick server gets
 * patience, not a battery-burning spin.
 */
class IdleService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var runJob: Job? = null

    @Volatile
    private var watcher: IdleWatcher? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForeground(ONGOING_NOTIFICATION_ID, Notifier.ongoingNotification(this))
        if (runJob?.isActive != true) {
            runJob = scope.launch { runLoop() }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        runJob?.cancel()
        watcher?.close()
        scope.cancel()
        super.onDestroy()
    }

    private suspend fun runLoop() {
        val secure = SecureStore(this)
        val settings = SettingsStore(this)
        var failures = 0
        while (scope.isActive) {
            val acc = AccountRepository(secure).activeAccount()
            if (acc == null ||
                !IdleLogic.shouldRun(true, settings.pushEnabled, settings.notificationsEnabled)
            ) {
                stopSelf()
                return
            }
            val w = IdleWatcher(acc.config)
            watcher = w
            try {
                w.connect(acc.address, acc.password)
                while (scope.isActive) {
                    // The gates are re-read every wake: signing
                    // out, locking push off, or switching the
                    // account ends the session on the next cycle.
                    val current = AccountRepository(secure).activeAccount()
                    if (current?.address != acc.address ||
                        !IdleLogic.shouldRun(
                            true, settings.pushEnabled, settings.notificationsEnabled,
                        )
                    ) {
                        stopSelf()
                        return
                    }
                    val (validity, maxUid) = w.inboxState()
                    when (val decision = IdleLogic.decide(
                        baselineValidity = settings.lastSeenInboxUidValidity,
                        baselineMaxUid = settings.lastSeenInboxUid,
                        validity = validity,
                        maxUid = maxUid,
                    )) {
                        is IdleLogic.Decision.Rebaseline -> {
                            settings.lastSeenInboxUidValidity = decision.validity
                            settings.lastSeenInboxUid = decision.maxUid
                        }
                        is IdleLogic.Decision.NewMail -> {
                            settings.lastSeenInboxUidValidity = validity
                            settings.lastSeenInboxUid = decision.maxUid
                            val summaries = w.fetchNewSummaries(
                                decision.fromUidExclusive,
                                decision.maxUid,
                                IdleLogic.MAX_FETCH_PER_WAKE,
                            )
                            if (summaries.isNotEmpty()) {
                                Notifier.notifyArrivals(this, summaries)
                            }
                        }
                        IdleLogic.Decision.Nothing -> Unit
                    }
                    failures = 0
                    w.idleOnce()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failures++
                if (failures >= MAX_CONSECUTIVE_FAILURES) {
                    // The periodic check carries on; push rests
                    // until the next sync trigger (app open,
                    // settings change, boot).
                    stopSelf()
                    return
                }
                delay(IdleLogic.backoffMs(failures))
            } finally {
                w.close()
                if (watcher === w) watcher = null
            }
        }
    }

    companion object {
        private const val ONGOING_NOTIFICATION_ID = 4098
        private const val MAX_CONSECUTIVE_FAILURES = 5

        /**
         * The one door: start the service when push should be
         * running, stop it when it should not. Called on app
         * start, on sign-in/out, on the push/notification
         * settings changing, and at boot. A start the system
         * refuses (background-start limits) is a shrug — the
         * periodic check remains the standing fallback.
         */
        fun sync(context: Context) {
            val secure = SecureStore(context)
            val settings = SettingsStore(context)
            val intent = Intent(context, IdleService::class.java)
            if (IdleLogic.shouldRun(
                    hasAccount = secure.hasAccount,
                    pushEnabled = settings.pushEnabled,
                    notificationsEnabled = settings.notificationsEnabled,
                )
            ) {
                runCatching { ContextCompat.startForegroundService(context, intent) }
            } else {
                runCatching { context.stopService(intent) }
            }
        }
    }
}
