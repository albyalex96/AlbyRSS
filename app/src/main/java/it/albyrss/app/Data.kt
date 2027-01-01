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
    val isReddit: Boolean, val error: String?, val unread: Int, val notify: Boolean, val mode: OpenMode, val kind: SourceKind,
)

data class Article(
    val id: Long, val feedId: Long, val feedTitle: String, val title: String, val link: String, val summary: String,
    val image: String?, val author: String?, val published: Long, val read: Boolean, val starred: Boolean, val ready: Boolean,
    val audio: String?, val duration: Int?, val mode: OpenMode, val kind: SourceKind, val file: String?,
)

enum class RuleAction { HIDE, NOTIFY, STAR, KEEP }

/** Come aprire gli articoli di una fonte. */
enum class OpenMode { AUTO, WEB, PLAIN, FEED }

/** Regola sulle parole. [feedId] ha la precedenza su [folder]; entrambi null = ovunque. */
data class Rule(val id: Long, val words: String, val inText: Boolean, val feedId: Long?, val folder: String?, val action: RuleAction)

data class Note(val id: Long, val itemId: Long, val quote: String, val note: String, val articleTitle: String, val feedTitle: String, val link: String, val place: String = "")

/** Articolo appena arrivato di cui avvisare. */
data class Alert(val id: Long, val title: String, val feedTitle: String)

/** Articolo ancora da preparare. */
data class Pending(val id: Long, val link: String, val plain: Boolean = false)

sealed interface Filter {
    data object All : Filter
    data object Starred : Filter
    data object Audio : Filter
    data class Folder(val name: String) : Filter
    data class OfFeed(val id: Long) : Filter
}

class Store private constructor(val ctx: Context) : SQLiteOpenHelper(ctx, "albyrss.db", null, 7) {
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
        version3(db)
        version4(db)
        version5(db)
        version6(db)
        version7(db)
    }

    /** Icone scelte per le cartelle; senza riga l'icona è automatica. */
    private fun version7(db: SQLiteDatabase) = db.execSQL("CREATE TABLE folders(name TEXT PRIMARY KEY, icon TEXT NOT NULL)")

    /** Foto grande trovata aprendo la pagina: molti feed non ne hanno, o ne hanno una minuscola. */
    private fun version6(db: SQLiteDatabase) = db.execSQL("ALTER TABLE items ADD COLUMN photo TEXT")

    private fun version5(db: SQLiteDatabase) {
        // Testo semplice per la ricerca; NULL = da ricavare.
        db.execSQL("ALTER TABLE items ADD COLUMN body TEXT")
        db.execSQL("ALTER TABLE notes ADD COLUMN place TEXT NOT NULL DEFAULT ''")
    }

    private fun version4(db: SQLiteDatabase) {
        db.execSQL("ALTER TABLE feeds ADD COLUMN mode INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE items ADD COLUMN file TEXT")
    }

    private fun version3(db: SQLiteDatabase) {
        db.execSQL("ALTER TABLE feeds ADD COLUMN notify INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE items ADD COLUMN audio TEXT")
        db.execSQL("ALTER TABLE items ADD COLUMN duration INTEGER")
        db.execSQL("ALTER TABLE items ADD COLUMN position INTEGER NOT NULL DEFAULT 0")
        // hidden: 0 = visibile, 1 = nascosto da un filtro, 2 = doppione. checked: regole già applicate.
        db.execSQL("ALTER TABLE items ADD COLUMN hidden INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE items ADD COLUMN checked INTEGER NOT NULL DEFAULT 0")
        db.execSQL("UPDATE items SET checked = 1")
        db.execSQL("""CREATE TABLE rules(id INTEGER PRIMARY KEY, words TEXT NOT NULL, in_text INTEGER NOT NULL,
            feed_id INTEGER REFERENCES feeds(id) ON DELETE CASCADE, folder TEXT, action INTEGER NOT NULL)""")
        db.execSQL("""CREATE TABLE notes(id INTEGER PRIMARY KEY, item_id INTEGER NOT NULL REFERENCES items(id) ON DELETE CASCADE,
            quote TEXT NOT NULL, note TEXT NOT NULL DEFAULT '', created INTEGER NOT NULL)""")
        db.execSQL("CREATE INDEX notes_item ON notes(item_id)")
    }

    override fun onUpgrade(db: SQLiteDatabase, old: Int, new: Int) {
        if (old < 2) db.execSQL("ALTER TABLE items ADD COLUMN tried INTEGER NOT NULL DEFAULT 0")
        if (old < 3) version3(db)
        if (old < 4) version4(db)
        if (old < 5) version5(db)
        if (old < 6) version6(db)
        if (old < 7) version7(db)
    }

    private fun Cursor.str(i: Int): String? = if (isNull(i)) null else getString(i)

    fun feeds(): List<Feed> = readableDatabase.rawQuery(
        """SELECT f.id, f.url, f.title, f.site, f.folder, f.reddit, f.error,
           (SELECT COUNT(*) FROM items i WHERE i.feed_id = f.id AND i.read = 0 AND i.hidden = 0), f.notify, f.mode,
           EXISTS(SELECT 1 FROM items i WHERE i.feed_id = f.id AND i.audio IS NOT NULL)
           FROM feeds f WHERE f.url <> '$SAVED_FEED' ORDER BY f.folder COLLATE NOCASE, f.title COLLATE NOCASE""", null
    ).use { c ->
        buildList { while (c.moveToNext()) add(Feed(c.getLong(0), c.getString(1), c.getString(2), c.str(3), c.getString(4), c.getInt(5) == 1, c.str(6), c.getInt(7), c.getInt(8) == 1,
            mode(c.getInt(9)), sourceKind(c.getString(1), c.getInt(10) == 1))) }
    }

    private fun mode(v: Int) = OpenMode.entries.getOrElse(v) { OpenMode.AUTO }

    private fun where(filter: Filter, args: MutableList<String>): String = when (filter) {
        Filter.All -> "f.url <> '$SAVED_FEED'"
        Filter.Starred -> "i.starred = 1"
        Filter.Audio -> "i.audio IS NOT NULL"
        is Filter.Folder -> { args += filter.name; "f.folder = ?" }
        is Filter.OfFeed -> { args += filter.id.toString(); "i.feed_id = ?" }
    }

    fun articles(filter: Filter, unreadOnly: Boolean, query: String): List<Article> {
        val args = mutableListOf<String>()
        var w = where(filter, args) + if (filter == Filter.Starred) "" else " AND i.hidden = 0"
        if (unreadOnly && filter != Filter.Starred && filter != Filter.Audio && query.isBlank()) w += " AND i.read = 0"
        if (query.isNotBlank()) {
            // Tutte le parole, in qualunque ordine; tra virgolette la frase esatta.
            val exact = query.trim().removeSurrounding("\"")
            for (word in if (exact != query.trim()) listOf(exact) else exact.split(Regex("\\s+"))) {
                fun like(s: String) = "%" + s.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%"
                w += " AND (i.body LIKE ? ESCAPE '\\' OR i.title LIKE ? ESCAPE '\\' OR i.summary LIKE ? ESCAPE '\\')"
                args += like(fold(word)); args += like(word); args += like(word)
            }
        }
        return articlesWhere(w, args)
    }

    fun article(id: Long): Article? = articlesWhere("i.id = ?", listOf("$id")).firstOrNull()

    private fun articlesWhere(w: String, args: List<String>): List<Article> {
        return readableDatabase.rawQuery(
            """SELECT i.id, i.feed_id, f.title, i.title, i.link, i.summary, COALESCE(i.photo, i.image), i.author, i.published, i.read, i.starred,
                      i.full IS NOT NULL, i.audio, i.duration, f.mode, f.url, i.file
               FROM items i JOIN feeds f ON f.id = i.feed_id WHERE $w ORDER BY i.published DESC LIMIT 500""", args.toTypedArray()
        ).use { c ->
            buildList {
                while (c.moveToNext()) add(Article(c.getLong(0), c.getLong(1), c.getString(2), c.getString(3), c.getString(4),
                    c.getString(5), c.str(6), c.str(7), c.getLong(8), c.getInt(9) == 1, c.getInt(10) == 1, c.getInt(11) == 1,
                    c.str(12), if (c.isNull(13)) null else c.getInt(13), mode(c.getInt(14)), sourceKind(c.getString(15), !c.isNull(12)), c.str(16)))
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
        if (html.length < 600_000) { writableDatabase.execSQL("UPDATE items SET full = ?, body = NULL WHERE id = ?", arrayOf<Any>(html, id)); index() }
    }

    /** Prepara per la ricerca gli articoli nuovi o cambiati. Fuori dal thread principale. */
    fun index() = synchronized(indexing) {
        val db = writableDatabase
        while (true) {
            val ids = db.rawQuery("SELECT id FROM items WHERE body IS NULL ORDER BY published DESC LIMIT 40", null).use { c -> buildList { while (c.moveToNext()) add(c.getLong(0)) } }
            if (ids.isEmpty()) break
            val texts = ids.map { id ->
                id to try {
                    db.rawQuery("SELECT title, summary, coalesce(full, html) FROM items WHERE id = ?", arrayOf("$id")).use { c ->
                        if (c.moveToFirst()) fold(c.getString(0) + "\n" + c.getString(1) + "\n" + plainText(c.getString(2))) else ""
                    }
                } catch (_: Exception) { "" }
            }
            db.beginTransaction()
            try { for ((id, t) in texts) db.execSQL("UPDATE items SET body = ? WHERE id = ?", arrayOf<Any>(t, id)); db.setTransactionSuccessful() } finally { db.endTransaction() }
        }
    }
    private val indexing = Any()

    /** Libera spazio: via i testi completi, tranne quelli con la stella o evidenziati. */
    fun dropTexts() {
        writableDatabase.execSQL("UPDATE items SET full = NULL, tried = 0, body = NULL WHERE full IS NOT NULL AND starred = 0 AND id NOT IN (SELECT item_id FROM notes)")
        index()
        writableDatabase.execSQL("VACUUM")
    }
    /** Le estensioni sono cambiate: i testi preparati ma non ancora letti vanno rifatti. */
    fun clearPrepared() = writableDatabase.execSQL("UPDATE items SET body = CASE WHEN full IS NULL THEN body END, full = NULL, tried = 0 WHERE read = 0 AND starred = 0")
    fun setLink(id: Long, url: String) = writableDatabase.execSQL("UPDATE items SET link = ? WHERE id = ?", arrayOf<Any>(url, id))
    fun setPhoto(id: Long, page: String?, first: String?) =
        writableDatabase.execSQL("UPDATE items SET photo = COALESCE(?, ?) WHERE id = ?", arrayOf<Any?>(page, first, id))
    fun photo(id: Long): String? = readableDatabase.rawQuery("SELECT COALESCE(photo, image) FROM items WHERE id = ?", arrayOf("$id")).use { if (it.moveToFirst()) it.getString(0) else null }

    /** La scelta sui cookie vale per tutto il giornale: gli articoli saltati si possono preparare. */
    fun retry(id: Long) = writableDatabase.execSQL("UPDATE items SET tried = 0 WHERE full IS NULL AND feed_id = (SELECT feed_id FROM items WHERE id = ?)", arrayOf<Any>(id))
    fun retryAll() = writableDatabase.execSQL("UPDATE items SET tried = 0 WHERE full IS NULL AND read = 0")

    fun setTried(id: Long) = writableDatabase.execSQL("UPDATE items SET tried = 1 WHERE id = ?", arrayOf<Any>(id))

    /** Tra i primi [n] non letti, quelli ancora da preparare. */
    fun pending(filter: Filter, n: Int): List<Pending> {
        val args = mutableListOf<String>()
        val w = where(filter, args)
        return readableDatabase.rawQuery(
            """SELECT id, link, mode FROM (SELECT i.id AS id, i.link AS link, f.mode AS mode, (i.full IS NULL AND i.tried = 0) AS todo FROM items i
               JOIN feeds f ON f.id = i.feed_id WHERE $w AND i.read = 0 AND i.hidden = 0 AND i.audio IS NULL AND f.mode IN (0, 2)
               AND i.link LIKE 'http%' AND i.link NOT LIKE '%youtube.com/%' ORDER BY i.published DESC LIMIT $n) WHERE todo""",
            args.toTypedArray()
        ).use { c -> buildList { while (c.moveToNext()) add(Pending(c.getLong(0), c.getString(1), c.getInt(2) == OpenMode.PLAIN.ordinal)) } }
    }

    // ---------- Link salvati da altre app ----------

    /** Salva un link nella fonte nascosta "salvati"; restituisce l'articolo. */
    fun saveLink(url: String, title: String?): Long {
        val db = writableDatabase
        val feed = db.rawQuery("SELECT id FROM feeds WHERE url = ?", arrayOf(SAVED_FEED)).use { if (it.moveToFirst()) it.getLong(0) else null }
            ?: addFeed(SAVED_FEED, ctx.getString(R.string.saved_links), null, "", false)!!
        db.rawQuery("SELECT id FROM items WHERE feed_id = ? AND guid = ?", arrayOf("$feed", url)).use { if (it.moveToFirst()) { setStarred(it.getLong(0), true); return it.getLong(0) } }
        val now = System.currentTimeMillis()
        return db.insert("items", null, ContentValues().apply {
            put("feed_id", feed); put("guid", url); put("title", title?.trim()?.ifEmpty { null } ?: url); put("link", url)
            put("summary", ""); put("html", ""); put("published", now); put("seen", now); put("starred", 1); put("checked", 1)
        })
    }

    /** Pagina aperta da un link: l'articolo se c'è già, altrimenti una voce provvisoria tolta al prossimo avvio. True = provvisoria. */
    fun linked(url: String): Pair<Long, Boolean> {
        val db = writableDatabase; val plain = url.substringBefore('#')
        db.rawQuery("SELECT i.id FROM items i JOIN feeds f ON f.id = i.feed_id WHERE f.url <> '$SAVED_FEED' AND i.audio IS NULL AND i.link IN (?, ?) LIMIT 1", arrayOf(url, plain)).use { if (it.moveToFirst()) return it.getLong(0) to false }
        db.rawQuery("SELECT i.id FROM items i JOIN feeds f ON f.id = i.feed_id WHERE f.url = '$SAVED_FEED' AND i.guid = ?", arrayOf(plain)).use { if (it.moveToFirst()) return it.getLong(0) to true }
        val id = saveLink(plain, plain.substringAfter("://").substringBefore('/').removePrefix("www."))
        db.execSQL("UPDATE items SET starred = 0, read = 1 WHERE id = ?", arrayOf<Any>(id))
        return id to true
    }

    /** Completa un link salvato con titolo e immagine trovati nella pagina. */
    fun describe(id: Long, title: String, image: String?, summary: String) = writableDatabase.execSQL(
        """UPDATE items SET title = CASE WHEN ? <> '' THEN ? ELSE title END, image = COALESCE(image, ?), summary = ?
           WHERE id = ? AND feed_id IN (SELECT id FROM feeds WHERE url = '$SAVED_FEED')""", arrayOf<Any?>(title, title, image, summary, id))

    // ---------- Rassegna e puntate scaricate ----------

    /** Le notizie non lette dell'ultimo giorno, a turno tra le fonti. */
    fun briefing(n: Int): List<Article> {
        val since = System.currentTimeMillis() - 86_400_000L
        val list = articlesWhere("i.read = 0 AND i.hidden = 0 AND i.audio IS NULL AND f.url <> '$SAVED_FEED' AND i.link NOT LIKE '%youtube.com/%' AND i.published > $since", emptyList())
        return takeTurns(list, n) { it.feedId }
    }

    fun setFile(id: Long, path: String?) = writableDatabase.update("items", ContentValues().apply { put("file", path) }, "id = ?", arrayOf("$id"))
    fun fileMap(): Map<Long, String> = readableDatabase.rawQuery("SELECT id, file FROM items WHERE file IS NOT NULL", null).use { c -> buildMap { while (c.moveToNext()) put(c.getLong(0), c.getString(1)) } }
    fun files(): Set<String> = readableDatabase.rawQuery("SELECT file FROM items WHERE file IS NOT NULL", null).use { c -> buildSet { while (c.moveToNext()) add(c.getString(0)) } }

    /** Pulizia all'avvio: link salvati a cui è stata tolta la stella. */
    fun tidy() = writableDatabase.execSQL("DELETE FROM items WHERE starred = 0 AND feed_id IN (SELECT id FROM feeds WHERE url = '$SAVED_FEED') AND id NOT IN (SELECT item_id FROM notes)")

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

    fun folderIcons(): Map<String, String> = readableDatabase.rawQuery("SELECT name, icon FROM folders", null).use { c -> buildMap { while (c.moveToNext()) put(c.getString(0), c.getString(1)) } }
    fun setFolderIcon(name: String, icon: String?) =
        if (icon == null) writableDatabase.execSQL("DELETE FROM folders WHERE name = ?", arrayOf<Any>(name))
        else writableDatabase.execSQL("INSERT OR REPLACE INTO folders(name, icon) VALUES(?, ?)", arrayOf<Any>(name, icon))

    fun editFeed(id: Long, title: String, folder: String, notify: Boolean, mode: OpenMode) =
        writableDatabase.execSQL("UPDATE feeds SET title = ?, folder = ?, notify = ?, mode = ? WHERE id = ?", arrayOf<Any>(title, folder.trim(), if (notify) 1 else 0, mode.ordinal, id))

    // ---------- Regole ----------

    fun rules(): List<Rule> = readableDatabase.rawQuery("SELECT id, words, in_text, feed_id, folder, action FROM rules ORDER BY id DESC", null).use { c ->
        buildList {
            while (c.moveToNext()) add(Rule(c.getLong(0), c.getString(1), c.getInt(2) == 1, if (c.isNull(3)) null else c.getLong(3), c.str(4),
                RuleAction.entries.getOrElse(c.getInt(5)) { RuleAction.HIDE }))
        }
    }

    fun saveRule(r: Rule) {
        val v = ContentValues().apply {
            put("words", r.words); put("in_text", if (r.inText) 1 else 0); put("feed_id", r.feedId); put("folder", r.folder); put("action", r.action.ordinal)
        }
        if (r.id == 0L) writableDatabase.insert("rules", null, v) else writableDatabase.update("rules", v, "id = ?", arrayOf("${r.id}"))
    }
    fun deleteRule(id: Long) = writableDatabase.execSQL("DELETE FROM rules WHERE id = ?", arrayOf<Any>(id))

    /** (nascosti dai filtri, doppioni). */
    fun hiddenCounts(): Pair<Int, Int> =
        readableDatabase.rawQuery("SELECT COALESCE(SUM(hidden = 1), 0), COALESCE(SUM(hidden = 2), 0) FROM items", null).use { c -> c.moveToFirst(); c.getInt(0) to c.getInt(1) }

    private class Row(val id: Long, val feedId: Long, val title: String, val summary: String, val link: String, val published: Long,
        val feedTitle: String, val folder: String, val feedNotify: Boolean, val fresh: Boolean, val aggregator: Boolean)

    /**
     * Applica regole e controllo dei doppioni agli articoli nuovi; con [again] ricalcola
     * anche quelli già presenti (solo cosa nascondere). Restituisce gli avvisi da mostrare.
     */
    @Synchronized fun organize(hideDuplicates: Boolean, again: Boolean): List<Alert> {
        val db = writableDatabase
        val now = System.currentTimeMillis()
        val rules = rules()
        val alerts = mutableListOf<Alert>()
        db.beginTransaction()
        try {
            if (again) db.execSQL("UPDATE items SET hidden = 0")
            val rows = db.rawQuery(
                """SELECT i.id, i.feed_id, i.title, i.summary, i.link, i.published, f.title, f.folder, f.notify, i.checked = 0, f.url LIKE 'https://news.google.com/%'
                   FROM items i JOIN feeds f ON f.id = i.feed_id WHERE f.url <> '$SAVED_FEED' AND i.hidden = 0 AND (i.checked = 0 OR i.published > ? OR ?) ORDER BY i.id""",
                arrayOf("${now - 3 * 86_400_000L}", if (again) "1" else "0")
            ).use { c ->
                buildList {
                    while (c.moveToNext()) add(Row(c.getLong(0), c.getLong(1), c.getString(2), c.getString(3), c.getString(4), c.getLong(5),
                        c.getString(6), c.getString(7), c.getInt(8) == 1, c.getInt(9) == 1, c.getInt(10) == 1))
                }
            }
            fun hide(id: Long, why: Int) = db.execSQL("UPDATE items SET hidden = ? WHERE id = ?", arrayOf<Any>(why, id))
            val seen = HashMap<String, MutableList<Pair<Row, Set<String>>>>()
            for (r in rows) {
                val process = r.fresh || again
                var notify = r.feedNotify
                if (process) {
                    val here = rules.filter { u -> if (u.feedId != null) u.feedId == r.feedId else u.folder == null || u.folder == r.folder }
                    val hits = here.filter { u -> matchesWords(u.words, if (u.inText) r.title + " . " + r.summary else r.title) }
                    // "Tieni solo": se per questa fonte ce n'è almeno una, deve corrisponderne almeno una.
                    val dropped = here.any { it.action == RuleAction.KEEP } && hits.none { it.action == RuleAction.KEEP }
                    if (dropped || hits.any { it.action == RuleAction.HIDE }) { hide(r.id, 1); continue }
                    if (r.fresh && hits.any { it.action == RuleAction.STAR }) setStarred(r.id, true)
                    if (hits.any { it.action == RuleAction.NOTIFY }) notify = true
                }
                if (hideDuplicates && r.published > now - 3 * 86_400_000L) {
                    val key = titleKey(r.title)
                    val twin = key.asSequence().flatMap { seen[it].orEmpty().asSequence() }.any { (o, k) ->
                        // Una parola seguita raccoglie molte testate: lì i doppioni sono anche interni.
                        (o.feedId != r.feedId || r.aggregator) && (sameStory(k, key) || (o.link.isNotEmpty() && o.link.substringBefore('?') == r.link.substringBefore('?') && '?' !in o.link))
                    }
                    if (twin && process) { hide(r.id, 2); continue }
                    for (w in key) seen.getOrPut(w) { mutableListOf() }.add(r to key)
                }
                if (r.fresh && notify && r.published > now - 86_400_000L) alerts += Alert(r.id, r.title, r.feedTitle)
            }
            db.execSQL("UPDATE items SET checked = 1 WHERE checked = 0")
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
        return alerts
    }

    // ---------- Evidenziazioni e note ----------

    fun notes(itemId: Long? = null): List<Note> = readableDatabase.rawQuery(
        """SELECT n.id, n.item_id, n.quote, n.note, i.title, f.title, i.link, n.place FROM notes n JOIN items i ON i.id = n.item_id JOIN feeds f ON f.id = i.feed_id
           ${if (itemId != null) "WHERE n.item_id = $itemId" else ""} ORDER BY ${if (itemId != null) "n.id" else "(SELECT MAX(id) FROM notes m WHERE m.item_id = n.item_id) DESC, n.id"}""", null
    ).use { c -> buildList { while (c.moveToNext()) add(Note(c.getLong(0), c.getLong(1), c.getString(2), c.getString(3), c.getString(4), c.getString(5), c.getString(6), c.getString(7))) } }

    fun addNote(itemId: Long, quote: String, note: String, place: String = "") {
        writableDatabase.insert("notes", null, ContentValues().apply { put("item_id", itemId); put("quote", quote); put("note", note); put("place", place); put("created", System.currentTimeMillis()) })
    }
    fun setNote(id: Long, note: String) = writableDatabase.execSQL("UPDATE notes SET note = ? WHERE id = ?", arrayOf<Any>(note, id))
    fun deleteNote(id: Long) = writableDatabase.execSQL("DELETE FROM notes WHERE id = ?", arrayOf<Any>(id))

    // ---------- Podcast ----------

    fun position(id: Long): Int = readableDatabase.rawQuery("SELECT position FROM items WHERE id = ?", arrayOf("$id")).use { if (it.moveToFirst()) it.getInt(0) else 0 }
    fun setPosition(id: Long, ms: Int) = writableDatabase.execSQL("UPDATE items SET position = ? WHERE id = ?", arrayOf<Any>(ms, id))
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
                    put("image", i.image?.let { if ("ichef.bbci" in it) sharper(it) ?: it else it }); put("author", i.author); put("seen", now)
                    put("audio", i.audio); put("duration", i.duration)
                }
                // Il link di passaggio di Google non deve sostituire quello vero già trovato.
                if (isGoogleNews(i.link)) v.remove("link")
                db.execSQL("UPDATE items SET body = NULL WHERE feed_id = ? AND guid = ? AND full IS NULL AND html <> ?", arrayOf<Any>(feedId, i.guid, html))
                val changed = db.update("items", v, "feed_id = ? AND guid = ?", arrayOf("$feedId", i.guid))
                if (changed == 0) {
                    v.put("feed_id", feedId); v.put("guid", i.guid); v.put("link", i.link)
                    v.put("published", minOf(i.published ?: (now - n), now))
                    db.insertWithOnConflict("items", null, v, SQLiteDatabase.CONFLICT_IGNORE)
                }
            }
            // Si eliminano solo articoli letti, senza stella e spariti dal feed da un mese.
            db.execSQL("DELETE FROM items WHERE feed_id = ? AND read = 1 AND starred = 0 AND seen < ? AND id NOT IN (SELECT item_id FROM notes)", arrayOf<Any>(feedId, now - 30L * 86_400_000))
            // I non letti scadono dopo i giorni scelti nelle impostazioni (0 = mai).
            val days = ctx.getSharedPreferences("settings", 0).getInt("keepUnread", 30)
            if (days > 0) db.execSQL("DELETE FROM items WHERE feed_id = ? AND read = 0 AND starred = 0 AND file IS NULL AND seen < ? AND id NOT IN (SELECT item_id FROM notes)", arrayOf<Any>(feedId, now - days * 86_400_000L))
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
    const val UA = "AlbyRSS/0.1 (Android; +https://github.com/albyalex96/AlbyRSS)"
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

/** Il sito vuole un consenso o costruisce la pagina da solo: serve il browser interno. */
class NeedsBrowser(val url: String) : IOException()

object Sync {
    private val gate = Semaphore(6)

    fun organize(store: Store, again: Boolean = false): List<Alert> =
        store.organize(store.ctx.getSharedPreferences("settings", 0).getBoolean("hideDuplicates", true), again)

    suspend fun refresh(store: Store, feeds: List<Feed>) = coroutineScope {
        feeds.filter { !it.isReddit }.map { f -> async(Dispatchers.IO) { gate.withPermit { one(store, f) } } }.awaitAll()
        withContext(Dispatchers.IO) { store.index() }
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
        val url = youtubeFeed(input.trim()) ?: socialFeed(input) ?: input.trim().let { if (it.contains("://")) it else "https://$it" }
        val (r, feed) = try { find(url) } catch (e: Exception) { if (isYouTube(url)) null else throw e }
            ?: throw if (isYouTube(url)) NeedsBrowser(url) else AppError(R.string.err_none_found)
        val id = store.addFeed(r.url, feed.title, feed.site, folder, false) ?: throw AppError(R.string.err_already)
        store.saveItems(id, feed, r.etag, r.modified)
        organize(store)   // senza avvisi: sono articoli già usciti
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

    /** Google News offre questi feed per l'uso personale in un lettore. */
    suspend fun follow(store: Store, words: String, folder: String): String = withContext(Dispatchers.IO) {
        val l = java.util.Locale.getDefault()
        val lang = l.language
        val country = if (lang == "it") "IT" else l.country.takeIf { it.length == 2 } ?: "US"
        val url = "https://news.google.com/rss/search?q=" + java.net.URLEncoder.encode(words.trim(), "UTF-8") +
            "&hl=${if (lang == "en") "en-$country" else lang}&gl=$country&ceid=$country:$lang"
        val r = Http.get(url)
        val feed = parseFeed(r.text, r.url) ?: throw AppError(R.string.err_not_feed)
        val id = store.addFeed(url, words.trim(), null, folder, false) ?: throw AppError(R.string.err_already)
        store.saveItems(id, feed, r.etag, r.modified)
        organize(store)
        words.trim()
    }

    class Podcast(val title: String, val author: String, val image: String, val url: String)

    /** Catalogo pubblico dei podcast di Apple. */
    suspend fun searchPodcasts(q: String): List<Podcast> = withContext(Dispatchers.IO) {
        val country = java.util.Locale.getDefault().country.ifEmpty { "US" }
        val r = Http.get("https://itunes.apple.com/search?media=podcast&limit=25&country=$country&term=" + java.net.URLEncoder.encode(q.trim(), "UTF-8"))
        val a = org.json.JSONObject(r.text).getJSONArray("results")
        (0 until a.length()).map { a.getJSONObject(it) }.filter { it.optString("feedUrl").startsWith("http") }
            .map { Podcast(it.optString("collectionName"), it.optString("artistName"), it.optString("artworkUrl100"), it.getString("feedUrl")) }
    }

    fun schedule(ctx: Context, minutes: Int) {
        val wm = WorkManager.getInstance(ctx)
        if (minutes <= 0) { wm.cancelUniqueWork("sync"); return }
        val req = PeriodicWorkRequest.Builder(SyncWorker::class.java, minutes.toLong(), TimeUnit.MINUTES)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build()
        wm.enqueueUniquePeriodicWork("sync", ExistingPeriodicWorkPolicy.UPDATE, req)
    }
}

class SyncWorker(ctx: Context, params: WorkerParameters) : Worker(ctx, params) {
    override fun doWork(): Result {
        val store = Store.get(applicationContext)
        runBlocking {
            Sync.refresh(store, store.feeds())
            Notifier.alert(applicationContext, Sync.organize(store))
            Widget.refresh(applicationContext)
            Updater.background(applicationContext)
            // Android concede 10 minuti in tutto.
            if (Prefetch.allowed(applicationContext)) withContext(Dispatchers.Main) { Prefetch.batch(applicationContext, 6 * 60_000L) }
        }
        return Result.success()
    }
}
