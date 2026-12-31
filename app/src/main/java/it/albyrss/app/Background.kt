package it.albyrss.app

import android.app.Activity
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.compose.runtime.mutableStateMapOf
import androidx.work.Constraints
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequest
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.Calendar

private val ONLINE = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

// ---------- Salva da altre app ----------

/** "Salva in AlbyRSS" nel menu Condividi: salva e torna subito all'app di partenza. */
class SaveActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val text = intent?.getStringExtra(Intent.EXTRA_TEXT).orEmpty()
        val link = Regex("https?://\\S+").find(text)?.value
        val app = applicationContext
        if (link == null) Toast.makeText(app, R.string.save_no_link, Toast.LENGTH_LONG).show()
        else {
            val title = intent.getStringExtra(Intent.EXTRA_SUBJECT) ?: text.replace(link, "").trim().ifEmpty { null }
            Toast.makeText(app, R.string.save_done, Toast.LENGTH_SHORT).show()
            Thread {
                val id = Store.get(app).saveLink(link, title)
                WorkManager.getInstance(app).enqueueUniqueWork("save-$id", ExistingWorkPolicy.KEEP,
                    OneTimeWorkRequest.Builder(SaveWorker::class.java).setInputData(Data.Builder().putLong("id", id).putString("url", link).build()).setConstraints(ONLINE).build())
            }.start()
        }
        finish()
    }
}

/** Passa il link dalle estensioni e ne conserva il testo, anche ad app chiusa. */
class SaveWorker(ctx: Context, p: WorkerParameters) : Worker(ctx, p) {
    override fun doWork(): Result {
        val id = inputData.getLong("id", 0); val url = inputData.getString("url") ?: return Result.failure()
        runBlocking { withContext(Dispatchers.Main) { Prefetch.one(applicationContext, Pending(id, url)) } }
        return Result.success()
    }
}

// ---------- Rassegna del mattino ----------

object Briefing {
    const val SIZE = 12
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("settings", 0)
    fun enabled(ctx: Context) = prefs(ctx).getBoolean("briefing", false)
    /** Minuti dalla mezzanotte. */
    fun at(ctx: Context) = prefs(ctx).getInt("briefingAt", 7 * 60 + 30)

    fun schedule(ctx: Context) {
        val am = ctx.getSystemService(AlarmManager::class.java)
        val pi = PendingIntent.getBroadcast(ctx, 5, Intent(ctx, BriefingReceiver::class.java).setAction("briefing"), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        if (!enabled(ctx)) { am.cancel(pi); return }
        val t = Calendar.getInstance().apply { set(Calendar.HOUR_OF_DAY, at(ctx) / 60); set(Calendar.MINUTE, at(ctx) % 60); set(Calendar.SECOND, 0) }
        if (t.timeInMillis <= System.currentTimeMillis() + 5_000) t.add(Calendar.DAY_OF_YEAR, 1)
        // Senza permesso per le sveglie esatte: Android può ritardarla di qualche minuto.
        am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, t.timeInMillis, pi)
    }
}

class BriefingReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        Briefing.schedule(ctx)
        if (intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) Updater.clean(ctx)
        // Android chiude l'app mentre la aggiorna: un avviso permette di rientrare con un tocco.
        if (intent.action == Intent.ACTION_MY_PACKAGE_REPLACED && ctx.getSharedPreferences("settings", 0).getBoolean("updating", false))
            Notifier.update(ctx, ctx.getString(R.string.update_done, Updater.version(ctx)), ctx.getString(R.string.update_reopen))
        if (intent.action == "briefing" && Briefing.enabled(ctx))
            WorkManager.getInstance(ctx).enqueueUniqueWork("briefing", ExistingWorkPolicy.REPLACE, OneTimeWorkRequest.Builder(BriefingWorker::class.java).build())
    }
}

class BriefingWorker(ctx: Context, p: WorkerParameters) : Worker(ctx, p) {
    override fun doWork(): Result {
        val ctx = applicationContext; val store = Store.get(ctx)
        val list = runBlocking {
            Sync.refresh(store, store.feeds()); Sync.organize(store)
            val list = store.briefing(Briefing.SIZE)
            // I testi devono essere pronti prima dell'avviso, per ascoltarli senza attese.
            if (Prefetch.allowed(ctx)) withContext(Dispatchers.Main) {
                val end = System.currentTimeMillis() + 2 * 60_000
                for (a in list) if (!a.ready && a.link.startsWith("http") && a.mode in listOf(OpenMode.AUTO, OpenMode.PLAIN) && System.currentTimeMillis() < end)
                    Prefetch.one(ctx, Pending(a.id, a.link, a.mode == OpenMode.PLAIN))
            }
            list
        }
        Notifier.briefing(ctx, list)
        Widget.refresh(ctx)
        return Result.success()
    }
}

// ---------- Puntate scaricate ----------

object Downloads {
    /** Avanzamento da 0 a 1 delle puntate in arrivo; -1 = in coda. */
    val progress = mutableStateMapOf<Long, Float>()
    /** Cambia a ogni scaricamento finito o eliminato. */
    val changed = androidx.compose.runtime.mutableIntStateOf(0)
    fun dir(ctx: Context) = File(ctx.filesDir, "podcasts").apply { mkdirs() }

    fun start(ctx: Context, id: Long, url: String) {
        progress[id] = -1f
        WorkManager.getInstance(ctx).enqueueUniqueWork("download-$id", ExistingWorkPolicy.KEEP,
            OneTimeWorkRequest.Builder(DownloadWorker::class.java).setInputData(Data.Builder().putLong("id", id).putString("url", url).build()).setConstraints(ONLINE).build())
    }

    fun cancel(ctx: Context, id: Long) { WorkManager.getInstance(ctx).cancelUniqueWork("download-$id"); progress.remove(id) }

    /** Fuori dal thread principale. */
    fun remove(ctx: Context, id: Long) {
        val s = Store.get(ctx)
        s.article(id)?.file?.let { File(it).delete(); s.setFile(id, null); ctx.mainExecutor.execute { changed.intValue++ } }
    }

    /** Elimina i file rimasti senza puntata (fonte tolta o articolo scaduto). */
    fun tidy(ctx: Context) {
        val keep = Store.get(ctx).files()
        dir(ctx).listFiles()?.filter { it.absolutePath !in keep && System.currentTimeMillis() - it.lastModified() > 3_600_000 }?.forEach { it.delete() }
    }
}

class DownloadWorker(ctx: Context, p: WorkerParameters) : Worker(ctx, p) {
    override fun doWork(): Result {
        val ctx = applicationContext
        val id = inputData.getLong("id", 0); var url = inputData.getString("url") ?: return Result.failure()
        val part = File(Downloads.dir(ctx), "$id.part"); val out = File(Downloads.dir(ctx), "$id.audio")
        fun show(v: Float?) = ctx.mainExecutor.execute { if (v == null) Downloads.progress.remove(id) else if (!isStopped) Downloads.progress[id] = v }
        try {
            for (hop in 0..7) {
                val c = URL(url).openConnection() as HttpURLConnection
                try {
                    c.instanceFollowRedirects = false; c.connectTimeout = 15_000; c.readTimeout = 30_000
                    c.setRequestProperty("User-Agent", Http.UA)
                    val next = c.getHeaderField("Location")
                    if (c.responseCode in 301..308 && next != null) { url = resolveUrl(url, next); continue }
                    if (c.responseCode != 200) throw IOException("HTTP ${c.responseCode}")
                    val total = c.contentLengthLong; var done = 0L; var last = 0L
                    c.inputStream.use { i -> part.outputStream().use { o ->
                        val buf = ByteArray(65_536)
                        while (true) {
                            if (isStopped) { part.delete(); return Result.failure() }
                            val n = i.read(buf); if (n < 0) break
                            o.write(buf, 0, n); done += n
                            if (total > 0 && done - last > total / 100) { last = done; show(done.toFloat() / total) }
                        }
                    } }
                    if (total > 0 && done < total) throw IOException("Interrotto")
                    if (!part.renameTo(out)) throw IOException("File")
                    Store.get(ctx).setFile(id, out.absolutePath)
                    ctx.mainExecutor.execute { Downloads.changed.intValue++ }
                    show(null)
                    return Result.success()
                } finally { c.disconnect() }
            }
        } catch (_: IOException) { }
        part.delete(); show(null)
        return if (runAttemptCount < 2 && !isStopped) Result.retry() else Result.failure()
    }
}
