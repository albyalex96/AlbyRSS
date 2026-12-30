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

# Versione precedente con alcune fonti, poi aggiornamento sopra.
sh(f"am start -n {PKG}/.MainActivity"); time.sleep(12)
for u in ("https://feeds.bbci.co.uk/news/world/rss.xml", "https://www.ansa.it/sito/ansait_rss.xml", "https://www.theguardian.com/international/rss", "r/italy"):
    share(u); tap("Follow"); time.sleep(6); tap("Back")
print("== AGGIORNAMENTO:", adb("install", "-r", "app.apk").decode().split(), flush=True)
def swipe(up=True): sh("input swipe 540 1700 540 600 350" if up else "input swipe 540 600 540 1700 350"); time.sleep(1.5)
def first_article():
    d = [x for x in nodes() if len(x["text"]) > 35 and int(re.findall(r"\d+", x["bounds"])[1]) > 380]
    tap_node(d[0]); time.sleep(2)
def today():
    home(); time.sleep(6); shot("oggi"); swipe(); before = texts(); shot("oggi-sotto")
    first_article(); wait_text("^Open web page$|could not be extracted|^Pause$|^Listen$", 45); time.sleep(4); shot("articolo"); swipe(); shot("articolo-sotto")
    sh("input keyevent 4"); time.sleep(2); after = texts()
    print("== PUNTO CONSERVATO:", len(set(before) & set(after)), "su", len(set(before)), flush=True)
def tabs():
    tap("Sources"); time.sleep(3); shot("fonti"); tap("Listen"); time.sleep(2); shot("ascolta"); tap("Read me the news"); time.sleep(8); shot("ascolto"); tap("Close"); tap("Saved"); time.sleep(1); shot("salvati"); tap("Today")
def color():
    """Il selettore da solo, con i log di sistema a ogni passo."""
    home(); tap("Sources"); tap("Settings"); time.sleep(3)
    tap("Text"); time.sleep(2); shot("foglio-testo"); sh("input keyevent 4"); time.sleep(2)
    adb("logcat", "-c"); tap("Color and theme"); time.sleep(3)
    try: print("== DOPO IL TOCCO:", sh("dumpsys gfxinfo " + PKG + " | grep -E 'Total frames|Janky|99th'"), "\n".join([l for l in adb("logcat", "-d").decode("utf8", "replace").splitlines() if re.search(r" [EF] |albyrss|Compose|SurfaceFlinger", l)][-60:]), flush=True)
    except Exception as e: print("== LOG NON DISPONIBILI", repr(e), adb("get-state"), flush=True)
    shot("colore"); print("== CPU:", sh("top -b -n 1 | head -12"), flush=True)
def settings():
    home(); tap("Sources"); tap("Settings"); time.sleep(4); shot("impostazioni"); tap("Color and theme"); time.sleep(2); shot("colore")
    tap("#2F6BFF"); time.sleep(1)
    w = [d for d in nodes() if d["content-desc"] == "Shade"][0]; a, b, c, e = map(int, re.findall(r"\d+", w["bounds"]))
    sh(f"input swipe {a+60} {b+60} {c-120} {b+90} 400"); time.sleep(1); shot("colore-trascinato"); tap("#2F6BFF"); tap("Dark"); time.sleep(1); shot("colore-scuro")
    sh("input keyevent 4"); time.sleep(1); shot("impostazioni-blu-scuro")
    for n_ in ("Text", "Ready ahead", "Updates", "Backup"): tap(n_); time.sleep(1); shot("foglio-" + n_[:5]); sh("input keyevent 4"); time.sleep(1)
    tap("Back"); tap("Today"); time.sleep(2); shot("oggi-blu-scuro"); first_article(); time.sleep(8); shot("articolo-blu-scuro")
def words():
    home(); tap("Sources"); tap("Follow something new"); time.sleep(1); shot("aggiungi"); tap("Words"); type_in("Word, person or topic", "tennis"); tap("Follow"); time.sleep(5); shot("parola-aggiunta"); tap("Back"); tap("tennis"); time.sleep(3); shot("parola")
def reddit():
    home(); tap("Sources"); swipe(); shot("fonti-reddit"); tap("r/italy"); time.sleep(12); shot("reddit"); tap("Sign in"); time.sleep(10); shot("reddit-accesso")
def styles():
    home()
    for s_ in ("Cards", "Compact", "Mosaic"): tap("More options"); tap(s_); time.sleep(2); shot("stile-" + s_)
for n_, f_ in [("selettore", color), ("oggi", today), ("schede", tabs), ("impostazioni", settings), ("parole", words), ("reddit", reddit), ("stili", styles)]:
    if not os.environ.get("STEPS") or n_ in os.environ["STEPS"]: step(n_, f_)
sh(f"cmd locale set-app-locales {PKG} --locales it"); home(); time.sleep(4); shot("italiano"); tap("Fonti", wait=8) or tap("Sources", wait=5); tap("Impostazioni"); time.sleep(3); shot("italiano-impostazioni")
log = adb("logcat", "-d").decode("utf8", "replace")
print("== CRASH:", "\n".join(re.findall(r".*(?: E AndroidRuntime|ANR in).*", log)[:60]))
print("== GECKO:", "\n".join([l for l in log.splitlines() if "reader@" in l or "WebExtension" in l][:20]))
