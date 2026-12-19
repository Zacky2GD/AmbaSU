package com.rifsxd.ksunext.ui.screen

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.media.AudioManager
import android.os.Build
import android.provider.Settings
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Airplay
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.FastRewind
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.FormatQuote
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Radio
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.VolumeDown
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.dropUnlessResumed
import coil.compose.AsyncImage
import com.ramcosta.composedestinations.annotation.Destination
import com.ramcosta.composedestinations.annotation.RootGraph
import com.ramcosta.composedestinations.navigation.DestinationsNavigator
import com.rifsxd.ksunext.R
import com.rifsxd.ksunext.ui.customize.AmbaGlassListPopup
import com.rifsxd.ksunext.ui.customize.AmbaGlassSheet
import com.rifsxd.ksunext.ui.customize.DiagLog
import com.rifsxd.ksunext.ui.customize.LyricsClient
import com.rifsxd.ksunext.ui.customize.LyricsResult
import com.rifsxd.ksunext.ui.customize.LyricLine
import com.rifsxd.ksunext.ui.customize.LyricsSource
import com.rifsxd.ksunext.ui.customize.QueueOrigin
import com.rifsxd.ksunext.ui.customize.MusicPlayer
import com.rifsxd.ksunext.ui.customize.MusicTrack
import com.rifsxd.ksunext.ui.customize.StreamStatusSection
import com.rifsxd.ksunext.ui.customize.TrackRow
import com.rifsxd.ksunext.ui.customize.formatMusicTime
import com.rifsxd.ksunext.ui.util.LocalSnackbarHost
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SnackbarHost
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * AmbaSU12: iOS-grade lyric motion — critically damped springs
 * everywhere (no linear tweens), continuous focus interpolation as
 * lines move through the focus zone (user: "more fluid pls, like
 * ios"). Stiffness ~100-160 settles in roughly 0.7-1.1s, matching
 * Apple Music's unhurried glide.
 */
private val LyricSpring = spring<Float>(dampingRatio = 1f, stiffness = 140f)
private val LyricScaleSpring = spring<Float>(dampingRatio = 0.9f, stiffness = 160f)
private val LyricScrollSpring = spring<Float>(dampingRatio = 1f, stiffness = 100f)
// AmbaSU13: slide transitions animate IntOffset, not Float.
private val LyricOffsetSpring = spring<androidx.compose.ui.unit.IntOffset>(dampingRatio = 0.9f, stiffness = 160f)
private val LyricOffsetExitSpring = spring<androidx.compose.ui.unit.IntOffset>(dampingRatio = 1f, stiffness = 200f)

/** AmbaSU14: output label — the phone's own name, Apple-style. */
private fun deviceOutputName(context: Context): String {
    val name = runCatching {
        Settings.Global.getString(context.contentResolver, Settings.Global.DEVICE_NAME)
    }.getOrNull()
    return name?.takeIf { it.isNotBlank() } ?: Build.MODEL ?: "Phone"
}

/**
 * AmbaSU14: Now Playing replicated from the user's Apple Music
 * reference video — two faces of one screen:
 *
 * Artwork mode: large artwork, "Best Part" chip, title/artist with
 * star + overflow in glass circles, current lyric line with a
 * chevron, hairline seek, plain white transport glyphs, hairline
 * volume, bottom row (lyrics / output / queue), device-name output
 * label — all over the full-bleed blurred artwork gradient.
 *
 * Lyrics mode: compact header (thumb + title/artist + glass
 * circles), synced lines (active bright, neighbors dimmed with
 * distance falloff), skeleton bars + "Lyrics are coming together"
 * while loading, underlined source credit, same hairline controls.
 * Controls auto-hide until tap (AmbaSU13 semantics kept).
 */
@Destination<RootGraph>
@Composable
fun NowPlayingScreen(navigator: DestinationsNavigator) {
    val snackBarHost = LocalSnackbarHost.current
    // AmbaSU13: the bottom navbar is hidden while Now Playing is open
    // (MainActivity), so content only needs the system nav-bar inset.
    val navBarPadding = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 8.dp
    val context = LocalContext.current
    val scheme = MiuixTheme.colorScheme
    val track = MusicPlayer.currentTrack

    var showQueue by remember { mutableStateOf(false) }
    var showLyrics by remember { mutableStateOf(false) }

    var lyrics by remember { mutableStateOf<LyricsResult?>(null) }
    var lyricsLoading by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(track?.fileName) {
        lyrics = null
        if (track != null) {
            lyricsLoading = true
            lyrics = LyricsClient.fetch(context, track)
            lyricsLoading = false
        }
    }

    // AmbaSU11/13: idle auto-switch to lyrics, gated by the "Auto
    // show lyrics" Music setting; the lyrics toggle exits and
    // suppresses auto-switch for the rest of the track.
    var lastTouchMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var autoLyrics by remember(track?.fileName) { mutableStateOf(true) }
    LaunchedEffect(lastTouchMs, showLyrics, lyrics?.hasLyrics, autoLyrics, MusicPlayer.autoShowLyrics) {
        if (!showLyrics && autoLyrics && MusicPlayer.autoShowLyrics && lyrics?.hasLyrics == true) {
            kotlinx.coroutines.delay(4000)
            showLyrics = true
        }
    }

    Scaffold(
        snackbarHost = {
            SnackbarHost(state = snackBarHost, modifier = Modifier.padding(bottom = navBarPadding))
        },
        contentWindowInsets = WindowInsets(0.dp)
    ) { _ ->
        Box(modifier = Modifier.fillMaxSize()) {
            AppleBackdrop(track)
            if (track == null) {
                Text(
                    text = stringResource(R.string.ambasu_music_empty_online),
                    modifier = Modifier
                        .statusBarsPadding()
                        .padding(16.dp),
                    color = scheme.onBackground.copy(alpha = 0.7f)
                )
            } else {
                // AmbaSU15: fixed immersive layout — full-bleed
                // artwork under the status bar, controls below on
                // the backdrop (reference frame-for-frame).
                BoxWithConstraints(
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(Unit) {
                            awaitPointerEventScope {
                                while (true) {
                                    awaitPointerEvent(PointerEventPass.Initial)
                                    lastTouchMs = System.currentTimeMillis()
                                }
                            }
                        }
                        .padding(bottom = navBarPadding)
                ) {
                    val artworkHeight = maxHeight * 0.52f
                    Column(modifier = Modifier.fillMaxSize()) {
                    // Full-bleed artwork region (reference):
                    // edge-to-edge, extends under the status bar,
                    // bottom gradient blends into the backdrop.
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(artworkHeight)
                    ) {
                        if (track.thumbnailUrl != null) {
                            AsyncImage(
                                model = track.thumbnailUrl,
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        } else {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(scheme.primary.copy(alpha = 0.16f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Filled.MusicNote, null, tint = scheme.primary, modifier = Modifier.size(64.dp))
                            }
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(
                                    Brush.verticalGradient(
                                        0f to Color.Transparent,
                                        0.55f to Color.Transparent,
                                        0.82f to scheme.background.copy(alpha = 0.55f),
                                        1f to scheme.background.copy(alpha = 0.95f)
                                    )
                                )
                        )
                        // Drag-handle pill (reference sheet affordance).
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .statusBarsPadding()
                                .padding(top = 6.dp)
                                .width(38.dp)
                                .height(5.dp)
                                .clip(RoundedCornerShape(50))
                                .background(scheme.onBackground.copy(alpha = 0.45f))
                        )
                        // Back affordance (glass circle over artwork).
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .statusBarsPadding()
                                .padding(start = 16.dp, top = 8.dp)
                        ) {
                            GlassCircleButton(
                                icon = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = stringResource(R.string.ambasu_yt_back_playlists),
                                onClick = dropUnlessResumed { navigator.popBackStack() }
                            )
                        }
                        // "Playing from X" pill — only with a real
                        // tracked queue origin (never faked).
                        val origin = MusicPlayer.queueOrigin
                        if (origin != null) {
                            Row(
                                modifier = Modifier
                                    .align(Alignment.TopCenter)
                                    .statusBarsPadding()
                                    .padding(top = 28.dp)
                                    .clip(RoundedCornerShape(50))
                                    .background(Color.Black.copy(alpha = 0.28f))
                                    .padding(horizontal = 10.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    Icons.Filled.MusicNote,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(12.dp)
                                )
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    text = stringResource(
                                        R.string.ambasu_np_playing_from,
                                        originLabel(origin)
                                    ),
                                    fontSize = 12.sp,
                                    color = Color.White
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(30.dp))

                    // Title/artist left, star + overflow glass circles right.
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = track.title,
                                fontWeight = FontWeight.Bold,
                                fontSize = 21.sp,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                color = scheme.onBackground
                            )
                            if (track.artist.isNotBlank()) {
                                Text(
                                    text = track.artist,
                                    fontSize = 16.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    color = scheme.onBackground.copy(alpha = 0.62f)
                                )
                            }
                        }
                        val favorite = MusicPlayer.isFavorite(track)
                        GlassCircleButton(
                            icon = if (favorite) Icons.Filled.Star else Icons.Filled.StarBorder,
                            contentDescription = stringResource(
                                if (favorite) R.string.ambasu_np_remove_favorite else R.string.ambasu_np_add_favorite
                            ),
                            tint = if (favorite) scheme.primary else scheme.onBackground,
                            onClick = { MusicPlayer.toggleFavorite(track) }
                        )
                        Spacer(Modifier.width(10.dp))
                        OverflowGlassButton(
                            onQueue = { showQueue = true },
                            onRadio = { MusicPlayer.startRadio() },
                            onDiag = { DiagLog.share(context) }
                        )
                    }

                    // Lyric preview line + chevron (reference):
                    // tap opens lyrics mode.
                    val activeIdx = lyrics?.activeIndex(MusicPlayer.positionMs) ?: -1
                    val activeLine = lyrics?.let { result ->
                        if (activeIdx >= 0) result.synced.getOrNull(activeIdx)?.text
                        else result.synced.firstOrNull()?.text
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp, vertical = 16.dp)
                            .clickable { showLyrics = true },
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(modifier = Modifier.weight(1f)) {
                            when {
                                lyricsLoading -> Text(
                                    text = stringResource(R.string.ambasu_np_lyrics_loading),
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = scheme.onBackground.copy(alpha = 0.55f)
                                )
                                lyrics?.hasLyrics == true -> {
                                    val instrumental = lyrics?.isInstrumental(
                                        MusicPlayer.positionMs,
                                        MusicPlayer.durationMs
                                    ) == true
                                    if (instrumental) {
                                        InstrumentalDots(lyrics = lyrics)
                                    } else AnimatedContent(
                                        targetState = activeLine ?: stringResource(R.string.ambasu_np_lyrics_tap),
                                        transitionSpec = {
                                            (fadeIn(LyricSpring) +
                                                slideInVertically(spring(dampingRatio = 0.9f, stiffness = 160f)) { it / 3 }) togetherWith
                                                (fadeOut(spring(dampingRatio = 1f, stiffness = 220f)) +
                                                    slideOutVertically(spring(dampingRatio = 1f, stiffness = 220f)) { -it / 4 })
                                        },
                                        label = "lyricPreviewLine"
                                    ) { line ->
                                        // AmbaSU15: before the first
                                        // line's time the preview holds
                                        // dimmed; it brightens when
                                        // singing actually starts.
                                        val previewAlpha by animateFloatAsState(
                                            targetValue = if (activeIdx >= 0) 0.9f else 0.45f,
                                            animationSpec = LyricSpring,
                                            label = "lyricPreviewAlpha"
                                        )
                                        Text(
                                            text = line,
                                            fontSize = 20.sp,
                                            lineHeight = 25.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                            color = scheme.onBackground.copy(alpha = previewAlpha)
                                        )
                                    }
                                }
                                else -> Text(
                                    text = stringResource(R.string.ambasu_np_lyrics_none),
                                    fontSize = 15.sp,
                                    color = scheme.onBackground.copy(alpha = 0.5f)
                                )
                            }
                        }
                        Icon(
                            Icons.AutoMirrored.Filled.KeyboardArrowRight,
                            contentDescription = stringResource(R.string.ambasu_np_lyrics),
                            tint = scheme.onBackground.copy(alpha = 0.55f),
                            modifier = Modifier.size(22.dp)
                        )
                    }

                    StreamStatusSection()

                    Spacer(Modifier.weight(1f))

                    AppleSeekBar()
                    AppleTransport()
                    AppleVolumeBar()
                    AppleBottomRow(
                        lyricsActive = false,
                        onLyrics = { showLyrics = true },
                        onQueue = { showQueue = true }
                    )
                    OutputLabel()
                    }
                }
            }
        }
    }

    if (showQueue) {
        AmbaGlassSheet(
            show = true,
            title = stringResource(R.string.ambasu_np_queue),
            onDismissRequest = { showQueue = false }
        ) {
            LazyColumn(modifier = Modifier.fillMaxWidth()) {
                itemsIndexed(MusicPlayer.activeQueue, key = { _, t -> t.fileName }) { index, t ->
                    TrackRow(t) {
                        MusicPlayer.jumpTo(index)
                        showQueue = false
                    }
                }
            }
        }
    }

    // Lyrics mode (AmbaSU13 semantics): everything auto-hides until
    // tap; the lyrics toggle / X exit and suppress auto-enter.
    AnimatedVisibility(
        visible = showLyrics && track != null,
        enter = fadeIn(animationSpec = LyricSpring) +
            scaleIn(initialScale = 0.985f, animationSpec = LyricScaleSpring),
        exit = fadeOut(animationSpec = spring(dampingRatio = 1f, stiffness = 200f))
    ) {
        if (track != null) {
            LyricsFullscreen(
                track = track,
                lyrics = lyrics,
                lyricsLoading = lyricsLoading,
                onClose = {
                    showLyrics = false
                    autoLyrics = false
                    lastTouchMs = System.currentTimeMillis()
                },
                onLyricsToggle = {
                    showLyrics = false
                    autoLyrics = false
                    lastTouchMs = System.currentTimeMillis()
                },
                onQueue = { showQueue = true },
                onCycleSource = {
                    if (!lyricsLoading) {
                        lyricsLoading = true
                        scope.launch {
                            val cycled = LyricsClient.cycleSource(
                                context,
                                track,
                                lyrics?.source ?: LyricsSource.NONE
                            )
                            if (cycled != null) lyrics = cycled
                            lyricsLoading = false
                        }
                    }
                }
            )
        }
    }
}

/** Full-bleed blurred artwork + darkening gradient (reference). */
@Composable
private fun AppleBackdrop(track: MusicTrack?) {
    val scheme = MiuixTheme.colorScheme
    Box(modifier = Modifier.fillMaxSize().background(scheme.background))
    if (track?.thumbnailUrl != null) {
        AsyncImage(
            model = track.thumbnailUrl,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .fillMaxSize()
                .blur(64.dp)
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        listOf(
                            scheme.background.copy(alpha = 0.30f),
                            scheme.background.copy(alpha = 0.55f),
                            scheme.background.copy(alpha = 0.92f)
                        )
                    )
                )
        )
    }
}

/** 40dp frosted glass circle button (star / overflow / back). */
@Composable
private fun GlassCircleButton(
    icon: ImageVector,
    contentDescription: String?,
    tint: Color? = null,
    onClick: () -> Unit,
) {
    val scheme = MiuixTheme.colorScheme
    Box(
        modifier = Modifier
            .size(40.dp)
            .clip(CircleShape)
            .background(scheme.onBackground.copy(alpha = 0.12f))
            .clickable { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Icon(
            icon,
            contentDescription = contentDescription,
            tint = tint ?: scheme.onBackground,
            modifier = Modifier.size(20.dp)
        )
    }
}

/** Overflow glass circle with the queue / radio / diagnostics menu. */
@Composable
private fun OverflowGlassButton(
    onQueue: () -> Unit,
    onRadio: () -> Unit,
    onDiag: () -> Unit,
) {
    var showMenu by remember { mutableStateOf(false) }
    Box {
        GlassCircleButton(
            icon = Icons.Filled.MoreHoriz,
            contentDescription = stringResource(R.string.ambasu_np_more),
            onClick = { showMenu = true }
        )
        AmbaGlassListPopup(
            show = showMenu,
            onDismissRequest = { showMenu = false }
        ) {
            Column(modifier = Modifier.padding(vertical = 6.dp)) {
                ArrowPreference(
                    title = stringResource(R.string.ambasu_np_queue),
                    startAction = { Icon(Icons.AutoMirrored.Filled.QueueMusic, null) },
                    onClick = { showMenu = false; onQueue() }
                )
                ArrowPreference(
                    title = stringResource(R.string.ambasu_music_radio_from_current),
                    startAction = { Icon(Icons.Filled.Radio, null) },
                    onClick = { showMenu = false; onRadio() }
                )
                ArrowPreference(
                    title = stringResource(R.string.ambasu_diag_share),
                    startAction = { Icon(Icons.Filled.MusicNote, null) },
                    onClick = { showMenu = false; onDiag() }
                )
            }
        }
    }
}

/**
 * AmbaSU14: Apple hairline slider — 4dp track, small round thumb
 * that grows while scrubbing, tap-to-seek + drag. Used for seek
 * and volume so both match the reference exactly.
 */
@Composable
private fun AppleHairlineSlider(
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val scheme = MiuixTheme.colorScheme
    var scrubbing by remember { mutableStateOf(false) }
    val thumbSize by animateFloatAsState(
        targetValue = if (scrubbing) 20f else 14f,
        animationSpec = spring(dampingRatio = 0.8f, stiffness = 400f),
        label = "hairlineThumb"
    )
    BoxWithConstraints(
        modifier = modifier
            .height(28.dp)
            .pointerInput(valueRange) {
                detectTapGestures { offset ->
                    val fraction = (offset.x / size.width).coerceIn(0f, 1f)
                    onValueChange(valueRange.start + fraction * (valueRange.endInclusive - valueRange.start))
                    onValueChangeFinished()
                }
            }
            .pointerInput(valueRange) {
                // Horizontal-only so scrubbing never fights the
                // page's vertical scroll.
                detectHorizontalDragGestures(
                    onDragStart = { scrubbing = true },
                    onDragEnd = { scrubbing = false; onValueChangeFinished() },
                    onDragCancel = { scrubbing = false; onValueChangeFinished() }
                ) { change, _ ->
                    val fraction = (change.position.x / size.width).coerceIn(0f, 1f)
                    onValueChange(valueRange.start + fraction * (valueRange.endInclusive - valueRange.start))
                    change.consume()
                }
            },
        contentAlignment = Alignment.CenterStart
    ) {
        val fraction = ((value - valueRange.start) /
            (valueRange.endInclusive - valueRange.start).coerceAtLeast(0.0001f)).coerceIn(0f, 1f)
        // Track
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(4.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(scheme.onBackground.copy(alpha = 0.28f))
        )
        // Progress
        Box(
            modifier = Modifier
                .fillMaxWidth(fraction)
                .height(4.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(scheme.onBackground.copy(alpha = 0.92f))
        )
        // Thumb
        Box(
            modifier = Modifier
                .padding(start = (maxWidth * fraction - thumbSize.dp / 2).coerceAtLeast(0.dp))
                .size(thumbSize.dp)
                .clip(CircleShape)
                .background(Color.White)
        )
    }
}

/** Hairline seek bar with elapsed / remaining (reference). */
@Composable
private fun AppleSeekBar() {
    val scheme = MiuixTheme.colorScheme
    Column(modifier = Modifier.padding(horizontal = 24.dp)) {
        var scrub by remember(MusicPlayer.currentIndex) { mutableStateOf<Float?>(null) }
        val shownPos = scrub ?: MusicPlayer.positionMs.toFloat()
        AppleHairlineSlider(
            value = shownPos,
            valueRange = 0f..MusicPlayer.durationMs.toFloat().coerceAtLeast(1f),
            onValueChange = { scrub = it },
            onValueChangeFinished = {
                scrub?.let { MusicPlayer.seekTo(it.toLong()) }
                scrub = null
            },
            modifier = Modifier.fillMaxWidth()
        )
        Row(modifier = Modifier.fillMaxWidth()) {
            Text(
                formatMusicTime(shownPos.toLong()),
                fontSize = 12.sp,
                color = scheme.onBackground.copy(alpha = 0.62f)
            )
            Spacer(Modifier.weight(1f))
            Text(
                "-" + formatMusicTime((MusicPlayer.durationMs - shownPos.toLong()).coerceAtLeast(0)),
                fontSize = 12.sp,
                color = scheme.onBackground.copy(alpha = 0.62f)
            )
        }
    }
}

/** Plain white transport glyphs — no circle button (reference). */
@Composable
private fun AppleTransport() {
    val scheme = MiuixTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 44.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(56.dp)
                .clip(CircleShape)
                .clickable { MusicPlayer.prev() },
            contentAlignment = Alignment.Center
        ) {
            Icon(
                Icons.Filled.FastRewind,
                stringResource(R.string.ambasu_music_previous),
                tint = scheme.onBackground,
                modifier = Modifier.size(38.dp)
            )
        }
        Box(
            modifier = Modifier
                .size(64.dp)
                .clip(CircleShape)
                .clickable { MusicPlayer.toggle() },
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = if (MusicPlayer.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                contentDescription = if (MusicPlayer.isPlaying) stringResource(R.string.ambasu_music_pause) else stringResource(R.string.ambasu_music_play),
                tint = scheme.onBackground,
                modifier = Modifier.size(48.dp)
            )
        }
        Box(
            modifier = Modifier
                .size(56.dp)
                .clip(CircleShape)
                .clickable { MusicPlayer.next() },
            contentAlignment = Alignment.Center
        ) {
            Icon(
                Icons.Filled.FastForward,
                stringResource(R.string.ambasu_music_next),
                tint = scheme.onBackground,
                modifier = Modifier.size(38.dp)
            )
        }
    }
}

/** Hairline volume slider with low/high speaker glyphs. */
@Composable
private fun AppleVolumeBar() {
    val scheme = MiuixTheme.colorScheme
    val context = LocalContext.current
    val audioManager = remember {
        context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    }
    var volume by remember {
        mutableStateOf(
            audioManager.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() /
                audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        )
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            Icons.Filled.VolumeDown,
            contentDescription = null,
            tint = scheme.onBackground.copy(alpha = 0.55f),
            modifier = Modifier.size(18.dp)
        )
        Spacer(Modifier.width(10.dp))
        AppleHairlineSlider(
            value = volume,
            valueRange = 0f..1f,
            onValueChange = { v ->
                volume = v
                val max = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                audioManager.setStreamVolume(
                    AudioManager.STREAM_MUSIC,
                    (v * max).toInt().coerceIn(0, max),
                    0
                )
            },
            modifier = Modifier.weight(1f)
        )
        Spacer(Modifier.width(10.dp))
        Icon(
            Icons.Filled.VolumeUp,
            stringResource(R.string.ambasu_np_volume),
            tint = scheme.onBackground.copy(alpha = 0.55f),
            modifier = Modifier.size(18.dp)
        )
    }
}

/** Bottom row: lyrics / output (AirPlay-style) / queue. */
@Composable
private fun AppleBottomRow(
    lyricsActive: Boolean,
    onLyrics: () -> Unit,
    onQueue: () -> Unit,
) {
    val scheme = MiuixTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 44.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(
                    if (lyricsActive) scheme.onBackground.copy(alpha = 0.16f) else Color.Transparent
                )
                .clickable { onLyrics() },
            contentAlignment = Alignment.Center
        ) {
            Icon(
                Icons.Filled.FormatQuote,
                stringResource(R.string.ambasu_np_lyrics),
                tint = scheme.onBackground.copy(alpha = if (lyricsActive) 1f else 0.75f),
                modifier = Modifier.size(26.dp)
            )
        }
        Icon(
            Icons.Filled.Airplay,
            stringResource(R.string.ambasu_np_output),
            tint = scheme.onBackground.copy(alpha = 0.75f),
            modifier = Modifier.size(26.dp)
        )
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(RoundedCornerShape(10.dp))
                .clickable { onQueue() },
            contentAlignment = Alignment.Center
        ) {
            Icon(
                Icons.AutoMirrored.Filled.QueueMusic,
                stringResource(R.string.ambasu_np_queue),
                tint = scheme.onBackground.copy(alpha = 0.75f),
                modifier = Modifier.size(26.dp)
            )
        }
    }
}

/** Centered output label = this phone's name (reference). */
@Composable
private fun OutputLabel() {
    val scheme = MiuixTheme.colorScheme
    val context = LocalContext.current
    Text(
        text = deviceOutputName(context),
        fontSize = 12.sp,
        color = scheme.onBackground.copy(alpha = 0.55f),
        textAlign = TextAlign.Center,
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 2.dp, bottom = 10.dp)
    )
}

/**
 * Lyrics mode (reference screens 2-3): compact header, synced lines
 * with distance falloff, skeleton while loading, underlined source
 * credit, hairline controls. AmbaSU13 auto-hide: header + controls
 * fade out after 3s idle; tap brings them back; the lyrics toggle
 * and X exit.
 */
@Composable
private fun LyricsFullscreen(
    track: MusicTrack,
    lyrics: LyricsResult?,
    lyricsLoading: Boolean,
    onClose: () -> Unit,
    onLyricsToggle: () -> Unit,
    onQueue: () -> Unit,
    onCycleSource: () -> Unit,
) {
    val scheme = MiuixTheme.colorScheme
    val context = LocalContext.current

    var controlsVisible by remember { mutableStateOf(true) }
    // AmbaSU15: translation lines under each lyric (only offered
    // when the current source carries translation data).
    var translationOn by remember(track.fileName) { mutableStateOf(false) }
    var lastInteractMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(lastInteractMs, controlsVisible) {
        if (controlsVisible) {
            kotlinx.coroutines.delay(3000)
            controlsVisible = false
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                // Any touch keeps controls alive (Initial pass so it
                // never steals gestures from children).
                awaitPointerEventScope {
                    while (true) {
                        awaitPointerEvent(PointerEventPass.Initial)
                        lastInteractMs = System.currentTimeMillis()
                    }
                }
            }
    ) {
        AppleBackdrop(track)

        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
            // Drag-handle pill (reference).
            Box(
                modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .padding(top = 6.dp)
                    .width(38.dp)
                    .height(5.dp)
                    .clip(RoundedCornerShape(50))
                    .background(scheme.onBackground.copy(alpha = 0.45f))
            )

            // Compact header: thumb + title/artist + star + share.
            // AmbaSU15: the header STAYS visible when controls
            // auto-hide (reference); only the bottom cluster hides.
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(scheme.primary.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center
                ) {
                    // Music-note placeholder shows until artwork loads.
                    Icon(Icons.Filled.MusicNote, null, tint = scheme.primary, modifier = Modifier.size(22.dp))
                    if (track.thumbnailUrl != null) {
                        AsyncImage(
                            model = track.thumbnailUrl,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = track.title,
                        fontWeight = FontWeight.Bold,
                        fontSize = 17.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        color = scheme.onBackground
                    )
                    if (track.artist.isNotBlank()) {
                        Text(
                            text = track.artist,
                            fontSize = 15.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            color = scheme.onBackground.copy(alpha = 0.62f)
                        )
                    }
                }
                val favorite = MusicPlayer.isFavorite(track)
                GlassCircleButton(
                    icon = if (favorite) Icons.Filled.Star else Icons.Filled.StarBorder,
                    contentDescription = stringResource(
                        if (favorite) R.string.ambasu_np_remove_favorite else R.string.ambasu_np_add_favorite
                    ),
                    tint = if (favorite) scheme.primary else scheme.onBackground,
                    onClick = { MusicPlayer.toggleFavorite(track) }
                )
                Spacer(Modifier.width(10.dp))
                GlassCircleButton(
                    icon = Icons.Filled.Share,
                    contentDescription = stringResource(R.string.ambasu_np_share),
                    onClick = { shareTrack(context, track) }
                )
            }

            // Lyrics body. Tapping toggles controls (line taps seek).
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .pointerInput(Unit) {
                        detectTapGestures {
                            controlsVisible = !controlsVisible
                            lastInteractMs = System.currentTimeMillis()
                        }
                    }
            ) {
                BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                    val centerPad = maxHeight * 0.42f
                    when {
                        // AmbaSU15 loading (reference): plain backdrop, no skeleton bars.
                        lyricsLoading -> Box(modifier = Modifier.fillMaxSize())
                        lyrics == null || !lyrics.hasLyrics -> Column(
                            modifier = Modifier
                                .align(Alignment.Center)
                                .padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(64.dp)
                                    .clip(CircleShape)
                                    .background(scheme.onBackground.copy(alpha = 0.07f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    Icons.Filled.Subtitles,
                                    contentDescription = null,
                                    tint = scheme.onBackground.copy(alpha = 0.45f),
                                    modifier = Modifier.size(28.dp)
                                )
                            }
                            Spacer(Modifier.height(14.dp))
                            Text(
                                text = stringResource(R.string.ambasu_np_lyrics_none),
                                fontSize = 17.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = scheme.onBackground.copy(alpha = 0.65f),
                                textAlign = TextAlign.Center
                            )
                        }
                        lyrics.synced.isNotEmpty() -> {
                            val listState = rememberLazyListState()
                            val activeIdx = lyrics.activeIndex(MusicPlayer.positionMs)
                            // AmbaSU12: spring-driven auto-scroll to
                            // the 42% focus position; manual scroll
                            // holds auto-scroll briefly.
                            var programmaticScroll by remember { mutableStateOf(false) }
                            var userHoldUntilMs by remember { mutableLongStateOf(0L) }
                            LaunchedEffect(listState.isScrollInProgress) {
                                if (listState.isScrollInProgress && !programmaticScroll) {
                                    userHoldUntilMs = System.currentTimeMillis() + 2500L
                                }
                            }
                            LaunchedEffect(activeIdx) {
                                // AmbaSU15: before the first line's
                                // time, hold at the top — no early
                                // scroll into the lyrics. The focus
                                // animations begin when line 0
                                // actually activates.
                                if (activeIdx < 0) {
                                    val info = listState.layoutInfo
                                    val firstVisible = info.visibleItemsInfo.firstOrNull()
                                    if (firstVisible != null &&
                                        (firstVisible.index > 0 || firstVisible.offset < info.viewportStartOffset)
                                    ) {
                                        programmaticScroll = true
                                        listState.scrollToItem(0)
                                        programmaticScroll = false
                                    }
                                    return@LaunchedEffect
                                }
                                if (System.currentTimeMillis() < userHoldUntilMs) return@LaunchedEffect
                                val info = listState.layoutInfo
                                val target = info.visibleItemsInfo.firstOrNull { it.index == activeIdx }
                                if (target == null) {
                                    programmaticScroll = true
                                    listState.scrollToItem(activeIdx)
                                    programmaticScroll = false
                                } else {
                                    val focusTopPx = info.viewportStartOffset +
                                        info.viewportSize.height * 0.42f
                                    val delta = target.offset - focusTopPx
                                    if (kotlin.math.abs(delta) > 1f) {
                                        programmaticScroll = true
                                        listState.animateScrollBy(delta, LyricScrollSpring)
                                        programmaticScroll = false
                                    }
                                }
                            }
                            LazyColumn(
                                state = listState,
                                modifier = Modifier.fillMaxSize(),
                                contentPadding = PaddingValues(
                                    top = centerPad,
                                    bottom = centerPad,
                                    start = 24.dp,
                                    end = 24.dp
                                )
                            ) {
                                itemsIndexed(lyrics.synced) { index, line ->
                                    // AmbaSU12 continuous focus:
                                    // alpha/blur/scale from live
                                    // distance to the focus zone,
                                    // springs add lag and settle.
                                    val focusDistance by remember(index) {
                                        androidx.compose.runtime.derivedStateOf {
                                            val info = listState.layoutInfo
                                            val item = info.visibleItemsInfo
                                                .firstOrNull { it.index == index }
                                            if (item == null) {
                                                kotlin.math.abs(index - activeIdx).toFloat()
                                            } else {
                                                val focusTopPx = info.viewportStartOffset +
                                                    info.viewportSize.height * 0.42f
                                                (item.offset - focusTopPx) /
                                                    item.size.coerceAtLeast(1).toFloat()
                                            }
                                        }
                                    }
                                    val d = kotlin.math.abs(focusDistance)
                                    val targetAlpha = 1f / (1f + d * 0.9f)
                                    val alpha by animateFloatAsState(
                                        targetValue = targetAlpha,
                                        animationSpec = LyricSpring,
                                        label = "lyricAlpha"
                                    )
                                    val scale by animateFloatAsState(
                                        targetValue = 1f + 0.05f *
                                            (1f - (d / 1.5f).coerceIn(0f, 1f).let { it * it * (3f - 2f * it) }),
                                        animationSpec = LyricScaleSpring,
                                        label = "lyricScale"
                                    )
                                    val blurRadius by animateFloatAsState(
                                        targetValue = (d * 1.4f).coerceAtMost(4.5f),
                                        animationSpec = LyricSpring,
                                        label = "lyricBlur"
                                    )
                                    val riseY by animateFloatAsState(
                                        targetValue = focusDistance.coerceIn(-2f, 2f) * 4f,
                                        animationSpec = LyricSpring,
                                        label = "lyricRise"
                                    )
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable { MusicPlayer.seekTo(line.timeMs) }
                                            .padding(vertical = 9.dp)
                                            .blur(blurRadius.dp)
                                            .graphicsLayer {
                                                scaleX = scale
                                                scaleY = scale
                                                translationY = riseY
                                                transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0f, 0.5f)
                                            }
                                    ) {
                                        // AmbaSU15: word karaoke on the
                                        // active line when the source
                                        // carries word timings.
                                        if (index == activeIdx && line.words.isNotEmpty()) {
                                            KaraokeLineText(
                                                line = line,
                                                positionMs = MusicPlayer.positionMs,
                                                baseAlpha = alpha
                                            )
                                        } else {
                                            Text(
                                                text = line.text,
                                                fontSize = 24.sp,
                                                lineHeight = 30.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = scheme.onBackground.copy(alpha = alpha)
                                            )
                                        }
                                        if (translationOn && !line.translation.isNullOrBlank()) {
                                            Text(
                                                text = line.translation,
                                                fontSize = 14.sp,
                                                lineHeight = 19.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = scheme.onBackground.copy(alpha = (alpha * 0.72f).coerceIn(0f, 1f)),
                                                modifier = Modifier.padding(top = 4.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        else -> Text(
                            text = lyrics.plain ?: "",
                            fontSize = 19.sp,
                            lineHeight = 26.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = scheme.onBackground.copy(alpha = 0.85f),
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState())
                                .padding(horizontal = 24.dp, vertical = 16.dp)
                        )
                    }

                    // Instrumental dots at the focus zone.
                    if (lyrics?.isInstrumental(MusicPlayer.positionMs, MusicPlayer.durationMs) == true) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .padding(top = centerPad, start = 24.dp)
                        ) {
                            InstrumentalDots(lyrics = lyrics, large = true)
                        }
                    }
                }
            }

            // Controls cluster (auto-hides; the header stays).
            AnimatedVisibility(
                visible = controlsVisible,
                enter = fadeIn(animationSpec = LyricSpring) +
                    slideInVertically(animationSpec = LyricOffsetSpring) { it / 3 },
                exit = fadeOut(animationSpec = spring(dampingRatio = 1f, stiffness = 200f)) +
                    slideOutVertically(animationSpec = LyricOffsetExitSpring) { it / 3 }
            ) {
                Column {
                    // Globe (cycle source) + translate circles
                    // flanking above the credit (reference). The
                    // translate circle only exists when the current
                    // lyrics carry translation data.
                    if (!lyricsLoading && lyrics?.hasLyrics == true) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 24.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            GlassCircleButton(
                                icon = Icons.Filled.Language,
                                contentDescription = stringResource(R.string.ambasu_np_lyrics_source),
                                onClick = onCycleSource
                            )
                            Spacer(Modifier.weight(1f))
                            if (lyrics.hasTranslations) {
                                GlassCircleButton(
                                    icon = Icons.Filled.Translate,
                                    contentDescription = stringResource(R.string.ambasu_np_translation),
                                    tint = if (translationOn) scheme.primary else scheme.onBackground,
                                    onClick = { translationOn = !translationOn }
                                )
                            }
                        }
                    }
                    // Underlined line above the seek bar: the
                    // loading text while fetching, else the source
                    // credit (lrc.red credit links back per terms).
                    when {
                        lyricsLoading -> Text(
                            text = stringResource(R.string.ambasu_np_lyrics_coming),
                            fontSize = 16.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = scheme.onBackground.copy(alpha = 0.78f),
                            textDecoration = TextDecoration.Underline,
                            modifier = Modifier.padding(horizontal = 24.dp, vertical = 6.dp)
                        )
                        else -> {
                            val fsSource = lyrics?.source
                            if (fsSource != null && fsSource != LyricsSource.NONE) {
                                Text(
                                    text = stringResource(R.string.ambasu_np_lyrics_by, fsSource.displayName),
                                    fontSize = 14.sp,
                                    color = scheme.onBackground.copy(alpha = 0.78f),
                                    textDecoration = TextDecoration.Underline,
                                    modifier = Modifier
                                        .padding(horizontal = 24.dp, vertical = 6.dp)
                                        .then(
                                            if (fsSource == LyricsSource.LRCRED) {
                                                Modifier.clickable {
                                                    runCatching {
                                                        context.startActivity(
                                                            Intent(Intent.ACTION_VIEW, Uri.parse("https://lrc.red"))
                                                        )
                                                    }
                                                }
                                            } else {
                                                Modifier
                                            }
                                        )
                                )
                            }
                        }
                    }
                    AppleSeekBar()
                    AppleTransport()
                    AppleVolumeBar()
                    AppleBottomRow(
                        lyricsActive = true,
                        onLyrics = onLyricsToggle,
                        onQueue = onQueue
                    )
                    OutputLabel()
                    Spacer(Modifier.height(18.dp))
                }
            }

        }
    }
}

/**
 * Instrumental-gap dots (reference): three dots that fill
 * progressively as playback moves through the gap, Apple-style.
 */
@Composable
private fun InstrumentalDots(lyrics: LyricsResult? = null, large: Boolean = false) {
    val scheme = MiuixTheme.colorScheme
    // Fraction through the current voiceless gap (end-based, so
    // the dots fill across the actual silence), when known.
    val gapFraction: Float =
        lyrics?.instrumentalGapFraction(MusicPlayer.positionMs, MusicPlayer.durationMs) ?: -1f
    val transition = androidx.compose.animation.core.rememberInfiniteTransition(label = "instrumentalDots")
    Row(
        horizontalArrangement = Arrangement.spacedBy(if (large) 10.dp else 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.padding(vertical = if (large) 10.dp else 6.dp)
    ) {
        repeat(3) { index ->
            val pulse by transition.animateFloat(
                initialValue = 0.25f,
                targetValue = 1f,
                animationSpec = androidx.compose.animation.core.infiniteRepeatable(
                    animation = androidx.compose.animation.core.keyframes {
                        durationMillis = 1200
                        0.25f at 0
                        1f at 300
                        0.25f at 600
                        0.25f at 1200
                    },
                    repeatMode = androidx.compose.animation.core.RepeatMode.Restart,
                    initialStartOffset = androidx.compose.animation.core.StartOffset(index * 180)
                ),
                label = "dot$index"
            )
            // Progressive fill wins when the gap fraction is known;
            // the staggered pulse is the fallback.
            val alpha = if (gapFraction >= 0f) {
                (gapFraction * 3f - index).coerceIn(0.18f, 1f)
            } else pulse
            Box(
                modifier = Modifier
                    .size(if (large) 14.dp else 10.dp)
                    .clip(CircleShape)
                    .background(scheme.onBackground.copy(alpha = alpha))
            )
        }
    }
}

/** AmbaSU15: localized "Playing from X" origin label. */
@Composable
private fun originLabel(origin: QueueOrigin): String = stringResource(
    when (origin) {
        QueueOrigin.SEARCH -> R.string.ambasu_np_origin_search
        QueueOrigin.LIBRARY -> R.string.ambasu_np_origin_library
        QueueOrigin.RADIO -> R.string.ambasu_np_origin_radio
        QueueOrigin.HOME -> R.string.ambasu_np_origin_home
        QueueOrigin.LOCAL -> R.string.ambasu_np_local_source
    }
)

/** AmbaSU15: share the track (title/artist + music link when known). */
private fun shareTrack(context: Context, track: MusicTrack) {
    val link = track.videoId?.let { "https://music.youtube.com/watch?v=$it" }
    val text = buildString {
        append(track.title)
        if (track.artist.isNotBlank()) append(" \u2014 ").append(track.artist)
        if (link != null) append("\n").append(link)
    }
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_SUBJECT, track.title)
        putExtra(Intent.EXTRA_TEXT, text)
    }
    runCatching {
        context.startActivity(
            Intent.createChooser(intent, context.getString(R.string.ambasu_np_share))
        )
    }
}

/**
 * AmbaSU15: word-by-word karaoke brightening for the active line
 * (Apple Music style). Sung words are full strength, the current
 * word fills across its span, upcoming words sit dimmed. The
 * line-level focus alpha from the spring system multiplies in.
 */
@Composable
private fun KaraokeLineText(line: LyricLine, positionMs: Long, baseAlpha: Float) {
    val scheme = MiuixTheme.colorScheme
    val baseColor = scheme.onBackground
    val annotated = remember(line, positionMs, baseAlpha, baseColor) {
        buildAnnotatedString {
            line.words.forEach { word ->
                val wordAlpha = when {
                    positionMs >= word.endMs -> 1f
                    positionMs >= word.startMs -> {
                        val span = (word.endMs - word.startMs).coerceAtLeast(1L)
                        0.35f + 0.65f * ((positionMs - word.startMs).toFloat() / span.toFloat())
                    }
                    else -> 0.35f
                }
                withStyle(
                    SpanStyle(color = baseColor.copy(alpha = (baseAlpha * wordAlpha).coerceIn(0f, 1f)))
                ) {
                    append(word.text)
                }
                if (word.spaceAfter) append(" ")
            }
        }
    }
    Text(
        text = annotated,
        fontSize = 24.sp,
        lineHeight = 30.sp,
        fontWeight = FontWeight.Bold
    )
}
