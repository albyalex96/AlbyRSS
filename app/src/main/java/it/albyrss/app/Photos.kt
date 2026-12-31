package it.albyrss.app

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.SaveAlt
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import coil.imageLoader
import coil.request.CachePolicy
import coil.request.ImageRequest
import coil.request.SuccessResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException

object Photos {
    /** Il file originale così come l'ha mandato il sito, anche senza rete se era già stato visto. */
    @OptIn(coil.annotation.ExperimentalCoilApi::class)
    private suspend fun bytes(ctx: Context, img: Block.Image): ByteArray {
        for (url in listOfNotNull(img.url, img.fallback)) {
            val r = ctx.imageLoader.execute(ImageRequest.Builder(ctx).data(url).size(64).memoryCachePolicy(CachePolicy.DISABLED).build()) as? SuccessResult ?: continue
            val key = r.diskCacheKey ?: continue
            ctx.imageLoader.diskCache?.openSnapshot(key)?.use { return it.data.toFile().readBytes() }
        }
        throw IOException("Immagine non disponibile")
    }

    private fun type(b: ByteArray): Pair<String, String> {
        val head = String(b, 0, minOf(b.size, 16), Charsets.ISO_8859_1)
        return when {
            head.startsWith("\u0089PNG") -> "image/png" to "png"
            head.startsWith("GIF8") -> "image/gif" to "gif"
            head.startsWith("RIFF") && "WEBP" in head -> "image/webp" to "webp"
            "ftypavif" in head -> "image/avif" to "avif"
            else -> "image/jpeg" to "jpg"
        }
    }

    fun name(title: String) = title.replace(Regex("[^\\p{L}\\p{N} _-]"), " ").replace(Regex("\\s+"), " ").trim().take(60).trim().ifEmpty { "AlbyRSS" }

    /** Nella galleria, album AlbyRSS. Da Android 10 non serve nessun permesso. */
    suspend fun save(ctx: Context, img: Block.Image, title: String) = withContext(Dispatchers.IO) {
        val data = bytes(ctx, img); val (mime, ext) = type(data)
        val v = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "${name(title)}.$ext"); put(MediaStore.Images.Media.MIME_TYPE, mime)
            put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/AlbyRSS"); put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val cr = ctx.contentResolver
        val uri = cr.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, v) ?: throw IOException()
        try {
            (cr.openOutputStream(uri) ?: throw IOException()).use { it.write(data) }
            cr.update(uri, ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }, null, null)
        } catch (e: Exception) { cr.delete(uri, null, null); throw e }
        Unit
    }

    suspend fun saveTo(ctx: Context, img: Block.Image, to: Uri) = withContext(Dispatchers.IO) {
        val data = bytes(ctx, img); (ctx.contentResolver.openOutputStream(to) ?: throw IOException()).use { it.write(data) }
    }

    /** Scarica per dopo; se la versione grande non esiste, quella indicata dal sito. */
    fun preload(ctx: Context, img: Block.Image) {
        fun request(url: String) = ImageRequest.Builder(ctx).data(url).memoryCachePolicy(CachePolicy.DISABLED)
        ctx.imageLoader.enqueue(request(img.url).listener(onError = { _, _ -> img.fallback?.let { ctx.imageLoader.enqueue(request(it).build()) } }).build())
    }
}

/** Foto a schermo intero: due dita o doppio tocco per ingrandire, di lato per le altre dell'articolo. */
@Composable
fun PhotoViewer(images: List<Block.Image>, start: Int, title: String, close: () -> Unit) {
    Dialog(close, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        val ctx = LocalContext.current; val scope = rememberCoroutineScope()
        val pager = rememberPagerState(start) { images.size }
        var zoomed by remember { mutableStateOf(false) }
        var bars by remember { mutableStateOf(true) }
        var busy by remember { mutableStateOf(false) }
        val saved = remember { mutableStateListOf<Int>() }
        val here = pager.currentPage
        fun save(work: suspend () -> Unit) {
            busy = true; val page = here
            scope.launch {
                val ok = try { work(); true } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { false }
                busy = false; if (ok) saved += page
                Toast.makeText(ctx, if (ok) R.string.photo_saved else R.string.photo_failed, Toast.LENGTH_SHORT).show()
            }
        }
        // Android 9: niente album senza permessi, si sceglie dove salvarla.
        val pick = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/jpeg")) { to -> if (to != null) save { Photos.saveTo(ctx, images[here], to) } }
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            HorizontalPager(pager, Modifier.fillMaxSize(), userScrollEnabled = !zoomed) { i ->
                ZoomImage(images[i], i == here, { zoomed = it }) { bars = !bars }
            }
            AnimatedVisibility(bars, Modifier.align(Alignment.TopCenter), enter = fadeIn(), exit = fadeOut()) {
                Row(Modifier.fillMaxWidth().safeDrawingPadding().padding(14.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                    val glass = Color(0xCC24242C)
                    SquareButton(Icons.Outlined.Close, stringResource(R.string.close), color = glass, tint = Color.White, onClick = close)
                    Text(if (images.size > 1) "${here + 1} / ${images.size}" else "", Modifier.weight(1f), color = Color.White, style = MaterialTheme.typography.titleMedium)
                    Surface({ if (Build.VERSION.SDK_INT >= 29) save { Photos.save(ctx, images[here], title) } else pick.launch(Photos.name(title) + ".jpg") }, Modifier.height(46.dp), enabled = !busy && here !in saved, shape = RoundedCornerShape(16.dp), color = glass, contentColor = Color.White) {
                        Row(Modifier.padding(horizontal = 16.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                            Crossfade(here in saved, label = "salvata") { done ->
                                if (busy) CircularProgressIndicator(Modifier.size(20.dp), Color.White, 2.dp) else Icon(if (done) Icons.Outlined.Check else Icons.Outlined.SaveAlt, null, Modifier.size(20.dp))
                            }
                            Text(stringResource(if (here in saved) R.string.photo_done else R.string.save), style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ZoomImage(img: Block.Image, current: Boolean, onZoom: (Boolean) -> Unit, tap: () -> Unit) {
    val ctx = LocalContext.current; val scope = rememberCoroutineScope()
    val scale = remember { Animatable(1f) }; val shift = remember { Animatable(Offset.Zero, Offset.VectorConverter) }
    var box by remember { mutableStateOf(IntSize.Zero) }
    var url by remember { mutableStateOf(img.url) }
    var loading by remember { mutableStateOf(true) }
    LaunchedEffect(current) { if (!current) { scale.snapTo(1f); shift.snapTo(Offset.Zero) } }
    val big = scale.value > 1.02f
    LaunchedEffect(big, current) { if (current) onZoom(big) }
    fun bound(o: Offset, s: Float) = (Offset(box.width * (s - 1) / 2, box.height * (s - 1) / 2)).let { Offset(o.x.coerceIn(-it.x, it.x), o.y.coerceIn(-it.y, it.y)) }
    Box(
        Modifier.fillMaxSize().onSizeChanged { box = it }
            .pointerInput(Unit) {
                detectTapGestures(onTap = { tap() }, onDoubleTap = { at ->
                    val to = if (scale.value > 1.02f) 1f else 2.5f
                    val center = Offset(box.width / 2f, box.height / 2f)
                    val move = if (to == 1f) Offset.Zero else bound((center - at) * (to - 1f), to)
                    scope.launch { scale.animateTo(to) }; scope.launch { shift.animateTo(move) }
                })
            }
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    do {
                        val e = awaitPointerEvent()
                        val two = e.changes.count { it.pressed } > 1
                        // Con un dito e foto intera il gesto resta al passaggio tra le foto.
                        if (two || scale.value > 1.02f) {
                            val zoom = e.calculateZoom(); val pan = e.calculatePan()
                            val next = (scale.value * zoom).coerceIn(1f, 6f)
                            val from = e.calculateCentroid().let { c -> if (c == Offset.Unspecified) Offset.Zero else c - Offset(box.width / 2f, box.height / 2f) }
                            val k = next / scale.value
                            val move = bound(from - (from - shift.value) * k + pan, next)
                            scope.launch { scale.snapTo(next); shift.snapTo(move) }
                            e.changes.forEach { if (it.positionChanged()) it.consume() }
                        }
                    } while (e.changes.any { it.pressed })
                }
            },
        Alignment.Center,
    ) {
        AsyncImage(
            ImageRequest.Builder(ctx).data(url).size(3072).crossfade(true).build(), null,
            Modifier.fillMaxSize().graphicsLayer { scaleX = scale.value; scaleY = scale.value; translationX = shift.value.x; translationY = shift.value.y },
            onSuccess = { loading = false }, onError = { val f = img.fallback; if (f != null && url != f) url = f else loading = false }, contentScale = ContentScale.Fit,
        )
        if (loading) CircularProgressIndicator(color = Color.White)
    }
}
