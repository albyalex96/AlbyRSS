"use strict";
// Dalla pagina di Reddit aperta dall'utente: se l'accesso è fatto e le icone delle comunità che si vedono.
function redditState(doc) {
  // Reddit costruisce la pagina a pezzi chiusi (shadow DOM): si guarda anche lì dentro.
  const roots = [doc];
  for (let i = 0; i < roots.length && roots.length < 3000; i++)
    for (const el of roots[i].querySelectorAll("*")) {
      const r = el.localName.includes("-") && (el.openOrClosedShadowRoot || el.shadowRoot);
      if (r) roots.push(r);
    }
  const all = (q) => roots.flatMap((r) => [...r.querySelectorAll(q)]);
  const path = doc.location ? doc.location.pathname : "";
  const app = doc.querySelector("shreddit-app");
  const flag = app && app.getAttribute("user-logged-in");
  let logged = null; // null = non si capisce, resta quello che si sapeva
  if (!/^\/(login|register|account)/.test(path)) {
    if (flag === "true" || flag === "" || all('#expand-user-drawer-button, body.loggedin, a[href*="/logout"], form.logout').length) logged = true;
    else if (flag === "false" || all('#login-button, a[href*="/login"], .login-required').length) logged = false;
    else if (all("shreddit-post, .thing.link").length) logged = true; // contenuti veri e nessun invito ad accedere
  }
  const icons = {};
  const put = (name, img) => {
    const src = img && (img.currentSrc || img.src || img.getAttribute("src"));
    if (!name || !src || icons[name.toLowerCase()]) return;
    try { if (/\.(redditmedia|redditstatic|redd)\.(com|it)$/.test(new URL(src).hostname)) icons[name.toLowerCase()] = src; } catch (_) {}
  };
  const header = doc.querySelector("shreddit-subreddit-header");
  const inside = header && (header.openOrClosedShadowRoot || header.shadowRoot);
  const mark = "img[src*='communityIcon'], img.shreddit-subreddit-icon__icon";
  put((/^\/r\/(\w+)/.exec(path) || [])[1], (header && header.querySelector(mark)) || (inside && inside.querySelector(mark)));
  for (const a of all('a[href*="/r/"]')) {
    const m = /\/r\/(\w+)\/?$/.exec(a.getAttribute("href"));
    if (m) put(m[1], a.querySelector(mark + ", img[src*='styles.redditmedia']"));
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
