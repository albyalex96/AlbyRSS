# AlbyRSS

*[Italiano](#italiano) · [English](#english)*

## Italiano

Lettore di notizie per Android.

- **Giornali e siti**: incolla l'indirizzo di un sito e l'app ne trova il feed.
- **Estensioni di Firefox**: ogni articolo viene aperto in sottofondo, le tue estensioni ci lavorano sopra e il risultato appare come testo dentro l'app.
- **Reddit**: i subreddit si aprono dentro l'app, con il tuo account e le tue estensioni.
- **YouTube, podcast, Lemmy, Mastodon e Bluesky** nello stesso elenco.
- **Traduzione** degli articoli sul telefono, anche senza rete.
- Articoli pronti in anticipo, filtri e avvisi, evidenziazioni, ascolto, rassegna del mattino, widget.
- Cartelle, stelle, ricerca, colore a scelta, tema scuro, OPML e copia completa.

**Installazione:** scarica `AlbyRSS-arm64-v8a.apk` dall'ultima [release](../../releases/latest). Serve Android 9 o successivo. Le versioni nuove si installano da *Impostazioni → Versione dell'app*.

## English

A news reader for Android.

- **Newspapers and websites**: paste a website address and the app finds its feed.
- **Firefox extensions**: each article is opened in the background, your extensions work on it, and the result is shown as text inside the app.
- **Reddit**: subreddits open inside the app, with your account and your extensions.
- **YouTube, podcasts, Lemmy, Mastodon and Bluesky** in the same list.
- **Translation** of articles on the phone, also offline.
- Articles prepared ahead, filters and alerts, highlights, read-aloud, morning briefing, widget.
- Folders, stars, search, any color you like, dark theme, OPML and full backup.

**Install:** download `AlbyRSS-arm64-v8a.apk` from the latest [release](../../releases/latest). Requires Android 9 or later. New versions install from *Settings → App version*.

## Build

`./gradlew assembleRelease` (JDK 17, Android SDK). GitHub Actions compila a ogni push su `main`: se `version.txt` contiene una versione nuova pubblica la release, altrimenti una build di prova.

Usa / uses [GeckoView](https://mozilla.github.io/geckoview/) (MPL 2.0) e / and [Readability](https://github.com/mozilla/readability) (Apache 2.0), [ML Kit](https://developers.google.com/ml-kit/language/translation) (Google) per la traduzione / for translation.
