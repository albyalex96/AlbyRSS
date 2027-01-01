@file:OptIn(ExperimentalMaterial3Api::class)

package it.albyrss.app

import androidx.compose.ui.res.pluralStringResource
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.lazy.rememberLazyListState
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.filterNotNull
import androidx.compose.runtime.snapshotFlow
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
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import kotlin.math.abs
import kotlin.math.roundToInt
import androidx.compose.material.icons.automirrored.outlined.StickyNote2
import androidx.compose.material.icons.outlined.Cookie
import androidx.compose.material.icons.outlined.FindInPage
import androidx.compose.material.icons.outlined.MarkEmailUnread
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.runtime.Composable
import androidx.core.view.WindowCompat
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import android.app.Activity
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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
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

/** [warning]: perché si vede il testo del feed e non quello della pagina. */
private class Content(val blocks: List<Block>, val byline: String, val warning: Int?, val translated: Translated? = null)

/** Un articolo alla volta; scorrendo di lato si passa al successivo o al precedente. */
@Composable
fun ReaderScreen(m: AppModel, start: Int) {
    var index by rememberSaveable { mutableIntStateOf(start) }
    var way by remember { mutableIntStateOf(1) }
    var web by remember { mutableStateOf(false) }
    if (m.articles.getOrNull(index) == null) { LaunchedEffect(Unit) { m.back() }; return }
    DisposableEffect(index) { m.readingIndex = index; onDispose { m.readingIndex = null } }
    val p = LocalPalette.current
    StatusIcons(p.ink)
    val drag = remember { Animatable(0f) }
    val scope = rememberCoroutineScope(); val haptic = LocalHapticFeedback.current
    val limit = with(LocalDensity.current) { 90.dp.toPx() }
    fun go(d: Int) { if (index + d in m.articles.indices) { way = d; index += d } }
    val state = rememberDraggableState { d ->
        val was = abs(drag.value) >= limit
        val next = drag.value + if (index + (if (drag.value + d < 0) 1 else -1) in m.articles.indices) d else d / 4   // oltre l'ultimo fa resistenza
        if (!was && abs(next) >= limit) haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        scope.launch { drag.snapTo(next) }
    }
    Box(Modifier.fillMaxSize().draggable(state, Orientation.Horizontal, enabled = !web, onDragStopped = {
        if (drag.value <= -limit) go(1) else if (drag.value >= limit) go(-1)
        scope.launch { drag.animateTo(0f, spring(stiffness = Spring.StiffnessMediumLow)) }
    }).offset { IntOffset((drag.value * 0.6f).roundToInt(), 0) }) {
        AnimatedContent(index, transitionSpec = {
            (slideInHorizontally(tween(280)) { it * way } + fadeIn(tween(200))) togetherWith (slideOutHorizontally(tween(280)) { -it / 2 * way } + fadeOut(tween(180)))
        }, label = "articolo") { i ->
            m.articles.getOrNull(i)?.let { a -> key(a.id) { ReaderPage(m, a, { if (i == index) web = it }, { m.listen(i) }, if (i < m.articles.lastIndex) ({ go(1) }) else null) } }
        }
    }
}

/** Pagina aperta da un link nel testo di un articolo. */
@Composable
fun LinkScreen(m: AppModel, id: Long) {
    val a = m.linked[id]
    if (a == null) { LaunchedEffect(Unit) { m.back() }; return }
    StatusIcons(LocalPalette.current.ink)
    ReaderPage(m, a, {}, { m.listenLink(id) }, null, linked = true)
}

@Composable
private fun ReaderPage(m: AppModel, a: Article, onWeb: (Boolean) -> Unit, listen: () -> Unit, next: (() -> Unit)?, linked: Boolean = false) {
    val ctx = LocalContext.current
    var content by remember { mutableStateOf<Content?>(null) }
    var tab by remember { mutableStateOf<Tab?>(null) }
    var arrived by remember { mutableStateOf<Result<Extracted?>?>(null) }
    val video = isYouTube(a.link)
    val webFirst = video || a.mode == OpenMode.WEB
    // Solo queste fonti passano dalla lettura della pagina.
    val extract = a.link.startsWith("http") && !video && a.audio == null && a.mode in listOf(OpenMode.AUTO, OpenMode.PLAIN)
    var web by remember { mutableStateOf(webFirst) }
    LaunchedEffect(web) { onWeb(web) }
    var marker by remember { mutableStateOf(false) }
    var marks by remember { mutableStateOf<List<Note>>(emptyList()) }
    var editing by remember { mutableStateOf<Note?>(null) }
    val scope = rememberCoroutineScope()
    fun store(change: Store.() -> Unit) { scope.launch { marks = withContext(Dispatchers.IO) { m.store.change(); m.store.notes(a.id) } } }
    var attempt by remember { mutableIntStateOf(0) }
    var onlyWeb by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    val hasLink = a.link.startsWith("http")

    fun newTab(): Tab {
        tab?.close()
        return Tab(ctx, plain = a.mode == OpenMode.PLAIN) { arrived = Result.success(it) }.also { tab = it; it.load(a.link) }
    }

    DisposableEffect(Unit) { onDispose { tab?.close() } }
    LaunchedEffect(Unit) { if (!a.read) m.setRead(a.id, true); if (webFirst) newTab(); store {} }

    // 1. testo già elaborato → subito; 2. pagina in sottofondo con le estensioni; 3. testo del feed.
    LaunchedEffect(attempt) {
        // Se è già in preparazione, si aspetta quella invece di ricominciare.
        while (attempt == 0 && a.id in Prefetch.active) delay(100)
        val (feedHtml, saved) = withContext(Dispatchers.IO) { m.store.bodies(a.id) }
        if (saved != null && attempt == 0 && !withContext(Dispatchers.Default) { cookieWall(htmlToBlocks(saved, a.link)) }) {
            content = withContext(Dispatchers.Default) { Content(htmlToBlocks(saved, a.link), "", null) }
            return@LaunchedEffect
        }
        var wall = false
        /** Mostra e salva il testo arrivato, se è davvero l'articolo. */
        suspend fun use(got: Extracted): Boolean {
            val blocks = withContext(Dispatchers.Default) { htmlToBlocks(got.html, a.link) }
            wall = got.wall || cookieWall(blocks)
            if (wall || !goodEnough(blocks, feedHtml) || linked && blocks.sumOf { if (it is Block.Text) it.html.length else 0 } < 200) return false
            content = Content(blocks, got.byline, null)
            withContext(Dispatchers.IO) {
                m.store.saveFull(a.id, got.html)
                m.store.setPhoto(a.id, got.image, blocks.filterIsInstance<Block.Image>().firstOrNull()?.url)
                m.store.describe(a.id, got.title, blocks.filterIsInstance<Block.Image>().firstOrNull()?.url, blocks.filterIsInstance<Block.Text>().joinToString(" ") { plainText(it.html) }.take(400))
                if (isGoogleNews(a.link) && got.url.startsWith("http")) m.store.setLink(a.id, got.url)
            }
            m.markReady(a.id)
            return true
        }
        var page: String? = null
        if (extract && (m.useExtensions || attempt > 0 || linked) || attempt > 0 && hasLink && !video) {
            arrived = null
            newTab()
            var waited = 0
            while (arrived == null && waited < 30_000 && tab?.crashed != true) {
                delay(150)
                if (tab?.consent == true) { if (!web) { web = true; m.message = m.str(R.string.consent_tip) } } else waited += 150
            }
            if (arrived != null && web && isGoogleNews(a.link)) web = false
            val got = arrived?.getOrNull()
            page = got?.url
            if (got != null && use(got)) return@LaunchedEffect
        }
        content = withContext(Dispatchers.Default) { Content(htmlToBlocks(feedHtml, a.link), "", if (wall) R.string.cookie_wall else if (extract && m.useExtensions) R.string.fallback else null) }
        // Il link porta a qualcosa che non è un articolo: si vede direttamente la pagina.
        if (linked && !wall && content?.blocks.isNullOrEmpty()) { onlyWeb = true; if (tab == null) newTab(); web = true }
        // Appena si risponde alla richiesta sui cookie nella pagina web, l'articolo si apre da solo.
        while (wall) {
            arrived = null
            val got = snapshotFlow { arrived }.filterNotNull().first().getOrNull() ?: continue
            if (!samePage(got.url, page ?: a.link)) continue // si è passati a un'altra pagina del sito
            if (use(got)) {
                if (web) { web = false; m.message = m.str(R.string.choice_saved) }
                withContext(Dispatchers.IO) { m.store.retry(a.id) }
                m.prepare()
            } else if (!wall) content = content?.let { Content(it.blocks, it.byline, R.string.fallback) }
        }
    }

    // Traduzione: vale per il testo che si vede; se quello cambia, si ricomincia.
    var translated by remember(content) { mutableStateOf<Translated?>(null) }
    var working by remember(content) { mutableStateOf<Job?>(null) }
    var fetching by remember(content) { mutableStateOf(false) }
    var packs by remember(content) { mutableStateOf<Pair<String, List<String>>?>(null) }
    DisposableEffect(content) { onDispose { working?.cancel(); Translate.shown.remove(a.id) } }
    fun translate(known: String? = null, load: List<String>? = null) {
        val c = content ?: return
        working = scope.launch {
            try {
                val to = Translate.target(ctx)
                val from = known ?: Translate.detect(a.title, c.blocks)
                if (from == null) { m.message = m.str(R.string.tr_unknown); return@launch }
                if (from == to) { m.message = m.str(R.string.tr_same, Translate.name(ctx, to)); return@launch }
                if (load == null) { val need = Translate.missing(listOf(from, to)); if (need.isNotEmpty()) { packs = from to need; return@launch } }
                else { fetching = true; Translate.download(load); fetching = false }
                marker = false
                Translate.run(a.title, c.blocks, from, to) { translated = it; Translate.shown[a.id] = it }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                android.util.Log.w("AlbyRSS", "Traduzione non riuscita", e)
                translated = null; Translate.shown.remove(a.id); m.message = m.str(R.string.tr_failed)
            } finally { working = null; fetching = false }
        }
    }
    packs?.let { (from, need) ->
        AlertDialog(onDismissRequest = { packs = null }, title = { Text(stringResource(R.string.tr_pack)) },
            text = { Text(stringResource(R.string.tr_pack_body, need.joinToString { Translate.name(ctx, it) }, need.size * 30)) },
            confirmButton = { TextButton({ packs = null; translate(from, need) }) { Text(stringResource(R.string.download)) } },
            dismissButton = { TextButton({ packs = null }) { Text(stringResource(R.string.cancel)) } })
    }

    val showWeb = { if (tab == null) newTab(); web = true }
    BackHandler(enabled = web) { if (tab?.canGoBack == true || tab?.fullscreen == true) tab?.back() else if (webFirst || onlyWeb) m.back() else web = false }

    editing?.let { n ->
        NoteDialog(n, { t -> store { if (n.id == 0L) addNote(a.id, n.quote, t) else setNote(n.id, t) } }, if (n.id == 0L) null else ({ store { deleteNote(n.id) } })) { editing = null }
    }

    val p = LocalPalette.current
    val full = web && tab?.fullscreen == true
    val button = if (web) p.card else p.raised
    var progress by remember { mutableFloatStateOf(0f) }
    var photo by remember { mutableStateOf<Pair<List<Block.Image>, Int>?>(null) }
    photo?.let { (list, at) -> PhotoViewer(list, at, a.title) { photo = null } }
    Scaffold(
        containerColor = if (web) MaterialTheme.colorScheme.background else p.card,
        topBar = {
            if (!full) Column(Modifier.background(if (web) MaterialTheme.colorScheme.background else p.card)) {
            Row(
                Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 14.dp, vertical = 10.dp),
                Arrangement.spacedBy(8.dp), Alignment.CenterVertically,
            ) {
                SquareButton(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.back), color = button) { m.back() }
                Spacer(Modifier.weight(1f))
                if (web) ExtensionMenu()
                if (a.audio != null) Surface(Modifier.size(46.dp), RoundedCornerShape(16.dp), button, p.ink) { DownloadButton(a, 46.dp) }
                if (!web && content?.blocks?.any { it is Block.Text } == true) {
                    val on = translated != null
                    if (working != null) Surface({ working?.cancel(); working = null; translated = null; Translate.shown.remove(a.id) }, Modifier.size(46.dp).semantics { contentDescription = m.str(R.string.cancel) }, shape = RoundedCornerShape(16.dp), color = button, contentColor = p.ink) {
                        Box(contentAlignment = Alignment.Center) { CircularProgressIndicator(Modifier.size(20.dp), p.ink, 2.dp) }
                    } else SquareButton(Icons.Outlined.Translate, stringResource(if (on) R.string.tr_original else R.string.tr_do), color = if (on) p.accent else button, tint = if (on) p.onAccent else p.ink) {
                        if (on) { translated = null; Translate.shown.remove(a.id) } else translate()
                    }
                }
                if (hasLink) Surface({ if (web) web = false else showWeb() }, Modifier.height(46.dp), shape = RoundedCornerShape(16.dp), color = button, contentColor = p.ink) {
                    Box(Modifier.fillMaxHeight().padding(horizontal = 18.dp), Alignment.Center) { Text(stringResource(if (web) R.string.view_text else R.string.view_page), style = MaterialTheme.typography.labelLarge) }
                }
                Box {
                    SquareButton(Icons.Outlined.MoreVert, stringResource(R.string.more), color = button) { menu = true }
                    DropdownMenu(menu, { menu = false }) {
                        if (hasLink) {
                            DropdownMenuItem({ Text(stringResource(R.string.reread)) }, { menu = false; web = false; content = null; attempt++ }, leadingIcon = { Icon(Icons.Outlined.Extension, null) })
                            DropdownMenuItem({ Text(stringResource(R.string.share)) }, { menu = false; share(ctx, a.title, a.link) }, leadingIcon = { Icon(Icons.Outlined.Share, null) })
                        }
                        DropdownMenuItem({ Text(stringResource(R.string.article_note)) }, { menu = false; editing = marks.find { it.quote.isEmpty() } ?: Note(0, a.id, "", "", a.title, a.feedTitle, a.link) }, leadingIcon = { Icon(Icons.AutoMirrored.Outlined.StickyNote2, null) })
                        if (!linked) DropdownMenuItem({ Text(stringResource(R.string.mark_unread)) }, { menu = false; m.setRead(a.id, false); m.back() }, leadingIcon = { Icon(Icons.Outlined.MarkEmailUnread, null) })
                    }
                }
            }
            if (fetching && !web) Text(stringResource(R.string.tr_loading), Modifier.padding(start = 20.dp, end = 20.dp, bottom = 10.dp), style = MaterialTheme.typography.labelLarge, color = p.soft)
            // Quanto manca alla fine dell'articolo.
            if (!web && content != null) {
                val f by animateFloatAsState(progress, label = "lettura")
                Box(Modifier.fillMaxWidth(f).height(3.dp).background(p.accent, RoundedCornerShape(topEnd = 3.dp, bottomEnd = 3.dp)))
            }
            }
        },
        bottomBar = {
            if (!full) Column(Modifier.fillMaxWidth().background(if (web) MaterialTheme.colorScheme.background else p.card).navigationBarsPadding()) {
            AnimatedVisibility(marker && !web) {
                Box(Modifier.padding(start = 14.dp, end = 14.dp, top = 10.dp)) {
                    Segments(listOf(true to stringResource(R.string.mark_word), false to stringResource(R.string.mark_sentence)), m.markWord, m::changeMarkWord)
                }
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                val mine = Audio.track?.id == a.id
                if (video) Spacer(Modifier.weight(1f)) else Surface(
                    { if (mine) Audio.send(ctx, AudioService.TOGGLE) else listen() }, Modifier.weight(1f).height(56.dp), shape = RoundedCornerShape(20.dp), color = p.deep, contentColor = Color.White,
                ) {
                    Row(Modifier.fillMaxSize(), Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
                        if (mine) Equalizer(Audio.playing, Modifier.size(20.dp), p.accent) else Icon(Icons.Outlined.Headphones, null, Modifier.size(22.dp))
                        Text(stringResource(if (mine && Audio.playing) R.string.pause else R.string.listen), style = MaterialTheme.typography.titleMedium)
                    }
                }
                // Le evidenziazioni si riferiscono al testo originale.
                if (!web && translated == null) SquareButton(Icons.Outlined.BorderColor, stringResource(R.string.highlight), size = 56.dp, color = if (marker) p.accent else p.raised, tint = if (marker) p.onAccent else p.ink) {
                    marker = !marker; if (marker) m.message = m.str(R.string.highlight_tip)
                }
                val starLabel = stringResource(if (a.starred) R.string.unstar else R.string.star)
                Surface({ m.setStarred(a.id, !a.starred) }, Modifier.size(56.dp).semantics { contentDescription = starLabel }, shape = RoundedCornerShape(16.dp), color = if (a.starred) p.accent else p.raised) {
                    Box(contentAlignment = Alignment.Center) { StarIcon(a.starred, Modifier.size(22.dp), if (a.starred) p.onAccent else p.ink) }
                }
                if (!linked) SquareButton(Icons.AutoMirrored.Outlined.ArrowForward, stringResource(R.string.next), size = 56.dp, color = p.raised, enabled = next != null) { next?.invoke() }
            }
            }
        },
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            // La pagina resta montata (coperta) mentre le estensioni lavorano: così ha dimensioni reali.
            val t = tab
            if (t != null && (web || content == null)) GeckoPane(t.session, Modifier.fillMaxSize().imePadding())
            if (web) t?.let { PageProgress(it) }
            else Box(Modifier.fillMaxSize().background(p.card)) {
                val c = content?.let { c -> translated?.let { Content(it.blocks, c.byline, c.warning, it) } ?: c }
                if (c == null) Preparing(m, a) else ArticleText(m, a, c, marks, marker, { quote, place, old -> if (old != null) editing = old else store { addNote(a.id, quote, "", place) } }, { editing = it }, { progress = it }, { list, at -> photo = list to at }) { showWeb() }
            }
        }
    }
}

/** Icone della barra di stato leggibili sul colore della testata. */
@Composable
private fun StatusIcons(ink: Color) {
    val view = LocalView.current
    DisposableEffect(ink) {
        val c = WindowCompat.getInsetsController((view.context as Activity).window, view)
        val before = c.isAppearanceLightStatusBars
        c.isAppearanceLightStatusBars = ink.luminance() < 0.5f
        onDispose { c.isAppearanceLightStatusBars = before }
    }
}

/** Testo con le evidenziazioni; con l'evidenziatore attivo ogni tocco sceglie una parola o una frase. */
@Composable
private fun RichText(html: String, marks: List<Note>, marker: Boolean, style: TextStyle, modifier: Modifier, link: TextLinkStyles, word: Boolean, open: (String) -> Unit, pick: (String, String, Note?) -> Unit) {
    val ink = MaterialTheme.colorScheme.tertiaryContainer
    val s = remember(html, marks, marker, link, ink) {
        val base = AnnotatedString.fromHtml(html, link) { l -> (l as? LinkAnnotation.Url)?.let { open(it.url) } }
        buildAnnotatedString {
            if (marker) { append(base.text); base.spanStyles.forEach { addStyle(it.item, it.start, it.end) } } else append(base)
            for (n in marks) markRange(base.text, n.quote, n.place)?.let { r ->
                addStyle(SpanStyle(background = ink, textDecoration = if (n.note.isNotEmpty()) TextDecoration.Underline else null), r.first, r.last + 1)
            }
        }
    }
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    Text(
        s, if (!marker) modifier else modifier.pointerInput(s, word) {
            detectTapGestures { p ->
                val at = layout?.getOffsetForPosition(p) ?: return@detectTapGestures
                val r = (if (word) wordAt(s.text, at) else sentenceRange(s.text, at)) ?: return@detectTapGestures
                // Un tocco su qualcosa di già segnato apre la sua nota.
                val old = marks.mapNotNull { n -> markRange(s.text, n.quote, n.place)?.let { n to it } }
                    .filter { (_, x) -> if (word) r.first in x else x == r }.minByOrNull { it.first.quote.length }?.first
                pick(s.text.substring(r), placeOf(s.text, r.first), old)
            }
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

/** Stesso sfondo del testo; il colore scelto resta nell'etichetta della fonte e nella riga di lettura. */
@Composable
private fun Header(m: AppModel, a: Article, byline: String) {
    val p = LocalPalette.current
    Column(Modifier.widthIn(max = 720.dp).fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 6.dp, bottom = 14.dp), Arrangement.spacedBy(14.dp)) {
        Surface(shape = RoundedCornerShape(12.dp), color = p.accent, contentColor = p.onAccent) {
            Text(a.feedTitle, Modifier.padding(horizontal = 12.dp, vertical = 6.dp), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelLarge)
        }
        Text(a.title, style = MaterialTheme.typography.displaySmall.copy(fontSize = (m.textSize + 13).sp, lineHeight = (m.textSize + 17).sp, letterSpacing = (-0.6).sp), color = p.ink)
        Text(listOf(byline.ifBlank { a.author.orEmpty() }, if (a.published > 0) ago(a.published) else "").filter { it.isNotBlank() }.joinToString(" · "), style = MaterialTheme.typography.labelLarge, color = p.soft)
    }
}

private fun font(m: AppModel) = if (m.serif) FontFamily.Serif else Sans

@Composable
private fun Preparing(m: AppModel, a: Article) {
    Column {
        Header(m, a, "")
        val ext = m.useExtensions && a.mode != OpenMode.PLAIN && Gecko.extensions.any { it.metaData.enabled }
        Column(Modifier.padding(horizontal = 20.dp, vertical = 12.dp), Arrangement.spacedBy(20.dp)) {
            Text(stringResource(if (ext) R.string.preparing else R.string.preparing_none), style = MaterialTheme.typography.titleMedium, color = LocalPalette.current.soft)
            ReadingPage(ext)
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
private fun ArticleText(m: AppModel, a: Article, c: Content, marks: List<Note>, marker: Boolean, pick: (String, String, Note?) -> Unit, edit: (Note) -> Unit, onProgress: (Float) -> Unit, zoom: (List<Block.Image>, Int) -> Unit, openPage: () -> Unit) {
    val link = TextLinkStyles(SpanStyle(color = MaterialTheme.colorScheme.primary, textDecoration = TextDecoration.Underline))
    val base = TextStyle(fontSize = m.textSize.sp, lineHeight = (m.textSize * 1.6f).sp, fontFamily = font(m), color = MaterialTheme.colorScheme.onSurface)
    val go = { url: String -> m.openLink(url, a) }
    val state = rememberLazyListState()
    LaunchedEffect(state) {
        snapshotFlow {
            val l = state.layoutInfo; val last = l.visibleItemsInfo.lastOrNull(); val first = l.visibleItemsInfo.firstOrNull()
            if (last == null || first == null || !state.canScrollForward && !state.canScrollBackward) 0f
            else if (!state.canScrollForward) 1f
            else (first.index + (-first.offset.toFloat() / first.size.coerceAtLeast(1)).coerceIn(0f, 1f)) / (l.totalItemsCount - (last.index - first.index)).coerceAtLeast(1)
        }.collect { onProgress(it.coerceIn(0f, 1f)) }
    }
    val images = remember(c, a.image) { c.blocks.filterIsInstance<Block.Image>().ifEmpty { listOfNotNull(a.image?.let { Block.Image(it) }) } }
    val body = @Composable {
        LazyColumn(Modifier.fillMaxSize(), state, contentPadding = PaddingValues(bottom = 40.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            item {
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    Header(m, c.translated?.let { a.copy(title = it.title) } ?: a, c.byline)
                    c.translated?.let { t ->
                        Row(Modifier.padding(start = 20.dp, end = 20.dp, bottom = 12.dp).widthIn(max = 680.dp).fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                            Icon(Icons.Outlined.Translate, null, Modifier.size(18.dp), LocalPalette.current.soft)
                            Text(stringResource(R.string.tr_from, Translate.name(LocalContext.current, t.from)), style = MaterialTheme.typography.labelLarge, color = LocalPalette.current.soft)
                        }
                    }
                    if (c.warning != null) Row(
                        Modifier.padding(start = 20.dp, end = 20.dp, bottom = 12.dp).widthIn(max = 680.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.secondaryContainer).padding(14.dp),
                        Arrangement.spacedBy(12.dp),
                    ) {
                        Icon(if (c.warning == R.string.cookie_wall) Icons.Outlined.Cookie else Icons.Outlined.FindInPage, null, tint = MaterialTheme.colorScheme.onSecondaryContainer)
                        Text(stringResource(c.warning), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSecondaryContainer)
                    }
                }
            }
            marks.find { it.quote.isEmpty() }?.let { n ->
                item {
                    Column(Modifier.padding(horizontal = 20.dp).widthIn(max = 680.dp).fillMaxWidth().padding(bottom = 12.dp).clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.tertiaryContainer).clickable { edit(n) }.padding(12.dp)) {
                        Text(stringResource(R.string.note), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onTertiaryContainer)
                        Text(n.note, color = MaterialTheme.colorScheme.onTertiaryContainer)
                    }
                }
            }
            if (a.image != null && c.blocks.none { it is Block.Image }) item { Picture(Block.Image(a.image)) { zoom(images, 0) } }
            if (c.blocks.isEmpty()) item { Text(stringResource(R.string.no_text), Modifier.padding(horizontal = 20.dp), color = MaterialTheme.colorScheme.onSurfaceVariant) }
            items(c.blocks) { b ->
                when (b) {
                    is Block.Image -> Picture(b) { zoom(images, images.indexOf(b).coerceAtLeast(0)) }
                    is Block.Text -> {
                        val mod = Modifier.padding(horizontal = 20.dp).widthIn(max = 680.dp).fillMaxWidth()
                        when (b.kind) {
                            TextKind.H -> RichText(b.html, marks, marker, base.copy(fontSize = (m.textSize + 3).sp, fontWeight = FontWeight.Bold), mod.padding(top = 18.dp, bottom = 8.dp), link, m.markWord, go, pick)
                            TextKind.LI -> Row(mod.padding(vertical = 4.dp)) { Text("•", Modifier.width(20.dp), style = base); RichText(b.html, marks, marker, base, Modifier, link, m.markWord, go, pick) }
                            TextKind.QUOTE -> Row(mod.height(IntrinsicSize.Min).padding(vertical = 8.dp)) {
                                Box(Modifier.width(3.dp).fillMaxHeight().background(MaterialTheme.colorScheme.outlineVariant))
                                RichText(b.html, marks, marker, base.copy(fontStyle = FontStyle.Italic), Modifier.padding(start = 14.dp), link, m.markWord, go, pick)
                            }
                            TextKind.PRE -> RichText(b.html, marks, marker, base.copy(fontFamily = FontFamily.Monospace, fontSize = (m.textSize - 3).sp), mod.padding(vertical = 8.dp).clip(RoundedCornerShape(6.dp)).background(MaterialTheme.colorScheme.surfaceVariant).padding(12.dp), link, m.markWord, go, pick)
                            TextKind.P -> RichText(b.html, marks, marker, base, mod.padding(vertical = 8.dp), link, m.markWord, go, pick)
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
private fun Picture(img: Block.Image, open: () -> Unit) {
    var url by remember(img) { mutableStateOf(img.url) }
    val label = stringResource(R.string.photo_open)
    AsyncImage(url, label, Modifier.padding(horizontal = 20.dp).widthIn(max = 680.dp).fillMaxWidth().padding(vertical = 12.dp).clip(RoundedCornerShape(20.dp)).clickable(onClickLabel = label, onClick = open),
        onError = { img.fallback?.let { url = it } }, contentScale = ContentScale.FillWidth)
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
            AddonBar(m, tab, Modifier.align(Alignment.BottomCenter))
        }
    }
}

/** La pagina offre un'estensione di Firefox: si installa da qui. */
@Composable
private fun AddonBar(m: AppModel, tab: Tab, modifier: Modifier) {
    val p = LocalPalette.current
    val list = tab.addons
    AnimatedVisibility(list.isNotEmpty() && !tab.fullscreen, modifier) {
        Surface(Modifier.fillMaxWidth().navigationBarsPadding().padding(12.dp), RoundedCornerShape(22.dp), p.deep, Color.White) {
            Row(Modifier.padding(start = 18.dp, end = 10.dp, top = 10.dp, bottom = 10.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
                Icon(Icons.Outlined.Extension, null, Modifier.size(24.dp))
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.ext_found), style = MaterialTheme.typography.titleMedium)
                    Text(if (list.size == 1) xpiName(list[0]).orEmpty() else pluralStringResource(R.plurals.ext_files, list.size, list.size), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = Color.White.copy(alpha = 0.85f))
                }
                Button({ m.open(Screen.Extensions(list.singleOrNull() ?: tab.url, auto = true, found = list)) }, colors = brand()) { Text(stringResource(R.string.install)) }
            }
        }
    }
}

const val REDDIT_LOGIN = "https://www.reddit.com/login/"
const val REDDIT_HOME = "https://www.reddit.com/"

/** Reddit nell'app: i propri subreddit in alto, sotto la pagina di Reddit con accesso ed estensioni. */
@Composable
fun RedditScreen(m: AppModel, start: String) {
    val ctx = LocalContext.current
    val p = LocalPalette.current
    val tab = remember { Tab(ctx).also { it.load(start) } }
    DisposableEffect(tab) { onDispose { tab.close() } }
    BackHandler { if (tab.canGoBack || tab.fullscreen) tab.back() else m.back() }
    val here = subreddit(tab.url)
    val subs = m.feeds.filter { it.isReddit }
    Scaffold(topBar = {
        if (!tab.fullscreen) Column(Modifier.fillMaxWidth().statusBarsPadding()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                SquareButton(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.back)) { m.back() }
                Text(here?.let { "r/$it" } ?: "Reddit", Modifier.weight(1f).padding(start = 6.dp), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.headlineSmall)
                if (here != null && subs.none { it.title.equals("r/$here", true) }) SquareButton(Icons.Outlined.Add, stringResource(R.string.follow), color = p.accent, tint = p.onAccent) {
                    m.add("r/$here", "") { e -> if (e != null) m.message = e }
                }
                ExtensionMenu()
                SquareButton(Icons.Outlined.Refresh, stringResource(R.string.refresh)) { tab.reload() }
            }
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(start = 14.dp, end = 14.dp, bottom = 10.dp), Arrangement.spacedBy(8.dp)) {
                if (Reddit.logged) Pill(stringResource(R.string.reddit_home_short), tab.url.removeSuffix("/") == REDDIT_HOME.removeSuffix("/")) { tab.load(REDDIT_HOME) }
                for (f in subs) Pill(f.title, f.title.equals("r/$here", true), Reddit.icon(f.title)) { tab.load(f.url) }
                if (!Reddit.logged) Pill(stringResource(R.string.reddit_login_short), "/login" in tab.url) { tab.load(REDDIT_LOGIN) }
            }
        }
    }) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            GeckoPane(tab.session, Modifier.fillMaxSize().imePadding())
            PageProgress(tab)
        }
    }
}

@Composable
private fun Pill(label: String, on: Boolean, icon: String? = null, onClick: () -> Unit) {
    val p = LocalPalette.current
    Surface(onClick, Modifier.height(44.dp), shape = RoundedCornerShape(16.dp), color = if (on) p.accent else p.card, contentColor = if (on) p.onAccent else p.ink) {
        Row(Modifier.fillMaxHeight().padding(start = if (icon != null) 10.dp else 16.dp, end = 16.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            if (icon != null) AsyncImage(icon, null, Modifier.size(26.dp).clip(RoundedCornerShape(9.dp)), contentScale = ContentScale.Crop)
            Text(label, style = MaterialTheme.typography.labelLarge)
        }
    }
}
