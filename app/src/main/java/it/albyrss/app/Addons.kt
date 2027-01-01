package it.albyrss.app

import android.content.Context
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.ZipFile

/** Trova e scarica estensioni da un link qualsiasi: catalogo Mozilla, GitHub, GitFlic o un sito che offre un file .xpi. */
object Addons {
    sealed interface Result {
        /** Indirizzo del catalogo Mozilla, che il motore scarica da sé. */
        class Direct(val url: String) : Result
        class Ready(val file: File) : Result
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
                    if (head.startsWith("PK") || head == "Cr24") { check(out); return Result.Ready(out) }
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
}
