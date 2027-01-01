package it.albyrss.app

import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.MediaPlayer
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import android.os.PowerManager
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

/** [audio] = puntata da riprodurre; null = articolo da leggere ad alta voce. */
data class Track(val id: Long, val title: String, val source: String, val audio: String?, val image: String? = null)

/** Stato dell'ascolto, letto dalle schermate. */
object Audio {
    var track by mutableStateOf<Track?>(null)
    var playing by mutableStateOf(false)
    /** Millisecondi per i podcast, numero del brano di testo per la lettura. */
    var position by mutableIntStateOf(0)
    var duration by mutableIntStateOf(0)
    var speed by mutableFloatStateOf(1f)
    var hasNext by mutableStateOf(false)
    var error by mutableStateOf<Int?>(null)
    /** Quando fermarsi (orologio di sistema); [END] = a fine puntata o articolo. */
    var sleepAt by mutableStateOf<Long?>(null)
    const val END = -1L
    val queue = ArrayDeque<Track>()

    fun play(ctx: Context, tracks: List<Track>) {
        if (tracks.isEmpty()) return
        queue.clear(); queue.addAll(tracks)
        ctx.startForegroundService(Intent(ctx, AudioService::class.java).setAction(AudioService.PLAY))
    }

    fun send(ctx: Context, action: String, value: Int = 0) {
        if (track != null) ctx.startService(Intent(ctx, AudioService::class.java).setAction(action).putExtra("value", value))
    }
}

class AudioService : Service() {
    companion object {
        const val PLAY = "play"; const val TOGGLE = "toggle"; const val NEXT = "next"; const val STOP = "stop"
        const val SEEK = "seek"; const val SPEED = "speed"; const val SKIP = "skip"; const val BRIEF = "brief"
        const val JUMP = 15_000
        private const val NOTIFICATION = 77
    }

    private val scope: CoroutineScope = MainScope()
    private lateinit var session: MediaSession
    private lateinit var audio: AudioManager
    private lateinit var focus: AudioFocusRequest
    private lateinit var wake: PowerManager.WakeLock
    private val store by lazy { Store.get(this) }

    private var player: MediaPlayer? = null
    private var prepared = false
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var chunks: List<String> = emptyList()
    private var turn = 0            // scarta gli avvisi della voce ormai superati
    private var loading: Job? = null
    private var resumeAfterFocus = false

    private val noisy = object : BroadcastReceiver() {   // cuffie staccate
        override fun onReceive(c: Context?, i: Intent?) { pause() }
    }

    override fun onBind(intent: Intent?) = null

    override fun onCreate() {
        super.onCreate()
        Notifier.channels(this)
        audio = getSystemService(AudioManager::class.java)
        wake = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "AlbyRSS:audio")
        val attrs = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
        focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN).setAudioAttributes(attrs).setWillPauseWhenDucked(true)
            .setOnAudioFocusChangeListener { change ->
                when (change) {
                    AudioManager.AUDIOFOCUS_GAIN -> if (resumeAfterFocus) resume()
                    AudioManager.AUDIOFOCUS_LOSS -> pause()
                    else -> { val was = Audio.playing; pause(); resumeAfterFocus = was }
                }
            }.build()
        session = MediaSession(this, "AlbyRSS").apply {
            setCallback(object : MediaSession.Callback() {
                override fun onPlay() = resume()
                override fun onPause() = pause()
                override fun onSkipToNext() = next()
                override fun onStop() = stopAll()
                override fun onSeekTo(pos: Long) = seek(pos.toInt())
                override fun onFastForward() = skip(1)
                override fun onRewind() = skip(-1)
            })
            isActive = true
        }
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(noisy, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY), RECEIVER_NOT_EXPORTED)
        else registerReceiver(noisy, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY))
        scope.launch {
            while (true) {
                delay(1000)
                Audio.sleepAt?.let { if (it != Audio.END && System.currentTimeMillis() >= it) { Audio.sleepAt = null; pause() } }
                val p = player
                if (p != null && prepared && Audio.playing) {
                    Audio.position = p.currentPosition
                    if (Audio.position / 1000 % 10 == 0) savePosition()
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            PLAY -> { foreground(); next() }
            TOGGLE -> if (Audio.playing) pause() else resume()
            NEXT -> next()
            SKIP -> skip(intent.getIntExtra("value", 1))
            BRIEF -> {   // dalla notifica del mattino o dal widget
                foreground()
                scope.launch {
                    val list = withContext(Dispatchers.IO) { store.briefing(Briefing.SIZE) }
                    Audio.queue.clear(); Audio.queue.addAll(list.map { Track(it.id, it.title, it.feedTitle, null, it.image) })
                    next()
                }
            }
            SEEK -> seek(intent.getIntExtra("value", 0))
            SPEED -> { applySpeed() }
            STOP -> stopAll()
            else -> if (Audio.track == null) stopSelf()
        }
        return START_NOT_STICKY
    }

    /** Quindici secondi nei podcast, un paragrafo nella lettura. */
    private fun skip(way: Int) {
        val end = (Audio.duration - 1).coerceAtLeast(0)
        if (Audio.track?.audio != null) { if (prepared) seek((player!!.currentPosition + way * JUMP).coerceIn(0, end)) }
        else seek((Audio.position + way).coerceIn(0, end))
    }

    /** Finito da solo: rispetta il timer "a fine puntata". */
    private fun ended() {
        if (Audio.sleepAt == Audio.END) { Audio.sleepAt = null; stopAll() } else next()
    }

    private fun next() {
        val t = Audio.queue.removeFirstOrNull()
        if (t == null) { stopAll(); return }
        release()
        Audio.track = t; Audio.position = 0; Audio.duration = 0; Audio.error = null
        Audio.hasNext = Audio.queue.isNotEmpty()
        Audio.speed = getSharedPreferences("settings", 0).getFloat("speed", 1f)
        if (audio.requestAudioFocus(focus) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) { fail(R.string.err_audio); return }
        if (!wake.isHeld) wake.acquire(4 * 60 * 60_000L)
        Audio.playing = true
        loading = scope.launch {
            withContext(Dispatchers.IO) { store.setRead(t.id, true) }
            if (t.audio != null) startPodcast(t, t.audio) else startSpeech(t)
        }
        update()
    }

    // ---------- Podcast ----------

    private suspend fun startPodcast(t: Track, url: String) {
        val (at, file) = withContext(Dispatchers.IO) { store.position(t.id) to store.article(t.id)?.file?.takeIf { java.io.File(it).exists() } }
        val p = MediaPlayer()
        player = p; prepared = false
        try {
            p.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            p.setDataSource(file ?: url)
            p.setOnPreparedListener {
                if (player !== p) return@setOnPreparedListener
                prepared = true
                Audio.duration = p.duration.coerceAtLeast(0)
                if (at > 5000 && at < p.duration - 15_000) p.seekTo(at)
                if (Audio.playing) { p.start(); applySpeed() }
                update()
            }
            p.setOnCompletionListener {
                if (player !== p) return@setOnCompletionListener
                CoroutineScope(Dispatchers.IO).launch { store.setPosition(t.id, 0); Downloads.remove(this@AudioService, t.id) }
                prepared = false
                ended()
            }
            p.setOnErrorListener { _, _, _ -> if (player === p) fail(R.string.err_audio); true }
            p.prepareAsync()
        } catch (_: Exception) { fail(R.string.err_audio) }
    }

    private fun savePosition() {
        val t = Audio.track ?: return
        val p = player ?: return
        if (t.audio == null || !prepared) return
        val at = p.currentPosition
        CoroutineScope(Dispatchers.IO).launch { store.setPosition(t.id, at) }
    }

    // ---------- Lettura ad alta voce ----------

    private suspend fun startSpeech(t: Track) {
        val text = withContext(Dispatchers.IO) {
            Translate.shown[t.id]?.let { return@withContext speechChunks(it.title, it.blocks) }
            val (feed, full) = store.bodies(t.id)
            speechChunks(t.title, htmlToBlocks(full ?: feed, null))
        }
        chunks = text
        Audio.duration = text.size
        val speak = {
            val lang = guessLanguage(text.joinToString(" ")) ?: Locale.getDefault().language
            val r = tts!!.setLanguage(Locale.forLanguageTag(lang))
            if (r == TextToSpeech.LANG_MISSING_DATA || r == TextToSpeech.LANG_NOT_SUPPORTED) tts!!.language = Locale.getDefault()
            say()
        }
        if (ttsReady) { speak(); return }
        tts?.shutdown()
        tts = TextToSpeech(this) { status ->
            scope.launch {
                if (Audio.track != t) return@launch
                if (status != TextToSpeech.SUCCESS) { fail(R.string.err_tts); return@launch }
                ttsReady = true
                tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(id: String?) = Unit
                    override fun onDone(id: String?) { scope.launch { spoken(id) } }
                    @Deprecated("Deprecated in Java") override fun onError(id: String?) { scope.launch { spoken(id) } }
                    override fun onError(id: String?, code: Int) {
                        scope.launch { if (id == "$turn/0") fail(R.string.err_tts) else spoken(id) }
                    }
                })
                speak()
            }
        }
    }

    private fun say() {
        if (!Audio.playing) return
        val i = Audio.position
        if (i >= chunks.size) { ended(); return }
        tts?.setSpeechRate(Audio.speed)
        if (tts?.speak(chunks[i], TextToSpeech.QUEUE_FLUSH, null, "$turn/$i") != TextToSpeech.SUCCESS) fail(R.string.err_tts)
    }

    private fun spoken(id: String?) {
        if (id != "$turn/${Audio.position}" || !Audio.playing) return
        Audio.position++
        say()
    }

    // ---------- Comandi ----------

    private fun pause() {
        resumeAfterFocus = false
        if (!Audio.playing) return
        Audio.playing = false
        if (Audio.track?.audio != null) { if (prepared) player?.pause(); savePosition() } else { turn++; tts?.stop() }
        if (wake.isHeld) wake.release()
        update()
    }

    private fun resume() {
        resumeAfterFocus = false
        if (Audio.track == null || Audio.playing) return
        if (Audio.error != null) { Audio.queue.addFirst(Audio.track!!); next(); return }
        if (audio.requestAudioFocus(focus) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) return
        if (!wake.isHeld) wake.acquire(4 * 60 * 60_000L)
        Audio.playing = true
        if (Audio.track?.audio != null) { if (prepared) { player?.start(); applySpeed() } } else if (ttsReady) say()
        update()
    }

    private fun seek(v: Int) {
        if (Audio.track?.audio != null) { if (!prepared) return; player?.seekTo(v); Audio.position = v; savePosition() }
        else { turn++; tts?.stop(); Audio.position = v.coerceIn(0, (chunks.size - 1).coerceAtLeast(0)); say() }
        update()
    }

    private fun applySpeed() {
        if (Audio.track?.audio != null) {
            val p = player ?: return
            if (prepared && Audio.playing) try { p.playbackParams = p.playbackParams.setSpeed(Audio.speed) } catch (_: Exception) { }
        } else if (Audio.playing) { turn++; tts?.stop(); say() }
        update()
    }

    private fun fail(message: Int) {
        release()
        Audio.error = message
        Audio.playing = false
        if (wake.isHeld) wake.release()
        update()
    }

    private fun release() {
        loading?.cancel()
        savePosition()
        turn++
        tts?.stop()
        player?.release()
        player = null; prepared = false
        chunks = emptyList()
    }

    private fun stopAll() {
        release()
        Audio.track = null; Audio.playing = false; Audio.error = null; Audio.queue.clear(); Audio.sleepAt = null
        audio.abandonAudioFocusRequest(focus)
        if (wake.isHeld) wake.release()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        release()
        tts?.shutdown()
        unregisterReceiver(noisy)
        session.release()
        if (wake.isHeld) wake.release()
        Audio.track = null; Audio.playing = false
        scope.cancel()
        super.onDestroy()
    }

    // ---------- Notifica e comandi di sistema ----------

    private fun command(action: String, value: Int): PendingIntent =
        PendingIntent.getService(this, action.hashCode() + value, Intent(this, AudioService::class.java).setAction(action).putExtra("value", value), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    private fun notification(): Notification {
        val t = Audio.track
        fun action(icon: Int, label: Int, a: String, value: Int = 0) =
            Notification.Action.Builder(android.graphics.drawable.Icon.createWithResource(this, icon), getString(label), command(a, value)).build()
        val b = Notification.Builder(this, Notifier.AUDIO).setSmallIcon(R.drawable.ic_stat).setOngoing(Audio.playing)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setContentTitle(t?.title ?: getString(R.string.app_name)).setContentText(Audio.error?.let { getString(it) } ?: t?.source)
            .setContentIntent(Notifier.openArticle(this, t?.id))
            .addAction(action(android.R.drawable.ic_media_rew, R.string.skip_back, SKIP, -1))
            .addAction(if (Audio.playing) action(android.R.drawable.ic_media_pause, R.string.pause, TOGGLE) else action(android.R.drawable.ic_media_play, R.string.play, TOGGLE))
        b.addAction(action(android.R.drawable.ic_media_ff, R.string.skip_forward, SKIP, 1))
        if (Audio.hasNext) b.addAction(action(android.R.drawable.ic_media_next, R.string.next, NEXT))
        b.addAction(action(android.R.drawable.ic_menu_close_clear_cancel, R.string.close, STOP))
        return b.setStyle(Notification.MediaStyle().setMediaSession(session.sessionToken).setShowActionsInCompactView(0, 1, 2)).build()
    }

    private fun foreground() {
        if (Build.VERSION.SDK_INT >= 29) startForeground(NOTIFICATION, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        else startForeground(NOTIFICATION, notification())
    }

    private fun update() {
        val t = Audio.track ?: return
        val podcast = t.audio != null
        session.setMetadata(MediaMetadata.Builder().putString(MediaMetadata.METADATA_KEY_TITLE, t.title).putString(MediaMetadata.METADATA_KEY_ARTIST, t.source)
            .putLong(MediaMetadata.METADATA_KEY_DURATION, if (podcast) Audio.duration.toLong() else -1L).build())
        session.setPlaybackState(PlaybackState.Builder()
            .setActions(PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE or PlaybackState.ACTION_STOP or
                PlaybackState.ACTION_FAST_FORWARD or PlaybackState.ACTION_REWIND or
                (if (Audio.hasNext) PlaybackState.ACTION_SKIP_TO_NEXT else 0L) or (if (podcast) PlaybackState.ACTION_SEEK_TO else 0L))
            .setState(if (Audio.playing) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED, if (podcast) Audio.position.toLong() else PlaybackState.PLAYBACK_POSITION_UNKNOWN, Audio.speed)
            .build())
        getSystemService(android.app.NotificationManager::class.java).notify(NOTIFICATION, notification())
    }
}
