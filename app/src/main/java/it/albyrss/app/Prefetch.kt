package it.albyrss.app

import android.content.Context
import android.net.ConnectivityManager
import androidx.compose.runtime.mutableStateListOf
import coil.imageLoader
import coil.request.CachePolicy
import coil.request.ImageRequest
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

enum class PrefetchMode { OFF, WIFI, ALWAYS }

/** Il testo estratto vale solo se non è più povero di quello già presente nel feed. */
fun goodEnough(blocks: List<Block>, feedHtml: String): Boolean {
    val size = blocks.sumOf { if (it is Block.Text) plainText(it.html).length else 0 }
    return size >= 200 || (size > 0 && size >= plainText(feedHtml).length)
}

/** Prepara gli articoli in anticipo, facendoli passare dalle estensioni. Uno alla volta. */
object Prefetch {
    /** Articoli in preparazione adesso (thread principale). */
    val active = mutableStateListOf<Long>()
    private val gate = Mutex()

    fun allowed(ctx: Context): Boolean {
        val p = ctx.getSharedPreferences("settings", 0)
        if (!p.getBoolean("useExtensions", true)) return false
        val net = ctx.getSystemService(ConnectivityManager::class.java)
        if (net.activeNetwork == null) return false
        return when (PrefetchMode.entries.getOrNull(p.getInt("prefetch", 1))) {
            PrefetchMode.ALWAYS -> true
            PrefetchMode.WIFI -> !net.isActiveNetworkMetered
            else -> false
        }
    }

    fun count(ctx: Context): Int = ctx.getSharedPreferences("settings", 0).getInt("prefetchCount", 20)

    /** Da chiamare sul thread principale. Restituisce true se il testo è pronto. */
    suspend fun one(ctx: Context, a: Pending): Boolean = gate.withLock {
        val store = Store.get(ctx)
        // Potrebbe averlo già letto l'utente mentre era in coda.
        if (withContext(Dispatchers.IO) { store.bodies(a.id).second } != null) return true
        active += a.id
        val result = CompletableDeferred<Extracted?>()
        var tab: Tab? = null
        try {
            val t = Tab(ctx, interactive = false, plain = a.plain) { result.complete(it) }
            tab = t
            t.load(a.link)
            val got = withTimeoutOrNull(25_000) {
                while (!result.isCompleted && !t.crashed && !t.consent) delay(150)
                if (result.isCompleted) result.await() else null
            }
            withContext(Dispatchers.IO) {
                val blocks = got?.let { htmlToBlocks(it.html, a.link) }.orEmpty()
                if (got != null && !got.wall && !cookieWall(blocks) && goodEnough(blocks, store.bodies(a.id).first)) {
                    store.saveFull(a.id, got.html)
                    val images = blocks.filterIsInstance<Block.Image>()
                    store.setPhoto(a.id, got.image, images.firstOrNull()?.url)
                    store.photo(a.id)?.let { Photos.preload(ctx, Block.Image(it)) }
                    store.describe(a.id, got.title, images.firstOrNull()?.url, blocks.filterIsInstance<Block.Text>().joinToString(" ") { plainText(it.html) }.take(400))
                    if (isGoogleNews(a.link) && got.url.startsWith("http")) store.setLink(a.id, got.url)
                    images.take(6).forEach { Photos.preload(ctx, it) }
                    true
                } else {
                    // Se è caduta la rete si riproverà; altrimenti la pagina non è estraibile.
                    if (allowed(ctx) && !t.consent) store.setTried(a.id)
                    false
                }
            }
        } finally {
            tab?.close()
            active -= a.id
        }
    }

    /** Usato dall'aggiornamento in sottofondo; si ferma da solo prima del limite di Android. */
    suspend fun batch(ctx: Context, maxMillis: Long) {
        val end = System.currentTimeMillis() + maxMillis
        val list = withContext(Dispatchers.IO) { Store.get(ctx).pending(Filter.All, count(ctx)) }
        for (a in list) {
            if (System.currentTimeMillis() > end || !allowed(ctx)) return
            one(ctx, a)
        }
    }
}
