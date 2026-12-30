package it.albyrss.app

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.net.Uri
import android.view.View
import android.widget.RemoteViews
import android.widget.RemoteViewsService
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequest
import androidx.work.WorkManager

/** Le ultime notizie nella schermata Home, con i colori scelti nell'app. */
class Widget : AppWidgetProvider() {
    override fun onUpdate(ctx: Context, manager: AppWidgetManager, ids: IntArray) = ids.forEach { manager.updateAppWidget(it, views(ctx, it)) }

    override fun onReceive(ctx: Context, intent: Intent) {
        if (intent.action == REFRESH) WorkManager.getInstance(ctx).enqueueUniqueWork("widget", ExistingWorkPolicy.KEEP, OneTimeWorkRequest.Builder(SyncWorker::class.java).build())
        else super.onReceive(ctx, intent)
    }

    companion object {
        private const val REFRESH = "it.albyrss.app.WIDGET_REFRESH"

        fun shades(ctx: Context): Shades {
            val p = ctx.getSharedPreferences("settings", 0)
            val dark = when (p.getInt("theme", 0)) { 1 -> false; 2 -> true; else -> ctx.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES }
            return Shades(p.getInt("accent", DEFAULT_ACCENT), dark)
        }

        /** Dopo un aggiornamento, una lettura o un cambio di colore. */
        fun refresh(ctx: Context) {
            val m = AppWidgetManager.getInstance(ctx) ?: return
            val ids = m.getAppWidgetIds(ComponentName(ctx, Widget::class.java))
            if (ids.isEmpty()) return
            ids.forEach { m.updateAppWidget(it, views(ctx, it)) }
            @Suppress("DEPRECATION") m.notifyAppWidgetViewDataChanged(ids, R.id.widget_list)
        }

        private fun views(ctx: Context, id: Int): RemoteViews {
            val s = shades(ctx)
            val v = RemoteViews(ctx.packageName, R.layout.widget)
            v.setInt(R.id.widget_back, "setColorFilter", s.background)
            v.setTextColor(R.id.widget_title, s.ink)
            v.setTextColor(R.id.widget_empty, s.soft)
            for (b in listOf(R.id.widget_listen, R.id.widget_refresh)) v.setInt(b, "setColorFilter", s.ink)
            @Suppress("DEPRECATION")
            v.setRemoteAdapter(R.id.widget_list, Intent(ctx, WidgetService::class.java).setData(Uri.parse("albyrss://widget/$id")))
            v.setEmptyView(R.id.widget_list, R.id.widget_empty)
            val fixed = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            v.setOnClickPendingIntent(R.id.widget_title, Notifier.openArticle(ctx, null))
            v.setOnClickPendingIntent(R.id.widget_refresh, PendingIntent.getBroadcast(ctx, 6, Intent(ctx, Widget::class.java).setAction(REFRESH), fixed))
            v.setOnClickPendingIntent(R.id.widget_listen, PendingIntent.getForegroundService(ctx, 7, Intent(ctx, AudioService::class.java).setAction(AudioService.BRIEF), fixed))
            // Modificabile perché ogni riga vi aggiunge il proprio articolo.
            val open = Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
            v.setPendingIntentTemplate(R.id.widget_list, PendingIntent.getActivity(ctx, 8, open, PendingIntent.FLAG_UPDATE_CURRENT or if (android.os.Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0))
            return v
        }
    }
}

class WidgetService : RemoteViewsService() {
    override fun onGetViewFactory(intent: Intent): RemoteViewsFactory = object : RemoteViewsFactory {
        private var list: List<Article> = emptyList()
        private var s = Widget.shades(applicationContext)
        override fun onCreate() = Unit
        override fun onDestroy() = Unit
        override fun onDataSetChanged() {
            s = Widget.shades(applicationContext)
            list = Store.get(applicationContext).articles(Filter.All, true, "").take(20)
        }
        override fun getCount() = list.size
        override fun getLoadingView(): RemoteViews? = null
        override fun getViewTypeCount() = 1
        override fun getItemId(position: Int) = list.getOrNull(position)?.id ?: 0
        override fun hasStableIds() = true
        override fun getViewAt(position: Int): RemoteViews {
            val v = RemoteViews(packageName, R.layout.widget_item)
            val a = list.getOrNull(position) ?: return v
            val hero = position == 0
            val ink = if (hero) s.onAccent else s.ink
            v.setInt(R.id.row_back, "setColorFilter", if (hero) s.accent else s.tiles[(position - 1) % s.tiles.size])
            v.setTextViewText(R.id.row_title, a.title); v.setTextColor(R.id.row_title, ink)
            v.setTextViewText(R.id.row_meta, "${a.feedTitle} · ${ago(a.published)}"); v.setTextColor(R.id.row_meta, ink)
            v.setViewVisibility(R.id.row_audio, if (a.audio != null) View.VISIBLE else View.GONE); v.setInt(R.id.row_audio, "setColorFilter", ink)
            v.setOnClickFillInIntent(R.id.row, Intent().putExtra(Notifier.EXTRA_ARTICLE, a.id))
            return v
        }
    }
}
