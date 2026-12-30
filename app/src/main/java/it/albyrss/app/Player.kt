@file:OptIn(ExperimentalMaterial3Api::class)

package it.albyrss.app

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Article
import androidx.compose.material.icons.outlined.Bedtime
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.FastForward
import androidx.compose.material.icons.outlined.FastRewind
import androidx.compose.material.icons.outlined.Headphones
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.SkipNext
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import kotlinx.coroutines.delay

@Composable
private fun PlayIcon(size: androidx.compose.ui.unit.Dp) = AnimatedContent(Audio.playing, label = "play") {
    Icon(if (it) Icons.Outlined.Pause else Icons.Outlined.PlayArrow, stringResource(if (it) R.string.pause else R.string.play), Modifier.size(size))
}

@Composable
fun MiniPlayer(m: AppModel, nav: Boolean = true) {
    val t = Audio.track ?: return
    val ctx = LocalContext.current; val p = LocalPalette.current
    var open by remember { mutableStateOf(false) }
    Surface(color = p.deep, contentColor = Color.White) {
        Column(if (nav) Modifier.navigationBarsPadding() else Modifier) {
            val f = if (Audio.duration > 0) Audio.position.toFloat() / Audio.duration else 0f
            LinearProgressIndicator({ f }, Modifier.fillMaxWidth(), p.accent, p.deep, drawStopIndicator = {})
            Row(Modifier.fillMaxWidth().clickable { open = true }.padding(start = 16.dp, end = 4.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                Equalizer(Audio.playing, color = p.accent)
                Column(Modifier.weight(1f).padding(vertical = 9.dp)) {
                    Text(t.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium)
                    Text(Audio.error?.let { stringResource(it) } ?: t.source, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
                }
                Row {
                    IconButton({ Audio.send(ctx, AudioService.TOGGLE) }) { PlayIcon(26.dp) }
                    if (Audio.hasNext) IconButton({ Audio.send(ctx, AudioService.NEXT) }) { Icon(Icons.Outlined.SkipNext, stringResource(R.string.next)) }
                    IconButton({ Audio.send(ctx, AudioService.STOP) }) { Icon(Icons.Outlined.Close, stringResource(R.string.close)) }
                }
            }
        }
    }
    if (open) ModalBottomSheet({ open = false }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) { FullPlayer(m, t) { open = false } }
}

@Composable
private fun FullPlayer(m: AppModel, t: Track, close: () -> Unit) {
    val ctx = LocalContext.current; val p = LocalPalette.current
    val podcast = t.audio != null
    var drag by remember(t.id) { mutableStateOf<Float?>(null) }
    Column(Modifier.fillMaxWidth().padding(start = 22.dp, end = 22.dp, bottom = 24.dp), Arrangement.spacedBy(14.dp), Alignment.CenterHorizontally) {
        // La copertina si avvicina quando si ascolta e arretra in pausa.
        val zoom by animateFloatAsState(if (Audio.playing) 1f else 0.88f, label = "copertina")
        Box(Modifier.size(220.dp).scale(zoom).clip(RoundedCornerShape(36.dp)).background(p.accent), Alignment.Center) {
            Icon(if (podcast) Icons.Outlined.Mic else Icons.Outlined.Headphones, null, Modifier.size(72.dp), p.onAccent)
            if (t.image != null) AsyncImage(t.image, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        }
        Text(t.title, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center, maxLines = 3, overflow = TextOverflow.Ellipsis)
        Text(Audio.error?.let { stringResource(it) } ?: t.source, color = p.soft, textAlign = TextAlign.Center)
        if (Audio.duration > 0) Column(Modifier.fillMaxWidth()) {
            val at = drag ?: Audio.position.toFloat().coerceIn(0f, Audio.duration.toFloat())
            Slider(at, { drag = it }, valueRange = 0f..Audio.duration.toFloat(), onValueChangeFinished = { drag?.let { Audio.send(ctx, AudioService.SEEK, it.toInt()) }; drag = null },
                colors = SliderDefaults.colors(thumbColor = p.accent, activeTrackColor = p.accent, inactiveTrackColor = p.raised))
            Row {
                Text(if (podcast) clock(at.toInt() / 1000) else stringResource(R.string.passage, at.toInt() + 1, Audio.duration), Modifier.weight(1f), style = MaterialTheme.typography.labelLarge, color = p.soft)
                if (podcast) Text("−" + clock((Audio.duration - at.toInt()).coerceAtLeast(0) / 1000), style = MaterialTheme.typography.labelLarge, color = p.soft)
            }
        }
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceEvenly, Alignment.CenterVertically) {
            TextButton({ m.changeSpeed() }) { Text(Audio.speed.toString().removeSuffix(".0") + "×", style = MaterialTheme.typography.titleMedium) }
            IconButton({ Audio.send(ctx, AudioService.SKIP, -1) }, Modifier.size(56.dp)) { Icon(Icons.Outlined.FastRewind, stringResource(R.string.skip_back), Modifier.size(32.dp)) }
            Surface({ Audio.send(ctx, AudioService.TOGGLE) }, Modifier.size(76.dp), shape = CircleShape, color = p.accent, contentColor = p.onAccent) { Box(contentAlignment = Alignment.Center) { PlayIcon(40.dp) } }
            IconButton({ Audio.send(ctx, AudioService.SKIP, 1) }, Modifier.size(56.dp)) { Icon(Icons.Outlined.FastForward, stringResource(R.string.skip_forward), Modifier.size(32.dp)) }
            IconButton({ Audio.send(ctx, AudioService.NEXT) }, enabled = Audio.hasNext) { Icon(Icons.Outlined.SkipNext, stringResource(R.string.next)) }
        }
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
            SleepTimer()
            AssistChip({ close(); m.openArticle(t.id) }, { Text(stringResource(R.string.open_article)) }, leadingIcon = { Icon(Icons.Outlined.Article, null, Modifier.size(18.dp)) })
            if (podcast) m.articles.find { it.id == t.id }?.let { DownloadButton(it) }
        }
    }
}

@Composable
private fun SleepTimer() {
    var menu by remember { mutableStateOf(false) }
    val now by produceState(System.currentTimeMillis()) { while (true) { delay(5_000); value = System.currentTimeMillis() } }
    val at = Audio.sleepAt
    Box {
        FilterChip(at != null, { menu = true }, {
            Text(when (at) { null -> stringResource(R.string.sleep_timer); Audio.END -> stringResource(R.string.sleep_end); else -> stringResource(R.string.sleep_left, ((at - now) / 60_000 + 1).coerceAtLeast(1).toInt()) })
        }, leadingIcon = { Icon(Icons.Outlined.Bedtime, null, Modifier.size(18.dp)) })
        DropdownMenu(menu, { menu = false }) {
            for (n in listOf(15, 30, 45, 60)) DropdownMenuItem({ Text(stringResource(R.string.sleep_minutes, n)) }, { Audio.sleepAt = System.currentTimeMillis() + n * 60_000L; menu = false })
            DropdownMenuItem({ Text(stringResource(R.string.sleep_end)) }, { Audio.sleepAt = Audio.END; menu = false })
            if (at != null) DropdownMenuItem({ Text(stringResource(R.string.sleep_off)) }, { Audio.sleepAt = null; menu = false })
        }
    }
}
