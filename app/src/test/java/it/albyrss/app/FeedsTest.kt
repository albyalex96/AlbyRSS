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

    @Test fun codifica() = assertEquals("è", decodeBody("è".toByteArray(Charsets.ISO_8859_1), "text/xml; charset=ISO-8859-1"))
}
