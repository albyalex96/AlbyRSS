package it.albyrss.app

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import org.json.JSONArray
import org.json.JSONObject

/** Copia completa: impostazioni, fonti, regole, articoli salvati e note. Un unico file JSON. */
object Backup {
    private const val KIND = "albyrss-backup"
    // Impostazioni ammesse, con il tipo atteso: un file altrui non può scrivere altro.
    private val BOOLS = listOf("unreadOnly", "useExtensions", "serif", "hideDuplicates", "briefing", "markWord", "autoUpdate", "autoExtensions")
    private val INTS = listOf("style", "theme", "textSize", "syncMinutes", "prefetch", "prefetchCount", "accent", "briefingAt", "keepUnread")
    private val ITEM = listOf("guid", "title", "link", "summary", "html", "full", "image", "author", "published", "read", "starred", "audio", "duration", "position")

    private fun Cursor.json(): JSONObject = JSONObject().also { o ->
        for (i in 0 until columnCount) when (getType(i)) {
            Cursor.FIELD_TYPE_INTEGER -> o.put(getColumnName(i), getLong(i))
            Cursor.FIELD_TYPE_STRING -> o.put(getColumnName(i), getString(i))
        }
    }

    private fun SQLiteDatabase.list(sql: String): JSONArray = rawQuery(sql, null).use { c -> JSONArray().also { while (c.moveToNext()) it.put(c.json()) } }

    fun write(ctx: Context): String {
        val db = Store.get(ctx).readableDatabase
        val p = ctx.getSharedPreferences("settings", 0)
        val settings = JSONObject()
        for (k in BOOLS) if (p.contains(k)) settings.put(k, p.getBoolean(k, false))
        for (k in INTS) if (p.contains(k)) settings.put(k, p.getInt(k, 0))
        if (p.contains("speed")) settings.put("speed", p.getFloat("speed", 1f).toDouble())
        val kept = "i.starred = 1 OR i.id IN (SELECT item_id FROM notes)"
        return JSONObject().put("kind", KIND).put("version", 1).put("settings", settings)
            .put("feeds", db.list("SELECT url, title, site, folder, reddit, notify, mode FROM feeds"))
            .put("folders", db.list("SELECT name, icon FROM folders"))
            .put("rules", db.list("SELECT r.words, r.in_text, r.folder, r.action, f.url AS feed FROM rules r LEFT JOIN feeds f ON f.id = r.feed_id"))
            .put("items", db.list("SELECT f.url AS feed, ${ITEM.joinToString { "i.$it AS $it" }} FROM items i JOIN feeds f ON f.id = i.feed_id WHERE $kept"))
            .put("notes", db.list("SELECT f.url AS feed, i.guid, n.quote, n.note, n.place, n.created FROM notes n JOIN items i ON i.id = n.item_id JOIN feeds f ON f.id = i.feed_id"))
            .put("extensions", JSONArray(Gecko.extensions.map { it.metaData.name ?: it.id })).toString()
    }

    /** Aggiunge il contenuto a quello presente, senza cancellare nulla. Restituisce le estensioni da reinstallare. */
    fun read(ctx: Context, text: String): List<String> {
        val o = JSONObject(text)
        require(o.optString("kind") == KIND)
        val db = Store.get(ctx).writableDatabase
        fun rows(name: String) = o.optJSONArray(name).let { a -> (0 until (a?.length() ?: 0)).map { a!!.getJSONObject(it) } }
        fun JSONObject.text(k: String): String? = if (isNull(k)) null else optString(k)
        fun feed(url: String): Long? = db.rawQuery("SELECT id FROM feeds WHERE url = ?", arrayOf(url)).use { if (it.moveToFirst()) it.getLong(0) else null }
        fun item(feed: Long, guid: String): Long? = db.rawQuery("SELECT id FROM items WHERE feed_id = ? AND guid = ?", arrayOf("$feed", guid)).use { if (it.moveToFirst()) it.getLong(0) else null }
        db.beginTransaction()
        try {
            for (f in rows("feeds")) {
                val url = f.getString("url")
                if (!url.startsWith("http") && url != SAVED_FEED) continue
                val v = ContentValues().apply { put("title", f.getString("title")); put("folder", f.text("folder").orEmpty()); put("notify", f.optInt("notify")); put("mode", f.optInt("mode")) }
                val id = feed(url)
                if (id != null) db.update("feeds", v, "id = ?", arrayOf("$id"))
                else db.insert("feeds", null, v.apply { put("url", url); put("site", f.text("site")); put("reddit", f.optInt("reddit")) })
            }
            for (f in rows("folders")) db.insertWithOnConflict("folders", null, ContentValues().apply { put("name", f.getString("name")); put("icon", f.getString("icon")) }, SQLiteDatabase.CONFLICT_REPLACE)
            for (i in rows("items")) {
                val f = feed(i.getString("feed")) ?: continue
                val v = ContentValues()
                for (k in ITEM) if (!i.isNull(k)) when (val x = i.get(k)) { is Number -> v.put(k, x.toLong()); is String -> v.put(k, x) }
                val old = item(f, i.getString("guid"))
                if (old != null) db.update("items", ContentValues().apply { put("starred", i.optInt("starred")) }, "id = ?", arrayOf("$old"))
                else db.insert("items", null, v.apply { put("feed_id", f); put("seen", System.currentTimeMillis()); put("checked", 1) })
            }
            for (n in rows("notes")) {
                val id = item(feed(n.getString("feed")) ?: continue, n.getString("guid")) ?: continue
                val quote = n.optString("quote"); val note = n.optString("note"); val place = n.optString("place")
                val there = db.rawQuery("SELECT 1 FROM notes WHERE item_id = ? AND quote = ? AND note = ? AND place = ?", arrayOf("$id", quote, note, place)).use { it.moveToFirst() }
                if (!there) db.insert("notes", null, ContentValues().apply { put("item_id", id); put("quote", quote); put("note", note); put("place", place); put("created", n.optLong("created")) })
            }
            val known = Store.get(ctx).rules().map { listOf(it.words, it.folder, it.feedId, it.action.ordinal) }.toSet()
            for (r in rows("rules")) {
                val url = r.text("feed"); val f = url?.let(::feed)
                if (url != null && f == null || listOf(r.getString("words"), r.text("folder"), f, r.optInt("action")) in known) continue
                db.insert("rules", null, ContentValues().apply { put("words", r.getString("words")); put("in_text", r.optInt("in_text")); put("folder", r.text("folder")); put("feed_id", f); put("action", r.optInt("action")) })
            }
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
        val s = o.optJSONObject("settings") ?: JSONObject()
        val e = ctx.getSharedPreferences("settings", 0).edit()
        for (k in BOOLS) if (s.has(k)) e.putBoolean(k, s.optBoolean(k))
        for (k in INTS) if (s.has(k)) e.putInt(k, s.optInt(k))
        if (s.has("speed")) e.putFloat("speed", s.optDouble("speed", 1.0).toFloat().coerceIn(0.5f, 3f))
        e.commit()
        val x = o.optJSONArray("extensions") ?: return emptyList()
        return (0 until x.length()).map { x.getString(it) }.filter { n -> Gecko.extensions.none { it.metaData.name == n } }
    }
}
