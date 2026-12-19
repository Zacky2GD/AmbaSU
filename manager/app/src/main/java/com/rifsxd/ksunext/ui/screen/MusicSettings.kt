package com.rifsxd.ksunext.ui.screen

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Radio
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.dropUnlessResumed
import com.ramcosta.composedestinations.annotation.Destination
import com.ramcosta.composedestinations.annotation.RootGraph
import com.ramcosta.composedestinations.generated.destinations.MusicScreenDestination
import com.ramcosta.composedestinations.navigation.DestinationsNavigator
import com.rifsxd.ksunext.R
import com.rifsxd.ksunext.ui.LocalNavBarEnabled
import com.rifsxd.ksunext.ui.LocalScrollState
import com.rifsxd.ksunext.ui.component.SwitchItem
import com.rifsxd.ksunext.ui.customize.DiagLog
import com.rifsxd.ksunext.ui.customize.MusicPlayer
import com.rifsxd.ksunext.ui.util.LocalSnackbarHost
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.Slider
import top.yukonga.miuix.kmp.basic.SnackbarHost
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TopAppBar
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * AmbaSU10: Music settings tab (Settings -> Music, below Customization).
 * Playback behavior lives here now: crossfade, background play,
 * autostart, autoplay radio, and diagnostics export.
 */
@Destination<RootGraph>
@Composable
fun MusicSettingsScreen(navigator: DestinationsNavigator) {
    val scrollBehavior = MiuixScrollBehavior()
    val snackBarHost = LocalSnackbarHost.current
    val context = LocalContext.current
    val scheme = MiuixTheme.colorScheme

    val scrollState = LocalScrollState.current
    val navBarEnabled = LocalNavBarEnabled.current
    val isNavBarHidden = (scrollState?.isScrollingDown?.value ?: false) || (navBarEnabled?.value == false)
    val navBarPadding = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() +
        if (isNavBarHidden) 0.dp else 112.dp

    val notifPerm = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }
    LaunchedEffect(MusicPlayer.backgroundPlay) {
        if (MusicPlayer.backgroundPlay &&
            Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(
                context, Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            notifPerm.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = stringResource(R.string.ambasu_music_settings),
                largeTitle = stringResource(R.string.ambasu_music_settings),
                navigationIcon = {
                    IconButton(onClick = dropUnlessResumed { navigator.popBackStack() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null)
                    }
                },
                scrollBehavior = scrollBehavior
            )
        },
        snackbarHost = {
            SnackbarHost(state = snackBarHost, modifier = Modifier.padding(bottom = navBarPadding))
        },
        contentWindowInsets = WindowInsets.safeDrawing.only(
            WindowInsetsSides.Top + WindowInsetsSides.Horizontal
        )
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .verticalScroll(rememberScrollState())
                .padding(bottom = navBarPadding)
        ) {
            Card(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                Column(modifier = Modifier.padding(vertical = 4.dp)) {
                    Text(
                        text = stringResource(R.string.ambasu_music_playback_title),
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        color = scheme.primary,
                        fontSize = 13.sp
                    )
                    SwitchItem(
                        icon = Icons.Filled.MusicNote,
                        title = stringResource(R.string.ambasu_music_crossfade),
                        summary = stringResource(R.string.ambasu_music_crossfade_detail),
                        checked = MusicPlayer.crossfade
                    ) { MusicPlayer.updateCrossfade(it) }
                    if (MusicPlayer.crossfade) {
                        Column(modifier = Modifier.padding(horizontal = 16.dp)) {
                            Text(
                                text = stringResource(
                                    R.string.ambasu_music_crossfade_length,
                                    MusicPlayer.crossfadeMs / 1000
                                ),
                                fontSize = 13.sp,
                                color = scheme.onBackground.copy(alpha = 0.7f)
                            )
                            Slider(
                                value = MusicPlayer.crossfadeMs / 1000f,
                                onValueChange = { MusicPlayer.updateCrossfadeMs((it * 1000).toInt()) },
                                valueRange = 0f..12f,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                    SwitchItem(
                        icon = Icons.Filled.PlayArrow,
                        title = stringResource(R.string.ambasu_music_background),
                        summary = stringResource(R.string.ambasu_music_background_detail),
                        checked = MusicPlayer.backgroundPlay
                    ) { MusicPlayer.updateBackgroundPlay(it) }
                    SwitchItem(
                        icon = Icons.Filled.PlayArrow,
                        title = stringResource(R.string.ambasu_music_auto_start_launch),
                        summary = stringResource(R.string.ambasu_music_auto_start_summary),
                        checked = MusicPlayer.autoStart
                    ) { MusicPlayer.updateAutoStart(it) }
                    SwitchItem(
                        icon = Icons.Filled.Radio,
                        title = stringResource(R.string.ambasu_yt_autoplay_radio),
                        summary = stringResource(R.string.ambasu_yt_autoplay_summary),
                        checked = MusicPlayer.ytRadio
                    ) { MusicPlayer.updateYtRadio(it) }
                    SwitchItem(
                        icon = Icons.Filled.MusicNote,
                        title = stringResource(R.string.ambasu_music_auto_lyrics),
                        summary = stringResource(R.string.ambasu_music_auto_lyrics_summary),
                        checked = MusicPlayer.autoShowLyrics
                    ) { MusicPlayer.updateAutoShowLyrics(it) }
                }
            }
            Spacer(Modifier.height(12.dp))
            Card(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                Column(modifier = Modifier.padding(vertical = 4.dp)) {
                    ArrowPreference(
                        title = stringResource(R.string.ambasu_music_open_library),
                        summary = stringResource(R.string.ambasu_music_library_summary),
                        startAction = { Icon(Icons.Filled.LibraryMusic, null) },
                        onClick = { navigator.navigate(MusicScreenDestination) }
                    )
                    Text(
                        text = stringResource(R.string.ambasu_music_diag_title),
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        color = scheme.primary,
                        fontSize = 13.sp
                    )
                    ArrowPreference(
                        title = stringResource(R.string.ambasu_diag_share),
                        summary = stringResource(R.string.ambasu_diag_share_summary),
                        startAction = { Icon(Icons.Filled.LibraryMusic, null) },
                        onClick = { DiagLog.share(context) }
                    )
                    ArrowPreference(
                        title = stringResource(R.string.ambasu_diag_copy),
                        summary = stringResource(R.string.ambasu_diag_copy_summary),
                        startAction = { Icon(Icons.Filled.MusicNote, null) },
                        onClick = { DiagLog.copy(context) }
                    )
                }
            }
        }
    }
}
