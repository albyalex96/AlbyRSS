@file:OptIn(ExperimentalMaterial3Api::class)

package it.albyrss.app

import android.graphics.Color as AColor
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.CleaningServices
import androidx.compose.material.icons.outlined.DownloadDone
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.FilterAlt
import androidx.compose.material.icons.outlined.FormatSize
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.WbTwilight
import androidx.compose.material.icons.outlined.Widgets
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.animation.core.animateFloatAsState
import coil.imageLoader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private enum class Sheet { COLOR, TEXT, READY, SYNC, BACKUP, BRIEFING, SPACE }

@Composable
fun SettingsScreen(m: AppModel) = Page(m, R.string.settings) { pad ->
    val p = LocalPalette.current
    val ctx = LocalContext.current
    var sheet by remember { mutableStateOf<Sheet?>(null) }
    LaunchedEffect(Unit) { Gecko.runtime(ctx); m.loadRules() }
    val active = Gecko.extensions.count { it.metaData.enabled }
    Column(Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 14.dp, end = 14.dp, top = 4.dp, bottom = 28.dp), Arrangement.spacedBy(12.dp)) {
        Surface({ m.changeUseExtensions(!m.useExtensions) }, Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp), color = p.deep, contentColor = Color.White) {
            Row(Modifier.padding(18.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.use_ext), style = MaterialTheme.typography.titleLarge)
                    Text(stringResource(R.string.ext_active, active), style = MaterialTheme.typography.bodyMedium, color = Color.White.copy(alpha = 0.85f))
                }
                Switch(m.useExtensions, m::changeUseExtensions, colors = SwitchDefaults.colors(checkedTrackColor = p.accent, checkedThumbColor = p.onAccent))
            }
        }
        val themeName = stringResource(listOf(R.string.theme_system, R.string.theme_light, R.string.theme_dark)[m.theme.coerceIn(0, 2)])
        SettingTile(Icons.Outlined.Palette, stringResource(R.string.color_theme), themeName, p.accent, p.onAccent, Modifier.fillMaxWidth()) { sheet = Sheet.COLOR }
        val ready = if (m.prefetch == PrefetchMode.OFF) stringResource(R.string.prefetch_off) else "${m.prefetchCount}, " + stringResource(if (m.prefetch == PrefetchMode.WIFI) R.string.prefetch_wifi_short else R.string.prefetch_always_short)
        Pair2({ SettingTile(Icons.Outlined.FormatSize, stringResource(R.string.text), "${m.textSize}, " + stringResource(if (m.serif) R.string.with_serif else R.string.without_serif), p.tiles[0], p.ink, it) { sheet = Sheet.TEXT } },
            { SettingTile(Icons.Outlined.DownloadDone, stringResource(R.string.ready_ahead), ready, p.tiles[1], p.ink, it) { sheet = Sheet.READY } })
        Pair2({ SettingTile(Icons.Outlined.Sync, stringResource(R.string.updates), stringResource(syncLabel(m.syncMinutes)), p.tiles[2], p.ink, it) { sheet = Sheet.SYNC } },
            { SettingTile(Icons.Outlined.WbTwilight, stringResource(R.string.briefing), if (m.briefing) time(ctx, m.briefingAt) else stringResource(R.string.off), p.tiles[3], p.ink, it) { sheet = Sheet.BRIEFING } })
        Pair2({ SettingTile(Icons.Outlined.FilterAlt, stringResource(R.string.rules), stringResource(R.string.rules_count, m.rules.size), p.tiles[0], p.ink, it) { m.open(Screen.Rules) } },
            { SettingTile(Icons.Outlined.Extension, stringResource(R.string.extensions), stringResource(R.string.manage), p.tiles[1], p.ink, it) { m.open(Screen.Extensions()) } })
        Pair2({ SettingTile(Icons.Outlined.Archive, stringResource(R.string.backup), stringResource(R.string.backup_sub), p.card, p.ink, it) { sheet = Sheet.BACKUP } },
            { SettingTile(Icons.Outlined.Widgets, stringResource(R.string.widget), stringResource(R.string.widget_add), p.card, p.ink, it) { pinWidget(ctx) { m.message = m.str(R.string.widget_manual) } } })
        val update = Updater.release
        Pair2({ SettingTile(Icons.Outlined.CleaningServices, stringResource(R.string.space), if (m.keepUnread == 0) stringResource(R.string.keep_all) else stringResource(R.string.keep_days, m.keepUnread), p.card, p.ink, it) { sheet = Sheet.SPACE } },
            { SettingTile(Icons.Outlined.SystemUpdate, stringResource(R.string.app_version), if (update != null) stringResource(R.string.update_available, update.version) else stringResource(R.string.version_n, Updater.version(ctx)),
            if (update != null) p.accent else p.card, if (update != null) p.onAccent else p.ink, it) { Updater.open = true; Updater.check(ctx, true) } })
    }
    sheet?.let { s ->
        ModalBottomSheet({ sheet = null }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, bottom = 28.dp), Arrangement.spacedBy(14.dp)) {
                when (s) {
                    Sheet.COLOR -> ColorSheet(m)
                    Sheet.TEXT -> TextSheet(m)
                    Sheet.READY -> {
                        SheetTitle(R.string.prefetch); Note(R.string.prefetch_body)
                        Options(listOf(PrefetchMode.OFF to R.string.prefetch_off, PrefetchMode.WIFI to R.string.prefetch_wifi, PrefetchMode.ALWAYS to R.string.prefetch_always), m.prefetch, m::changePrefetch)
                        if (m.prefetch != PrefetchMode.OFF) {
                            Text(stringResource(R.string.prefetch_count), style = MaterialTheme.typography.titleMedium)
                            Segments(listOf(10, 20, 50, 100).map { it to "$it" }, m.prefetchCount, m::changePrefetchCount)
                        }
                    }
                    Sheet.SYNC -> {
                        SheetTitle(R.string.sync_every); Note(R.string.notify_note)
                        Options(listOf(0, 15, 60, 180, 720).map { it to syncLabel(it) }, m.syncMinutes, m::changeSync)
                    }
                    Sheet.BRIEFING -> BriefingSheet(m)
                    Sheet.SPACE -> SpaceSheet(m)
                    Sheet.BACKUP -> BackupSheet(m) { sheet = null }
                }
            }
        }
    }
}

private fun syncLabel(minutes: Int) = when (minutes) { 0 -> R.string.sync_never; 15 -> R.string.sync_15; 60 -> R.string.sync_1; 720 -> R.string.sync_12; else -> R.string.sync_3 }

@Composable
private fun Pair2(a: @Composable (Modifier) -> Unit, b: @Composable (Modifier) -> Unit) =
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Max), Arrangement.spacedBy(12.dp)) { a(Modifier.weight(1f).fillMaxHeight()); b(Modifier.weight(1f).fillMaxHeight()) }

@Composable
private fun SettingTile(icon: ImageVector, title: String, value: String, color: Color, ink: Color, modifier: Modifier, onClick: () -> Unit) {
    Surface(onClick, modifier.heightIn(min = 126.dp), shape = RoundedCornerShape(24.dp), color = color, contentColor = ink) {
        Column(Modifier.padding(16.dp), Arrangement.SpaceBetween) {
            Icon(icon, null, Modifier.size(26.dp))
            Column(Modifier.padding(top = 18.dp)) {
                Text(title, style = MaterialTheme.typography.titleLarge.copy(fontSize = 20.sp, lineHeight = 23.sp))
                Text(value, Modifier.padding(top = 3.dp), style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@Composable private fun SheetTitle(t: Int) = Text(stringResource(t), style = MaterialTheme.typography.headlineSmall)
@Composable private fun Note(t: Int) = Text(stringResource(t), style = MaterialTheme.typography.bodyMedium, color = LocalPalette.current.soft)

@Composable
private fun <T> Options(options: List<Pair<T, Int>>, value: T, set: (T) -> Unit) = Column {
    for ((v, label) in options) Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable { set(v) }.heightIn(min = 50.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        RadioButton(v == value, null); Text(stringResource(label), style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
fun <T> Segments(options: List<Pair<T, String>>, value: T, set: (T) -> Unit) {
    val p = LocalPalette.current
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(p.raised).padding(4.dp), Arrangement.spacedBy(4.dp)) {
        for ((v, label) in options) {
            val on = v == value
            Box(Modifier.weight(1f).height(46.dp).clip(RoundedCornerShape(16.dp)).background(if (on) p.accent else Color.Transparent).selectable(on) { set(v) }, Alignment.Center) {
                Text(label, style = MaterialTheme.typography.labelLarge, color = if (on) p.onAccent else p.ink, maxLines = 1)
            }
        }
    }
}

private fun Modifier.selectable(on: Boolean, onClick: () -> Unit) = this.clickable(onClick = onClick).semantics { this[androidx.compose.ui.semantics.SemanticsProperties.Selected] = on }

// ---------- Colore ----------

private val PRESETS = listOf(0xFFFF7A59, 0xFFE5383B, 0xFFE0479E, 0xFF8B5CF6, 0xFF2F6BFF, 0xFF00A6C7, 0xFF1FA971, 0xFF9BCB1E, 0xFFFFC21A, 0xFF6B7280).map { it.toInt() }

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ColorSheet(m: AppModel) {
    val p = LocalPalette.current
    SheetTitle(R.string.color_theme)
    Segments(listOf(0 to stringResource(R.string.theme_system_short), 1 to stringResource(R.string.theme_light), 2 to stringResource(R.string.theme_dark)), m.theme, m::changeTheme)
    // Tinta, saturazione e luminosità vivono qui: ricavarle dal colore perderebbe la tinta nei grigi.
    var hsv by remember { mutableStateOf(FloatArray(3).also { AColor.colorToHSV(m.accent, it) }) }
    fun choose(h: Float, s: Float, v: Float) { hsv = floatArrayOf(h, s, v); m.changeAccent(AColor.HSVToColor(hsv)) }
    fun choose(c: Int) { hsv = FloatArray(3).also { AColor.colorToHSV(c, it) }; m.changeAccent(c) }

    FlowRow(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Arrangement.spacedBy(12.dp), maxItemsInEachRow = 5) {
        for (c in PRESETS) {
            val name = "#%06X".format(c and 0xFFFFFF)
            Box(Modifier.size(52.dp).clip(RoundedCornerShape(18.dp)).background(Color(c)).clickable { choose(c) }.semantics { contentDescription = name }, Alignment.Center) {
                if (c == m.accent) Icon(Icons.Outlined.Check, null, tint = Color(onColor(c, 0xFF120E24.toInt())))
            }
        }
    }
    val hue = Color(AColor.HSVToColor(floatArrayOf(hsv[0], 1f, 1f)))
    Track(Modifier.fillMaxWidth().height(180.dp), stringResource(R.string.color_shade), Offset(hsv[1], 1 - hsv[2]), Color(m.accent), { x, y -> choose(hsv[0], x, 1 - y) }) {
        Box(Modifier.matchParentSize().clip(RoundedCornerShape(20.dp)).background(Brush.horizontalGradient(listOf(Color.White, hue))).background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black))))
    }
    Track(Modifier.fillMaxWidth().height(44.dp), stringResource(R.string.color_hue), Offset(hsv[0] / 360f, 0.5f), hue, { x, _ -> choose(x * 359.9f, hsv[1], hsv[2]) }) {
        Box(Modifier.matchParentSize().padding(vertical = 8.dp).clip(RoundedCornerShape(14.dp)).background(Brush.horizontalGradient((0..6).map { Color(AColor.HSVToColor(floatArrayOf(it * 60f % 360, 1f, 1f))) })))
    }
    var hex by remember(m.accent) { mutableStateOf("%06X".format(m.accent and 0xFFFFFF)) }
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        OutlinedTextField(hex, { t ->
            hex = t.removePrefix("#").filter { it in '0'..'9' || it.uppercaseChar() in 'A'..'F' }.take(6).uppercase()
            if (hex.length == 6) choose((0xFF000000 or hex.toLong(16)).toInt())
        }, Modifier.weight(1f), label = { Text(stringResource(R.string.color_code)) }, prefix = { Text("#") }, singleLine = true, shape = RoundedCornerShape(16.dp))
        TextButton({ choose(DEFAULT_ACCENT) }, enabled = m.accent != DEFAULT_ACCENT) { Text(stringResource(R.string.color_reset)) }
    }
    Text(stringResource(R.string.color_note), style = MaterialTheme.typography.bodySmall, color = p.soft)
}

/** Superficie su cui trascinare un cursore; restituisce la posizione tra 0 e 1. */
@Composable
private fun Track(modifier: Modifier, label: String, at: Offset, color: Color, move: (Float, Float) -> Unit, back: @Composable BoxScope.() -> Unit) {
    val current by rememberUpdatedState(move)
    BoxWithConstraints(modifier.semantics { contentDescription = label }.pointerInput(Unit) {
        fun send(o: Offset) = current((o.x / size.width).coerceIn(0f, 1f), (o.y / size.height).coerceIn(0f, 1f))
        awaitEachGesture {
            val down = awaitFirstDown()
            down.consume(); send(down.position)
            drag(down.id) { it.consume(); send(it.position) }
        }
    }) {
        back()
        val d = 34.dp
        Box(Modifier.offset((maxWidth - d) * at.x, (maxHeight - d) * at.y).size(d).clip(CircleShape).background(Color.White).padding(4.dp).clip(CircleShape).background(color))
    }
}

// ---------- Testo e copia ----------

@Composable
private fun TextSheet(m: AppModel) {
    val p = LocalPalette.current
    SheetTitle(R.string.text)
    Surface(Modifier.fillMaxWidth(), RoundedCornerShape(20.dp), MaterialTheme.colorScheme.background) {
        Text(stringResource(R.string.text_sample), Modifier.padding(18.dp), fontSize = m.textSize.sp, lineHeight = (m.textSize * 1.55f).sp, fontFamily = if (m.serif) FontFamily.Serif else Sans, color = p.ink)
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Text("A", fontSize = 15.sp); Slider(m.textSize.toFloat(), { m.changeTextSize(Math.round(it)) }, Modifier.weight(1f).semantics { }, valueRange = 14f..26f, steps = 11); Text("A", fontSize = 26.sp)
    }
    Segments(listOf(false to stringResource(R.string.without_serif_long), true to stringResource(R.string.with_serif_long)), m.serif, m::changeSerif)
}

private fun time(ctx: android.content.Context, minutes: Int): String =
    android.text.format.DateFormat.getTimeFormat(ctx).format(java.util.Calendar.getInstance().apply { set(java.util.Calendar.HOUR_OF_DAY, minutes / 60); set(java.util.Calendar.MINUTE, minutes % 60) }.time)

private fun pinWidget(ctx: android.content.Context, manual: () -> Unit) {
    val w = android.appwidget.AppWidgetManager.getInstance(ctx)
    if (!w.isRequestPinAppWidgetSupported || !w.requestPinAppWidget(android.content.ComponentName(ctx, Widget::class.java), null, null)) manual()
}

@Composable
private fun BriefingSheet(m: AppModel) {
    val ctx = LocalContext.current; val ask = rememberNotificationRequest(m)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(R.string.briefing), Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall)
        Switch(m.briefing, { m.changeBriefing(it); if (it) ask() })
    }
    Note(R.string.briefing_body)
    OutlinedButton({
        android.app.TimePickerDialog(ctx, { _, h, min -> m.changeBriefing(true, h * 60 + min); ask() }, m.briefingAt / 60, m.briefingAt % 60, android.text.format.DateFormat.is24HourFormat(ctx)).show()
    }, Modifier.fillMaxWidth().height(54.dp)) { Icon(Icons.Outlined.Schedule, null); Spacer(Modifier.width(10.dp)); Text(time(ctx, m.briefingAt)) }
    TextButton({ ask(); m.tryBriefing() }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.briefing_try)) }
}

/** Quanto occupano le cose salvate e quando si cancellano da sole. */
@OptIn(coil.annotation.ExperimentalCoilApi::class)
@Composable
private fun SpaceSheet(m: AppModel) {
    val ctx = LocalContext.current; val p = LocalPalette.current; val scope = rememberCoroutineScope()
    var sizes by remember { mutableStateOf<List<Long>?>(null) }
    var busy by remember { mutableStateOf<Int?>(null) }
    suspend fun measure() { sizes = withContext(Dispatchers.IO) {
        listOf(listOf("", "-wal").sumOf { java.io.File(ctx.getDatabasePath("albyrss.db").path + it).length() },
            ctx.imageLoader.diskCache?.size ?: 0L, Downloads.dir(ctx).listFiles().orEmpty().sumOf { it.length() })
    } }
    LaunchedEffect(Unit) { measure() }
    SheetTitle(R.string.space)
    Text(stringResource(R.string.keep_title), style = MaterialTheme.typography.titleMedium)
    Segments(listOf(7 to "7", 30 to "30", 90 to "90", 0 to stringResource(R.string.keep_never)), m.keepUnread, m::changeKeepUnread)
    Note(R.string.keep_body)
    Text(stringResource(R.string.space_used), Modifier.padding(top = 6.dp), style = MaterialTheme.typography.titleMedium)
    val rows: List<Triple<Int, Int, () -> Unit>> = listOf(
        Triple(R.string.space_articles, R.string.space_articles_body) { m.store.dropTexts() },
        Triple(R.string.space_images, R.string.space_images_body) { ctx.imageLoader.diskCache?.clear() },
        Triple(R.string.space_podcasts, R.string.space_podcasts_body) { m.store.fileMap().keys.forEach { Downloads.remove(ctx, it) } })
    val most = (sizes?.max() ?: 0L).coerceAtLeast(1L)
    rows.forEachIndexed { i, (name, body, empty) ->
        val size = sizes?.get(i) ?: 0L
        val part by animateFloatAsState(size.toFloat() / most, label = "spazio")
        Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(name), style = MaterialTheme.typography.bodyLarge)
                    Text((if (sizes == null) "" else android.text.format.Formatter.formatShortFileSize(ctx, size) + " · ") + stringResource(body), style = MaterialTheme.typography.bodySmall, color = p.soft)
                }
                TextButton({ busy = i; scope.launch { withContext(Dispatchers.IO) { runCatching { empty() } }; measure(); busy = null } }, enabled = busy == null && size > 0) { Text(stringResource(R.string.space_empty)) }
            }
            LinearProgressIndicator({ part }, Modifier.fillMaxWidth().height(8.dp), p.accent, p.raised, drawStopIndicator = {})
        }
    }
}

@Composable
private fun BackupSheet(m: AppModel, done: () -> Unit) {
    val restore = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u -> if (u != null) { m.restore(u); done() } }
    val full = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { u -> if (u != null) { m.exportBackup(u); done() } }
    val opml = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/xml")) { u -> if (u != null) { m.exportOpml(u); done() } }
    SheetTitle(R.string.backup); Note(R.string.backup_body)
    Button({ full.launch("albyrss-backup.json") }, Modifier.fillMaxWidth().height(54.dp), colors = brand()) { Icon(Icons.Outlined.Save, null); Spacer(Modifier.width(10.dp)); Text(stringResource(R.string.backup_save)) }
    OutlinedButton({ restore.launch(arrayOf("*/*")) }, Modifier.fillMaxWidth().height(54.dp)) { Icon(Icons.Outlined.Restore, null); Spacer(Modifier.width(10.dp)); Text(stringResource(R.string.backup_restore)) }
    TextButton({ opml.launch("albyrss.opml") }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.opml_export)) }
}
