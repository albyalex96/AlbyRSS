@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)

package it.albyrss.app

import android.text.format.DateUtils
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.BorderColor
import androidx.compose.material.icons.outlined.DoneAll
import androidx.compose.material.icons.outlined.FilterAlt
import androidx.compose.material.icons.outlined.Headphones
import androidx.compose.material.icons.outlined.DownloadDone
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.Inbox
import androidx.compose.material.icons.outlined.Menu
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import kotlinx.coroutines.launch

@Composable
fun HomeScreen(m: AppModel) {
    val drawer = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    fun close() { scope.launch { drawer.close() } }

    BackHandler(enabled = m.filter != Filter.All && !drawer.isOpen) { m.select(Filter.All) }
    BackHandler(enabled = drawer.isOpen) { close() }

    ModalNavigationDrawer(
        drawerState = drawer,
        drawerContent = { ModalDrawerSheet { Sidebar(m, ::close) } },
    ) {
        Scaffold(topBar = { HomeBar(m) { scope.launch { drawer.open() } } }) { pad ->
            PullToRefreshBox(m.refreshing, { m.refresh() }, Modifier.padding(pad).fillMaxSize()) { ArticleList(m) }
        }
    }
}

@Composable
private fun filterTitle(m: AppModel): String = when (val f = m.filter) {
    Filter.All -> stringResource(R.string.all_articles)
    Filter.Starred -> stringResource(R.string.starred)
    is Filter.Folder -> f.name
    is Filter.OfFeed -> m.feeds.find { it.id == f.id }?.title.orEmpty()
}

@Composable
private fun HomeBar(m: AppModel, openDrawer: () -> Unit) {
    var searching by rememberSaveable { mutableStateOf(m.query.isNotEmpty()) }
    var menu by remember { mutableStateOf(false) }
    val exit = { searching = false; m.search("") }
    BackHandler(enabled = searching) { exit() }
    if (searching) {
        TopAppBar(
            navigationIcon = { IconButton(onClick = exit) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.back)) } },
            title = {
                TextField(
                    m.query, { m.search(it) }, Modifier.fillMaxWidth(), singleLine = true,
                    placeholder = { Text(stringResource(R.string.search_hint)) },
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent,
                        focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
                    ),
                )
            },
        )
        return
    }
    TopAppBar(
        navigationIcon = { IconButton(onClick = openDrawer) { Icon(Icons.Outlined.Menu, stringResource(R.string.menu)) } },
        title = { Text(filterTitle(m), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold) },
        actions = {
            IconButton(onClick = { searching = true }) { Icon(Icons.Outlined.Search, stringResource(R.string.search)) }
            IconButton(onClick = { m.markAllRead() }) { Icon(Icons.Outlined.DoneAll, stringResource(R.string.mark_all_read)) }
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Outlined.MoreVert, stringResource(R.string.more)) }
                DropdownMenu(menu, { menu = false }) {
                    DropdownMenuItem({ Text(stringResource(if (m.unreadOnly) R.string.show_all else R.string.only_unread)) }, { menu = false; m.toggleUnreadOnly() })
                    DropdownMenuItem({ Text(stringResource(R.string.refresh)) }, { menu = false; m.refresh() })
                    HorizontalDivider()
                    for ((s, label) in listOf(ListStyle.MAGAZINE to R.string.layout_magazine, ListStyle.CARDS to R.string.layout_cards, ListStyle.COMPACT to R.string.layout_compact)) {
                        DropdownMenuItem({ Text(stringResource(label)) }, { menu = false; m.changeStyle(s) }, leadingIcon = { RadioButton(m.style == s, null) })
                    }
                }
            }
        },
    )
}

// ---------- Barra laterale ----------

@Composable
private fun Sidebar(m: AppModel, close: () -> Unit) {
    var editing by remember { mutableStateOf<Feed?>(null) }
    var collapsed by rememberSaveable { mutableStateOf(emptyList<String>()) }
    val news = m.feeds.filter { !it.isReddit }
    val groups = news.groupBy { it.folder }
    val pick = { f: Filter -> m.select(f); close() }

    LazyColumn(contentPadding = PaddingValues(vertical = 12.dp)) {
        item {
            Text("AlbyRSS", Modifier.padding(horizontal = 20.dp, vertical = 12.dp), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            SideRow(stringResource(R.string.all_articles), Icons.Outlined.Inbox, news.sumOf { it.unread }, m.filter == Filter.All) { pick(Filter.All) }
            SideRow(stringResource(R.string.starred), Icons.Outlined.StarBorder, 0, m.filter == Filter.Starred) { pick(Filter.Starred) }
            SideRow(stringResource(R.string.highlights), Icons.Outlined.BorderColor) { close(); m.open(Screen.Highlights) }
            SideRow(stringResource(R.string.add_feed), Icons.Outlined.Add) { close(); m.open(Screen.Add()) }
        }
        for ((folder, list) in groups.toSortedMap(compareBy({ it.isEmpty() }, { it.lowercase() }, { it }))) {
            val hidden = folder in collapsed
            item(key = "folder/$folder") {
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 48.dp)
                        .background(if (folder.isNotEmpty() && m.filter == Filter.Folder(folder)) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
                        .clickable { if (folder.isEmpty()) collapsed = if (hidden) collapsed - folder else collapsed + folder else pick(Filter.Folder(folder)) }
                        .padding(start = 20.dp, end = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(folder.ifEmpty { stringResource(R.string.no_folder) }, Modifier.weight(1f), fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Count(list.sumOf { it.unread })
                    IconButton(onClick = { collapsed = if (hidden) collapsed - folder else collapsed + folder }) {
                        Icon(if (hidden) Icons.Outlined.ExpandMore else Icons.Outlined.ExpandLess, folder)
                    }
                }
            }
            if (!hidden) for (f in list) item(key = f.id) {
                FeedRow(f, m.filter == Filter.OfFeed(f.id), { pick(Filter.OfFeed(f.id)) }, { editing = f })
            }
        }
        val subs = m.feeds.filter { it.isReddit }
        if (subs.isNotEmpty()) {
            item { Text(stringResource(R.string.reddit), Modifier.padding(horizontal = 20.dp, vertical = 14.dp), fontWeight = FontWeight.SemiBold) }
            for (f in subs) item(key = f.id) { FeedRow(f, false, { close(); m.open(Screen.Browser(f.url)) }, { editing = f }) }
        }
        item {
            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            SideRow(stringResource(R.string.rules), Icons.Outlined.FilterAlt) { close(); m.open(Screen.Rules) }
            SideRow(stringResource(R.string.extensions), Icons.Outlined.Extension) { close(); m.open(Screen.Extensions()) }
            SideRow(stringResource(R.string.settings), Icons.Outlined.Settings) { close(); m.open(Screen.Settings) }
        }
    }
    editing?.let { EditFeed(m, it) { editing = null } }
}

@Composable
private fun Count(n: Int) {
    if (n > 0) Text(if (n > 999) "999+" else "$n", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun SideRow(label: String, icon: ImageVector, count: Int = 0, selected: Boolean = false, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).background(if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
            .clickable(onClick = onClick).padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Icon(icon, null, tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
        Text(label, Modifier.weight(1f))
        Count(count)
    }
}

/** Iniziale del feed su un colore stabile: evita di chiedere le icone a servizi esterni. */
@Composable
fun FeedBadge(title: String, size: Int = 24) {
    val palette = listOf(0xFF3D5A98, 0xFF8A4B2A, 0xFF2F6F62, 0xFF7A3E6D, 0xFF5C6B2F, 0xFF9A3B3B)
    Box(Modifier.size(size.dp).clip(RoundedCornerShape(5.dp)).background(Color(palette[Math.floorMod(title.hashCode(), palette.size)])), Alignment.Center) {
        Text(title.removePrefix("r/").firstOrNull { it.isLetterOrDigit() }?.uppercase() ?: "•", color = Color.White, style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
private fun FeedRow(f: Feed, selected: Boolean, onClick: () -> Unit, onEdit: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).background(if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
            .combinedClickable(onClick = onClick, onLongClick = onEdit).padding(start = 20.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        FeedBadge(f.title)
        Text(f.title, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (f.error != null) Icon(Icons.Outlined.ErrorOutline, stringResource(R.string.feed_error, f.error), Modifier.size(18.dp), MaterialTheme.colorScheme.error)
        Count(f.unread)
        IconButton(onClick = onEdit) { Icon(Icons.Outlined.MoreVert, stringResource(R.string.edit), Modifier.size(18.dp), MaterialTheme.colorScheme.onSurfaceVariant) }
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

// ---------- Lista articoli ----------

@Composable
private fun ArticleList(m: AppModel) {
    if (!m.loaded) return
    val state = rememberLazyListState()
    LaunchedEffect(m.filter, m.query) { state.scrollToItem(0) }
    LazyColumn(Modifier.fillMaxSize(), state) {
        if (m.articles.isEmpty()) item { Empty(m, Modifier.fillParentMaxSize()) }
        itemsIndexed(m.articles, key = { _, a -> a.id }) { i, a ->
            val open = { m.open(Screen.Reader(i)) }
            val toggle = { m.setRead(a.id, !a.read) }
            when (m.style) {
                ListStyle.CARDS -> CardRow(m, a, open, toggle)
                ListStyle.MAGAZINE -> MagazineRow(m, a, open, toggle)
                ListStyle.COMPACT -> CompactRow(a, open, toggle)
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        }
    }
}

@Composable
private fun Empty(m: AppModel, modifier: Modifier) {
    Column(modifier.padding(32.dp), Arrangement.Center, Alignment.CenterHorizontally) {
        val (title, body) = when {
            m.feeds.none { !it.isReddit } -> R.string.empty_none to R.string.empty_none_body
            m.query.isNotBlank() -> R.string.empty_search to null
            m.filter == Filter.Starred -> R.string.empty_starred to null
            else -> R.string.empty_read to R.string.empty_read_body
        }
        Text(stringResource(title), style = MaterialTheme.typography.titleLarge)
        body?.let { Spacer(Modifier.height(8.dp)); Text(stringResource(it), color = MaterialTheme.colorScheme.onSurfaceVariant) }
        if (title == R.string.empty_none) {
            Spacer(Modifier.height(20.dp))
            Button(onClick = { m.open(Screen.Add()) }) { Text(stringResource(R.string.add_feed)) }
        }
    }
}

fun ago(t: Long): String = DateUtils.getRelativeTimeSpanString(t, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS, DateUtils.FORMAT_ABBREV_RELATIVE).toString()

@Composable
private fun titleColor(a: Article) = if (a.read) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface

@Composable
private fun Meta(a: Article, modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        if (!a.read) { Box(Modifier.size(7.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary)); Spacer(Modifier.width(7.dp)) }
        if (a.audio != null) { Icon(Icons.Outlined.Headphones, null, Modifier.size(15.dp), MaterialTheme.colorScheme.onSurfaceVariant); Spacer(Modifier.width(5.dp)) }
        if (a.ready) { Icon(Icons.Outlined.DownloadDone, stringResource(R.string.ready), Modifier.size(15.dp), MaterialTheme.colorScheme.onSurfaceVariant); Spacer(Modifier.width(5.dp)) }
        Text(listOfNotNull(a.feedTitle, a.duration?.let(::clock), ago(a.published)).joinToString(" · "), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun StarButton(m: AppModel, a: Article) {
    IconButton(onClick = { m.setStarred(a.id, !a.starred) }) {
        Icon(
            if (a.starred) Icons.Outlined.Star else Icons.Outlined.StarBorder, stringResource(if (a.starred) R.string.unstar else R.string.star),
            Modifier.size(20.dp), if (a.starred) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun MagazineRow(m: AppModel, a: Article, open: () -> Unit, toggle: () -> Unit) {
    Row(Modifier.fillMaxWidth().combinedClickable(onClick = open, onLongClick = toggle).padding(start = 16.dp, top = 14.dp, end = 16.dp, bottom = 4.dp)) {
        Column(Modifier.weight(1f)) {
            Text(a.title, maxLines = 3, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium, fontWeight = if (a.read) FontWeight.Normal else FontWeight.SemiBold, color = titleColor(a))
            if (a.summary.isNotEmpty()) Text(a.summary, Modifier.padding(top = 4.dp), maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(verticalAlignment = Alignment.CenterVertically) { Meta(a, Modifier.weight(1f)); StarButton(m, a) }
        }
        a.image?.let {
            Spacer(Modifier.width(14.dp))
            AsyncImage(it, null, Modifier.size(92.dp).clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.surfaceVariant), contentScale = ContentScale.Crop)
        }
    }
}

@Composable
private fun CardRow(m: AppModel, a: Article, open: () -> Unit, toggle: () -> Unit) {
    Column(Modifier.fillMaxWidth().combinedClickable(onClick = open, onLongClick = toggle).padding(16.dp)) {
        a.image?.let {
            AsyncImage(it, null, Modifier.fillMaxWidth().aspectRatio(16f / 9).clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.surfaceVariant), contentScale = ContentScale.Crop)
            Spacer(Modifier.height(12.dp))
        }
        Text(a.title, style = MaterialTheme.typography.titleLarge, fontWeight = if (a.read) FontWeight.Normal else FontWeight.SemiBold, color = titleColor(a))
        if (a.summary.isNotEmpty()) Text(a.summary, Modifier.padding(top = 6.dp), maxLines = 3, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(verticalAlignment = Alignment.CenterVertically) { Meta(a, Modifier.weight(1f)); StarButton(m, a) }
    }
}

@Composable
private fun CompactRow(a: Article, open: () -> Unit, toggle: () -> Unit) {
    Column(Modifier.fillMaxWidth().combinedClickable(onClick = open, onLongClick = toggle).padding(horizontal = 16.dp, vertical = 10.dp)) {
        Text(a.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = if (a.read) FontWeight.Normal else FontWeight.SemiBold, color = titleColor(a))
        Meta(a, Modifier.padding(top = 3.dp))
    }
}
