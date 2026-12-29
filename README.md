# AlbyRSS

*[Italiano](#italiano) · [English](#english)*

## Italiano

Lettore di notizie per Android.

- **Giornali e siti**: incolla l'indirizzo di un sito e l'app ne trova il feed.
- **Estensioni di Firefox**: ogni articolo viene aperto in sottofondo, le tue estensioni ci lavorano sopra e il risultato appare come testo dentro l'app.
- **Reddit**: i subreddit si aprono nel browser interno. Reddit ha chiuso i suoi feed a novembre 2026.
- Cartelle, stelle, ricerca, tre tipi di elenco, tema scuro, import/export OPML.

**Installazione:** scarica `AlbyRSS-arm64-v8a.apk` dall'ultima [release](../../releases). Per ora sono versioni di prova.

## English

A news reader for Android.

- **Newspapers and websites**: paste a website address and the app finds its feed.
- **Firefox extensions**: each article is opened in the background, your extensions work on it, and the result is shown as text inside the app.
- **Reddit**: subreddits open in the built-in browser. Reddit shut down its feeds in November 2026.
- Folders, stars, search, three list layouts, dark theme, OPML import/export.

**Install:** download `AlbyRSS-arm64-v8a.apk` from the latest [release](../../releases). These are test builds for now.

## Build

`./gradlew assembleRelease` (JDK 17, Android SDK). GitHub Actions compila e pubblica a ogni push su `main`.

Usa / uses [GeckoView](https://mozilla.github.io/geckoview/) (MPL 2.0) e / and [Readability](https://github.com/mozilla/readability) (Apache 2.0).
