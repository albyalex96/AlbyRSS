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
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.filterNotNull

private val Light = lightColorScheme(
    primary = Color(0xFFA8480F), onPrimary = Color.White, primaryContainer = Color(0xFFFFDCC8), onPrimaryContainer = Color(0xFF3A1400),
    secondary = Color(0xFF1F2A44), onSecondary = Color.White, secondaryContainer = Color(0xFFE6EAF3), onSecondaryContainer = Color(0xFF1F2A44),
    background = Color.White, onBackground = Color(0xFF1A1D24), surface = Color.White, onSurface = Color(0xFF1A1D24),
    surfaceVariant = Color(0xFFECEEF3), onSurfaceVariant = Color(0xFF5A606E), outline = Color(0xFF8A909E), outlineVariant = Color(0xFFDFE2E9),
    tertiaryContainer = Color(0xFFFFEDA8), onTertiaryContainer = Color(0xFF3B3000),
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color(0xFFF7F8FA), surfaceContainer = Color(0xFFF3F4F7),
    surfaceContainerHigh = Color(0xFFEDEFF3), surfaceContainerHighest = Color(0xFFE7E9EE),
)
private val Dark = darkColorScheme(
    primary = Color(0xFFFF9D5C), onPrimary = Color(0xFF4A1D00), primaryContainer = Color(0xFF6B3009), onPrimaryContainer = Color(0xFFFFDCC8),
    secondary = Color(0xFFB9C5E3), onSecondary = Color(0xFF1F2A44), secondaryContainer = Color(0xFF2C3650), onSecondaryContainer = Color(0xFFDDE4F6),
    background = Color(0xFF12151B), onBackground = Color(0xFFE4E6EB), surface = Color(0xFF12151B), onSurface = Color(0xFFE4E6EB),
    surfaceVariant = Color(0xFF262B35), onSurfaceVariant = Color(0xFFA5ABB9), outline = Color(0xFF747B8A), outlineVariant = Color(0xFF2D323D),
    tertiaryContainer = Color(0xFF5A4B0C), onTertiaryContainer = Color(0xFFFFEDA8),
    surfaceContainerLowest = Color(0xFF0D1015), surfaceContainerLow = Color(0xFF171B22), surfaceContainer = Color(0xFF1B1F27),
    surfaceContainerHigh = Color(0xFF232831), surfaceContainerHighest = Color(0xFF2B303A),
)

class MainActivity : ComponentActivity() {
    private val model by viewModels<AppModel>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) handle(intent)
        setContent {
            val dark = when (model.theme) { 1 -> false; 2 -> true; else -> isSystemInDarkTheme() }
            LaunchedEffect(dark) {
                val bar = if (dark) SystemBarStyle.dark(AColor.TRANSPARENT) else SystemBarStyle.light(AColor.TRANSPARENT, AColor.TRANSPARENT)
                enableEdgeToEdge(bar, bar)
            }
            MaterialTheme(colorScheme = if (dark) Dark else Light) { Surface(Modifier.fillMaxSize()) { Root(model) } }
        }
    }

    override fun onStart() { super.onStart(); model.visible = true }
    override fun onStop() { super.onStop(); model.visible = false }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    private fun handle(i: Intent?) {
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
    LaunchedEffect(Gecko.changes) { if (Gecko.changes > 0) m.load() }
    BackHandler(enabled = m.stack.size > 1) { m.back() }
    val bar = Audio.track != null
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
        Box(if (bar) Modifier.weight(1f).consumeWindowInsets(WindowInsets.navigationBars) else Modifier.weight(1f)) {
        val top = m.stack.last()
        key(m.stack.size, top) {
            when (top) {
                Screen.Home -> HomeScreen(m)
                is Screen.Add -> AddScreen(m, top.text)
                is Screen.Extensions -> ExtensionsScreen(m, top.link)
                Screen.Settings -> SettingsScreen(m)
                Screen.Rules -> RulesScreen(m)
                Screen.Highlights -> HighlightsScreen(m)
                is Screen.Reader -> ReaderScreen(m, top.index)
                is Screen.Browser -> BrowserScreen(m, top.url)
            }
        }
        }
        if (bar) MiniPlayer(m)
        }
        PopupSheet()
        PermissionDialog()
        SnackbarHost(snack, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 8.dp))
    }
}
