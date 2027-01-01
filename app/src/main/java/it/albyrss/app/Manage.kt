@file:OptIn(ExperimentalMaterial3Api::class)

package it.albyrss.app

import androidx.compose.runtime.saveable.rememberSaveable
import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Tag
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.mozilla.geckoview.WebExtension
import org.mozilla.geckoview.WebExtensionController
import java.io.File
import java.io.IOException
import java.net.URLEncoder
import java.util.Locale
import java.util.zip.ZipFile

@Composable
internal fun Page(m: AppModel, title: Int, body: @Composable (PaddingValues) -> Unit) = Scaffold(
    topBar = {
        Row(Modifier.fillMaxWidth().statusBarsPadding().padding(start = 14.dp, end = 20.dp, top = 12.dp, bottom = 8.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
            SquareButton(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.back)) { m.back() }
            Text(stringResource(title), style = MaterialTheme.typography.headlineMedium)
        }
    },
    content = body,
)

@Composable
internal fun Section(t: Int) = Text(
    stringResource(t), Modifier.padding(start = 16.dp, end = 16.dp, top = 24.dp, bottom = 8.dp),
    style = MaterialTheme.typography.titleLarge,
)

// ---------- Aggiungi ----------

private class Suggestion(val name: String, val url: String)
private val NEWSPAPERS = listOf(
    Suggestion("ANSA", "https://www.ansa.it/sito/ansait_rss.xml"),
    Suggestion("Il Post", "https://www.ilpost.it/feed/"),
    Suggestion("Corriere della Sera", "https://xml2.corriereobjects.it/feed-hp/homepage-restyle-2025.xml"),
    Suggestion("la Repubblica", "https://www.repubblica.it/rss/homepage/rss2.0.xml"),
    Suggestion("La Stampa", "https://www.lastampa.it/rss/copertina.xml"),
    Suggestion("Il Sole 24 Ore", "https://www.ilsole24ore.com/rss/italia.xml"),
    Suggestion("BBC News", "https://feeds.bbci.co.uk/news/world/rss.xml"),
    Suggestion("The Guardian", "https://www.theguardian.com/international/rss"),
)

private val COMMUNITIES = listOf(
    Suggestion("Caffè Italia · Feddit", "https://feddit.it/feeds/c/caffeitalia.xml?sort=Active"),
    Suggestion("Le Alternative · Feddit", "https://feddit.it/feeds/c/lealternative.xml?sort=Active"),
    Suggestion("Technology · Lemmy", "https://lemmy.world/feeds/c/technology.xml?sort=Active"),
)

@Composable
fun AddScreen(m: AppModel, initial: String, podcastTab: Boolean = false) = Page(m, R.string.add_feed) { pad ->
    var tab by remember { mutableIntStateOf(if (podcastTab) 2 else 0) }
    var text by remember { mutableStateOf(initial) }
    val folder = remember { FolderChoice("") }
    var busy by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<Pair<String, String>?>(null) }
    var podcasts by remember { mutableStateOf<List<Sync.Podcast>?>(null) }
    val scope = rememberCoroutineScope()
    val finish = { key: String, e: String? -> busy = null; error = e?.let { key to it } }
    fun add(url: String) { busy = url; error = null; m.add(url, folder.commit(m)) { finish(url, it); if (it == null && url == text) text = "" } }
    fun main() {
        val t = text
        when (tab) {
            0, 3 -> add(t)
            1 -> { busy = t; error = null; m.followWords(t, folder.commit(m)) { finish(t, it); if (it == null) text = "" } }
            else -> {
                busy = t; error = null
                scope.launch {
                    val e = try { podcasts = Sync.searchPodcasts(t); null } catch (e: CancellationException) { throw e } catch (_: Exception) { m.str(R.string.load_error) }
                    finish(t, e)
                }
            }
        }
    }

    @Composable fun Row1(name: String, detail: String, image: String?, url: String) {
        val has = m.feeds.any { it.url == url }
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
            if (image != null) AsyncImage(image, null, Modifier.size(48.dp).clip(RoundedCornerShape(14.dp))) else FeedBadge(name, 40, if (url.startsWith("http")) url else null)
            Column(Modifier.weight(1f)) {
                Text(name, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (detail.isNotEmpty()) Text(detail, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                error?.takeIf { it.first == url }?.let { Text(it.second, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
            }
            OutlinedButton(onClick = { add(url) }, enabled = !has && busy == null) {
                if (busy == url) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                else Text(stringResource(if (has) R.string.following else R.string.follow))
            }
        }
    }

    LazyColumn(Modifier.padding(pad).fillMaxSize().imePadding()) {
        item {
            Column(Modifier.padding(16.dp), Arrangement.spacedBy(10.dp)) {
                Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
                    listOf(R.string.tab_sites to Icons.Outlined.Public, R.string.tab_words to Icons.Outlined.Tag, R.string.tab_podcasts to Icons.Outlined.Mic, R.string.tab_social to Icons.Outlined.Forum).forEachIndexed { i, (label, icon) ->
                        FilterChip(tab == i, { tab = i; error = null }, { Text(stringResource(label)) }, leadingIcon = { Icon(icon, null, Modifier.size(18.dp)) })
                    }
                }
                OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth(), singleLine = true,
                    label = { Text(stringResource(listOf(R.string.add_hint, R.string.words_hint, R.string.podcast_hint, R.string.social_hint)[tab])) })
                FolderPicker(m, folder)
                Button(onClick = { main() }, Modifier.fillMaxWidth(), colors = brand(), enabled = text.isNotBlank() && busy == null) {
                    if (busy != null && busy == text) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    else Text(stringResource(if (tab == 2) R.string.search else R.string.follow))
                }
                error?.takeIf { it.first == text }?.let { Text(it.second, color = MaterialTheme.colorScheme.error) }
                val note = when (tab) { 0 -> R.string.reddit_note; 1 -> R.string.words_note; 3 -> R.string.social_note; else -> null }
                note?.let { Text(stringResource(it), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                if (tab == 2 && podcasts?.isEmpty() == true) Text(stringResource(R.string.podcast_none))
            }
            if (tab == 0) Section(R.string.suggested)
            if (tab == 3) Section(R.string.communities)
        }
        if (tab == 0) items(NEWSPAPERS) { s -> Row1(s.name, "", null, s.url) }
        if (tab == 3) items(COMMUNITIES) { s -> Row1(s.name, "", null, s.url) }
        if (tab == 2) items(podcasts.orEmpty()) { p -> Row1(p.title, p.author, p.image, p.url) }
    }
}

// ---------- Estensioni ----------

private class Addon(val id: String, val name: String, val summary: String, val icon: String, val file: String)

private fun JSONObject.localized(key: String): String {
    val o = optJSONObject(key) ?: return if (isNull(key)) "" else optString(key)
    for (l in listOf(Locale.getDefault().language, "en-US")) if (o.has(l) && !o.isNull(l)) return o.optString(l)
    return o.keys().asSequence().filter { it != "_default" && !o.isNull(it) }.firstOrNull()?.let { o.optString(it) }.orEmpty()
}

private fun searchAddons(q: String): List<Addon> {
    val lang = if (Locale.getDefault().language == "it") "it" else "en-US"
    val by = if (q.isBlank()) "&sort=users" else "&q=" + URLEncoder.encode(q.trim(), "UTF-8")
    val r = Http.get("https://addons.mozilla.org/api/v5/addons/search/?app=android&type=extension&page_size=25&lang=$lang$by")
    val a = JSONObject(r.text).getJSONArray("results")
    return (0 until a.length()).mapNotNull { i ->
        val o = a.getJSONObject(i)
        val file = o.optJSONObject("current_version")?.optJSONObject("file")?.optString("url").orEmpty()
        if (file.startsWith("https://addons.mozilla.org/")) Addon(o.getString("guid"), o.localized("name"), plainText(o.localized("summary")), o.optString("icon_url"), file) else null
    }
}

/** Copia il file scelto dove il motore può leggerlo, dopo aver controllato che sia un'estensione. */
private fun copyAddon(ctx: Context, uri: Uri): File {
    val out = File(ctx.cacheDir, "extension-${System.nanoTime()}.xpi")
    try {
        (ctx.contentResolver.openInputStream(uri) ?: throw AppError(R.string.err_ext_file)).use { i -> out.outputStream().use { i.copyTo(it) } }
        Addons.check(out)
        return out
    } catch (e: Exception) { out.delete(); throw if (e is AppError) e else AppError(R.string.err_ext_file) }
}

@Composable
fun ExtensionsScreen(m: AppModel, start: Screen.Extensions) = Page(m, R.string.extensions) { pad ->
    val ctx = LocalContext.current
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<Addon>?>(null) }
    var failed by remember { mutableStateOf(false) }
    var retry by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf<String?>(null) }
    var link by rememberSaveable { mutableStateOf(start.link) }
    var origin by remember { mutableStateOf(start.link) }
    var fromLinkAgain by remember { mutableStateOf<String?>(null) }
    var choices by remember { mutableStateOf<List<String>?>(null) }
    val scope = rememberCoroutineScope()
    /** [from]: il link da cui si è partiti, utile per cercare gli aggiornamenti. */
    fun fromLink(url: String, from: String = url) {
        if (busy != null) return
        busy = "link"; choices = null
        val done = { err: String? -> busy = null; if (err == null) link = ""; m.message = err ?: m.str(R.string.ext_added) }
        scope.launch {
            try {
                when (val r = withContext(Dispatchers.IO) { Addons.find(ctx, url) }) {
                    is Addons.Result.Direct -> Gecko.install(ctx, r.url, done = done)
                    is Addons.Result.Ready -> Gecko.install(ctx, Uri.fromFile(r.file).toString(), WebExtensionController.INSTALLATION_METHOD_FROM_FILE, { e -> Addons.remember(ctx, e.id, from, r.url) }) { err -> r.file.delete(); done(err) }
                    is Addons.Result.Choose -> { busy = null; origin = from; choices = r.urls }
                    is Addons.Result.Scan -> {
                        // La pagina carica i file da sola: la si apre di nascosto e si guarda che cosa offre.
                        val found = Addons.scan(ctx, r.url)
                        busy = null; origin = from
                        if (found.size == 1) fromLinkAgain = found[0] else if (found.isNotEmpty()) choices = found
                        else { m.message = m.str(R.string.ext_open_page); m.open(Screen.Browser(r.url)) }
                    }
                }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { busy = null; m.message = e.text(ctx) }
        }
    }
    LaunchedEffect(fromLinkAgain) { fromLinkAgain?.let { fromLinkAgain = null; fromLink(it, origin) } }
    var started by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) { if (start.auto && !started) { started = true; if (start.found.size > 1) choices = start.found else fromLink(start.found.firstOrNull() ?: start.link) } }
    choices?.let { list ->
        AlertDialog(
            onDismissRequest = { choices = null },
            title = { Text(stringResource(R.string.ext_choose)) },
            text = {
                LazyColumn(Modifier.heightIn(max = 420.dp)) {
                    items(list) { u -> Text(xpiName(u) ?: u, Modifier.fillMaxWidth().clickable { fromLink(u, origin) }.padding(vertical = 14.dp)) }
                }
            },
            confirmButton = { TextButton(onClick = { choices = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            busy = "file"
            scope.launch {
                try {
                    val file = withContext(Dispatchers.IO) { copyAddon(ctx, uri) }
                    Gecko.install(ctx, Uri.fromFile(file).toString(), WebExtensionController.INSTALLATION_METHOD_FROM_FILE) { err ->
                        file.delete(); busy = null; m.message = err ?: m.str(R.string.ext_added)
                    }
                } catch (e: CancellationException) { throw e }
                catch (e: Exception) { busy = null; m.message = e.text(ctx) }
            }
        }
    }
    var removing by remember { mutableStateOf<WebExtension?>(null) }

    LaunchedEffect(Unit) { Gecko.runtime(ctx); Gecko.reload() }
    LaunchedEffect(query, retry) {
        failed = false
        if (query.isNotEmpty()) delay(400)
        try { results = withContext(Dispatchers.IO) { searchAddons(query) } }
        catch (e: CancellationException) { throw e }
        catch (_: Exception) { results = null; failed = true }
    }

    LazyColumn(Modifier.padding(pad).fillMaxSize().imePadding()) {
        item { Section(R.string.installed) }
        if (Gecko.extensions.isEmpty()) item {
            Text(stringResource(R.string.none_installed), Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        items(Gecko.extensions, key = { "in/" + it.id }) { e ->
            Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(e.metaData.name ?: e.id, fontWeight = FontWeight.Medium)
                        Text(stringResource(R.string.version_n, e.metaData.version), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(e.metaData.enabled, { Gecko.setEnabled(ctx, e, it) })
                }
                Row {
                    val options = e.metaData.optionsPageUrl
                    if (options != null && e.metaData.enabled) TextButton(onClick = { m.open(Screen.Browser(options)) }) { Text(stringResource(R.string.ext_options)) }
                    TextButton(onClick = { removing = e }) { Text(stringResource(R.string.remove), color = MaterialTheme.colorScheme.error) }
                }
                HorizontalDivider()
            }
        }
        if (Gecko.extensions.isNotEmpty()) item {
            var auto by remember { mutableStateOf(Addons.auto(ctx)) }
            var waiting by remember { mutableStateOf<String?>(null) }
            waiting?.let { names ->
                AlertDialog(onDismissRequest = { waiting = null }, title = { Text(stringResource(R.string.ext_ready)) }, text = { Text(stringResource(R.string.ext_ready_body, names)) },
                    confirmButton = { TextButton({ Addons.restart(ctx) }) { Text(stringResource(R.string.ext_restart)) } },
                    dismissButton = { TextButton({ waiting = null }) { Text(stringResource(R.string.ext_later)) } })
            }
            Row(Modifier.fillMaxWidth().clickable { auto = !auto; Addons.setAuto(ctx, auto) }.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.ext_auto))
                    Text(stringResource(R.string.ext_auto_body), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(auto, { auto = it; Addons.setAuto(ctx, it) })
            }
            Button({
                scope.launch {
                    val r = try { Addons.update(ctx) } catch (e: CancellationException) { throw e } catch (_: Exception) { m.message = m.str(R.string.load_error); null } ?: return@launch
                    m.message = listOfNotNull(
                        if (r.updated.isNotEmpty()) m.str(R.string.ext_updated, r.updated.joinToString()) else if (r.failed.isEmpty() && r.waiting.isEmpty()) m.str(R.string.ext_uptodate) else null,
                        if (r.failed.isNotEmpty()) m.str(R.string.ext_update_failed, r.failed.joinToString()) else null).joinToString(". ").ifEmpty { null }
                    if (r.waiting.isNotEmpty()) waiting = r.waiting.joinToString()
                }
            }, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), enabled = !Addons.updating && busy == null, colors = brand()) {
                if (Addons.updating) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp) else Icon(Icons.Outlined.Refresh, null, Modifier.size(20.dp))
                Text(stringResource(if (Addons.updating) R.string.ext_updating else R.string.ext_update), Modifier.padding(start = 10.dp))
            }
        }
        item {
            Section(R.string.from_link)
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                OutlinedTextField(link, { link = it }, Modifier.weight(1f), label = { Text(stringResource(R.string.from_link_hint)) }, singleLine = true)
                Button(enabled = link.isNotBlank() && busy == null, onClick = { fromLink(link) }) { Text(stringResource(if (busy == "link") R.string.installing else R.string.install)) }
            }
            OutlinedButton(onClick = { pick.launch(arrayOf("*/*")) }, Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp), enabled = busy == null) {
                Text(stringResource(if (busy == "file") R.string.installing else R.string.from_file))
            }
        }
        item {
            Section(R.string.catalogue)
            OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), label = { Text(stringResource(R.string.ext_search)) }, singleLine = true)
        }
        if (failed) item {
            Column(Modifier.padding(16.dp)) {
                Text(stringResource(R.string.load_error))
                TextButton(onClick = { retry++ }) { Text(stringResource(R.string.retry)) }
            }
        } else if (results == null) item { CircularProgressIndicator(Modifier.padding(24.dp).size(24.dp), strokeWidth = 2.dp) }
        items(results.orEmpty().filter { a -> Gecko.extensions.none { it.id == a.id } }, key = { it.id }) { a ->
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
                AsyncImage(a.icon, null, Modifier.size(32.dp))
                Column(Modifier.weight(1f)) {
                    Text(a.name, fontWeight = FontWeight.Medium)
                    Text(a.summary, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                OutlinedButton(enabled = busy == null, onClick = {
                    busy = a.id
                    Gecko.install(ctx, a.file) { err -> busy = null; m.message = err ?: m.str(R.string.installed_ok, a.name) }
                }) { Text(stringResource(if (busy == a.id) R.string.installing else R.string.install)) }
            }
        }
    }
    removing?.let { e ->
        AlertDialog(
            onDismissRequest = { removing = null },
            title = { Text(stringResource(R.string.remove_q, e.metaData.name ?: e.id)) },
            confirmButton = { TextButton(onClick = { Gecko.uninstall(ctx, e); removing = null }) { Text(stringResource(R.string.remove)) } },
            dismissButton = { TextButton(onClick = { removing = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

@Composable
fun PermissionDialog() {
    val ask = Gecko.ask ?: return
    AlertDialog(
        onDismissRequest = { ask.answer(false) },
        title = { Text(stringResource(R.string.perm_title, ask.name)) },
        text = {
            Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()), Arrangement.spacedBy(10.dp)) {
                val every = ask.sites.any { it == "<all_urls>" || it.startsWith("*://*/") || it.startsWith("http://*/") || it.startsWith("https://*/") }
                if (every) Text(stringResource(R.string.perm_all_sites))
                else if (ask.sites.isNotEmpty()) Text(stringResource(R.string.perm_sites, ask.sites.joinToString(", ")))
                if (ask.permissions.isNotEmpty()) Text(stringResource(R.string.perm_other, ask.permissions.joinToString(", ")))
                if (ask.data.isNotEmpty()) Text(stringResource(R.string.perm_data, ask.data.joinToString(", ")))
            }
        },
        confirmButton = { TextButton(onClick = { ask.answer(true) }) { Text(stringResource(R.string.allow)) } },
        dismissButton = { TextButton(onClick = { ask.answer(false) }) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
fun PopupSheet() {
    val s = Gecko.popup ?: return
    ModalBottomSheet(onDismissRequest = { Gecko.closePopup() }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        GeckoPane(s, Modifier.fillMaxWidth().fillMaxHeight(0.7f))
    }
}

@Composable
internal fun Toggle(title: Int, body: Int?, value: Boolean, set: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().clickable { set(!value) }.padding(horizontal = 16.dp, vertical = 10.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(stringResource(title))
            body?.let { Text(stringResource(it), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        Switch(value, set)
    }
}
