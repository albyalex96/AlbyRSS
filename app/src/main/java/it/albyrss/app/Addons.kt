package it.albyrss.app

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.WebExtension
import org.mozilla.geckoview.WebExtensionController
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.ZipFile
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Trova e scarica estensioni da un link qualsiasi: catalogo Mozilla, GitHub, GitFlic o un sito che offre un file .xpi. */
object Addons {
    sealed interface Result {
        /** Indirizzo del catalogo Mozilla, che il motore scarica da sé. */
        class Direct(val url: String) : Result
        class Ready(val file: File, val url: String) : Result
        class Choose(val urls: List<String>) : Result
        /** I link compaiono solo a pagina caricata: serve il motore. */
        class Scan(val url: String) : Result
    }

    /** Fuori dal thread principale. */
    fun find(ctx: Context, input: String): Result {
        val link = addonLink(input)
        if (link is AddonLink.Chrome) throw AppError(R.string.err_chrome)
        if (link is AddonLink.Page) return Result.Direct(JSONObject(Http.get("https://addons.mozilla.org/api/v5/addons/addon/${link.slug}/").text).getJSONObject("current_version").getJSONObject("file").getString("url"))
        if (link is AddonLink.File) return fetch(ctx, link.url)
        codeProject(input)?.let { p ->
            if (p.host == "github.com") {
                val found = try { github(p) } catch (e: Exception) { if ((e as? AppError)?.args?.firstOrNull() == 404) throw AppError(R.string.err_ext_none); return Result.Scan(p.url) }
                return one(ctx, found)
            }
            return Result.Scan(p.url) // GitFlic aggiunge i file a pagina caricata
        }
        val url = input.trim().let { if (it.contains("://")) it else "https://$it" }
        if (!url.startsWith("https://")) throw AppError(R.string.err_ext_link)
        return fetch(ctx, url)
    }

    private fun one(ctx: Context, urls: List<String>): Result = when (urls.size) {
        0 -> throw AppError(R.string.err_ext_none)
        1 -> fetch(ctx, urls[0])
        else -> Result.Choose(newestFirst(urls))
    }

    /** L'ultima release con un file .xpi; se non ce ne sono, i file .xpi dentro il progetto. */
    private fun github(p: CodeProject): List<String> {
        val site = "https://github.com/${p.owner}/${p.name}"
        // Le pagine del sito, non l'API: quella ha un limite per rete, facile da superare col cellulare.
        fun files(tag: String) = try { Http.get("$site/releases/expanded_assets/$tag").let { xpiLinks(it.text, it.url) } } catch (_: AppError) { emptyList() }
        if (p.tag != null) return files(p.tag)
        val latest = try { Http.get("$site/releases/latest").url.substringAfter("/releases/tag/", "").ifEmpty { null } } catch (_: AppError) { null }
        latest?.let(::files)?.takeIf { it.isNotEmpty() }?.let { return it }
        // Solo versioni di prova, oppure l'ultima non ha file: si guardano le più recenti.
        val feed = Http.get("$site/releases.atom").text
        for (tag in Regex("/releases/tag/([^\"<?#]+)").findAll(feed).map { it.groupValues[1] }.distinct().filter { it != latest }.take(5)) files(tag).takeIf { it.isNotEmpty() }?.let { return it }
        val tree = JSONObject(Http.get("https://api.github.com/repos/${p.owner}/${p.name}/git/trees/HEAD?recursive=1").text).getJSONArray("tree")
        return (0 until tree.length()).map { tree.getJSONObject(it).getString("path") }.filter { it.endsWith(".xpi", true) }
            .map { "$site/raw/HEAD/" + it.split('/').joinToString("/") { s -> android.net.Uri.encode(s) } }
    }

    private const val MAX = 80L * 1024 * 1024

    private fun fetch(ctx: Context, start: String): Result {
        var url = start
        repeat(8) {
            if (!url.startsWith("https://")) throw AppError(R.string.err_ext_link)
            val c = URL(url).openConnection() as HttpURLConnection
            try {
                c.connectTimeout = 15_000; c.readTimeout = 30_000; c.instanceFollowRedirects = false
                c.setRequestProperty("User-Agent", Http.UA)
                val code = c.responseCode; val next = c.getHeaderField("Location")
                if (code in 301..308 && next != null) { url = resolveUrl(url, next); return@repeat }
                if (code !in 200..299) throw AppError(R.string.err_http, code)
                val out = File(ctx.cacheDir, "extension-${System.nanoTime()}.xpi")
                try {
                    c.inputStream.use { i -> out.outputStream().use { o ->
                        val buf = ByteArray(65_536); var done = 0L
                        while (true) { val n = i.read(buf); if (n < 0) break; done += n; if (done > MAX) throw AppError(R.string.err_big); o.write(buf, 0, n) }
                    } }
                    val head = out.inputStream().use { i -> ByteArray(4).also { i.read(it) } }.let { String(it, Charsets.ISO_8859_1) }
                    if (head.startsWith("PK") || head == "Cr24") { check(out); return Result.Ready(out, start) }
                    if (c.contentType?.contains("html") != true || out.length() > 4_000_000) throw AppError(R.string.err_ext_none)
                    val links = xpiLinks(out.readText(), url)
                    out.delete()
                    // Un file solo e diverso da quello chiesto: si prende; altrimenti si sceglie.
                    return when { links.size == 1 && links[0] != start -> fetch(ctx, links[0]); links.size > 1 -> Result.Choose(newestFirst(links)); addonLink(start) is AddonLink.File -> throw AppError(R.string.err_ext_none); else -> Result.Scan(url) }
                } catch (e: Exception) { out.delete(); throw e }
            } finally { c.disconnect() }
        }
        throw AppError(R.string.err_redirects)
    }

    /** Il file dev'essere davvero un'estensione di Firefox. */
    fun check(file: File) {
        val head = String(file.inputStream().use { i -> ByteArray(4).also { i.read(it) } }, Charsets.ISO_8859_1)
        if (head == "Cr24") throw AppError(R.string.err_chrome)
        val valid = try { ZipFile(file).use { it.getEntry("manifest.json") != null } } catch (_: java.io.IOException) { false }
        if (!valid) throw AppError(R.string.err_ext_file)
    }

    /** Apre la pagina di nascosto e guarda quali file offre. Sul thread principale. */
    suspend fun scan(ctx: Context, url: String): List<String> {
        val tab = Tab(ctx, interactive = false).also { it.load(url) }
        return try { var n = 0; while (tab.addons.isEmpty() && n++ < 100 && !tab.crashed) delay(150); delay(600); tab.addons } finally { tab.close() }
    }

    // ---------- Aggiornamenti ----------

    var updating by mutableStateOf(false); private set
    /** Estensioni in aggiornamento: se i permessi non aumentano non serve una nuova conferma. */
    val quiet = mutableSetOf<String>()
    /** [waiting]: scaricate, ma l'estensione chiede di essere sostituita solo al prossimo avvio (uBlock Origin fa così). */
    class Outcome(val updated: List<String>, val waiting: List<String>, val failed: List<String>)
    private fun postponed(e: Throwable) = (e as? WebExtension.InstallException)?.code == WebExtension.InstallException.ErrorCodes.ERROR_POSTPONED

    fun restart(ctx: Context) {
        val i = ctx.packageManager.getLaunchIntentForPackage(ctx.packageName)?.component ?: return
        ctx.startActivity(android.content.Intent.makeRestartActivityTask(i))
        Runtime.getRuntime().exit(0)
    }

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("addons", 0)
    fun auto(ctx: Context) = ctx.getSharedPreferences("settings", 0).getBoolean("autoExtensions", true)
    fun setAuto(ctx: Context, on: Boolean) = ctx.getSharedPreferences("settings", 0).edit().putBoolean("autoExtensions", on).apply()

    /** Da dove viene un'estensione presa da un link, per cercarne lì le versioni nuove. */
    fun remember(ctx: Context, id: String, link: String, file: String) =
        prefs(ctx).edit().putString("from/$id", addonHome(link) ?: addonHome(file) ?: file).putString("file/$id", file).apply()

    private suspend fun <T> GeckoResult<T>.await(): T? = suspendCancellableCoroutine { k -> accept({ k.resume(it) }, { k.resumeWithException(it ?: IOException()) }) }

    /** Una volta al giorno, solo senza consumare dati mobili. */
    suspend fun daily(ctx: Context): Outcome? {
        val p = prefs(ctx)
        if (!auto(ctx) || System.currentTimeMillis() - p.getLong("checked", 0) < 24 * 3_600_000L) return null
        if (ctx.getSystemService(android.net.ConnectivityManager::class.java).isActiveNetworkMetered) return null
        return update(ctx)
    }

    suspend fun update(ctx: Context): Outcome? {
        if (updating) return null
        updating = true
        try {
            val c = Gecko.runtime(ctx).webExtensionController
            val updated = mutableListOf<String>(); val waiting = mutableListOf<String>(); val failed = mutableListOf<String>()
            for (e in c.list().await().orEmpty().filter { !it.isBuiltIn }) {
                val name = e.metaData.name ?: e.id
                quiet += e.id
                try {
                    // Prima la via dell'autore o del catalogo Mozilla, poi il progetto da cui è stata presa.
                    val official = try { c.update(e).await() } catch (x: CancellationException) { throw x } catch (x: Exception) { if (postponed(x)) throw x; null }
                    val fresh = official != null && compareVersions(official.metaData.version, e.metaData.version) > 0
                    if (fresh || fromSource(ctx, c, e)) updated += name
                } catch (x: CancellationException) { throw x }
                catch (x: Exception) {
                    if (postponed(x)) waiting += name else { failed += name; android.util.Log.w("AlbyRSS", "Estensione non aggiornata: ${e.id}", x) }
                } finally { quiet -= e.id }
            }
            prefs(ctx).edit().putLong("checked", System.currentTimeMillis()).apply()
            if (updated.isNotEmpty()) Gecko.updated(ctx)
            return Outcome(updated, waiting, failed)
        } finally { updating = false }
    }

    private suspend fun fromSource(ctx: Context, c: WebExtensionController, e: WebExtension): Boolean {
        val from = prefs(ctx).getString("from/${e.id}", null) ?: return false
        val last = prefs(ctx).getString("file/${e.id}", "").orEmpty()
        val urls: List<String> = if (addonLink(from) is AddonLink.File) listOf(from) else codeProject(from)!!.let { p ->
            (if (p.host == "github.com") withContext(Dispatchers.IO) { github(p) } else scan(ctx, p.url)).ifEmpty { throw AppError(R.string.err_ext_none) }
        }
        val url = sameAddon(urls, last) ?: return false
        // Stesso file con la versione nel nome: niente di nuovo, inutile riscaricarlo.
        if (url == last && xpiName(url).orEmpty().any(Char::isDigit) && "latest" !in url.lowercase()) return false
        val file = withContext(Dispatchers.IO) { (fetch(ctx, url) as? Result.Ready)?.file } ?: return false
        try {
            val (id, version) = withContext(Dispatchers.IO) { identity(file) }
            if (id != null && id != e.id) return false
            if (compareVersions(version, e.metaData.version) <= 0) { prefs(ctx).edit().putString("file/${e.id}", url).apply(); return false }
            val done = c.install(android.net.Uri.fromFile(file).toString(), WebExtensionController.INSTALLATION_METHOD_FROM_FILE).await() ?: return false
            prefs(ctx).edit().putString("file/${e.id}", url).apply()
            return done.id == e.id
        } finally { file.delete() }
    }

    private fun identity(file: File): Pair<String?, String> = ZipFile(file).use { z ->
        val m = JSONObject(z.getInputStream(z.getEntry("manifest.json")).use { it.readBytes() }.decodeToString().removePrefix("\uFEFF"))
        val id = listOf("browser_specific_settings", "applications").firstNotNullOfOrNull { m.optJSONObject(it)?.optJSONObject("gecko")?.optString("id")?.ifEmpty { null } }
        id to m.getString("version")
    }
}
