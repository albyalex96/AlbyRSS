@file:OptIn(ExperimentalMaterial3Api::class)

package it.albyrss.app

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.SkipNext
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

fun clock(seconds: Int): String =
    if (seconds >= 3600) "%d:%02d:%02d".format(seconds / 3600, seconds / 60 % 60, seconds % 60) else "%d:%02d".format(seconds / 60, seconds % 60)

/** Chiede il permesso di Android per le notifiche, solo quando serve. */
@Composable
fun rememberNotificationRequest(m: AppModel): () -> Unit {
    val ctx = LocalContext.current
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> if (!ok) m.message = m.str(R.string.notify_denied) }
    return { if (Build.VERSION.SDK_INT >= 33 && !Notifier.canNotify(ctx)) ask.launch(Manifest.permission.POST_NOTIFICATIONS) }
}

// ---------- Ascolto ----------

@Composable
fun MiniPlayer(m: AppModel, nav: Boolean = true) {
    val t = Audio.track ?: return
    val ctx = LocalContext.current
    val podcast = t.audio != null
    var drag by remember(t.id) { mutableStateOf<Float?>(null) }
    val p = LocalPalette.current
    Surface(color = p.deep, contentColor = androidx.compose.ui.graphics.Color.White) {
        Column(if (nav) Modifier.navigationBarsPadding() else Modifier) {
            if (!podcast) LinearProgressIndicator({ if (Audio.duration > 0) Audio.position.toFloat() / Audio.duration else 0f }, Modifier.fillMaxWidth(), color = p.accent, trackColor = p.deep, drawStopIndicator = {})
            Row(Modifier.fillMaxWidth().padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).clickable { m.openArticle(t.id) }.padding(vertical = 8.dp)) {
                    Text(t.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium)
                    val sub = Audio.error?.let { stringResource(it) } ?: if (podcast && Audio.duration > 0) "${clock(Audio.position / 1000)} / ${clock(Audio.duration / 1000)}" else t.source
                    Text(sub, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
                }
                TextButton(onClick = { m.changeSpeed() }) { Text(Audio.speed.toString().removeSuffix(".0") + "×", color = androidx.compose.ui.graphics.Color.White) }
                IconButton(onClick = { Audio.send(ctx, AudioService.TOGGLE) }) {
                    Icon(if (Audio.playing) Icons.Outlined.Pause else Icons.Outlined.PlayArrow, stringResource(if (Audio.playing) R.string.pause else R.string.play))
                }
                if (Audio.hasNext) IconButton(onClick = { Audio.send(ctx, AudioService.NEXT) }) { Icon(Icons.Outlined.SkipNext, stringResource(R.string.next)) }
                IconButton(onClick = { Audio.send(ctx, AudioService.STOP) }) { Icon(Icons.Outlined.Close, stringResource(R.string.close)) }
            }
            if (podcast && Audio.duration > 0) Slider(
                drag ?: Audio.position.toFloat(), { drag = it }, Modifier.padding(horizontal = 16.dp),
                valueRange = 0f..Audio.duration.toFloat(),
                colors = androidx.compose.material3.SliderDefaults.colors(thumbColor = p.accent, activeTrackColor = p.accent, inactiveTrackColor = androidx.compose.ui.graphics.Color.White.copy(alpha = 0.3f)),
                onValueChangeFinished = { drag?.let { Audio.send(ctx, AudioService.SEEK, it.toInt()) }; drag = null },
            )
        }
    }
}

// ---------- Filtri e avvisi ----------

@Composable
private fun scopeName(m: AppModel, r: Rule) = when {
    r.feedId != null -> m.feeds.find { it.id == r.feedId }?.title.orEmpty()
    r.folder != null -> r.folder
    else -> stringResource(R.string.rule_everywhere)
}

private fun label(a: RuleAction) = when (a) { RuleAction.HIDE -> R.string.rule_hide; RuleAction.NOTIFY -> R.string.rule_notify; RuleAction.STAR -> R.string.rule_star }

@Composable
fun RulesScreen(m: AppModel) = Page(m, R.string.rules) { pad ->
    var editing by remember { mutableStateOf<Rule?>(null) }
    LaunchedEffect(Unit) { m.loadRules() }
    LazyColumn(Modifier.padding(pad).fillMaxSize(), contentPadding = PaddingValues(bottom = 32.dp)) {
        item {
            Column(Modifier.padding(16.dp), Arrangement.spacedBy(12.dp)) {
                if (m.rules.isEmpty()) Text(stringResource(R.string.rules_empty), color = MaterialTheme.colorScheme.onSurfaceVariant)
                Button(onClick = { editing = Rule(0, "", true, null, null, RuleAction.HIDE) }, colors = brand()) { Text(stringResource(R.string.rule_new)) }
            }
            HorizontalDivider()
        }
        items(m.rules, key = { it.id }) { r ->
            Column(Modifier.fillMaxWidth().clickable { editing = r }.padding(horizontal = 16.dp, vertical = 12.dp)) {
                Text(r.words, fontWeight = FontWeight.Medium)
                Text(stringResource(label(r.action)) + " · " + scopeName(m, r), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            HorizontalDivider()
        }
        item {
            Toggle(R.string.duplicates, R.string.duplicates_body, m.hideDuplicates, m::changeHideDuplicates)
            Text(stringResource(R.string.rules_hidden, m.hidden.first, m.hidden.second), Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    editing?.let { RuleDialog(m, it) { editing = null } }
}

@Composable
private fun RuleDialog(m: AppModel, r: Rule, done: () -> Unit) {
    var d by remember { mutableStateOf(r) }
    var where by remember { mutableStateOf(false) }
    val ask = rememberNotificationRequest(m)
    AlertDialog(
        onDismissRequest = done,
        title = { Text(stringResource(if (r.id == 0L) R.string.rule_new else R.string.rule_edit)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(d.words, { d = d.copy(words = it) }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.rule_words)) })
                Row(Modifier.fillMaxWidth().clickable { d = d.copy(inText = !d.inText) }, verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.rule_in_text), Modifier.weight(1f)); Switch(d.inText, { d = d.copy(inText = it) })
                }
                Text(stringResource(R.string.rule_do), style = MaterialTheme.typography.titleSmall)
                for (a in RuleAction.entries) Row(Modifier.fillMaxWidth().clickable { d = d.copy(action = a); if (a == RuleAction.NOTIFY) ask() }.heightIn(min = 44.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                    RadioButton(d.action == a, null); Text(stringResource(label(a)))
                }
                if (d.action == RuleAction.NOTIFY) Text(stringResource(R.string.notify_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(stringResource(R.string.rule_where), style = MaterialTheme.typography.titleSmall)
                Box {
                    OutlinedButton(onClick = { where = true }) { Text(scopeName(m, d), maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    DropdownMenu(where, { where = false }) {
                        DropdownMenuItem({ Text(stringResource(R.string.rule_everywhere)) }, { d = d.copy(feedId = null, folder = null); where = false })
                        for (f in m.feeds.map { it.folder }.filter { it.isNotEmpty() }.distinct()) DropdownMenuItem({ Text(f, fontWeight = FontWeight.SemiBold) }, { d = d.copy(feedId = null, folder = f); where = false })
                        for (f in m.feeds.filter { !it.isReddit }) DropdownMenuItem({ Text(f.title, maxLines = 1, overflow = TextOverflow.Ellipsis) }, { d = d.copy(feedId = f.id, folder = null); where = false })
                    }
                }
            }
        },
        confirmButton = { TextButton(enabled = d.words.any(Char::isLetterOrDigit), onClick = { m.saveRule(d.copy(words = d.words.trim())); done() }) { Text(stringResource(R.string.save)) } },
        dismissButton = {
            if (r.id != 0L) TextButton(onClick = { m.deleteRule(r.id); done() }) { Text(stringResource(R.string.delete), color = MaterialTheme.colorScheme.error) }
            else TextButton(onClick = done) { Text(stringResource(R.string.cancel)) }
        },
    )
}

// ---------- Evidenziazioni e note ----------

@Composable
fun HighlightsScreen(m: AppModel) = Page(m, R.string.highlights) { pad ->
    val ctx = LocalContext.current
    var editing by remember { mutableStateOf<Note?>(null) }
    LaunchedEffect(Unit) { m.loadNotes() }
    LazyColumn(Modifier.padding(pad).fillMaxSize(), contentPadding = PaddingValues(bottom = 32.dp)) {
        if (m.notes.isEmpty()) item { Text(stringResource(R.string.highlights_empty), Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant) }
        for ((id, list) in m.notes.groupBy { it.itemId }) item(key = id) {
            val first = list.first()
            Column(Modifier.fillMaxWidth().padding(vertical = 12.dp)) {
                Column(Modifier.fillMaxWidth().clickable { m.openArticle(id) }.padding(horizontal = 16.dp, vertical = 4.dp)) {
                    Text(first.articleTitle, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(first.feedTitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                for (n in list) Surface(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp).clickable { editing = n },
                    color = MaterialTheme.colorScheme.tertiaryContainer, contentColor = MaterialTheme.colorScheme.onTertiaryContainer, shape = MaterialTheme.shapes.small,
                ) {
                    Column(Modifier.padding(12.dp), Arrangement.spacedBy(6.dp)) {
                        if (n.quote.isNotEmpty()) Text(n.quote)
                        if (n.note.isNotEmpty()) Text(n.note, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                    }
                }
                TextButton(onClick = {
                    share(ctx, first.articleTitle, first.articleTitle + "\n" + first.link + "\n\n" + list.joinToString("\n\n") { n -> listOf(n.quote.takeIf { it.isNotEmpty() }?.let { "“$it”" }, n.note.takeIf { it.isNotEmpty() }).filterNotNull().joinToString("\n") })
                }, Modifier.padding(horizontal = 4.dp)) { Text(stringResource(R.string.share)) }
            }
            HorizontalDivider()
        }
    }
    editing?.let { n -> NoteDialog(n, { m.changeNote(n.id, it) }, { m.deleteNote(n.id) }) { editing = null } }
}
