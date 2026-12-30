"use strict";
// Dalla pagina di Reddit aperta dall'utente: se l'accesso è fatto e le icone delle comunità che si vedono.
function redditState(doc) {
  const app = doc.querySelector("shreddit-app");
  const flag = app && app.getAttribute("user-logged-in");
  let logged = null; // null = non si capisce, resta quello che si sapeva
  if (flag === "true" || doc.querySelector("#expand-user-drawer-button, body.loggedin")) logged = true;
  else if (flag === "false" || doc.querySelector("#login-button, .login-required")) logged = false;
  const icons = {};
  const put = (name, img) => {
    const src = img && (img.currentSrc || img.src || img.getAttribute("src"));
    if (!name || !src || icons[name.toLowerCase()]) return;
    try { if (/\.(redditmedia|redditstatic|redd)\.(com|it)$/.test(new URL(src).hostname)) icons[name.toLowerCase()] = src; } catch (_) {}
  };
  const here = (/^\/r\/(\w+)/.exec(doc.location ? doc.location.pathname : "") || [])[1];
  put(here, doc.querySelector("shreddit-subreddit-header img[src*='communityIcon'], img.shreddit-subreddit-icon__icon"));
  for (const a of doc.querySelectorAll('a[href*="/r/"]')) {
    const m = /\/r\/(\w+)\/?$/.exec(a.getAttribute("href"));
    if (m) put(m[1], a.querySelector("img[src*='communityIcon'], img[src*='styles.redditmedia'], img.shreddit-subreddit-icon__icon"));
  }
  return { type: "reddit", logged, icons };
}
function watchReddit(send) {
  let last = "";
  const look = () => {
    if (document.hidden) return;
    const now = JSON.stringify(redditState(document));
    if (now !== last) { last = now; send(JSON.parse(now)).catch(() => {}); }
  };
  look(); setTimeout(look, 1500); setInterval(look, 4000);
}
// Aspetta che la pagina si assesti (le estensioni installate ci lavorano nel
// frattempo), poi ne estrae l'articolo e lo consegna all'app.
(async () => {
  const send = (m) => browser.runtime.sendNativeMessage("albyrss", m);
  try {
    // Solo le schede "lettore" rispondono: nel browser normale ci si ferma qui.
    const feeds = [...document.querySelectorAll('link[rel~="alternate"][type="application/rss+xml"], link[rel~="alternate"][type="application/atom+xml"]')]
      .map((l) => l.href).slice(0, 5);
    const canonical = (document.querySelector('link[rel="canonical"]') || {}).href || "";
    if (await send({ type: "hello", url: location.href, feeds, canonical }) === "stop") {
      if (window === top && /(^|\.)reddit\.com$/.test(location.hostname)) watchReddit(send);
      return;
    }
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
