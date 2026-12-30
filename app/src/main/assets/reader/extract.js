"use strict";
// Aspetta che la pagina si assesti (le estensioni installate ci lavorano nel
// frattempo), poi ne estrae l'articolo e lo consegna all'app.
(async () => {
  const send = (m) => browser.runtime.sendNativeMessage("albyrss", m);
  try {
    // Solo le schede "lettore" rispondono: nel browser normale ci si ferma qui.
    const feeds = [...document.querySelectorAll('link[rel~="alternate"][type="application/rss+xml"], link[rel~="alternate"][type="application/atom+xml"]')]
      .map((l) => l.href).slice(0, 5);
    const canonical = (document.querySelector('link[rel="canonical"]') || {}).href || "";
    if (await send({ type: "hello", url: location.href, feeds, canonical }) === "stop") return;
  } catch (e) {
    return;
  }

  const QUIET = 1200, MIN = 1500, MAX = 9000;
  await new Promise((done) => {
    const start = Date.now();
    let last = start;
    const obs = new MutationObserver(() => { last = Date.now(); });
    obs.observe(document.documentElement, { childList: true, subtree: true, characterData: true });
    const timer = setInterval(() => {
      const now = Date.now();
      if ((now - last > QUIET && now - start > MIN) || now - start > MAX) {
        clearInterval(timer);
        obs.disconnect();
        done();
      }
    }, 200);
  });

  const extract = () => {
    const doc = document.cloneNode(true);
    // Immagini caricate in ritardo: usa l'indirizzo vero.
    for (const img of doc.querySelectorAll("img")) {
      const lazy = img.getAttribute("data-src") || img.getAttribute("data-original") || img.getAttribute("data-lazy-src");
      if (lazy) img.setAttribute("src", lazy);
    }
    const a = new Readability(doc).parse();
    return a && a.content
      ? { type: "article", url: location.href, title: a.title || "", byline: a.byline || "",
          html: a.content.slice(0, 1500000), length: a.length || 0 }
      : { type: "empty", url: location.href };
  };
  try {
    await send(extract());
  } catch (e) {
    try { await send({ type: "empty", url: location.href, error: String(e) }); } catch (_) {}
  }
})();
