package it.albyrss.app

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build

object Notifier {
    private const val ALERTS = "alerts"
    const val AUDIO = "audio"
    const val EXTRA_ARTICLE = "article"
    const val EXTRA_UPDATE = "update"

    fun canNotify(ctx: Context) = Build.VERSION.SDK_INT < 33 ||
        ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    fun channels(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(ALERTS, ctx.getString(R.string.channel_alerts), NotificationManager.IMPORTANCE_DEFAULT))
        nm.createNotificationChannel(NotificationChannel(AUDIO, ctx.getString(R.string.channel_audio), NotificationManager.IMPORTANCE_LOW))
    }

    fun openArticle(ctx: Context, id: Long?): PendingIntent {
        val i = Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
        if (id != null) i.putExtra(EXTRA_ARTICLE, id)
        return PendingIntent.getActivity(ctx, (id ?: 0L).hashCode(), i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    /** Nuova versione disponibile, oppure aggiornamento appena concluso. */
    fun update(ctx: Context, title: String, text: String) {
        if (!canNotify(ctx)) return
        channels(ctx)
        val open = PendingIntent.getActivity(ctx, 11, Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP).putExtra(EXTRA_UPDATE, true), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        ctx.getSystemService(NotificationManager::class.java).notify("update", 3, Notification.Builder(ctx, ALERTS).setSmallIcon(R.drawable.ic_stat).setAutoCancel(true)
            .setContentTitle(title).setContentText(text).setContentIntent(open).build())
    }

    /** La rassegna all'ora scelta: elenco delle notizie e tasto per ascoltarle. */
    fun briefing(ctx: Context, list: List<Article>) {
        if (list.isEmpty() || !canNotify(ctx)) return
        channels(ctx)
        val style = Notification.InboxStyle()
        list.take(7).forEach { style.addLine(it.title) }
        val listen = PendingIntent.getForegroundService(ctx, 9, Intent(ctx, AudioService::class.java).setAction(AudioService.BRIEF), PendingIntent.FLAG_IMMUTABLE)
        ctx.getSystemService(NotificationManager::class.java).notify("briefing", 2, Notification.Builder(ctx, ALERTS).setSmallIcon(R.drawable.ic_stat).setAutoCancel(true)
            .setColor(ctx.getSharedPreferences("settings", 0).getInt("accent", DEFAULT_ACCENT))
            .setContentTitle(ctx.getString(R.string.briefing_ready)).setContentText(list.first().title).setStyle(style).setContentIntent(openArticle(ctx, null))
            .addAction(Notification.Action.Builder(android.graphics.drawable.Icon.createWithResource(ctx, R.drawable.ic_headphones), ctx.getString(R.string.listen), listen).build()).build())
    }

    fun alert(ctx: Context, alerts: List<Alert>) {
        if (alerts.isEmpty() || !canNotify(ctx)) return
        channels(ctx)
        val nm = ctx.getSystemService(NotificationManager::class.java)
        fun base() = Notification.Builder(ctx, ALERTS).setSmallIcon(R.drawable.ic_stat).setAutoCancel(true).setGroup(ALERTS)
        // Poche notizie: una notifica ciascuna. Il resto finisce nel riepilogo.
        for (a in alerts.takeLast(5)) nm.notify(
            "article", a.id.hashCode(),
            base().setContentTitle(a.feedTitle).setContentText(a.title).setStyle(Notification.BigTextStyle().bigText(a.title)).setContentIntent(openArticle(ctx, a.id)).build(),
        )
        if (alerts.size > 1) {
            val style = Notification.InboxStyle()
            alerts.takeLast(6).forEach { style.addLine(it.title) }
            nm.notify("summary", 1, base().setGroupSummary(true).setContentTitle(ctx.getString(R.string.new_articles, alerts.size)).setStyle(style).setContentIntent(openArticle(ctx, null)).build())
        }
    }
}
