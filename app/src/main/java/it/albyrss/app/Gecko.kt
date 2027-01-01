package it.albyrss.app

import android.annotation.SuppressLint
import android.app.AlertDialog
import android.content.Context
import android.widget.EditText
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONObject
import org.mozilla.geckoview.AllowOrDeny
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoRuntimeSettings
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoSessionSettings
import org.mozilla.geckoview.WebExtension
import org.mozilla.geckoview.WebExtensionController

/** Richiesta di permessi di un'estensione, in attesa della risposta dell'utente. */
class PermissionAsk(val name: String, val permissions: List<String>, val sites: List<String>, val data: List<String>, val answer: (Boolean) -> Unit)

/** Motore Firefox ed estensioni. Tutto sul thread principale. */
@SuppressLint("StaticFieldLeak") // solo applicationContext
object Gecko {
    private var _runtime: GeckoRuntime? = null
    private const val READER_ID = "reader@albyrss.app"

    val extensions = mutableStateListOf<WebExtension>()
    val actions = mutableStateMapOf<String, WebExtension.Action>()
    var ask by mutableStateOf<PermissionAsk?>(null)
    var popup by mutableStateOf<GeckoSession?>(null)
    /** Pagina che un'estensione chiede di aprire (opzioni, nuova scheda). */
    var openRequest by mutableStateOf<String?>(null)
    /** File di un'estensione toccato in una pagina. */
    var addonRequest by mutableStateOf<String?>(null)

    private var reader: WebExtension? = null
    private val onReader = mutableListOf<(WebExtension?) -> Unit>()

    fun runtime(ctx: Context): GeckoRuntime = _runtime ?: GeckoRuntime.create(
        ctx.applicationContext, GeckoRuntimeSettings.Builder().consoleOutput(false).build()
    ).also { rt ->
        _runtime = rt
        rt.webExtensionController.setPromptDelegate(object : WebExtensionController.PromptDelegate {
            override fun onInstallPromptRequest(
                extension: WebExtension, permissions: Array<String>, origins: Array<String>, dataCollectionPermissions: Array<String>,
            ): GeckoResult<WebExtension.PermissionPromptResponse> {
                val old = extensions.find { it.id == extension.id }?.metaData
                if (extension.id in Addons.quiet && old != null && old.requiredPermissions.toList().containsAll(permissions.toList()) && old.requiredOrigins.toList().containsAll(origins.toList()))
                    return GeckoResult.fromValue(WebExtension.PermissionPromptResponse(true, false, false))
                val r = GeckoResult<WebExtension.PermissionPromptResponse>()
                show(extension, permissions, origins, dataCollectionPermissions) { ok -> r.complete(WebExtension.PermissionPromptResponse(ok, false, false)) }
                return r
            }

            override fun onUpdatePrompt(
                extension: WebExtension, newPermissions: Array<String>, newOrigins: Array<String>, newDataCollectionPermissions: Array<String>,
            ) = allow(extension, newPermissions, newOrigins, newDataCollectionPermissions)

            override fun onOptionalPrompt(
                extension: WebExtension, permissions: Array<String>, origins: Array<String>, dataCollectionPermissions: Array<String>,
            ) = allow(extension, permissions, origins, dataCollectionPermissions)
        })
        rt.webExtensionController.ensureBuiltIn("resource://android/assets/reader/", READER_ID).accept(
            { ext ->
                fun ready(e: WebExtension?) { reader = e; onReader.forEach { it(e) }; onReader.clear() }
                if (ext == null) ready(null) else rt.webExtensionController.setAllowedInPrivateBrowsing(ext, true).accept({ ready(it ?: ext) }, { ready(ext) })
            },
            { onReader.forEach { it(null) }; onReader.clear(); readerFailed = true },
        )
        reload()
    }

    private var readerFailed = false

    private fun allow(e: WebExtension, p: Array<String>, o: Array<String>, d: Array<String>): GeckoResult<AllowOrDeny> {
        val r = GeckoResult<AllowOrDeny>()
        show(e, p, o, d) { ok -> r.complete(if (ok) AllowOrDeny.ALLOW else AllowOrDeny.DENY) }
        return r
    }

    private fun show(e: WebExtension, p: Array<String>, o: Array<String>, d: Array<String>, done: (Boolean) -> Unit) {
        ask?.answer?.invoke(false)
        ask = PermissionAsk(e.metaData.name ?: e.id, p.toList(), o.toList(), d.filter { it != "none" }) { ok -> ask = null; done(ok) }
    }

    private val actionDelegate = object : WebExtension.ActionDelegate {
        override fun onBrowserAction(extension: WebExtension, session: GeckoSession?, action: WebExtension.Action) {
            if (session == null) actions[extension.id] = action
        }
        override fun onTogglePopup(extension: WebExtension, action: WebExtension.Action) = openPopup()
        override fun onOpenPopup(extension: WebExtension, action: WebExtension.Action) = openPopup()
    }

    private fun openPopup(): GeckoResult<GeckoSession>? {
        val rt = _runtime ?: return null
        val s = GeckoSession()
        s.contentDelegate = object : GeckoSession.ContentDelegate {
            override fun onCloseRequest(session: GeckoSession) { if (popup === session) closePopup() }
        }
        s.open(rt)
        popup?.close()
        popup = s
        return GeckoResult.fromValue(s)
    }

    fun closePopup() { popup?.close(); popup = null }

    private val tabDelegate = object : WebExtension.TabDelegate {
        override fun onNewTab(source: WebExtension, createDetails: WebExtension.CreateTabDetails): GeckoResult<GeckoSession>? {
            createDetails.url?.let { openRequest = it }
            return null
        }
        override fun onOpenOptionsPage(source: WebExtension) { source.metaData.optionsPageUrl?.let { openRequest = it } }
    }

    fun reload() {
        val c = _runtime?.webExtensionController ?: return
        c.list().accept({ list ->
            val found = list.orEmpty().filter { !it.isBuiltIn }
            found.forEach { it.setActionDelegate(actionDelegate); it.setTabDelegate(tabDelegate) }
            extensions.clear(); extensions.addAll(found)
            actions.keys.retainAll(found.map { it.id }.toSet())
        }, {})
    }

    fun install(ctx: Context, url: String, method: String = WebExtensionController.INSTALLATION_METHOD_MANAGER, added: (WebExtension) -> Unit = {}, done: (String?) -> Unit) {
        runtime(ctx).webExtensionController.install(url, method).accept(
            { e -> if (e != null) added(e); changed(ctx); reload(); done(null) },
            { e ->
                val code = (e as? WebExtension.InstallException)?.code
                done(ctx.getString(when (code) {
                    WebExtension.InstallException.ErrorCodes.ERROR_SIGNEDSTATE_REQUIRED -> R.string.err_unsigned
                    WebExtension.InstallException.ErrorCodes.ERROR_INCOMPATIBLE -> R.string.err_incompatible
                    else -> R.string.err_install
                }))
            },
        )
    }

    /** Aumenta quando i testi già preparati sono stati scartati. */
    var changes by mutableIntStateOf(0)
        private set
    private fun changed(ctx: Context) {
        val app = ctx.applicationContext
        Thread { Store.get(app).clearPrepared(); android.os.Handler(android.os.Looper.getMainLooper()).post { changes++ } }.start()
    }

    fun updated(ctx: Context) { changed(ctx); reload() }

    fun setEnabled(ctx: Context, e: WebExtension, on: Boolean) {
        val c = _runtime?.webExtensionController ?: return
        val src = WebExtensionController.EnableSource.USER
        (if (on) c.enable(e, src) else c.disable(e, src)).accept({ changed(ctx); reload() }, { reload() })
    }

    fun uninstall(ctx: Context, e: WebExtension) { _runtime?.webExtensionController?.uninstall(e)?.accept({ changed(ctx); reload() }, { reload() }) }

    fun withReader(f: (WebExtension?) -> Unit) = when {
        reader != null -> f(reader)
        readerFailed -> f(null)
        else -> { onReader += f }
    }
}

/** Quello che si vede nelle pagine di Reddit aperte dall'utente: accesso fatto e icone dei subreddit. */
object Reddit {
    var logged by mutableStateOf(false); private set
    val icons = mutableStateMapOf<String, String>()
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("reddit", 0)

    fun load(ctx: Context) {
        for ((k, v) in prefs(ctx).all) if (k == "logged") logged = v == true else if (v is String) icons[k] = v
    }

    fun seen(ctx: Context, m: JSONObject) {
        val e = prefs(ctx).edit()
        if (!m.isNull("logged")) { logged = m.getBoolean("logged"); e.putBoolean("logged", logged) }
        m.optJSONObject("icons")?.let { o ->
            for (k in o.keys()) { val v = o.getString(k); if (v.startsWith("https://") && icons[k] != v) { icons[k] = v; e.putString(k, v) } }
        }
        e.apply()
    }

    fun icon(title: String): String? = if (title.startsWith("r/")) icons[title.drop(2).lowercase()] else null
}

data class Extracted(val title: String, val byline: String, val html: String, val url: String, val image: String? = null, val wall: Boolean = false)

/**
 * Una scheda del browser interno. Con [onArticle] fa anche da "lettore": quando la
 * pagina è pronta ed elaborata dalle estensioni, ne consegna il testo (null = niente da estrarre).
 */
class Tab(private val ctx: Context, private val interactive: Boolean = true, plain: Boolean = false, private val onArticle: ((Extracted?) -> Unit)? = null) {
    private val rt = Gecko.runtime(ctx)
    var url by mutableStateOf(""); private set
    var title by mutableStateOf(""); private set
    var progress by mutableIntStateOf(0); private set
    var canGoBack by mutableStateOf(false); private set
    var fullscreen by mutableStateOf(false); private set
    var crashed by mutableStateOf(false); private set
    /** Feed dichiarati dalla pagina aperta nel browser. */
    var feeds by mutableStateOf<List<String>>(emptyList()); private set
    /** Google aspetta la scelta sui cookie prima di passare all'articolo. */
    var consent by mutableStateOf(false); private set
    /** File .xpi collegati nella pagina aperta. */
    var addons by mutableStateOf<List<String>>(emptyList()); private set
    private var closed = false

    // Scheda privata = nessuna estensione dell'utente (solo il nostro lettore vi è ammesso).
    val session = GeckoSession(GeckoSessionSettings.Builder().usePrivateMode(plain).build()).also { s ->
        s.contentDelegate = object : GeckoSession.ContentDelegate {
            override fun onTitleChange(session: GeckoSession, title: String?) { this@Tab.title = title.orEmpty() }
            override fun onFullScreen(session: GeckoSession, fullScreen: Boolean) { fullscreen = fullScreen }
            override fun onCrash(session: GeckoSession) { crashed = true }
            override fun onExternalResponse(session: GeckoSession, response: org.mozilla.geckoview.WebResponse) {
                // Scaricamento: interessa solo se è un'estensione, anche quando l'indirizzo non lo dice.
                val name = response.headers.entries.firstOrNull { it.key.equals("content-disposition", true) }?.value.orEmpty()
                try { response.body?.close() } catch (_: Exception) { }
                if (interactive && (xpiName(response.uri) != null || name.contains(".xpi", true))) Gecko.addonRequest = response.uri
            }
            override fun onKill(session: GeckoSession) { crashed = true }
        }
        s.progressDelegate = object : GeckoSession.ProgressDelegate {
            override fun onProgressChange(session: GeckoSession, progress: Int) { this@Tab.progress = progress }
        }
        s.navigationDelegate = object : GeckoSession.NavigationDelegate {
            override fun onCanGoBack(session: GeckoSession, canGoBack: Boolean) { this@Tab.canGoBack = canGoBack }
            override fun onLocationChange(
                session: GeckoSession, url: String?, perms: MutableList<GeckoSession.PermissionDelegate.ContentPermission>, hasUserGesture: Boolean,
            ) {
                val u = url.orEmpty()
                if (u.substringBefore('?').substringBefore('#') != this@Tab.url.substringBefore('?').substringBefore('#')) { feeds = emptyList(); addons = emptyList() }
                this@Tab.url = u
            }
            override fun onLoadRequest(session: GeckoSession, request: GeckoSession.NavigationDelegate.LoadRequest): GeckoResult<org.mozilla.geckoview.AllowOrDeny>? {
                val file = addonLink(request.uri) as? AddonLink.File
                // La pagina che mostra il file si può guardare; il file vero si installa.
                if (!interactive || file == null || file.url != request.uri) return null
                Gecko.addonRequest = file.url
                return GeckoResult.fromValue(org.mozilla.geckoview.AllowOrDeny.DENY)
            }
            // Una sola scheda: i link "in nuova finestra" si aprono qui.
            override fun onNewSession(session: GeckoSession, uri: String): GeckoResult<GeckoSession>? { session.loadUri(uri); return null }
        }
        if (interactive) s.promptDelegate = Prompts(ctx)
        s.open(rt)
        // Senza una vista attaccata la pagina verrebbe rallentata.
        if (!interactive) s.setActive(true)
    }

    fun load(target: String) {
        url = target
        Gecko.withReader { ext ->
            if (closed) return@withReader
            if (ext == null) { onArticle?.invoke(null); start(target); return@withReader }
            session.webExtensionController.setMessageDelegate(ext, object : WebExtension.MessageDelegate {
                override fun onMessage(nativeApp: String, message: Any, sender: WebExtension.MessageSender): GeckoResult<Any>? {
                    val m = message as? JSONObject ?: return null
                    // Solo la pagina principale di questa scheda.
                    if (!sender.isTopLevel || closed) return null
                    when (m.optString("type")) {
                        // Nel browser normale basta sapere quali feed offre la pagina.
                        "hello" -> if (onArticle != null) {
                            val page = m.optString("url")
                            consent = page.startsWith("https://consent.google.")
                            // Pagina di passaggio: quella da leggere arriva dopo.
                            if (consent || isGoogleNews(page)) return GeckoResult.fromValue("stop")
                        } else {
                            val a = m.optJSONArray("feeds")
                            val page = m.optString("url")
                            feeds = (listOfNotNull(youtubeFeed(page), youtubeFeed(m.optString("canonical"))) +
                                (0 until (a?.length() ?: 0)).map { a!!.getString(it) }).filter { it.startsWith("http") }.distinct()
                            return GeckoResult.fromValue("stop")
                        }
                        "addons" -> if (onArticle == null) {
                            val a = m.optJSONArray("links")
                            addons = newestFirst(xpiLinks((0 until (a?.length() ?: 0)).joinToString("") { "<a href=\"" + a!!.getString(it).replace("\"", "%22") + "\">" }, url))
                        }
                        "reddit" -> if (onArticle == null) Reddit.seen(ctx, m)
                        "article" -> onArticle?.invoke(Extracted(m.optString("title"), m.optString("byline"), m.optString("html"), m.optString("url"), m.optString("image").ifEmpty { null }, m.optBoolean("wall")))
                        "empty" -> onArticle?.invoke(null)
                    }
                    return null
                }
            }, "albyrss")
            start(target)
        }
    }

    private fun start(target: String) {
        if (interactive) rt.webExtensionController.setTabActive(session, true)
        session.loadUri(target)
    }

    fun reload() {
        if (crashed) { crashed = false; if (!session.isOpen) session.open(rt); session.loadUri(url) } else session.reload()
    }
    fun back() = if (fullscreen) session.exitFullScreen() else session.goBack()
    fun close() {
        if (closed) return
        closed = true
        if (interactive) rt.webExtensionController.setTabActive(session, false)
        session.close()
    }
}

/** Finestre che le pagine possono chiedere: avvisi, conferme, testi, menu a tendina. */
private class Prompts(private val ctx: Context) : GeckoSession.PromptDelegate {
    private fun builder(title: String?) = AlertDialog.Builder(ctx).setTitle(title)

    override fun onAlertPrompt(session: GeckoSession, prompt: GeckoSession.PromptDelegate.AlertPrompt): GeckoResult<GeckoSession.PromptDelegate.PromptResponse> {
        val r = GeckoResult<GeckoSession.PromptDelegate.PromptResponse>()
        builder(prompt.title).setMessage(prompt.message).setPositiveButton(android.R.string.ok, null)
            .setOnDismissListener { r.complete(prompt.dismiss()) }.show()
        return r
    }

    override fun onButtonPrompt(session: GeckoSession, prompt: GeckoSession.PromptDelegate.ButtonPrompt): GeckoResult<GeckoSession.PromptDelegate.PromptResponse> {
        val r = GeckoResult<GeckoSession.PromptDelegate.PromptResponse>()
        var ok = false
        builder(prompt.title).setMessage(prompt.message)
            .setPositiveButton(android.R.string.ok) { _, _ -> ok = true }.setNegativeButton(android.R.string.cancel, null)
            .setOnDismissListener {
                r.complete(prompt.confirm(if (ok) GeckoSession.PromptDelegate.ButtonPrompt.Type.POSITIVE else GeckoSession.PromptDelegate.ButtonPrompt.Type.NEGATIVE))
            }.show()
        return r
    }

    override fun onTextPrompt(session: GeckoSession, prompt: GeckoSession.PromptDelegate.TextPrompt): GeckoResult<GeckoSession.PromptDelegate.PromptResponse> {
        val r = GeckoResult<GeckoSession.PromptDelegate.PromptResponse>()
        val field = EditText(ctx).apply { setText(prompt.defaultValue) }
        var ok = false
        builder(prompt.title).setMessage(prompt.message).setView(field)
            .setPositiveButton(android.R.string.ok) { _, _ -> ok = true }.setNegativeButton(android.R.string.cancel, null)
            .setOnDismissListener { r.complete(if (ok) prompt.confirm(field.text.toString()) else prompt.dismiss()) }.show()
        return r
    }

    override fun onChoicePrompt(session: GeckoSession, prompt: GeckoSession.PromptDelegate.ChoicePrompt): GeckoResult<GeckoSession.PromptDelegate.PromptResponse> {
        val r = GeckoResult<GeckoSession.PromptDelegate.PromptResponse>()
        val flat = prompt.choices.flatMap { c -> c.items?.toList() ?: listOf(c) }.filter { !it.separator && !it.disabled }
        val labels = flat.map { it.label }.toTypedArray()
        val b = builder(prompt.title ?: prompt.message)
        if (prompt.type == GeckoSession.PromptDelegate.ChoicePrompt.Type.MULTIPLE) {
            val on = BooleanArray(flat.size) { flat[it].selected }
            var ok = false
            b.setMultiChoiceItems(labels, on) { _, i, v -> on[i] = v }.setPositiveButton(android.R.string.ok) { _, _ -> ok = true }
                .setOnDismissListener {
                    r.complete(if (ok) prompt.confirm(flat.filterIndexed { i, _ -> on[i] }.map { it.id }.toTypedArray()) else prompt.dismiss())
                }.show()
        } else {
            var pick: String? = null
            b.setItems(labels) { _, i -> pick = flat[i].id }
                .setOnDismissListener { r.complete(pick?.let { prompt.confirm(it) } ?: prompt.dismiss()) }.show()
        }
        return r
    }
}
