package it.albyrss.app

import android.content.Intent
import android.graphics.Color as AColor
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.filterNotNull

class MainActivity : ComponentActivity() {
    private val model by viewModels<AppModel>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Gli stati condivisi nascono qui, sul thread principale e prima di disegnare: se li
        // creasse per primo un lavoro in sottofondo, Compose potrebbe leggerli troppo presto.
        Downloads.changed.intValue; Downloads.progress.size; Audio.track; Gecko.changes; Prefetch.active.size; Updater.step; Addons.updating
        model.stack.size
        Reddit.load(applicationContext)
        if (savedInstanceState == null) Updater.opened(applicationContext, model.firstRun)
        if (savedInstanceState == null) handle(intent)
        setContent {
            val dark = when (model.theme) { 1 -> false; 2 -> true; else -> isSystemInDarkTheme() }
            LaunchedEffect(dark) {
                val bar = if (dark) SystemBarStyle.dark(AColor.TRANSPARENT) else SystemBarStyle.light(AColor.TRANSPARENT, AColor.TRANSPARENT)
                enableEdgeToEdge(bar, bar)
            }
            AlbyTheme(model.accent, dark) { Surface(Modifier.fillMaxSize()) { Root(model) } }
        }
    }

    override fun onStart() { super.onStart(); model.visible = true; model.returned(); Updater.check(applicationContext, false) }
    override fun onStop() { super.onStop(); model.visible = false }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    private fun handle(i: Intent?) {
        if (i?.getBooleanExtra(Notifier.EXTRA_UPDATE, false) == true) { i.removeExtra(Notifier.EXTRA_UPDATE); if (!Updater.welcome) { Updater.check(applicationContext, true); Updater.open = true }; return }
        val article = i?.getLongExtra(Notifier.EXTRA_ARTICLE, 0L) ?: 0L
        if (article > 0) { i?.removeExtra(Notifier.EXTRA_ARTICLE); model.openArticle(article); return }
        if (i?.action != Intent.ACTION_SEND) return
        val text = i.getStringExtra(Intent.EXTRA_TEXT) ?: return
        val link = Regex("https?://\\S+").find(text)?.value ?: text.trim()
        model.open(if (addonLink(link) != null) Screen.Extensions(link) else Screen.Add(link))
    }
}

@androidx.compose.runtime.Composable
private fun Root(m: AppModel) {
    val snack = remember { SnackbarHostState() }
    LaunchedEffect(Unit) {
        snapshotFlow { m.message }.filterNotNull().collect { m.message = null; snack.showSnackbar(it) }
    }
    // Un'estensione chiede di aprire una pagina.
    LaunchedEffect(Gecko.openRequest) {
        Gecko.openRequest?.let { Gecko.openRequest = null; Gecko.closePopup(); m.open(Screen.Browser(it)) }
    }
    // Estensioni: controllo quotidiano, quando l'app è aperta da un po'.
    val app = androidx.compose.ui.platform.LocalContext.current.applicationContext
    LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(20_000)
        val r = try { Addons.daily(app) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { null }
        if (r != null && r.updated.isNotEmpty()) m.message = m.str(R.string.ext_updated, r.updated.joinToString())
    }
    // In una pagina è stato toccato il file di un'estensione.
    LaunchedEffect(Gecko.addonRequest) { Gecko.addonRequest?.let { Gecko.addonRequest = null; m.open(Screen.Extensions(it, auto = true)) } }
    LaunchedEffect(Downloads.changed.intValue) { if (Downloads.changed.intValue > 0) m.refreshFiles() }
    LaunchedEffect(Gecko.changes) { if (Gecko.changes > 0) m.load() }
    BackHandler(enabled = m.stack.size > 1) { m.back() }
    val saved = rememberSaveableStateHolder()
    val kept = remember { mutableSetOf<String>() }
    LaunchedEffect(m.stack.size, m.stack.last()) {
        val now = m.stack.mapIndexed { i, s -> "${i + 1} $s" }.toSet()
        (kept - now).forEach { saved.removeState(it); kept -= it }
        kept += now.filter { " Reader(" in it || " Link(" in it }
    }
    val bar = Audio.track != null && m.stack.last() != Screen.Home
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
        Box(if (bar) Modifier.weight(1f).consumeWindowInsets(WindowInsets.navigationBars) else Modifier.weight(1f)) {
        // Avanti = la schermata entra da destra; indietro = torna da dove era venuta.
        AnimatedContent(
            m.stack.size to m.stack.last(), Modifier.fillMaxSize(),
            transitionSpec = {
                val way = if (targetState.first >= initialState.first) 1 else -1
                (slideInHorizontally(tween(240)) { it / 5 * way } + fadeIn(tween(200))) togetherWith (slideOutHorizontally(tween(240)) { -it / 8 * way } + fadeOut(tween(140)))
            }, label = "schermata",
        ) { (depth, top) ->
            when (top) {
                Screen.Home -> saved.SaveableStateProvider("home") { HomeScreen(m) }   // conserva il punto dell'elenco
                is Screen.Add -> AddScreen(m, top.text, top.podcasts)
                is Screen.Reddit -> RedditScreen(m, top.url)
                is Screen.Extensions -> ExtensionsScreen(m, top)
                Screen.Settings -> SettingsScreen(m)
                Screen.Rules -> RulesScreen(m)
                Screen.Highlights -> HighlightsScreen(m)
                // Tornando da un link si ritrova l'articolo nel punto in cui lo si era lasciato.
                is Screen.Reader -> saved.SaveableStateProvider("$depth $top") { ReaderScreen(m, top.index) }
                is Screen.Link -> saved.SaveableStateProvider("$depth $top") { LinkScreen(m, top.id) }
                is Screen.Browser -> BrowserScreen(m, top.url)
            }
        }
        }
        if (bar) MiniPlayer(m)
        }
        PopupSheet()
        UpdateSheets(m)
        PermissionDialog()
        SnackbarHost(snack, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = if (m.stack.last() == Screen.Home || m.stack.last() is Screen.Reader || m.stack.last() is Screen.Link) 80.dp else 8.dp))
    }
}
