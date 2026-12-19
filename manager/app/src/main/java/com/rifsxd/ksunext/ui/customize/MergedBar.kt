package com.rifsxd.ksunext.ui.customize

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.rifsxd.ksunext.R
import com.rifsxd.ksunext.ui.screen.BottomBarDestination
import top.yukonga.miuix.kmp.basic.Badge
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.glass.GlassNavigationBar
import top.yukonga.miuix.kmp.glass.GlassNavigationItem
import top.yukonga.miuix.kmp.glass.glassPanel
import top.yukonga.miuix.kmp.material.GlassShape
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * AmbaSU11: the nav bar is AmbaSU8's exact Miuix GlassNavigationBar —
 * its built-in spring-driven sliding indicator pill (the LSPosed
 * floating-bar slider animation) with the liquid-glass material.
 * Music is a first-class destination in the same bar (nav family,
 * no side button).
 *
 * AmbaSU14 (Apple Music reference): the mini-player is a floating
 * glass pill above the nav bar — fully rounded, artwork + title +
 * artist + pause/next glyphs — with a small gap between pill and
 * bar, exactly like the reference video.
 */
@Composable
fun MergedNavBar(
    destinations: List<BottomBarDestination>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    backdrop: Backdrop,
    moduleCount: Int,
    showMiniPlayer: Boolean,
    onOpenPlayer: () -> Unit,
) {
    val scheme = MiuixTheme.colorScheme
    val dark = CustomizeRuntime.effectiveDark(androidx.compose.foundation.isSystemInDarkTheme())
    val liquid = CustomizeRuntime.liquidGlass
    val seed = CustomizeRuntime.themeSeed ?: scheme.primary
    val material = remember(dark, liquid, seed) { ambaGlassMaterial(dark, liquid, seed) }
    val stroke = remember(dark, liquid) { ambaGlassStroke(dark, liquid) }
    val style = remember(dark, liquid) { ambaGlassStyle(dark, liquid) }
    val track = MusicPlayer.currentTrack
    val miniVisible = showMiniPlayer && track != null

    // AmbaSU14: pill and bar are both full capsules; the pill floats
    // with its own gap above the bar (Apple reference).
    val miniShape = remember {
        GlassShape(
            CornerSize(28.dp), CornerSize(28.dp),
            CornerSize(28.dp), CornerSize(28.dp)
        )
    }
    val barShape = remember {
        GlassShape(
            CornerSize(30.dp), CornerSize(30.dp),
            CornerSize(30.dp), CornerSize(30.dp)
        )
    }

    Column(
        modifier = Modifier
            .padding(horizontal = 16.dp)
            .padding(bottom = 10.dp)
    ) {
        // AmbaSU14: floating mini-player pill (Apple reference) —
        // artwork, title, artist, pause + next glyphs, hairline
        // progress along the pill's bottom edge.
        AnimatedVisibility(
            visible = miniVisible,
            enter = expandVertically(animationSpec = tween(240)) + fadeIn(animationSpec = tween(240)),
            exit = shrinkVertically(animationSpec = tween(200)) + fadeOut(animationSpec = tween(160))
        ) {
            if (track != null) {
                val progress = if (MusicPlayer.durationMs > 0) {
                    (MusicPlayer.positionMs.toFloat() / MusicPlayer.durationMs.toFloat()).coerceIn(0f, 1f)
                } else 0f
                Column(modifier = Modifier.padding(bottom = 8.dp)) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .glassPanel(
                                backdrop = backdrop,
                                shape = miniShape,
                                style = style,
                                alpha = if (liquid) 0.82f else 0.97f,
                                material = material,
                                stroke = stroke
                            )
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onOpenPlayer() }
                                .padding(start = 10.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(scheme.primary.copy(alpha = 0.16f)),
                                contentAlignment = Alignment.Center
                            ) {
                                if (track.thumbnailUrl != null) {
                                    AsyncImage(
                                        model = track.thumbnailUrl,
                                        contentDescription = null,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxWidth().fillMaxHeight()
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
                                        }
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
                                    tint = scheme.onBackground,
                                    modifier = Modifier.size(26.dp)
                                )
                            }
                            IconButton(onClick = { MusicPlayer.next() }) {
                                Icon(
                                    Icons.Filled.SkipNext,
                                    stringResource(R.string.ambasu_music_next),
                                    tint = scheme.onBackground,
                                    modifier = Modifier.size(26.dp)
                                )
                            }
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 22.dp)
                                .height(3.dp)
                                .clip(RoundedCornerShape(2.dp))
                                .background(scheme.onBackground.copy(alpha = 0.16f))
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(progress)
                                    .height(3.dp)
                                    .background(scheme.onBackground.copy(alpha = 0.85f))
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                    }
                }
            }
        }

        // AmbaSU8's exact nav bar: Miuix GlassNavigationBar with its
        // spring sliding indicator. Music rides in the same items
        // list as every other destination.
        val items = destinations.mapIndexed { index, destination ->
            GlassNavigationItem(
                icon = if (index == selectedIndex) destination.iconSelected else destination.iconNotSelected,
                label = stringResource(destination.label),
                contentDescription = stringResource(destination.label),
                badge = when {
                    destination == BottomBarDestination.Module && moduleCount > 0 -> {
                        {
                            Badge {
                                Text(moduleCount.toString(), fontSize = 9.sp)
                            }
                        }
                    }
                    destination == BottomBarDestination.Music && MusicPlayer.isPlaying && index != selectedIndex -> {
                        {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(scheme.primary)
                            )
                        }
                    }
                    else -> null
                },
            )
        }
        GlassNavigationBar(
            items = items,
            selectedIndex = selectedIndex,
            onSelect = onSelect,
            backdrop = backdrop,
            style = style,
            shape = barShape,
            alpha = if (liquid) 0.80f else 0.97f,
            stroke = stroke,
            height = 64.dp,
            material = material,
            indicatorColor = scheme.primary.copy(alpha = 0.22f),
            selectedColor = scheme.primary,
            unselectedColor = scheme.onBackground,
        )
    }
}
