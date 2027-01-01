import urllib.request
"""Prova dal vivo: segue un giornale, installa un'estensione, legge un articolo. Salva le schermate."""
import base64, io, re, subprocess, sys, time, xml.etree.ElementTree as ET, os
from PIL import Image
PKG = "it.albyrss.app"
os.makedirs("shots", exist_ok=True)
n = 0
def adb(*a, **k): return subprocess.run(["adb", *a], capture_output=True, timeout=90, **k).stdout
def sh(c): return adb("shell", c).decode("utf8", "replace")
def nodes():
    for _ in range(4):
        sh("rm -f /sdcard/u.xml; uiautomator dump /sdcard/u.xml")
        x = sh("cat /sdcard/u.xml")
        try:
            out = [e.attrib for e in ET.fromstring(x[x.index("<?xml"):].strip().encode()).iter("node")]
            wait = [d for d in out if d["text"] == "Wait"]
            if wait and any("responding" in d["text"] for d in out):   # il launcher dell'emulatore, non l'app
                print("ANR:", [d["text"] for d in out if "responding" in d["text"]], flush=True)
                tap_node(wait[0]); time.sleep(3); continue
            return out
        except Exception: time.sleep(1)
    return []
def texts(): return [t for d in nodes() for t in (d["text"] or d["content-desc"],) if t]
def shot(name):
    global n; n += 1
    for t_ in range(4):
        png = adb("exec-out", "screencap", "-p")
        if png[:4] == b"\x89PNG": break
        print("schermata vuota", adb("get-state"), sh("uptime")[:80], flush=True); time.sleep(8)
    else: print("NIENTE SCHERMATA", name, "\n".join(sh("logcat -d -t 400 *:E").splitlines()[-40:]), flush=True); return
    open(f"shots/{n:02d}-{name}.png", "wb").write(png)
    im = Image.open(f"shots/{n:02d}-{name}.png").convert("RGB"); im.thumbnail((420, 940)); b = io.BytesIO(); im.save(b, "JPEG", quality=55)
    print(f"@@IMG {n:02d}-{name} " + base64.b64encode(b.getvalue()).decode())
    print(f"== {n:02d}-{name}:", " | ".join(texts())[:1500], flush=True)
def tap_node(d):
    a, b, c, e = map(int, re.findall(r"\d+", d["bounds"])); sh(f"input tap {(a+c)//2} {(b+e)//2}")
def tap(text, idx=0, wait=20):
    end = time.time() + wait
    while time.time() < end:
        m = [d for d in nodes() if text in (d["text"], d["content-desc"])]
        if len(m) > idx: tap_node(m[idx]); time.sleep(1.5); return True
        time.sleep(1)
    print("NON TROVATO:", text, flush=True); shot("manca"); return False
def wait_text(rx, wait):
    end = time.time() + wait
    while time.time() < end:
        if any(re.search(rx, t) for t in texts()): return True
        time.sleep(1.5)
    return False
def share(t): sh(f"am start -n {PKG}/.MainActivity -a android.intent.action.SEND -t text/plain --es android.intent.extra.TEXT '{t}'"); time.sleep(3)

sh("settings put global hide_error_dialogs 1; input keyevent 82"); time.sleep(20); nodes(); sh("am force-stop com.google.android.apps.nexuslauncher")
def has(t): return any(t in (d["text"], d["content-desc"]) for d in nodes())
def type_in(label, text):
    f = [d for d in nodes() if d["class"].endswith("EditText")]
    lab = [d for d in nodes() if d["text"] == label]
    tap_node(lab[0] if lab else f[0]); time.sleep(1); sh("input text '" + text.replace(" ", "%s") + "'"); time.sleep(1); sh("input keyevent 111"); time.sleep(1)
def step(name, f):
    try: f()
    except Exception as e: print("ERRORE in", name, repr(e), flush=True); shot("errore-" + name)
def home():
    sh(f"am force-stop {PKG}"); sh(f"am start -n {PKG}/.MainActivity"); time.sleep(7)

def swipe(up=True): sh("input swipe 540 1700 540 600 350" if up else "input swipe 540 600 540 1700 350"); time.sleep(1.5)
# Versione precedente con alcune fonti, poi aggiornamento sopra.
sh(f"am start -n {PKG}/.MainActivity"); time.sleep(12)
for u in ("https://feeds.bbci.co.uk/news/world/rss.xml", "https://www.theguardian.com/international/rss"):
    share(u); tap("Follow"); time.sleep(6); tap("Back")
print("== AGGIORNAMENTO:", adb("install", "-r", "app.apk").decode().split(), flush=True)
sh(f"pm grant {PKG} android.permission.POST_NOTIFICATIONS")
def box(d): return list(map(int, re.findall(r"\d+", d["bounds"])))
def articles(low=380): return [x for x in nodes() if len(x["text"]) > 35 and box(x)[1] > low]
def media(): return re.findall(r"state=PlaybackState \{state=\w+\(\d\)|description=[^\n]*", sh("dumpsys media_session"))[:2]
def gesti():
    home(); time.sleep(10); shot("oggi"); a = articles()[0]; x0, y0, x1, y1 = box(a); y = (y0 + y1) // 2
    sh(f"input swipe {x0+40} {y} {x0+520} {y} 350 & sleep 0.25; screencap -p /sdcard/g.png; wait"); time.sleep(1.5); shot("scorso-letto")
    b = articles()[1]; x0, y0, x1, y1 = box(b); y = (y0 + y1) // 2; sh(f"input swipe {x1-40} {y} {max(x1-560, 5)} {y} 350"); time.sleep(1.5); shot("scorso-stella")
    print("== GESTI stella:", sum(d["content-desc"] in ("Remove star", "Saved") for d in nodes()), flush=True)
    tap_node(articles()[0]); time.sleep(6); t1 = [d["text"] for d in nodes() if len(d["text"]) > 30][:1]; shot("articolo")
    sh("input swipe 900 1300 200 1300 250"); time.sleep(6); t2 = [d["text"] for d in nodes() if len(d["text"]) > 30][:1]; shot("articolo-dopo-gesto"); print("== GESTI articolo:", t1, "->", t2, flush=True)
def salva():
    sh(f"am start -n {PKG}/.SaveActivity -a android.intent.action.SEND -t text/plain --es android.intent.extra.TEXT 'https://en.wikipedia.org/wiki/RSS'"); time.sleep(2); shot("salva-toast"); time.sleep(28)
    home(); tap("Saved"); time.sleep(2); shot("salvati"); a = [d for d in nodes() if "RSS" in d["text"]]; tap_node(a[-1]); time.sleep(3); shot("salvato-aperto")
def social():
    home(); tap("Sources"); tap("Follow something new"); tap("Community"); time.sleep(1); shot("comunita"); tap("Follow", 1); time.sleep(7); tap("Back"); time.sleep(1); shot("fonti")
    c = [d for d in nodes() if "caffeitalia" in d["text"].lower() or "feddit" in d["text"].lower()]; tap_node(c[0]); time.sleep(4); shot("comunita-elenco")
def podcast():
    home(); share("https://podcasts.files.bbci.co.uk/p02nq0gn.rss"); tap("Follow"); time.sleep(8); tap("Back"); home(); tap("Listen"); time.sleep(3); shot("ascolta")
    tap("Download episode"); time.sleep(2); shot("scarico")
    for _ in range(30):
        if has("Delete download"): break
        time.sleep(4)
    shot("scaricato"); print("== FILE:", sh(f"run-as {PKG} ls -la files/podcasts 2>&1; su 0 ls -la /data/data/{PKG}/files/podcasts").strip()[-200:], flush=True)
    sh("svc wifi disable; svc data disable"); time.sleep(3); tap("Play"); time.sleep(8); print("== PODCAST SENZA RETE:", media(), flush=True); shot("mini")
    n = [d for d in nodes() if d["text"] == "Global News Podcast"]; tap_node(n[-1]); time.sleep(2); shot("lettore"); tap("Forward 15 seconds"); tap("Forward 15 seconds"); tap("Sleep timer"); time.sleep(1); shot("timer"); tap("30 minutes"); time.sleep(1); shot("lettore-timer")
    sh("svc wifi enable; svc data enable"); sh("input keyevent 4"); time.sleep(1); tap("Close"); time.sleep(3)
def rassegna():
    home(); tap("Sources"); tap("Settings"); time.sleep(3); shot("impostazioni"); tap("Morning briefing"); time.sleep(1); shot("rassegna"); tap("Try it now"); sh("input keyevent 4"); sh("input keyevent 3")
    for _ in range(16):
        time.sleep(10)
        if "briefing" in sh("dumpsys notification --noredact"): break
    sh("cmd statusbar expand-notifications"); time.sleep(3); shot("rassegna-notifica"); tap("Listen", wait=5) or (tap("Expand", wait=4) and tap("Listen", wait=5)); time.sleep(10); print("== RASSEGNA VOCE:", media(), flush=True); sh("cmd statusbar collapse"); time.sleep(2)
def regole():
    home(); tap("Sources"); tap("Settings"); time.sleep(2); tap("Filters and alerts"); tap("New rule"); type_in("Words, separated by commas", "trump, cuba"); tap("Keep only these"); time.sleep(1); shot("tieni-solo")
    swipe(); tap("All feeds"); time.sleep(1); tap("BBC News"); tap("Save"); time.sleep(3); shot("regole"); home(); tap("Sources"); tap("BBC News"); time.sleep(2); shot("solo-questi")
    home(); tap("Sources"); e = [d for d in nodes() if d["content-desc"] == "Edit"]; tap_node(e[-1]); time.sleep(1); shot("modifica-fonte")
def widget():
    home(); tap("Sources"); tap("Settings"); time.sleep(2); swipe(); tap("Widget"); time.sleep(4); shot("widget-richiesta"); tap("Add to home screen", wait=5) or tap("Add to Home screen", wait=5) or tap("Add automatically", wait=3) or tap("Add", wait=3); time.sleep(3); sh("input keyevent 3"); time.sleep(5); shot("widget")
    if not has("Read me the news"): sh("input swipe 900 1200 100 1200 200"); time.sleep(3); shot("widget-pagina-2")
def copia():
    home(); tap("Sources"); tap("Settings"); time.sleep(2); swipe(); tap("Backup"); time.sleep(1); shot("copia"); tap("Save a full copy"); time.sleep(4); shot("copia-salva"); tap("Save", wait=6) or tap("SAVE", wait=4); time.sleep(4); shot("copia-fatta")
    print("== COPIA:", sh("ls -la /sdcard/Download/ | grep albyrss").strip(), flush=True)
    print("== SVUOTO:", sh(f"pm clear {PKG}").strip()); home(); time.sleep(3); shot("vuota"); tap("Sources"); tap("Settings"); time.sleep(3); swipe(); tap("Backup"); tap("Restore from a file"); time.sleep(4)
    if not has("albyrss-backup.json"): tap("Show roots", wait=5); tap("Downloads", wait=5)
    shot("scegli-file"); tap("albyrss-backup.json"); time.sleep(8); shot("ripristinata"); home(); time.sleep(4); shot("dopo-ripristino"); tap("Sources"); time.sleep(2); shot("fonti-ripristinate"); tap("Saved"); time.sleep(2); shot("salvati-ripristinati")
def ver(): return re.findall(r"versionName=(\S+)", sh(f"dumpsys package {PKG}"))[:1]
def reddit():
    home(); share("https://www.reddit.com/r/italy/"); tap("Follow", wait=8); time.sleep(4); home(); tap("Sources"); time.sleep(2); swipe(); shot("reddit-fonti-prima"); tap("r/italy"); time.sleep(25); shot("reddit-pagina"); home(); tap("Sources"); time.sleep(3); swipe(); time.sleep(2); shot("reddit-fonti-dopo")
def upd(): print("== FILE:", sh("run-as " + PKG + " ls no_backup/update 2>&1 || true").split()[:6], flush=True)
def aggiorna():
    home(); print("== VERSIONE prima:", ver(), flush=True); time.sleep(5); shot("riquadro"); tap("Info"); time.sleep(2); shot("info"); sh("input keyevent 4"); time.sleep(2)
    tap("Close"); time.sleep(2); shot("chiuso"); home(); time.sleep(3); shot("riaperto"); tap("Skip version"); time.sleep(1); shot("saltata"); home(); time.sleep(3); shot("saltata-riapertura")
    tap("Sources"); tap("Settings"); time.sleep(2); swipe(); tap("App version"); time.sleep(4); shot("impostazioni-dopo-salto"); b = [d for d in nodes() if d["text"].startswith("Download (")]; tap_node(b[0]); time.sleep(1); sh("input keyevent 4"); time.sleep(1); sh("input keyevent 4"); time.sleep(1); shot("scarica")
    wait_text("ready to install", 120); time.sleep(1); shot("pronta"); home(); time.sleep(4); shot("pronta-dopo-riavvio"); sh("svc wifi disable; svc data disable"); time.sleep(2)
    tap("Install"); time.sleep(4); shot("permesso"); sh(f"appops set {PKG} REQUEST_INSTALL_PACKAGES allow"); time.sleep(1); sh("input keyevent 4"); time.sleep(3); shot("ripresa")
    if not any("packageinstaller" in d["package"] for d in nodes()): tap("Install", wait=4)
    for _ in range(15):
        time.sleep(4)
        if any(d["text"] in ("Update", "Install") and "packageinstaller" in d["package"] for d in nodes()): shot("conferma-android"); tap("Update", wait=3) or tap("Install", wait=3)
        if ver() != V0: break
    time.sleep(8); print("== VERSIONE dopo:", ver(), flush=True); shot("esito"); sh("svc wifi enable; svc data enable"); home(); time.sleep(4); shot("novita"); tap("Start reading", wait=5); shot("fine")
def firma(): print("== CAMBIO CHIAVE:", adb("install", "-r", "ruotata.apk").decode().split(), flush=True); home(); tap("Sources"); time.sleep(2); shot("dopo-cambio-chiave")
def longest(): return max((d for d in nodes() if len(d["text"]) > 60 and box(d)[1] > 700 and box(d)[3] < 1900), key=lambda d: len(d["text"]))
def traduci():
    sh(f"cmd locale set-app-locales {PKG} --locales it"); home(); time.sleep(4)
    if any(d["text"] == "Sources" for d in nodes()): print("== lingua inglese: traduzione non provabile", flush=True)
    tap_node(articles()[0]); time.sleep(8); shot("originale"); tap("Traduci"); time.sleep(4); shot("pacchetto"); tap("Scarica"); time.sleep(4); shot("scarico")
    for k in range(20):
        time.sleep(4)
        if any("Tradotto" in d["text"] for d in nodes()): print("== TRADOTTO dopo", k * 4 + 8, flush=True); break
    time.sleep(8); shot("tradotto"); swipe(); shot("tradotto-giu"); swipe(); swipe(); shot("tradotto-giu2")
    tap("Mostra originale"); time.sleep(1); shot("di-nuovo-originale")
    sh("svc wifi disable; svc data disable"); time.sleep(3); tap("Traduci"); time.sleep(3); shot("senza-rete"); sh("svc wifi enable; svc data enable")
    print("== LOG", "\n".join(l for l in adb("logcat", "-d").decode("utf8", "replace").splitlines() if "Traduzione non" in l or "nl.translate" in l)[-1500:], flush=True)
def evidenzia():
    home(); time.sleep(5); tap_node(articles()[0]); time.sleep(8); tap("Highlight"); time.sleep(1); swipe(); shot("evidenzia"); d = longest(); x0, y0, x1, y1 = box(d)
    sh(f"input tap {x0+300} {y0+40}"); time.sleep(2); shot("parola"); sh(f"input tap {x0+300} {y0+40}"); time.sleep(2); shot("parola-nota"); sh("input keyevent 4"); time.sleep(1); tap("Sentence"); time.sleep(1); sh(f"input tap {x0+200} {y1-40}"); time.sleep(2); shot("frase")
    home(); tap("Saved"); tap("Highlights and notes"); time.sleep(2); shot("evidenziazioni")
def cerca():
    home(); time.sleep(4); tap_node(articles()[0]); time.sleep(8)
    for _ in range(4): swipe()
    t = [d["text"] for d in nodes() if len(d["text"]) > 80]; w = [x for x in re.findall(r"[a-z]{6,}", t[-1])][:2]; print("== PAROLE:", w, flush=True)
    home(); tap("Search"); time.sleep(1); sh("input text '" + "%s".join(reversed(w)) + "'"); time.sleep(4); shot("cerca")
def spazio():
    home(); tap("Sources"); tap("Settings"); time.sleep(2); swipe(); shot("impostazioni-fondo"); tap("Space and cleanup"); time.sleep(3); shot("spazio"); tap("90"); tap("Clear"); time.sleep(5); shot("spazio-svuotato"); sh("input keyevent 4"); time.sleep(1); shot("impostazioni-90")
def ansa():
    import html
    try:
        f = urllib.request.urlopen(urllib.request.Request("https://www.ansa.it/sito/ansait_rss.xml", headers={"User-Agent": "Mozilla/5.0 (Android 13; Mobile; rv:148.0) Gecko/148.0 Firefox/148.0"}), timeout=20).read().decode("utf-8", "replace")
        u = re.findall(r"<link>(https?://[^<]+\.html)</link>", f)[0]; print("== ANSA", u, flush=True)
        h = urllib.request.urlopen(urllib.request.Request(u, headers={"User-Agent": "Mozilla/5.0 (Android 13; Mobile; rv:148.0) Gecko/148.0 Firefox/148.0"}), timeout=20).read().decode("utf-8", "replace")
        print("== SCRIPT", re.findall(r'<script[^>]+src="([^"]*(?:cookie|consent|privacy|iubenda|cmp|didomi|onetrust|paywall|pp-)[^"]*)"', h, re.I)[:8], flush=True)
        for m in list(re.finditer(r"(?i)consentless|accetta|iubenda|cookie", h))[:14]: print("== HTML", re.sub(r"\s+", " ", h[max(0, m.start()-160):m.end()+160]), flush=True)
    except Exception as e: print("== ANSA errore", repr(e)[:200], flush=True)
    home(); share("https://www.ansa.it/sito/ansait_rss.xml"); tap("Follow", wait=8); time.sleep(5); home(); tap("Sources"); time.sleep(2); swipe(); shot("ansa-fonti")
    ds = [d for d in nodes() if "ansa" in d["text"].lower()]; tap_node(ds[0]); time.sleep(4); shot("ansa-elenco"); tap_node(articles()[0]); time.sleep(16); shot("ansa-testo-1")
    if not tap("Web page", wait=8): return
    time.sleep(15); shot("ansa-pagina"); w, h = map(int, re.findall(r"(\d+)x(\d+)", sh("wm size"))[0])
    for k in range(1, 5):
        if not any(d["text"] == "Text" for d in nodes()): break
        sh(f"input tap {w//2} {int(h*0.775)}"); time.sleep(5); shot(f"ansa-tocco-{k}")
    time.sleep(8); shot("ansa-dopo-la-scelta")
    for n in (1, 3):
        home(); tap("Sources"); time.sleep(2); swipe(); tap_node([d for d in nodes() if "ansa" in d["text"].lower()][0]); time.sleep(4); shot(f"ansa-elenco-{n}"); tap_node(articles()[n]); time.sleep(16); shot(f"ansa-altro-{n}"); print("== MENU nel testo:", [t for t in texts() if re.match(r"(?i)menu |ansacom|contenuti multimediali", t)], flush=True); tap("Web page", wait=12); time.sleep(15); shot(f"ansa-altra-pagina-{n}")
def sonda():
    UA = {"User-Agent": "Mozilla/5.0 (Android 13; Mobile; rv:148.0) Gecko/148.0 Firefox/148.0"}
    get = lambda u: urllib.request.urlopen(urllib.request.Request(u, headers=UA), timeout=20).read().decode("utf-8", "replace")
    for f in ("https://www.ansa.it/sito/ansait_rss.xml", "https://www.repubblica.it/rss/homepage/rss2.0.xml", "https://www.corriere.it/rss/homepage.xml", "https://www.ilsole24ore.com/rss/mondo.xml", "https://www.gazzetta.it/rss/home.xml", "https://www.wired.it/feed/rss", "https://www.hwupgrade.it/rss_news.xml", "https://www.fanpage.it/feed/", "https://www.hdblog.it/feed/", "https://www.punto-informatico.it/feed/", "https://www.ilfattoquotidiano.it/feed/", "https://feeds.bbci.co.uk/news/world/rss.xml", "https://www.theguardian.com/international/rss"):
        try:
            x = get(f); it = re.findall(r"(?s)<item.*?</item>", x)[1]; u = re.search(r"(?s)<link>(?:<!\[CDATA\[)?\s*(http.*?)\s*(?:\]\]>)?</link>", it).group(1)
            print("== FEED", f, "|", re.findall(r"<(?:media:\w+|enclosure)[^>]*>", it)[:3], flush=True)
            h = get(u); og = re.findall(r'<meta[^>]+og:image"[^>]*>', h)[:1]
            tags = [t for t in re.findall(r"(?s)<picture.*?</picture>|<img[^>]*>", h) if re.search(r"(?i)jpe?g|webp|png", t) and not re.search(r"(?i)logo|icon|avatar", t)]
            print("==   ART", u[:140], og, flush=True)
            for t in tags[:3]: print("==   IMG", re.sub(r"\s+", " ", t)[:700], flush=True)
        except Exception as e: print("== FEED", f, "ERR", repr(e)[:120], flush=True)
def foto():
    home(); time.sleep(45); shot("oggi-foto"); tap_node(articles()[0]); time.sleep(8); shot("articolo-chiaro")
    d = next((d for d in nodes() if d["content-desc"] == "Enlarge photo"), None)
    for _ in range(5):
        if d: break
        swipe(); d = next((d for d in nodes() if d["content-desc"] == "Enlarge photo"), None)
    shot("articolo-scorso"); tap_node(d); time.sleep(4); shot("foto-intera"); sh("input tap 800 1100; sleep 0.08; input tap 800 1100"); time.sleep(2); shot("foto-zoom"); sh("input swipe 300 1200 800 1200 400"); time.sleep(1); shot("foto-spostata"); sh("input tap 800 1100; sleep 0.08; input tap 800 1100"); time.sleep(2); shot("foto-rimpicciolita"); sh("input swipe 900 1200 100 1200 200"); time.sleep(3); shot("foto-seguente")
    if not any(d["text"] == "Save" for d in nodes()): sh("input tap 540 1200"); time.sleep(2)
    tap("Save"); time.sleep(3); shot("foto-salvata")
    print("== GALLERIA:", sh("content query --uri content://media/external/images/media --projection _display_name:relative_path:width:height:is_pending"), flush=True); tap("Close"); time.sleep(1); shot("dopo-foto")
    sh("cmd uimode night yes"); time.sleep(3); home(); time.sleep(3); shot("oggi-scuro"); tap_node(articles()[1]); time.sleep(8); shot("articolo-scuro"); swipe(); swipe(); shot("articolo-scuro-scorso"); sh("cmd uimode night no")
def rosso():
    import subprocess, io
    try: from PIL import Image
    except ImportError: subprocess.run("pip install -q pillow --break-system-packages || pip install -q pillow", shell=True); from PIL import Image
    im = Image.open(io.BytesIO(adb("exec-out", "screencap", "-p"))).convert("RGB"); w, h = im.size; rows = {}
    for y in range(int(h*.2), int(h*.86), 3):
        for x in range(50, w-60, 3):
            r, g, b = im.getpixel((x, y))
            if r > 165 and g < 95 and b < 70: rows.setdefault(y//14, []).append((x, y))
    good = [v for v in rows.values() if len(v) > 12 and max(x for x, _ in v) - min(x for x, _ in v) < 900]
    if not good: return None
    v = sorted(good[0]); return v[len(v)//4]
def link():
    home(); time.sleep(30); n = 0
    for k in range(6):
        a = articles(); tap_node(a[k % len(a)]); time.sleep(7)
        for _ in range(9):
            at = rosso()
            if at: break
            swipe()
        if at:
            n += 1; shot(f"prima-{n}"); sh(f"input tap {at[0]} {at[1]}"); time.sleep(14); shot(f"link-{n}"); sh("input keyevent 4"); time.sleep(4); shot(f"ritorno-{n}")
        home(); time.sleep(3); swipe()
        if n == 3: break
def cartelle():
    home(); tap("Sources"); tap("Follow something new"); time.sleep(2); shot("aggiungi"); tap("New"); time.sleep(1); sh("input text Viaggi"); time.sleep(2); shot("nuova"); tap("Choose the icon"); time.sleep(3); shot("icone")
    f = next((d for d in nodes() if "EditText" in d["class"]), None); tap_node(f); sh("input text mont"); time.sleep(2); shot("cerca-icona"); tap("montagna"); time.sleep(2); shot("scelta"); sh("input keyevent 4"); time.sleep(1)
    b = [d for d in nodes() if d["text"] == "Follow"][1]; tap_node(b); time.sleep(8); shot("aggiunta"); home(); tap("Sources"); time.sleep(3); shot("fonti-cartelle"); swipe(); shot("fonti-cartelle-2")
    tap("Edit"); time.sleep(2); shot("modifica"); tap("Viaggi", idx=0); time.sleep(1); shot("modifica-scelta"); tap("Save"); time.sleep(3); shot("spostata"); tap("Icon for Viaggi"); time.sleep(3); shot("cambia"); tap("Automatic"); time.sleep(2); shot("automatica"); tap("Viaggi"); time.sleep(3); shot("oggi-cartella")
def incolla(u):
    home(); tap("Sources"); tap("Settings"); time.sleep(2); tap("Extensions", wait=3) or (swipe(), tap("Extensions")); time.sleep(3)
    f = next((d for d in nodes() if "EditText" in d["class"]), None); tap_node(f); time.sleep(1); sh(f"input text '{u}'"); sh("input keyevent 4"); time.sleep(1)
    b = [d for d in nodes() if d["text"] == "Install"]; tap_node(b[0])
def estensioni():
    incolla("https://gitflic.ru/project/tikhon/gitflic-cli/blob/raw?file=LICENSE"); time.sleep(5); shot("gitflic-file-diretto")
    incolla("https://github.com/gorhill/uBlock"); time.sleep(12); shot("github-progetto")
    c = [d for d in nodes() if d["text"].endswith(".xpi")]; print("== SCELTE", [d["text"] for d in c][:6], flush=True)
    if c: tap_node(c[0]); time.sleep(12); shot("github-scelta")
    for t in ("Add", "Install", "Allow"):
        if any(d["text"] == t for d in nodes()) and t != "Install": tap(t); break
    time.sleep(10); shot("github-installata")
    incolla("https://gitflic.ru/project/tikhon/gitflic-cli"); time.sleep(2); shot("gitflic-cerca"); time.sleep(24); shot("gitflic-senza-xpi")
    incolla("https://github.com/gorhill/uBlock/blob/master/README.md"); time.sleep(20); shot("github-senza-file")
def prova(nome, c, t=25):
    try: r = subprocess.run(["adb", "shell", c], capture_output=True, timeout=t).stdout.decode("utf8", "replace")
    except subprocess.TimeoutExpired: r = "TEMPO SCADUTO"
    print("==", nome, r.strip()[:1500], flush=True)
def gitflic():
    incolla("https://gitflic.ru/project/tikhon/gitflic-cli")
    for k in range(9):
        time.sleep(5); t0 = time.time(); prova(f"T{k*5+5}", "dumpsys activity activities | grep -m1 mResumed; top -b -n 1 -m 6 | tail -6")
        print("==   secondi", round(time.time() - t0, 1), flush=True)
    prova("LOG", "logcat -d -t 400 | grep -iE 'gecko|albyrss|anr|lowmemory|lmkd|EGL|SurfaceFlinger' | tail -25", 40)
    try: shot("gitflic-pagina")
    except Exception as e: print("== FOTO", repr(e)[:80], flush=True)
def aggest():
    incolla("https://github.com/gorhill/uBlock/releases/tag/1.78.0"); time.sleep(14); shot("vecchia"); tap("Allow"); time.sleep(10); shot("vecchia-installata")
    tap("Update now"); time.sleep(3); time.sleep(25); shot("pronta"); tap("Restart now"); time.sleep(15); shot("riavviata")
    incolla("https://github.com/gorhill/uBlock/blob/master/README.md"); time.sleep(6); shot("versione"); tap("Update now"); time.sleep(20); shot("gia-aggiornata")
V0 = ver(); home(); tap("Start reading", wait=6)
def avvii():
    adb("logcat", "-c"); bad = 0
    for k in range(15):
        sh(f"am force-stop {PKG}"); sh(f"am start -W -n {PKG}/.MainActivity"); time.sleep(3)
        if not sh("pidof " + PKG).strip(): bad += 1
    print("== AVVII falliti:", bad, "su 15; eccezioni:", adb("logcat", "-d").decode("utf8", "replace").count("FATAL EXCEPTION"), flush=True)
for n_, f_ in [("avvii", avvii), ("gesti", gesti), ("salva", salva), ("social", social), ("podcast", podcast), ("rassegna", rassegna), ("regole", regole), ("widget", widget), ("copia", copia), ("reddit", reddit), ("aggiorna", aggiorna), ("firma", firma), ("traduci", traduci), ("evidenzia", evidenzia), ("ansa", ansa), ("aggest", aggest), ("gitflic", gitflic), ("estensioni", estensioni), ("cartelle", cartelle), ("link", link), ("foto", foto), ("sonda", sonda), ("cerca", cerca), ("spazio", spazio)]:
    if not os.environ.get("STEPS") or n_ in os.environ["STEPS"]: step(n_, f_)
sh(f"cmd locale set-app-locales {PKG} --locales it"); home(); tap("Fonti", wait=8) or tap("Sources", wait=5); tap("Impostazioni", wait=8) or tap("Settings", wait=5); time.sleep(3); shot("italiano")
log = adb("logcat", "-d").decode("utf8", "replace")
print("== CRASH:", "\n".join(re.findall(r".*(?: E AndroidRuntime|ANR in).*", log)[:60]))
print("== GECKO:", "\n".join([l for l in log.splitlines() if "reader@" in l or "WebExtension" in l][:20]))
