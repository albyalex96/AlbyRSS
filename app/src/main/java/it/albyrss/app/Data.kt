package it.albyrss.app

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequest
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.TimeUnit

/** Errore con testo tradotto. */
class AppError(val res: Int, vararg val args: Any) : IOException()

fun Throwable.text(ctx: Context): String =
    if (this is AppError) ctx.getString(res, *args) else ctx.getString(R.string.err_network)

data class Feed(
    val id: Long, val url: String, val title: String, val site: String?, val folder: String,
    val isReddit: Boolean, val error: String?, val unread: Int,
)

data class Article(
    val id: Long, val feedId: Long, val feedTitle: String, val title: String, val link: String, val summary: String,
    val image: String?, val author: String?, val published: Long, val read: Boolean, val starred: Boolean, val ready: Boolean,
)

/** Articolo ancora da preparare. */
data class Pending(val id: Long, val link: String)

sealed interface Filter {
    data object All : Filter
    data object Starred : Filter
    data class Folder(val name: String) : Filter
    data class OfFeed(val id: Long) : Filter
}

class Store private constructor(val ctx: Context) : SQLiteOpenHelper(ctx, "albyrss.db", null, 2) {
    override fun onConfigure(db: SQLiteDatabase) {
        db.setForeignKeyConstraintsEnabled(true)
        db.enableWriteAheadLogging()
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("""CREATE TABLE feeds(id INTEGER PRIMARY KEY, url TEXT NOT NULL UNIQUE, title TEXT NOT NULL, site TEXT,
            folder TEXT NOT NULL DEFAULT '', reddit INTEGER NOT NULL DEFAULT 0, etag TEXT, modified TEXT, error TEXT)""")
        db.execSQL("""CREATE TABLE items(id INTEGER PRIMARY KEY, feed_id INTEGER NOT NULL REFERENCES feeds(id) ON DELETE CASCADE,
            guid TEXT NOT NULL, title TEXT NOT NULL, link TEXT NOT NULL, summary TEXT NOT NULL, html TEXT NOT NULL,
            full TEXT, image TEXT, author TEXT, published INTEGER NOT NULL, seen INTEGER NOT NULL,
            read INTEGER NOT NULL DEFAULT 0, starred INTEGER NOT NULL DEFAULT 0,
            tried INTEGER NOT NULL DEFAULT 0, UNIQUE(feed_id, guid))""")
        db.execSQL("CREATE INDEX items_date ON items(published DESC)")
    }

    override fun onUpgrade(db: SQLiteDatabase, old: Int, new: Int) {
        if (old < 2) db.execSQL("ALTER TABLE items ADD COLUMN tried INTEGER NOT NULL DEFAULT 0")
    }

    private fun Cursor.str(i: Int): String? = if (isNull(i)) null else getString(i)

    fun feeds(): List<Feed> = readableDatabase.rawQuery(
        """SELECT f.id, f.url, f.title, f.site, f.folder, f.reddit, f.error,
           (SELECT COUNT(*) FROM items i WHERE i.feed_id = f.id AND i.read = 0)
           FROM feeds f ORDER BY f.folder COLLATE NOCASE, f.title COLLATE NOCASE""", null
    ).use { c ->
        buildList { while (c.moveToNext()) add(Feed(c.getLong(0), c.getString(1), c.getString(2), c.str(3), c.getString(4), c.getInt(5) == 1, c.str(6), c.getInt(7))) }
    }

    private fun where(filter: Filter, args: MutableList<String>): String = when (filter) {
        Filter.All -> "1"
        Filter.Starred -> "i.starred = 1"
        is Filter.Folder -> { args += filter.name; "f.folder = ?" }
        is Filter.OfFeed -> { args += filter.id.toString(); "i.feed_id = ?" }
    }

    fun articles(filter: Filter, unreadOnly: Boolean, query: String): List<Article> {
        val args = mutableListOf<String>()
        var w = where(filter, args)
        if (unreadOnly && filter != Filter.Starred && query.isBlank()) w += " AND i.read = 0"
        if (query.isNotBlank()) {
            val q = "%" + query.trim().replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%"
            w += " AND (i.title LIKE ? ESCAPE '\\' OR i.summary LIKE ? ESCAPE '\\')"
            args += q; args += q
        }
        return readableDatabase.rawQuery(
            """SELECT i.id, i.feed_id, f.title, i.title, i.link, i.summary, i.image, i.author, i.published, i.read, i.starred, i.full IS NOT NULL
               FROM items i JOIN feeds f ON f.id = i.feed_id WHERE $w ORDER BY i.published DESC LIMIT 500""", args.toTypedArray()
        ).use { c ->
            buildList {
                while (c.moveToNext()) add(Article(c.getLong(0), c.getLong(1), c.getString(2), c.getString(3), c.getString(4),
                    c.getString(5), c.str(6), c.str(7), c.getLong(8), c.getInt(9) == 1, c.getInt(10) == 1, c.getInt(11) == 1))
            }
        }
    }

    /** (testo del feed, testo già elaborato dalle estensioni). */
    fun bodies(id: Long): Pair<String, String?> =
        readableDatabase.rawQuery("SELECT html, full FROM items WHERE id = ?", arrayOf("$id")).use { c ->
            if (c.moveToFirst()) c.getString(0) to c.str(1) else "" to null
        }

    // Una riga troppo grande non sarebbe più leggibile (limite di 2 MB di CursorWindow).
    fun saveFull(id: Long, html: String) {
        if (html.length < 600_000) writableDatabase.execSQL("UPDATE items SET full = ? WHERE id = ?", arrayOf<Any>(html, id))
    }
    /** Le estensioni sono cambiate: i testi preparati ma non ancora letti vanno rifatti. */
    fun clearPrepared() = writableDatabase.execSQL("UPDATE items SET full = NULL, tried = 0 WHERE read = 0 AND starred = 0")
    fun setTried(id: Long) = writableDatabase.execSQL("UPDATE items SET tried = 1 WHERE id = ?", arrayOf<Any>(id))

    /** Tra i primi [n] non letti, quelli ancora da preparare. */
    fun pending(filter: Filter, n: Int): List<Pending> {
        val args = mutableListOf<String>()
        val w = where(filter, args)
        return readableDatabase.rawQuery(
            """SELECT id, link FROM (SELECT i.id AS id, i.link AS link, (i.full IS NULL AND i.tried = 0) AS todo FROM items i
               JOIN feeds f ON f.id = i.feed_id WHERE $w AND i.read = 0 AND i.link LIKE 'http%' ORDER BY i.published DESC LIMIT $n) WHERE todo""",
            args.toTypedArray()
        ).use { c -> buildList { while (c.moveToNext()) add(Pending(c.getLong(0), c.getString(1))) } }
    }

    fun setRead(id: Long, v: Boolean) = writableDatabase.execSQL("UPDATE items SET read = ? WHERE id = ?", arrayOf<Any>(if (v) 1 else 0, id))
    fun setStarred(id: Long, v: Boolean) = writableDatabase.execSQL("UPDATE items SET starred = ? WHERE id = ?", arrayOf<Any>(if (v) 1 else 0, id))

    fun markAllRead(filter: Filter) {
        val args = mutableListOf<String>()
        val w = where(filter, args)
        writableDatabase.execSQL("UPDATE items SET read = 1 WHERE read = 0 AND id IN (SELECT i.id FROM items i JOIN feeds f ON f.id = i.feed_id WHERE $w)", args.toTypedArray())
    }

    /** Id del feed, oppure null se era già presente. */
    fun addFeed(url: String, title: String, site: String?, folder: String, reddit: Boolean): Long? =
        writableDatabase.insertWithOnConflict("feeds", null, ContentValues().apply {
            put("url", url); put("title", title.ifBlank { url }); put("site", site); put("folder", folder.trim()); put("reddit", if (reddit) 1 else 0)
        }, SQLiteDatabase.CONFLICT_IGNORE).takeIf { it > 0 }

    fun editFeed(id: Long, title: String, folder: String) =
        writableDatabase.execSQL("UPDATE feeds SET title = ?, folder = ? WHERE id = ?", arrayOf<Any>(title, folder.trim(), id))
    fun deleteFeed(id: Long) = writableDatabase.execSQL("DELETE FROM feeds WHERE id = ?", arrayOf<Any>(id))

    fun validators(id: Long): Pair<String?, String?> =
        readableDatabase.rawQuery("SELECT etag, modified FROM feeds WHERE id = ?", arrayOf("$id")).use { c ->
            if (c.moveToFirst()) c.str(0) to c.str(1) else null to null
        }

    fun setError(id: Long, error: String?) =
        writableDatabase.update("feeds", ContentValues().apply { put("error", error) }, "id = ?", arrayOf("$id"))

    fun saveItems(feedId: Long, feed: ParsedFeed, etag: String?, modified: String?) {
        val db = writableDatabase
        val now = System.currentTimeMillis()
        db.beginTransaction()
        try {
            feed.items.take(300).forEachIndexed { n, i ->
                val html = i.html.take(600_000)
                val v = ContentValues().apply {
                    put("title", i.title); put("link", i.link); put("summary", plainText(html).take(400)); put("html", html)
                    put("image", i.image); put("author", i.author); put("seen", now)
                }
                val changed = db.update("items", v, "feed_id = ? AND guid = ?", arrayOf("$feedId", i.guid))
                if (changed == 0) {
                    v.put("feed_id", feedId); v.put("guid", i.guid)
                    v.put("published", minOf(i.published ?: (now - n), now))
                    db.insertWithOnConflict("items", null, v, SQLiteDatabase.CONFLICT_IGNORE)
                }
            }
            // Si eliminano solo articoli letti, senza stella e spariti dal feed da un mese.
            db.execSQL("DELETE FROM items WHERE feed_id = ? AND read = 1 AND starred = 0 AND seen < ?", arrayOf<Any>(feedId, now - 30L * 86_400_000))
            db.update("feeds", ContentValues().apply { put("etag", etag); put("modified", modified); putNull("error") }, "id = ?", arrayOf("$feedId"))
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }

    companion object {
        @Volatile private var instance: Store? = null
        fun get(ctx: Context): Store = instance ?: synchronized(this) { instance ?: Store(ctx.applicationContext).also { instance = it } }
    }
}

class Response(val url: String, val body: ByteArray, val type: String?, val etag: String?, val modified: String?, val notModified: Boolean) {
    val text get() = decodeBody(body, type)
}

object Http {
    private const val UA = "AlbyRSS/0.1 (Android; +https://github.com/albyalex96/AlbyRSS)"
    private const val MAX = 8 * 1024 * 1024

    fun get(start: String, etag: String? = null, modified: String? = null): Response {
        var url = start
        repeat(6) {
            val c = URL(url).openConnection() as? HttpURLConnection ?: throw AppError(R.string.err_network)
            try {
                c.connectTimeout = 15_000; c.readTimeout = 20_000
                c.instanceFollowRedirects = false
                c.setRequestProperty("User-Agent", UA)
                c.setRequestProperty("Accept", "application/rss+xml, application/atom+xml, application/xml;q=0.9, text/html;q=0.8, */*;q=0.5")
                etag?.let { c.setRequestProperty("If-None-Match", it) }
                modified?.let { c.setRequestProperty("If-Modified-Since", it) }
                val code = c.responseCode
                if (code == 304) return Response(url, ByteArray(0), null, etag, modified, true)
                val next = c.getHeaderField("Location")
                if (code in 301..308 && next != null) { url = resolveUrl(url, next); return@repeat }
                if (code !in 200..299) throw AppError(R.string.err_http, code)
                val out = ByteArrayOutputStream()
                c.inputStream.use { s ->
                    val buf = ByteArray(16_384)
                    while (true) {
                        val n = s.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        if (out.size() > MAX) throw AppError(R.string.err_big)
                    }
                }
                return Response(url, out.toByteArray(), c.contentType, c.getHeaderField("ETag"), c.getHeaderField("Last-Modified"), false)
            } finally { c.disconnect() }
        }
        throw AppError(R.string.err_redirects)
    }
}

object Sync {
    private val gate = Semaphore(6)

    suspend fun refresh(store: Store, feeds: List<Feed>) = coroutineScope {
        feeds.filter { !it.isReddit }.map { f -> async(Dispatchers.IO) { gate.withPermit { one(store, f) } } }.awaitAll()
        Unit
    }

    private fun one(store: Store, f: Feed) {
        try {
            val (etag, modified) = store.validators(f.id)
            val r = Http.get(f.url, etag, modified)
            if (r.notModified) { store.setError(f.id, null); return }
            val parsed = parseFeed(r.text, r.url) ?: throw AppError(R.string.err_not_feed)
            store.saveItems(f.id, parsed, r.etag, r.modified)
        } catch (e: Exception) {
            store.setError(f.id, e.text(store.ctx))
        }
    }

    /** Accetta un feed, un sito qualunque o un subreddit. Restituisce il nome aggiunto. */
    suspend fun add(store: Store, input: String, folder: String): String = withContext(Dispatchers.IO) {
        subreddit(input)?.let { name ->
            store.addFeed("https://www.reddit.com/r/$name/", "r/$name", null, folder, true) ?: throw AppError(R.string.err_already)
            return@withContext "r/$name"
        }
        val url = input.trim().let { if (it.contains("://")) it else "https://$it" }
        val (r, feed) = find(url) ?: throw AppError(R.string.err_none_found)
        val id = store.addFeed(r.url, feed.title, feed.site, folder, false) ?: throw AppError(R.string.err_already)
        store.saveItems(id, feed, r.etag, r.modified)
        feed.title.ifBlank { r.url }
    }

    private fun find(url: String): Pair<Response, ParsedFeed>? {
        val page = Http.get(url)
        val text = page.text
        parseFeed(text, page.url)?.let { return page to it }
        val guesses = discoverFeeds(text, page.url).take(4) + listOf("/feed/", "/rss", "/rss.xml", "/feed.xml").map { resolveUrl(page.url, it) }
        for (g in guesses.distinct()) try {
            val r = Http.get(g)
            parseFeed(r.text, r.url)?.let { return r to it }
        } catch (_: Exception) { }
        return null
    }

    fun schedule(ctx: Context, hours: Int) {
        val wm = WorkManager.getInstance(ctx)
        if (hours <= 0) { wm.cancelUniqueWork("sync"); return }
        val req = PeriodicWorkRequest.Builder(SyncWorker::class.java, hours.toLong(), TimeUnit.HOURS)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build()
        wm.enqueueUniquePeriodicWork("sync", ExistingPeriodicWorkPolicy.UPDATE, req)
    }
}

class SyncWorker(ctx: Context, params: WorkerParameters) : Worker(ctx, params) {
    override fun doWork(): Result {
        val store = Store.get(applicationContext)
        runBlocking {
            Sync.refresh(store, store.feeds())
            // Android concede 10 minuti in tutto.
            if (Prefetch.allowed(applicationContext)) withContext(Dispatchers.Main) { Prefetch.batch(applicationContext, 6 * 60_000L) }
        }
        return Result.success()
    }
}
