package it.albyrss.app

import androidx.compose.runtime.mutableStateMapOf
import android.app.Application
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface Screen {
    data object Home : Screen
    data class Add(val text: String = "", val podcasts: Boolean = false) : Screen
    data class Reddit(val url: String) : Screen
    /** [found]: file tra cui scegliere, trovati in una pagina; [auto]: parte subito, perché il file è stato toccato. */
    data class Extensions(val link: String = "", val auto: Boolean = false, val found: List<String> = emptyList()) : Screen
    data object Settings : Screen
    data object Rules : Screen
    data object Highlights : Screen
    data class Reader(val index: Int) : Screen
    data class Browser(val url: String) : Screen
    /** Pagina aperta da un link dentro un articolo, letta come testo. */
    data class Link(val id: Long) : Screen
}

enum class ListStyle { MAGAZINE, CARDS, COMPACT }

class AppModel(app: Application) : AndroidViewModel(app) {
    private val prefs = app.getSharedPreferences("settings", 0)
    val store = Store.get(app)
    /** Prima apertura in assoluto: niente "novità" a chi non ha mai visto l'app. */
    val firstRun = prefs.all.isEmpty()

    val stack = mutableStateListOf<Screen>(Screen.Home)
    var feeds by mutableStateOf<List<Feed>>(emptyList()); private set
    val articles = mutableStateListOf<Article>()
    var loaded by mutableStateOf(false); private set
    var filter by mutableStateOf<Filter>(Filter.All); private set
    var query by mutableStateOf(""); private set
    var refreshing by mutableStateOf(false); private set
    var message by mutableStateOf<String?>(null)

    var unreadOnly by mutableStateOf(prefs.getBoolean("unreadOnly", true)); private set
    var style by mutableStateOf(ListStyle.entries.getOrElse(prefs.getInt("style", 0)) { ListStyle.MAGAZINE }); private set
    var theme by mutableIntStateOf(prefs.getInt("theme", 0)); private set
    var accent by mutableIntStateOf(prefs.getInt("accent", DEFAULT_ACCENT)); private set
    var tab by mutableIntStateOf(Tabs.TODAY); private set
    var useExtensions by mutableStateOf(prefs.getBoolean("useExtensions", true)); private set
    var serif by mutableStateOf(prefs.getBoolean("serif", false)); private set
    var textSize by mutableIntStateOf(prefs.getInt("textSize", 18)); private set
    var syncMinutes by mutableIntStateOf(prefs.getInt("syncMinutes", prefs.getInt("syncHours", 3) * 60)); private set

    var prefetch by mutableStateOf(PrefetchMode.entries.getOrElse(prefs.getInt("prefetch", 1)) { PrefetchMode.WIFI }); private set
    var prefetchCount by mutableIntStateOf(prefs.getInt("prefetchCount", 20)); private set
    /** Giorni dopo i quali i non letti si cancellano; 0 = mai. */
    var keepUnread by mutableIntStateOf(prefs.getInt("keepUnread", 30)); private set
    /** L'evidenziatore prende una parola; altrimenti la frase intera. */
    var markWord by mutableStateOf(prefs.getBoolean("markWord", true)); private set
    fun changeKeepUnread(v: Int) { keepUnread = v; prefs.edit().putInt("keepUnread", v).apply() }
    fun changeMarkWord(v: Boolean) { markWord = v; prefs.edit().putBoolean("markWord", v).apply() }
    val folders: List<String> get() = feeds.map { it.folder }.filter { it.isNotEmpty() }.distinct().sortedBy { it.lowercase() }
    var folderIcons by mutableStateOf<Map<String, String>>(emptyMap()); private set
    private var iconJob: Job? = null
    fun setFolderIcon(name: String, icon: String?) {
        folderIcons = if (icon == null) folderIcons - name else folderIcons + (name to icon)
        val before = iconJob
        iconJob = viewModelScope.launch(Dispatchers.IO) { before?.join(); store.setFolderIcon(name, icon) }
    }

    /** Articolo aperto nella schermata di lettura. */
    var readingIndex: Int? = null
    var visible = false
        set(v) { field = v; if (v) prepare() else { away = true; preparing?.cancel() } }

    private var away = false
    /** Al rientro nell'app possono esserci link salvati o articoli arrivati nel frattempo. */
    fun returned() { if (away && stack.none { it is Screen.Reader }) load(); away = false }

    private var loading: Job? = null
    private var preparing: Job? = null

    init {
        viewModelScope.launch(Dispatchers.IO) { store.index() }
        load()
        refresh()
        Sync.schedule(app, syncMinutes)
        Briefing.schedule(app)
        viewModelScope.launch(Dispatchers.IO) { store.tidy(); Downloads.tidy(app) }
    }

    var briefing by mutableStateOf(Briefing.enabled(app)); private set
    var briefingAt by mutableIntStateOf(Briefing.at(app)); private set
    fun changeBriefing(on: Boolean, at: Int = briefingAt) {
        briefing = on; briefingAt = at
        prefs.edit().putBoolean("briefing", on).putInt("briefingAt", at).apply()
        Briefing.schedule(getApplication())
    }

    fun tryBriefing() {
        androidx.work.WorkManager.getInstance(getApplication()).enqueueUniqueWork("briefing", androidx.work.ExistingWorkPolicy.REPLACE, androidx.work.OneTimeWorkRequest.Builder(BriefingWorker::class.java).build())
        message = str(R.string.briefing_soon)
    }

    /** Aggiorna quali puntate sono sul telefono, senza ricaricare l'elenco. */
    fun refreshFiles() = viewModelScope.launch {
        val files = withContext(Dispatchers.IO) { store.fileMap() }
        for (i in articles.indices) if (articles[i].audio != null && articles[i].file != files[articles[i].id]) articles[i] = articles[i].copy(file = files[articles[i].id])
    }

    private fun applyPrefs() {
        unreadOnly = prefs.getBoolean("unreadOnly", true); style = ListStyle.entries.getOrElse(prefs.getInt("style", 0)) { ListStyle.MAGAZINE }
        theme = prefs.getInt("theme", 0); accent = prefs.getInt("accent", DEFAULT_ACCENT); useExtensions = prefs.getBoolean("useExtensions", true)
        serif = prefs.getBoolean("serif", false); textSize = prefs.getInt("textSize", 18).coerceIn(14, 26); hideDuplicates = prefs.getBoolean("hideDuplicates", true)
        prefetch = PrefetchMode.entries.getOrElse(prefs.getInt("prefetch", 1)) { PrefetchMode.WIFI }; prefetchCount = prefs.getInt("prefetchCount", 20)
        keepUnread = prefs.getInt("keepUnread", 30); markWord = prefs.getBoolean("markWord", true)
        changeSync(prefs.getInt("syncMinutes", 180)); changeBriefing(prefs.getBoolean("briefing", false), prefs.getInt("briefingAt", 450))
    }

    fun str(id: Int, vararg a: Any): String = getApplication<Application>().getString(id, *a)

    fun open(s: Screen) { stack.add(s) }
    fun back() { if (stack.size > 1) stack.removeAt(stack.lastIndex) }

    fun load() {
        loading?.cancel()
        val f = filter; val u = unreadOnly; val q = query
        loading = viewModelScope.launch {
            if (q.isNotEmpty()) kotlinx.coroutines.delay(200) // mentre si scrive
            iconJob?.join()
            val icons = withContext(Dispatchers.IO) { store.folderIcons() }
            val (fs, list) = withContext(Dispatchers.IO) { store.feeds() to store.articles(f, u, q) }
            folderIcons = icons
            feeds = fs
            articles.clear(); articles.addAll(list)
            loaded = true
            prepare()
        }
    }

    /** Prepara gli articoli dell'elenco aperto, poi quelli di tutti gli altri feed. */
    fun prepare() {
        preparing?.cancel()
        val app = getApplication<Application>()
        if (!visible || !Prefetch.allowed(app)) return
        val f = filter; val n = prefetchCount
        preparing = viewModelScope.launch {
            val seen = mutableSetOf<Long>()
            while (Prefetch.allowed(app)) {
                // L'articolo dopo quello aperto ha la precedenza.
                val next = readingIndex?.let { articles.getOrNull(it + 1) }?.takeIf { !it.ready && it.link.startsWith("http") && it.id !in seen }
                val a = if (next != null) Pending(next.id, next.link) else withContext(Dispatchers.IO) {
                    store.pending(f, n).firstOrNull { it.id !in seen }
                        ?: if (f == Filter.All) null else store.pending(Filter.All, n).firstOrNull { it.id !in seen }
                } ?: break
                seen += a.id
                if (Prefetch.one(app, a)) markReady(a.id)
            }
        }
    }

    fun markReady(id: Long) {
        viewModelScope.launch {
            val photo = withContext(Dispatchers.IO) { store.photo(id) }
            val i = articles.indexOfFirst { it.id == id }
            if (i >= 0) articles[i] = articles[i].copy(ready = true, image = photo)
            linked[id]?.let { old -> withContext(Dispatchers.IO) { store.article(id) }?.let { linked[id] = old.copy(title = it.title, image = photo, ready = true) } }
        }
    }
    fun changePrefetch(v: PrefetchMode) { prefetch = v; prefs.edit().putInt("prefetch", v.ordinal).apply(); prepare() }
    fun changePrefetchCount(v: Int) { prefetchCount = v; prefs.edit().putInt("prefetchCount", v).apply(); prepare() }

    private suspend fun reloadFeeds() { feeds = withContext(Dispatchers.IO) { store.feeds() } }

    fun changeAccent(v: Int) { accent = v; prefs.edit().putInt("accent", v).apply(); repaintWidget() }
    private var repaint: Job? = null
    private fun repaintWidget() { repaint?.cancel(); repaint = viewModelScope.launch { kotlinx.coroutines.delay(600); Widget.refresh(getApplication()) } }
    fun go(to: Int) {
        tab = to
        if (to != Tabs.SOURCES) select(when (to) { Tabs.LISTEN -> Filter.Audio; Tabs.SAVED -> Filter.Starred; else -> Filter.All })
    }
    /** Apre in "Oggi" una fonte o una cartella scelta in "Fonti". */
    fun pick(f: Filter) { tab = Tabs.TODAY; select(f) }
    val unreadToHear get() = feeds.filter { !it.isReddit }.sumOf { it.unread }
    /** Legge ad alta voce le notizie non lette, una dopo l'altra. */
    fun listenNews() {
        viewModelScope.launch {
            val list = withContext(Dispatchers.IO) { store.articles(Filter.All, true, "") }.filter { it.audio == null && !isYouTube(it.link) }.take(30)
            Audio.play(getApplication(), list.map(::track))
        }
    }
    fun select(f: Filter) { filter = f; query = ""; load() }
    fun search(q: String) { query = q; load() }
    fun toggleUnreadOnly() { unreadOnly = !unreadOnly; prefs.edit().putBoolean("unreadOnly", unreadOnly).apply(); load() }
    fun changeStyle(s: ListStyle) { style = s; prefs.edit().putInt("style", s.ordinal).apply() }
    fun changeTheme(v: Int) { theme = v; prefs.edit().putInt("theme", v).apply(); repaintWidget() }
    fun changeSerif(v: Boolean) { serif = v; prefs.edit().putBoolean("serif", v).apply() }
    fun changeTextSize(v: Int) { textSize = v; prefs.edit().putInt("textSize", v).apply() }
    fun changeUseExtensions(v: Boolean) { useExtensions = v; prefs.edit().putBoolean("useExtensions", v).apply(); prepare() }
    fun changeSync(v: Int) { syncMinutes = v; prefs.edit().putInt("syncMinutes", v).apply(); Sync.schedule(getApplication(), v) }

    var hideDuplicates by mutableStateOf(prefs.getBoolean("hideDuplicates", true)); private set
    fun changeHideDuplicates(v: Boolean) { hideDuplicates = v; prefs.edit().putBoolean("hideDuplicates", v).apply(); organizeAgain() }

    // ---------- Regole, note, ascolto ----------

    var rules by mutableStateOf<List<Rule>>(emptyList()); private set
    var hidden by mutableStateOf(0 to 0); private set
    var notes by mutableStateOf<List<Note>>(emptyList()); private set

    fun loadRules() = viewModelScope.launch {
        val (r, h) = withContext(Dispatchers.IO) { store.rules() to store.hiddenCounts() }
        rules = r; hidden = h
    }
    private fun organizeAgain() = viewModelScope.launch {
        withContext(Dispatchers.IO) { Sync.organize(store, again = true) }
        loadRules(); load()
    }
    fun saveRule(r: Rule) = viewModelScope.launch { withContext(Dispatchers.IO) { store.saveRule(r) }; organizeAgain() }
    fun deleteRule(id: Long) = viewModelScope.launch { withContext(Dispatchers.IO) { store.deleteRule(id) }; organizeAgain() }

    fun loadNotes() = viewModelScope.launch { notes = withContext(Dispatchers.IO) { store.notes() } }
    fun changeNote(id: Long, text: String) = viewModelScope.launch { withContext(Dispatchers.IO) { store.setNote(id, text) }; loadNotes() }
    fun deleteNote(id: Long) = viewModelScope.launch { withContext(Dispatchers.IO) { store.deleteNote(id) }; loadNotes() }

    /** Apre un articolo anche se non è nell'elenco attuale (da un avviso, una nota o l'ascolto). */
    fun openArticle(id: Long) {
        viewModelScope.launch {
            loading?.join()
            var i = articles.indexOfFirst { it.id == id }
            if (i < 0) {
                articles.add(0, withContext(Dispatchers.IO) { store.article(id) } ?: return@launch)
                i = 0
            }
            // Un solo articolo aperto per volta: gli indici degli altri potrebbero essere cambiati.
            stack.removeAll { it is Screen.Reader }
            open(Screen.Reader(i))
        }
    }

    /** Pagine aperte dai link, per id. */
    val linked = mutableStateMapOf<Long, Article>()

    private fun page(a: Article, temporary: Boolean, plain: Boolean) = a.copy(
        feedTitle = if (temporary) a.link.substringAfter("://").substringBefore('/').removePrefix("www.") else a.feedTitle,
        published = if (temporary) 0 else a.published, mode = if (plain) OpenMode.PLAIN else if (a.mode == OpenMode.WEB) a.mode else OpenMode.AUTO)

    /** Un link toccato nel testo si apre qui dentro come articolo; il resto nel browser interno. */
    fun openLink(url: String, from: Article) {
        if (addonLink(url) is AddonLink.File) { open(Screen.Extensions(url, auto = true)); return }
        if (!readable(url) || samePage(url, from.link)) { open(Screen.Browser(url)); return }
        viewModelScope.launch {
            val (a, temporary) = withContext(Dispatchers.IO) { store.linked(url).let { (id, t) -> store.article(id) to t } }
            if (a == null) { open(Screen.Browser(url)); return@launch }
            linked[a.id] = page(a, temporary, from.mode == OpenMode.PLAIN)
            open(Screen.Link(a.id))
        }
    }
    fun listenLink(id: Long) { linked[id]?.let { Audio.play(getApplication(), listOf(track(it))) } }

    private fun track(a: Article) = Track(a.id, a.title, a.feedTitle, a.audio, a.image)
    /** Ascolta l'articolo o la puntata, poi continua con i non letti dello stesso tipo. */
    fun listen(index: Int) {
        val first = articles.getOrNull(index) ?: return
        val rest = articles.drop(index + 1).filter { !it.read && (it.audio != null) == (first.audio != null) && !isYouTube(it.link) }.take(30)
        Audio.play(getApplication(), (listOf(first) + rest).map(::track))
    }
    fun changeSpeed() {
        val steps = listOf(0.8f, 1f, 1.25f, 1.5f, 2f)
        Audio.speed = steps.firstOrNull { it > Audio.speed + 0.01f } ?: steps.first()
        prefs.edit().putFloat("speed", Audio.speed).apply()
        Audio.send(getApplication(), AudioService.SPEED)
    }

    fun followWords(words: String, folder: String, done: (String?) -> Unit) = following(done) { Sync.follow(store, words, folder) }

    private fun following(done: (String?) -> Unit, block: suspend () -> String) {
        viewModelScope.launch {
            val error = try { message = str(R.string.added, block()); null }
            catch (e: NeedsBrowser) { message = str(R.string.youtube_open); open(Screen.Browser(e.url)); null }
            catch (e: Exception) { e.text(getApplication()) }
            load()
            done(error)
        }
    }

    fun refresh() {
        if (refreshing) return
        refreshing = true
        viewModelScope.launch {
            try {
                Sync.refresh(store, withContext(Dispatchers.IO) { store.feeds() })
                withContext(Dispatchers.IO) { Sync.organize(store) }
            } finally { refreshing = false }
            // Mentre si legge un articolo la lista non deve cambiare sotto.
            if (stack.none { it is Screen.Reader }) load() else reloadFeeds()
            Widget.refresh(getApplication())
        }
    }

    private fun change(id: Long, f: (Article) -> Article, save: () -> Unit) {
        val i = articles.indexOfFirst { it.id == id }
        if (i >= 0) articles[i] = f(articles[i])
        linked[id]?.let { linked[id] = f(it) }
        viewModelScope.launch { withContext(Dispatchers.IO) { save() }; reloadFeeds(); Widget.refresh(getApplication()) }
    }

    fun setRead(id: Long, v: Boolean) = change(id, { it.copy(read = v) }) { store.setRead(id, v) }
    fun setStarred(id: Long, v: Boolean) = change(id, { it.copy(starred = v) }) { store.setStarred(id, v) }

    fun markAllRead() {
        val f = filter
        viewModelScope.launch { withContext(Dispatchers.IO) { store.markAllRead(f) }; message = str(R.string.marked_all); load(); Widget.refresh(getApplication()) }
    }

    /** [done] riceve il testo dell'errore, oppure null se è andata bene. */
    fun add(input: String, folder: String, done: (String?) -> Unit) = following(done) { Sync.add(store, input, folder) }

    fun edit(id: Long, title: String, folder: String, notify: Boolean, mode: OpenMode) =
        viewModelScope.launch { withContext(Dispatchers.IO) { store.editFeed(id, title, folder, notify, mode) }; load() }

    fun unfollow(id: Long) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { store.deleteFeed(id) }
            select(Filter.All)
        }
    }

    fun exportBackup(uri: Uri) {
        viewModelScope.launch {
            message = try {
                withContext(Dispatchers.IO) {
                    val text = Backup.write(getApplication())
                    getApplication<Application>().contentResolver.openOutputStream(uri, "wt")!!.use { it.write(text.toByteArray()) }
                }
                str(R.string.backup_done)
            } catch (_: Exception) { str(R.string.export_failed) }
        }
    }

    /** Riconosce da sé una copia completa o una lista OPML. */
    fun restore(uri: Uri) {
        viewModelScope.launch {
            val text = try { withContext(Dispatchers.IO) { getApplication<Application>().contentResolver.openInputStream(uri)!!.use { decodeBody(it.readBytes(), null) } } } catch (_: Exception) { "" }
            if (!text.trimStart().startsWith("{")) { importOpml(uri); return@launch }
            try {
                val missing = withContext(Dispatchers.IO) { Backup.read(getApplication(), text) }
                applyPrefs(); loadRules()
                message = if (missing.isEmpty()) str(R.string.restore_done) else str(R.string.restore_extensions, missing.joinToString(", "))
                load(); refresh()
            } catch (_: Exception) { message = str(R.string.restore_failed) }
        }
    }

    fun importOpml(uri: Uri) {
        viewModelScope.launch {
            try {
                val n = withContext(Dispatchers.IO) {
                    val bytes = getApplication<Application>().contentResolver.openInputStream(uri)!!.use { it.readBytes() }
                    val list = parseOpml(decodeBody(bytes, null))
                    require(list.isNotEmpty())
                    list.count { f ->
                        val sub = subreddit(f.url)
                        if (sub != null) store.addFeed("https://www.reddit.com/r/$sub/", "r/$sub", null, f.folder, true) != null
                        else store.addFeed(f.url, f.title, null, f.folder, false) != null
                    }
                }
                message = str(R.string.imported, n)
                load(); refresh()
            } catch (_: Exception) { message = str(R.string.import_failed) }
        }
    }

    fun exportOpml(uri: Uri) {
        viewModelScope.launch {
            message = try {
                withContext(Dispatchers.IO) {
                    val text = writeOpml(store.feeds().map { OpmlFeed(it.title, it.url, it.folder) })
                    getApplication<Application>().contentResolver.openOutputStream(uri, "wt")!!.use { it.write(text.toByteArray()) }
                }
                str(R.string.exported)
            } catch (_: Exception) { str(R.string.export_failed) }
        }
    }
}
