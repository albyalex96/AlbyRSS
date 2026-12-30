package it.albyrss.app

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Article
import androidx.compose.material.icons.outlined.Bedtime
import androidx.compose.material.icons.outlined.Bookmark
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material.icons.outlined.LocalCafe
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.SmartDisplay
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material.icons.outlined.Tag
import androidx.compose.material.icons.outlined.WbSunny
import androidx.compose.material.icons.outlined.WbTwilight
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.util.Calendar
import kotlin.math.abs
import kotlin.math.roundToInt

/*
 * Ogni movimento qui racconta uno stato: cosa suona, quanto manca, cosa succede se si
 * lascia il dito. Compose li spegne da solo se in Android sono disattivate le animazioni.
 */

/** Barre che si muovono solo mentre qualcosa sta davvero suonando. */
@Composable
fun Equalizer(playing: Boolean, modifier: Modifier = Modifier, color: Color = LocalContentColor.current) {
    val label = stringResource(if (playing) R.string.playing_now else R.string.paused)
    val bars = if (playing) {
        val t = rememberInfiniteTransition(label = "suono")
        listOf(420, 560, 480).mapIndexed { i, ms -> t.animateFloat(0.25f + i * 0.1f, 1f - i * 0.08f, infiniteRepeatable(tween(ms, easing = FastOutSlowInEasing), RepeatMode.Reverse), "barra$i") }
    } else listOf(0.35f, 0.5f, 0.35f).map { remember(it) { mutableFloatStateOf(it) } }
    Canvas(modifier.size(18.dp).semantics { contentDescription = label }) {
        val w = size.width / 5
        bars.forEachIndexed { i, b -> val h = size.height * b.value; drawRoundRect(color, Offset(w * 2 * i, size.height - h), Size(w, h), CornerRadius(w / 2)) }
    }
}

/** La stella "salta" quando si salva, non quando la si vede già accesa. */
@Composable
fun StarIcon(on: Boolean, modifier: Modifier = Modifier, tint: Color = LocalContentColor.current) {
    val s = remember { Animatable(1f) }
    var before by remember { mutableStateOf(on) }
    LaunchedEffect(on) {
        if (on && !before) { s.animateTo(1.45f, tween(110)); s.animateTo(1f, spring(Spring.DampingRatioMediumBouncy, Spring.StiffnessMedium)) }
        before = on
    }
    Icon(if (on) Icons.Outlined.Star else Icons.Outlined.StarBorder, null, modifier.scale(s.value), tint)
}

/** Sole, tramonto o luna secondo l'ora: sorge una volta sola all'apertura. */
@Composable
fun DayIcon(modifier: Modifier = Modifier) {
    val hour = remember { Calendar.getInstance().get(Calendar.HOUR_OF_DAY) }
    val icon = when (hour) { in 5..12 -> Icons.Outlined.WbSunny; in 13..17 -> Icons.Outlined.WbTwilight; else -> Icons.Outlined.Bedtime }
    var risen by rememberSaveable { mutableStateOf(false) }
    val t = remember { Animatable(if (risen) 1f else 0f) }
    LaunchedEffect(Unit) { t.animateTo(1f, tween(900, easing = FastOutSlowInEasing)); risen = true }
    Icon(icon, null, modifier.offset(y = 26.dp * (1 - t.value)).rotate(-70f * (1 - t.value)), LocalPalette.current.accent.copy(alpha = t.value))
}

/** Numero che scorre quando cambia: si nota che un articolo è stato tolto dal conto. */
@Composable
fun RollingText(text: String, style: TextStyle, color: Color, modifier: Modifier = Modifier) {
    AnimatedContent(text, modifier, transitionSpec = { (slideInVertically { it / 2 } + fadeIn()) togetherWith (slideOutVertically { -it / 2 } + fadeOut()) }, label = "conto") { Text(it, style = style, color = color) }
}

/** La tessera dell'estensione scende sulla pagina e lascia dietro di sé il testo ripulito. */
@Composable
fun ReadingPage(withExtensions: Boolean, modifier: Modifier = Modifier) {
    val p = LocalPalette.current
    val t by rememberInfiniteTransition(label = "lettura").animateFloat(0f, 1f, infiniteRepeatable(tween(2400, easing = LinearEasing), RepeatMode.Restart), "riga")
    val widths = listOf(1f, 0.94f, 0.98f, 0.6f, 1f, 0.9f, 0.72f)
    BoxWithConstraints(modifier.fillMaxWidth().height(196.dp)) {
        Canvas(Modifier.fillMaxSize()) {
            val step = size.height / widths.size; val h = 12.dp.toPx()
            widths.forEachIndexed { i, w ->
                val done = ((t * (widths.size + 1)) - i).coerceIn(0f, 1f)
                val y = step * i + (step - h) / 2
                drawRoundRect(p.raised, Offset(0f, y), Size(size.width * w, h), CornerRadius(h / 2))
                if (done > 0) drawRoundRect(p.accent.copy(alpha = 0.85f), Offset(0f, y), Size(size.width * w * done, h), CornerRadius(h / 2))
            }
        }
        val rows = widths.size; val pos = (t * (rows + 1)).coerceAtMost(rows - 0.01f); val row = pos.toInt()
        Box(
            Modifier.offset((maxWidth - 40.dp) * (widths[row] * (pos - row)).coerceIn(0f, 1f), (maxHeight / rows) * row - 6.dp).size(40.dp).clip(RoundedCornerShape(14.dp)).background(p.deep),
            Alignment.Center,
        ) { Icon(if (withExtensions) Icons.Outlined.Extension else Icons.Outlined.Article, null, Modifier.size(22.dp), Color.White) }
    }
}

/** Hai letto tutto: una tazza che fuma. Negli altri casi l'icona di ciò che manca. */
@Composable
fun EmptyArt(icon: ImageVector?) {
    val p = LocalPalette.current
    Box(Modifier.size(112.dp).clip(RoundedCornerShape(36.dp)).background(p.tiles[2]), Alignment.Center) {
        if (icon != null) { Icon(icon, null, Modifier.size(52.dp), p.ink); return@Box }
        val t by rememberInfiniteTransition(label = "vapore").animateFloat(0f, 1f, infiniteRepeatable(tween(2600, easing = LinearEasing)), "vapore")
        Canvas(Modifier.size(52.dp, 26.dp).offset(y = (-34).dp)) {
            for (i in 0..2) {
                val f = (t + i / 3f) % 1f; val x = size.width * (0.25f + i * 0.2f); val y = size.height * (1 - f)
                val path = Path().apply { moveTo(x, y); quadraticTo(x + 7, y - 7, x, y - 14); quadraticTo(x - 7, y - 21, x, y - 28) }
                drawPath(path, p.ink.copy(alpha = 0.55f * (1 - abs(2 * f - 1))), style = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round))
            }
        }
        Icon(Icons.Outlined.LocalCafe, null, Modifier.size(56.dp).offset(y = 10.dp), p.ink)
    }
}

/** Di che cosa si tratta, quando non è un normale articolo di giornale. */
@Composable
fun KindIcon(kind: SourceKind, modifier: Modifier = Modifier) {
    val (icon, label) = when (kind) {
        SourceKind.NEWS -> return
        SourceKind.VIDEO -> Icons.Outlined.SmartDisplay to R.string.kind_video
        SourceKind.PODCAST -> Icons.Outlined.Mic to R.string.kind_podcast
        SourceKind.TOPIC -> Icons.Outlined.Tag to R.string.kind_topic
        SourceKind.SOCIAL -> Icons.Outlined.Forum to R.string.kind_social
        SourceKind.SAVED -> Icons.Outlined.Bookmark to R.string.saved_links
    }
    Icon(icon, stringResource(label), modifier.size(16.dp))
}

/** Scarica → anello che si riempie → elimina. */
@Composable
fun DownloadButton(a: Article, size: Dp = 40.dp) {
    val url = a.audio ?: return
    val ctx = LocalContext.current; val scope = rememberCoroutineScope()
    val at = Downloads.progress[a.id]
    IconButton({
        when { at != null -> Downloads.cancel(ctx, a.id); a.file != null -> scope.launch(Dispatchers.IO) { Downloads.remove(ctx, a.id) }; else -> Downloads.start(ctx, a.id, url) }
    }, Modifier.size(size)) {
        when {
            at != null -> Box(contentAlignment = Alignment.Center) {
                val f by animateFloatAsState(at.coerceAtLeast(0f), label = "scarico")
                if (at < 0) CircularProgressIndicator(Modifier.size(26.dp), LocalContentColor.current, 2.5.dp)
                else CircularProgressIndicator({ f }, Modifier.size(26.dp), LocalContentColor.current, 2.5.dp, LocalContentColor.current.copy(alpha = 0.25f))
                Icon(Icons.Outlined.Close, stringResource(R.string.cancel), Modifier.size(14.dp))
            }
            a.file != null -> Icon(Icons.Outlined.DeleteOutline, stringResource(R.string.download_delete), Modifier.size(22.dp))
            else -> Icon(Icons.Outlined.Download, stringResource(R.string.download), Modifier.size(22.dp))
        }
    }
}

class SwipeAction(val icon: ImageVector, val label: String, val color: Color, val ink: Color, val run: () -> Unit)

/** Scorrimento laterale: l'icona cresce e il telefono vibra nel punto in cui il gesto è valido. */
@Composable
fun Swipeable(right: SwipeAction, left: SwipeAction, shape: Shape, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val x = remember { Animatable(0f) }
    val scope = rememberCoroutineScope(); val haptic = LocalHapticFeedback.current
    val limit = with(LocalDensity.current) { 76.dp.toPx() }
    val r by rememberUpdatedState(right); val l by rememberUpdatedState(left)
    val drag = rememberDraggableState { d ->
        val was = abs(x.value) >= limit
        val next = (x.value + d).coerceIn(-limit * 1.4f, limit * 1.4f)
        if (!was && abs(next) >= limit) haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        scope.launch { x.snapTo(next) }
    }
    Box(
        modifier.semantics { customActions = listOf(CustomAccessibilityAction(right.label) { right.run(); true }, CustomAccessibilityAction(left.label) { left.run(); true }) }
            .draggable(drag, Orientation.Horizontal, onDragStopped = {
                val end = x.value
                if (end >= limit) r.run() else if (end <= -limit) l.run()
                scope.launch { x.animateTo(0f, spring(Spring.DampingRatioLowBouncy, Spring.StiffnessMediumLow)) }
            }),
        propagateMinConstraints = true,
    ) {
        val v = x.value
        if (v != 0f) {
            val a = if (v > 0) right else left
            val f = (abs(v) / limit).coerceIn(0f, 1f)
            Box(Modifier.matchParentSize().clip(shape).background(a.color).padding(horizontal = 20.dp), if (v > 0) Alignment.CenterStart else Alignment.CenterEnd) {
                Icon(a.icon, null, Modifier.size(28.dp).scale(if (f >= 1f) 1.2f else 0.5f + 0.4f * f), a.ink.copy(alpha = 0.4f + 0.6f * f))
            }
        }
        Box(Modifier.offset { IntOffset(x.value.roundToInt(), 0) }, propagateMinConstraints = true) { content() }
    }
}
