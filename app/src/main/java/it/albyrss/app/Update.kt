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
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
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
    /** File già scaricato e pronto da installare. */
    var ready by mutableStateOf(false)
    /** Riquadro chiuso fino alla prossima apertura. */
    var closed by mutableStateOf(false)
    /** Versione che l'utente ha scelto di saltare. */
    var skipped by mutableStateOf<String?>(null)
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

    /** Aprendo l'app si guarda al massimo una volta l'ora, in sottofondo due volte al giorno. */
    private fun due(ctx: Context, hours: Int) = auto(ctx) && System.currentTimeMillis() - prefs(ctx).getLong("updateChecked", 0) > hours * 3_600_000L

    fun check(ctx: Context, byHand: Boolean) {
        if (step != Step.IDLE) return
        if (release == null) show(ctx, known(ctx))
        skipped = prefs(ctx).getString("updateSkipped", null)
        // Di ritorno dal permesso di installare (Android può aver chiuso l'app nel frattempo): si riprende da lì.
        if (prefs(ctx).getBoolean("updateWanted", false)) {
            prefs(ctx).edit().remove("updateWanted").apply()
            if (ready && ctx.packageManager.canRequestPackageInstalls()) { install(ctx); return }
        }
        if (!byHand && !due(ctx, 1)) return
        step = Step.CHECKING; error = null
        scope.launch {
            try { show(ctx, withContext(Dispatchers.IO) { fetch(ctx) }); checked = true }
            catch (_: Exception) { if (byHand) error = R.string.load_error }
            step = Step.IDLE
        }
    }

    private fun show(ctx: Context, r: Release?) { release = r; ready = r != null && file(ctx, r).length() == r.size }

    /** Dal lavoro in sottofondo: un solo avviso per ogni nuova versione. */
    fun background(ctx: Context) {
        if (!due(ctx, 12)) return
        val r = try { fetch(ctx) } catch (_: Exception) { null } ?: return
        if (r.version == prefs(ctx).getString("updateTold", null) || r.version == prefs(ctx).getString("updateSkipped", null)) return
        prefs(ctx).edit().putString("updateTold", r.version).apply()
        Notifier.update(ctx, ctx.getString(R.string.update_available, r.version), ctx.getString(R.string.update_tap))
    }

    /** Niente più avvisi per questa versione; dalle impostazioni si può sempre installare. */
    fun skip(ctx: Context) {
        val r = release ?: return
        cancel(); skipped = r.version; open = false; ready = false
        prefs(ctx).edit().putString("updateSkipped", r.version).apply()
        scope.launch(Dispatchers.IO) { folder(ctx).deleteRecursively() }
    }

    private fun folder(ctx: Context) = File(ctx.noBackupFilesDir, "update")
    private fun file(ctx: Context, r: Release) = File(folder(ctx), "AlbyRSS-${r.version}.apk")

    /** Scarica una volta sola: il file resta sul telefono finché la versione non è installata. */
    fun download(ctx: Context) {
        val r = release ?: return
        if (step == Step.DOWNLOADING || step == Step.INSTALLING) return
        skipped = null; prefs(ctx).edit().remove("updateSkipped").apply()
        step = Step.DOWNLOADING; progress = 0f; error = null
        val mine = scope.launch(start = kotlinx.coroutines.CoroutineStart.LAZY) {
            try {
                withContext(Dispatchers.IO) { fetchFile(ctx, r) }
                ready = true; closed = false
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: Exception) { error = if (e is AppError) e.res else R.string.update_failed }
            step = Step.IDLE
        }
        job = mine; mine.start()
    }

    fun install(ctx: Context) {
        val r = release ?: return
        if (step == Step.DOWNLOADING || step == Step.INSTALLING) return
        if (!ctx.packageManager.canRequestPackageInstalls()) {
            prefs(ctx).edit().putBoolean("updateWanted", true).commit()
            ctx.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${ctx.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return
        }
        step = Step.INSTALLING; error = null
        scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val f = file(ctx, r)
                    if (f.length() != r.size || r.sha256 != null && !sha(f).equals(r.sha256, true)) { f.delete(); throw AppError(R.string.update_damaged) }
                    commit(ctx, f)
                }
            } catch (e: Exception) { show(ctx, r); step = Step.IDLE; error = if (e is AppError) e.res else R.string.update_failed }
        }
    }

    private fun digest(f: File) = MessageDigest.getInstance("SHA-256").also { d ->
        if (f.exists()) f.inputStream().use { i -> val buf = ByteArray(262_144); while (true) { val n = i.read(buf); if (n < 0) break; d.update(buf, 0, n) } }
    }
    private fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }
    private fun sha(f: File) = hex(digest(f).digest())

    fun cancel() { job?.cancel(); step = Step.IDLE }

    private fun trusted(url: String): Boolean {
        val u = URL(url)
        return u.protocol == "https" && (u.host == "github.com" || u.host.endsWith(".githubusercontent.com"))
    }

    private suspend fun fetchFile(ctx: Context, r: Release) {
        val out = file(ctx, r)
        if (out.length() == r.size) return
        folder(ctx).mkdirs()
        // Se il download si era interrotto si riparte da dove era arrivato.
        val part = File(out.path + ".part")
        folder(ctx).listFiles()?.forEach { if (it != part) it.delete() }
        if (part.length() >= r.size) part.delete()
        var url = r.url
        for (hop in 0..5) {
            if (!trusted(url)) throw AppError(R.string.update_failed)
            val c = URL(url).openConnection() as HttpURLConnection
            try {
                c.instanceFollowRedirects = false; c.connectTimeout = 15_000; c.readTimeout = 30_000
                c.setRequestProperty("User-Agent", Http.UA); c.setRequestProperty("Accept-Encoding", "identity")
                if (part.length() > 0) c.setRequestProperty("Range", "bytes=${part.length()}-")
                val next = c.getHeaderField("Location")
                if (c.responseCode in 301..308 && next != null) { url = resolveUrl(url, next); continue }
                if (c.responseCode != 200 && c.responseCode != 206) throw IOException("HTTP ${c.responseCode}")
                if (c.responseCode == 200) part.delete()
                val sha = digest(part); var done = part.length(); var shown = 0L
                c.inputStream.use { i -> java.io.FileOutputStream(part, true).use { o ->
                    val buf = ByteArray(65_536)
                    while (true) {
                        if (kotlinx.coroutines.currentCoroutineContext()[Job]?.isActive == false) throw kotlinx.coroutines.CancellationException()
                        val n = i.read(buf); if (n < 0) break
                        o.write(buf, 0, n); sha.update(buf, 0, n); done += n
                        if (done > r.size) break
                        if (done - shown > r.size / 200) { shown = done; val p = done.toFloat() / r.size; ctx.mainExecutor.execute { progress = p } }
                    }
                } }
                if (done < r.size) throw IOException("Interrotto")
                if (done != r.size || r.sha256 != null && !hex(sha.digest()).equals(r.sha256, true) || !part.renameTo(out)) { part.delete(); throw AppError(R.string.update_damaged) }
                return
            } finally { c.disconnect() }
        }
        throw IOException("Troppi reindirizzamenti")
    }

    /** Toglie i file scaricati che non servono più: versioni già installate o superate. */
    fun clean(ctx: Context) {
        File(ctx.cacheDir, "update").deleteRecursively() // dove li metteva la 1.1
        folder(ctx).listFiles()?.forEach { f ->
            if (compareVersions(f.name.removePrefix("AlbyRSS-").removeSuffix(".part").removeSuffix(".apk"), version(ctx)) <= 0) f.delete()
        }
    }

    private fun commit(ctx: Context, file: File) {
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
    }

    /** All'apertura: se la versione è cambiata si mostrano le novità, una volta sola. */
    fun opened(ctx: Context, firstRun: Boolean) {
        val now = version(ctx); val p = prefs(ctx); val last = p.getString("lastVersion", null)
        closed = false
        Thread { clean(ctx) }.start()
        if (last == now) return
        p.edit().putString("lastVersion", now).putBoolean("updating", false).apply()
        // Una versione nuova può saper leggere pagine che la vecchia saltava.
        Thread { Store.get(ctx).run { clearPrepared(); retryAll() } }.start()
        if (last != null || !firstRun) welcome = true
    }
}

class InstallReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        when (val s = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION") val confirm = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
                Updater.step = Updater.Step.IDLE // se la conferma viene ignorata resta il pulsante Installa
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

// ---------- Riquadro in alto ----------

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun UpdateBanner(m: AppModel) {
    val ctx = LocalContext.current; val p = LocalPalette.current
    val r = Updater.release
    val on = r != null && !Updater.closed && Updater.skipped != r.version && !Updater.welcome
    // Mentre il riquadro si chiude serve ancora la versione che mostrava.
    var last by remember { mutableStateOf(r) }
    if (r != null && r !== last) last = r
    AnimatedVisibility(on, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
        val v = last ?: return@AnimatedVisibility
        val loading = Updater.step == Updater.Step.DOWNLOADING; val installing = Updater.step == Updater.Step.INSTALLING
        val f by animateFloatAsState(if (loading) Updater.progress else 0f, label = "scaricamento")
        Surface(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp), RoundedCornerShape(24.dp), p.deep, Color.White) {
            Column(Modifier.padding(start = 16.dp, end = 6.dp, top = 6.dp, bottom = 10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    // L'anello segue lo scaricamento; a file pronto diventa una spunta.
                    Box(Modifier.size(38.dp), Alignment.Center) {
                        if (loading) CircularProgressIndicator({ f }, Modifier.fillMaxSize(), p.accent, 3.dp, Color.White.copy(alpha = 0.2f))
                        else if (installing) CircularProgressIndicator(Modifier.fillMaxSize(), p.accent, 3.dp)
                        Crossfade(Updater.ready, label = "pronto") { Icon(if (it) Icons.Outlined.CheckCircle else Icons.Outlined.SystemUpdate, null, Modifier.size(if (loading || installing) 20.dp else 26.dp)) }
                    }
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.version_n, v.version), style = MaterialTheme.typography.titleMedium)
                        val error = Updater.error
                        Text(when {
                            loading -> stringResource(R.string.update_downloading, (Updater.progress * 100).toInt())
                            installing -> stringResource(R.string.update_installing)
                            error != null -> stringResource(error)
                            Updater.ready -> stringResource(R.string.update_ready)
                            else -> stringResource(R.string.update_new, (v.size / 1_048_576).toInt())
                        }, style = MaterialTheme.typography.bodyMedium, color = Color.White.copy(alpha = 0.85f))
                    }
                    IconButton({ Updater.closed = true }) { Icon(Icons.Outlined.Close, stringResource(R.string.close)) }
                }
                if (!installing) FlowRow(Modifier.fillMaxWidth().padding(end = 10.dp), Arrangement.spacedBy(4.dp, Alignment.End)) {
                    val quiet = ButtonDefaults.textButtonColors(contentColor = Color.White)
                    TextButton({ Updater.open = true }, colors = quiet) { Text(stringResource(R.string.update_info)) }
                    if (loading) TextButton({ Updater.cancel() }, colors = quiet) { Text(stringResource(R.string.cancel)) }
                    else {
                        TextButton({ Updater.skip(ctx); m.message = m.str(R.string.update_skipped) }, colors = quiet) { Text(stringResource(R.string.update_skip_short)) }
                        Button({ if (Updater.ready) Updater.install(ctx) else Updater.download(ctx) }, colors = brand()) { Text(stringResource(if (Updater.ready) R.string.update_install else R.string.update_download)) }
                    }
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
                    if (Updater.ready && !ctx.packageManager.canRequestPackageInstalls()) Text(stringResource(R.string.update_permission), color = p.soft)
                    Button({ if (Updater.ready) Updater.install(ctx) else Updater.download(ctx) }, Modifier.fillMaxWidth().height(54.dp), colors = brand()) {
                        Text(if (Updater.ready) stringResource(R.string.update_install) else stringResource(R.string.update_now, (r.size / 1_048_576).toInt()))
                    }
                    if (Updater.skipped != r.version) TextButton({ Updater.skip(ctx); m.message = m.str(R.string.update_skipped) }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.update_skip)) }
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
