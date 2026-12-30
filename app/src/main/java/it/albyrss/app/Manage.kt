@file:OptIn(ExperimentalMaterial3Api::class)

package it.albyrss.app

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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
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
        TopAppBar(
            title = { Text(stringResource(title), fontWeight = FontWeight.SemiBold) },
            navigationIcon = { IconButton(onClick = { m.back() }) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.back)) } },
        )
    },
    content = body,
)

@Composable
internal fun Section(t: Int) = Text(
    stringResource(t), Modifier.padding(start = 16.dp, end = 16.dp, top = 24.dp, bottom = 8.dp),
    style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary,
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

@Composable
fun AddScreen(m: AppModel, initial: String) = Page(m, R.string.add_feed) { pad ->
    var tab by remember { mutableIntStateOf(0) }
    var text by remember { mutableStateOf(initial) }
    var folder by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<Pair<String, String>?>(null) }
    var podcasts by remember { mutableStateOf<List<Sync.Podcast>?>(null) }
    val scope = rememberCoroutineScope()
    val finish = { key: String, e: String? -> busy = null; error = e?.let { key to it } }
    fun add(url: String) { busy = url; error = null; m.add(url, folder) { finish(url, it); if (it == null && url == text) text = "" } }
    fun main() {
        val t = text
        when (tab) {
            0 -> add(t)
            1 -> { busy = t; error = null; m.followWords(t, folder) { finish(t, it); if (it == null) text = "" } }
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
            if (image != null) AsyncImage(image, null, Modifier.size(48.dp)) else FeedBadge(name, 32)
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
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(R.string.tab_sites, R.string.tab_words, R.string.tab_podcasts).forEachIndexed { i, label ->
                        FilterChip(tab == i, { tab = i; error = null }, { Text(stringResource(label)) })
                    }
                }
                OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth(), singleLine = true,
                    label = { Text(stringResource(listOf(R.string.add_hint, R.string.words_hint, R.string.podcast_hint)[tab])) })
                OutlinedTextField(folder, { folder = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.folder_hint)) }, singleLine = true)
                Button(onClick = { main() }, Modifier.fillMaxWidth(), enabled = text.isNotBlank() && busy == null) {
                    if (busy != null && busy == text) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    else Text(stringResource(if (tab == 2) R.string.search else R.string.follow))
                }
                error?.takeIf { it.first == text }?.let { Text(it.second, color = MaterialTheme.colorScheme.error) }
                val note = when (tab) { 0 -> R.string.reddit_note; 1 -> R.string.words_note; else -> null }
                note?.let { Text(stringResource(it), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                if (tab == 2 && podcasts?.isEmpty() == true) Text(stringResource(R.string.podcast_none))
            }
            if (tab == 0) Section(R.string.suggested)
        }
        if (tab == 0) items(NEWSPAPERS) { s -> Row1(s.name, "", null, s.url) }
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
        val head = String(out.inputStream().use { i -> ByteArray(4).also { i.read(it) } }, Charsets.ISO_8859_1)
        if (head == "Cr24") throw AppError(R.string.err_chrome)
        val valid = try { ZipFile(out).use { it.getEntry("manifest.json") != null } } catch (_: IOException) { false }
        if (!valid) throw AppError(R.string.err_ext_file)
        return out
    } catch (e: Exception) { out.delete(); throw if (e is AppError) e else AppError(R.string.err_ext_file) }
}

/** Dal link incollato all'indirizzo del file da installare. */
private fun addonFile(input: String): String = when (val l = addonLink(input)) {
    is AddonLink.File -> l.url
    is AddonLink.Page -> JSONObject(Http.get("https://addons.mozilla.org/api/v5/addons/addon/${l.slug}/").text)
        .getJSONObject("current_version").getJSONObject("file").getString("url")
    AddonLink.Chrome -> throw AppError(R.string.err_chrome)
    null -> throw AppError(R.string.err_ext_link)
}

@Composable
fun ExtensionsScreen(m: AppModel, initial: String) = Page(m, R.string.extensions) { pad ->
    val ctx = LocalContext.current
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<Addon>?>(null) }
    var failed by remember { mutableStateOf(false) }
    var retry by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf<String?>(null) }
    var link by remember { mutableStateOf(initial) }
    val scope = rememberCoroutineScope()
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
                    Text(e.metaData.name ?: e.id, Modifier.weight(1f), fontWeight = FontWeight.Medium)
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
        item {
            Section(R.string.from_link)
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                OutlinedTextField(link, { link = it }, Modifier.weight(1f), label = { Text(stringResource(R.string.from_link_hint)) }, singleLine = true)
                Button(enabled = link.isNotBlank() && busy == null, onClick = {
                    busy = "link"
                    scope.launch {
                        try {
                            val file = withContext(Dispatchers.IO) { addonFile(link) }
                            Gecko.install(ctx, file) { err -> busy = null; if (err == null) link = ""; m.message = err ?: m.str(R.string.ext_added) }
                        } catch (e: CancellationException) { throw e }
                        catch (e: Exception) { busy = null; m.message = e.text(ctx) }
                    }
                }) { Text(stringResource(if (busy == "link") R.string.installing else R.string.install)) }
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

// ---------- Impostazioni ----------

@Composable
private fun <T> Choices(title: Int, options: List<Pair<T, Int>>, value: T, set: (T) -> Unit) {
    Section(title)
    for ((v, label) in options) Row(
        Modifier.fillMaxWidth().clickable { set(v) }.heightIn(min = 48.dp).padding(horizontal = 16.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
    ) { RadioButton(v == value, null); Text(stringResource(label)) }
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

@Composable
private fun Action(title: Int, body: Int?, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 12.dp)) {
        Text(stringResource(title))
        body?.let { Text(stringResource(it), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

@Composable
fun SettingsScreen(m: AppModel) = Page(m, R.string.settings) { pad ->
    val import = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(m::importOpml) }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/xml")) { it?.let(m::exportOpml) }
    Column(Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 32.dp)) {
        Toggle(R.string.use_ext, R.string.use_ext_body, m.useExtensions, m::changeUseExtensions)
        Toggle(R.string.serif, null, m.serif, m::changeSerif)
        Row(Modifier.padding(horizontal = 16.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
            Text(stringResource(R.string.text_size))
            Slider(m.textSize.toFloat(), { m.changeTextSize(Math.round(it)) }, Modifier.weight(1f), valueRange = 14f..26f, steps = 11)
            Text("${m.textSize}")
        }
        Toggle(R.string.duplicates, R.string.duplicates_body, m.hideDuplicates, m::changeHideDuplicates)
        HorizontalDivider(Modifier.padding(top = 8.dp))
        Action(R.string.opml_import, R.string.opml_import_body) { import.launch(arrayOf("*/*")) }
        Action(R.string.opml_export, null) { export.launch("albyrss.opml") }
        HorizontalDivider()
        Choices(R.string.prefetch, listOf(PrefetchMode.OFF to R.string.prefetch_off, PrefetchMode.WIFI to R.string.prefetch_wifi, PrefetchMode.ALWAYS to R.string.prefetch_always), m.prefetch, m::changePrefetch)
        Text(stringResource(R.string.prefetch_body), Modifier.padding(horizontal = 16.dp, vertical = 4.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (m.prefetch != PrefetchMode.OFF) {
            Section(R.string.prefetch_count)
            for (n in listOf(10, 20, 50, 100)) Row(
                Modifier.fillMaxWidth().clickable { m.changePrefetchCount(n) }.heightIn(min = 48.dp).padding(horizontal = 16.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
            ) { RadioButton(n == m.prefetchCount, null); Text(stringResource(R.string.n_articles, n)) }
        }
        HorizontalDivider(Modifier.padding(top = 8.dp))
        Choices(R.string.sync_every, listOf(0 to R.string.sync_never, 15 to R.string.sync_15, 60 to R.string.sync_1, 180 to R.string.sync_3, 720 to R.string.sync_12), m.syncMinutes, m::changeSync)
        Choices(R.string.theme, listOf(0 to R.string.theme_system, 1 to R.string.theme_light, 2 to R.string.theme_dark), m.theme, m::changeTheme)
    }
}
