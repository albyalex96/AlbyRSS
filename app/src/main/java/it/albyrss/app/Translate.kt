package it.albyrss.app

import android.content.Context
import com.google.android.gms.tasks.Task
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.common.model.RemoteModelManager
import com.google.mlkit.nl.languageid.LanguageIdentification
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.TranslateRemoteModel
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.Translator
import com.google.mlkit.nl.translate.TranslatorOptions
import kotlinx.coroutines.suspendCancellableCoroutine
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Un articolo tradotto; [from] è la lingua di partenza. */
class Translated(val title: String, val blocks: List<Block>, val from: String)

/** Traduzione sul telefono: il testo non viene mandato a nessuno, si scaricano solo i pacchetti delle lingue. */
object Translate {
    /** Articoli che in questo momento si vedono tradotti: l'ascolto legge questi. */
    val shown = ConcurrentHashMap<Long, Translated>()
    /** Gli ultimi tradotti per intero, per non rifare il lavoro. */
    private val done = object : LinkedHashMap<String, Translated>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Translated>?) = size > 20
    }

    fun target(ctx: Context): String = TranslateLanguage.fromLanguageTag(ctx.resources.configuration.locales[0].language) ?: TranslateLanguage.ENGLISH
    fun name(ctx: Context, lang: String): String = Locale.forLanguageTag(lang).getDisplayLanguage(ctx.resources.configuration.locales[0])

    private suspend fun <T> Task<T>.await(): T = suspendCancellableCoroutine { k ->
        addOnSuccessListener { k.resume(it) }; addOnFailureListener { k.resumeWithException(it) }; addOnCanceledListener { k.cancel() }
    }

    /** La lingua del testo, se è una di quelle traducibili. */
    suspend fun detect(title: String, blocks: List<Block>): String? {
        val text = (listOf(title) + blocks.filterIsInstance<Block.Text>().map { plainText(it.html) }).joinToString(" ").take(3000)
        val id = LanguageIdentification.getClient()
        val tag = try { id.identifyLanguage(text).await() } finally { id.close() }
        return TranslateLanguage.fromLanguageTag(tag.substringBefore('-')) ?: guessLanguage(text)
    }

    private fun model(lang: String) = TranslateRemoteModel.Builder(lang).build()

    /** Lingue ancora da scaricare. L'inglese è sempre compreso. */
    suspend fun missing(langs: List<String>): List<String> =
        langs.distinct().filter { it != TranslateLanguage.ENGLISH && !RemoteModelManager.getInstance().isModelDownloaded(model(it)).await() }

    suspend fun download(langs: List<String>) {
        for (l in langs) RemoteModelManager.getInstance().download(model(l), DownloadConditions.Builder().build()).await()
    }

    /** [partial] riceve l'articolo man mano che viene tradotto, dall'alto. */
    suspend fun run(title: String, blocks: List<Block>, from: String, to: String, partial: (Translated) -> Unit) {
        val key = "$from$to$title${blocks.hashCode()}"
        done[key]?.let { partial(it); return }
        val tr = Translation.getClient(TranslatorOptions.Builder().setSourceLanguage(from).setTargetLanguage(to).build())
        try {
            val head = tr.translate(title).await()
            val out = blocks.toMutableList()
            partial(Translated(head, out.toList(), from))
            for ((i, b) in blocks.withIndex()) if (b is Block.Text && b.kind != TextKind.PRE) {
                out[i] = b.copy(html = b.html.split("<br>").map { line(tr, it) }.joinToString("<br>"))
                partial(Translated(head, out.toList(), from))
            }
            done[key] = Translated(head, out.toList(), from)
        } finally { tr.close() }
    }

    private suspend fun line(tr: Translator, html: String): String {
        val plain = plainText(html)
        if (plain.none { it.isLetter() }) return html
        val text = tr.translate(plain).await()
        // I link tornano al loro posto cercando nella traduzione le parole che li contenevano.
        return relink(text, anchors(html).map { (url, words) -> url to (if (words == plain) listOf(text) else listOf(tr.translate(words).await(), words)) })
    }
}
