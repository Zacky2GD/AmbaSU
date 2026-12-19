package com.rifsxd.ksunext.ui.customize

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Search
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rifsxd.ksunext.R
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.TabRow
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * AmbaSU11: Music screen content. A persistent search bar sits under
 * the segment TabRow on every segment: submitting jumps to Search
 * and runs the online query; in Library it filters local tracks.
 * Segments: Home / Explore / Radio / Library / Search.
 *
 * AmbaSU14 (Apple Music reference): the search header is the query
 * field with an inline clear X and a profile avatar circle on the
 * right; on the Search segment a filter-chips row (All, Songs,
 * Videos, Albums, Artists) sits under it and drives the real
 * InnerTube filter params.
 */
@Composable
fun MusicHomeContent(onOpenPlayer: () -> Unit) {
    val context = LocalContext.current
    val scheme = MiuixTheme.colorScheme
    var segment by remember { mutableStateOf(0) }
    val queryState = rememberTextFieldState(YtMusicState.lastQuery)
    val tabs = listOf(
        stringResource(R.string.ambasu_music_tab_home),
        stringResource(R.string.ambasu_music_tab_explore),
        stringResource(R.string.ambasu_music_tab_radio),
        stringResource(R.string.ambasu_music_tab_library),
        stringResource(R.string.ambasu_music_tab_search),
    )

    fun submitSearch() {
        segment = 4
        YtMusicState.openPlaylist = null
        YtMusicState.search(context, queryState.text.toString())
    }

    Column(modifier = Modifier.padding(bottom = 24.dp)) {
        TabRow(
            tabs = tabs,
            selectedTabIndex = segment,
            onTabSelected = { segment = it },
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp)
        )

        // Apple-style search header: field + clear X + avatar circle.
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TextField(
                state = queryState,
                label = stringResource(R.string.ambasu_yt_search),
                lineLimits = TextFieldLineLimits.SingleLine,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                onKeyboardAction = { submitSearch() },
                modifier = Modifier
                    .weight(1f)
                    .onFocusChanged { if (it.isFocused && segment != 3) segment = 4 }
            )
            if (queryState.text.isNotEmpty()) {
                Spacer(Modifier.width(2.dp))
                IconButton(onClick = { queryState.edit { replace(0, length, "") } }) {
                    Icon(
                        Icons.Filled.Close,
                        stringResource(R.string.ambasu_music_search_clear),
                        tint = scheme.onBackground.copy(alpha = 0.6f),
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
            Spacer(Modifier.width(8.dp))
            // Profile avatar circle (Apple reference): reflects the
            // YouTube Music sign-in state; tapping jumps to Library
            // where sign-in lives.
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(
                        if (YtMusicState.signedIn) scheme.primary.copy(alpha = 0.85f)
                        else scheme.onBackground.copy(alpha = 0.12f)
                    )
                    .clickable { segment = 3 },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Filled.Person,
                    stringResource(R.string.ambasu_yt_sign_in_title),
                    tint = if (YtMusicState.signedIn) scheme.onPrimary
                    else scheme.onBackground.copy(alpha = 0.65f),
                    modifier = Modifier.size(20.dp)
                )
            }
        }

        // Filter chips (Search segment): All / Songs / Videos /
        // Albums / Artists — selected chip is filled, others outline.
        if (segment == 4) {
            val chips = listOf(
                YtSearchFilter.ALL to stringResource(R.string.ambasu_search_filter_all),
                YtSearchFilter.SONGS to stringResource(R.string.ambasu_yt_songs),
                YtSearchFilter.VIDEOS to stringResource(R.string.ambasu_search_filter_videos),
                YtSearchFilter.ALBUMS to stringResource(R.string.ambasu_search_filter_albums),
                YtSearchFilter.ARTISTS to stringResource(R.string.ambasu_search_filter_artists),
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 6.dp)
            ) {
                chips.forEach { (filter, label) ->
                    val selected = YtMusicState.searchFilter == filter
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(
                                if (selected) scheme.onBackground
                                else scheme.onBackground.copy(alpha = 0.08f)
                            )
                            .clickable {
                                YtMusicState.openPlaylist = null
                                val q = queryState.text.toString()
                                if (q.isNotBlank()) {
                                    YtMusicState.search(context, q, filter)
                                } else {
                                    YtMusicState.searchFilter = filter
                                }
                            }
                            .padding(horizontal = 16.dp, vertical = 8.dp)
                    ) {
                        Text(
                            text = label,
                            fontSize = 14.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (selected) scheme.background
                            else scheme.onBackground.copy(alpha = 0.8f)
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                }
            }
        }

        PlayerControlsCard(onOpenPlayer)
        StreamStatusSection()

        when (segment) {
            0 -> {
                TopPicksSection()
                Spacer(Modifier.height(8.dp))
                RecentsSection()
                Spacer(Modifier.height(8.dp))
                RecommendationsSection()
            }
            1 -> {
                RecommendationsSection()
            }
            2 -> {
                RadioSection()
            }
            3 -> {
                LibraryStatsCard()
                FavoritesSection()
                Spacer(Modifier.height(8.dp))
                LocalLibrarySection(filter = queryState.text.toString())
                Spacer(Modifier.height(8.dp))
                PlaylistsSection()
            }
            else -> {
                SearchSection(onQueryChange = { q ->
                    queryState.edit { replace(0, length, q) }
                })
            }
        }
    }
}
