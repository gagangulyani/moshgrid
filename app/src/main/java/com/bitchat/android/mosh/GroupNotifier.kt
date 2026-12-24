package com.bitchat.android.mosh

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.bitchat.android.MainActivity
import com.bitchat.android.R

/** One notification per group for new messages, replaced as more arrive. Quieter than Help. */
object GroupNotifier {
    private const val CHANNEL_ID = "mosh_groups"
    const val EXTRA_OPEN_GROUP = "mosh_open_group"

    private fun ensureChannel(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        if (nm.getNotificationChannel(CHANNEL_ID) != null) return
        nm.createNotificationChannel(NotificationChannel(CHANNEL_ID, "Group messages", NotificationManager.IMPORTANCE_DEFAULT))
    }

    private fun id(groupId: String) = 0x47000 + (groupId.hashCode() and 0xFFF)

    fun show(context: Context, g: Group, from: String, text: String, quiet: Boolean = false) {
        if (android.os.Build.VERSION.SDK_INT >= 33 && androidx.core.content.ContextCompat.checkSelfPermission(
                context, android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) return
        runCatching {
            ensureChannel(context)
            val open = PendingIntent.getActivity(
                context, id(g.id),
                Intent(context, MainActivity::class.java).putExtra(EXTRA_OPEN_GROUP, g.id)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            val unread = g.unread
            val copy = NoteCopy.group(g.roster.name, from, MessageMarkup.preview(text), unread)
            val n = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(copy.title)
                .setContentText(copy.text)
                // A chat message keeps its whole text when opened in the shade (R12).
                .setStyle(NotificationCompat.BigTextStyle().bigText(MessageMarkup.preview(text).let { t -> if (unread > 1) "$from: $t ($unread new)" else "$from: $t" }))
                .setContentIntent(open)
                .setAutoCancel(true)
                .setSilent(quiet)
                .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                .setPublicVersion(NotificationCompat.Builder(context, CHANNEL_ID).setSmallIcon(R.drawable.ic_notification)
                    .setContentTitle(copy.publicTitle).build())
                .build()
            NotificationManagerCompat.from(context).notify(id(g.id), n)
        }.onFailure { MoshMonitor.failed("notify_failed", it) }
    }

    /**
     * 1.8: a message was deleted for everyone. If this group's notification is showing, show the newest unread
     * text that is left (quietly), or take the notification away when none is left.
     */
    fun refresh(context: Context, g: Group) {
        runCatching {
            val nm = context.getSystemService(NotificationManager::class.java) ?: return
            if (nm.activeNotifications.none { it.id == id(g.id) }) return
            val last = g.messages.lastOrNull { !it.seen && it.kind == GroupMessage.TEXT && it.status.isEmpty() }
            if (last == null || GroupMute.isMuted(context, g)) { cancel(context, g.id); return }
            val from = g.roster.members.firstOrNull { it.noiseKeyHex == last.fromKeyHex }?.name ?: "Someone"
            show(context, g, from, last.text, quiet = true)
        }.onFailure { MoshMonitor.failed("notify_failed", it) }
    }

    fun cancel(context: Context, groupId: String) {
        runCatching { NotificationManagerCompat.from(context).cancel(id(groupId)) }
    }
}
