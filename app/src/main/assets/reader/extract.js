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
// File di estensioni collegati nella pagina. GitHub e simili aggiungono i link dopo, senza ricaricare.
function watchAddons(send) {
  let last = "[]";
  const look = () => {
    const links = [...new Set([...document.querySelectorAll("a[href]")].map((a) => a.href).filter((h) => /\.xpi(?=$|[?#&])/i.test(h)))].slice(0, 60);
    const now = JSON.stringify(links);
    if (now !== last) { last = now; send({ type: "addons", links }).catch(() => {}); }
  };
  look();
  if (/(^|\.)(github\.com|gitflic\.ru|gitlab\.com|codeberg\.org)$/.test(location.hostname)) setInterval(look, 1500);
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
      else if (window === top) watchAddons(send);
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

  // Richiesta sui cookie: le stesse parole che riconosce l'app.
  const count = (t, r) => (t.match(r) || []).length;
  const COOKIE = /cookie|profilazione|tracciamento|consentless|tracking/gi, ASK = /accett|abbon|consens|accept|subscri|reject|rifiut/gi;
  const visible = (el) => el.checkVisibility({ visibilityProperty: true, opacityProperty: true });
  const about = (el) => { const t = el.textContent; return t.length < 15000 && count(t, COOKIE) >= 1 && count(t, ASK) >= 1; };
  // Un riquadro sopra la pagina che aspetta ancora la risposta.
  const asking = () => [...document.querySelectorAll("div, section, aside, dialog")].some((el) => {
    const s = getComputedStyle(el);
    return s.position === "fixed" && s.display !== "none" && about(el) && visible(el);
  });

  // Lo standard dei siti europei (TCF) dice se la scelta è già stata fatta, anche prima che il riquadro compaia.
  // "answered", "pending", oppure null se il sito non lo usa o un'estensione lo ha bloccato.
  const choice = () => new Promise((done) => {
    try {
      const api = window.wrappedJSObject && window.wrappedJSObject.__tcfapi;
      if (typeof api !== "function") return done(null);
      let state = null;
      const page = window.wrappedJSObject;
      api("addEventListener", 2, exportFunction((d, ok) => {
        if (!ok || !d) return;
        const e = String(d.eventStatus);
        state = e === "tcloaded" || e === "useractioncomplete" || d.gdprApplies === false ? "answered" : "pending";
        if (d.listenerId != null) try { api("removeEventListener", 2, exportFunction(() => {}, page), d.listenerId); } catch (_) {}
        done(state);
      }, page));
      setTimeout(() => done(state), 8000);
    } catch (_) { done(null); }
  });
  let waiting = (await choice()) === "pending";

  // Voci di menu, "salta al contenuto" e titolo ripetuto prima dell'articolo vero.
  const tidy = (html, title) => {
    const d = new DOMParser().parseFromString(html, "text/html");
    const text = (el) => el.textContent.replace(/\s+/g, " ").trim();
    for (const el of [...d.body.querySelectorAll("a, ul, ol, h1, h2, p")]) {
      if (!el.isConnected) continue;
      const t = text(el);
      if (/^(P|H1|H2)$/.test(el.tagName)) {
        if (/^H/.test(el.tagName) && t && title.replace(/\s+/g, " ").startsWith(t)) { el.remove(); continue; }
        if (t.length > 80) break;
      } else if (el.tagName === "A") {
        if (/^(salta|vai) al contenuto|^skip to/i.test(t)) el.remove();
      } else {
        const linked = [...el.querySelectorAll("a")].reduce((n, x) => n + text(x).length, 0);
        if (t && linked >= t.length * 0.8) el.remove();
      }
    }
    return d.body.innerHTML;
  };

  // Il sito lascia leggere solo dopo aver scelto tra cookie e abbonamento: si aspetta la risposta dell'utente.
  const OR = /(accett|rifiut|consens|accept|reject)[^.]{0,250}(abbon|consentless|subscri)|(abbon|consentless|subscri)[^.]{0,250}(accett|rifiut|consens|accept|reject)/i;
  const payOrOk = () => [...document.querySelectorAll("div, section, aside, dialog")].some((el) => {
    const t = el.textContent;
    return t.length < 6000 && count(t, COOKIE) >= 2 && OR.test(t);
  });

  const extract = () => {
    if ((waiting || asking()) && payOrOk()) return { type: "article", url: location.href, wall: true, title: "", byline: "", html: "" };
    const doc = document.cloneNode(true);
    // I menu a comparsa del sito, con le loro miniature, non sono articolo.
    const keep = "article, main, h1";
    const structured = !!document.querySelector("article, main");
    const parts = [...doc.querySelectorAll("*")];
    const drop = !waiting && !asking();
    [...document.querySelectorAll("*")].forEach((el, i) => {
      if (!parts[i]) return;
      // Molti siti tengono nella pagina un avviso sui cookie invisibile: a scelta fatta non è testo dell'articolo.
      if (drop && /^(DIV|SECTION|ASIDE|DIALOG|FORM|P)$/.test(el.tagName) && !visible(el) && about(el) && !el.querySelector("article, main")) { parts[i].remove(); return; }
      if (/^(HTML|HEAD|BODY)$/.test(el.tagName) || el.closest("article, main") || el.querySelector(keep)) return;
      const name = `${el.id} ${typeof el.className === "string" ? el.className : ""}`;
      const menu = el.matches("nav, footer, [role=navigation], [role=menu], [role=menubar]") || /(^|[\s_-])(mega-?menu|nav(bar|igation)?|sub-?menu|menu|footer)($|[\s_-])/i.test(name);
      if (menu || (structured && /^(DIV|SECTION|ASIDE|UL|HEADER)$/.test(el.tagName) && !visible(el))) parts[i].remove();
    });
    // <picture>: le versioni grandi stanno nei <source>, si riportano sull'immagine.
    for (const pic of doc.querySelectorAll("picture")) {
      const img = pic.querySelector("img"); if (!img) continue;
      const sets = [...pic.querySelectorAll("source")].map((s) => {
        const set = s.getAttribute("srcset") || s.getAttribute("data-srcset") || "";
        const min = (/min-width\s*:\s*(\d+)/.exec(s.getAttribute("media") || "") || [])[1];
        return /\s[\d.]+[wx]\s*(,|$)/.test(set) || !min ? set : set.split(/,\s+/).map((u) => `${u.trim()} ${min}w`).join(", ");
      });
      const all = [img.getAttribute("srcset"), ...sets].filter(Boolean).join(", ");
      if (all) img.setAttribute("srcset", all);
    }
    // Immagini caricate in ritardo: usa l'indirizzo vero.
    for (const img of doc.querySelectorAll("img")) {
      const lazy = img.getAttribute("data-src") || img.getAttribute("data-original") || img.getAttribute("data-lazy-src");
      if (lazy) img.setAttribute("src", lazy);
    }
    const og = (document.querySelector('meta[property="og:image"], meta[name="twitter:image"]') || {}).content || "";
    const image = /^https?:/.test(og) && !/logo|default|placeholder|overlay|branded/i.test(og) ? og : "";
    const a = new Readability(doc).parse();
    return a && a.content
      ? { type: "article", url: location.href, image, title: a.title || "", byline: a.byline || "",
          html: tidy(a.content, a.title || "").slice(0, 1500000), length: a.length || 0 }
      : { type: "empty", url: location.href };
  };
  try {
    const first = extract();
    await send(first);
    // Il sito chiede dei cookie: appena l'utente ha risposto si rilegge la pagina.
    const wall = (r) => {
      if (r.wall) return true;
      const t = r.html ? (new DOMParser().parseFromString(r.html, "text/html").body.textContent || "").replace(/\s+/g, " ").trim().slice(0, 700) : "";
      return count(t, COOKIE) >= 2 && count(t, ASK) >= 2;
    };
    const pause = (ms) => new Promise((r) => setTimeout(r, ms));
    if (waiting || wall(first) || asking()) for (let i = 0; i < 600; i++) {
      await pause(1000);
      if (document.hidden || asking()) continue;
      if (waiting && (waiting = (await choice()) === "pending")) continue;
      await pause(1500);
      const again = extract();
      if (!wall(again)) { await send(again); break; }
    }
  } catch (e) {
    try { await send({ type: "empty", url: location.href, error: String(e) }); } catch (_) {}
  }
})();
