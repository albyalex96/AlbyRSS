@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package it.albyrss.app

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountBalance
import androidx.compose.material.icons.outlined.Android
import androidx.compose.material.icons.outlined.AttachMoney
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.AutoStories
import androidx.compose.material.icons.outlined.BeachAccess
import androidx.compose.material.icons.outlined.Biotech
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.Bookmark
import androidx.compose.material.icons.outlined.Business
import androidx.compose.material.icons.outlined.Calculate
import androidx.compose.material.icons.outlined.Campaign
import androidx.compose.material.icons.outlined.Casino
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Checkroom
import androidx.compose.material.icons.outlined.ChildCare
import androidx.compose.material.icons.outlined.Church
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.Computer
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.outlined.CurrencyBitcoin
import androidx.compose.material.icons.automirrored.outlined.DirectionsBike
import androidx.compose.material.icons.outlined.DirectionsCar
import androidx.compose.material.icons.outlined.DownhillSkiing
import androidx.compose.material.icons.outlined.Eco
import androidx.compose.material.icons.outlined.EmojiEvents
import androidx.compose.material.icons.outlined.Euro
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.Favorite
import androidx.compose.material.icons.outlined.FitnessCenter
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material.icons.outlined.Flight
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material.icons.outlined.Gavel
import androidx.compose.material.icons.outlined.Handyman
import androidx.compose.material.icons.outlined.Headphones
import androidx.compose.material.icons.outlined.Hiking
import androidx.compose.material.icons.outlined.HistoryEdu
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.HowToVote
import androidx.compose.material.icons.outlined.Inbox
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Lightbulb
import androidx.compose.material.icons.outlined.LiveTv
import androidx.compose.material.icons.outlined.LocalCafe
import androidx.compose.material.icons.outlined.LocalFlorist
import androidx.compose.material.icons.outlined.LocalOffer
import androidx.compose.material.icons.outlined.LocalPizza
import androidx.compose.material.icons.outlined.LocationCity
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.MedicalServices
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.Newspaper
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Pets
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.PlayCircle
import androidx.compose.material.icons.outlined.Pool
import androidx.compose.material.icons.outlined.Psychology
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.RecordVoiceOver
import androidx.compose.material.icons.outlined.Restaurant
import androidx.compose.material.icons.outlined.RocketLaunch
import androidx.compose.material.icons.outlined.RssFeed
import androidx.compose.material.icons.outlined.Savings
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.School
import androidx.compose.material.icons.outlined.Science
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.ShoppingCart
import androidx.compose.material.icons.outlined.SmartToy
import androidx.compose.material.icons.outlined.Smartphone
import androidx.compose.material.icons.outlined.Spa
import androidx.compose.material.icons.outlined.SportsBasketball
import androidx.compose.material.icons.outlined.SportsEsports
import androidx.compose.material.icons.outlined.SportsMotorsports
import androidx.compose.material.icons.outlined.SportsRugby
import androidx.compose.material.icons.outlined.SportsSoccer
import androidx.compose.material.icons.outlined.SportsTennis
import androidx.compose.material.icons.outlined.SportsVolleyball
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material.icons.outlined.Tag
import androidx.compose.material.icons.outlined.TheaterComedy
import androidx.compose.material.icons.outlined.Train
import androidx.compose.material.icons.automirrored.outlined.TrendingUp
import androidx.compose.material.icons.outlined.TwoWheeler
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.WbSunny
import androidx.compose.material.icons.outlined.Whatshot
import androidx.compose.material.icons.outlined.WineBar
import androidx.compose.material.icons.outlined.Work
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

private val VECTORS: Map<String, ImageVector> = mapOf(
    "Newspaper" to Icons.Outlined.Newspaper, "Campaign" to Icons.Outlined.Campaign, "Public" to Icons.Outlined.Public, "Flag" to Icons.Outlined.Flag,
    "LocationCity" to Icons.Outlined.LocationCity, "LocationOn" to Icons.Outlined.LocationOn, "HowToVote" to Icons.Outlined.HowToVote, "AccountBalance" to Icons.Outlined.AccountBalance,
    "Gavel" to Icons.Outlined.Gavel, "RecordVoiceOver" to Icons.Outlined.RecordVoiceOver, "TrendingUp" to Icons.AutoMirrored.Outlined.TrendingUp, "Euro" to Icons.Outlined.Euro,
    "AttachMoney" to Icons.Outlined.AttachMoney, "Savings" to Icons.Outlined.Savings, "CurrencyBitcoin" to Icons.Outlined.CurrencyBitcoin, "Work" to Icons.Outlined.Work,
    "Business" to Icons.Outlined.Business, "ShoppingCart" to Icons.Outlined.ShoppingCart, "LocalOffer" to Icons.Outlined.LocalOffer, "Home" to Icons.Outlined.Home,
    "Computer" to Icons.Outlined.Computer, "Smartphone" to Icons.Outlined.Smartphone, "Android" to Icons.Outlined.Android, "Code" to Icons.Outlined.Code,
    "SmartToy" to Icons.Outlined.SmartToy, "Security" to Icons.Outlined.Security, "Memory" to Icons.Outlined.Memory, "Cloud" to Icons.Outlined.Cloud,
    "Extension" to Icons.Outlined.Extension, "Language" to Icons.Outlined.Language, "Science" to Icons.Outlined.Science, "RocketLaunch" to Icons.Outlined.RocketLaunch,
    "Biotech" to Icons.Outlined.Biotech, "Psychology" to Icons.Outlined.Psychology, "Calculate" to Icons.Outlined.Calculate, "School" to Icons.Outlined.School,
    "Lightbulb" to Icons.Outlined.Lightbulb, "Eco" to Icons.Outlined.Eco, "WbSunny" to Icons.Outlined.WbSunny, "MedicalServices" to Icons.Outlined.MedicalServices,
    "SportsSoccer" to Icons.Outlined.SportsSoccer, "SportsBasketball" to Icons.Outlined.SportsBasketball, "SportsTennis" to Icons.Outlined.SportsTennis, "SportsMotorsports" to Icons.Outlined.SportsMotorsports,
    "SportsVolleyball" to Icons.Outlined.SportsVolleyball, "SportsRugby" to Icons.Outlined.SportsRugby, "DirectionsBike" to Icons.AutoMirrored.Outlined.DirectionsBike, "DownhillSkiing" to Icons.Outlined.DownhillSkiing,
    "Pool" to Icons.Outlined.Pool, "FitnessCenter" to Icons.Outlined.FitnessCenter, "EmojiEvents" to Icons.Outlined.EmojiEvents, "Movie" to Icons.Outlined.Movie,
    "LiveTv" to Icons.Outlined.LiveTv, "MusicNote" to Icons.Outlined.MusicNote, "Headphones" to Icons.Outlined.Headphones, "Mic" to Icons.Outlined.Mic,
    "TheaterComedy" to Icons.Outlined.TheaterComedy, "Palette" to Icons.Outlined.Palette, "PhotoCamera" to Icons.Outlined.PhotoCamera, "AutoStories" to Icons.Outlined.AutoStories,
    "HistoryEdu" to Icons.Outlined.HistoryEdu, "SportsEsports" to Icons.Outlined.SportsEsports, "Casino" to Icons.Outlined.Casino, "Forum" to Icons.Outlined.Forum,
    "PlayCircle" to Icons.Outlined.PlayCircle, "Restaurant" to Icons.Outlined.Restaurant, "LocalPizza" to Icons.Outlined.LocalPizza, "LocalCafe" to Icons.Outlined.LocalCafe,
    "WineBar" to Icons.Outlined.WineBar, "Flight" to Icons.Outlined.Flight, "BeachAccess" to Icons.Outlined.BeachAccess, "Hiking" to Icons.Outlined.Hiking,
    "DirectionsCar" to Icons.Outlined.DirectionsCar, "TwoWheeler" to Icons.Outlined.TwoWheeler, "Train" to Icons.Outlined.Train, "Pets" to Icons.Outlined.Pets,
    "LocalFlorist" to Icons.Outlined.LocalFlorist, "Checkroom" to Icons.Outlined.Checkroom, "Spa" to Icons.Outlined.Spa, "ChildCare" to Icons.Outlined.ChildCare,
    "Handyman" to Icons.Outlined.Handyman, "Church" to Icons.Outlined.Church, "Folder" to Icons.Outlined.Folder, "Star" to Icons.Outlined.Star,
    "Bookmark" to Icons.Outlined.Bookmark, "Favorite" to Icons.Outlined.Favorite, "Bolt" to Icons.Outlined.Bolt, "Whatshot" to Icons.Outlined.Whatshot,
    "Visibility" to Icons.Outlined.Visibility, "Schedule" to Icons.Outlined.Schedule, "Inbox" to Icons.Outlined.Inbox, "Tag" to Icons.Outlined.Tag,
    "RssFeed" to Icons.Outlined.RssFeed,
)
private val GROUPS = listOf(R.string.icons_news, R.string.icons_money, R.string.icons_tech, R.string.icons_science, R.string.icons_sport, R.string.icons_culture, R.string.icons_life, R.string.icons_other)

private fun vector(name: String?) = VECTORS[name] ?: Icons.Outlined.Folder

/** Icona scelta dall'utente, oppure quella suggerita dal nome. */
fun folderIcon(m: AppModel, folder: String): ImageVector = vector(m.folderIcons[folder] ?: guessIcon(folder))

/** Cartella scelta in un modulo: una esistente, nessuna o una nuova con la sua icona. */
class FolderChoice(initial: String) {
    var name by mutableStateOf(initial)
    var creating by mutableStateOf(false)
    /** Icona scelta a mano per la cartella nuova; null = automatica. */
    var icon by mutableStateOf<String?>(null)

    /** Da chiamare al salvataggio: restituisce il nome definitivo. */
    fun commit(m: AppModel): String {
        // "sport" e "Sport" sono la stessa cartella.
        val n = m.folders.find { it.equals(name.trim(), true) } ?: name.trim()
        if (creating && n.isNotEmpty()) icon?.let { m.setFolderIcon(n, it) }
        name = n; creating = false; icon = null
        return n
    }
}

@Composable
fun FolderPicker(m: AppModel, c: FolderChoice) {
    var picking by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp)) {
        Text(stringResource(R.string.folder), style = MaterialTheme.typography.titleSmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(!c.creating && c.name.isEmpty(), { c.creating = false; c.name = "" }, { Text(stringResource(R.string.folder_none)) })
            // Una cartella appena creata compare subito, anche prima che l'elenco si aggiorni.
            val all = if (!c.creating && c.name.isNotEmpty() && c.name !in m.folders) m.folders + c.name else m.folders
            for (f in all) FilterChip(!c.creating && c.name == f, { c.creating = false; c.name = f }, { Text(f, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                leadingIcon = { Icon(folderIcon(m, f), null, Modifier.size(18.dp)) })
            FilterChip(c.creating, { if (!c.creating) { c.creating = true; c.name = ""; c.icon = null } }, { Text(stringResource(R.string.folder_new)) },
                leadingIcon = { Icon(Icons.Outlined.CreateNewFolder, null, Modifier.size(18.dp)) })
        }
        AnimatedVisibility(c.creating) {
            LaunchedEffect(Unit) { focus.requestFocus() }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                // L'icona cambia da sola mentre si scrive il nome; toccandola si sceglie.
                IconTile(vector(c.icon ?: guessIcon(c.name)), stringResource(R.string.icon_choose), true, Modifier.size(56.dp)) { picking = true }
                OutlinedTextField(c.name, { c.name = it }, Modifier.weight(1f).focusRequester(focus), label = { Text(stringResource(R.string.folder_name)) }, singleLine = true)
            }
        }
    }
    if (picking) IconPicker(c.name, c.icon, { c.icon = it }) { picking = false }
}

@Composable
private fun IconTile(icon: ImageVector, label: String, on: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val p = LocalPalette.current
    val back by animateColorAsState(if (on) p.accent else p.raised, label = "icona")
    Surface(onClick, modifier.semantics { contentDescription = label; selected = on }, shape = RoundedCornerShape(16.dp), color = back, contentColor = if (on) p.onAccent else p.ink) {
        Box(contentAlignment = Alignment.Center) { Crossfade(icon, label = "icona") { Icon(it, null, Modifier.size(26.dp)) } }
    }
}

/** Selettore di icone: cercabili per parola, in italiano e in inglese. [chosen] null = automatica. */
@Composable
fun IconPicker(folder: String, chosen: String?, pick: (String?) -> Unit, close: () -> Unit) {
    val p = LocalPalette.current
    var query by remember { mutableStateOf("") }
    val found = remember(query) { searchIcons(query) }
    val guess = remember(folder) { guessIcon(folder) }
    ModalBottomSheet(close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = p.card) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(0.86f).padding(horizontal = 20.dp), Arrangement.spacedBy(12.dp)) {
            Text(if (folder.isBlank()) stringResource(R.string.icon_choose) else stringResource(R.string.icon_for, folder.trim()), style = MaterialTheme.typography.headlineSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), placeholder = { Text(stringResource(R.string.icon_search)) }, singleLine = true, shape = RoundedCornerShape(18.dp),
                leadingIcon = { Icon(Icons.Outlined.Search, null) },
                trailingIcon = { if (query.isNotEmpty()) IconButton({ query = "" }) { Icon(Icons.Outlined.Close, stringResource(R.string.close)) } })
            LazyVerticalGrid(GridCells.Adaptive(56.dp), Modifier.weight(1f), contentPadding = PaddingValues(bottom = 24.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (query.isBlank()) item(key = "auto", span = { GridItemSpan(maxLineSpan) }) {
                    Surface({ pick(null); close() }, shape = RoundedCornerShape(18.dp), color = if (chosen == null) p.accent else p.raised, contentColor = if (chosen == null) p.onAccent else p.ink) {
                        Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
                            Icon(vector(guess), null, Modifier.size(26.dp))
                            Column(Modifier.weight(1f)) {
                                Text(stringResource(R.string.icon_auto), style = MaterialTheme.typography.titleMedium)
                                Text(stringResource(R.string.icon_auto_body), style = MaterialTheme.typography.bodySmall)
                            }
                            if (chosen == null) Icon(Icons.Outlined.Check, stringResource(R.string.selected))
                        }
                    }
                }
                for ((g, list) in found.groupBy { it.group }) {
                    item(key = "g$g", span = { GridItemSpan(maxLineSpan) }) { Text(stringResource(GROUPS[g]), Modifier.padding(top = 8.dp), style = MaterialTheme.typography.titleSmall, color = p.soft) }
                    items(list, key = { it.name }) { i -> IconTile(vector(i.name), i.words.first(), chosen == i.name, Modifier.aspectRatio(1f)) { pick(i.name); close() } }
                }
                if (found.isEmpty()) item(key = "none", span = { GridItemSpan(maxLineSpan) }) { Text(stringResource(R.string.icon_none), color = p.soft) }
            }
        }
    }
}
