package net.sentinelsafeguard.mailapp.notify

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import net.sentinelsafeguard.mailapp.MainActivity
import net.sentinelsafeguard.mailapp.R

/**
 * New-mail notifications. The small icon is the silhouette
 * mechanically derived from the owner's real logo (see
 * generate_icons.py) — the family pattern from Command App 1.5.3,
 * never a drawn mark.
 *
 * Copy honesty (1.3.0): with push on, the IDLE service announces
 * mail as it arrives, and the copy says exactly that — the
 * ongoing notification reads "Listening for new mail". The
 * periodic check remains the fallback, and nothing anywhere
 * claims announcements happen while neither is running.
 */
object Notifier {

    const val CHANNEL_ID = "new_mail"
    const val PUSH_CHANNEL_ID = "push_status"
    const val EXTRA_FOLDER = "net.sentinelsafeguard.mailapp.extra.FOLDER"
    const val EXTRA_UID = "net.sentinelsafeguard.mailapp.extra.UID"

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java)
        if (manager.getNotificationChannel(CHANNEL_ID) == null) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                context.getString(R.string.notification_channel_new_mail),
                NotificationManager.IMPORTANCE_DEFAULT,
            ).apply {
                description = context.getString(R.string.notification_channel_new_mail_desc)
            }
            manager.createNotificationChannel(channel)
        }
        if (manager.getNotificationChannel(PUSH_CHANNEL_ID) == null) {
            val pushChannel = NotificationChannel(
                PUSH_CHANNEL_ID,
                context.getString(R.string.notification_channel_push),
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = context.getString(R.string.notification_channel_push_desc)
            }
            manager.createNotificationChannel(pushChannel)
        }
    }

    /** The IDLE service's ongoing notification: quiet, honest,
     *  and tappable back into the app. */
    fun ongoingNotification(context: Context): android.app.Notification {
        ensureChannel(context)
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pending = PendingIntent.getActivity(
            context,
            ONGOING_REQUEST_CODE,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(context, PUSH_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_sentinel)
            .setContentTitle(context.getString(R.string.app_name))
            .setContentText(context.getString(R.string.push_ongoing_text))
            .setContentIntent(pending)
            .setOngoing(true)
            .build()
    }

    /**
     * Announce a batch of arrivals (1.3.0): the shape decision is
     * [NewMailNotice]'s — singles naming sender + subject up to
     * its cap, one summary above it — rendered through the same
     * builders the periodic worker has always used. Called by
     * the IDLE service; the worker keeps its own call sites.
     */
    fun notifyArrivals(
        context: Context,
        summaries: List<net.sentinelsafeguard.mailapp.data.mail.MailSummary>,
    ) {
        val notices = net.sentinelsafeguard.mailapp.data.mail.NewMailNotice.notices(
            summaries,
            net.sentinelsafeguard.mailapp.data.mail.NewMailNotice.Templates(
                summaryTitle = { count -> context.getString(R.string.notif_new_many, count) },
                summaryBody = { from -> context.getString(R.string.notif_from, from) },
            ),
        )
        for (notice in notices) {
            val uid = notice.uid
            if (uid != null) {
                notifyNewMail(context, "INBOX", uid, notice.title, notice.body)
            } else {
                notifyNewMailSummary(
                    context,
                    folder = "INBOX",
                    count = summaries.size,
                    senders = summaries.map { it.from },
                )
            }
        }
    }

    /** One notification per newly arrived message (capped by the
     * caller). Tapping opens that message in the app. */
    fun notifyNewMail(
        context: Context,
        folder: String,
        uid: Long,
        from: String,
        subject: String,
    ) {
        ensureChannel(context)
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_FOLDER, folder)
            putExtra(EXTRA_UID, uid)
        }
        val pending = PendingIntent.getActivity(
            context,
            (uid and 0x7fffffff).toInt(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_sentinel)
            .setContentTitle(from.ifBlank { context.getString(R.string.notif_fallback_title) })
            .setContentText(subject.ifBlank { context.getString(R.string.notif_no_subject) })
            .setStyle(NotificationCompat.BigTextStyle().bigText(subject))
            .setContentIntent(pending)
            .setAutoCancel(true)
            .build()
        runCatching {
            NotificationManagerCompat.from(context).notify(
                (uid and 0x7fffffff).toInt() + NOTIFICATION_BASE,
                notification,
            )
        }
    }

    /**
     * The badge-worthy summary (1.2.0): when several messages
     * arrive in one check, ONE notification carries the count
     * and the sender names instead of a stack of singles —
     * tapping it opens the inbox. It replaces the singles for
     * that check (the worker posts either singles or this).
     */
    fun notifyNewMailSummary(
        context: Context,
        folder: String,
        count: Int,
        senders: List<String>,
    ) {
        ensureChannel(context)
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_FOLDER, folder)
        }
        val pending = PendingIntent.getActivity(
            context,
            SUMMARY_REQUEST_CODE,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val names = senders.filter { it.isNotBlank() }.distinct().take(4)
        val title = if (count == 1) {
            context.getString(R.string.notif_new_one)
        } else {
            context.getString(R.string.notif_new_many, count)
        }
        val text = when {
            names.isEmpty() -> context.getString(R.string.notif_in_inbox)
            count > names.size -> context.getString(
                R.string.notif_from_others, names.joinToString(", "),
            )
            else -> context.getString(R.string.notif_from, names.joinToString(", "))
        }
        val style = NotificationCompat.InboxStyle()
            .setSummaryText(text)
        for (name in names) style.addLine(name)
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_sentinel)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(style)
            .setNumber(count)
            .setContentIntent(pending)
            .setAutoCancel(true)
            .build()
        runCatching {
            NotificationManagerCompat.from(context).notify(SUMMARY_NOTIFICATION_ID, notification)
        }
    }

    private const val NOTIFICATION_BASE = 4100
    private const val SUMMARY_NOTIFICATION_ID = 4099
    private const val SUMMARY_REQUEST_CODE = 4099
    private const val ONGOING_REQUEST_CODE = 4098
}
