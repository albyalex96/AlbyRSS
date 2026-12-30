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
    open(f"shots/{n:02d}-{name}.png", "wb").write(adb("exec-out", "screencap", "-p"))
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

# Versione precedente con due giornali, poi aggiornamento sopra.
sh(f"am start -n {PKG}/.MainActivity"); time.sleep(12)
share("https://feeds.bbci.co.uk/news/world/rss.xml"); tap("Follow"); time.sleep(6); tap("Back")
share("https://www.ansa.it/sito/ansait_rss.xml"); tap("Follow"); time.sleep(6); tap("Back")
print("== AGGIORNAMENTO:", adb("install", "-r", "app.apk").decode().split(), flush=True)
home(); shot("aggiornata")

def words():
    tap("Open menu"); tap("Follow something new"); tap("Words"); type_in("Word, person or topic", "tennis"); tap("Follow"); time.sleep(6); shot("parole")
    tap("Back"); tap("Open menu"); tap("tennis"); time.sleep(3); shot("parole-elenco")
    a = [d for d in nodes() if d["text"] and int(re.findall(r"\d+", d["bounds"])[1]) > 250]
    tap_node(a[0]); wait_text("^Open web page$|could not be extracted", 45); time.sleep(1); shot("parole-articolo")
def podcast():
    home(); tap("Open menu"); tap("Follow something new"); tap("Podcasts"); type_in("Search podcasts", "global news podcast bbc"); tap("Search"); time.sleep(5); shot("podcast-ricerca")
    name = next((d["text"] for d in nodes() if "Global News" in d["text"] and d["class"].endswith("TextView")), None)
    tap("Follow"); time.sleep(8); tap("Back"); tap("Open menu"); time.sleep(1); shot("podcast-menu")
    m = [d for d in nodes() if name and d["text"].startswith(name[:10])]
    tap_node(m[0]); time.sleep(3); shot("podcast-elenco")
    a = [d for d in nodes() if d["text"] and int(re.findall(r"\d+", d["bounds"])[1]) > 250]
    tap_node(a[0]); time.sleep(3); tap("Listen"); time.sleep(12); shot("podcast-ascolto")
    sh("input keyevent 3"); time.sleep(4)
    print("== SESSIONE podcast:", re.findall(r"state=PlaybackState.*|description=.*", sh("dumpsys media_session"))[:4], flush=True)
    sh(f"am start -n {PKG}/.MainActivity"); time.sleep(2); tap("Close")
def speech():
    home(); tap("Open menu"); tap("BBC News"); time.sleep(3)
    a = [d for d in nodes() if d["text"] and int(re.findall(r"\d+", d["bounds"])[1]) > 250]
    tap_node(a[0]); wait_text("^Open web page$|could not be extracted", 40)
    tap("Listen"); time.sleep(10); shot("voce")
    print("== SESSIONE voce:", re.findall(r"state=PlaybackState.*|description=.*", sh("dumpsys media_session"))[:4], flush=True)
    tap("Close", wait=5)
def highlight():
    tap("Highlight"); time.sleep(5); w = [d for d in nodes() if len(d["text"]) > 120]
    tap_node(w[0]); time.sleep(2); tap_node(w[0]); time.sleep(2); shot("nota")
    f = [d for d in nodes() if d["class"].endswith("EditText")]; tap_node(f[0]); sh("input text 'mia%snota'"); time.sleep(1); tap("Save"); time.sleep(1); shot("evidenziato")
    home(); tap("Open menu"); tap("Highlights and notes"); time.sleep(2); shot("evidenziazioni")
def rules():
    home(); tap("Open menu"); tap("Filters and alerts"); time.sleep(1); tap("New rule"); type_in("Words, separated by commas", "the, a, di"); tap("Save"); time.sleep(4); shot("filtro")
    tap("Back"); time.sleep(2); shot("elenco-filtrato"); tap("Open menu"); tap("Filters and alerts"); time.sleep(1); tap("the, a, di"); tap("Delete"); time.sleep(3)
    tap("New rule"); type_in("Words, separated by commas", "the, a, di, il, la, in"); tap("Send me an alert"); time.sleep(2); tap("Allow", wait=5); shot("regola-avviso"); tap("Save"); time.sleep(3); shot("regole")
def background():
    # Un feed svuotato fa risultare tutto nuovo; poi si forza l'aggiornamento ad app chiusa.
    sh("input keyevent 3"); time.sleep(2)
    sh(f"run-as {PKG} true"); sh("su 0 am kill " + PKG)
    db = f"/data/data/{PKG}/databases/albyrss.db"
    adb("root"); time.sleep(4); sh(f"am force-stop {PKG}"); 
    print("sqlite:", sh(f"sqlite3 {db} \"DELETE FROM items; UPDATE feeds SET etag=NULL, modified=NULL;\""), flush=True)
    sh(f"am start -n {PKG}/.MainActivity; input keyevent 3"); 
    sh(f"sleep 0"); time.sleep(3); sh("am kill " + PKG); time.sleep(2)
    print("sqlite:", sh(f"sqlite3 {db} \"DELETE FROM items; UPDATE feeds SET etag=NULL, modified=NULL;\""), flush=True)
    sh("settings put global auto_time 0; date -s @$(( $(date +%s) + 14400 ))"); time.sleep(3)   # il turno successivo è tra 3 ore
    d = [l.strip() for l in sh("dumpsys jobscheduler").splitlines() if re.match(r"\s*JOB ", l) and PKG in l]
    print("== LAVORI:", d[:6], "processo attivo:", sh("pidof " + PKG).strip() or "no", flush=True)
    for l in d[:4]:
        k = re.search(r"/(\d+):", l)
        if k: print(sh(f"cmd jobscheduler run -f -n androidx.work.systemjobscheduler {PKG} {k[1]}").strip(), flush=True)
    time.sleep(100)
    print("== SOTTOFONDO articoli/pronti/tentati:", sh(f"sqlite3 {db} \"SELECT COUNT(*), SUM(full IS NOT NULL), SUM(tried), SUM(hidden=2) FROM items\"").strip())
    print("== NOTIFICHE:", len(re.findall("NotificationRecord\\(.*" + PKG, sh("dumpsys notification --noredact"))), flush=True)
    sh("cmd statusbar expand-notifications"); time.sleep(2); shot("notifiche"); sh("cmd statusbar collapse")
def youtube():
    home(); share("https://www.youtube.com/@BBCNews"); tap("Follow"); time.sleep(14); shot("youtube")
    if has("Follow this website"): tap("Follow this website"); time.sleep(5); shot("youtube-seguito")
    home(); tap("Open menu"); time.sleep(1); shot("menu-finale")
for n_, f_ in [("parole", words), ("podcast", podcast), ("voce", speech), ("evidenzia", highlight), ("regole", rules), ("youtube", youtube), ("sottofondo", background)]:
    if not os.environ.get("STEPS") or n_ in os.environ["STEPS"]: step(n_, f_)
sh(f"cmd locale set-app-locales {PKG} --locales it"); home(); tap("Apri il menu"); tap("Filtri e avvisi"); time.sleep(2); shot("italiano")
log = adb("logcat", "-d").decode("utf8", "replace")
print("== CRASH:", "\n".join(re.findall(r".*(?: E AndroidRuntime|ANR in).*", log)[:60]))
print("== GECKO:", "\n".join([l for l in log.splitlines() if "reader@" in l or "WebExtension" in l][:20]))
