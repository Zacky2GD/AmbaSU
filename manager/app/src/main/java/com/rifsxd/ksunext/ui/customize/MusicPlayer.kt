package com.rifsxd.ksunext.ui.customize

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.Intent
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.rifsxd.ksunext.R
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import com.rifsxd.ksunext.ui.component.SwitchItem
import com.rifsxd.ksunext.ui.util.LocalSnackbarHost
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.glass.glassPanel
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Slider
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.io.File
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

// ---------------------------------------------------------------------------
// Music player engine (AmbaSU7: dual ExoPlayer with crossfade + media session)
// ---------------------------------------------------------------------------

data class MusicTrack(
    val fileName: String,
    val title: String,
    val durationMs: Long,
    // AmbaSU5: YouTube Music tracks carry a videoId (fileName is then the
    // synthetic "yt:<videoId>"); local tracks leave these null/empty.
    val videoId: String? = null,
    val artist: String = "",
    val thumbnailUrl: String? = null,
)

enum class MusicQueueSource { LOCAL, YOUTUBE }

/**
 * AmbaSU15: where the active queue was started from, shown as the
 * "Playing from X" pill in Now Playing. Null when unknown (the
 * pill hides; never faked).
 */
enum class QueueOrigin { SEARCH, LIBRARY, RADIO, HOME, LOCAL }

object MusicPlayer {
    var playlist by mutableStateOf<List<MusicTrack>>(emptyList())
    /** AmbaSU5: in-memory YouTube queue (search results / playlist / radio). */
    var ytQueue by mutableStateOf<List<MusicTrack>>(emptyList())
    var queueSource by mutableStateOf(MusicQueueSource.LOCAL)
    /** AmbaSU15: origin of the active queue (Search/Library/Radio/Home/Local). */
    var queueOrigin by mutableStateOf<QueueOrigin?>(null)
    var currentIndex by mutableStateOf(-1)
    var isPlaying by mutableStateOf(false)
    var isBuffering by mutableStateOf(false)
    var streamError by mutableStateOf<String?>(null)
    /** AmbaSU8: human-readable detail behind [streamError] for the Details dialog. */
    var lastFailureDetails by mutableStateOf<String?>(null)
    var positionMs by mutableStateOf(0L)
    var durationMs by mutableStateOf(0L)
    var shuffle by mutableStateOf(false)
    var repeatOne by mutableStateOf(false)
    var autoStart by mutableStateOf(false)
    var ytRadio by mutableStateOf(true)
    // AmbaSU7
    var crossfade by mutableStateOf(true)
    var crossfadeMs by mutableStateOf(5000)
    var backgroundPlay by mutableStateOf(true)
    /** AmbaSU13: idle Now Playing auto-opens fullscreen lyrics. */
    var autoShowLyrics by mutableStateOf(true)

    /** The queue next/prev/completion operate on, per the active mode. */
    val activeQueue: List<MusicTrack>
        get() = if (queueSource == MusicQueueSource.YOUTUBE) ytQueue else playlist

    val hasQueue: Boolean get() = activeQueue.isNotEmpty()

    private var appContext: Context? = null

    /** Localized user-facing string (appContext is set by init() before any playback path runs). */
    private fun str(resId: Int, vararg args: Any): String =
        appContext?.getString(resId, *args) ?: ""

    private var playerA: ExoPlayer? = null
    private var playerB: ExoPlayer? = null
    private var active: ExoPlayer? = null
    // AmbaSU8: music-path exceptions land in the diagnostics log instead
    // of vanishing (SupervisorJob keeps the scope alive either way).
    private val scope = CoroutineScope(
        SupervisorJob() + Dispatchers.Main +
            CoroutineExceptionHandler { _, e -> DiagLog.logError("music", "uncaught in music scope", e) }
    )
    private var ticker: Job? = null
    private var fadeJob: Job? = null
    private var fading = false
    private var fadeTargetIndex = -1
    private var standbyReadyAction: (() -> Unit)? = null
    private var resolveAttempts = 0
    private var radioPrefetchedFor: String? = null
    private var startedActivities = 0

    /** MusicService hooks this to re-point its media session after a crossfade swap. */
    var onActivePlayerChanged: ((ExoPlayer) -> Unit)? = null

    val currentTrack: MusicTrack? get() = activeQueue.getOrNull(currentIndex)

    fun activeExoPlayer(): ExoPlayer? {
        ensurePlayers()
        return active
    }

    fun init(context: Context) {
        if (appContext != null) return
        val ctx = context.applicationContext
        appContext = ctx
        DiagLog.init(ctx)
        val p = CustomizePrefs.prefs(ctx)
        autoStart = p.musicAutoStart()
        shuffle = p.getBoolean(CustomizePrefs.KEY_MUSIC_SHUFFLE, false)
        repeatOne = p.getBoolean(CustomizePrefs.KEY_MUSIC_REPEAT, false)
        ytRadio = p.getBoolean(CustomizePrefs.KEY_YT_RADIO, true)
        crossfade = p.getBoolean(CustomizePrefs.KEY_MUSIC_CROSSFADE, true)
        crossfadeMs = p.getInt(CustomizePrefs.KEY_MUSIC_CROSSFADE_MS, 5000).coerceIn(0, 12_000)
        backgroundPlay = p.getBoolean(CustomizePrefs.KEY_MUSIC_BACKGROUND, true)
        autoShowLyrics = p.getBoolean(CustomizePrefs.KEY_MUSIC_AUTO_LYRICS, true)
        loadRecentsAndFavorites()
        // AmbaSU7: when background play is off, leaving the app pauses music
        // (the pre-AmbaSU7 behavior). A started-activity counter is enough;
        // no extra lifecycle dependency needed.
        (ctx as? Application)?.registerActivityLifecycleCallbacks(
            object : Application.ActivityLifecycleCallbacks {
                override fun onActivityStarted(activity: Activity) { startedActivities++ }
                override fun onActivityStopped(activity: Activity) {
                    startedActivities--
                    if (startedActivities <= 0 && !backgroundPlay && isPlaying) pause()
                }
                override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {}
                override fun onActivityResumed(activity: Activity) {}
                override fun onActivityPaused(activity: Activity) {}
                override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
                override fun onActivityDestroyed(activity: Activity) {}
            }
        )
        val names = p.musicPlaylist()
        if (names.isEmpty()) return
        scope.launch(Dispatchers.IO) {
            val dir = CustomizePrefs.musicDir(ctx)
            val titles = p.musicTitles()
            val tracks = names.mapNotNull { name ->
                val f = File(dir, name)
                if (f.exists()) trackOf(f, titles[name]) else null
            }
            withContext(Dispatchers.Main) {
                playlist = tracks
                queueOrigin = QueueOrigin.LOCAL
                if (tracks.isNotEmpty()) {
                    val idx = p.getInt(CustomizePrefs.KEY_MUSIC_LAST_INDEX, 0)
                        .coerceIn(0, tracks.lastIndex)
                    val pos = p.getInt(CustomizePrefs.KEY_MUSIC_LAST_POS, 0)
                    if (autoStart) play(idx, pos) else load(idx, pos, autoPlay = false)
                }
            }
        }
    }

    fun updateAutoStart(value: Boolean) {
        autoStart = value
        appContext?.let { CustomizePrefs.prefs(it).edit { putBoolean(CustomizePrefs.KEY_MUSIC_AUTOSTART, value) } }
    }

    fun updateShuffle(value: Boolean) {
        shuffle = value
        appContext?.let { CustomizePrefs.prefs(it).edit { putBoolean(CustomizePrefs.KEY_MUSIC_SHUFFLE, value) } }
    }

    fun updateRepeatOne(value: Boolean) {
        repeatOne = value
        appContext?.let { CustomizePrefs.prefs(it).edit { putBoolean(CustomizePrefs.KEY_MUSIC_REPEAT, value) } }
    }

    fun updateYtRadio(value: Boolean) {
        ytRadio = value
        appContext?.let { CustomizePrefs.prefs(it).edit { putBoolean(CustomizePrefs.KEY_YT_RADIO, value) } }
    }

    fun updateCrossfade(value: Boolean) {
        crossfade = value
        if (!value) cancelFade()
        appContext?.let { CustomizePrefs.prefs(it).edit { putBoolean(CustomizePrefs.KEY_MUSIC_CROSSFADE, value) } }
    }

    fun updateCrossfadeMs(value: Int) {
        crossfadeMs = value.coerceIn(0, 12_000)
        appContext?.let { CustomizePrefs.prefs(it).edit { putInt(CustomizePrefs.KEY_MUSIC_CROSSFADE_MS, crossfadeMs) } }
    }

    fun updateAutoShowLyrics(value: Boolean) {
        autoShowLyrics = value
        appContext?.let { CustomizePrefs.prefs(it).edit { putBoolean(CustomizePrefs.KEY_MUSIC_AUTO_LYRICS, value) } }
    }

    fun updateBackgroundPlay(value: Boolean) {
        backgroundPlay = value
        appContext?.let { CustomizePrefs.prefs(it).edit { putBoolean(CustomizePrefs.KEY_MUSIC_BACKGROUND, value) } }
        if (value) {
            if (isPlaying) startServiceIfNeeded()
        } else {
            stopService()
            if (startedActivities <= 0 && isPlaying) pause()
        }
    }

    /** Starts streaming [songs] from [index]; the list becomes the YouTube queue. */
    fun playYtQueue(songs: List<YtSong>, index: Int, origin: QueueOrigin? = null) {
        if (songs.isEmpty()) return
        queueOrigin = origin
        ytQueue = songs.map { s ->
            MusicTrack(
                fileName = "yt:${s.videoId}",
                title = s.title,
                durationMs = s.durationMs,
                videoId = s.videoId,
                artist = s.artist,
                thumbnailUrl = s.thumbnailUrl,
            )
        }
        queueSource = MusicQueueSource.YOUTUBE
        streamError = null
        lastFailureDetails = null
        radioPrefetchedFor = null
        load(index.coerceIn(0, ytQueue.lastIndex), 0, autoPlay = true)
    }

    fun toggle() {
        val p = active
        if (p == null || p.currentMediaItem == null) {
            if (activeQueue.isNotEmpty()) play(if (currentIndex >= 0) currentIndex else 0, positionMs.toInt())
            return
        }
        if (isPlaying) pause() else {
            p.play()
            startServiceIfNeeded()
        }
    }

    fun play(index: Int, startPosMs: Int = 0) = load(index, startPosMs, autoPlay = true)

    /** Plays a local-library track, switching the active queue back to Local. */
    fun playLocal(index: Int) {
        queueSource = MusicQueueSource.LOCAL
        queueOrigin = QueueOrigin.LOCAL
        streamError = null
        lastFailureDetails = null
        load(index, 0, autoPlay = true)
    }

    /**
     * AmbaSU13: manual skips hard-load immediately. Routing them through
     * the crossfade path made next/prev look dead: the fade only swaps
     * [currentIndex] after the incoming stream resolves AND the full
     * fade duration elapses (seconds of old-track UI), and a standby
     * stream error aborted the fade silently. Crossfade now applies
     * only to automatic end-of-track transitions.
     */
    fun next() {
        if (activeQueue.isEmpty()) return
        DiagLog.log("music", "next from index=$currentIndex queue=${activeQueue.size}")
        if (activeQueue.size <= 1 && queueSource == MusicQueueSource.YOUTUBE && ytRadio) {
            extendRadioAndPlay()
            return
        }
        hardLoad(nextIndex(), 0, autoPlay = true)
    }

    fun prev() {
        if (activeQueue.isEmpty()) return
        DiagLog.log("music", "prev from index=$currentIndex pos=$positionMs")
        if (positionMs > 3_000L) {
            seekTo(0L)
            return
        }
        val idx = if (currentIndex <= 0) activeQueue.lastIndex else currentIndex - 1
        hardLoad(idx, 0, autoPlay = true)
    }

    fun seekTo(ms: Long) {
        val p = active ?: return
        cancelFade()
        val target = ms.coerceIn(0L, durationMs.coerceAtLeast(0L))
        runCatching { p.seekTo(target) }
        positionMs = target
        saveLast()
    }

    /** AmbaSU10: jump straight to a queue position (queue sheet taps). */
    fun jumpTo(index: Int) {
        // AmbaSU13: manual jump, hard-load like next/prev.
        if (index in activeQueue.indices) hardLoad(index, 0, autoPlay = true)
    }

    // -----------------------------------------------------------------
    // AmbaSU10: recents, favorites, play counts
    // -----------------------------------------------------------------

    /** Recently played tracks, newest first (max 20), persisted as JSON. */
    var recents by mutableStateOf<List<MusicTrack>>(emptyList())
    /** Favorite track ids: videoId for YouTube tracks, fileName for local. */
    var favorites by mutableStateOf<Set<String>>(emptySet())
    /** Total number of track starts, for the library stats card. */
    var totalPlays by mutableStateOf(0)

    fun trackId(track: MusicTrack): String = track.videoId ?: track.fileName

    fun isFavorite(track: MusicTrack): Boolean = trackId(track) in favorites

    fun toggleFavorite(track: MusicTrack) {
        val id = trackId(track)
        favorites = if (id in favorites) favorites - id else favorites + id
        appContext?.let { ctx ->
            CustomizePrefs.prefs(ctx).edit {
                putString(
                    CustomizePrefs.KEY_MUSIC_FAVORITES,
                    org.json.JSONArray(favorites.toList()).toString()
                )
            }
        }
    }

    /** Favorite tracks resolvable right now (local library + recents + queue). */
    fun favoriteTracks(): List<MusicTrack> {
        val pool = (playlist + ytQueue + recents).distinctBy { trackId(it) }
        return pool.filter { trackId(it) in favorites }
    }

    private fun recordPlay(track: MusicTrack) {
        totalPlays += 1
        recents = (listOf(track) + recents.filter { trackId(it) != trackId(track) }).take(20)
        appContext?.let { ctx ->
            val arr = org.json.JSONArray()
            recents.forEach { t ->
                arr.put(
                    org.json.JSONObject()
                        .put("fileName", t.fileName)
                        .put("title", t.title)
                        .put("durationMs", t.durationMs)
                        .put("videoId", t.videoId ?: org.json.JSONObject.NULL)
                        .put("artist", t.artist)
                        .put("thumbnailUrl", t.thumbnailUrl ?: org.json.JSONObject.NULL)
                )
            }
            CustomizePrefs.prefs(ctx).edit {
                putString(CustomizePrefs.KEY_MUSIC_RECENTS, arr.toString())
                putInt(CustomizePrefs.KEY_MUSIC_PLAYS, totalPlays)
            }
        }
    }

    private fun loadRecentsAndFavorites() {
        val ctx = appContext ?: return
        val p = CustomizePrefs.prefs(ctx)
        totalPlays = p.getInt(CustomizePrefs.KEY_MUSIC_PLAYS, 0)
        runCatching {
            val favArr = org.json.JSONArray(p.getString(CustomizePrefs.KEY_MUSIC_FAVORITES, "[]"))
            favorites = buildSet { for (i in 0 until favArr.length()) add(favArr.getString(i)) }
        }
        runCatching {
            val arr = org.json.JSONArray(p.getString(CustomizePrefs.KEY_MUSIC_RECENTS, "[]"))
            recents = buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    add(
                        MusicTrack(
                            fileName = o.optString("fileName"),
                            title = o.optString("title"),
                            durationMs = o.optLong("durationMs"),
                            videoId = o.optString("videoId").takeIf { it.isNotBlank() && it != "null" },
                            artist = o.optString("artist"),
                            thumbnailUrl = o.optString("thumbnailUrl").takeIf { it.isNotBlank() && it != "null" },
                        )
                    )
                }
            }.filter { it.fileName.isNotBlank() }
        }
    }

    /**
     * AmbaSU10: start radio from the current YouTube track (or [seed]
     * when nothing is playing): queue becomes seed + RDAMVM continuation.
     */
    fun startRadio(seed: YtSong? = null) {
        val ctx = appContext ?: return
        updateYtRadio(true)
        val current = currentTrack
        val seedSong = seed ?: current?.takeIf { it.videoId != null }?.let {
            YtSong(it.videoId!!, it.title, it.artist, it.durationMs, it.thumbnailUrl)
        } ?: return
        scope.launch {
            val radio = runCatching { YtMusicClient.radioQueue(ctx, seedSong.videoId) }
                .onFailure { DiagLog.logError("yt", "radio start failed", it) }
                .getOrDefault(emptyList())
            if (radio.isEmpty()) {
                if (current?.videoId != seedSong.videoId) playYtQueue(listOf(seedSong), 0, QueueOrigin.RADIO)
                return@launch
            }
            val merged = (listOf(seedSong) + radio.filter { it.videoId != seedSong.videoId })
            playYtQueue(merged, 0, QueueOrigin.RADIO)
        }
    }

    fun importTracks(uris: List<Uri>, onDone: (added: Int) -> Unit) {
        val ctx = appContext ?: return onDone(0)
        if (uris.isEmpty()) return onDone(0)
        scope.launch(Dispatchers.IO) {
            val dir = CustomizePrefs.musicDir(ctx)
            val added = mutableListOf<MusicTrack>()
            val newTitles = mutableMapOf<String, String>()
            for (uri in uris) {
                runCatching {
                    val displayName = queryDisplayName(ctx, uri) ?: "track-${System.currentTimeMillis()}.mp3"
                    val safeName = uniqueFileName(dir, sanitize(displayName))
                    val dest = File(dir, safeName)
                    ctx.contentResolver.openInputStream(uri)?.use { input ->
                        dest.outputStream().use { output -> input.copyTo(output) }
                    } ?: error("cannot open $uri")
                    // AmbaSU4: keep the SAF display name so the library never
                    // falls back to a raw internal/UUID file name.
                    val cleanDisplay = displayName.substringBeforeLast('.', displayName).trim()
                    if (cleanDisplay.isNotBlank()) newTitles[safeName] = cleanDisplay
                    added += trackOf(dest, cleanDisplay.ifBlank { null })
                }.onFailure { DiagLog.logError("music", "import failed for one file", it) }
            }
            if (newTitles.isNotEmpty()) {
                val prefs = CustomizePrefs.prefs(ctx)
                prefs.saveMusicTitles(prefs.musicTitles() + newTitles)
            }
            withContext(Dispatchers.Main) {
                if (added.isNotEmpty()) {
                    val wasEmpty = playlist.isEmpty()
                    playlist = playlist + added
                    savePlaylist()
                    if (wasEmpty && queueSource == MusicQueueSource.LOCAL) load(0, 0, autoPlay = false)
                }
                onDone(added.size)
            }
        }
    }

    fun removeTrack(index: Int) {
        val ctx = appContext ?: return
        val track = playlist.getOrNull(index) ?: return
        val wasCurrent = index == currentIndex
        playlist = playlist.toMutableList().also { it.removeAt(index) }
        val prefs = CustomizePrefs.prefs(ctx)
        prefs.saveMusicTitles(prefs.musicTitles() - track.fileName)
        scope.launch(Dispatchers.IO) { runCatching { File(CustomizePrefs.musicDir(ctx), track.fileName).delete() } }
        savePlaylist()
        if (queueSource != MusicQueueSource.LOCAL) return
        when {
            playlist.isEmpty() -> {
                cancelFade()
                active?.stop()
                active?.clearMediaItems()
                currentIndex = -1
                positionMs = 0L
                durationMs = 0L
                isPlaying = false
            }
            wasCurrent -> {
                val wasPlaying = isPlaying
                load(index.coerceAtMost(playlist.lastIndex), 0, autoPlay = wasPlaying)
            }
            index < currentIndex -> currentIndex -= 1
        }
        saveLast()
    }

    fun moveTrack(index: Int, delta: Int) {
        val target = index + delta
        if (index !in playlist.indices || target !in playlist.indices) return
        val list = playlist.toMutableList()
        val item = list.removeAt(index)
        list.add(target, item)
        playlist = list
        if (queueSource == MusicQueueSource.LOCAL) {
            if (currentIndex == index) currentIndex = target
            else if (currentIndex == target) currentIndex = index
        }
        savePlaylist()
        saveLast()
    }

    // -- player plumbing ------------------------------------------------------

    private fun standby(): ExoPlayer? = if (active === playerA) playerB else playerA

    private fun ensurePlayers() {
        val ctx = appContext ?: return
        if (playerA != null) return
        playerA = buildPlayer(ctx)
        playerB = buildPlayer(ctx)
        active = playerA
        playerA?.addListener(makeListener(playerA!!))
        playerB?.addListener(makeListener(playerB!!))
    }

    /**
     * AmbaSU8: HTTP factory whose User-Agent follows the InnerTube
     * client that resolved the current stream. googlevideo can 403
     * when the fetching UA does not match the resolving client, so the
     * UA is set per stream (see [setAndPlay]) instead of being baked
     * into the player. The factory reads [currentUserAgent] each time
     * ExoPlayer opens a connection.
     */
    @Volatile private var currentUserAgent: String =
        "com.google.android.youtube/21.26.364 (Linux; U; Android 14)"

    private fun uaHttpFactory(): DataSource.Factory = DataSource.Factory {
        // AmbaSU9: googlevideo streams go through the chunked bounded-
        // range fetcher (open-ended ranges 403 on PO-token-walled
        // clients); everything else uses the standard HTTP source.
        ChunkedGoogleVideoDataSource(
            userAgentProvider = { currentUserAgent },
            fallback = DefaultHttpDataSource.Factory()
                .setUserAgent(currentUserAgent)
                .setAllowCrossProtocolRedirects(true)
                .setConnectTimeoutMs(15_000)
                .setReadTimeoutMs(20_000)
                .createDataSource()
        )
    }

    private fun buildPlayer(ctx: Context): ExoPlayer {
        // AmbaSU7: ExoPlayer with a real HTTP stack. MediaPlayer sent no
        // User-Agent and choked on googlevideo redirects/throttling, which
        // is why Online "wasnt running" on device while VM tests passed.
        val dataSourceFactory = DefaultDataSource.Factory(ctx, uaHttpFactory())
        return ExoPlayer.Builder(ctx)
            .setMediaSourceFactory(
                DefaultMediaSourceFactory(ctx).setDataSourceFactory(dataSourceFactory)
            )
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build(),
                true // handle audio focus
            )
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .setHandleAudioBecomingNoisy(true)
            .build()
    }

    private fun makeListener(player: ExoPlayer) = object : Player.Listener {
        override fun onPlaybackStateChanged(playbackState: Int) {
            if (player === active) {
                isBuffering = playbackState == Player.STATE_BUFFERING
                if (playbackState == Player.STATE_READY) {
                    val d = player.duration
                    if (d > 0) durationMs = d
                }
                if (playbackState == Player.STATE_ENDED) onActiveEnded()
            } else if (playbackState == Player.STATE_READY) {
                standbyReadyAction?.invoke()
                standbyReadyAction = null
            }
        }

        override fun onIsPlayingChanged(playing: Boolean) {
            if (player !== active) return
            isPlaying = playing
            if (playing) {
                startTicker()
                startServiceIfNeeded()
            } else if (!fading) {
                ticker?.cancel()
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            if (player === active) onActiveError(error) else abortFade()
        }
    }

    private fun mediaItemFor(track: MusicTrack, uri: String): MediaItem =
        MediaItem.Builder()
            .setUri(uri)
            .setMediaId(track.fileName)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(track.title)
                    .setArtist(track.artist.ifBlank { null })
                    .setAlbumTitle("AmbaSU")
                    .apply { track.thumbnailUrl?.let { setArtworkUri(Uri.parse(it)) } }
                    .build()
            )
            .build()

    /** Resolved playback target: URI plus the UA ExoPlayer must present (YT only). */
    private data class PlayTarget(val uri: String, val userAgent: String?)

    private suspend fun resolveUri(ctx: Context, track: MusicTrack): Result<PlayTarget> {
        val vid = track.videoId
        if (vid != null) {
            return runCatching { YtMusicClient.resolveStream(ctx, vid) }
                .map { PlayTarget(it.url, it.userAgent) }
                .onFailure { DiagLog.logError("music", "resolve failed for $vid", it) }
        }
        val file = File(CustomizePrefs.musicDir(ctx), track.fileName)
        return if (file.exists()) Result.success(PlayTarget(Uri.fromFile(file).toString(), null))
        else Result.failure(IllegalStateException(ctx.getString(R.string.ambasu_music_track_missing)))
    }

    private fun setAndPlay(p: ExoPlayer, track: MusicTrack, target: PlayTarget, startPosMs: Int, autoPlay: Boolean) {
        target.userAgent?.let { currentUserAgent = it }
        DiagLog.log(
            "music",
            "play ${track.videoId ?: track.fileName} via ${DiagLog.hostOf(target.uri)} " +
                "ua=${target.userAgent?.substringBefore(' ') ?: "local"}"
        )
        p.setMediaItem(mediaItemFor(track, target.uri))
        if (startPosMs > 0) p.seekTo(startPosMs.toLong())
        p.prepare()
        p.playWhenReady = autoPlay
        if (autoPlay) startServiceIfNeeded()
    }

    // -- loading / crossfade ----------------------------------------------------

    private fun load(index: Int, startPosMs: Int, autoPlay: Boolean) {
        val track = activeQueue.getOrNull(index) ?: return
        val canFade = crossfade && crossfadeMs > 0 && autoPlay && startPosMs == 0 &&
            active != null && active!!.isPlaying && index != currentIndex && activeQueue.size > 1
        if (canFade) {
            beginCrossfade(index)
            return
        }
        hardLoad(index, startPosMs, autoPlay)
    }

    private fun hardLoad(index: Int, startPosMs: Int, autoPlay: Boolean) {
        val ctx = appContext ?: return
        val track = activeQueue.getOrNull(index) ?: return
        cancelFade()
        ensurePlayers()
        val p = active ?: return
        standby()?.stop()
        standby()?.clearMediaItems()
        currentIndex = index
        if (autoPlay) recordPlay(track)
        streamError = null
        lastFailureDetails = null
        resolveAttempts = 0
        positionMs = startPosMs.toLong()
        durationMs = track.durationMs
        if (track.videoId != null) isBuffering = true
        scope.launch {
            resolveUri(ctx, track)
                .onSuccess { target ->
                    if (currentTrack?.fileName == track.fileName) {
                        setAndPlay(p, track, target, startPosMs, autoPlay)
                    }
                }
                .onFailure { e ->
                    if (currentTrack?.fileName == track.fileName) {
                        isBuffering = false
                        if (track.videoId != null) {
                            streamError = e.message ?: str(R.string.ambasu_music_could_not_stream)
                            lastFailureDetails =
                                str(R.string.ambasu_music_resolution_failed, track.title) + ": ${e.message}\n\n" +
                                    str(R.string.ambasu_music_share_diag_wall)
                            isPlaying = false
                        } else {
                            removeTrack(index)
                        }
                    }
                }
        }
        saveLast()
    }

    private fun beginCrossfade(targetIndex: Int) {
        val ctx = appContext ?: return
        val track = activeQueue.getOrNull(targetIndex) ?: return
        ensurePlayers()
        val out = active ?: return
        val into = standby() ?: return
        fading = true
        fadeTargetIndex = targetIndex
        resolveAttempts = 0
        scope.launch {
            val target = resolveUri(ctx, track).getOrNull()
            if (!fading || fadeTargetIndex != targetIndex) return@launch
            if (target == null) {
                // Resolution failed mid-fade: fall back to a hard load so the
                // error surfaces through the normal path.
                fading = false
                fadeTargetIndex = -1
                hardLoad(targetIndex, 0, autoPlay = true)
                return@launch
            }
            target.userAgent?.let { currentUserAgent = it }
            into.volume = 0f
            into.setMediaItem(mediaItemFor(track, target.uri))
            into.prepare()
            into.playWhenReady = true
            standbyReadyAction = {
                if (fading && fadeTargetIndex == targetIndex) runFade(out, into, targetIndex)
            }
        }
    }

    private fun runFade(out: ExoPlayer, into: ExoPlayer, targetIndex: Int) {
        fadeJob?.cancel()
        fadeJob = scope.launch {
            val total = crossfadeMs.toLong().coerceAtLeast(200)
            val stepMs = 50L
            var elapsed = 0L
            while (elapsed < total) {
                if (!fading) return@launch
                val t = elapsed.toFloat() / total.toFloat()
                // Equal-power crossfade curve.
                out.volume = cos(t * PI / 2).toFloat()
                into.volume = sin(t * PI / 2).toFloat()
                delay(stepMs)
                elapsed += stepMs
            }
            into.volume = 1f
            out.stop()
            out.clearMediaItems()
            out.volume = 1f
            active = into
            currentIndex = targetIndex
            activeQueue.getOrNull(targetIndex)?.let { recordPlay(it) }
            fading = false
            fadeTargetIndex = -1
            val d = into.duration
            if (d > 0) durationMs = d
            positionMs = into.currentPosition.coerceAtLeast(0)
            isPlaying = into.isPlaying
            isBuffering = into.playbackState == Player.STATE_BUFFERING
            onActivePlayerChanged?.invoke(into)
            saveLast()
            startTicker()
        }
    }

    private fun cancelFade() {
        if (!fading) return
        fadeJob?.cancel()
        fading = false
        fadeTargetIndex = -1
        standbyReadyAction = null
        standby()?.stop()
        standby()?.clearMediaItems()
        standby()?.volume = 1f
        active?.volume = 1f
    }

    private fun abortFade() {
        if (!fading) return
        val target = fadeTargetIndex
        cancelFade()
        // AmbaSU13: a standby stream error used to abort the fade
        // silently, leaving the old track playing with no sign the
        // transition was attempted. Move on hard so the target track
        // (or its error) surfaces through the normal path.
        if (target >= 0) {
            DiagLog.log("music", "crossfade aborted; hard-loading index=$target")
            hardLoad(target, 0, autoPlay = true)
        }
    }

    private fun pause() {
        cancelFade()
        active?.pause()
        isPlaying = false
        ticker?.cancel()
        positionMs = active?.currentPosition?.coerceAtLeast(0) ?: positionMs
        saveLast()
    }

    private fun onActiveEnded() {
        if (fading) return // the swap completes the transition
        isPlaying = false
        when {
            repeatOne -> {
                active?.seekTo(0)
                active?.play()
            }
            activeQueue.size <= 1 -> {
                if (queueSource == MusicQueueSource.YOUTUBE && ytRadio) {
                    extendRadioAndPlay()
                } else {
                    positionMs = durationMs
                    saveLast()
                }
            }
            queueSource == MusicQueueSource.YOUTUBE && ytRadio &&
                currentIndex >= activeQueue.lastIndex && !shuffle -> extendRadioAndPlay()
            else -> play(nextIndex())
        }
    }

    private fun onActiveError(error: PlaybackException) {
        isBuffering = false
        val track = currentTrack
        val vid = track?.videoId
        val ctx = appContext
        DiagLog.logError(
            "player",
            "ExoPlayer error ${error.errorCodeName} on ${vid ?: track?.fileName} " +
                "at ${active?.currentPosition ?: positionMs}ms (attempt $resolveAttempts)",
            error,
        )
        if (vid != null && track != null && ctx != null && resolveAttempts < 6) {
            // AmbaSU8: exhaustive retry across the whole client matrix
            // (each re-resolve probes >1MB and skips the failed client)
            // before surfacing an error.
            resolveAttempts++
            val skip = YtMusicClient.cachedStreamClient(vid)
            val pos = active?.currentPosition ?: positionMs
            DiagLog.log("player", "retry $resolveAttempts for $vid, skipping client=$skip")
            scope.launch {
                runCatching { YtMusicClient.resolveStreamFresh(ctx, vid, skip) }
                    .onSuccess { stream ->
                        if (currentTrack?.videoId == vid) {
                            active?.let {
                                setAndPlay(it, track, PlayTarget(stream.url, stream.userAgent), pos.toInt(), autoPlay = true)
                            }
                        }
                    }
                    .onFailure { e ->
                        if (currentTrack?.videoId == vid) {
                            streamError = e.message ?: str(R.string.ambasu_music_stream_failed_dot)
                            lastFailureDetails =
                                str(R.string.ambasu_music_playback_failed_retries, track.title, resolveAttempts) + "\n" +
                                    str(R.string.ambasu_music_last_error, error.errorCodeName) + "\n" +
                                    str(R.string.ambasu_music_resolution_line, e.message ?: "") + "\n\n" +
                                    str(R.string.ambasu_music_share_diag_wall)
                            isPlaying = false
                        }
                    }
            }
        } else if (vid != null) {
            streamError = str(R.string.ambasu_music_stream_failed_retry)
            lastFailureDetails =
                str(R.string.ambasu_music_playback_failed_retries, track?.title ?: "", resolveAttempts) + "\n" +
                    str(R.string.ambasu_music_last_error, error.errorCodeName) + "\n\n" +
                    str(R.string.ambasu_music_share_diag_wall)
            isPlaying = false
        } else {
            onActiveEnded()
        }
    }

    /** Appends the autoplay radio continuation and plays into it. */
    private fun extendRadioAndPlay() {
        val ctx = appContext ?: return
        val seed = currentTrack?.videoId ?: return
        isBuffering = true
        scope.launch {
            runCatching { YtMusicClient.radioQueue(ctx, seed) }
                .onSuccess { more ->
                    val existing = ytQueue.mapNotNull { it.videoId }.toSet()
                    val fresh = more.filter { it.videoId !in existing }.map { s ->
                        MusicTrack(
                            fileName = "yt:${s.videoId}",
                            title = s.title,
                            durationMs = s.durationMs,
                            videoId = s.videoId,
                            artist = s.artist,
                            thumbnailUrl = s.thumbnailUrl,
                        )
                    }
                    if (fresh.isNotEmpty()) {
                        val nextIdx = ytQueue.size
                        ytQueue = ytQueue + fresh
                        queueOrigin = QueueOrigin.RADIO
                        load(nextIdx, 0, autoPlay = true)
                    } else {
                        isBuffering = false
                        positionMs = durationMs
                    }
                }
                .onFailure {
                    DiagLog.logError("music", "radio continuation failed", it)
                    isBuffering = false
                    positionMs = durationMs
                }
        }
    }

    /** Prefetches radio continuation so a crossfade at queue end has a target. */
    private fun maybePrefetchRadio(p: ExoPlayer) {
        if (queueSource != MusicQueueSource.YOUTUBE || !ytRadio || shuffle) return
        if (currentIndex < activeQueue.lastIndex) return
        val seed = currentTrack?.videoId ?: return
        if (radioPrefetchedFor == seed) return
        val d = p.duration
        if (d <= 0) return
        val remaining = d - p.currentPosition
        if (remaining > crossfadeMs + 20_000L) return
        radioPrefetchedFor = seed
        val ctx = appContext ?: return
        scope.launch {
            runCatching { YtMusicClient.radioQueue(ctx, seed) }.onSuccess { more ->
                val existing = ytQueue.mapNotNull { it.videoId }.toSet()
                val fresh = more.filter { it.videoId !in existing }.map { s ->
                    MusicTrack(
                        fileName = "yt:${s.videoId}",
                        title = s.title,
                        durationMs = s.durationMs,
                        videoId = s.videoId,
                        artist = s.artist,
                        thumbnailUrl = s.thumbnailUrl,
                    )
                }
                if (fresh.isNotEmpty()) ytQueue = ytQueue + fresh
            }
        }
    }

    private fun maybeCrossfadeAtEnd(p: ExoPlayer) {
        if (!crossfade || crossfadeMs <= 0 || fading || repeatOne) return
        if (activeQueue.size <= 1) return
        val d = p.duration
        if (d <= 0) return
        val remaining = d - p.currentPosition
        if (remaining !in 1..crossfadeMs.toLong()) return
        val target = when {
            shuffle -> nextIndex()
            currentIndex < activeQueue.lastIndex -> currentIndex + 1
            queueSource == MusicQueueSource.YOUTUBE && ytRadio -> null // radio prefetch appends; ENDED path covers misses
            else -> 0
        } ?: return
        beginCrossfade(target)
    }

    private fun nextIndex(): Int {
        if (activeQueue.size <= 1) return 0
        return if (shuffle) {
            var next = Random.nextInt(activeQueue.size)
            if (next == currentIndex) next = (next + 1) % activeQueue.size
            next
        } else {
            (currentIndex + 1) % activeQueue.size
        }
    }

    private fun startTicker() {
        ticker?.cancel()
        ticker = scope.launch {
            var ticks = 0
            while (isPlaying || fading) {
                val p = active ?: break
                positionMs = p.currentPosition.coerceAtLeast(0)
                if (++ticks % 20 == 0) saveLast()
                maybePrefetchRadio(p)
                maybeCrossfadeAtEnd(p)
                delay(250)
            }
        }
    }

    // -- background service -----------------------------------------------------

    private fun startServiceIfNeeded() {
        if (!backgroundPlay) return
        val ctx = appContext ?: return
        runCatching {
            ContextCompat.startForegroundService(ctx, Intent(ctx, MusicService::class.java))
        }
    }

    private fun stopService() {
        val ctx = appContext ?: return
        runCatching { ctx.stopService(Intent(ctx, MusicService::class.java)) }
    }

    // -- persistence / helpers ----------------------------------------------------

    private fun savePlaylist() {
        appContext?.let { CustomizePrefs.prefs(it).saveMusicPlaylist(playlist.map { t -> t.fileName }) }
    }

    private fun saveLast() {
        // Last-index/position restore is a Local-library feature; YouTube
        // stream URLs expire, so YT playback position is not persisted.
        if (queueSource != MusicQueueSource.LOCAL) return
        appContext?.let {
            CustomizePrefs.prefs(it).edit {
                putInt(CustomizePrefs.KEY_MUSIC_LAST_INDEX, currentIndex.coerceAtLeast(0))
                putInt(CustomizePrefs.KEY_MUSIC_LAST_POS, positionMs.toInt().coerceAtLeast(0))
            }
        }
    }

    private val uuidLike = Regex(
        "^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$"
    )

    private fun trackOf(file: File, displayName: String? = null): MusicTrack {
        var metaTitle: String? = null
        var metaArtist: String? = null
        var duration = 0L
        runCatching {
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(file.absolutePath)
                metaTitle = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)
                    ?.takeIf { it.isNotBlank() }
                metaArtist = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)
                    ?.takeIf { it.isNotBlank() }
                duration = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                    ?.toLongOrNull() ?: 0L
            } finally {
                retriever.release()
            }
        }
        // AmbaSU4: never show the internal storage name. Prefer embedded
        // metadata, then the SAF display name captured at import, then a
        // prettified file name (UUID-like names become "Untitled track").
        val title = when {
            metaTitle != null ->
                if (metaArtist != null) "$metaArtist - $metaTitle" else metaTitle!!
            !displayName.isNullOrBlank() && !uuidLike.matches(displayName.trim()) ->
                displayName.trim()
            else -> {
                val base = file.nameWithoutExtension
                if (uuidLike.matches(base)) str(R.string.ambasu_music_untitled)
                else base.replace('_', ' ').replace('-', ' ').trim()
                    .ifBlank { str(R.string.ambasu_music_untitled) }
            }
        }
        return MusicTrack(file.name, title, duration)
    }

    private fun queryDisplayName(context: Context, uri: Uri): String? =
        runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) cursor.getString(0) else null
                }
        }.getOrNull()

    private fun sanitize(name: String): String {
        val cleaned = name.replace(Regex("[^A-Za-z0-9._ -]"), "_").trim()
        return cleaned.ifBlank { "track.mp3" }
    }

    private fun uniqueFileName(dir: File, name: String): String {
        if (!File(dir, name).exists()) return name
        val base = name.substringBeforeLast('.', name)
        val ext = name.substringAfterLast('.', "")
        var i = 1
        while (true) {
            val candidate = if (ext.isEmpty()) "$base-$i" else "$base-$i.$ext"
            if (!File(dir, candidate).exists()) return candidate
            i++
        }
    }
}

fun formatMusicTime(ms: Long): String {
    val totalSec = (ms / 1000).coerceAtLeast(0)
    return "%d:%02d".format(totalSec / 60, totalSec % 60)
}

// ---------------------------------------------------------------------------
// Now-playing strip (sits directly above the floating glass navigation bar)
// ---------------------------------------------------------------------------

@Composable
fun NowPlayingBar(
    backdrop: top.yukonga.miuix.kmp.blur.Backdrop,
    onOpenPlayer: () -> Unit
) {
    val track = MusicPlayer.currentTrack ?: return
    val scheme = MiuixTheme.colorScheme
    val progress = if (MusicPlayer.durationMs > 0) {
        (MusicPlayer.positionMs.toFloat() / MusicPlayer.durationMs.toFloat()).coerceIn(0f, 1f)
    } else 0f

    // Same frosted/liquid glass treatment as the nav bar: real backdrop
    // blur over wallpaper + scrolling content via the shared layerBackdrop.
    val dark = CustomizeRuntime.effectiveDark(androidx.compose.foundation.isSystemInDarkTheme())
    val liquid = CustomizeRuntime.liquidGlass
    val seed = CustomizeRuntime.themeSeed ?: scheme.primary
    val material = remember(dark, liquid, seed) { ambaGlassMaterial(dark, liquid, seed) }
    val stroke = remember(dark, liquid) { ambaGlassStroke(dark, liquid) }
    val style = remember(dark, liquid) { ambaGlassStyle(dark, liquid) }
    val shape = remember {
        top.yukonga.miuix.kmp.material.GlassShape(
            androidx.compose.foundation.shape.CornerSize(20.dp),
            androidx.compose.foundation.shape.CornerSize(20.dp),
            androidx.compose.foundation.shape.CornerSize(20.dp),
            androidx.compose.foundation.shape.CornerSize(20.dp)
        )
    }

    Column(
        modifier = Modifier
            .padding(horizontal = 16.dp)
            .glassPanel(
                backdrop = backdrop,
                shape = shape,
                style = style,
                alpha = if (liquid) 0.82f else 0.97f,
                material = material,
                stroke = stroke
            )
            .ambaLiquidGlassEdge(shape, 20.dp, dark, liquid, seed)
            .clickable { onOpenPlayer() }
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(scheme.primary.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center
            ) {
                if (track.thumbnailUrl != null) {
                    coil.compose.AsyncImage(
                        model = track.thumbnailUrl,
                        contentDescription = null,
                        contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Icon(
                        imageVector = Icons.Filled.MusicNote,
                        contentDescription = null,
                        tint = scheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = track.title,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 14.sp,
                    color = scheme.onBackground
                )
                Text(
                    text = listOf(
                        track.artist,
                        when {
                            MusicPlayer.isBuffering -> stringResource(R.string.ambasu_music_buffering)
                            MusicPlayer.isPlaying -> stringResource(R.string.ambasu_music_playing)
                            else -> stringResource(R.string.ambasu_music_paused)
                        },
                        "${formatMusicTime(MusicPlayer.positionMs)} / ${formatMusicTime(MusicPlayer.durationMs)}"
                    ).filter { it.isNotBlank() }.joinToString(" • "),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    fontSize = 11.sp,
                    color = scheme.onBackground.copy(alpha = 0.6f)
                )
            }
            IconButton(onClick = { MusicPlayer.toggle() }) {
                Icon(
                    imageVector = if (MusicPlayer.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                    contentDescription = if (MusicPlayer.isPlaying) stringResource(R.string.ambasu_music_pause) else stringResource(R.string.ambasu_music_play),
                    tint = scheme.primary
                )
            }
            IconButton(onClick = { MusicPlayer.next() }) {
                Icon(
                    imageVector = Icons.Filled.SkipNext,
                    contentDescription = stringResource(R.string.ambasu_music_next),
                    tint = scheme.onBackground
                )
            }
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp)
                .padding(bottom = 8.dp)
                .height(3.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(scheme.onBackground.copy(alpha = 0.18f))
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(progress)
                    .height(3.dp)
                    .background(scheme.primary)
            )
        }
    }
}

// ---------------------------------------------------------------------------
// Full player sheet + customization section
// ---------------------------------------------------------------------------

/**
 * AmbaSU10: shared player pieces for the redesigned Music screen.
 * Playback settings moved to the Music settings tab (Settings -> Music);
 * the library content itself lives in MusicHome.kt segments.
 */

/** Compact player card: artwork, title, seek, transport controls. */
@Composable
fun PlayerControlsCard(onOpenPlayer: () -> Unit) {
    val scheme = MiuixTheme.colorScheme
    val track = MusicPlayer.currentTrack ?: return
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(scheme.surfaceContainerHigh.copy(alpha = 0.55f))
            .clickable { onOpenPlayer() }
            .padding(14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(52.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(scheme.primary.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center
            ) {
                if (track.thumbnailUrl != null) {
                    coil.compose.AsyncImage(
                        model = track.thumbnailUrl,
                        contentDescription = null,
                        contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Icon(Icons.Filled.MusicNote, null, tint = scheme.primary, modifier = Modifier.size(24.dp))
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.ambasu_music_now_playing),
                    fontSize = 11.sp,
                    color = scheme.primary,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = track.title,
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    color = scheme.onBackground
                )
                if (track.artist.isNotBlank()) {
                    Text(
                        text = track.artist,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        color = scheme.onBackground.copy(alpha = 0.6f)
                    )
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        var scrub by remember(MusicPlayer.currentIndex) { mutableStateOf<Float?>(null) }
        val shownPos = scrub ?: MusicPlayer.positionMs.toFloat()
        Slider(
            value = shownPos,
            onValueChange = { scrub = it },
            onValueChangeFinished = {
                scrub?.let { MusicPlayer.seekTo(it.toLong()) }
                scrub = null
            },
            valueRange = 0f..MusicPlayer.durationMs.toFloat().coerceAtLeast(1f),
            modifier = Modifier.fillMaxWidth()
        )
        Row(modifier = Modifier.fillMaxWidth()) {
            Text(formatMusicTime(shownPos.toLong()), fontSize = 12.sp, color = scheme.onBackground.copy(alpha = 0.6f))
            Spacer(Modifier.weight(1f))
            Text(formatMusicTime(MusicPlayer.durationMs), fontSize = 12.sp, color = scheme.onBackground.copy(alpha = 0.6f))
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = { MusicPlayer.updateShuffle(!MusicPlayer.shuffle) }) {
                Icon(
                    Icons.Filled.Shuffle,
                    stringResource(R.string.ambasu_music_shuffle),
                    tint = if (MusicPlayer.shuffle) scheme.primary else scheme.onBackground.copy(alpha = 0.55f)
                )
            }
            IconButton(onClick = { MusicPlayer.prev() }) {
                Icon(Icons.Filled.SkipPrevious, stringResource(R.string.ambasu_music_previous), tint = scheme.onBackground)
            }
            Box(
                modifier = Modifier
                    .size(52.dp)
                    .clip(CircleShape)
                    .background(scheme.primary)
                    .clickable { MusicPlayer.toggle() },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (MusicPlayer.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                    contentDescription = if (MusicPlayer.isPlaying) stringResource(R.string.ambasu_music_pause) else stringResource(R.string.ambasu_music_play),
                    tint = Color.White,
                    modifier = Modifier.size(28.dp)
                )
            }
            IconButton(onClick = { MusicPlayer.next() }) {
                Icon(Icons.Filled.SkipNext, stringResource(R.string.ambasu_music_next), tint = scheme.onBackground)
            }
            IconButton(onClick = { MusicPlayer.updateRepeatOne(!MusicPlayer.repeatOne) }) {
                Icon(
                    imageVector = if (MusicPlayer.repeatOne) Icons.Filled.RepeatOne else Icons.Filled.Repeat,
                    contentDescription = stringResource(R.string.ambasu_music_repeat_one),
                    tint = if (MusicPlayer.repeatOne) scheme.primary else scheme.onBackground.copy(alpha = 0.55f)
                )
            }
        }
    }
}

/** Buffering + stream-error rows with the diagnostics Details dialog. */
@Composable
fun StreamStatusSection() {
    val context = LocalContext.current
    val scheme = MiuixTheme.colorScheme
    if (MusicPlayer.isBuffering) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            AmbaLoadingIndicator(size = 16.dp)
            Spacer(Modifier.width(8.dp))
            Text(
                text = stringResource(R.string.ambasu_music_buffering_stream),
                fontSize = 12.sp,
                color = scheme.onBackground.copy(alpha = 0.6f)
            )
        }
    }
    MusicPlayer.streamError?.let { err ->
        var showDetails by remember { mutableStateOf(false) }
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(text = err, modifier = Modifier.weight(1f), color = scheme.error, fontSize = 13.sp)
            Text(
                text = stringResource(R.string.ambasu_music_details),
                modifier = Modifier
                    .clickable { showDetails = true }
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                color = scheme.primary,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold
            )
        }
        if (showDetails) {
            AmbaGlassDialog(
                show = true,
                title = stringResource(R.string.ambasu_music_stream_failed),
                onDismissRequest = { showDetails = false }
            ) {
                Column(modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
                    Text(
                        text = MusicPlayer.lastFailureDetails ?: err,
                        fontSize = 13.sp,
                        color = scheme.onBackground
                    )
                    Spacer(Modifier.height(12.dp))
                    ArrowPreference(
                        title = stringResource(R.string.ambasu_diag_share),
                        summary = stringResource(R.string.ambasu_diag_share_short),
                        startAction = { Icon(Icons.Filled.LibraryMusic, stringResource(R.string.ambasu_diag_share)) },
                        onClick = { DiagLog.share(context) }
                    )
                    ArrowPreference(
                        title = stringResource(R.string.ambasu_diag_copy),
                        summary = stringResource(R.string.ambasu_diag_copy_short),
                        startAction = { Icon(Icons.Filled.MusicNote, stringResource(R.string.ambasu_diag_copy)) },
                        onClick = { DiagLog.copy(context) }
                    )
                }
            }
        }
    }
}

/** Local library: import, track list with reorder/remove. */
@Composable
fun LocalLibrarySection(filter: String = "") {
    val context = LocalContext.current
    val snackbar = LocalSnackbarHost.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val scheme = MiuixTheme.colorScheme

    val pickTracks = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) {
            DiagLog.log("music", "import picker returned ${uris.size} file(s)")
            MusicPlayer.importTracks(uris) { added ->
                DiagLog.log("music", "import finished: $added track(s) added")
                scope.launch {
                    snackbar.showSnackbar(
                        if (added == 1) context.getString(R.string.ambasu_music_added_track_one)
                        else if (added > 0) context.getString(R.string.ambasu_music_added_tracks, added)
                        else context.getString(R.string.ambasu_music_import_failed)
                    )
                }
            }
        }
    }

    ArrowPreference(
        title = stringResource(R.string.ambasu_music_add_tracks),
        summary = stringResource(R.string.ambasu_music_import_summary),
        startAction = { Icon(Icons.Filled.Add, stringResource(R.string.ambasu_music_add_tracks)) },
        onClick = { pickTracks.launch(arrayOf("audio/*")) }
    )

    if (MusicPlayer.playlist.isEmpty()) {
        Text(
            text = stringResource(R.string.ambasu_music_empty_local),
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            color = scheme.onBackground.copy(alpha = 0.7f)
        )
    } else {
        Text(
            text = if (MusicPlayer.playlist.size == 1) stringResource(R.string.ambasu_music_library_count_one) else stringResource(R.string.ambasu_music_library_count, MusicPlayer.playlist.size),
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            color = scheme.onBackground
        )
        // AmbaSU11: the persistent search bar filters local tracks here.
        val visibleTracks = MusicPlayer.playlist.withIndex().filter { (_, t) ->
            filter.isBlank() ||
                t.title.contains(filter, ignoreCase = true) ||
                t.artist.contains(filter, ignoreCase = true)
        }
        if (visibleTracks.isEmpty()) {
            Text(
                text = stringResource(R.string.ambasu_music_search_no_local, filter),
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                color = scheme.onBackground.copy(alpha = 0.7f)
            )
        }
        visibleTracks.forEach { (index, t) ->
            val isCurrent = MusicPlayer.queueSource == MusicQueueSource.LOCAL &&
                index == MusicPlayer.currentIndex
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { MusicPlayer.playLocal(index) }
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = if (isCurrent && MusicPlayer.isPlaying) Icons.Filled.Pause else Icons.Filled.MusicNote,
                    contentDescription = null,
                    tint = if (isCurrent) scheme.primary else scheme.onBackground.copy(alpha = 0.5f),
                    modifier = Modifier.size(20.dp)
                )
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = t.title,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (isCurrent) scheme.primary else scheme.onBackground
                    )
                    Text(
                        text = formatMusicTime(t.durationMs),
                        fontSize = 11.sp,
                        color = scheme.onBackground.copy(alpha = 0.55f)
                    )
                }
                IconButton(onClick = { MusicPlayer.moveTrack(index, -1) }) {
                    Icon(Icons.Filled.KeyboardArrowUp, stringResource(R.string.ambasu_music_move_up), tint = scheme.onBackground.copy(alpha = 0.6f))
                }
                IconButton(onClick = { MusicPlayer.moveTrack(index, 1) }) {
                    Icon(Icons.Filled.KeyboardArrowDown, stringResource(R.string.ambasu_music_move_down), tint = scheme.onBackground.copy(alpha = 0.6f))
                }
                IconButton(onClick = { MusicPlayer.removeTrack(index) }) {
                    Icon(Icons.Filled.Delete, stringResource(R.string.ambasu_music_remove_track), tint = scheme.error)
                }
            }
        }
    }
}

@Composable
fun MusicSection(onOpenLibrary: () -> Unit) {
    val count = MusicPlayer.playlist.size
    val nowTitle = MusicPlayer.currentTrack?.title
    ArrowPreference(
        title = stringResource(R.string.ambasu_music_library),
        summary = when {
            MusicPlayer.queueSource == MusicQueueSource.YOUTUBE && nowTitle != null ->
                stringResource(R.string.ambasu_music_online_now, nowTitle)
            count == 0 -> stringResource(R.string.ambasu_music_library_summary)
            nowTitle != null -> stringResource(R.string.ambasu_music_local_count_now, count, nowTitle)
            else -> stringResource(R.string.ambasu_music_local_count, count)
        },
        startAction = { Icon(Icons.Filled.LibraryMusic, stringResource(R.string.ambasu_music_library)) },
        onClick = onOpenLibrary
    )
}
