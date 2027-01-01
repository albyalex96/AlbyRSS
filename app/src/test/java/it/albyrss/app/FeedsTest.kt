package it.albyrss.app

import org.junit.Assert.*
import org.junit.Test

class FeedsTest {
    @Test fun rssImperfetto() {
        val f = parseFeed("""
            <?xml version="1.0" encoding="UTF-8"?><!DOCTYPE rss [<!ENTITY x "y">]>
            <rss version="2.0" xmlns:media="m" xmlns:content="c"><channel><title>Primo piano</title><link/>
            <item><title><![CDATA[L'Italia & il resto]]></title><link>https://ex.it/a?b=1&c=2</link>
            <description>Perch&egrave; s&igrave;, A & B</description><pubDate>Mon, 28 Dec 2026 22:11:43 +0100</pubDate>
            <media:content url="https://ex.it/p.jpg" width="100"/><media:content url="https://ex.it/g.jpg" width="900"/>
            <content:encoded><![CDATA[<p>Uno</p><p>Due&nbsp;tre</p>]]></content:encoded></item>
            <item><title>Data GMT</title><guid>https://ex.it/2</guid><pubDate>Tue, 29 Dec 2026 06:21:36 GMT</pubDate></item>
            </channel></rss>""", "https://ex.it/feed")!!
        assertEquals("Primo piano", f.title)
        assertEquals(2, f.items.size)
        val i = f.items[0]
        assertEquals("L'Italia & il resto", i.title)
        assertEquals("https://ex.it/a?b=1&c=2", i.link)
        assertEquals("https://ex.it/g.jpg", i.image)
        assertEquals(1798492303000L, i.published)
        assertTrue(i.html.startsWith("<p>Uno"))
        assertEquals("https://ex.it/2", f.items[1].link)
        assertNotNull(f.items[1].published)
    }

    @Test fun atomXhtml() {
        val f = parseFeed("""<feed xmlns="http://www.w3.org/2005/Atom"><title>Blog</title><link rel="self" href="/x"/><link href="https://b.it/"/>
            <entry><title>T</title><id>1</id><link rel="alternate" href="/p/1"/><updated>2026-12-29T10:00:00Z</updated>
            <author><name>Anna</name></author><content type="xhtml"><div><p>Ciao <b>a</b> &lt;tutti&gt;</p></div></content></entry></feed>""", "https://b.it/atom")!!
        val i = f.items.single()
        assertEquals("https://b.it/p/1", i.link)
        assertEquals("Anna", i.author)
        assertEquals("<div><p>Ciao <b>a</b> &lt;tutti&gt;</p></div>", i.html)
        assertEquals("https://b.it/", f.site)
    }

    @Test fun paginaNormaleNonEFeed() = assertNull(parseFeed("<!doctype html><html><body>x</body></html>", "https://a.it"))

    @Test fun scoperta() = assertEquals(
        listOf("https://a.it/feed/", "https://a.it/comments/feed/"),
        discoverFeeds("""<link rel="alternate" type="application/rss+xml" href="/comments/feed/"><link rel='alternate' href='/feed/' type='application/rss+xml'>""", "https://a.it/x"))

    @Test fun reddit() {
        assertEquals("italy", subreddit("r/italy"))
        assertEquals("italy", subreddit("https://www.reddit.com/r/italy/comments/1/x"))
        assertNull(subreddit("https://ansa.it/r/italy"))
        assertNull(subreddit("ansa.it"))
    }

    @Test fun opmlAndataERitorno() {
        val l = listOf(OpmlFeed("A & \"B\"", "https://a.it/f?x=1&y=2", "News"), OpmlFeed("C", "https://c.it", ""))
        assertEquals(l, parseOpml(writeOpml(l)))
    }

    @Test fun blocchi() {
        val b = htmlToBlocks("""<h2>Titolo</h2><p>Ciao <strong>mondo</strong> <a href="/x?a=1&amp;b=2">link</a><script>if(a<b){}</script></p>
            <figure><img src="data:x" data-src="/i.jpg"><figcaption>Foto</figcaption></figure><ul><li>uno</li><li>due</li></ul><p> </p>testo sciolto""", "https://a.it/p/")
        assertEquals(listOf(
            Block.Text("Titolo", TextKind.H),
            Block.Text("Ciao <b>mondo</b> <a href=\"https://a.it/x?a=1&amp;b=2\">link</a>", TextKind.P),
            Block.Image("https://a.it/i.jpg"), Block.Text("Foto", TextKind.P),
            Block.Text("uno", TextKind.LI), Block.Text("due", TextKind.LI), Block.Text("testo sciolto", TextKind.P)), b)
    }

    @Test fun linkEstensioni() {
        assertEquals(AddonLink.Page("ublock-origin"), addonLink("https://addons.mozilla.org/it/firefox/addon/ublock-origin/?utm=1"))
        assertEquals(AddonLink.Page("darkreader"), addonLink("addons.mozilla.org/android/addon/darkreader"))
        assertEquals(AddonLink.File("https://github.com/a/b/releases/download/1/x.xpi"), addonLink(" https://github.com/a/b/releases/download/1/x.xpi "))
        assertEquals(AddonLink.Chrome, addonLink("https://chromewebstore.google.com/detail/x/abc"))
        assertNull(addonLink("http://a.it/x.xpi"))
        assertNull(addonLink("https://a.it/pagina"))
        assertNull(addonLink("ciao mondo"))
    }

    @Test fun parole() {
        assertTrue(matchesWords("calcio, serie a", "Oggi la Serie A riparte"))
        assertTrue(matchesWords("perche", "Perché no?"))
        assertFalse(matchesWords("arte", "La partenza"))
        assertFalse(matchesWords(" , ", "qualunque cosa"))
    }

    @Test fun doppioni() {
        fun same(a: String, b: String) = sameStory(titleKey(a), titleKey(b))
        assertTrue(same("Terremoto in Grecia, scossa di magnitudo 5.8", "Terremoto in Grecia: scossa di magnitudo 5.8 vicino Atene"))
        assertFalse(same("Il podcast della sera, puntata 12", "Il podcast della sera, puntata 13"))
        assertFalse(same("Meteo", "Meteo"))
        assertFalse(same("Il governo approva la manovra di bilancio", "La Juventus vince il derby di Torino"))
    }

    @Test fun lingua() {
        assertEquals("it", guessLanguage("Il presidente ha detto che non ci sono novità per la riforma della scuola"))
        assertEquals("en", guessLanguage("The president said that there is no news for the school reform in the country"))
        assertNull(guessLanguage("1 2 3 4 5 6 7 8 9"))
    }

    @Test fun fotoGrandi() {
        val b = htmlToBlocks("""<img src="/s.jpg" srcset="/a.jpg 204w, /b,c.jpg 1280w, /d.jpg 4000w"><a href="/big.jpg"><img src="/t.jpg"></a><a href="/x.html"><img src="data:x" data-src="/y.jpg"></a>
            <img src="https://z.it/app/uploads/2026/12/Grok-1-560x350.jpg"><img src="p.gif" width="1"><img src="/bbcx/grey-placeholder.png">""", "https://z.it/")
        assertEquals(listOf(Block.Image("https://z.it/b,c.jpg", "https://z.it/s.jpg"), Block.Image("https://z.it/big.jpg", "https://z.it/t.jpg"), Block.Image("https://z.it/y.jpg", null),
            Block.Image("https://z.it/app/uploads/2026/12/Grok-1.jpg", "https://z.it/app/uploads/2026/12/Grok-1-560x350.jpg")), b)
        assertEquals("https://w.it/w_120,c_limit/k.jpg", largest("https://w.it/w_120,c_limit/k.jpg 120w")?.first); assertEquals("b", largest("a, b 2x")?.first); assertNull(largest(""))
        assertEquals("https://ichef.bbci.co.uk/ace/standard/976/x/y.jpg", sharper("https://ichef.bbci.co.uk/ace/standard/240/x/y.jpg")); assertNull(sharper("https://ichef.bbci.co.uk/ace/branded_news/1200/x.jpg"))
        assertNull(sharper("https://z.it/uploads/a-1920x1080.jpg"))
    }

    @Test fun linkDaLeggere() {
        for (u in listOf("https://www.ansa.it/a/b.html", "http://blog.it/2026/post?x=1")) assertTrue(u, readable(u))
        for (u in listOf("https://www.ansa.it/", "https://ansa.it?x=1", "https://youtu.be/abc", "https://old.reddit.com/r/italy/", "https://x.com/a/status/1", "https://z.it/doc.PDF?dl=1", "mailto:a@b.it", "#nota",
            "https://addons.mozilla.org/it/firefox/addon/ublock-origin/")) assertFalse(u, readable(u))
        assertTrue(readable("https://netflix.com/notizia"))
    }

    @Test fun iconeCartelle() {
        for ((name, icon) in mapOf("Sport" to "SportsSoccer", "📰 Giornali" to "Newspaper", "Tecnologia" to "Computer", "Città" to "LocationCity", "Notizie tech" to "Newspaper", "Viaggio" to "Flight", "AI" to "SmartToy", "Scientifici" to null, "xyz" to null, "" to null))
            if (icon != null) assertEquals(name, icon, guessIcon(name)) else if (name != "Scientifici") assertNull(name, guessIcon(name))
        assertEquals(FOLDER_ICONS.size, FOLDER_ICONS.map { it.name }.toSet().size)
        assertTrue(searchIcons("calc").any { it.name == "SportsSoccer" }); assertEquals(FOLDER_ICONS, searchIcons(" ")); assertTrue(searchIcons("zzz").isEmpty())
    }

    @Test fun estensioniDaProgetti() {
        fun f(u: String) = (addonLink(u) as? AddonLink.File)?.url
        assertEquals("https://github.com/a/b/raw/main/dist/x.xpi", f("https://github.com/a/b/blob/main/dist/x.xpi"))
        assertEquals("https://gitflic.ru/project/a/b/blob/raw?file=dir%2Fx-1.2.xpi&branch=main", f("https://gitflic.ru/project/a/b/blob?file=dir%2Fx-1.2.xpi&branch=main"))
        assertEquals("https://gitflic.ru/project/a/b/blob/raw?file=x.xpi&inline=false&commit=abc", f("https://gitflic.ru/project/a/b/blob/raw?file=x.xpi&inline=false&commit=abc"))
        assertEquals("https://gitlab.com/a/b/-/raw/main/x.xpi", f("https://gitlab.com/a/b/-/blob/main/x.xpi")); assertEquals("https://codeberg.org/a/b/raw/branch/main/x.xpi", f("https://codeberg.org/a/b/src/branch/main/x.xpi"))
        assertEquals("x-1.2.xpi", xpiName("https://gitflic.ru/project/a/b/blob?file=dir%2Fx-1.2.xpi&branch=main")); assertNull(f("https://gitflic.ru/project/a/b"))
        codeProject("github.com/gorhill/uBlock")!!.let { assertEquals("gorhill/uBlock", it.owner + "/" + it.name); assertNull(it.tag) }
        assertEquals("1.60.0", codeProject("https://github.com/gorhill/uBlock/releases/tag/1.60.0")!!.tag); assertNull(codeProject("https://github.com/gorhill")); assertEquals("b", codeProject("https://github.com/a/b.git")!!.name)
        assertEquals("gitflic.ru", codeProject("https://gitflic.ru/project/a/b/release/123")!!.host); assertNull(codeProject("https://ansa.it/a/b"))
        val html = """<a href="/project/a/b/blob?file=x-1.9.xpi&amp;branch=main">1</a><a href='/project/a/b/blob?file=x-1.9.xpi&amp;commit=1'>1</a><a href="/project/a/b/blob?file=x-1.10.xpi&amp;branch=main">2</a><a href="/project/a/b/blob?file=x-latest.xpi">3</a><a href="/c">4</a>"""
        assertEquals(listOf("x-latest.xpi", "x-1.10.xpi", "x-1.9.xpi"), newestFirst(xpiLinks(html, "https://gitflic.ru/project/a/b")).map { xpiName(it) })
    }

    @Test fun aggiornamentoEstensioni() {
        val g = "https://gitflic.ru/project/a/b/blob/raw?file="
        assertEquals("https://gitflic.ru/project/a/b", addonHome(g + "x-1.2.xpi")); assertEquals("https://github.com/a/b", addonHome("https://github.com/a/b/releases/tag/1")); assertNull(addonHome("https://z.it/x.xpi"))
        val files = listOf(g + "x-1.2.xpi", g + "x-1.10.xpi", g + "altra-9.0.xpi")
        assertEquals(g + "x-1.10.xpi", sameAddon(files, g + "x-1.2.xpi")); assertEquals(g + "x-latest.xpi", sameAddon(files + (g + "x-latest.xpi"), g + "x-1.2.xpi"))
        assertNull(sameAddon(files, g + "terza-1.xpi")); assertEquals("https://z.it/n.xpi", sameAddon(listOf("https://z.it/n.xpi"), "https://z.it/o.xpi"))
        assertEquals("u/uBlock0_1.78.2.firefox.signed.xpi", sameAddon(listOf("u/uBlock0_1.78.2.firefox.signed.xpi"), "u/uBlock0_1.77.0.firefox.signed.xpi"))
    }

    @Test fun stessaPagina() {
        assertTrue(samePage("https://www.ansa.it/a/b.html?x=1#c", "http://ansa.it/a/b.html")); assertTrue(samePage("https://x.it/a/", "https://x.it/a"))
        assertFalse(samePage("https://www.ansa.it/a/b.html", "https://www.ansa.it/a/c.html"))
    }

    @Test fun linkTradotti() {
        val h = "See <a href=\"https://x.it/a?b=1&amp;c=2\">the <b>report</b></a> by <a href=\"https://x.it/n\">Ann</a>."
        assertEquals(listOf("https://x.it/a?b=1&c=2" to "the report", "https://x.it/n" to "Ann"), anchors(h))
        assertEquals("Vedi <a href=\"https://x.it/a?b=1&amp;c=2\">il rapporto</a> di Anna &amp; <a href=\"https://x.it/n\">Ann</a>.",
            relink("Vedi il rapporto di Anna & Ann.", listOf("https://x.it/a?b=1&c=2" to listOf("Il rapporto.", "the report"), "https://x.it/n" to listOf("Ann", "Ann"))))
        assertEquals("a &lt;b&gt;", relink("a <b>", listOf("https://x.it" to listOf("zzz", ""))))
    }

    @Test fun parolaToccata() {
        val t = "L’accesso all'app costa 3,5 euro. Don't panic: l'app è già qui, perché no? 日本"
        fun w(o: String, d: Int = 0) = wordAt(t, t.indexOf(o) + d)?.let { t.substring(it) }
        assertEquals("accesso", w("accesso", 3)); assertEquals("L", w("L")); assertEquals("all", w("all'")); assertEquals("app", w("app", 1))
        assertEquals("3,5", w("3,5")); assertEquals("3,5", w("3,5", 2)); assertEquals("Don't", w("Don")); assertEquals("Don't", w("Don", 4)); assertEquals("euro", w("euro", 3)); assertEquals("euro", w("euro", 4))
        assertEquals("perché", w("perch", 2)); assertNotNull(w("日"))
        assertNull(wordAt("", 0)); assertNull(wordAt(" . ", 1)); assertEquals(0..0, wordAt("a", 9))
        // La seconda "app" si ritrova al suo posto, non al posto della prima.
        val second = t.lastIndexOf("app"); val r = wordAt(t, second)!!
        assertEquals(r, markRange(t, "app", placeOf(t, r.first))); assertNotEquals(r, markRange(t, "app", ""))
        assertEquals(0..0, markRange(t, "L", placeOf(t, 0))); assertNull(markRange("altro paragrafo", "app", placeOf(t, r.first)))
        assertEquals(11..13, sentenceRange("Sì. Forse. Sì.", 12)); assertEquals(0..2, sentenceRange("Sì. Forse. Sì.", 1))
        assertEquals("perche e' cosi", fold("Perché è' COSÌ"))
    }

    @Test fun frasi() {
        val t = "Prima frase. Seconda frase, più lunga! Terza?"
        assertEquals("Prima frase.", sentenceAt(t, 0))
        assertEquals("Seconda frase, più lunga!", sentenceAt(t, 20))
        assertEquals("Terza?", sentenceAt(t, 999))
        assertEquals(listOf("T", "Uno. Due."), speechChunks("T", listOf(Block.Image("x"), Block.Text("<b>Uno.</b> Due.", TextKind.P))))
        assertTrue(speechChunks("T", listOf(Block.Text("parola. ".repeat(500), TextKind.P))).all { it.length <= 700 })
    }

    @Test fun podcastYoutubeBing() {
        val f = parseFeed("""<rss><channel><title>P</title><item><title>E1</title><guid>a</guid><itunes:duration>1:02:03</itunes:duration>
            <enclosure url="https://p.it/1.mp3?x=1&y=2" type="audio/mpeg"/><itunes:image href="https://p.it/c.jpg"/></item>
            <item><title>N</title><link>http://www.bing.com/news/apiclick.aspx?ref=FexRss&amp;url=https%3a%2f%2fwww.ansa.it%2fa%3fb%3d1&amp;c=2</link></item></channel></rss>""", "https://p.it/f")!!
        assertEquals("https://p.it/1.mp3?x=1&y=2", f.items[0].audio)
        assertEquals(3723, f.items[0].duration)
        assertEquals("https://p.it/c.jpg", f.items[0].image)
        assertEquals("https://www.ansa.it/a?b=1", f.items[1].link)
        val y = parseFeed("""<feed><title>C</title><entry><id>yt:1</id><title>V</title><link rel="alternate" href="https://www.youtube.com/watch?v=1"/>
            <media:group><media:title>V</media:title><media:thumbnail url="https://i.ytimg.com/1.jpg"/><media:description>Riga 1
Riga 2</media:description></media:group></entry></feed>""", "https://www.youtube.com/feeds/videos.xml")!!.items.single()
        assertEquals("https://i.ytimg.com/1.jpg", y.image)
        assertEquals("Riga 1<br>Riga 2", y.html)
        val id = "UC" + "a".repeat(22)
        assertEquals("https://www.youtube.com/feeds/videos.xml?channel_id=$id", youtubeFeed("https://m.youtube.com/channel/$id/videos"))
        assertEquals("https://www.youtube.com/feeds/videos.xml?channel_id=$id",
            discoverFeeds("""<link rel="canonical" href="https://www.youtube.com/channel/$id">""", "https://www.youtube.com/@x").single())
    }

    @Test fun googleNews() {
        val i = parseFeed("""<rss><channel><title>x</title><item><title>Musetti in finale - Il Messaggero</title><link>https://news.google.com/rss/articles/abc?oc=5</link>
            <guid isPermaLink="false">abc</guid><description>&lt;a href="x"&gt;Musetti&lt;/a&gt;</description><source url="https://m.it">Il Messaggero</source></item></channel></rss>""", "https://news.google.com/rss/search")!!.items.single()
        assertEquals("Musetti in finale", i.title); assertEquals("Il Messaggero", i.author); assertEquals("", i.html); assertEquals("abc", i.guid)
    }

    @Test fun muroDeiCookie() {
        fun p(s: String) = listOf(Block.Text(s, TextKind.P))
        assertTrue(cookieWall(p("Sei già abbonato ad ANSA.it? Se hai scelto di non accettare i cookie di profilazione e tracciamento, puoi aderire all’abbonamento Consentless.")))
        assertFalse(cookieWall(p("Il Garante ha multato un sito per i cookie. La società ha detto che farà ricorso contro la decisione.")))
    }

    @Test fun social() {
        assertEquals("https://feddit.it/feeds/c/italia.xml?sort=Active", socialFeed("!italia@feddit.it"))
        assertEquals("https://lemmy.world/feeds/c/tech.xml?sort=Active", socialFeed("https://lemmy.world/c/tech/"))
        assertEquals("https://feddit.it/feeds/c/tech@lemmy.world.xml?sort=Active", socialFeed("https://feddit.it/c/tech@lemmy.world"))
        assertEquals("https://mastodon.social/@Gargron.rss", socialFeed("@Gargron@mastodon.social"))
        assertEquals("https://bsky.app/profile/bsky.app/rss", socialFeed("https://bsky.app/profile/bsky.app"))
        assertEquals("https://bsky.app/profile/a.bsky.social/rss", socialFeed("@a.bsky.social"))
        for (x in listOf("ansa.it", "https://www.ansa.it/c", "r/italy", "@nome", "https://www.youtube.com/@BBCNews")) assertNull(x, socialFeed(x))
        assertEquals(SourceKind.SOCIAL, sourceKind(socialFeed("@Gargron@mastodon.social")!!, false))
        assertEquals(SourceKind.SOCIAL, sourceKind(socialFeed("!italia@feddit.it")!!, false))
        assertEquals(SourceKind.NEWS, sourceKind("https://www.ilpost.it/feed/", false))
        assertEquals(SourceKind.PODCAST, sourceKind("https://x.it/feed", true))
    }

    @Test fun aTurno() = assertEquals(listOf("a1", "b1", "a2", "a3"), takeTurns(listOf("a1", "a2", "a3", "a4", "b1"), 4) { it[0] })

    @Test fun versioni() {
        val v = listOf("0.1.17", "1.0.0-beta.9", "1.0.0-beta.18", "1.0.0", "1.0.0.21", "1.0.1", "1.10.0", "2.0")
        for (i in v.indices) for (j in v.indices) assertEquals("${v[i]} ${v[j]}", i.compareTo(j), Integer.signum(compareVersions(v[i], v[j])))
        val n = java.io.File("src/main/assets/notes.md").takeIf { it.exists() }?.readText() ?: "## Italiano\nCiao\n\n- uno\n## English\nHi\n- one\n"
        assertTrue(notesFor(n, "it").isNotEmpty()); assertNotEquals(notesFor(n, "it"), notesFor(n, "fr")); assertEquals(notesFor(n, "en"), notesFor(n, "fr"))
        assertEquals(listOf("testo libero"), notesFor("testo libero", "it"))
    }

    @Test fun codifica() = assertEquals("è", decodeBody("è".toByteArray(Charsets.ISO_8859_1), "text/xml; charset=ISO-8859-1"))
}
