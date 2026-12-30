@file:OptIn(ExperimentalMaterial3Api::class)

package it.albyrss.app

import android.content.Context
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import kotlinx.coroutines.launch
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.material3.Surface
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.AlertDialog
import androidx.compose.material.icons.outlined.Headphones
import androidx.compose.material.icons.outlined.BorderColor
import androidx.compose.material.icons.outlined.Add
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.fromHtml
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import coil.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoView

@Composable
fun GeckoPane(session: GeckoSession, modifier: Modifier = Modifier) {
    key(session) {
        AndroidView(
            factory = { GeckoView(it).apply { setSession(session) } },
            modifier = modifier,
            onRelease = { it.releaseSession() },
        )
    }
}

fun share(ctx: Context, title: String, url: String) {
    val i = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_SUBJECT, title).putExtra(Intent.EXTRA_TEXT, url)
    ctx.startActivity(Intent.createChooser(i, null))
}

private class Content(val blocks: List<Block>, val byline: String, val fallback: Boolean)

@Composable
fun ReaderScreen(m: AppModel, start: Int) {
    var index by remember { mutableIntStateOf(start) }
    val a = m.articles.getOrNull(index)
    if (a == null) { LaunchedEffect(Unit) { m.back() }; return }
    DisposableEffect(index) { m.readingIndex = index; onDispose { m.readingIndex = null } }
    key(a.id) { ReaderPage(m, a, { m.listen(index) }, if (index < m.articles.lastIndex) ({ index++ }) else null) }
}

@Composable
private fun ReaderPage(m: AppModel, a: Article, listen: () -> Unit, next: (() -> Unit)?) {
    val ctx = LocalContext.current
    var content by remember { mutableStateOf<Content?>(null) }
    var tab by remember { mutableStateOf<Tab?>(null) }
    var arrived by remember { mutableStateOf<Result<Extracted?>?>(null) }
    val video = isYouTube(a.link)
    var web by remember { mutableStateOf(video) }
    var marker by remember { mutableStateOf(false) }
    var marks by remember { mutableStateOf<List<Note>>(emptyList()) }
    var editing by remember { mutableStateOf<Note?>(null) }
    val scope = rememberCoroutineScope()
    fun store(change: Store.() -> Unit) { scope.launch { marks = withContext(Dispatchers.IO) { m.store.change(); m.store.notes(a.id) } } }
    var attempt by remember { mutableIntStateOf(0) }
    var menu by remember { mutableStateOf(false) }
    val hasLink = a.link.startsWith("http")

    fun newTab(): Tab {
        tab?.close()
        return Tab(ctx) { arrived = Result.success(it) }.also { tab = it; it.load(a.link) }
    }

    DisposableEffect(Unit) { onDispose { tab?.close() } }
    LaunchedEffect(Unit) { if (!a.read) m.setRead(a.id, true); if (video) newTab(); store {} }

    // 1. testo già elaborato → subito; 2. pagina in sottofondo con le estensioni; 3. testo del feed.
    LaunchedEffect(attempt) {
        // Se è già in preparazione, si aspetta quella invece di ricominciare.
        while (attempt == 0 && a.id in Prefetch.active) delay(100)
        val (feedHtml, saved) = withContext(Dispatchers.IO) { m.store.bodies(a.id) }
        if (saved != null && attempt == 0) {
            content = withContext(Dispatchers.Default) { Content(htmlToBlocks(saved, a.link), "", false) }
            return@LaunchedEffect
        }
        if (hasLink && !video && a.audio == null && (m.useExtensions || attempt > 0)) {
            arrived = null
            newTab()
            var waited = 0
            while (arrived == null && waited < 30_000 && tab?.crashed != true) {
                delay(150)
                if (tab?.consent == true) { if (!web) { web = true; m.message = m.str(R.string.consent_tip) } } else waited += 150
            }
            if (arrived != null && web && isGoogleNews(a.link)) web = false
            val got = arrived?.getOrNull()
            if (got != null) {
                val blocks = withContext(Dispatchers.Default) { htmlToBlocks(got.html, a.link) }
                if (goodEnough(blocks, feedHtml)) {
                    content = Content(blocks, got.byline, false)
                    withContext(Dispatchers.IO) {
                        m.store.saveFull(a.id, got.html)
                        if (isGoogleNews(a.link) && got.url.startsWith("http")) m.store.setLink(a.id, got.url)
                    }
                    m.markReady(a.id)
                    return@LaunchedEffect
                }
            }
        }
        content = withContext(Dispatchers.Default) { Content(htmlToBlocks(feedHtml, a.link), "", hasLink && !video && a.audio == null && m.useExtensions) }
    }

    val showWeb = { if (tab == null) newTab(); web = true }
    BackHandler(enabled = web) { if (tab?.canGoBack == true || tab?.fullscreen == true) tab?.back() else if (video) m.back() else web = false }

    editing?.let { n ->
        NoteDialog(n, { t -> store { if (n.id == 0L) addNote(a.id, n.quote, t) else setNote(n.id, t) } }, if (n.id == 0L) null else ({ store { deleteNote(n.id) } })) { editing = null }
    }

    Scaffold(
        topBar = {
            if (!(web && tab?.fullscreen == true)) TopAppBar(
                navigationIcon = { IconButton(onClick = { m.back() }) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.back)) } },
                title = {},
                actions = {
                    if (hasLink) TextButton(onClick = { if (web) web = false else showWeb() }) { Text(stringResource(if (web) R.string.view_text else R.string.view_page)) }
                    if (web) ExtensionMenu()
                    Box {
                        IconButton(onClick = { menu = true }) { Icon(Icons.Outlined.MoreVert, stringResource(R.string.more)) }
                        DropdownMenu(menu, { menu = false }) {
                            if (hasLink) {
                                DropdownMenuItem({ Text(stringResource(R.string.reread)) }, { menu = false; web = false; content = null; attempt++ })
                                DropdownMenuItem({ Text(stringResource(R.string.share)) }, { menu = false; share(ctx, a.title, a.link) })
                            }
                            DropdownMenuItem({ Text(stringResource(R.string.article_note)) }, { menu = false; editing = marks.find { it.quote.isEmpty() } ?: Note(0, a.id, "", "", a.title, a.feedTitle, a.link) })
                            DropdownMenuItem({ Text(stringResource(R.string.mark_unread)) }, { menu = false; m.setRead(a.id, false); m.back() })
                        }
                    }
                },
            )
        },
        bottomBar = {
            if (!(web && tab?.fullscreen == true)) Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
                Row(Modifier.fillMaxWidth().navigationBarsPadding().height(56.dp), Arrangement.SpaceEvenly, Alignment.CenterVertically) {
                    Tool(if (a.starred) Icons.Outlined.Star else Icons.Outlined.StarBorder, if (a.starred) R.string.unstar else R.string.star, a.starred) { m.setStarred(a.id, !a.starred) }
                    if (!web) Tool(Icons.Outlined.BorderColor, R.string.highlight, marker) { marker = !marker; if (marker) m.message = m.str(R.string.highlight_tip) }
                    if (!video) Tool(Icons.Outlined.Headphones, R.string.listen, Audio.track?.id == a.id) { if (Audio.track?.id == a.id) Audio.send(ctx, AudioService.TOGGLE) else listen() }
                    Tool(Icons.AutoMirrored.Outlined.ArrowForward, R.string.next, false, next != null) { next?.invoke() }
                }
            }
        },
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            // La pagina resta montata (coperta) mentre le estensioni lavorano: così ha dimensioni reali.
            val t = tab
            if (t != null && (web || content == null)) GeckoPane(t.session, Modifier.fillMaxSize().imePadding())
            if (web) t?.let { PageProgress(it) }
            else Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                val c = content
                if (c == null) Preparing(m, a) else ArticleText(m, a, c, marks, marker, { quote ->
                    val old = marks.find { it.quote == quote }
                    if (old != null) editing = old else store { addNote(a.id, quote, "") }
                }, { editing = it }) { showWeb() }
            }
        }
    }
}

@Composable
private fun Tool(icon: ImageVector, label: Int, on: Boolean, enabled: Boolean = true, onClick: () -> Unit) {
    IconButton(onClick, enabled = enabled) {
        Icon(icon, stringResource(label), tint = if (on) MaterialTheme.colorScheme.primary else if (enabled) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.outlineVariant)
    }
}

/** Testo con le frasi evidenziate; con l'evidenziatore attivo ogni tocco sceglie una frase. */
@Composable
private fun RichText(html: String, marks: List<Note>, marker: Boolean, style: TextStyle, modifier: Modifier, link: TextLinkStyles, open: (String) -> Unit, pick: (String) -> Unit) {
    val ink = MaterialTheme.colorScheme.tertiaryContainer
    val s = remember(html, marks, marker, link, ink) {
        val base = AnnotatedString.fromHtml(html, link) { l -> (l as? LinkAnnotation.Url)?.let { open(it.url) } }
        buildAnnotatedString {
            if (marker) { append(base.text); base.spanStyles.forEach { addStyle(it.item, it.start, it.end) } } else append(base)
            for (n in marks) if (n.quote.isNotEmpty()) {
                val at = base.text.indexOf(n.quote)
                if (at >= 0) addStyle(SpanStyle(background = ink, textDecoration = if (n.note.isNotEmpty()) TextDecoration.Underline else null), at, at + n.quote.length)
            }
        }
    }
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    Text(
        s, if (!marker) modifier else modifier.pointerInput(s) {
            detectTapGestures { p -> layout?.let { l -> sentenceAt(s.text, l.getOffsetForPosition(p)).takeIf { it.isNotEmpty() }?.let(pick) } }
        }, style = style, onTextLayout = { layout = it },
    )
}

@Composable
private fun PageProgress(t: Tab) {
    if (t.crashed) Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background), Arrangement.Center, Alignment.CenterHorizontally) {
        Text(stringResource(R.string.crashed))
        Button(onClick = { t.reload() }, Modifier.padding(top = 12.dp)) { Text(stringResource(R.string.retry)) }
    } else if (t.progress in 1..99) LinearProgressIndicator({ t.progress / 100f }, Modifier.fillMaxWidth())
}

@Composable
private fun Header(m: AppModel, a: Article, byline: String) {
    Text(a.title, style = TextStyle(fontSize = (m.textSize + 9).sp, lineHeight = (m.textSize + 16).sp, fontWeight = FontWeight.Bold, fontFamily = font(m)), color = MaterialTheme.colorScheme.onSurface)
    val who = byline.ifBlank { a.author.orEmpty() }
    Text(
        listOf(a.feedTitle, who, ago(a.published)).filter { it.isNotBlank() }.joinToString(" · "),
        Modifier.padding(top = 10.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

private fun font(m: AppModel) = if (m.serif) FontFamily.Serif else FontFamily.SansSerif

@Composable
private fun Preparing(m: AppModel, a: Article) {
    Column(Modifier.padding(20.dp)) {
        Header(m, a, "")
        Row(Modifier.padding(top = 36.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
            CircularProgressIndicator(Modifier.width(22.dp).height(22.dp), strokeWidth = 2.dp)
            Text(stringResource(if (Gecko.extensions.any { it.metaData.enabled }) R.string.preparing else R.string.preparing_none), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
fun NoteDialog(n: Note, save: (String) -> Unit, delete: (() -> Unit)?, done: () -> Unit) {
    var text by remember { mutableStateOf(n.note) }
    AlertDialog(
        onDismissRequest = done,
        title = { Text(stringResource(R.string.note)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (n.quote.isNotEmpty()) Text(n.quote, maxLines = 6, overflow = TextOverflow.Ellipsis, fontStyle = FontStyle.Italic)
                OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.note)) }, minLines = 2)
            }
        },
        confirmButton = { TextButton(enabled = n.quote.isNotEmpty() || text.isNotBlank(), onClick = { save(text.trim()); done() }) { Text(stringResource(R.string.save)) } },
        dismissButton = { if (delete != null) TextButton(onClick = { delete(); done() }) { Text(stringResource(R.string.delete), color = MaterialTheme.colorScheme.error) } else TextButton(onClick = done) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun ArticleText(m: AppModel, a: Article, c: Content, marks: List<Note>, marker: Boolean, pick: (String) -> Unit, edit: (Note) -> Unit, openPage: () -> Unit) {
    val link = TextLinkStyles(SpanStyle(color = MaterialTheme.colorScheme.primary, textDecoration = TextDecoration.Underline))
    val base = TextStyle(fontSize = m.textSize.sp, lineHeight = (m.textSize * 1.6f).sp, fontFamily = font(m), color = MaterialTheme.colorScheme.onSurface)
    val go = { url: String -> m.open(Screen.Browser(url)) }
    val body = @Composable {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 48.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            item {
                Column(Modifier.widthIn(max = 680.dp).fillMaxWidth().padding(bottom = 16.dp)) {
                    Header(m, a, c.byline)
                    if (c.fallback) Text(
                        stringResource(R.string.fallback),
                        Modifier.padding(top = 16.dp).fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.secondaryContainer).padding(12.dp),
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                }
            }
            marks.find { it.quote.isEmpty() }?.let { n ->
                item {
                    Column(Modifier.widthIn(max = 680.dp).fillMaxWidth().padding(bottom = 12.dp).clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.tertiaryContainer).clickable { edit(n) }.padding(12.dp)) {
                        Text(stringResource(R.string.note), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onTertiaryContainer)
                        Text(n.note, color = MaterialTheme.colorScheme.onTertiaryContainer)
                    }
                }
            }
            if (a.image != null && c.blocks.none { it is Block.Image }) item { Picture(a.image) }
            if (c.blocks.isEmpty()) item { Text(stringResource(R.string.no_text), color = MaterialTheme.colorScheme.onSurfaceVariant) }
            items(c.blocks) { b ->
                when (b) {
                    is Block.Image -> Picture(b.url)
                    is Block.Text -> {
                        val mod = Modifier.widthIn(max = 680.dp).fillMaxWidth()
                        when (b.kind) {
                            TextKind.H -> RichText(b.html, marks, marker, base.copy(fontSize = (m.textSize + 3).sp, fontWeight = FontWeight.Bold), mod.padding(top = 18.dp, bottom = 8.dp), link, go, pick)
                            TextKind.LI -> Row(mod.padding(vertical = 4.dp)) { Text("•", Modifier.width(20.dp), style = base); RichText(b.html, marks, marker, base, Modifier, link, go, pick) }
                            TextKind.QUOTE -> Row(mod.height(IntrinsicSize.Min).padding(vertical = 8.dp)) {
                                Box(Modifier.width(3.dp).fillMaxHeight().background(MaterialTheme.colorScheme.outlineVariant))
                                RichText(b.html, marks, marker, base.copy(fontStyle = FontStyle.Italic), Modifier.padding(start = 14.dp), link, go, pick)
                            }
                            TextKind.PRE -> RichText(b.html, marks, marker, base.copy(fontFamily = FontFamily.Monospace, fontSize = (m.textSize - 3).sp), mod.padding(vertical = 8.dp).clip(RoundedCornerShape(6.dp)).background(MaterialTheme.colorScheme.surfaceVariant).padding(12.dp), link, go, pick)
                            TextKind.P -> RichText(b.html, marks, marker, base, mod.padding(vertical = 8.dp), link, go, pick)
                        }
                    }
                }
            }
            if (a.link.startsWith("http")) item { OutlinedButton(onClick = openPage, Modifier.padding(top = 24.dp)) { Text(stringResource(R.string.open_page)) } }
        }
    }
    // La selezione normale ruberebbe i tocchi all'evidenziatore.
    if (marker) body() else SelectionContainer { body() }
}

@Composable
private fun Picture(url: String) {
    AsyncImage(url, null, Modifier.widthIn(max = 680.dp).fillMaxWidth().padding(vertical = 12.dp).clip(RoundedCornerShape(8.dp)), contentScale = ContentScale.FillWidth)
}

/** Pulsante delle estensioni: apre il pannello di ognuna, come in Firefox. */
@Composable
fun ExtensionMenu() {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) { Icon(Icons.Outlined.Extension, stringResource(R.string.extensions)) }
        DropdownMenu(open, { open = false }) {
            val list = Gecko.extensions.filter { it.metaData.enabled && it.id in Gecko.actions }
            if (list.isEmpty()) DropdownMenuItem({ Text(stringResource(R.string.no_popup)) }, { open = false }, enabled = false)
            for (e in list) DropdownMenuItem({ Text(e.metaData.name ?: e.id) }, { open = false; Gecko.actions[e.id]?.click() })
        }
    }
}

@Composable
fun BrowserScreen(m: AppModel, start: String) {
    val ctx = LocalContext.current
    val tab = remember { Tab(ctx).also { it.load(start) } }
    DisposableEffect(tab) { onDispose { tab.close() } }
    BackHandler { if (tab.canGoBack || tab.fullscreen) tab.back() else m.back() }
    Scaffold(topBar = {
        if (!tab.fullscreen) TopAppBar(
            navigationIcon = { IconButton(onClick = { m.back() }) { Icon(Icons.Outlined.Close, stringResource(R.string.close)) } },
            title = {
                Column(Modifier.clickable(enabled = tab.url.startsWith("http")) { share(ctx, tab.title, tab.url) }) {
                    Text(tab.title.ifEmpty { tab.url }, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
                    Text(tab.url.substringAfter("://").substringBefore('/'), maxLines = 1, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            },
            actions = {
                tab.feeds.firstOrNull()?.takeIf { f -> m.feeds.none { it.url == f } }?.let { f ->
                    IconButton(onClick = { m.add(f, "") { e -> if (e != null) m.message = e } }) { Icon(Icons.Outlined.Add, stringResource(R.string.follow_page), tint = MaterialTheme.colorScheme.primary) }
                }
                ExtensionMenu()
                IconButton(onClick = { tab.reload() }) { Icon(Icons.Outlined.Refresh, stringResource(R.string.refresh)) }
            },
        )
    }) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            GeckoPane(tab.session, Modifier.fillMaxSize().imePadding())
            PageProgress(tab)
        }
    }
}
