package it.albyrss.app

import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.helpers.DefaultHandler
import java.io.StringReader
import java.net.URI
import java.nio.charset.Charset
import java.time.Instant
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import javax.xml.parsers.SAXParserFactory

/** Logica pura (nessuna dipendenza Android): feed, OPML, HTML. */

data class ParsedItem(
    val guid: String, val title: String, val link: String, val html: String,
    val image: String?, val author: String?, val published: Long?,
    val audio: String? = null, val duration: Int? = null,
)
data class ParsedFeed(val title: String, val site: String?, val items: List<ParsedItem>)
data class OpmlFeed(val title: String, val url: String, val folder: String)

private val ENTITIES = mapOf(
    "nbsp" to 160, "egrave" to 232, "eacute" to 233, "agrave" to 224, "ograve" to 242, "ugrave" to 249,
    "igrave" to 236, "Egrave" to 200, "rsquo" to 8217, "lsquo" to 8216, "rdquo" to 8221, "ldquo" to 8220,
    "laquo" to 171, "raquo" to 187, "ndash" to 8211, "mdash" to 8212, "hellip" to 8230, "euro" to 8364,
    "copy" to 169, "reg" to 174, "trade" to 8482, "deg" to 176, "middot" to 183, "bull" to 8226,
)
private val ENTITY = Regex("&(#x?[0-9a-fA-F]+|[A-Za-z][A-Za-z0-9]*);")
private val LOOSE_AMP = Regex("&(?!#\\d+;|#x[0-9a-fA-F]+;|[A-Za-z][A-Za-z0-9]*;)")
private val CDATA = Regex("<!\\[CDATA\\[.*?]]>", RegexOption.DOT_MATCHES_ALL)

fun unescape(s: String): String = ENTITY.replace(s) { m ->
    val e = m.groupValues[1]
    val code = when {
        e.startsWith("#x") -> e.drop(2).toIntOrNull(16)
        e.startsWith("#") -> e.drop(1).toIntOrNull()
        else -> when (e) { "amp" -> 38; "lt" -> 60; "gt" -> 62; "quot" -> 34; "apos" -> 39; else -> ENTITIES[e] }
    }
    if (code != null && Character.isValidCodePoint(code)) String(Character.toChars(code)) else m.value
}

/** Molti giornali pubblicano XML imperfetto: si ripara ciò che farebbe fallire il parser. */
private fun repair(xml: String): String {
    fun fix(s: String) = ENTITY.replace(LOOSE_AMP.replace(s, "&amp;")) { m ->
        val e = m.groupValues[1]
        when {
            e.startsWith("#") || e in setOf("amp", "lt", "gt", "quot", "apos") -> m.value
            e in ENTITIES -> "&#${ENTITIES[e]};"
            else -> "&amp;$e;"
        }
    }
    val start = xml.indexOf('<').coerceAtLeast(0)
    val body = xml.substring(start).filter { it >= ' ' || it == '\n' || it == '\r' || it == '\t' }
    val sb = StringBuilder(body.length + 64)
    var pos = 0
    for (m in CDATA.findAll(body)) {
        sb.append(fix(body.substring(pos, m.range.first))).append(m.value)
        pos = m.range.last + 1
    }
    sb.append(fix(body.substring(pos)))
    // Niente DOCTYPE: evita entità esterne e bombe di espansione.
    return sb.toString().replaceFirst(Regex("<!DOCTYPE[^>\\[]*(\\[.*?])?\\s*>", RegexOption.DOT_MATCHES_ALL), "")
}

fun decodeBody(bytes: ByteArray, contentType: String?): String {
    if (bytes.size > 2 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte()) return String(bytes, 3, bytes.size - 3, Charsets.UTF_8)
    val head = String(bytes, 0, minOf(bytes.size, 1024), Charsets.ISO_8859_1)
    val name = Regex("charset=[\"']?([\\w-]+)", RegexOption.IGNORE_CASE).find(contentType ?: "")?.groupValues?.get(1)
        ?: Regex("(?:encoding|charset)=[\"']?([\\w-]+)", RegexOption.IGNORE_CASE).find(head)?.groupValues?.get(1)
    val cs = try { Charset.forName(name ?: "UTF-8") } catch (_: Exception) { Charsets.UTF_8 }
    return String(bytes, cs)
}

fun resolveUrl(base: String?, url: String): String {
    val u = url.trim().replace(" ", "%20")
    if (u.startsWith("//")) return "https:$u"
    if (base == null || Regex("^[a-zA-Z][a-zA-Z0-9+.-]*:").containsMatchIn(u)) return u
    return try { URI(base).resolve(u).toString() } catch (_: Exception) { u }
}

private val DATE_FORMATS = listOf("EEE, d MMM yyyy HH:mm:ss", "EEE, d MMM yyyy HH:mm", "d MMM yyyy HH:mm:ss", "d MMM yyyy HH:mm")
    .flatMap { listOf("$it zzz", "$it Z", "$it XXX") }
    .map { DateTimeFormatter.ofPattern(it, Locale.US) }

fun parseDate(raw: String): Long? {
    val s = raw.trim().replace(Regex("\\s+"), " ")
    if (s.isEmpty()) return null
    fun <T> attempt(f: () -> T): T? = try { f() } catch (_: Exception) { null }
    attempt { ZonedDateTime.parse(s, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli() }?.let { return it }
    attempt { OffsetDateTime.parse(s.replaceFirst(' ', 'T')).toInstant().toEpochMilli() }?.let { return it }
    attempt { Instant.parse(s).toEpochMilli() }?.let { return it }
    for (f in DATE_FORMATS) attempt { ZonedDateTime.parse(s, f).toInstant().toEpochMilli() }?.let { return it }
    attempt { LocalDateTime.parse(s.replaceFirst(' ', 'T')).toInstant(ZoneOffset.UTC).toEpochMilli() }?.let { return it }
    return null
}

private fun saxParse(xml: String, handler: DefaultHandler) {
    val f = SAXParserFactory.newInstance().apply { isNamespaceAware = false; isValidating = false }
    f.newSAXParser().xmlReader.apply {
        contentHandler = handler
        errorHandler = handler
        setEntityResolver { _, _ -> InputSource(StringReader("")) }
        parse(InputSource(StringReader(xml)))
    }
}

private fun tagName(local: String?, q: String?) = (if (q.isNullOrEmpty()) local.orEmpty() else q).lowercase()

private class FeedHandler(val base: String) : DefaultHandler() {
    var known = false
    var title = ""
    var site: String? = null
    val items = mutableListOf<ParsedItem>()
    private val stack = ArrayDeque<String>()
    private val text = StringBuilder()
    private var fields: MutableMap<String, String>? = null
    private var xhtmlDepth = -1

    override fun startElement(uri: String?, local: String?, q: String?, a: Attributes) {
        val n = tagName(local, q)
        if (xhtmlDepth >= 0) {   // Atom con contenuto XHTML: si ricompone il markup
            text.append('<').append(n)
            for (i in 0 until a.length) {
                val k = a.getQName(i).ifEmpty { a.getLocalName(i) }
                text.append(' ').append(k).append("=\"").append(esc(a.getValue(i))).append('"')
            }
            text.append('>')
            stack.addLast(n)
            return
        }
        stack.addLast(n)
        text.setLength(0)
        val f = fields
        when (n) {
            "rss", "feed", "rdf:rdf" -> known = true
            "item", "entry" -> fields = mutableMapOf()
            "link" -> a.getValue("href")?.let { h ->
                val rel = a.getValue("rel") ?: "alternate"
                if (rel == "alternate") { if (f != null) f.putIfAbsent("link", h) else if (site == null) site = resolveUrl(base, h) }
                else if (rel == "enclosure" && a.getValue("type").orEmpty().startsWith("image")) f?.putIfAbsent("image", h)
            }
            "enclosure" -> {
                val url = a.getValue("url")
                val type = a.getValue("type").orEmpty()
                if (url != null && type.startsWith("image")) f?.putIfAbsent("image", url)
                else if (url != null && (type.startsWith("audio") || url.substringBefore('?').endsWith(".mp3", true))) f?.putIfAbsent("audio", url)
            }
            "itunes:image" -> a.getValue("href")?.let { f?.putIfAbsent("image", it) }
            "media:content", "media:thumbnail" -> {
                val url = a.getValue("url")
                val type = a.getValue("type").orEmpty()
                val medium = a.getValue("medium").orEmpty()
                val isImage = n == "media:thumbnail" || medium == "image" || type.startsWith("image") || (medium.isEmpty() && type.isEmpty())
                if (f != null && url != null && isImage) {
                    val w = a.getValue("width")?.toIntOrNull() ?: 0
                    if ("image" !in f || w > (f["imageW"]?.toInt() ?: 0)) { f["image"] = url; f["imageW"] = "$w" }
                }
            }
            "content", "summary" -> if (a.getValue("type") == "xhtml") xhtmlDepth = stack.size
        }
    }

    override fun characters(ch: CharArray, start: Int, length: Int) {
        if (xhtmlDepth >= 0) text.append(esc(String(ch, start, length))) else text.append(ch, start, length)
    }

    override fun endElement(uri: String?, local: String?, q: String?) {
        val n = tagName(local, q)
        if (xhtmlDepth >= 0) {
            if (stack.size > xhtmlDepth) { text.append("</").append(n).append('>'); stack.removeLast(); return }
            xhtmlDepth = -1
        }
        stack.removeLastOrNull()
        val parent = stack.lastOrNull()
        val t = text.toString().trim()
        text.setLength(0)
        val f = fields
        if (f == null) {
            if (parent == "channel" || parent == "feed") when (n) {
                "title" -> if (title.isEmpty()) title = plainText(t)
                "link" -> if (t.isNotEmpty() && site == null) site = resolveUrl(base, t)
            }
            return
        }
        when (n) {
            "item", "entry" -> { finish(f); fields = null }
            "title" -> if (parent == "item" || parent == "entry") f["title"] = t
            "link" -> if (t.isNotEmpty() && (parent == "item" || parent == "entry")) f["link"] = t
            "guid", "id" -> if (parent == "item" || parent == "entry") f["guid"] = t
            "description", "summary" -> if (t.isNotEmpty()) f["summary"] = t
            "content:encoded", "content" -> if (t.isNotEmpty()) f["content"] = t
            "pubdate", "published", "dc:date" -> f["date"] = t
            "updated" -> f.putIfAbsent("date", t)
            "author" -> if (t.isNotEmpty()) f.putIfAbsent("author", t)
            "name" -> if (parent == "author") f["author"] = t
            "itunes:duration" -> f["duration"] = t
            "media:description" -> if (t.isNotEmpty()) f.putIfAbsent("summary", esc(t).replace("\n", "<br>"))
            "source" -> if (parent == "item") f["source"] = t
            "news:source" -> if (t.isNotEmpty()) f["author"] = t
            "dc:creator" -> if (t.isNotEmpty()) f["author"] = t
        }
    }

    private fun finish(f: Map<String, String>) {
        val guid = f["guid"].orEmpty()
        val link = f["link"] ?: guid.takeIf { it.startsWith("http") }.orEmpty()
        val html = f["content"] ?: f["summary"].orEmpty()
        val title = plainText(f["title"].orEmpty()).ifEmpty { plainText(html).take(90) }
        if (link.isEmpty() && title.isEmpty()) return
        val abs = if (link.isEmpty()) "" else directLink(resolveUrl(site ?: base, link))
        if (isGoogleNews(abs)) {   // "Titolo - Testata", e come testo solo un altro link
            val source = f["source"]?.let(::plainText).orEmpty()
            items += ParsedItem(guid.ifEmpty { abs }, title.removeSuffix(" - $source"), abs, "", null, source.ifEmpty { null }, f["date"]?.let(::parseDate))
            return
        }
        val img = f["image"] ?: IMG_SRC.find(html)?.groupValues?.get(1)?.let(::unescape)
        items += ParsedItem(
            guid.ifEmpty { abs.ifEmpty { title } }, title, abs, html,
            img?.let { resolveUrl(abs.ifEmpty { base }, it) }?.takeIf { it.startsWith("http") },
            f["author"]?.let(::plainText)?.ifEmpty { null }, f["date"]?.let(::parseDate),
            f["audio"]?.let { resolveUrl(base, it) }, f["duration"]?.let(::parseDuration),
        )
    }
}

private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
private val IMG_SRC = Regex("<img[^>]+?src=[\"']([^\"']+)[\"']", RegexOption.IGNORE_CASE)

/** Restituisce null se il testo non è un feed RSS/Atom. */
fun parseFeed(body: String, url: String): ParsedFeed? {
    if (!Regex("<(rss|feed|rdf:RDF)[\\s>]", RegexOption.IGNORE_CASE).containsMatchIn(body.take(6000))) return null
    val h = FeedHandler(url)
    try { saxParse(repair(body), h) } catch (e: Exception) { if (h.items.isEmpty()) return null }
    return if (h.known) ParsedFeed(h.title, h.site, h.items) else null
}

/** Feed dichiarati in una pagina web. */
fun discoverFeeds(html: String, base: String): List<String> = listOfNotNull(channelInPage(html, base)) +
    Regex("<link\\b[^>]*>", RegexOption.IGNORE_CASE).findAll(html).mapNotNull { m ->
        val t = m.value
        if (!Regex("type=[\"']?application/(rss|atom)\\+xml", RegexOption.IGNORE_CASE).containsMatchIn(t)) null
        else attr(t, "href")?.let { resolveUrl(base, it) }
    }.distinct().sortedBy { it.contains("comment", true) }.toList()

private fun attr(tag: String, name: String): String? =
    Regex("\\b$name\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)'|([^\\s>]+))", RegexOption.IGNORE_CASE).find(tag)
        ?.let { m -> unescape(m.groupValues.drop(1).first { it.isNotEmpty() || m.groupValues.drop(1).all(String::isEmpty) }) }

/** "r/italy", "/r/italy" o un indirizzo di reddit → nome del subreddit. */
fun subreddit(input: String): String? =
    (Regex("^/?r/([A-Za-z0-9_]{2,21})/?$").find(input.trim())
        ?: Regex("^(?:https?://)?(?:[a-z]+\\.)?reddit\\.com/r/([A-Za-z0-9_]{2,21})(?:[/?].*)?$").find(input.trim()))
        ?.groupValues?.get(1)

/** "1.0.0-beta.3" < "1.0.0" < "1.0.0.21" < "1.0.1". Negativo se [a] è più vecchia. */
fun compareVersions(a: String, b: String): Int {
    fun nums(s: String) = Regex("\\d+").findAll(s).map { it.value.toLong() }.toList()
    fun cmp(x: List<Long>, y: List<Long>): Int { for (i in 0 until maxOf(x.size, y.size)) { val d = (x.getOrElse(i) { 0 }).compareTo(y.getOrElse(i) { 0 }); if (d != 0) return d }; return 0 }
    val base = cmp(nums(a.substringBefore('-')), nums(b.substringBefore('-')))
    if (base != 0) return base
    val pa = a.substringAfter('-', ""); val pb = b.substringAfter('-', "")
    return if (pa.isEmpty() || pb.isEmpty()) pb.length.compareTo(pa.length) else cmp(nums(pa), nums(pb))
}

/** Righe delle novità nella lingua richiesta; se manca, in inglese. */
fun notesFor(text: String, language: String): List<String> {
    val sections = text.replace("\r", "").split(Regex("(?m)^## ")).drop(1).associate { it.substringBefore('\n').trim().lowercase() to it.substringAfter('\n') }
    val body = sections[if (language == "it") "italiano" else "english"] ?: sections["english"] ?: text
    return body.lines().map { it.trim() }.filter { it.isNotEmpty() }
}

sealed interface AddonLink {
    /** Pagina del catalogo Mozilla: il file va chiesto al catalogo. */
    data class Page(val slug: String) : AddonLink
    data class File(val url: String) : AddonLink
    data object Chrome : AddonLink
}

fun addonLink(input: String): AddonLink? {
    val url = input.trim().let { if (it.contains("://")) it else "https://$it" }
    val uri = try { URI(url) } catch (_: Exception) { return null }
    val host = uri.host?.lowercase() ?: return null
    if (uri.scheme != "https") return null
    if (host == "chromewebstore.google.com" || host == "chrome.google.com") return AddonLink.Chrome
    if (host == "addons.mozilla.org") Regex("/addon/([^/]+)").find(uri.rawPath.orEmpty())?.let { return AddonLink.Page(it.groupValues[1]) }
    return if (xpiName(url) != null) AddonLink.File(rawFile(url)) else null
}

/** Nome del file .xpi a cui punta il link, nel percorso o in un parametro (GitFlic: blob/raw?file=nome.xpi). */
fun xpiName(url: String): String? {
    val u = url.substringBefore('#')
    val parts = listOf(u.substringBefore('?')) + u.substringAfter('?', "").split('&').map { it.substringAfter('=') }
    return parts.map { try { java.net.URLDecoder.decode(it.replace("+", "%2B"), "UTF-8") } catch (_: Exception) { it } }
        .firstOrNull { it.endsWith(".xpi", true) }?.trimEnd('/')?.substringAfterLast('/')
}

/** Dalla pagina che mostra un file al file vero: GitHub, GitFlic, GitLab, Codeberg. */
private fun rawFile(url: String): String = url
    .replace(Regex("^(https://(?:www\\.)?github\\.com/[^/]+/[^/]+)/blob/", RegexOption.IGNORE_CASE), "$1/raw/")
    .replace(Regex("^(https://gitflic\\.ru/project/[^/]+/[^/]+/blob)(?=\\?)", RegexOption.IGNORE_CASE), "$1/raw")
    .replace(Regex("^(https://[^/]+/.+/-)/blob/", RegexOption.IGNORE_CASE), "$1/raw/")
    .replace(Regex("^(https://codeberg\\.org/[^/]+/[^/]+)/src/", RegexOption.IGNORE_CASE), "$1/raw/")

/** Pagina di un progetto GitHub o GitFlic; [tag]: la release scelta. */
class CodeProject(val host: String, val owner: String, val name: String, val tag: String?, val url: String)

fun codeProject(input: String): CodeProject? {
    val url = input.trim().let { if (it.contains("://")) it else "https://$it" }
    Regex("^https://(?:www\\.)?github\\.com/([\\w.-]+)/([\\w.-]+?)(?:\\.git)?(?:/([^?#]*))?(?:[?#].*)?$", RegexOption.IGNORE_CASE).find(url)?.let { m ->
        val (o, n, rest) = m.destructured
        if (o.lowercase() in setOf("topics", "search", "settings", "marketplace", "orgs", "sponsors")) return null
        return CodeProject("github.com", o, n, Regex("^releases/(?:tag|expanded_assets)/([^/]+)").find(rest)?.groupValues?.get(1), url)
    }
    Regex("^https://gitflic\\.ru/project/([\\w.-]+)/([\\w.-]+)", RegexOption.IGNORE_CASE).find(url)?.let { return CodeProject("gitflic.ru", it.groupValues[1], it.groupValues[2], null, url) }
    return null
}

/** Indirizzo del progetto GitHub o GitFlic a cui appartiene un link. */
fun addonHome(url: String): String? = codeProject(url)?.let { if (it.host == "github.com") "https://github.com/${it.owner}/${it.name}" else "https://gitflic.ru/project/${it.owner}/${it.name}" }

/** Tra i file di un progetto, il più recente della stessa estensione: conta il nome senza la versione. */
fun sameAddon(urls: List<String>, last: String): String? {
    fun stem(u: String) = xpiName(u).orEmpty().lowercase().removeSuffix(".xpi").replace(Regex("latest|[vb]?\\d+|rc|beta|[^\\p{L}]"), "")
    return newestFirst(urls.filter { stem(it) == stem(last) }).firstOrNull() ?: urls.singleOrNull()
}

/** I file .xpi collegati in una pagina. */
fun xpiLinks(html: String, base: String): List<String> = Regex("href\\s*=\\s*[\"']([^\"']+)[\"']", RegexOption.IGNORE_CASE).findAll(html)
    .map { resolveUrl(base, it.groupValues[1].replace("&amp;", "&")) }.mapNotNull { (addonLink(it) as? AddonLink.File)?.url }.distinctBy { xpiKey(it) }.toList()

/** GitFlic ripete lo stesso file con e senza commit. */
private fun xpiKey(url: String) = if (url.startsWith("https://gitflic.ru/") && "file=" in url) url.substringBefore('?') + Regex("[?&]file=([^&]+)").find(url)?.groupValues?.get(1) else url

/** "latest" davanti, poi dalla versione più alta. */
fun newestFirst(urls: List<String>): List<String> = urls.sortedWith { a, b ->
    val x = xpiName(a).orEmpty(); val y = xpiName(b).orEmpty()
    val l = ("latest" in y.lowercase()).compareTo("latest" in x.lowercase())
    if (l != 0) l else compareVersions(y.replace('-', '.').removeSuffix(".xpi"), x.replace('-', '.').removeSuffix(".xpi"))
}

/** I risultati di Bing Notizie passano da un reindirizzamento che contiene il link vero. */
fun directLink(url: String): String {
    if (!Regex("^https?://(www\\.)?bing\\.com/news/apiclick", RegexOption.IGNORE_CASE).containsMatchIn(url)) return url
    val real = Regex("[?&]url=([^&]+)").find(url)?.groupValues?.get(1) ?: return url
    return try { java.net.URLDecoder.decode(real, "UTF-8") } catch (_: Exception) { url }
}

fun isGoogleNews(url: String) = url.startsWith("https://news.google.com/")

fun parseDuration(s: String): Int? {
    val p = s.trim().split(':').map { it.toDoubleOrNull()?.toInt() ?: return null }
    return if (p.size > 3) null else p.fold(0) { acc, v -> acc * 60 + v }
}

fun isYouTube(url: String) = Regex("^https?://(?:[a-z]+\\.)?(?:youtube\\.com|youtu\\.be)/", RegexOption.IGNORE_CASE).containsMatchIn(url)
private const val YT_FEED = "https://www.youtube.com/feeds/videos.xml?channel_id="

/** Indirizzo di un canale con l'identificativo in chiaro → feed. */
fun youtubeFeed(url: String): String? =
    if (isYouTube(url)) Regex("/channel/(UC[\\w-]{22})").find(url)?.let { YT_FEED + it.groupValues[1] } else null

private fun channelInPage(html: String, base: String): String? =
    if (!isYouTube(base)) null
    else (Regex("youtube\\.com/channel/(UC[\\w-]{22})\"").find(html))?.let { YT_FEED + it.groupValues[1] }

// ---------- Social aperti e tipi di fonte ----------

private const val HOST = "([a-z0-9-]+(?:\\.[a-z0-9-]+)+)"

/** Indirizzo o nome di Lemmy, Mastodon o Bluesky → feed pubblico; null se non è uno di questi. */
fun socialFeed(input: String): String? {
    val t = input.trim().removeSuffix("/")
    fun m(rx: String) = Regex("^$rx$", RegexOption.IGNORE_CASE).find(t)?.groupValues
    // Lemmy: !comunità@server, oppure server/c/comunità
    m("!([\\w.]+)@$HOST")?.let { return "https://${it[2].lowercase()}/feeds/c/${it[1]}.xml?sort=Active" }
    m("https?://$HOST/c/([\\w.]+(?:@$HOST)?)")?.let { return "https://${it[1].lowercase()}/feeds/c/${it[2]}.xml?sort=Active" }
    // Bluesky
    m("(?:https?://)?bsky\\.app/profile/([\\w.:-]+)")?.let { return "https://bsky.app/profile/${it[1]}/rss" }
    m("@([\\w-]+\\.bsky\\.social)")?.let { return "https://bsky.app/profile/${it[1]}/rss" }
    // Mastodon: @nome@server
    m("@([\\w.-]+)@$HOST")?.let { return "https://${it[2].lowercase()}/@${it[1]}.rss" }
    return null
}

enum class SourceKind { NEWS, VIDEO, PODCAST, TOPIC, SOCIAL, SAVED }
const val SAVED_FEED = "albyrss:saved"

fun sourceKind(feedUrl: String, audio: Boolean): SourceKind = when {
    feedUrl == SAVED_FEED -> SourceKind.SAVED
    audio -> SourceKind.PODCAST
    isYouTube(feedUrl) -> SourceKind.VIDEO
    isGoogleNews(feedUrl) -> SourceKind.TOPIC
    Regex("/feeds/c/|^https://bsky\\.app/profile/|/@[\\w.-]+\\.rss$").containsMatchIn(feedUrl) -> SourceKind.SOCIAL
    else -> SourceKind.NEWS
}

/** Sceglie a turno tra le fonti, così un giornale molto attivo non copre gli altri. */
fun <T> takeTurns(items: List<T>, limit: Int, source: (T) -> Any): List<T> {
    val queues = items.groupBy(source).values.map { ArrayDeque(it) }
    val out = mutableListOf<T>()
    while (out.size < limit && queues.any { it.isNotEmpty() }) for (q in queues) if (out.size < limit) q.removeFirstOrNull()?.let(out::add)
    return out
}

// ---------- Parole, doppioni, lingua, frasi ----------

/** Minuscole, senza accenti, solo lettere e cifre separate da uno spazio. */
fun normalize(s: String): String =
    java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "").lowercase(Locale.ROOT)
        .replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim()

/** Vero se nel testo c'è almeno una delle parole o frasi separate da virgola, per intero. */
fun matchesWords(words: String, text: String): Boolean {
    val t = " ${normalize(text)} "
    return words.split(',').map(::normalize).any { it.isNotEmpty() && " $it " in t }
}

/** Parole significative di un titolo. */
fun titleKey(title: String): Set<String> =
    normalize(title).split(' ').filter { it.length > 2 || it.any(Char::isDigit) }.toSet()

/** Stessa notizia: titoli quasi uguali e nessun numero diverso ("Puntata 12" non è "Puntata 13"). */
fun sameStory(a: Set<String>, b: Set<String>): Boolean {
    if (a.size < 4 || b.size < 4) return false
    val common = a.count { it in b }
    if (common.toDouble() / (a.size + b.size - common) < 0.6) return false
    return a.filter { w -> w.any(Char::isDigit) }.toSet() == b.filter { w -> w.any(Char::isDigit) }.toSet()
}

private val COMMON = mapOf(
    "it" to "il lo la gli le di che non una per con del della sono anche piu nel alla come dei",
    "en" to "the of and to in is that for it with was on are as by this from have has",
    "fr" to "le les des et est une dans pour qui sur pas au avec du par plus cette sont",
    "es" to "el los las de que y en una por con para del se es como mas pero su al",
    "de" to "der die das und ist nicht mit ein eine den von zu auf im dem fur sich auch",
).mapValues { it.value.split(' ').toSet() }

private val WALL = Regex("cookie|profilazione|tracciamento|consentless|tracking", RegexOption.IGNORE_CASE)
private val WALL_ASK = Regex("accett|abbon|consens|accept|subscri|reject|rifiut", RegexOption.IGNORE_CASE)

/** Il sito ha mostrato la richiesta sui cookie al posto dell'articolo. */
fun cookieWall(blocks: List<Block>): Boolean {
    val start = blocks.filterIsInstance<Block.Text>().joinToString(" ") { plainText(it.html) }.take(700)
    return WALL.findAll(start).count() >= 2 && WALL_ASK.findAll(start).count() >= 2
}

/** Stesso articolo, a parte protocollo, parametri e barra finale. */
fun samePage(a: String, b: String): Boolean {
    fun key(u: String) = u.substringBefore('#').substringBefore('?').substringAfter("://").removePrefix("www.").trimEnd('/')
    return key(a) == key(b)
}

/** Un link dentro un articolo che si può leggere come testo; video, social, file e pagine iniziali vanno nel browser. */
fun readable(url: String): Boolean {
    val m = Regex("^https?://([^/?#]+)([^?#]*)", RegexOption.IGNORE_CASE).find(url) ?: return false
    val host = m.groupValues[1].lowercase().removePrefix("www.").removePrefix("m."); val path = m.groupValues[2].trimEnd('/')
    if (path.isEmpty() || isYouTube(url) || addonLink(url) != null) return false
    if (Regex("\\.(pdf|zip|apk|xpi|jpe?g|png|gif|webp|svg|mp3|mp4|m3u8|docx?|xlsx?|pptx?|xml|rss)$", RegexOption.IGNORE_CASE).containsMatchIn(path)) return false
    return APPS.none { host == it || host.endsWith(".$it") }
}
private val APPS = listOf("reddit.com", "redd.it", "x.com", "twitter.com", "t.co", "facebook.com", "fb.com", "instagram.com", "threads.net", "threads.com", "tiktok.com", "t.me", "wa.me", "whatsapp.com",
    "linkedin.com", "pinterest.com", "spotify.com", "twitch.tv", "vimeo.com", "play.google.com", "apps.apple.com", "maps.google.com", "maps.app.goo.gl", "amazon.it", "amazon.com", "amzn.to")

fun guessLanguage(text: String): String? {
    val words = normalize(text.take(4000)).split(' ')
    val best = COMMON.mapValues { (_, set) -> words.count { it in set } }.maxBy { it.value }
    return best.key.takeIf { best.value * 12 >= words.size && words.size >= 4 }
}

/** Testo per la ricerca: minuscolo e senza accenti. */
fun fold(s: String): String = java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "").lowercase()

/** La parola toccata. "l'accesso" vale due parole, "don't" una sola; numeri come 3,5 restano interi. */
fun wordAt(text: String, offset: Int): IntRange? {
    fun part(i: Int) = i in text.indices && (text[i].isLetterOrDigit() || text[i].isSurrogate() || Character.getType(text[i]) == Character.NON_SPACING_MARK.toInt())
    fun apostrophe(i: Int) = i in text.indices && text[i] in "'’"
    var at = offset.coerceIn(0, (text.length - 1).coerceAtLeast(0))
    if (!part(at)) at--
    if (!part(at)) return null
    if (Character.isIdeographic(text.codePointAt(at)) || Character.UnicodeBlock.of(text[at]) in setOf(Character.UnicodeBlock.HIRAGANA, Character.UnicodeBlock.KATAKANA, Character.UnicodeBlock.THAI)) {
        val b = java.text.BreakIterator.getWordInstance(); b.setText(text)
        val end = b.following(at); return b.previous() until (if (end < 0) text.length else end)
    }
    fun start(i: Int): Int { var s = i; while (part(s - 1) || (s >= 2 && text[s - 1] in ".," && text[s].isDigit() && text[s - 2].isDigit())) s--; return s }
    fun end(i: Int): Int { var e = i; while (part(e + 1) || (e + 2 in text.indices && text[e + 1] in ".," && text[e].isDigit() && text[e + 2].isDigit())) e++; return e }
    var s = start(at); var e = end(at)
    val tails = setOf("t", "s", "d", "m", "ll", "re", "ve")
    if (apostrophe(e + 1) && part(e + 2)) { val f = end(e + 2); if (text.substring(e + 2, f + 1).lowercase() in tails) e = f }
    else if (apostrophe(s - 1) && part(s - 2) && text.substring(s, e + 1).lowercase() in tails) s = start(s - 2)
    return s..e
}

/** Le lettere subito prima di un'evidenziazione: servono a ritrovare quella parola e non un'altra uguale. */
fun placeOf(text: String, start: Int): String = ("\n" + text).substring((start + 1 - 30).coerceAtLeast(0), start + 1)

/** Dove si trova un'evidenziazione in questo paragrafo; null se è altrove. */
fun markRange(text: String, quote: String, place: String): IntRange? {
    if (quote.isEmpty()) return null
    val at = if (place.isEmpty()) text.indexOf(quote) else ("\n" + text).indexOf(place + quote).let { if (it < 0) -1 else it + place.length - 1 }
    return if (at < 0) null else at until at + quote.length
}

fun sentenceRange(text: String, offset: Int): IntRange? {
    val s = sentenceAt(text, offset)
    if (s.isEmpty()) return null
    // Tra frasi identiche quella che contiene il punto toccato.
    val pos = offset.coerceIn(0, text.length - 1)
    var at = text.indexOf(s); var best = at
    while (at in 0..pos) { best = at; at = text.indexOf(s, at + 1) }
    return best until best + s.length
}

/** La frase che contiene la posizione toccata. */
fun sentenceAt(text: String, offset: Int): String {
    if (text.isBlank()) return ""
    val it = java.text.BreakIterator.getSentenceInstance()
    it.setText(text)
    val pos = offset.coerceIn(0, text.length - 1)
    val end = it.following(pos)
    val start = it.previous()
    return text.substring(start.coerceAtLeast(0), if (end < 0) text.length else end).trim()
}

/** Pezzi abbastanza corti per la sintesi vocale, tagliati a fine frase. */
fun speechChunks(title: String, blocks: List<Block>): List<String> {
    val out = mutableListOf(title)
    for (b in blocks) if (b is Block.Text) {
        val sb = StringBuilder()
        for (s in plainText(b.html).split(Regex("(?<=[.!?…;:])\\s+"))) for (part in s.chunked(1500)) {
            if (sb.isNotEmpty() && sb.length + part.length > 600) { out += sb.toString(); sb.setLength(0) }
            if (sb.isNotEmpty()) sb.append(' ')
            sb.append(part)
        }
        if (sb.isNotEmpty()) out += sb.toString()
    }
    return out.filter { it.any(Char::isLetterOrDigit) }
}

fun plainText(html: String): String = unescape(
    unescape(html).replace(Regex("<(script|style)\\b.*?</\\1>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)), " ")
        .replace(Regex("</?[a-zA-Z!][^>]*>"), " ")
).replace('\u00A0', ' ').replace(Regex("\\s+"), " ").trim()

// ---------- Traduzione ----------

/** I link di un paragrafo: indirizzo e parole. */
fun anchors(html: String): List<Pair<String, String>> = Regex("<a href=\"([^\"]*)\">(.*?)</a>", RegexOption.DOT_MATCHES_ALL).findAll(html)
    .map { unescape(it.groupValues[1]) to plainText(it.groupValues[2]) }.filter { it.second.isNotEmpty() }.toList()

/** Rimette i link nel testo tradotto, dove si ritrova una delle forme possibili delle loro parole. */
fun relink(text: String, links: List<Pair<String, List<String>>>): String {
    val spans = mutableListOf<Pair<IntRange, String>>()
    fun letter(i: Int) = i in text.indices && text[i].isLetterOrDigit()
    for ((url, forms) in links) for (form in forms.map { it.trim().trimEnd('.', ',', ';', ':') }.filter { it.isNotEmpty() }) {
        var at = text.indexOf(form, ignoreCase = true)
        while (at >= 0) {
            val r = at until at + form.length
            if (!(letter(at - 1) && letter(at)) && !(letter(r.last) && letter(r.last + 1)) && spans.none { it.first.first <= r.last && r.first <= it.first.last }) { spans += r to url; break }
            at = text.indexOf(form, at + 1, ignoreCase = true)
        }
        if (at >= 0) break
    }
    val out = StringBuilder(); var pos = 0
    for ((r, url) in spans.sortedBy { it.first.first }) {
        out.append(esc(text.substring(pos, r.first))).append("<a href=\"").append(esc(url)).append("\">").append(esc(text.substring(r))).append("</a>")
        pos = r.last + 1
    }
    return out.append(esc(text.substring(pos))).toString()
}

// ---------- OPML ----------

fun parseOpml(text: String): List<OpmlFeed> {
    val out = mutableListOf<OpmlFeed>()
    val folders = ArrayDeque<String?>()
    saxParse(repair(text), object : DefaultHandler() {
        override fun startElement(uri: String?, local: String?, q: String?, a: Attributes) {
            if (tagName(local, q) != "outline") return
            val name = a.getValue("title") ?: a.getValue("text") ?: ""
            val url = a.getValue("xmlUrl")
            if (url != null) { out += OpmlFeed(name, url, folders.lastOrNull { it != null }.orEmpty()); folders.addLast(null) }
            else folders.addLast(name)
        }
        override fun endElement(uri: String?, local: String?, q: String?) {
            if (tagName(local, q) == "outline") folders.removeLastOrNull()
        }
    })
    return out.distinctBy { it.url }
}

fun writeOpml(feeds: List<OpmlFeed>): String = buildString {
    append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<opml version=\"1.0\">\n<head><title>AlbyRSS</title></head>\n<body>\n")
    for ((folder, list) in feeds.groupBy { it.folder }) {
        if (folder.isNotEmpty()) append("<outline text=\"${esc(folder)}\" title=\"${esc(folder)}\">\n")
        for (f in list) append("<outline type=\"rss\" text=\"${esc(f.title)}\" title=\"${esc(f.title)}\" xmlUrl=\"${esc(f.url)}\"/>\n")
        if (folder.isNotEmpty()) append("</outline>\n")
    }
    append("</body>\n</opml>\n")
}

// ---------- HTML → blocchi per la schermata di lettura ----------

enum class TextKind { P, H, QUOTE, LI, PRE }
sealed interface Block {
    data class Text(val html: String, val kind: TextKind) : Block
    /** [fallback]: l'indirizzo dato dal sito, se [url] è una versione più grande ricavata da quello. */
    data class Image(val url: String, val fallback: String? = null) : Block
}

private val TOKEN = Regex("<!--.*?-->|</?[a-zA-Z][^>]*>|[^<]+|<", RegexOption.DOT_MATCHES_ALL)
private val DROP = Regex("<(script|style|noscript|iframe|svg|form|button|head)\\b.*?</\\1>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
private val INLINE = mapOf("b" to "b", "strong" to "b", "i" to "i", "em" to "i", "u" to "u", "sub" to "sub", "sup" to "sup", "code" to "tt", "tt" to "tt")
private val KEEP_GOING = setOf("span", "font", "small", "abbr", "time", "mark", "picture", "source", "label", "cite", "q", "s", "wbr", "ins", "del")

/** Il più grande tra gli indirizzi di srcset, senza esagerare; null se non ce ne sono. */
fun largest(srcset: String, max: Int = 2048): Pair<String, Int>? {
    val all = Regex("(\\S*[^,\\s])(?:\\s+([\\d.]+)([wx]))?\\s*(?:,|$)").findAll(srcset.trim()).filter { !it.groupValues[1].startsWith("data:") }.map { m ->
        val n = m.groupValues[2].toFloatOrNull() ?: 1f
        m.groupValues[1] to (if (m.groupValues[3] == "w") n else n * 600).toInt()
    }.toList()
    return all.filter { it.second <= max }.maxByOrNull { it.second } ?: all.minByOrNull { it.second }
}

/** Miniature di cui si conosce l'indirizzo della versione grande. */
fun sharper(url: String): String? {
    Regex("^(https://ichef\\.bbci\\.co\\.uk/(?:news|ace/(?:standard|ws))/)(\\d+)(/.+)").find(url)?.let { m ->
        return if (m.groupValues[2].toInt() < 976) m.groupValues[1] + "976" + m.groupValues[3] else null
    }
    Regex("^(https://www\\.ansa\\.it/webimages/img_)(\\d+)x\\d+(/.+)").find(url)?.let { m ->
        return if (m.groupValues[2].toInt() < 700) m.groupValues[1] + "1280x720" + m.groupValues[3] else null
    }
    val wp = Regex("(/uploads/.+)-(\\d{2,4})x\\d{2,4}(\\.(?:jpe?g|png|webp))(?=$|\\?)", RegexOption.IGNORE_CASE)
    val m = wp.find(url) ?: return null
    return if (m.groupValues[2].toInt() < 1000) url.replaceRange(m.range, m.groupValues[1] + m.groupValues[3]) else null
}

/** Riquadri vuoti che i siti mostrano finché la foto vera non arriva. */
private val EMPTY = Regex("placeholder|/(spacer|blank|pixel|transparent|1x1)\\.(gif|png)", RegexOption.IGNORE_CASE)

private fun picture(tag: String, base: String?, linked: String?): Block.Image? {
    if (attr(tag, "width") == "1" || attr(tag, "height") == "1") return null
    val src = attr(tag, "src")?.takeIf { it.isNotBlank() && !it.startsWith("data:") } ?: attr(tag, "data-src")
    val set = listOfNotNull(attr(tag, "srcset"), attr(tag, "data-srcset")).joinToString(", ").takeIf { it.isNotBlank() }?.let { largest(it) }?.first
    val best = (linked?.takeIf { Regex("\\.(jpe?g|png|webp)$", RegexOption.IGNORE_CASE).containsMatchIn(it.substringBefore('?')) } ?: set ?: src)?.let { resolveUrl(base, it) } ?: return null
    if (!best.startsWith("http") || EMPTY.containsMatchIn(best)) return null
    val plain = src?.let { resolveUrl(base, it) }?.takeIf { it.startsWith("http") }
    val big = sharper(best)
    return Block.Image(big ?: best, if (big != null) best else plain?.takeIf { it != best })
}

fun htmlToBlocks(html: String, base: String?): List<Block> {
    val out = mutableListOf<Block>()
    val cur = StringBuilder()
    var linked: String? = null
    var heading = false; var quote = 0; var li = false; var pre = false
    fun flush() {
        val s = cur.toString().replace(Regex("^(\\s|<br>)+|(\\s|<br>)+$"), "")
        cur.setLength(0)
        if (plainText(s).isEmpty()) return
        out += Block.Text(s, when { pre -> TextKind.PRE; heading -> TextKind.H; li -> TextKind.LI; quote > 0 -> TextKind.QUOTE; else -> TextKind.P })
    }
    for (m in TOKEN.findAll(DROP.replace(html, " "))) {
        val t = m.value
        if (t.startsWith("<!--")) continue
        if (t.length < 2 || t[0] != '<') {
            cur.append(when { t == "<" -> "&lt;"; pre -> t.replace("\n", "<br>").replace(" ", "\u00A0"); else -> t.replace(Regex("\\s+"), " ") })
            continue
        }
        val close = t[1] == '/'
        val name = t.drop(if (close) 2 else 1).takeWhile { it.isLetterOrDigit() }.lowercase()
        when {
            name in INLINE -> cur.append(if (close) "</" else "<").append(INLINE[name]).append('>')
            name == "a" -> if (close) { linked = null; cur.append("</a>") } else {
                val href = attr(t, "href")?.let { resolveUrl(base, it) }
                linked = href
                cur.append(if (href != null && href.startsWith("http")) "<a href=\"${esc(href)}\">" else "<a>")
            }
            name == "br" -> cur.append("<br>")
            name == "img" -> {
                val pic = picture(t, base, linked)
                if (pic != null) { flush(); if (out.none { it is Block.Image && it.url == pic.url }) out += pic }
            }
            name in KEEP_GOING -> {}
            else -> {
                flush()
                when (name) {
                    "h1", "h2", "h3", "h4", "h5", "h6" -> heading = !close
                    "blockquote" -> quote = (quote + if (close) -1 else 1).coerceAtLeast(0)
                    "li" -> li = !close
                    "pre" -> pre = !close
                }
            }
        }
    }
    flush()
    return out
}

// ---------- Icone delle cartelle ----------

/** [group]: titolo della sezione nel selettore; [words]: per cercarla e per proporla dal nome della cartella. */
class IconInfo(val name: String, val group: Int, val words: List<String>)

private const val ICON_WORDS = """
Newspaper|0|giornali giornale notizie news quotidiani attualita stampa newspapers press
Campaign|0|annunci breaking ultima ora comunicati announcements
Public|0|mondo esteri internazionale world global internazionali estero
Flag|0|italia nazionale interni nazione country national paese
LocationCity|0|citta roma milano napoli torino cronaca locale local city regione regionale
LocationOn|0|luogo zona vicino posti places near
HowToVote|0|politica elezioni voto politics elections
AccountBalance|0|istituzioni governo parlamento stato government unione europa europe
Gavel|0|giustizia diritto legge leggi law legal
RecordVoiceOver|0|opinioni editoriali commenti opinion voci interviste
TrendingUp|1|economia finanza borsa mercati economy finance markets investimenti
Euro|1|euro soldi risparmio denaro
AttachMoney|1|dollaro money cash
Savings|1|risparmi budget savings
CurrencyBitcoin|1|crypto criptovalute bitcoin blockchain
Work|1|lavoro work jobs carriera
Business|1|aziende imprese business industria companies
ShoppingCart|1|shopping acquisti spesa
LocalOffer|1|offerte sconti deals coupon
Home|1|casa immobiliare home arredamento
Computer|2|tecnologia tech informatica computer pc hardware technology
Smartphone|2|smartphone telefoni cellulari mobile phone
Android|2|android google
Code|2|programmazione sviluppo codice coding dev developer software
SmartToy|2|ai ia robot intelligenza artificiale
Security|2|sicurezza privacy security cyber
Memory|2|chip processori elettronica electronics
Cloud|2|cloud server hosting
Extension|2|estensioni extension addon plugin firefox
Language|2|internet web siti browser
Science|3|scienza scienze science ricerca chimica
RocketLaunch|3|spazio space nasa astronomia razzi
Biotech|3|biologia biotech genetica
Psychology|3|psicologia mente psychology filosofia
Calculate|3|matematica math fisica
School|3|scuola universita istruzione studio education school
Lightbulb|3|idee curiosita ideas invenzioni
Eco|3|ambiente ecologia clima environment climate green sostenibilita
WbSunny|3|meteo tempo weather
MedicalServices|3|salute medicina health medical sanita
SportsSoccer|4|calcio sport sports football soccer fantacalcio
SportsBasketball|4|basket nba basketball pallacanestro
SportsTennis|4|tennis padel
SportsMotorsports|4|formula motogp f1 motori motorsport
SportsVolleyball|4|volley pallavolo
SportsRugby|4|rugby
DirectionsBike|4|ciclismo bici cycling bike
DownhillSkiing|4|sci neve ski snowboard
Pool|4|nuoto piscina swimming
FitnessCenter|4|palestra fitness allenamento gym
EmojiEvents|4|trofei gare olimpiadi champions
Movie|5|cinema film movies
LiveTv|5|tv televisione serie series streaming
MusicNote|5|musica music concerti
Headphones|5|audio ascolto
Mic|5|podcast radio
TheaterComedy|5|teatro comicita spettacolo theater umorismo satira
Palette|5|arte design art grafica
PhotoCamera|5|fotografia foto photography
AutoStories|5|libri lettura books letteratura romanzi fumetti
HistoryEdu|5|storia history
SportsEsports|5|giochi videogiochi games gaming playstation xbox nintendo
Casino|5|boardgame giochi tavolo dadi
Forum|5|forum community comunita social discussioni
PlayCircle|5|video youtube canali
Restaurant|6|cucina cibo ricette food cooking recipes
LocalPizza|6|pizza
LocalCafe|6|caffe coffee bar
WineBar|6|vino wine birra
Flight|6|viaggi travel voli vacanze
BeachAccess|6|mare spiaggia beach estate
Hiking|6|montagna trekking escursioni hiking
DirectionsCar|6|auto macchine cars automobili
TwoWheeler|6|moto scooter motorcycle
Train|6|treni trasporti transport train
Pets|6|animali cani gatti pets animals
LocalFlorist|6|giardino piante fiori garden
Checkroom|6|moda fashion vestiti style stile
Spa|6|benessere bellezza wellness beauty
ChildCare|6|bambini famiglia kids family genitori
Handyman|6|faidate bricolage diy riparazioni
Church|6|chiesa religione vaticano religion
Folder|7|cartella folder
Star|7|preferiti importanti favorites stelle
Bookmark|7|segnalibri salvati bookmark
Favorite|7|cuore amore love
Bolt|7|veloci rapide energia
Whatshot|7|tendenze trending popolari hot
Visibility|7|daleggere vedere watch
Schedule|7|dopo later orario
Inbox|7|varie altro misc other
Tag|7|argomenti temi topics tag
RssFeed|7|rss feed blog
"""
val FOLDER_ICONS: List<IconInfo> = ICON_WORDS.trim().lines().map { l -> val (n, g, w) = l.split('|'); IconInfo(n, g.toInt(), w.split(' ')) }

private fun iconWords(s: String) = Regex("[\\p{L}\\p{N}]+").findAll(fold(s)).map { it.value }.toList()

/** L'icona più adatta al nome della cartella; null se non si capisce. */
fun guessIcon(folder: String): String? {
    for (w in iconWords(folder)) FOLDER_ICONS.find { w in it.words }?.let { return it.name }
    for (w in iconWords(folder)) if (w.length >= 5) FOLDER_ICONS.find { i -> i.words.any { it.length >= 5 && (it.startsWith(w.dropLast(1)) || w.startsWith(it.dropLast(1))) } }?.let { return it.name }
    return null
}

fun searchIcons(query: String): List<IconInfo> {
    val q = iconWords(query)
    return if (q.isEmpty()) FOLDER_ICONS else FOLDER_ICONS.filter { i -> q.all { w -> i.words.any { it.startsWith(w) } || i.name.lowercase().contains(w) } }
}
