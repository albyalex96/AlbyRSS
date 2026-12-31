@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package it.albyrss.app

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.NewReleases
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.Locale

class Release(val version: String, val notes: String, val url: String, val size: Long, val sha256: String?)

/**
 * Aggiornamenti dalle release di GitHub. Android accetta il file solo se ha la stessa firma
 * dell'app installata: un APK di altri, anche se scaricato da qui, verrebbe rifiutato.
 */
object Updater {
    // Un file allegato a ogni release, non l'API: quella ha un limite per rete, facile da superare col cellulare.
    private const val LATEST = "https://github.com/albyalex96/AlbyRSS/releases/latest/download/update.json"
    enum class Step { IDLE, CHECKING, DOWNLOADING, INSTALLING }

    var release by mutableStateOf<Release?>(null)
    var step by mutableStateOf(Step.IDLE)
    var progress by mutableFloatStateOf(0f)
    var error by mutableStateOf<Int?>(null)
    var checked by mutableStateOf(false)
    /** Pannello aperto. */
    var open by mutableStateOf(false)
    /** Novità da mostrare una volta dopo un aggiornamento. */
    var welcome by mutableStateOf(false)
    private val scope = MainScope()
    private var job: Job? = null

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("settings", 0)
    fun version(ctx: Context): String = ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName ?: "0"
    fun auto(ctx: Context) = prefs(ctx).getBoolean("autoUpdate", true)
    fun setAuto(ctx: Context, on: Boolean) = prefs(ctx).edit().putBoolean("autoUpdate", on).apply()

    /** L'ultima release vera se è più nuova di questa; fuori dal thread principale. */
    fun fetch(ctx: Context): Release? {
        val r = try { Http.get(LATEST) } catch (e: AppError) { if (e.args.firstOrNull() == 404) return null else throw e }
        val found = parse(ctx, r.text)
        prefs(ctx).edit().putLong("updateChecked", System.currentTimeMillis()).putString("updateFound", if (found != null) r.text else null).apply()
        return found
    }

    /** Trovata in un controllo precedente e non ancora installata. */
    private fun known(ctx: Context): Release? = try { prefs(ctx).getString("updateFound", null)?.let { parse(ctx, it) } } catch (_: Exception) { null }

    private fun parse(ctx: Context, text: String): Release? {
        val o = JSONObject(text)
        val v = o.getString("tag_name").removePrefix("v")
        if (compareVersions(v, version(ctx)) <= 0) return null
        val a = o.getJSONArray("assets")
        val files = (0 until a.length()).map { a.getJSONObject(it) }
        val f = Build.SUPPORTED_ABIS.firstNotNullOfOrNull { abi -> files.find { it.getString("name") == "AlbyRSS-$abi.apk" } } ?: return null
        return Release(v, o.optString("body"), f.getString("browser_download_url"), f.getLong("size"), f.optString("digest").removePrefix("sha256:").takeIf { it.length == 64 })
    }

    private fun due(ctx: Context) = auto(ctx) && System.currentTimeMillis() - prefs(ctx).getLong("updateChecked", 0) > 12 * 3_600_000L

    fun check(ctx: Context, byHand: Boolean) {
        if (step != Step.IDLE) return
        if (release == null) release = known(ctx)
        // Android può chiudere l'app quando si concede il permesso di installare: si riprende da lì.
        if (prefs(ctx).getBoolean("updateWanted", false) && ctx.packageManager.canRequestPackageInstalls()) {
            prefs(ctx).edit().remove("updateWanted").apply(); if (release != null) open = true
        }
        if (!byHand && !due(ctx)) return
        step = Step.CHECKING; error = null
        scope.launch {
            try { release = withContext(Dispatchers.IO) { fetch(ctx) }; checked = true }
            catch (_: Exception) { if (byHand) error = R.string.load_error }
            step = Step.IDLE
        }
    }

    /** Dal lavoro in sottofondo: un solo avviso per ogni nuova versione. */
    fun background(ctx: Context) {
        if (!due(ctx)) return
        val r = try { fetch(ctx) } catch (_: Exception) { null } ?: return
        if (prefs(ctx).getString("updateTold", null) == r.version) return
        prefs(ctx).edit().putString("updateTold", r.version).apply()
        Notifier.update(ctx, ctx.getString(R.string.update_available, r.version), ctx.getString(R.string.update_tap))
    }

    fun start(ctx: Context) {
        val r = release ?: return
        if (!ctx.packageManager.canRequestPackageInstalls()) {
            prefs(ctx).edit().putBoolean("updateWanted", true).commit()
            ctx.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${ctx.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return
        }
        step = Step.DOWNLOADING; progress = 0f; error = null
        job = scope.launch {
            try {
                val file = withContext(Dispatchers.IO) { download(ctx, r) }
                step = Step.INSTALLING
                withContext(Dispatchers.IO) { install(ctx, file) }
            } catch (e: kotlinx.coroutines.CancellationException) { step = Step.IDLE; throw e }
            catch (e: Exception) { step = Step.IDLE; error = if (e is AppError) e.res else R.string.update_failed }
        }
    }

    fun cancel() { job?.cancel(); step = Step.IDLE }

    private fun trusted(url: String): Boolean {
        val u = URL(url)
        return u.protocol == "https" && (u.host == "github.com" || u.host.endsWith(".githubusercontent.com"))
    }

    private suspend fun download(ctx: Context, r: Release): File {
        val dir = File(ctx.cacheDir, "update").apply { deleteRecursively(); mkdirs() }
        val out = File(dir, "AlbyRSS.apk")
        var url = r.url
        for (hop in 0..5) {
            if (!trusted(url)) throw AppError(R.string.update_failed)
            val c = URL(url).openConnection() as HttpURLConnection
            try {
                c.instanceFollowRedirects = false; c.connectTimeout = 15_000; c.readTimeout = 30_000
                c.setRequestProperty("User-Agent", Http.UA)
                val next = c.getHeaderField("Location")
                if (c.responseCode in 301..308 && next != null) { url = resolveUrl(url, next); continue }
                if (c.responseCode != 200) throw IOException("HTTP ${c.responseCode}")
                val sha = MessageDigest.getInstance("SHA-256"); var done = 0L; var shown = 0L
                c.inputStream.use { i -> out.outputStream().use { o ->
                    val buf = ByteArray(65_536)
                    while (true) {
                        kotlinx.coroutines.currentCoroutineContext()[Job]?.let { if (!it.isActive) throw kotlinx.coroutines.CancellationException() }
                        val n = i.read(buf); if (n < 0) break
                        o.write(buf, 0, n); sha.update(buf, 0, n); done += n
                        if (done - shown > r.size / 200) { shown = done; val p = done.toFloat() / r.size; ctx.mainExecutor.execute { progress = p } }
                    }
                } }
                val hex = sha.digest().joinToString("") { "%02x".format(it) }
                if (done != r.size || r.sha256 != null && !hex.equals(r.sha256, true)) { out.delete(); throw AppError(R.string.update_damaged) }
                return out
            } finally { c.disconnect() }
        }
        throw IOException("Troppi reindirizzamenti")
    }

    private fun install(ctx: Context, file: File) {
        val installer = ctx.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(ctx.packageName); setSize(file.length())
            // L'utente ha già toccato "Aggiorna": da Android 12 non serve una seconda conferma.
            if (Build.VERSION.SDK_INT >= 31) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        }
        val id = installer.createSession(params)
        installer.openSession(id).use { s ->
            s.openWrite("AlbyRSS.apk", 0, file.length()).use { o -> file.inputStream().use { it.copyTo(o, 262_144) }; s.fsync(o) }
            prefs(ctx).edit().putBoolean("updating", true).commit()
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
            s.commit(PendingIntent.getBroadcast(ctx, id, Intent(ctx, InstallReceiver::class.java), flags).intentSender)
        }
        file.delete()
    }

    /** All'apertura: se la versione è cambiata si mostrano le novità, una volta sola. */
    fun opened(ctx: Context, firstRun: Boolean) {
        val now = version(ctx); val p = prefs(ctx); val last = p.getString("lastVersion", null)
        if (last == now) return
        p.edit().putString("lastVersion", now).putBoolean("updating", false).apply()
        // Una versione nuova può saper leggere pagine che la vecchia saltava.
        Thread { Store.get(ctx).retryAll() }.start()
        if (last != null || !firstRun) welcome = true
    }
}

class InstallReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        when (val s = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION") val confirm = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
                if (confirm != null) ctx.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            PackageInstaller.STATUS_SUCCESS -> Unit
            else -> {
                Updater.step = Updater.Step.IDLE
                Updater.error = when (s) {
                    PackageInstaller.STATUS_FAILURE_ABORTED -> null
                    PackageInstaller.STATUS_FAILURE_STORAGE -> R.string.update_space
                    PackageInstaller.STATUS_FAILURE_CONFLICT, PackageInstaller.STATUS_FAILURE_INCOMPATIBLE -> R.string.update_signature
                    else -> R.string.update_failed
                }
            }
        }
    }
}

// ---------- Pannelli ----------

@Composable
fun UpdateSheets(m: AppModel) {
    val ctx = LocalContext.current; val p = LocalPalette.current
    if (Updater.welcome) ModalBottomSheet({ Updater.welcome = false }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        val notes = remember { ctx.assets.open("notes.md").use { it.readBytes().decodeToString() } }
        Panel(Icons.Outlined.NewReleases, stringResource(R.string.update_done, Updater.version(ctx)), notes) {
            Button({ Updater.welcome = false }, Modifier.fillMaxWidth().height(54.dp), colors = brand()) { Text(stringResource(R.string.update_begin)) }
        }
    }
    if (!Updater.open) return
    ModalBottomSheet({ Updater.open = false }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        val r = Updater.release
        if (r != null) Panel(Icons.Outlined.SystemUpdate, stringResource(R.string.update_available, r.version), r.notes) {
            when (Updater.step) {
                Updater.Step.DOWNLOADING -> {
                    val f by animateFloatAsState(Updater.progress, label = "aggiornamento")
                    LinearProgressIndicator({ f }, Modifier.fillMaxWidth().height(10.dp), p.accent, p.raised, drawStopIndicator = {})
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.update_downloading, (Updater.progress * 100).toInt()), Modifier.weight(1f), color = p.soft)
                        TextButton({ Updater.cancel() }) { Text(stringResource(R.string.cancel)) }
                    }
                }
                Updater.Step.INSTALLING -> Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.5.dp); Text(stringResource(R.string.update_installing))
                }
                else -> {
                    val allowed = ctx.packageManager.canRequestPackageInstalls()
                    if (!allowed) Text(stringResource(R.string.update_permission), color = p.soft)
                    Button({ Updater.start(ctx) }, Modifier.fillMaxWidth().height(54.dp), colors = brand()) { Text(stringResource(R.string.update_now, (r.size / 1_048_576).toInt())) }
                }
            }
            Updater.error?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error) }
        } else Panel(Icons.Outlined.CheckCircle, stringResource(if (Updater.checked) R.string.update_latest else R.string.app_version), null) {
            Text(stringResource(R.string.version_n, Updater.version(ctx)), color = p.soft)
            Updater.error?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error) }
            var auto by remember { mutableStateOf(Updater.auto(ctx)) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.update_auto), Modifier.weight(1f)); Switch(auto, { auto = it; Updater.setAuto(ctx, it) })
            }
            Button({ Updater.check(ctx, true) }, Modifier.fillMaxWidth().height(54.dp), enabled = Updater.step == Updater.Step.IDLE, colors = brand()) {
                if (Updater.step == Updater.Step.CHECKING) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp) else Text(stringResource(R.string.update_check))
            }
        }
    }
}

@Composable
private fun Panel(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, notes: String?, actions: @Composable ColumnScope.() -> Unit) {
    val p = LocalPalette.current
    Column(Modifier.fillMaxWidth().padding(start = 22.dp, end = 22.dp, bottom = 26.dp), Arrangement.spacedBy(14.dp)) {
        Surface(Modifier.size(64.dp), MaterialTheme.shapes.large, p.accent, p.onAccent) { Box(contentAlignment = Alignment.Center) { Icon(icon, null, Modifier.size(32.dp)) } }
        Text(title, style = MaterialTheme.typography.headlineSmall)
        if (!notes.isNullOrBlank()) Column(Modifier.weight(1f, false).verticalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
            for (line in notesFor(notes, Locale.getDefault().language)) {
                if (line.startsWith("- ")) Row { Text("•", Modifier.width(18.dp), color = p.accent); Text(line.drop(2)) } else Text(line)
            }
        }
        actions()
    }
}
