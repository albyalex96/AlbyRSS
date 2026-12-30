@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)

package it.albyrss.app

import android.text.format.DateUtils
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.BorderColor
import androidx.compose.material.icons.outlined.DownloadDone
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Headphones
import androidx.compose.material.icons.outlined.Inbox
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material.icons.outlined.Subject
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import java.util.Calendar

object Tabs { const val TODAY = 0; const val SOURCES = 1; const val LISTEN = 2; const val SAVED = 3 }

/** Pulsante quadrato arrotondato, usato in tutte le testate. */
@Composable
fun SquareButton(icon: ImageVector, label: String, modifier: Modifier = Modifier, size: Dp = 46.dp, color: Color = LocalPalette.current.card, tint: Color = LocalPalette.current.ink, enabled: Boolean = true, onClick: () -> Unit) {
    Surface(onClick, modifier.size(size).semantics { contentDescription = label }, enabled, RoundedCornerShape(16.dp), color) {
        Box(Modifier.fillMaxSize(), Alignment.Center) { Icon(icon, null, Modifier.size(22.dp), if (enabled) tint else tint.copy(alpha = 0.35f)) }
    }
}

@Composable
fun HomeScreen(m: AppModel) {
    BackHandler(enabled = m.tab != Tabs.TODAY || m.filter != Filter.All) { m.go(Tabs.TODAY) }
    Scaffold(bottomBar = { Column { MiniPlayer(m, false); NavBar(m) } }) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            var searching by rememberSaveable { mutableStateOf(m.query.isNotEmpty()) }
            if (searching) SearchBar(m) { searching = false; m.search("") }
            if (m.tab == Tabs.SOURCES) Sources(m)
            else PullToRefreshBox(m.refreshing, { m.refresh() }, Modifier.fillMaxSize()) { ArticleList(m, !searching) { searching = true } }
        }
    }
}

@Composable
private fun NavBar(m: AppModel) {
    val p = LocalPalette.current
    Surface(color = p.card, shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)) {
        Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 8.dp).height(68.dp)) {
            val items = listOf(Icons.Outlined.GridView to R.string.tab_today, Icons.Outlined.Subject to R.string.tab_sources, Icons.Outlined.Headphones to R.string.tab_listen, Icons.Outlined.StarBorder to R.string.tab_saved)
            items.forEachIndexed { i, (icon, label) ->
                val on = m.tab == i
                Column(
                    Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(20.dp)).selectableItem(on) { m.go(i) },
                    Arrangement.Center, Alignment.CenterHorizontally,
                ) {
                    Box(Modifier.size(52.dp, 30.dp).clip(RoundedCornerShape(15.dp)).background(if (on) p.accent else Color.Transparent), Alignment.Center) {
                        Icon(icon, null, Modifier.size(22.dp), if (on) p.onAccent else p.soft)
                    }
                    Spacer(Modifier.height(3.dp))
                    Text(stringResource(label), style = MaterialTheme.typography.labelMedium, color = if (on) p.ink else p.soft)
                }
            }
        }
    }
}

private fun Modifier.selectableItem(on: Boolean, onClick: () -> Unit) = this.clickable(role = Role.Tab, onClick = onClick).semantics { this[androidx.compose.ui.semantics.SemanticsProperties.Selected] = on }

@Composable
private fun SearchBar(m: AppModel, exit: () -> Unit) {
    BackHandler { exit() }
    Row(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
        SquareButton(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.back), onClick = exit)
        TextField(
            m.query, { m.search(it) }, Modifier.weight(1f), singleLine = true, shape = RoundedCornerShape(16.dp),
            placeholder = { Text(stringResource(R.string.search_hint)) },
            colors = TextFieldDefaults.colors(
                focusedContainerColor = LocalPalette.current.card, unfocusedContainerColor = LocalPalette.current.card,
                focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
            ),
        )
    }
}

// ---------- Testata ----------

@Composable
private fun title(m: AppModel): String = when (m.tab) {
    Tabs.LISTEN -> stringResource(R.string.tab_listen)
    Tabs.SAVED -> stringResource(R.string.tab_saved)
    else -> when (val f = m.filter) {
        is Filter.Folder -> f.name
        is Filter.OfFeed -> m.feeds.find { it.id == f.id }?.title.orEmpty()
        else -> stringResource(when (remember { Calendar.getInstance().get(Calendar.HOUR_OF_DAY) }) { in 5..12 -> R.string.good_morning; in 13..17 -> R.string.good_afternoon; else -> R.string.good_evening })
    }
}

@Composable
private fun HomeHeader(m: AppModel, search: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().padding(start = 20.dp, end = 14.dp, top = 12.dp, bottom = 6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title(m), Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.headlineLarge.copy(letterSpacing = (-0.8).sp, lineHeight = 36.sp))
            SquareButton(Icons.Outlined.Search, stringResource(R.string.search), onClick = search)
            Box {
                SquareButton(Icons.Outlined.MoreVert, stringResource(R.string.more)) { menu = true }
                DropdownMenu(menu, { menu = false }) {
                    DropdownMenuItem({ Text(stringResource(R.string.mark_all_read)) }, { menu = false; m.markAllRead() })
                    DropdownMenuItem({ Text(stringResource(if (m.unreadOnly) R.string.show_all else R.string.only_unread)) }, { menu = false; m.toggleUnreadOnly() })
                    DropdownMenuItem({ Text(stringResource(R.string.refresh)) }, { menu = false; m.refresh() })
                    HorizontalDivider()
                    for ((s, label) in listOf(ListStyle.MAGAZINE to R.string.layout_mosaic, ListStyle.CARDS to R.string.layout_cards, ListStyle.COMPACT to R.string.layout_compact))
                        DropdownMenuItem({ Text(stringResource(label)) }, { menu = false; m.changeStyle(s) }, leadingIcon = { RadioButton(m.style == s, null) })
                    HorizontalDivider()
                    DropdownMenuItem({ Text(stringResource(R.string.settings)) }, { menu = false; m.open(Screen.Settings) })
                }
            }
        }
        if (m.tab == Tabs.TODAY) {
            val mine = m.feeds.filter { f -> !f.isReddit && when (val x = m.filter) { is Filter.Folder -> f.folder == x.name; is Filter.OfFeed -> f.id == x.id; else -> true } }
            val n = mine.sumOf { it.unread }
            Text(pluralStringResource(R.plurals.unread, n, n), Modifier.padding(top = 4.dp), color = LocalPalette.current.soft)
        }
    }
    when (m.tab) {
        Tabs.LISTEN -> {
            val any = m.unreadToHear
            if (any > 0) WideAction(Icons.Outlined.Headphones, stringResource(R.string.listen_news), stringResource(R.string.listen_news_body)) { m.listenNews() }
        }
        Tabs.SAVED -> WideAction(Icons.Outlined.BorderColor, stringResource(R.string.highlights), stringResource(R.string.highlights_sub)) { m.open(Screen.Highlights) }
    }
}

@Composable
fun WideAction(icon: ImageVector, title: String, body: String, onClick: () -> Unit) {
    val p = LocalPalette.current
    Surface(onClick, Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp), shape = RoundedCornerShape(24.dp), color = p.deep, contentColor = Color.White) {
        Row(Modifier.padding(18.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
            Icon(icon, null, Modifier.size(26.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleLarge)
                Text(body, style = MaterialTheme.typography.bodyMedium, color = Color.White.copy(alpha = 0.85f))
            }
        }
    }
}

// ---------- Fonti ----------

@Composable
private fun Sources(m: AppModel) {
    val p = LocalPalette.current
    var editing by remember { mutableStateOf<Feed?>(null) }
    var collapsed by rememberSaveable { mutableStateOf(emptyList<String>()) }
    val news = m.feeds.filter { !it.isReddit }
    val pick = { f: Filter -> m.pick(f) }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
        item {
            Row(Modifier.padding(start = 20.dp, end = 14.dp, top = 12.dp, bottom = 12.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                Text(stringResource(R.string.tab_sources), Modifier.weight(1f), style = MaterialTheme.typography.headlineLarge)
                SquareButton(Icons.Outlined.Settings, stringResource(R.string.settings)) { m.open(Screen.Settings) }
                SquareButton(Icons.Outlined.Add, stringResource(R.string.add_feed), color = p.accent, tint = p.onAccent) { m.open(Screen.Add()) }
            }
            if (news.isEmpty()) WideAction(Icons.Outlined.Add, stringResource(R.string.empty_none), stringResource(R.string.empty_none_body)) { m.open(Screen.Add()) }
            else Group { SourceRow({ Box(Modifier.size(38.dp).clip(RoundedCornerShape(12.dp)).background(p.accent), Alignment.Center) { Icon(Icons.Outlined.Inbox, null, Modifier.size(20.dp), p.onAccent) } }, stringResource(R.string.all_articles), news.sumOf { it.unread }) { pick(Filter.All) } }
        }
        for ((folder, list) in news.groupBy { it.folder }.toSortedMap(compareBy({ it.isEmpty() }, { it.lowercase() }, { it }))) {
            val hidden = folder in collapsed
            item(key = "folder/$folder") {
                Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 14.dp, top = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(folder.ifEmpty { stringResource(R.string.no_folder) }, Modifier.weight(1f).clickable(enabled = folder.isNotEmpty()) { pick(Filter.Folder(folder)) }.padding(vertical = 10.dp), style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    IconButton(onClick = { collapsed = if (hidden) collapsed - folder else collapsed + folder }) { Icon(if (hidden) Icons.Outlined.ExpandMore else Icons.Outlined.ExpandLess, folder) }
                }
                if (!hidden) Group { for (f in list) FeedRow(f, { pick(Filter.OfFeed(f.id)) }) { editing = f } }
            }
        }
        val subs = m.feeds.filter { it.isReddit }
        item(key = "reddit") {
            Text(stringResource(R.string.reddit), Modifier.padding(start = 20.dp, top = 24.dp, bottom = 10.dp), style = MaterialTheme.typography.titleLarge)
            Group {
                for (f in subs) FeedRow(f, { m.open(Screen.Reddit(f.url)) }) { editing = f }
                SourceRow({ FeedBadge("Reddit", 38) }, stringResource(R.string.reddit_login), 0) { m.open(Screen.Reddit(REDDIT_LOGIN)) }
            }
        }
    }
    editing?.let { EditFeed(m, it) { editing = null } }
}

@Composable
fun Group(content: @Composable ColumnScope.() -> Unit) =
    Surface(Modifier.fillMaxWidth().padding(horizontal = 14.dp), RoundedCornerShape(24.dp), LocalPalette.current.card) { Column(Modifier.padding(vertical = 6.dp), content = content) }

@Composable
private fun SourceRow(badge: @Composable () -> Unit, name: String, count: Int, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 56.dp).padding(horizontal = 14.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
        badge(); Text(name, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium); Count(count)
    }
}

@Composable
private fun Count(n: Int) {
    if (n > 0) Text(if (n > 999) "999+" else "$n", style = MaterialTheme.typography.labelLarge, color = LocalPalette.current.soft)
}

/** Icona del sito, chiesta solo al sito stesso; finché manca, l'iniziale su un colore stabile. */
@Composable
fun FeedBadge(title: String, size: Int = 38, site: String? = null) {
    val p = LocalPalette.current
    Box(Modifier.size(size.dp).clip(RoundedCornerShape((size * 0.32f).dp)).background(p.tiles[Math.floorMod(title.hashCode(), p.tiles.size)]), Alignment.Center) {
        Text(title.removePrefix("r/").firstOrNull { it.isLetterOrDigit() }?.uppercase() ?: "•", color = p.ink, style = MaterialTheme.typography.titleLarge.copy(fontSize = (size * 0.48f).sp))
        val host = site?.let { Regex("^https?://([^/]+)").find(it)?.groupValues?.get(1) }
        if (host != null && !isGoogleNews("https://$host/")) AsyncImage("https://$host/apple-touch-icon.png", null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
    }
}

@Composable
private fun FeedRow(f: Feed, onClick: () -> Unit, onEdit: () -> Unit) {
    Row(Modifier.fillMaxWidth().combinedClickable(onClick = onClick, onLongClick = onEdit).heightIn(min = 56.dp).padding(start = 14.dp, end = 4.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
        FeedBadge(f.title, site = f.site)
        Text(f.title, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
        if (f.error != null) Icon(Icons.Outlined.ErrorOutline, stringResource(R.string.feed_error, f.error), Modifier.size(18.dp), MaterialTheme.colorScheme.error)
        Count(f.unread)
        IconButton(onClick = onEdit) { Icon(Icons.Outlined.MoreVert, stringResource(R.string.edit), Modifier.size(18.dp), LocalPalette.current.soft) }
    }
}

@Composable
private fun EditFeed(m: AppModel, f: Feed, done: () -> Unit) {
    var title by remember { mutableStateOf(f.title) }
    var folder by remember { mutableStateOf(f.folder) }
    var notify by remember { mutableStateOf(f.notify) }
    val ask = rememberNotificationRequest(m)
    var confirm by remember { mutableStateOf(false) }
    if (confirm) {
        AlertDialog(
            onDismissRequest = done,
            title = { Text(stringResource(R.string.unfollow_q, f.title)) },
            text = { if (!f.isReddit) Text(stringResource(R.string.unfollow_body)) },
            confirmButton = { TextButton(onClick = { m.unfollow(f.id); done() }) { Text(stringResource(R.string.unfollow)) } },
            dismissButton = { TextButton(onClick = done) { Text(stringResource(R.string.cancel)) } },
        )
        return
    }
    AlertDialog(
        onDismissRequest = done,
        title = { Text(stringResource(R.string.edit)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                f.error?.let { Text(stringResource(R.string.feed_error, it), color = MaterialTheme.colorScheme.error) }
                OutlinedTextField(title, { title = it }, label = { Text(stringResource(R.string.name)) }, singleLine = true)
                if (!f.isReddit) OutlinedTextField(folder, { folder = it }, label = { Text(stringResource(R.string.folder_hint)) }, singleLine = true)
                if (!f.isReddit) Row(Modifier.fillMaxWidth().clickable { notify = !notify; if (notify) ask() }, verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.notify_feed), Modifier.weight(1f)); Switch(notify, { notify = it; if (it) ask() })
                }
                TextButton(onClick = { confirm = true }) { Text(stringResource(R.string.unfollow), color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = { TextButton(enabled = title.isNotBlank(), onClick = { m.edit(f.id, title.trim(), folder, notify); done() }) { Text(stringResource(R.string.save)) } },
        dismissButton = { TextButton(onClick = done) { Text(stringResource(R.string.cancel)) } },
    )
}

// ---------- Elenco articoli ----------

/** Il mosaico si ripete ogni 7 notizie: grande, coppia, larga, coppia, larga con foto. */
private fun mosaic(count: Int): List<IntRange> = buildList {
    val sizes = listOf(1, 2, 1, 2, 1)
    var i = 0; var s = 0
    while (i < count) { val n = minOf(sizes[s % 5], count - i); add(i until i + n); i += n; s++ }
}

@Composable
private fun ArticleList(m: AppModel, header: Boolean, search: () -> Unit) {
    if (!m.loaded) return
    val state = rememberLazyListState()
    // Si torna in cima solo cambiando elenco, non quando si rientra da un articolo.
    val where = "${m.filter}/${m.query}"
    var last by rememberSaveable { mutableStateOf(where) }
    LaunchedEffect(where) { if (last != where) { last = where; state.scrollToItem(0) } }
    val gap = 12.dp
    LazyColumn(Modifier.fillMaxSize(), state, contentPadding = PaddingValues(bottom = 20.dp), verticalArrangement = Arrangement.spacedBy(if (m.style == ListStyle.COMPACT) 0.dp else gap)) {
        if (header) item(key = "header") { HomeHeader(m, search) }
        if (m.articles.isEmpty()) item { Empty(m, Modifier.fillParentMaxHeight(0.6f).fillMaxWidth()) }
        val open = { i: Int -> m.open(Screen.Reader(i)) }
        val side = Modifier.padding(horizontal = 14.dp)
        when (m.style) {
            ListStyle.MAGAZINE -> {
                val rows = mosaic(m.articles.size)
                items(rows.size, key = { m.articles[rows[it].first].id }) { r ->
                    val row = rows[r]
                    if (row.first == row.last) Tile(m, row.first, side.fillMaxWidth(), r % 5 == 0, r % 5 != 2, open)
                    else Row(side.fillMaxWidth().height(IntrinsicSize.Max), Arrangement.spacedBy(gap)) {
                        for (i in row) SmallTile(m, i, Modifier.weight(1f).fillMaxHeight().heightIn(min = 150.dp), open)
                    }
                }
            }
            ListStyle.CARDS -> items(m.articles.size, key = { m.articles[it].id }) { i -> Tile(m, i, side.fillMaxWidth(), i % 5 == 0, true, open) }
            ListStyle.COMPACT -> items(m.articles.size, key = { m.articles[it].id }) { i -> CompactRow(m, i, open) }
        }
    }
}

/** Colore del riquadro in base alla posizione: vicini sempre diversi. Letto = sbiadito. */
@Composable
private fun tileColor(index: Int, hero: Boolean, read: Boolean): Pair<Color, Color> {
    val p = LocalPalette.current
    val c = if (hero) p.accent else when (index % 7) { 1 -> p.tiles[0]; 2 -> p.tiles[1]; 3 -> p.tiles[2]; 4 -> p.tiles[3]; 5 -> p.tiles[0]; 6 -> p.card; else -> p.tiles[1] }
    return if (read) c.copy(alpha = if (p.dark) 0.35f else 0.28f).compositeOver(MaterialTheme.colorScheme.background) to p.soft
    else c to if (hero) p.onAccent else p.ink
}

private val Article.time get() = listOfNotNull(duration?.let(::clock), ago(published)).joinToString(" · ")

@Composable
private fun Marks(a: Article) {
    if (a.audio != null) Icon(Icons.Outlined.Headphones, null, Modifier.size(16.dp))
    if (a.ready) Icon(Icons.Outlined.DownloadDone, stringResource(R.string.ready), Modifier.size(16.dp))
}

@Composable
private fun StarButton(m: AppModel, a: Article) {
    IconButton(onClick = { m.setStarred(a.id, !a.starred) }, Modifier.size(40.dp)) {
        Icon(if (a.starred) Icons.Outlined.Star else Icons.Outlined.StarBorder, stringResource(if (a.starred) R.string.unstar else R.string.star), Modifier.size(20.dp))
    }
}

@Composable
private fun Tile(m: AppModel, i: Int, modifier: Modifier, hero: Boolean, image: Boolean, open: (Int) -> Unit) {
    val a = m.articles.getOrNull(i) ?: return
    val (bg, ink) = tileColor(i, hero, a.read)
    Surface(modifier, RoundedCornerShape(if (hero) 28.dp else 24.dp), bg, ink) {
        Column(Modifier.combinedClickable(onClick = { open(i) }, onLongClick = { m.setRead(a.id, !a.read) }).padding(start = 18.dp, end = 18.dp, top = 16.dp, bottom = 8.dp)) {
            Text(a.title, maxLines = 5, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.headlineSmall.copy(fontSize = if (hero) 27.sp else 21.sp, lineHeight = if (hero) 30.sp else 25.sp, letterSpacing = (-0.4).sp))
            if (image && a.image != null) AsyncImage(a.image, null, Modifier.padding(top = 12.dp).fillMaxWidth().aspectRatio(if (hero) 1.9f else 2.3f).clip(RoundedCornerShape(18.dp)).background(LocalPalette.current.raised), contentScale = ContentScale.Crop, alpha = if (a.read) 0.6f else 1f)
            Row(Modifier.padding(top = 4.dp), Arrangement.spacedBy(7.dp), Alignment.CenterVertically) {
                Text("${a.feedTitle} · ${a.time}", Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelLarge)
                Marks(a); StarButton(m, a)
            }
        }
    }
}

@Composable
private fun SmallTile(m: AppModel, i: Int, modifier: Modifier, open: (Int) -> Unit) {
    val a = m.articles.getOrNull(i) ?: return
    val (bg, ink) = tileColor(i, false, a.read)
    Surface(modifier, RoundedCornerShape(24.dp), bg, ink) {
        Column(Modifier.combinedClickable(onClick = { open(i) }, onLongClick = { m.setRead(a.id, !a.read) }).padding(start = 16.dp, end = 12.dp, top = 15.dp, bottom = 12.dp), Arrangement.SpaceBetween) {
            Text(a.title, maxLines = 6, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleLarge.copy(fontSize = 18.sp, lineHeight = 21.sp))
            Column(Modifier.padding(top = 12.dp)) {
                Text(a.feedTitle, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(a.time, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
                    Marks(a)
                    if (a.starred) Icon(Icons.Outlined.Star, stringResource(R.string.starred), Modifier.size(16.dp))
                }
            }
        }
    }
}

@Composable
private fun CompactRow(m: AppModel, i: Int, open: (Int) -> Unit) {
    val a = m.articles.getOrNull(i) ?: return
    val p = LocalPalette.current
    Row(
        Modifier.fillMaxWidth().combinedClickable(onClick = { open(i) }, onLongClick = { m.setRead(a.id, !a.read) }).padding(horizontal = 20.dp, vertical = 11.dp),
        Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
    ) {
        Box(Modifier.size(10.dp).clip(RoundedCornerShape(5.dp)).background(if (a.read) p.raised else p.accent))
        Column(Modifier.weight(1f)) {
            Text(a.title, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge, fontWeight = if (a.read) FontWeight.Normal else FontWeight.SemiBold, color = if (a.read) p.soft else p.ink)
            Row(Modifier.padding(top = 2.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
                Text("${a.feedTitle} · ${a.time}", Modifier.weight(1f, false), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = p.soft)
                Marks(a)
            }
        }
    }
}

@Composable
private fun Empty(m: AppModel, modifier: Modifier) {
    Column(modifier.padding(32.dp), Arrangement.Center, Alignment.CenterHorizontally) {
        val (title, body) = when {
            m.query.isNotBlank() -> R.string.empty_search to null
            m.tab == Tabs.LISTEN -> R.string.empty_podcasts to R.string.empty_podcasts_body
            m.tab == Tabs.SAVED -> R.string.empty_starred to null
            m.feeds.none { !it.isReddit } -> R.string.empty_none to R.string.empty_none_body
            else -> R.string.empty_read to R.string.empty_read_body
        }
        Text(stringResource(title), style = MaterialTheme.typography.headlineSmall, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        body?.let { Spacer(Modifier.height(8.dp)); Text(stringResource(it), color = LocalPalette.current.soft, textAlign = androidx.compose.ui.text.style.TextAlign.Center) }
        if (title == R.string.empty_none || title == R.string.empty_podcasts) {
            Spacer(Modifier.height(20.dp))
            Button(onClick = { m.open(Screen.Add(podcasts = title == R.string.empty_podcasts)) }, colors = brand()) { Text(stringResource(if (title == R.string.empty_podcasts) R.string.podcast_hint else R.string.add_feed)) }
        }
    }
}

fun ago(t: Long): String = DateUtils.getRelativeTimeSpanString(t, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS, DateUtils.FORMAT_ABBREV_RELATIVE).toString()
