package com.rifsxd.ksunext.ui.customize

import android.annotation.SuppressLint
import android.webkit.CookieManager
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Login
import androidx.compose.material.icons.filled.Logout
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PlaylistPlay
import androidx.compose.material.icons.filled.Radio
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.rifsxd.ksunext.R
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import com.rifsxd.ksunext.ui.component.SwitchItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * Online (YouTube Music) half of the AmbaSU music library. State lives in
 * [YtMusicState] so search results survive the sheet closing; playback is
 * handed to [MusicPlayer] so the now-playing strip and controls are
 * shared with Local mode.
 */
object YtMusicState {
    var signedIn by mutableStateOf(false)
    var searching by mutableStateOf(false)
    var searchError by mutableStateOf<String?>(null)
    var results by mutableStateOf<List<YtSong>>(emptyList())
    var lastQuery by mutableStateOf("")
    // AmbaSU14: Apple-style filter chips; browseResults carries the
    // Albums/Artists rows while results carries playable songs.
    var searchFilter by mutableStateOf(YtSearchFilter.ALL)
    var browseResults by mutableStateOf<List<YtPlaylist>>(emptyList())
    var playlists by mutableStateOf<List<YtPlaylist>>(emptyList())
    var playlistsLoading by mutableStateOf(false)
    var playlistsError by mutableStateOf<String?>(null)
    var openPlaylist by mutableStateOf<YtPlaylist?>(null)
    var playlistTracks by mutableStateOf<List<YtSong>>(emptyList())
    var playlistTracksLoading by mutableStateOf(false)
    var playlistTracksError by mutableStateOf<String?>(null)
    // AmbaSU7 recommendations feed
    var recoShelves by mutableStateOf<List<YtShelf>>(emptyList())
    var recoLoading by mutableStateOf(false)
    var recoError by mutableStateOf<String?>(null)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    fun refreshSignedIn(context: android.content.Context) {
        signedIn = YtMusicClient.isSignedIn(context)
    }

    fun search(context: android.content.Context, query: String) =
        search(context, query, searchFilter)

    /** AmbaSU14: filtered search behind the Apple-style chips. */
    fun search(context: android.content.Context, query: String, filter: YtSearchFilter) {
        val q = query.trim()
        if (q.isEmpty() || searching) return
        searching = true
        searchError = null
        lastQuery = q
        searchFilter = filter
        scope.launch {
            when (filter) {
                YtSearchFilter.ALBUMS, YtSearchFilter.ARTISTS ->
                    runCatching { YtMusicClient.searchBrowse(context, q, filter) }
                        .onSuccess { browseResults = it; results = emptyList() }
                        .onFailure { DiagLog.logError("yt", "search failed", it); searchError = it.message ?: context.getString(R.string.ambasu_yt_search_failed) }
                else ->
                    runCatching { YtMusicClient.search(context, q, filter) }
                        .onSuccess { results = it; browseResults = emptyList() }
                        .onFailure { DiagLog.logError("yt", "search failed", it); searchError = it.message ?: context.getString(R.string.ambasu_yt_search_failed) }
            }
            searching = false
        }
    }

    fun loadPlaylists(context: android.content.Context) {
        if (playlistsLoading || !signedIn) return
        playlistsLoading = true
        playlistsError = null
        scope.launch {
            runCatching { YtMusicClient.libraryPlaylists(context) }
                .onSuccess { playlists = it }
                .onFailure { DiagLog.logError("yt", "library load failed", it); playlistsError = it.message ?: context.getString(R.string.ambasu_yt_library_failed) }
            playlistsLoading = false
        }
    }

    fun loadRecommendations(context: android.content.Context, force: Boolean = false) {
        if (recoLoading) return
        if (!force && recoShelves.isNotEmpty()) return
        recoLoading = true
        recoError = null
        scope.launch {
            runCatching { YtMusicClient.recommendations(context) }
                .onSuccess { recoShelves = it }
                .onFailure { DiagLog.logError("yt", "recommendations failed", it); recoError = it.message ?: context.getString(R.string.ambasu_yt_recommendations_failed) }
            recoLoading = false
        }
    }

    fun openPlaylist(context: android.content.Context, playlist: YtPlaylist) {
        openPlaylist = playlist
        playlistTracks = emptyList()
        playlistTracksError = null
        playlistTracksLoading = true
        scope.launch {
            runCatching { YtMusicClient.playlistTracks(context, playlist.browseId) }
                .onSuccess { playlistTracks = it }
                .onFailure { DiagLog.logError("yt", "playlist tracks failed", it); playlistTracksError = it.message ?: context.getString(R.string.ambasu_yt_playlist_failed) }
            playlistTracksLoading = false
        }
    }
}

/**
 * AmbaSU7 recommendations feed: "Up next" from the live queue, then
 * home/explore shelves. Tapping a song plays it and queues its shelf.
 */
@Composable
fun RecommendationsSection() {
    val context = LocalContext.current
    val scheme = MiuixTheme.colorScheme

    Column(modifier = Modifier.fillMaxWidth()) {
        // Up next: remaining queue (radio continuation included) seeded
        // from the currently playing track.
        val upNext = if (MusicPlayer.queueSource == MusicQueueSource.YOUTUBE) {
            MusicPlayer.ytQueue.drop(MusicPlayer.currentIndex + 1).take(8)
        } else emptyList()
        if (upNext.isNotEmpty()) {
            Text(
                text = stringResource(R.string.ambasu_yt_up_next),
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                color = scheme.onBackground
            )
            upNext.forEach { track ->
                val song = YtSong(
                    videoId = track.videoId ?: return@forEach,
                    title = track.title,
                    artist = track.artist,
                    durationMs = track.durationMs,
                    thumbnailUrl = track.thumbnailUrl,
                )
                YtSongRow(song) {
                    val full = MusicPlayer.ytQueue.map {
                        YtSong(it.videoId ?: "", it.title, it.artist, it.durationMs, it.thumbnailUrl)
                    }
                    val idx = MusicPlayer.ytQueue.indexOfFirst { it.videoId == song.videoId }
                    if (idx >= 0) MusicPlayer.playYtQueue(full, idx, MusicPlayer.queueOrigin)
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = stringResource(R.string.ambasu_yt_recommended),
                fontWeight = FontWeight.SemiBold,
                color = scheme.onBackground,
                modifier = Modifier.weight(1f)
            )
            IconButton(onClick = { YtMusicState.loadRecommendations(context, force = true) }) {
                Icon(
                    imageVector = Icons.Filled.Search,
                    contentDescription = stringResource(R.string.ambasu_yt_refresh_recommendations),
                    tint = scheme.primary
                )
            }
        }

        when {
            YtMusicState.recoLoading -> Row(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                AmbaLoadingIndicator(size = 20.dp)
                Spacer(Modifier.width(10.dp))
                Text(stringResource(R.string.ambasu_yt_loading_recommendations), color = scheme.onBackground.copy(alpha = 0.7f))
            }
            YtMusicState.recoError != null -> Text(
                text = YtMusicState.recoError ?: "",
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                color = scheme.error,
                fontSize = 13.sp
            )
            YtMusicState.recoShelves.isEmpty() -> Text(
                text = stringResource(R.string.ambasu_yt_search_hint),
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                color = scheme.onBackground.copy(alpha = 0.6f),
                fontSize = 13.sp
            )
            else -> YtMusicState.recoShelves.forEach { shelf ->
                Text(
                    text = shelf.title,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 14.sp,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                    color = scheme.onBackground
                )
                LazyRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp),
                    horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(10.dp)
                ) {
                    itemsIndexed(shelf.songs, key = { _, s -> s.videoId }) { index, song ->
                        RecoSongCard(song) { MusicPlayer.playYtQueue(shelf.songs, index, QueueOrigin.HOME) }
                    }
                    items(shelf.playlists, key = { it.browseId }) { playlist ->
                        RecoPlaylistCard(playlist) { YtMusicState.openPlaylist(context, playlist) }
                    }
                }
                Spacer(Modifier.height(8.dp))
            }
        }
    }
}

@Composable
fun RecoSongCard(song: YtSong, onClick: () -> Unit) {
    val scheme = MiuixTheme.colorScheme
    val isCurrent = MusicPlayer.currentTrack?.videoId == song.videoId &&
        MusicPlayer.queueSource == MusicQueueSource.YOUTUBE
    Column(
        modifier = Modifier
            .width(132.dp)
            .clickable { onClick() }
    ) {
        Box(
            modifier = Modifier
                .size(width = 132.dp, height = 96.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(scheme.primary.copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center
        ) {
            if (song.thumbnailUrl != null) {
                AsyncImage(
                    model = song.thumbnailUrl,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Icon(Icons.Filled.MusicNote, null, tint = scheme.primary, modifier = Modifier.size(28.dp))
            }
            if (isCurrent) {
                Icon(
                    imageVector = if (MusicPlayer.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                    contentDescription = null,
                    tint = scheme.primary,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(6.dp)
                        .size(20.dp)
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = song.title,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            fontSize = 12.sp,
            fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Normal,
            color = if (isCurrent) scheme.primary else scheme.onBackground
        )
        if (song.artist.isNotBlank()) {
            Text(
                text = song.artist,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                fontSize = 11.sp,
                color = scheme.onBackground.copy(alpha = 0.55f)
            )
        }
    }
}

@Composable
fun RecoPlaylistCard(playlist: YtPlaylist, onClick: () -> Unit) {
    val scheme = MiuixTheme.colorScheme
    Column(
        modifier = Modifier
            .width(132.dp)
            .clickable { onClick() }
    ) {
        Box(
            modifier = Modifier
                .size(width = 132.dp, height = 96.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(scheme.primary.copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center
        ) {
            if (playlist.thumbnailUrl != null) {
                AsyncImage(
                    model = playlist.thumbnailUrl,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Icon(Icons.Filled.PlaylistPlay, null, tint = scheme.primary, modifier = Modifier.size(28.dp))
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = playlist.title,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            fontSize = 12.sp,
            color = scheme.onBackground
        )
        Text(
            text = stringResource(R.string.ambasu_yt_playlist),
            maxLines = 1,
            fontSize = 11.sp,
            color = scheme.onBackground.copy(alpha = 0.55f)
        )
    }
}

@Composable
fun YtSongRow(song: YtSong, onClick: () -> Unit) {
    val scheme = MiuixTheme.colorScheme
    val isCurrent = MusicPlayer.currentTrack?.videoId == song.videoId &&
        MusicPlayer.queueSource == MusicQueueSource.YOUTUBE
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() }
            .padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(scheme.primary.copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center
        ) {
            if (song.thumbnailUrl != null) {
                AsyncImage(
                    model = song.thumbnailUrl,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Icon(Icons.Filled.MusicNote, null, tint = scheme.primary, modifier = Modifier.size(20.dp))
            }
        }
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = song.title,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Normal,
                color = if (isCurrent) scheme.primary else scheme.onBackground
            )
            Text(
                text = listOf(song.artist, formatMusicTime(song.durationMs))
                    .filter { it.isNotBlank() && it != "0:00" }
                    .joinToString(" • "),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                fontSize = 11.sp,
                color = scheme.onBackground.copy(alpha = 0.55f)
            )
        }
        if (isCurrent && MusicPlayer.isPlaying) {
            Icon(
                imageVector = Icons.Filled.Pause,
                contentDescription = null,
                tint = scheme.primary,
                modifier = Modifier.size(18.dp)
            )
            Spacer(Modifier.width(2.dp))
        }
        // AmbaSU14 (Apple reference): overflow dots on the right —
        // Play / radio / favorite live in the glass popup.
        var showMenu by remember { mutableStateOf(false) }
        Box {
            IconButton(onClick = { showMenu = true }) {
                Icon(
                    Icons.Filled.MoreVert,
                    stringResource(R.string.ambasu_np_more),
                    tint = scheme.onBackground.copy(alpha = 0.55f),
                    modifier = Modifier.size(20.dp)
                )
            }
            AmbaGlassListPopup(
                show = showMenu,
                onDismissRequest = { showMenu = false }
            ) {
                val asTrack = MusicTrack(
                    fileName = "yt:${song.videoId}",
                    title = song.title,
                    durationMs = song.durationMs,
                    videoId = song.videoId,
                    artist = song.artist,
                    thumbnailUrl = song.thumbnailUrl,
                )
                val favorite = MusicPlayer.isFavorite(asTrack)
                Column(modifier = Modifier.padding(vertical = 6.dp)) {
                    ArrowPreference(
                        title = stringResource(R.string.ambasu_music_play),
                        startAction = { Icon(Icons.Filled.PlayArrow, null) },
                        onClick = { showMenu = false; onClick() }
                    )
                    ArrowPreference(
                        title = stringResource(R.string.ambasu_music_radio_from_current),
                        startAction = { Icon(Icons.Filled.Radio, null) },
                        onClick = { showMenu = false; MusicPlayer.startRadio(song) }
                    )
                    ArrowPreference(
                        title = stringResource(
                            if (favorite) R.string.ambasu_np_remove_favorite else R.string.ambasu_np_add_favorite
                        ),
                        startAction = {
                            Icon(if (favorite) Icons.Filled.Star else Icons.Filled.StarBorder, null)
                        },
                        onClick = { showMenu = false; MusicPlayer.toggleFavorite(asTrack) }
                    )
                }
            }
        }
    }
}

@Composable
fun YtPlaylistRow(playlist: YtPlaylist, onClick: () -> Unit) {
    val scheme = MiuixTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() }
            .padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(scheme.primary.copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center
        ) {
            if (playlist.thumbnailUrl != null) {
                AsyncImage(
                    model = playlist.thumbnailUrl,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Icon(Icons.Filled.PlaylistPlay, null, tint = scheme.primary, modifier = Modifier.size(20.dp))
            }
        }
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = playlist.title,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                color = scheme.onBackground
            )
            if (playlist.subtitle.isNotBlank()) {
                Text(
                    text = playlist.subtitle,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    fontSize = 11.sp,
                    color = scheme.onBackground.copy(alpha = 0.55f)
                )
            }
        }
    }
}

/**
 * WebView sign-in. Credentials are entered on Google's own page; AmbaSU
 * only reads the resulting session cookies from the WebView cookie jar
 * and stores them in app-private prefs. Google sometimes refuses sign-in
 * inside embedded WebViews — if that happens the page says so and the
 * user can back out; signed-out search/streaming still works.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun YtLoginDialog(onDismiss: () -> Unit, onSignedIn: () -> Unit) {
    val context = LocalContext.current
    val signInPrompt = stringResource(R.string.ambasu_yt_sign_in_google)
    var status by remember { mutableStateOf(signInPrompt) }
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(MiuixTheme.colorScheme.surface)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Filled.ArrowBack, stringResource(R.string.ambasu_yt_close_sign_in), tint = MiuixTheme.colorScheme.onBackground)
                }
                Column {
                    Text(
                        text = stringResource(R.string.ambasu_yt_sign_in_screen),
                        fontWeight = FontWeight.SemiBold,
                        color = MiuixTheme.colorScheme.onBackground
                    )
                    Text(
                        text = status,
                        fontSize = 12.sp,
                        color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.6f)
                    )
                }
            }
            AndroidView(
                factory = { ctx ->
                    WebView(ctx).apply {
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        settings.userAgentString =
                            "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 " +
                                "(KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
                        CookieManager.getInstance().setAcceptCookie(true)
                        CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                        webViewClient = object : WebViewClient() {
                            override fun onPageFinished(view: WebView?, url: String?) {
                                super.onPageFinished(view, url)
                                val cookies = CookieManager.getInstance()
                                    .getCookie("https://music.youtube.com")
                                if (!cookies.isNullOrBlank() &&
                                    (cookies.contains("SAPISID=") || cookies.contains("__Secure-3PAPISID=")) &&
                                    url?.contains("music.youtube.com") == true
                                ) {
                                    status = context.getString(R.string.ambasu_yt_signed_in_saving)
                                    val ytCookies = CookieManager.getInstance()
                                        .getCookie("https://www.youtube.com")
                                    val merged = mergeCookies(cookies, ytCookies)
                                    YtMusicClient.saveCookies(context, merged)
                                    onSignedIn()
                                }
                            }
                        }
                        loadUrl(
                            "https://accounts.google.com/ServiceLogin?service=youtube" +
                                "&continue=https%3A%2F%2Fmusic.youtube.com%2F"
                        )
                    }
                },
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}

private fun mergeCookies(primary: String, secondary: String?): String {
    val map = linkedMapOf<String, String>()
    fun add(header: String?) {
        header?.split(";")?.forEach { part ->
            val i = part.indexOf('=')
            if (i > 0) map[part.substring(0, i).trim()] = part.substring(i + 1).trim()
        }
    }
    add(secondary)
    add(primary)
    return map.entries.joinToString("; ") { "${it.key}=${it.value}" }
}

// ---------------------------------------------------------------------------
// AmbaSU10: Music screen segments (Home / Explore / Radio / Library / Search)
// ---------------------------------------------------------------------------

/** Generic row for any MusicTrack (recents, favorites, queue). */
@Composable
fun TrackRow(track: MusicTrack, onClick: () -> Unit) {
    val scheme = MiuixTheme.colorScheme
    val isCurrent = MusicPlayer.currentTrack?.fileName == track.fileName
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() }
            .padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(46.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(scheme.primary.copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center
        ) {
            if (track.thumbnailUrl != null) {
                AsyncImage(
                    model = track.thumbnailUrl,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Icon(Icons.Filled.MusicNote, null, tint = scheme.primary, modifier = Modifier.size(20.dp))
            }
        }
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = track.title,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Normal,
                color = if (isCurrent) scheme.primary else scheme.onBackground
            )
            Text(
                text = listOf(track.artist, formatMusicTime(track.durationMs))
                    .filter { it.isNotBlank() && it != "0:00" }
                    .joinToString(" • "),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                fontSize = 11.sp,
                color = scheme.onBackground.copy(alpha = 0.55f)
            )
        }
        Icon(
            imageVector = if (isCurrent && MusicPlayer.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
            contentDescription = null,
            tint = if (isCurrent) scheme.primary else scheme.onBackground.copy(alpha = 0.45f),
            modifier = Modifier.size(20.dp)
        )
    }
}

/** Plays a MusicTrack from recents/favorites, rebuilding a sensible queue. */
fun playTrack(track: MusicTrack) {
    if (track.videoId != null) {
        val pool = MusicPlayer.recents.filter { it.videoId != null }
        val songs = (listOf(track) + pool.filter { it.videoId != track.videoId }).map {
            YtSong(it.videoId!!, it.title, it.artist, it.durationMs, it.thumbnailUrl)
        }
        MusicPlayer.playYtQueue(songs, 0, QueueOrigin.LIBRARY)
    } else {
        val idx = MusicPlayer.playlist.indexOfFirst { it.fileName == track.fileName }
        if (idx >= 0) MusicPlayer.playLocal(idx)
    }
}

/** Large Top Picks cards with artwork + gradient title overlay (pic1). */
@Composable
fun TopPicksSection() {
    val context = LocalContext.current
    val scheme = MiuixTheme.colorScheme
    val shelf = YtMusicState.recoShelves.firstOrNull { it.songs.isNotEmpty() }
    Text(
        text = stringResource(R.string.ambasu_music_top_picks),
        fontWeight = FontWeight.Bold,
        fontSize = 18.sp,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        color = scheme.onBackground
    )
    when {
        YtMusicState.recoLoading && shelf == null -> Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            AmbaLoadingIndicator(size = 20.dp)
            Spacer(Modifier.width(10.dp))
            Text(stringResource(R.string.ambasu_yt_loading_recommendations), color = scheme.onBackground.copy(alpha = 0.7f))
        }
        shelf == null -> Text(
            text = YtMusicState.recoError ?: stringResource(R.string.ambasu_yt_search_hint),
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            color = scheme.onBackground.copy(alpha = 0.6f),
            fontSize = 13.sp
        )
        else -> LazyRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp),
            horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(12.dp)
        ) {
            itemsIndexed(shelf.songs.take(10), key = { _, s -> s.videoId }) { index, song ->
                TopPickCard(song) { MusicPlayer.playYtQueue(shelf.songs, index, QueueOrigin.HOME) }
            }
        }
    }
    LaunchedEffect(Unit) { YtMusicState.loadRecommendations(context) }
}

@Composable
private fun TopPickCard(song: YtSong, onClick: () -> Unit) {
    val scheme = MiuixTheme.colorScheme
    val isCurrent = MusicPlayer.currentTrack?.videoId == song.videoId &&
        MusicPlayer.queueSource == MusicQueueSource.YOUTUBE
    Box(
        modifier = Modifier
            .size(width = 220.dp, height = 150.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(scheme.primary.copy(alpha = 0.16f))
            .clickable { onClick() }
    ) {
        if (song.thumbnailUrl != null) {
            AsyncImage(
                model = song.thumbnailUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Icon(
                Icons.Filled.MusicNote, null,
                tint = scheme.primary,
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(36.dp)
            )
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    androidx.compose.ui.graphics.Brush.verticalGradient(
                        listOf(
                            androidx.compose.ui.graphics.Color.Transparent,
                            androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.72f)
                        )
                    )
                )
        )
        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(12.dp)
        ) {
            Text(
                text = song.title,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp,
                color = androidx.compose.ui.graphics.Color.White
            )
            if (song.artist.isNotBlank()) {
                Text(
                    text = song.artist,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    fontSize = 11.sp,
                    color = androidx.compose.ui.graphics.Color.White.copy(alpha = 0.75f)
                )
            }
        }
        if (isCurrent) {
            Icon(
                imageVector = if (MusicPlayer.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                contentDescription = null,
                tint = androidx.compose.ui.graphics.Color.White,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(10.dp)
                    .size(22.dp)
            )
        }
    }
}

@Composable
fun RecentsSection() {
    val scheme = MiuixTheme.colorScheme
    Text(
        text = stringResource(R.string.ambasu_music_recents),
        fontWeight = FontWeight.Bold,
        fontSize = 18.sp,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        color = scheme.onBackground
    )
    if (MusicPlayer.recents.isEmpty()) {
        Text(
            text = stringResource(R.string.ambasu_music_recents_empty),
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            color = scheme.onBackground.copy(alpha = 0.6f),
            fontSize = 13.sp
        )
    } else {
        MusicPlayer.recents.take(8).forEach { track ->
            TrackRow(track) { playTrack(track) }
        }
    }
}

@Composable
fun FavoritesSection() {
    val scheme = MiuixTheme.colorScheme
    val favorites = MusicPlayer.favoriteTracks()
    Text(
        text = stringResource(R.string.ambasu_music_favorites),
        fontWeight = FontWeight.Bold,
        fontSize = 18.sp,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        color = scheme.onBackground
    )
    if (favorites.isEmpty()) {
        Text(
            text = stringResource(R.string.ambasu_music_favorites_empty),
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            color = scheme.onBackground.copy(alpha = 0.6f),
            fontSize = 13.sp
        )
    } else {
        favorites.forEach { track ->
            TrackRow(track) { playTrack(track) }
        }
    }
}

/** Library header card over a blurred artwork gradient (pic3 style). */
@Composable
fun LibraryStatsCard() {
    val scheme = MiuixTheme.colorScheme
    val artwork = MusicPlayer.currentTrack?.thumbnailUrl
        ?: MusicPlayer.recents.firstOrNull()?.thumbnailUrl
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(scheme.primary.copy(alpha = 0.18f))
    ) {
        if (artwork != null) {
            AsyncImage(
                model = artwork,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .matchParentSize()
                    .blur(28.dp)
            )
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(scheme.background.copy(alpha = 0.45f))
            )
        }
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = stringResource(R.string.ambasu_music_library_card_title),
                fontWeight = FontWeight.Bold,
                fontSize = 18.sp,
                color = scheme.onBackground
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = stringResource(
                    R.string.ambasu_music_stats_line,
                    MusicPlayer.totalPlays,
                    MusicPlayer.playlist.size
                ),
                fontSize = 13.sp,
                color = scheme.onBackground.copy(alpha = 0.75f)
            )
        }
    }
}

/**
 * AmbaSU11: search results only — the search field itself is the
 * persistent bar in MusicHomeContent, visible on every segment.
 * AmbaSU14: results follow the Apple-style filter chips — Songs /
 * Videos list playable rows under a section header, Albums open
 * their track list inline, Artists re-run a songs search.
 */
@Composable
fun SearchSection(onQueryChange: (String) -> Unit = {}) {
    val context = LocalContext.current
    val scheme = MiuixTheme.colorScheme
    val filter = YtMusicState.searchFilter
    val open = YtMusicState.openPlaylist
    when {
        YtMusicState.searching -> Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            AmbaLoadingIndicator(size = 20.dp)
            Spacer(Modifier.width(10.dp))
            Text(stringResource(R.string.ambasu_yt_searching), color = scheme.onBackground.copy(alpha = 0.7f))
        }
        YtMusicState.searchError != null -> Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Filled.CloudOff, null, tint = scheme.error, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(10.dp))
            Text(YtMusicState.searchError ?: "", color = scheme.error, fontSize = 13.sp)
        }
        // An opened album (Albums chip) shows its tracks inline.
        open != null && filter == YtSearchFilter.ALBUMS -> {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = { YtMusicState.openPlaylist = null }) {
                    Icon(Icons.Filled.ArrowBack, stringResource(R.string.ambasu_yt_back_playlists), tint = scheme.onBackground)
                }
                Text(
                    text = open.title,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    color = scheme.onBackground
                )
            }
            when {
                YtMusicState.playlistTracksLoading -> Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    AmbaLoadingIndicator(size = 18.dp)
                    Spacer(Modifier.width(10.dp))
                    Text(stringResource(R.string.ambasu_yt_loading_tracks), color = scheme.onBackground.copy(alpha = 0.7f))
                }
                YtMusicState.playlistTracksError != null -> Text(
                    text = YtMusicState.playlistTracksError ?: "",
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    color = scheme.error,
                    fontSize = 13.sp
                )
                else -> YtMusicState.playlistTracks.forEachIndexed { index, song ->
                    YtSongRow(song) { MusicPlayer.playYtQueue(YtMusicState.playlistTracks, index, QueueOrigin.SEARCH) }
                }
            }
        }
        YtMusicState.browseResults.isNotEmpty() -> {
            Text(
                text = stringResource(
                    if (filter == YtSearchFilter.ARTISTS) R.string.ambasu_search_filter_artists
                    else R.string.ambasu_search_filter_albums
                ),
                fontWeight = FontWeight.Bold,
                fontSize = 17.sp,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                color = scheme.onBackground
            )
            YtMusicState.browseResults.forEach { item ->
                YtPlaylistRow(item) {
                    if (filter == YtSearchFilter.ARTISTS) {
                        onQueryChange(item.title)
                        YtMusicState.search(context, item.title, YtSearchFilter.SONGS)
                    } else {
                        YtMusicState.openPlaylist(context, item)
                    }
                }
            }
        }
        YtMusicState.results.isNotEmpty() -> {
            Text(
                text = stringResource(
                    if (filter == YtSearchFilter.VIDEOS) R.string.ambasu_search_filter_videos
                    else R.string.ambasu_yt_songs
                ),
                fontWeight = FontWeight.Bold,
                fontSize = 17.sp,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                color = scheme.onBackground
            )
            YtMusicState.results.forEachIndexed { index, song ->
                YtSongRow(song) { MusicPlayer.playYtQueue(YtMusicState.results, index, QueueOrigin.SEARCH) }
            }
        }
        else -> Text(
            text = stringResource(R.string.ambasu_yt_search_hint),
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            color = scheme.onBackground.copy(alpha = 0.6f),
            fontSize = 13.sp
        )
    }
}

/** Sign-in + your playlists (Library segment, online half). */
@Composable
fun PlaylistsSection() {
    val context = LocalContext.current
    val scheme = MiuixTheme.colorScheme
    var showLogin by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        YtMusicState.refreshSignedIn(context)
        if (YtMusicState.signedIn && YtMusicState.playlists.isEmpty()) {
            YtMusicState.loadPlaylists(context)
        }
    }

    if (!YtMusicState.signedIn) {
        ArrowPreference(
            title = stringResource(R.string.ambasu_yt_sign_in_title),
            summary = stringResource(R.string.ambasu_yt_sign_in_summary),
            startAction = { Icon(Icons.Filled.Login, stringResource(R.string.ambasu_yt_sign_in_action)) },
            onClick = { showLogin = true }
        )
    } else {
        val open = YtMusicState.openPlaylist
        if (open == null) {
            Text(
                text = stringResource(R.string.ambasu_yt_your_playlists),
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                color = scheme.onBackground
            )
            when {
                YtMusicState.playlistsLoading -> Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    AmbaLoadingIndicator(size = 18.dp)
                    Spacer(Modifier.width(10.dp))
                    Text(stringResource(R.string.ambasu_yt_loading_library), color = scheme.onBackground.copy(alpha = 0.7f))
                }
                YtMusicState.playlistsError != null -> Text(
                    text = YtMusicState.playlistsError ?: "",
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    color = scheme.error,
                    fontSize = 13.sp
                )
                YtMusicState.playlists.isEmpty() -> Text(
                    text = stringResource(R.string.ambasu_yt_no_playlists),
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    color = scheme.onBackground.copy(alpha = 0.6f),
                    fontSize = 13.sp
                )
                else -> YtMusicState.playlists.forEach { p ->
                    YtPlaylistRow(p) { YtMusicState.openPlaylist(context, p) }
                }
            }
        } else {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = { YtMusicState.openPlaylist = null }) {
                    Icon(Icons.Filled.ArrowBack, stringResource(R.string.ambasu_yt_back_playlists), tint = scheme.onBackground)
                }
                Text(
                    text = open.title,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    color = scheme.onBackground
                )
            }
            when {
                YtMusicState.playlistTracksLoading -> Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    AmbaLoadingIndicator(size = 18.dp)
                    Spacer(Modifier.width(10.dp))
                    Text(stringResource(R.string.ambasu_yt_loading_tracks), color = scheme.onBackground.copy(alpha = 0.7f))
                }
                YtMusicState.playlistTracksError != null -> Text(
                    text = YtMusicState.playlistTracksError ?: "",
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    color = scheme.error,
                    fontSize = 13.sp
                )
                else -> YtMusicState.playlistTracks.forEachIndexed { index, song ->
                    YtSongRow(song) { MusicPlayer.playYtQueue(YtMusicState.playlistTracks, index, QueueOrigin.LIBRARY) }
                }
            }
        }
        ArrowPreference(
            title = stringResource(R.string.ambasu_yt_sign_out),
            summary = stringResource(R.string.ambasu_yt_sign_out_summary),
            startAction = { Icon(Icons.Filled.Logout, stringResource(R.string.ambasu_yt_sign_out)) },
            onClick = {
                YtMusicClient.signOut(context)
                YtMusicState.signedIn = false
                YtMusicState.playlists = emptyList()
                YtMusicState.openPlaylist = null
            }
        )
    }

    if (showLogin) {
        YtLoginDialog(
            onDismiss = { showLogin = false },
            onSignedIn = {
                showLogin = false
                YtMusicState.refreshSignedIn(context)
                YtMusicState.loadPlaylists(context)
            }
        )
    }
}

/** Radio segment: start radio, autoplay toggle, up-next queue. */
@Composable
fun RadioSection() {
    val scheme = MiuixTheme.colorScheme
    val current = MusicPlayer.currentTrack
    Text(
        text = stringResource(R.string.ambasu_music_radio_title),
        fontWeight = FontWeight.Bold,
        fontSize = 18.sp,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        color = scheme.onBackground
    )
    Text(
        text = stringResource(R.string.ambasu_music_radio_hint),
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp),
        color = scheme.onBackground.copy(alpha = 0.65f),
        fontSize = 13.sp
    )
    if (current != null && current.videoId != null) {
        Text(
            text = stringResource(R.string.ambasu_music_radio_playing, current.title),
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
            color = scheme.primary,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
    ArrowPreference(
        title = stringResource(R.string.ambasu_music_radio_from_current),
        summary = stringResource(R.string.ambasu_yt_autoplay_summary),
        startAction = { Icon(Icons.Filled.Radio, stringResource(R.string.ambasu_music_radio_start)) },
        onClick = { MusicPlayer.startRadio() }
    )
    SwitchItem(
        icon = Icons.Filled.Radio,
        title = stringResource(R.string.ambasu_yt_autoplay_radio),
        summary = stringResource(R.string.ambasu_yt_autoplay_summary),
        checked = MusicPlayer.ytRadio
    ) { MusicPlayer.updateYtRadio(it) }

    val upNext = if (MusicPlayer.queueSource == MusicQueueSource.YOUTUBE) {
        MusicPlayer.ytQueue.drop(MusicPlayer.currentIndex + 1).take(12)
    } else emptyList()
    if (upNext.isNotEmpty()) {
        Text(
            text = stringResource(R.string.ambasu_yt_up_next),
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            color = scheme.onBackground
        )
        upNext.forEach { track ->
            TrackRow(track) {
                val idx = MusicPlayer.ytQueue.indexOfFirst { it.fileName == track.fileName }
                if (idx >= 0) MusicPlayer.jumpTo(idx)
            }
        }
    }
}
