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
        try: return [e.attrib for e in ET.fromstring(x[x.index("<?xml"):].strip().encode()).iter("node")]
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

sh("settings put global hide_error_dialogs 1; input keyevent 82"); time.sleep(20)
for t in ("Wait", "Close app"):
    for d in [d for d in nodes() if d["text"] == t][:1]: tap_node(d)
sh(f"am start -n {PKG}/.MainActivity"); time.sleep(12); shot("avvio")
share("https://www.reddit.com/r/italy"); shot("aggiungi")
for i in range(1, 9):
    f = [d for d in nodes() if d["text"] in ("Follow", "Following")]
    if i < len(f) and f[i]["text"] == "Follow": tap_node(f[i]); time.sleep(4 if i > 1 else 1); 
    if i == 1: shot("messaggio"); time.sleep(3)
    if i == 6: shot("aggiunti"); sh("input swipe 500 1700 500 700 300"); time.sleep(1)
    if i >= 6:
        for k in (-2, -1):
            f = [d for d in nodes() if d["text"] in ("Follow", "Following")]
            if f[k]["text"] == "Follow": tap_node(f[k]); time.sleep(5)
        shot("aggiunti-tutti"); break
print("== FEED:", " | ".join(texts()))
tap("Back"); time.sleep(2); shot("lista")
share("https://addons.mozilla.org/it/firefox/addon/ublock-origin/")
tap("Install"); wait_text("^Allow$", 60); tap("Allow"); time.sleep(8); tap("Back")
# Aggiornamento dalla versione precedente: feed ed estensioni devono restare.
print("== AGGIORNAMENTO:", adb("install", "-r", "app.apk").decode().strip(), flush=True)
sh(f"am start -n {PKG}/.MainActivity"); time.sleep(8); shot("aggiornata")
def ready(): return [d for d in nodes() if d["content-desc"] == "Ready to read"]
for k in range(12):
    time.sleep(12); r = len(ready()); print("== PRONTI a schermo dopo", (k + 1) * 12, "s:", r, flush=True)
    if r >= 4: break
shot("pronti")
sh("svc wifi disable; svc data disable"); time.sleep(4)
r = ready()
if r: tap_node(r[0]); time.sleep(2); shot("articolo-senza-rete")
tap("Next article"); time.sleep(2); shot("successivo-senza-rete")
sh("svc wifi enable; svc data enable"); tap("Back"); tap("Open menu"); tap("Extensions"); time.sleep(4); shot("estensioni"); tap("Back")
tap("Open menu"); tap("Settings"); sh("input swipe 500 1700 500 700 300"); time.sleep(1); shot("impostazioni")
print("== MEMORIA:", sh(f"dumpsys meminfo {PKG} | grep 'TOTAL PSS'"))
log = adb("logcat", "-d").decode("utf8", "replace")
print("== CRASH:", "\n".join(re.findall(r".*(?: E AndroidRuntime|ANR in).*", log)[:60]))
print("== GECKO:", "\n".join([l for l in log.splitlines() if "reader@" in l or "WebExtension" in l][:20]))
